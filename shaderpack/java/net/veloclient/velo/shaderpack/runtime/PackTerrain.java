package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TerrainWrapper;
import net.veloclient.velo.shaderpack.TranslatedProgram;

/**
 * The pack's terrain programs on Sodium's terrain renderer: {@code gbuffers_terrain} (or its fallbacks) for the solid
 * and cutout layers, {@code gbuffers_water} for the translucent one. Sodium keeps culling, batching and drawing its
 * meshes; only the pipeline (ours: Sodium's vertex decoding wrapped around the pack's translated program), the
 * render pass (main colour + the pack's G-buffer targets as extra attachments) and a few bindings change.
 *
 * <p>What the pack's vertex program gets: camera-relative positions with the view rotation as model-view
 * ({@code chunkOffset} 0), Sodium's vertex colour, block UVs, lightmap coordinates in the 0-240 convention, the face
 * normal (written into the vertex alpha by VeloFoliageSodiumMixin), and {@code mc_Entity} for the blocks Velo
 * already marks (leaves, plants, water, lava, light sources, redstone, glass) looked up in the pack's
 * block.properties. Its clip position is turned back into Minecraft's (reversed-Z) projection at the end, so depth
 * testing against everything else still works.
 */
final class PackTerrain implements ShaderPackTerrain.Hook {


	private final PackRenderer renderer;
	private final LoadedPack pack;
	private final TranslatedProgram solid;
	private final TranslatedProgram water;
	private final Map<String, Kind> kinds = new HashMap<>();
	private boolean failed;
	private final PackShadow shadow;
	private long clearedFrame = -1;
	private long translucentFrame = -1;

	private static final class Kind {
		final TranslatedProgram program;
		final boolean translucent;
		RenderPipeline pipeline;
		MappableRingBuffer ubo;
		MappableRingBuffer extra;
		long writtenFrame = -1;

		Kind(TranslatedProgram program, boolean translucent) {
			this.program = program;
			this.translucent = translucent;
		}
	}

	PackTerrain(PackRenderer renderer, LoadedPack pack) {
		this.renderer = renderer;
		this.pack = pack;
		this.solid = pack.geometryProgram(LoadedPack.TERRAIN_CHAIN.toArray(new String[0]));
		this.shadow = pack.geometryProgram("shadow") != null ? new PackShadow(renderer, pack, v -> TerrainWrapper.wrapVertex(v, include("globals.glsl"),
				include("chunk_vertex.glsl"), entityTable(), true)) : null;
		TranslatedProgram w = pack.geometryProgram("gbuffers_water");
		this.water = w != null ? w : solid;
		for (TranslatedProgram p : new TranslatedProgram[] {solid, water}) {
			if (p != null) {
				for (int b : p.drawBuffers()) {
					renderer.ensureBuffer(b);
				}
			}
		}
	}

	boolean usable() {
		return solid != null && !failed;
	}

	private Kind kind(TerrainRenderPass pass) {
		boolean translucent = pass.isTranslucent();
		String key = translucent ? "water" : pass.supportsFragmentDiscard() ? "cutout" : "solid";
		return kinds.computeIfAbsent(key, k -> new Kind(translucent ? water : solid, translucent));
	}

	@Override
	public boolean bindPipeline(Object renderPass, Object terrainPass, Object original) {
		Object p = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering ? shadowPipeline(terrainPass, original)
				: pipeline(terrainPass, original);
		if (p == original) {
			return false;
		}
		PackGpu.setPipeline((RenderPass) renderPass, (RenderPipeline) p);
		return true;
	}

	@Override
	public Object pipeline(Object terrainPass, Object original) {
		if (!usable()) {
			return original;
		}
		Kind k = kind((TerrainRenderPass) terrainPass);
		try {
			if (k.pipeline == null) {
				k.pipeline = build(k, (RenderPipeline) original, ((TerrainRenderPass) terrainPass).supportsFragmentDiscard());
			}
			if (!PackGpu.compile(k.pipeline, renderer.shaderSource())) {
				throw new IllegalStateException("terrain pipeline " + k.pipeline.getLocation() + " doesn't compile (see the log)");
			}
			return k.pipeline;
		} catch (RuntimeException e) {
			fail(e);
			return original;
		}
	}

