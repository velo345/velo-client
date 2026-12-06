package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TerrainWrapper;
import net.veloclient.velo.shaderpack.TranslatedProgram;
import net.veloclient.velo.shaderpack.runtime.compat.CommandEncoder;
import net.veloclient.velo.shaderpack.runtime.compat.GpuBufferSlice;
import net.veloclient.velo.shaderpack.runtime.compat.MappableRingBuffer;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPass;
import net.veloclient.velo.shaderpack.runtime.compat.RenderSystem;
import net.veloclient.velo.vk.mc.SodiumTerrain;

/**
 * 26.1's pack terrain (twin of shaderpack/java/.../PackTerrain, 26.2): Sodium 0.8's chunks are drawn by Velo's Vulkan
 * renderer (vulkan/java261 SodiumTerrain), which takes the pack's wrapped terrain and water programs through
 * {@link SodiumTerrain.PackPrograms}: same vertex wrapper as 26.2 over Sodium 0.8's own includes (the vertex decoding has
 * the same names), drawn into the main colour + the pack's G-buffer targets at once (VeloVkExtras targets), the
 * pack's samplers and uniform blocks handed over by name. The game's projection is OpenGL's here (no reversed Z).
 */
final class PackTerrain implements ShaderPackTerrain.Hook, SodiumTerrain.PackPrograms {

	private final PackRenderer renderer;
	private final LoadedPack pack;
	private final TranslatedProgram solid;
	private final TranslatedProgram water;
	private final PackShadow shadow;
	private final Map<String, Kind> kinds = new HashMap<>();
	private boolean failed;
	private long clearedFrame = -1;
	private long translucentFrame = -1;
	/** The bindings of the pass being drawn (recorded through a compat RenderPass). */
	private final Map<String, Object> bindings = new HashMap<>();
	private final RenderPass recorder = RenderPass.recorder(bindings);

	private static final class Kind {
		final TranslatedProgram program;
		final boolean translucent;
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
		TranslatedProgram w = pack.geometryProgram("gbuffers_water");
		this.water = w != null ? w : solid;
		this.shadow = pack.geometryProgram("shadow") != null ? new PackShadow(renderer, pack) : null;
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

	/** Velo's Vulkan terrain compiles the programs itself, on first use. */
	void registerSources() {
		if (usable()) {
			SodiumTerrain.override = this;
			SodiumTerrain.overrideGeneration++;
		}
	}

	private Kind kind(TerrainRenderPass pass) {
		boolean translucent = pass.isTranslucent();
		String key = translucent ? "water" : pass.supportsFragmentDiscard() ? "cutout" : "solid";
		return kinds.computeIfAbsent(key, k -> new Kind(translucent ? water : solid, translucent));
	}

	// ---- SodiumTerrain.PackPrograms ----

	@Override
	public String[] sources(TerrainRenderPass pass, boolean shadowPass) {
		if (!usable()) {
			return null;
		}
		if (shadowPass) {
			if (shadow == null || !shadow.usable() || pass.isTranslucent()) {
				return null;
			}
			return shadow.sources(TerrainWrapper.wrapVertex(shadow.program().vertex(), globals(), chunkVertex(), entityTable(), true),
					pass.supportsFragmentDiscard());
		}
		Kind k = kind(pass);
		String vertex = TerrainWrapper.wrapVertex(k.program.vertex(), globals(), chunkVertex(), entityTable());
		vertex = loosePush(vertex);
		String fragment = Boolean.getBoolean("velo.packMcFragDepth") ? k.program.fragment()
				: TerrainWrapper.wrapFragmentDepth(k.program.fragment(), k.program.vertex());
		if (!k.translucent) {
			fragment = TerrainWrapper.wrapFragmentAlphaTest(fragment);
		}
		return new String[] {vertex, fragment};
	}

	/** Sodium 0.8's region offset and time are push constants of Velo's terrain (SodiumTerrain adds that block): the wrapper's own goes. */
	static String loosePush(String vertex) {
		return vertex.replace("layout(push_constant) uniform PC {\n    vec3 u_RegionOffset;\n    int u_CurrentTime;\n    uint u_RegionID;\n};\n",
				"uniform vec3 u_RegionOffset;\nuniform int u_CurrentTime;\n");
	}

	/** Sodium 0.8's vertex decoding (its compressed format is the only one it has: its own shaders get the define from Sodium). */
	private static String chunkVertex() {
		return "#define USE_VERTEX_COMPRESSION\n" + SodiumTerrain.include("chunk_vertex.glsl");
	}

	/** Sodium 0.8's matrices (loose uniforms: Velo's terrain moves them into its block) and the UV shrink. */
	private static String globals() {
		return SodiumTerrain.include("chunk_matrices.glsl") + "uniform vec2 u_TexCoordShrink;\n";
	}

