package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TerrainWrapper;
import net.veloclient.velo.shaderpack.TranslatedProgram;
import net.veloclient.velo.shaderpack.runtime.compat.CommandEncoder;
import net.veloclient.velo.shaderpack.runtime.compat.GpuBufferSlice;
import net.veloclient.velo.shaderpack.runtime.compat.GpuDevice;
import net.veloclient.velo.shaderpack.runtime.compat.GpuFormat;
import net.veloclient.velo.shaderpack.runtime.compat.MappableRingBuffer;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPass;
import net.veloclient.velo.shaderpack.runtime.compat.RenderSystem;
import org.joml.Matrix4f;

/**
 * 26.1's pack shadow map (twin of shaderpack/java/.../PackShadow, 26.2): VeloShadowSodiumMixin's 26.1 branch has Sodium
 * draw its solid and cut-out meshes once more with the pack's shadow matrices while {@code SodiumTerrain.shadowPass} is
 * set; Velo's Vulkan terrain then draws them with the pack's shadow program into {@code shadowtex0} (depth, 0 near .. 1
 * far - the same convention as Velo's Vulkan) and {@code shadowcolor0/1}.
 */
final class PackShadow {

	private final PackRenderer renderer;
	private final TranslatedProgram program;
	final int size;
	final float distance;
	private final GpuFormat[] colorFormats = new GpuFormat[2];
	private GpuTexture depth;
	private GpuTextureView depthView;
	private final GpuTexture[] color = new GpuTexture[2];
	private final GpuTextureView[] colorView = new GpuTextureView[2];
	private MappableRingBuffer ubo;
	private MappableRingBuffer extra;
	private long writtenFrame = -1;
	/** The frame the map was last drawn (-1: never - samplers then read "lit everywhere"). */
	long drawnFrame = -1;
	private boolean failed;

	PackShadow(PackRenderer renderer, LoadedPack pack) {
		this.renderer = renderer;
		this.program = pack.geometryProgram("shadow");
		this.size = Math.max(256, Math.min(4096, (int) constant(pack, "shadowMapResolution", 2048)));
		this.distance = (float) Math.max(16, Math.min(512, constant(pack, "shadowDistance", 160)));
		for (int i = 0; i < 2; i++) {
			colorFormats[i] = PackFormats.gpuFormat(pack.formats.get("shadowcolor" + i));
		}
	}