	@Override
	public Object openPass(Object encoderObj, Object terrainPass, Object colorObj, Object depthObj) {
		if (!usable()) {
			return null;
		}
		GpuTextureView color = (GpuTextureView) colorObj;
		GpuTextureView depth = (GpuTextureView) depthObj;
		CommandEncoder encoder = (CommandEncoder) encoderObj;
		Kind k = kind((TerrainRenderPass) terrainPass);
		int w = color.getWidth(0), h = color.getHeight(0);
		try {
			if (clearedFrame != renderer.frameIndex()) {
				clearedFrame = renderer.frameIndex();
				renderer.beforeTerrain(encoder, w, h);
			}
			if (k.translucent && translucentFrame != renderer.frameIndex()) {
				translucentFrame = renderer.frameIndex();
				renderer.beforeTranslucent(encoder, color, depth);
			}
			renderer.prepareGeometryReads(encoder, k.program);
			renderer.trace("terrain pass " + (k.translucent ? "translucent " : "opaque ") + k.program.name());
			PackGpu.Desc d = PackGpu.desc(() -> "Velo shader pack terrain");
			for (int b : k.program.drawBuffers()) {
				d.withColorAttachment(b == 0 ? color : renderer.writeViewForGeometry(b));
			}
			if (depth != null) {
				d.withDepthAttachment(depth);
			}
			d.withRenderArea(new RenderPass.RenderArea(0, 0, w, h));
			return d.open(encoder);
		} catch (RuntimeException e) {
			fail(e);
			return null;
		}
	}

