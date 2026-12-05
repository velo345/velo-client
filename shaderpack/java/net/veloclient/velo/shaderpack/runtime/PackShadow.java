package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TerrainWrapper;
import net.veloclient.velo.shaderpack.TranslatedProgram;
import org.joml.Matrix4f;

/**
 * The pack's {@code shadow} program in a shadow pass of its own: Sodium's solid and cut-out chunk meshes are drawn once
 * more (same path as Velo Shaders' sun shadow map, {@code VeloShadowSodiumMixin}) with the pack's program and the pack's
 * shadow matrices into {@code shadowtex0} (depth, GL convention 0 near .. 1 far) and {@code shadowcolor0/1}. The pack's
 * screen passes and terrain programs then sample real shadows instead of "lit everywhere".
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
	private final Map<String, RenderPipeline> pipelines = new HashMap<>();
	private MappableRingBuffer ubo;
	private MappableRingBuffer extra;
	private long writtenFrame = -1;
	/** The frame the map was last drawn (-1: never - samplers then read "lit everywhere"). */
	long drawnFrame = -1;
	private boolean failed;
	private final java.util.function.UnaryOperator<String> wrapVertex;

	PackShadow(PackRenderer renderer, LoadedPack pack, java.util.function.UnaryOperator<String> wrapVertex) {
		this.renderer = renderer;
		this.wrapVertex = wrapVertex;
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

	/** A map from this frame (or the last one): after that the pack reads "lit everywhere" again. */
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
		encoder.clearColorAndDepthTextures(color[0], new org.joml.Vector4f(1f, 1f, 1f, 1f), depth, 1.0);
		encoder.clearColorTexture(color[1], new org.joml.Vector4f(0f, 0f, 0f, 0f));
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

	RenderPipeline pipeline(TerrainRenderPass pass, RenderPipeline original) {
		boolean cutout = pass.supportsFragmentDiscard();
		String key = cutout ? "cutout" : "solid";
		RenderPipeline p = pipelines.get(key);
		if (p == null) {
			p = build(original, cutout);
			pipelines.put(key, p);
		}
		if (!RenderSystem.getDevice().precompilePipeline(p, renderer.shaderSource()).isValid()) {
			throw new IllegalStateException("shadow pipeline " + p.getLocation() + " doesn't compile (see the log)");
		}
		return p;
	}

	RenderPass openPass(CommandEncoder encoder) {
		RenderPassDescriptor d = RenderPassDescriptor.create(() -> "Velo shader pack shadow");
		int[] outs = outputs();
		for (int b : outs) {
			d.withColorAttachment(colorView[b]);
		}
		d.withDepthAttachment(depthView);
		d.withRenderArea(new RenderPass.RenderArea(0, 0, size, size));
		return encoder.createRenderPass(d);
	}

	/** shadowcolor0/1 the program writes (at least shadowcolor0: a pass needs a colour target). */
	private int[] outputs() {
		int[] outs = program.drawBuffers();
		int n = 0;
		for (int b : outs) {
			if (b >= 0 && b < 2) {
				n++;
			}
		}
		if (n == 0) {
			return new int[] {0};
		}
		int[] r = new int[n];
		int i = 0;
		for (int b : outs) {
			if (b >= 0 && b < 2) {
				r[i++] = b;
			}
		}
		return r;
	}

	void bind(RenderPass pass, GpuTextureView atlas) {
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
			}
		}
		if (program.uniformBlockSize() > 0) {
			pass.setUniform(TranslatedProgram.BLOCK_NAME, ubo.currentBuffer());
		}
		pass.setUniform("VeloTerrainExtra", extra.currentBuffer());
		renderer.storage().bind(pass, program);
		var nearestMip = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
		for (SamplerDecl s : program.samplers()) {
			switch (s.canonicalName()) {
				case "gtexture" -> pass.bindTexture(s.name(), atlas, nearestMip);
				case "lightmap" -> pass.bindTexture(s.name(), net.minecraft.client.Minecraft.getInstance().gameRenderer.lightmap(),
						RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				case "normals" -> pass.bindTexture(s.name(), renderer.flatNormalView(), nearestMip);
				case "specular" -> pass.bindTexture(s.name(), renderer.blackView(), nearestMip);
				default -> renderer.bindForGeometry(pass, s, "shadow");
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

	/** Registers the shadow programs' sources up front (the SPIR-V is compiled off-thread before the first frame). */
	void registerSources() {
		if (program != null) {
			registerSources(false);
			registerSources(true);
		}
	}

	private Identifier[] registerSources(boolean cutout) {
		String name = cutout ? "shadow_cutout" : "shadow_solid";
		String vertex = wrapVertex.apply(program.vertex());
		Identifier vs = renderer.registerSource("terrain_" + name + "_v", vertex);
		Identifier fs = renderer.registerSource("terrain_" + name + "_f", cutout ? TerrainWrapper.wrapFragmentAlphaTest(program.fragment()) : program.fragment());
		return new Identifier[] {vs, fs};
	}

	private RenderPipeline build(RenderPipeline original, boolean cutout) {
		String name = cutout ? "shadow_cutout" : "shadow_solid";
		Identifier[] ids = registerSources(cutout);
		Identifier vs = ids[0];
		Identifier fs = ids[1];
		BindGroupLayout.Builder layout = BindGroupLayout.builder();
		for (SamplerDecl s : program.samplers()) {
			layout.withSampler(s.name());
		}
		if (program.uniformBlockSize() > 0) {
			layout.withUniform(TranslatedProgram.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
		}
		layout.withUniform("VeloTerrainExtra", UniformType.UNIFORM_BUFFER);
		PackStorageBuffers.declare(layout, program);
		Identifier location = Identifier.fromNamespaceAndPath("sodium", "velo_pack/" + renderer.generationPath() + "terrain_" + name);
		renderer.registerGeometry(location, program);
		RenderPipeline.Builder b = RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(vs)
				.withFragmentShader(fs)
				.withBindGroupLayout(ShaderChunkRenderer.BIND_GROUP)
				.withBindGroupLayout(layout.build())
				.withCull(false)
				.withPrimitiveTopology(original.getPrimitiveTopology())
				.withVertexBinding(0, original.getVertexFormatBinding(0))
				.withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true));
		int[] outs = outputs();
		for (int i = 0; i < outs.length; i++) {
			b.withColorTargetState(i, new ColorTargetState(Optional.empty(), colorFormats[outs[i]], ColorTargetState.WRITE_ALL));
		}
		if (ubo == null) {
			int sizeBytes = Math.max(16, Std140.roundUp(program.uniformBlockSize(), 16));
			ubo = new MappableRingBuffer(() -> "Velo shader pack shadow", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, sizeBytes);
			extra = new MappableRingBuffer(() -> "Velo shader pack shadow extra", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
		}
		return b.build();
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