	private static double constant(LoadedPack pack, String name, double fallback) {
		try {
			String c = pack.constants.get(name);
			return c == null ? fallback : Double.parseDouble(c.replace("f", "").trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	boolean usable() {
		return program != null && !failed;
	}

	void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.VeloClient.LOGGER.error("Shader packs: the pack's shadow program failed - no pack shadows this session", t);
		}
	}

	private boolean fresh() {
		return drawnFrame >= 0 && renderer.frameIndex() - drawnFrame <= 1;
	}

	GpuTextureView depthView() {
		return fresh() ? depthView : null;
	}

	GpuTextureView colorView(int i) {
		return fresh() && i >= 0 && i < 2 ? colorView[i] : null;
	}

	private void allocate() {
		if (depth != null) {
			return;
		}
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST;
		depth = device.createTexture("Velo shader pack shadowtex", usage, GpuFormat.D32_FLOAT, size, size, 1, 1);
		depthView = device.createTextureView(depth);
		for (int i = 0; i < 2; i++) {
			color[i] = device.createTexture("Velo shader pack shadowcolor" + i, usage, colorFormats[i], size, size, 1, 1);
			colorView[i] = device.createTextureView(color[i]);
		}
	}

	/** Start of the shadow pass (before Sodium's first draw): targets cleared, the matrices Sodium gets filled in. */
	void begin(CommandEncoder encoder, Matrix4f projection, Matrix4f view) {
		allocate();
		encoder.clearColorTexture(color[0], new org.joml.Vector4f(1f, 1f, 1f, 1f));
		encoder.clearColorTexture(color[1], new org.joml.Vector4f(0f, 0f, 0f, 0f));
		encoder.clearDepthTexture(depth, 1.0);
		set(projection, renderer.value("shadowProjection"));
		set(view, renderer.value("shadowModelView"));
	}

	private static void set(Matrix4f m, double[] v) {
		float[] f = new float[16];
		for (int i = 0; i < 16; i++) {
			f[i] = (float) v[i];
		}
		m.set(f);
	}

	void end() {
		drawnFrame = renderer.frameIndex();
	}

	/** {vertex, fragment} for Sodium 0.8's solid or cut-out layer. */
	String[] sources(String wrappedVertex, boolean cutout) {
		// the pack's clip position is GL's: Velo's Vulkan maps GL depth itself, so the wrapper's own remap goes
		String vertex = PackTerrain.loosePush(wrappedVertex).replace("    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n", "");
		String fragment = cutout ? TerrainWrapper.wrapFragmentAlphaTest(program.fragment()) : program.fragment();
		// a geometry stage (.gsh) between them: Velo's Vulkan terrain runs all three
		return program.geometry() == null ? new String[] {vertex, fragment} : new String[] {vertex, fragment, program.geometry()};
	}

	TranslatedProgram program() {
		return program;
	}

	/** The targets for Velo's Vulkan terrain: the shadow colours the program writes (at least shadowcolor0), then the depth. */
	GpuTextureView[] targets() {
		int[] outs = program.drawBuffers();
		java.util.List<GpuTextureView> t = new java.util.ArrayList<>();
		for (int b : outs) {
			if (b >= 0 && b < 2) {
				t.add(colorView[b]);
			}
		}
		if (t.isEmpty()) {
			t.add(colorView[0]);
		}
		t.add(depthView);
		return t.toArray(new GpuTextureView[0]);
	}

	/** The program's samplers and blocks, recorded by name (Velo's Vulkan terrain asks for them while it draws). */
	void record(RenderPass recorder) {
		if (ubo == null) {
			int sizeBytes = Math.max(16, Std140.roundUp(program.uniformBlockSize(), 16));
			ubo = new MappableRingBuffer(() -> "Velo shader pack shadow", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, sizeBytes);
			extra = new MappableRingBuffer(() -> "Velo shader pack shadow extra", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
		}
		if (writtenFrame != renderer.frameIndex()) {
			ubo.rotate();
			extra.rotate();
			writtenFrame = renderer.frameIndex();
			try (GpuBufferSlice.MappedView v = ubo.currentBuffer().map(false, true)) {
				renderer.writeUniforms(v.data().order(ByteOrder.nativeOrder()), program.uniforms(), overrides());
			}
			try (GpuBufferSlice.MappedView v = extra.currentBuffer().map(false, true)) {
				ByteBuffer data = v.data().order(ByteOrder.nativeOrder());
				new Matrix4f().get(0, data);
				renderer.writeScreen(data, 64);
			}
		}
		if (program.uniformBlockSize() > 0) {
			recorder.setUniform(TranslatedProgram.BLOCK_NAME, ubo.currentBuffer());
		}
		recorder.setUniform("VeloTerrainExtra", extra.currentBuffer());
		renderer.storage().bind(recorder, program);
		var nearestMip = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
		for (SamplerDecl s : program.samplers()) {
			switch (s.canonicalName()) {
				case "gtexture" -> recorder.bindTexture(s.name(), PackTerrain.blockAtlas(), nearestMip);
				case "lightmap" -> recorder.bindTexture(s.name(), Minecraft.getInstance().gameRenderer.lightmap(),
						RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				case "normals" -> recorder.bindTexture(s.name(), renderer.flatNormalView(), nearestMip);
				case "specular" -> recorder.bindTexture(s.name(), renderer.blackView(), nearestMip);
				default -> renderer.bindForGeometry(recorder, s, "shadow");
			}
		}
	}

	private Map<String, double[]> overrides() {
		Map<String, double[]> o = new HashMap<>();
		double[] view = renderer.value("shadowModelView");
		double[] proj = renderer.value("shadowProjection");
		o.put("velo_ModelViewMatrix", view);
		o.put("modelViewMatrix", view);
		o.put("velo_ProjectionMatrix", proj);
		o.put("projectionMatrix", proj);
		o.put("modelViewMatrixInverse", renderer.value("shadowModelViewInverse"));
		o.put("projectionMatrixInverse", renderer.value("shadowProjectionInverse"));
		double[] n = new double[] {view[0], view[1], view[2], view[4], view[5], view[6], view[8], view[9], view[10]};
		o.put("velo_NormalMatrix", n);
		o.put("normalMatrix", n);
		double[] tm = new double[32];
		tm[0] = tm[5] = tm[10] = tm[15] = 1;
		tm[16] = tm[21] = 1.0 / 256.0;
		tm[26] = tm[31] = 1;
		tm[28] = tm[29] = 8.0 / 256.0;
		o.put("velo_TextureMatrix", tm);
		o.put("textureMatrix", new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
		o.put("chunkOffset", new double[] {0, 0, 0});
		o.put("alphaTestRef", new double[] {0.1});
		o.put("renderStage", new double[] {8});
		o.put("entityId", new double[] {-1});
		o.put("blockEntityId", new double[] {-1});
		return o;
	}

	void close() {
		if (ubo != null) {
			ubo.close();
			extra.close();
		}
		if (depthView != null) {
			depthView.close();
			depth.close();
			for (int i = 0; i < 2; i++) {
				colorView[i].close();
				color[i].close();
			}
		}
	}
}