	@Override
	public void bind(Object passObj, Object terrainPass, Object atlasObj) {
		if (!usable()) {
			return;
		}
		RenderPass pass = (RenderPass) passObj;
		Kind k = kind((TerrainRenderPass) terrainPass);
		if (k.pipeline == null) {
			return;
		}
		try {
			TranslatedProgram tp = k.program;
			if (k.ubo != null) {
				// one write per pass kind and frame (the ring holds frames in flight, not draws)
				if (k.writtenFrame != renderer.frameIndex()) {
					k.ubo.rotate();
					k.extra.rotate();
					k.writtenFrame = renderer.frameIndex();
					try (GpuBufferSlice.MappedView view = k.ubo.currentBuffer().map(false, true)) {
						renderer.writeUniforms(view.data().order(ByteOrder.nativeOrder()), tp.uniforms(), geometryOverrides());
					}
					try (GpuBufferSlice.MappedView view = k.extra.currentBuffer().map(false, true)) {
						ByteBuffer data = view.data().order(ByteOrder.nativeOrder());
						renderer.glProjection().invert(new org.joml.Matrix4f()).get(0, data);
						renderer.writeScreen(data, 64);
					}
				}
				if (tp.uniformBlockSize() > 0) {
					pass.setUniform(TranslatedProgram.BLOCK_NAME, k.ubo.currentBuffer());
				}
				pass.setUniform("VeloTerrainExtra", k.extra.currentBuffer());
				renderer.storage().bind(pass, tp);
			}
			var nearestMip = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
			for (SamplerDecl s : tp.samplers()) {
				String c = s.canonicalName();
				switch (c) {
					case "gtexture" -> PackGpu.bindTexture(pass, s.name(), (GpuTextureView) atlasObj, nearestMip);
					case "lightmap" -> PackGpu.bindTexture(pass, s.name(), Minecraft.getInstance().gameRenderer.lightmap(),
							RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
					case "normals" -> PackGpu.bindTexture(pass, s.name(), renderer.flatNormalView(), nearestMip);
					case "specular" -> PackGpu.bindTexture(pass, s.name(), renderer.blackView(), nearestMip);
					default -> renderer.bindForGeometry(pass, s);
				}
			}
		} catch (RuntimeException e) {
			fail(e);
		}
	}

	// ---- the pack's shadow program ----

	PackShadow shadow() {
		return shadow != null && shadow.usable() ? shadow : null;
	}

	@Override
	public boolean shadowWanted() {
		return usable() && shadow != null && shadow.usable() && !Boolean.getBoolean("velo.packNoShadow");
	}

	@Override
	public float shadowRadius() {
		return shadow == null ? 0f : shadow.distance;
	}

	@Override
	public void shadowBegin(Object encoder, org.joml.Matrix4f projection, org.joml.Matrix4f view) {
		var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		renderer.beginFrame(main.width, main.height);
		shadow.begin((CommandEncoder) encoder, projection, view);
	}

	@Override
	public Object shadowPipeline(Object terrainPass, Object original) {
		try {
			return shadow.pipeline((TerrainRenderPass) terrainPass, (RenderPipeline) original);
		} catch (RuntimeException e) {
			shadow.fail(e);
			throw e;
		}
	}

	@Override
	public Object openShadowPass(Object encoder, Object terrainPass) {
		return shadow.openPass((CommandEncoder) encoder);
	}

	@Override
	public void bindShadow(Object renderPass, Object terrainPass, Object atlasView) {
		shadow.bind((RenderPass) renderPass, (GpuTextureView) atlasView);
	}

	@Override
	public void shadowEnd(boolean ok) {
		if (ok) {
			shadow.end();
		} else {
			shadow.fail(new IllegalStateException("shadow pass aborted"));
		}
	}

	/** Fixed-function values the terrain program sees (the screen passes get the full-screen ones). */
	Map<String, double[]> geometryOverrides() {
		Map<String, double[]> o = new HashMap<>();
		double[] view = renderer.value("gbufferModelView");
		double[] proj = renderer.value("gbufferProjection");
		o.put("velo_ModelViewMatrix", view);
		o.put("modelViewMatrix", view);
		o.put("velo_ProjectionMatrix", proj);
		o.put("projectionMatrix", proj);
		o.put("modelViewMatrixInverse", renderer.value("gbufferModelViewInverse"));
		o.put("projectionMatrixInverse", renderer.value("gbufferProjectionInverse"));
		double[] n = new double[] {view[0], view[1], view[2], view[4], view[5], view[6], view[8], view[9], view[10]};
		o.put("velo_NormalMatrix", n);
		o.put("normalMatrix", n);
		// texture matrix 0 = identity, 1 = the lightmap's: (coord + 8) / 256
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
		o.put("entityColor", new double[] {0, 0, 0, 0});
		o.put("blockEntityId", new double[] {-1});
		o.put("entityId", new double[] {-1});
		return o;
	}

	private void fail(Throwable t) {
		if (!failed) {
			failed = true;
			ShaderPackTerrain.hook = null;
			VeloClient.LOGGER.error("Shader packs: the pack's terrain program failed - terrain back to the normal look", t);
		}
	}

	private RenderPipeline build(Kind k, RenderPipeline original, boolean cutout) {
		TranslatedProgram tp = k.program;
		String name = (k.translucent ? "water" : cutout ? "cutout" : "solid");
		Identifier[] ids = registerSources(tp, name, k.translucent);
		Identifier vs = ids[0];
		Identifier fs = ids[1];
		BindGroupLayout.Builder layout = BindGroupLayout.builder();
		for (SamplerDecl s : tp.samplers()) {
			PackGpu.withSampler(layout, s.name());
		}
		if (tp.uniformBlockSize() > 0) {
			layout.withUniform(TranslatedProgram.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
		}
		layout.withUniform("VeloTerrainExtra", UniformType.UNIFORM_BUFFER);
		PackStorageBuffers.declare(layout, tp);
		// "sodium" in the namespace: Sodium's pipeline-layout mixin then adds its push constants
		Identifier location = Identifier.fromNamespaceAndPath("sodium", "velo_pack/" + renderer.generationPath() + "terrain_" + name);
		renderer.registerGeometry(location, tp);
		RenderPipeline.Builder b = RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(vs)
				.withFragmentShader(fs)
				.withBindGroupLayout(ShaderChunkRenderer.BIND_GROUP)
				.withBindGroupLayout(layout.build())
				.withCull(original.isCull())
				.withPrimitiveTopology(original.getPrimitiveTopology())
				.withVertexBinding(0, original.getVertexFormatBinding(0));
		PackGpu.sodiumTerrain(b);
		if (original.getDepthStencilState() != null) {
			b.withDepthStencilState(original.getDepthStencilState());
		}
		int[] outs = tp.drawBuffers();
		for (int i = 0; i < outs.length; i++) {
			GpuFormat format = outs[i] == 0 ? GpuFormat.RGBA8_UNORM : renderer.bufferFormat(outs[i]);
			Optional<BlendFunction> blend = k.translucent ? Optional.of(BlendFunction.TRANSLUCENT) : Optional.empty();
			Optional<BlendFunction> packBlend = PackBlend.override(pack, tp.name(), outs[i]);
			if (packBlend != null) {
				blend = packBlend;
			}
			if (PackFormats.isInteger(format)) {
				blend = Optional.empty();
			}
			b.withColorTargetState(i, new ColorTargetState(blend, format, ColorTargetState.WRITE_ALL));
		}
		int size = Math.max(16, Std140.roundUp(tp.uniformBlockSize(), 16));
		k.ubo = new MappableRingBuffer(() -> "Velo shader pack terrain " + name, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, size);
		k.extra = new MappableRingBuffer(() -> "Velo shader pack terrain extra " + name, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
		return b.build();
	}

	/** The sources of a terrain kind ("solid", "cutout", "water"), registered under their pipeline's names. */
	private Identifier[] registerSources(TranslatedProgram tp, String name, boolean translucent) {
		Identifier vs = renderer.registerSource("terrain_" + name + "_v", wrapVertex(tp.vertex()));
		String fragment = Boolean.getBoolean("velo.packMcFragDepth") ? tp.fragment() : TerrainWrapper.wrapFragmentDepth(tp.fragment(), tp.vertex());
		Identifier fs = renderer.registerSource("terrain_" + name + "_f", translucent ? fragment : TerrainWrapper.wrapFragmentAlphaTest(fragment));
		return new Identifier[] {vs, fs};
	}

	/** Every terrain/shadow source up front, so the off-thread compile covers them before the first frame. */
	void registerSources() {
		if (solid != null) {
			registerSources(solid, "solid", false);
			registerSources(solid, "cutout", false);
		}
		if (water != null) {
			registerSources(water, "water", true);
		}
		if (shadow != null) {
			shadow.registerSources();
		}
	}

	void close() {
		if (shadow != null) {
			shadow.close();
		}
		for (Kind k : kinds.values()) {
			if (k.ubo != null) {
				k.ubo.close();
			}
			if (k.extra != null) {
				k.extra.close();
			}
		}
	}

	// ---- the vertex wrapper ---------------------------------------------------------------------------------

	private static String include(String path) {
		var res = Minecraft.getInstance().getResourceManager().getResource(Identifier.fromNamespaceAndPath("sodium", "shaders/include/" + path));
		if (res.isEmpty()) {
			throw new IllegalStateException("Sodium's shader include " + path + " is missing");
		}
		try (var reader = res.get().openAsReader()) {
			return reader.lines().filter(l -> !l.startsWith("#version") && !l.startsWith("#moj_import")).reduce("", (a, l) -> a + l + "\n");
		} catch (java.io.IOException e) {
			throw new IllegalStateException("can't read Sodium's " + path, e);
		}
	}

	/** Velo block code (vertex alpha) -> the pack's mc_Entity id, through representative block names. */
	private String entityTable() {
		String[][] names = {{}, {}, {"oak_leaves", "leaves"}, {"short_grass", "grass", "tall_grass"}, {"tall_grass", "large_fern", "short_grass"},
				{"water"}, {"lava"}, {"torch", "glowstone", "lantern"}, {"redstone_wire"}, {"glass"}};
		int water = id(new String[] {"water"});
		int[] ids = new int[32];
		for (int i = 0; i < 32; i++) {
			ids[i] = i < names.length ? id(names[i]) : i >= 16 ? water : -1;
		}
		StringBuilder b = new StringBuilder("const int VELO_ENTITY_IDS[32] = int[32](");
		for (int i = 0; i < 32; i++) {
			b.append(i == 0 ? "" : ", ").append(ids[i]);
		}
		return b.append(");\n").toString();
	}

	private int id(String[] names) {
		for (String n : names) {
			Integer v = pack.blockIds.get(n);
			if (v != null) {
				return v;
			}
		}
		return -1;
	}

	private String wrapVertex(String translated) {
		return TerrainWrapper.wrapVertex(translated, include("globals.glsl"), include("chunk_vertex.glsl"), entityTable());
	}

	List<String> describe() {
		return List.of(solid == null ? "no terrain program" : "terrain: " + solid.name(), water == null ? "" : "water: " + water.name());
	}
}