	@Override
	public GpuTextureView[] begin(TerrainRenderPass pass, GpuTextureView color, GpuTextureView depth, boolean shadowPass) {
		if (!usable()) {
			return null;
		}
		if (shadowPass) {
			if (shadow == null || !shadow.usable() || pass.isTranslucent()) {
				return null;
			}
			try {
				bindings.clear();
				shadow.record(recorder);
				return shadow.targets();
			} catch (RuntimeException e) {
				shadow.fail(e);
				return null;
			}
		}
		Kind k = kind(pass);
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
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
			int[] outs = k.program.drawBuffers();
			GpuTextureView[] targets = new GpuTextureView[outs.length];
			for (int i = 0; i < outs.length; i++) {
				targets[i] = outs[i] == 0 ? color : renderer.writeViewForGeometry(outs[i]);
			}
			record(k, pass);
			return targets;
		} catch (RuntimeException e) {
			failed(pass, e);
			return null;
		}
	}

	private void record(Kind k, TerrainRenderPass pass) {
		bindings.clear();
		TranslatedProgram tp = k.program;
		if (k.ubo == null) {
			int size = Math.max(16, Std140.roundUp(tp.uniformBlockSize(), 16));
			k.ubo = new MappableRingBuffer(() -> "Velo shader pack terrain", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, size);
			k.extra = new MappableRingBuffer(() -> "Velo shader pack terrain extra", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
		}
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
			recorder.setUniform(TranslatedProgram.BLOCK_NAME, k.ubo.currentBuffer());
		}
		recorder.setUniform("VeloTerrainExtra", k.extra.currentBuffer());
		renderer.storage().bind(recorder, tp);
		var nearestMip = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
		for (SamplerDecl s : tp.samplers()) {
			switch (s.canonicalName()) {
				case "gtexture" -> recorder.bindTexture(s.name(), blockAtlas(), nearestMip);
				case "lightmap" -> recorder.bindTexture(s.name(), Minecraft.getInstance().gameRenderer.lightmap(),
						RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				case "normals" -> recorder.bindTexture(s.name(), renderer.flatNormalView(), nearestMip);
				case "specular" -> recorder.bindTexture(s.name(), renderer.blackView(), nearestMip);
				default -> renderer.bindForGeometry(recorder, s);
			}
		}
	}

	static GpuTextureView blockAtlas() {
		return Minecraft.getInstance().getTextureManager()
				.getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
	}

	@Override
	public Object binding(String name) {
		return bindings.get(name);
	}

	@Override
	public void failed(TerrainRenderPass pass, Throwable t) {
		if (SodiumTerrain.shadowPass) {
			if (shadow != null) {
				shadow.fail(t);
			}
			return;
		}
		if (!failed) {
			failed = true;
			if (SodiumTerrain.override == this) {
				SodiumTerrain.override = null;
				SodiumTerrain.overrideGeneration++;
			}
			VeloClient.LOGGER.error("Shader packs: the pack's terrain program failed - terrain back to the normal look", t);
		}
	}

	/** Fixed-function values the terrain program sees (as on 26.2). */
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

	/** Velo block code (vertex alpha) -> the pack's mc_Entity id, through representative block names. */
	private String entityTable() {
		String[][] names = {{}, {}, {"oak_leaves", "leaves"}, {"short_grass", "grass", "tall_grass"}, {"tall_grass", "large_fern", "short_grass"},
				{"water"}, {"lava"}, {"torch", "glowstone", "lantern"}, {"redstone_wire"}, {"glass"}};
		int waterId = id(new String[] {"water"});
		StringBuilder b = new StringBuilder("const int VELO_ENTITY_IDS[32] = int[32](");
		for (int i = 0; i < 32; i++) {
			int v = i < names.length ? id(names[i]) : i >= 16 ? waterId : -1;
			b.append(i == 0 ? "" : ", ").append(v);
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

	// ---- ShaderPackTerrain.Hook (26.2's Sodium hooks; Velo's Vulkan terrain doesn't call these) ----

	@Override
	public Object pipeline(Object terrainPass, Object original) {
		return original;
	}

	@Override
	public Object openPass(Object encoder, Object terrainPass, Object colorView, Object depthView) {
		return null;
	}

	@Override
	public void bind(Object renderPass, Object terrainPass, Object atlasView) {
	}

	PackShadow shadow() {
		return shadow;
	}

	// ---- the pack's shadow pass (VeloShadowSodiumMixin's 26.1 branch has Sodium draw its meshes once more) ----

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
		var main = Minecraft.getInstance().getMainRenderTarget();
		renderer.beginFrame(main.width, main.height);
		shadow.begin(RenderSystem.getDevice().createCommandEncoder(), projection, view);
		SodiumTerrain.shadowPass = true;
	}

	@Override
	public void shadowEnd(boolean ok) {
		SodiumTerrain.shadowPass = false;
		if (ok) {
			shadow.end();
		} else {
			shadow.fail(new IllegalStateException("shadow pass aborted"));
		}
	}

	List<String> describe() {
		return List.of(solid == null ? "no terrain program" : "terrain: " + solid.name(), water == null ? "" : "water: " + water.name());
	}

	void close() {
		if (shadow != null) {
			shadow.close();
		}
		if (SodiumTerrain.override == this) {
			SodiumTerrain.override = null;
			SodiumTerrain.overrideGeneration++;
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
}
