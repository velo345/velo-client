package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TranslatedProgram;
import net.veloclient.velo.shaderpack.UniformDecl;

/**
 * Runs a pack's screen passes (begin/prepare/deferred/composite/final) on 26.2's Vulkan renderer, right after the
 * level is drawn (before the hand). Built on blaze3d's own API - pipelines from our translated GLSL through
 * {@link GpuDevice#precompilePipeline(RenderPipeline, ShaderSource)}, multi-target render passes into our own colour
 * buffers - so the game's Vulkan backend does all the Vulkan work (barriers, descriptor sets, SPIR-V).
 *
 * <p>Per frame: convert Minecraft's reversed-Z depth into the GL convention packs expect ({@code depthtex0..2}),
 * copy the frame into {@code colortex0}, run every pass with its {@code VeloPackUniforms} block, write the final
 * pass (or {@code colortex0}) back into the main target. Buffers are double-buffered and flipped after a pass writes
 * them, the way packs expect ("ping-pong").
 *
 * <p>Everything that can fail does so in {@link #create} or throws out of {@link #render}; the caller turns the pack
 * off on the first exception.
 */
public final class PackRenderer implements AutoCloseable {

	private static int generation;

	private final LoadedPack pack;
	private final String prefix;
	private final Map<Identifier, String> sources = new HashMap<>();
	private final ShaderSource shaderSource = PackGpu.source(sources::get);
	private final List<PassState> passes = new ArrayList<>();
	private final PackUniformValues values;
	private final Map<Integer, Buffer> buffers = new HashMap<>();

	private RenderPipeline depthPipeline;
	/** Hand depth (drawn after the level, depth cleared) merged into depthtex0/1 in the pack convention. */
	private RenderPipeline handDepthPipeline;
	private MappableRingBuffer handUbo;
	private GpuTexture hand0Tex, hand1Tex;
	private GpuTextureView hand0View, hand1View;
	private long handMergedFrame = -1;
	/** Between the end of the level and the composite passes: the hand is being drawn (gbuffers_hand). */
	private boolean handPhase;
	private boolean handDrawn;
	private boolean compositePending;
	private long afterHandFallbacks;
	private RenderPipeline copyPipeline;
	private RenderPipeline copyToMainPipeline;
	private RenderPipeline copyAlphaPipeline;
	private MappableRingBuffer depthUbo;
	private MappableRingBuffer depthUbo1;
	private GpuTexture depth1Tex;
	private GpuTextureView depth1View;
	private long depth1Frame = -1;
	private GpuTexture depthTex;
	private GpuTextureView depthView;
	private GpuTexture noise;
	private GpuTextureView noiseView;
	private GpuTexture white;
	private GpuTextureView whiteView;
	private GpuTexture black;
	private GpuTextureView blackView;
	private GpuTexture flatNormal;
	private GpuTextureView flatNormalView;
	/** The pack's custom textures (texture.noise, texture.<stage>.<buffer>) by slot. */
	private final Map<String, GpuTexture> customTextures = new HashMap<>();
	private final Map<String, GpuTextureView> customViews = new HashMap<>();
	private int width = -1, height = -1;
	private boolean hasFinal;
	private long frame;
	private long clearedFrame = -1;
	private PackTerrain terrain;
	private PackEntities entities;
	/** Between the first terrain pass and the end of the level: world draws of entities may use the pack's programs. */
	private boolean levelActive;
	private long begunFrame = -1;
	/** Dev: -Dvelo.packView=<buffer>@<pass|gbuffers|end> shows that colortex as it was at that point (pack debugging). */
	private GpuTexture viewTex;
	private GpuTextureView viewTexView;
	private boolean viewTaken;

	/** One colortex buffer: two textures, read from {@code current}, written to the other one. */
	private static final class Buffer {
		final int index;
		final GpuFormat format;
		final float[] clear;
		final boolean clearEachFrame;
		final GpuTexture[] tex = new GpuTexture[2];
		final GpuTextureView[] view = new GpuTextureView[2];
		int current;
		/** Its size: the screen's unless the pack sets size.buffer.colortex<n> (pixels, or a scale with a '.'). */
		int w;
		int h;

		Buffer(int index, GpuFormat format, float[] clear, boolean clearEachFrame) {
			this.index = index;
			this.format = format;
			this.clear = clear;
			this.clearEachFrame = clearEachFrame;
		}
	}

	private static final class PassState {
		final LoadedPack.Pass pass;
		final RenderPipeline pipeline;
		final MappableRingBuffer ubo;
		final int[] outputs;
		/** A compute program: created on its first dispatch (render thread); failed = never again. */
		PackCompute compute;
		boolean computeFailed;

		PassState(LoadedPack.Pass pass, RenderPipeline pipeline, MappableRingBuffer ubo, int[] outputs) {
			this.pass = pass;
			this.pipeline = pipeline;
			this.ubo = ubo;
			this.outputs = outputs;
		}
	}

	/** colortex buffers some program uses as colorimg<n> (storage images). */
	private final java.util.Set<Integer> storageBuffers = new java.util.HashSet<>();
	private final PackImages images;
	private final PackStorageBuffers storage;

	private PackRenderer(LoadedPack pack) {
		this.pack = pack;
		this.storage = new PackStorageBuffers(pack);
		this.images = new PackImages(pack, i -> {
			Buffer b = buffer(i);
			return b.view[b.current];
		});
		this.prefix = "shaderpack/g" + (++generation) + "/";
		this.values = new PackUniformValues(pack);
	}

	/** Builds and compiles everything (render thread). Throws with a readable message if any pipeline doesn't compile. */
	public static PackRenderer create(LoadedPack pack) {
		PackRenderer r = new PackRenderer(pack);
		try {
			r.build();
		} catch (RuntimeException e) {
			r.close();
			throw e;
		}
		return r;
	}

	private Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("velo-client", prefix + path.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_"));
	}

	private void build() {
		GpuDevice device = RenderSystem.getDevice();
		// internal passes: depth conversion and plain copies
		depthPipeline = pipeline("velo_depth", INTERNAL_VERTEX, DEPTH_FRAGMENT, List.of("McDepth"), true, new GpuFormat[] {GpuFormat.R32_FLOAT});
		depthUbo = new MappableRingBuffer(() -> "Velo shader pack depth", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 160);
		depthUbo1 = new MappableRingBuffer(() -> "Velo shader pack depth 1", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 160);
		handDepthPipeline = pipeline("velo_hand_depth", INTERNAL_VERTEX, HAND_DEPTH_FRAGMENT, List.of("WorldGl", "McHand"), true,
				new GpuFormat[] {GpuFormat.R32_FLOAT});
		handUbo = new MappableRingBuffer(() -> "Velo shader pack hand depth", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 160);
		for (LoadedPack.Pass p : pack.passes) {
			TranslatedProgram tp = p.program();
			for (SamplerDecl s : tp.samplers()) {
				if (s.originalName().startsWith("colorimg")) {
					storageBuffers.add(Integer.parseInt(s.originalName().substring(8)));
				}
			}
			if (p.compute() != null) {
				MappableRingBuffer ubo = tp.uniformBlockSize() > 0 ? new MappableRingBuffer(() -> "Velo shader pack " + p.name(),
						GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, Std140.roundUp(tp.uniformBlockSize(), 16)) : null;
				passes.add(new PassState(p, null, ubo, new int[0]));
				continue;
			}
			boolean isFinal = p.name().equals("final");
			hasFinal |= isFinal;
			int[] outs = isFinal ? new int[] {-1} : tp.drawBuffers();
			GpuFormat[] formats = new GpuFormat[outs.length];
			for (int i = 0; i < outs.length; i++) {
				formats[i] = outs[i] < 0 ? mainFormat() : buffer(outs[i]).format;
			}
			List<String> samplerNames = new ArrayList<>();
			for (SamplerDecl s : tp.samplers()) {
				samplerNames.add(s.name());
				String c = s.canonicalName();
				if (c.startsWith("colortex")) {
					buffer(Integer.parseInt(c.substring(8)));
				}
			}
			RenderPipeline pipeline = pipeline(p.name(), tp.vertex(), tp.fragment(), samplerNames, tp.uniformBlockSize() > 0, formats, tp);
			MappableRingBuffer ubo = tp.uniformBlockSize() > 0 ? new MappableRingBuffer(() -> "Velo shader pack " + p.name(),
					GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, Std140.roundUp(tp.uniformBlockSize(), 16)) : null;
			passes.add(new PassState(p, pipeline, ubo, outs));
		}
		buffer(0);
		copyPipeline = pipeline("velo_copy", INTERNAL_VERTEX, COPY_FRAGMENT, List.of("Src"), false, new GpuFormat[] {buffer(0).format});
		copyToMainPipeline = pipeline("velo_copy_main", INTERNAL_VERTEX, COPY_FRAGMENT, List.of("Src"), false, new GpuFormat[] {mainFormat()});
		if (System.getProperty("velo.packView") != null) {
			copyAlphaPipeline = pipeline("velo_copy_alpha", INTERNAL_VERTEX, COPY_ALPHA_FRAGMENT, List.of("Src"), false, new GpuFormat[] {mainFormat()});
		}
		makeConstantTextures(device);
		PackTerrain t = PackGpu.GEOMETRY ? new PackTerrain(this, pack) : null;
		terrain = t != null && t.usable() ? t : null;
		if (terrain != null) {
			terrain.registerSources();
		}
		if (terrain != null && !Boolean.getBoolean("velo.packNoEntities")) {
			PackEntities e = new PackEntities(this, pack, terrain);
			if (e.usable()) {
				entities = e;
			} else {
				e.close();
			}
		}
		// compiled later: finishCompile() (the SPIR-V is made off-thread first, see ShaderPackModule)
		toCompile.addAll(allPipelines());
		if (entities != null) {
			entityPipelines.addAll(entities.pipelines());
			toCompile.addAll(entityPipelines);
		}
		// the terrain draws before the first screen pass: give it this frame's values already
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		values.update(Minecraft.getInstance(), main.width, main.height);
	}

	private final java.util.ArrayDeque<RenderPipeline> toCompile = new java.util.ArrayDeque<>();
	private final java.util.Set<RenderPipeline> entityPipelines = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

	/** Every source of this pack's pipelines by id ({@code ..._v} vertex, {@code ..._f} fragment) - for the off-thread compile. */
	public Map<Identifier, String> sources() {
		return Map.copyOf(sources);
	}

	/**
	 * Creates the pipelines (render thread), at most {@code budgetNanos} of work per call; true when all are done. A
	 * screen pass that doesn't compile throws (the pack can't run); an entity pipeline that doesn't stays vanilla.
	 */
	public boolean finishCompile(long budgetNanos) {
		GpuDevice device = RenderSystem.getDevice();
		long start = System.nanoTime();
		PackGpu.startAll(toCompile, shaderSource);
		while (!toCompile.isEmpty()) {
			RenderPipeline p = toCompile.poll();
			if (!PackGpu.ready(p)) {
				toCompile.addFirst(p);
				break;
			}
			long t = System.nanoTime();
			boolean valid = PackGpu.compile(p, shaderSource);
			t = System.nanoTime() - t;
			if (t > slowestPipelineNanos) {
				// diagnostics: the slowest single pipeline (the first pick of a big pack in a session: one ~1-2 s step)
				slowestPipelineNanos = t;
				slowestPipeline = p.getLocation().getPath();
			}
			if (!valid) {
				if (entityPipelines.contains(p) && entities != null) {
					entities.drop(p);
				} else {
					throw new IllegalStateException("pipeline " + p.getLocation() + " doesn't compile (see the log above)");
				}
			}
			if (System.nanoTime() - start > budgetNanos) {
				break;
			}
		}
		if (toCompile.isEmpty() && entities != null) {
			entities.logReady();
			if (!entities.usable()) {
				entities.close();
				entities = null;
			}
		}
		return toCompile.isEmpty();
	}

	private long slowestPipelineNanos;
	private String slowestPipeline = "-";

	/** Diagnostics for the ready log: the slowest pipeline and how long it took. */
	public String slowestPipeline() {
		return slowestPipeline + " " + slowestPipelineNanos / 1_000_000 + " ms";
	}

	public int pipelinesLeft() {
		return toCompile.size();
	}

	/** The pack's entity programs (null: none usable). */
	PackEntities entities() {
		return entities;
	}

	boolean levelActive() {
		return levelActive;
	}

	Identifier pipelineId(String name) {
		return id(name);
	}

	GpuTextureView whiteView() {
		return whiteView;
	}

	/** The pack's terrain programs on Sodium (null: the pack has none). */
	PackTerrain terrain() {
		return terrain;
	}

	long frameIndex() {
		return frame;
	}

	void ensureBuffer(int index) {
		buffer(index);
	}

	void resizeTo(int w, int h) {
		resize(w, h);
	}

	GpuFormat bufferFormat(int index) {
		return buffer(index).format;
	}

	/**
	 * Buffers the running geometry program both writes and samples (water reading the opaque scene it draws over):
	 * Vulkan can't sample an attachment of the same pass, so they read a copy in the other texture of the pair.
	 */
	private final java.util.Set<Integer> geometryReadsCopy = new java.util.HashSet<>();

	void prepareGeometryReads(CommandEncoder encoder, TranslatedProgram program) {
		geometryReadsCopy.clear();
		for (SamplerDecl s : program.samplers()) {
			String c = s.canonicalName();
			if (!c.startsWith("colortex")) {
				continue;
			}
			int index = Integer.parseInt(c.substring(8));
			if (index == 0 || geometryReadsCopy.contains(index)) {
				continue;
			}
			for (int out : program.drawBuffers()) {
				if (out == index) {
					Buffer b = buffers.get(index);
					if (b != null && b.tex[b.current] != null) {
						encoder.copyTextureToTexture(b.tex[b.current], b.tex[1 - b.current], 0, 0, 0, 0, 0, b.w, b.h);
						geometryReadsCopy.add(index);
					}
				}
			}
		}
	}

	void endGeometryReads() {
		geometryReadsCopy.clear();
	}

	/** Geometry programs write the read side of a buffer (the screen passes read what they wrote). */
	GpuTextureView writeViewForGeometry(int index) {
		Buffer b = buffer(index);
		return b.view[b.current];
	}

	/** Clears this frame's buffers before the first geometry pass (the screen passes then don't clear them again). */
	void clearBuffers(CommandEncoder encoder) {
		trace("clearBuffers");
		for (Buffer b : buffers.values()) {
			if (b.clearEachFrame && b.index != 0 && b.tex[b.current] != null) {
				clear(encoder, b, b.current);
			}
		}
		clearedFrame = frame;
	}

	org.joml.Matrix4f glProjection() {
		return values.glProjection;
	}

	double[] value(String name) {
		double[] v = values.get(name);
		return v == null ? new double[16] : v;
	}

	private GpuTexture emptyVolume;
	private GpuTextureView emptyVolumeView;

	private GpuTextureView emptyVolumeView() {
		if (emptyVolume == null) {
			emptyVolume = PackVk.createTexture("Velo shader pack empty volume", GpuFormat.RGBA8_UNORM, 1, 1, 2, false, 0);
			emptyVolumeView = RenderSystem.getDevice().createTextureView(emptyVolume);
			java.nio.ByteBuffer zero = org.lwjgl.system.MemoryUtil.memCalloc(8);
			PackVk.upload(emptyVolume, zero, 1, 1, 2);
			org.lwjgl.system.MemoryUtil.memFree(zero);
		}
		return emptyVolumeView;
	}

	GpuTextureView flatNormalView() {
		return flatNormalView;
	}

	GpuTextureView blackView() {
		return blackView;
	}

	ShaderSource shaderSource() {
		return shaderSource;
	}

	String generationPath() {
		return prefix.substring("shaderpack/".length());
	}

	/** vec4(width, height, 0, 0) at that offset (VeloTerrainExtra.VeloScreen). */
	void writeScreen(java.nio.ByteBuffer data, int offset) {
		data.putFloat(offset, width).putFloat(offset + 4, height).putFloat(offset + 8, 0f).putFloat(offset + 12, 0f);
	}

	PackStorageBuffers storage() {
		return storage;
	}

	private final List<String> geometryLocations = new ArrayList<>();

	/** A pipeline built from a program with a geometry stage gets it (VeloShadersVkGeometryMixin, by location). */
	void registerGeometry(Identifier location, TranslatedProgram tp) {
		if (tp.geometry() != null) {
			net.veloclient.velo.client.modules.rendering.PackVulkan.GEOMETRY.put(location.toString(), tp.geometry());
			geometryLocations.add(location.toString());
		}
	}

	Identifier registerSource(String name, String source) {
		Identifier i = id(name);
		sources.put(i, source);
		return i;
	}

	void bindForGeometry(RenderPass pass, SamplerDecl s) {
		bindForGeometry(pass, s, "gbuffers");
	}

	void bindForGeometry(RenderPass pass, SamplerDecl s, String stage) {
		bind(pass, s, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), stage);
	}

	/** The pass's stage for custom textures: deferred, composite (final too), prepare, begin. */
	private static String stageOf(String passName) {
		String base = passName.replaceAll("(\\d*)(_[a-z])?(\\.csh)?$", "");
		return base.equals("final") ? "composite" : base;
	}

	/** A custom texture of the pack for this stage and canonical sampler name, bound with its .mcmeta filtering. */
	/** Where a resolved texture goes: a render pass, or a compute dispatch's descriptor list. */
	interface BindTarget {
		void bindTexture(String name, GpuTextureView view, GpuSampler sampler);
	}

	private boolean bindCustom(BindTarget pass, SamplerDecl s, String stage) {
		String c = s.canonicalName();
		String slot = c.equals("noisetex") && !customViews.containsKey(stage + ".noisetex") ? "noise" : stage + "." + c;
		if (!customViews.containsKey(slot) && customViews.containsKey("custom." + s.originalName())) {
			slot = "custom." + s.originalName();
		}
		GpuTextureView view = customViews.get(slot);
		if (view == null) {
			return false;
		}
		LoadedPack.CustomTexture t = pack.textures.get(slot);
		// a 3D texture only for a sampler3D, a 2D one never for it (Photon: texture.composite.colortex0 is a 3D noise, while the
		// stage's sampler2D colortex0 still wants the colour buffer) - a mismatched view reads black on Vulkan
		boolean volume = t.raw() != null && t.raw().dims() == 3;
		if (volume != s.glslType().endsWith("3D")) {
			return false;
		}
		FilterMode filter = t.blur() ? FilterMode.LINEAR : FilterMode.NEAREST;
		GpuSampler sampler = t.clamp() ? RenderSystem.getSamplerCache().getClampToEdge(filter) : RenderSystem.getSamplerCache().getRepeat(filter);
		pass.bindTexture(s.name(), view, sampler);
		return true;
	}

	void writeUniforms(ByteBuffer data, List<UniformDecl> uniforms, Map<String, double[]> overrides) {
		for (UniformDecl u : uniforms) {
			double[] v = overrides.containsKey(u.name()) ? overrides.get(u.name()) : values.get(u.name());
			int n = Math.max(1, u.arrayLength());
			int stride = u.arrayLength() > 0 ? Std140.arrayStride(u.glslType()) : 0;
			for (int e = 0; e < n; e++) {
				write(data, u.offset() + e * stride, u.glslType(), v, e);
			}
		}
	}

	private List<RenderPipeline> allPipelines() {
		List<RenderPipeline> all = new ArrayList<>();
		all.add(depthPipeline);
		all.add(handDepthPipeline);
		all.add(copyPipeline);
		all.add(copyToMainPipeline);
		if (copyAlphaPipeline != null) {
			all.add(copyAlphaPipeline);
		}
		for (PassState p : passes) {
			if (p.pipeline != null) {
				all.add(p.pipeline);
			}
		}
		return all;
	}

	private static GpuFormat mainFormat() {
		return PackGpu.mainFormat();
	}

	private RenderPipeline pipeline(String name, String vertex, String fragment, List<String> samplers, boolean ubo, GpuFormat[] outputs) {
		return pipeline(name, vertex, fragment, samplers, ubo, outputs, null);
	}

	private RenderPipeline pipeline(String name, String vertex, String fragment, List<String> samplers, boolean ubo, GpuFormat[] outputs,
			TranslatedProgram tp) {
		Identifier vs = id(name + "_v");
		Identifier fs = id(name + "_f");
		sources.put(vs, vertex);
		sources.put(fs, fragment);
		BindGroupLayout.Builder layout = BindGroupLayout.builder();
		for (String s : samplers) {
			PackGpu.withSampler(layout, s);
		}
		if (ubo) {
			layout.withUniform(name.startsWith("velo_depth") ? "VeloDepthConv" : name.startsWith("velo_hand_depth") ? "VeloHandConv"
					: TranslatedProgram.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
		}
		if (tp != null) {
			PackStorageBuffers.declare(layout, tp);
			registerGeometry(id(name), tp);
		}
		RenderPipeline.Builder b = RenderPipeline.builder()
				.withLocation(id(name))
				.withVertexShader(vs)
				.withFragmentShader(fs)
				.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
				.withCull(false)
				.withBindGroupLayout(layout.build());
		for (int i = 0; i < outputs.length; i++) {
			b.withColorTargetState(i, new ColorTargetState(Optional.empty(), outputs[i], ColorTargetState.WRITE_ALL));
		}
		return b.build();
	}

	private Buffer buffer(int index) {
		Buffer existing = buffers.get(index);
		if (existing != null) {
			return existing;
		}
		Buffer created = buffers.computeIfAbsent(index, i -> {
			String formatName = pack.formats.get("colortex" + i);
			GpuFormat format = PackFormats.gpuFormat(formatName);
			String clearConst = pack.constants.get("colortex" + i + "Clear");
			boolean clearEachFrame = clearConst == null || !clearConst.trim().equals("false");
			// the pack conventions: colortex1 (gdepth) starts at 1.0, everything else at 0
			float[] clear = PackFormats.clearColor(pack.constants.get("colortex" + i + "ClearColor"), i == 1 ? 1f : 0f);
			return new Buffer(i, format, clear, clearEachFrame);
		});
		if (width > 0) {
			// a buffer first used after the textures exist (the terrain program's targets)
			allocate(created);
		}
		return created;
	}

	private void allocate(Buffer b) {
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC;
		b.w = width;
		b.h = height;
		String size = pack.properties.get("size.buffer.colortex" + b.index);
		if (size != null && !Boolean.getBoolean("velo.packNoSizeBuffer")) {
			String[] v = size.trim().split("\\s+");
			try {
				boolean scale = v[0].contains(".") || v[1].contains(".");
				b.w = Math.max(1, scale ? Math.round(width * Float.parseFloat(v[0])) : Integer.parseInt(v[0]));
				b.h = Math.max(1, scale ? Math.round(height * Float.parseFloat(v[1])) : Integer.parseInt(v[1]));
			} catch (RuntimeException e) {
				b.w = width;
				b.h = height;
			}
		}
		for (int i = 0; i < 2; i++) {
			// colorimg<n>: the buffer is also a storage image
			b.tex[i] = storageBuffers.contains(b.index)
					? PackVk.createTexture("Velo shader pack colortex" + b.index, b.format, b.w, b.h, 1, true, GpuTexture.USAGE_RENDER_ATTACHMENT)
					: device.createTexture("Velo shader pack colortex" + b.index, usage, b.format, b.w, b.h, 1, 1);
			b.view[i] = device.createTextureView(b.tex[i]);
			clear(device.createCommandEncoder(), b, i);
		}
	}

	private void makeConstantTextures(GpuDevice device) {
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST;
		CommandEncoder encoder = device.createCommandEncoder();
		white = device.createTexture("Velo shader pack white", usage, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
		whiteView = device.createTextureView(white);
		black = device.createTexture("Velo shader pack black", usage, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
		blackView = device.createTextureView(black);
		try (NativeImage w = new NativeImage(1, 1, false); NativeImage k = new NativeImage(1, 1, false)) {
			w.setPixel(0, 0, 0xFFFFFFFF);
			k.setPixel(0, 0, 0xFF000000);
			encoder.writeToTexture(white, w);
			encoder.writeToTexture(black, k);
		}
		int size = 256;
		try {
			String c = pack.constants.get("noiseTextureResolution");
			if (c != null) {
				size = Math.max(16, Math.min(2048, Integer.parseInt(c.trim())));
			}
		} catch (NumberFormatException ignored) {
			// default size
		}
		flatNormal = device.createTexture("Velo shader pack flat normal", usage, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
		flatNormalView = device.createTextureView(flatNormal);
		try (NativeImage f = new NativeImage(1, 1, false)) {
			f.setPixel(0, 0, 0xFFFF8080); // ARGB: normal (0.5, 0.5, 1), no height
			encoder.writeToTexture(flatNormal, f);
		}
		noise = device.createTexture("Velo shader pack noise", usage, GpuFormat.RGBA8_UNORM, size, size, 1, 1);
		noiseView = device.createTextureView(noise);
		java.util.Random random = new java.util.Random(0x5eed);
		try (NativeImage n = new NativeImage(size, size, false)) {
			for (int y = 0; y < size; y++) {
				for (int x = 0; x < size; x++) {
					n.setPixel(x, y, random.nextInt());
				}
			}
			encoder.writeToTexture(noise, n);
		}
		for (Map.Entry<String, LoadedPack.CustomTexture> e : pack.textures.entrySet()) {
			LoadedPack.CustomTexture ct = e.getValue();
			if (ct.raw() != null) {
				try {
					GpuTexture t = PackTextures.uploadRaw("Velo shader pack " + ct.path(), ct.raw());
					customTextures.put(e.getKey(), t);
					customViews.put(e.getKey(), device.createTextureView(t));
				} catch (RuntimeException ex) {
					VeloClient.LOGGER.warn("Shader packs: raw texture {} ({}) couldn't be loaded: {}", e.getKey(), ct.path(), ex.toString());
				}
				continue;
			}
			byte[] png = ct.png();
			if (ct.resource() != null) {
				try (var in = Minecraft.getInstance().getResourceManager().open(Identifier.parse(ct.resource()))) {
					png = in.readAllBytes();
				} catch (java.io.IOException | RuntimeException ex) {
					VeloClient.LOGGER.warn("Shader packs: game texture {} ({}) couldn't be loaded: {}", e.getKey(), ct.resource(), ex.toString());
					continue;
				}
			}
			try (NativeImage image = NativeImage.read(png)) {
				GpuTexture t = device.createTexture("Velo shader pack " + ct.path(), usage, GpuFormat.RGBA8_UNORM, image.getWidth(),
						image.getHeight(), 1, 1);
				encoder.writeToTexture(t, image);
				customTextures.put(e.getKey(), t);
				customViews.put(e.getKey(), device.createTextureView(t));
			} catch (java.io.IOException | RuntimeException ex) {
				VeloClient.LOGGER.warn("Shader packs: custom texture {} ({}) couldn't be loaded: {}", e.getKey(), e.getValue().path(), ex.toString());
			}
		}
	}

	private void resize(int w, int h) {
		if (w == width && h == height) {
			return;
		}
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC;
		closeSized();
		width = w;
		height = h;
		depthTex = device.createTexture("Velo shader pack depthtex", usage, GpuFormat.R32_FLOAT, w, h, 1, 1);
		depthView = device.createTextureView(depthTex);
		depth1Tex = device.createTexture("Velo shader pack depthtex1", usage, GpuFormat.R32_FLOAT, w, h, 1, 1);
		depth1View = device.createTextureView(depth1Tex);
		hand0Tex = device.createTexture("Velo shader pack depthtex0 + hand", usage, GpuFormat.R32_FLOAT, w, h, 1, 1);
		hand0View = device.createTextureView(hand0Tex);
		hand1Tex = device.createTexture("Velo shader pack depthtex1 + hand", usage, GpuFormat.R32_FLOAT, w, h, 1, 1);
		hand1View = device.createTextureView(hand1Tex);
		for (Buffer b : buffers.values()) {
			allocate(b);
		}
	}

	private static void clear(CommandEncoder encoder, Buffer b, int i) {
		encoder.clearColorTexture(b.tex[i], new org.joml.Vector4f(b.clear[0], b.clear[1], b.clear[2], b.clear[3]));
	}

	private long valuesFrame = -1;
	private long stagesFrame = -1;
	private final java.util.Set<String> ranStages = new java.util.HashSet<>();

	private void ensurePipelines(GpuDevice device) {
		// after a resource reload the device's pipeline cache is empty: put ours back (a map lookup when present)
		for (RenderPipeline p : allPipelines()) {
			if (!PackGpu.compile(p, shaderSource)) {
				throw new IllegalStateException("pipeline " + p.getLocation() + " no longer compiles");
			}
		}
		if (entities != null) {
			for (RenderPipeline p : entities.pipelines()) {
				if (!PackGpu.compile(p, shaderSource)) {
					entities.drop(p);
				}
			}
		}
	}

	/** This frame's sizes and uniform values (the shadow pass runs before anything else of the frame). */
	void beginFrame(int w, int h) {
		beginFrameIfNeeded(w, h);
	}

	private void beginFrameIfNeeded(int w, int h) {
		resize(w, h);
		if (images.any()) {
			images.ensure(width, height);
		}
		storage.ensure(width, height);
		if (valuesFrame != frame) {
			valuesFrame = frame;
			values.update(Minecraft.getInstance(), width, height);
		}
		if (stagesFrame != frame) {
			stagesFrame = frame;
			ranStages.clear();
			if (images.any()) {
				images.clearForFrame();
			}
			viewTaken = false;
		}
	}

	/**
	 * Before the first terrain pass of a frame (Sodium hasn't opened its pass yet): clear the G-buffer, run the
	 * pack's begin/prepare passes - packs expect them before their geometry.
	 */
	void beforeTerrain(CommandEncoder encoder, int w, int h) {
		// once per frame: the pack's sky programs (before the terrain) or the first terrain pass, whichever comes first
		if (begunFrame == frame) {
			return;
		}
		begunFrame = frame;
		GpuDevice device = RenderSystem.getDevice();
		ensurePipelines(device);
		beginFrameIfNeeded(w, h);
		clearBuffers(encoder);
		runStage(encoder, null, "begin", "shadowcomp", "prepare");
		levelActive = true;
	}

	/**
	 * Before the translucent terrain: depthtex1 = the depth without translucents, the pack's deferred passes on the
	 * opaque world (colortex0 = the main target there and back again, so water draws over the deferred result).
	 */
	void beforeTranslucent(CommandEncoder encoder, GpuTextureView mainColor, GpuTextureView mainDepth) {
		trace("beforeTranslucent");
		GpuDevice device = RenderSystem.getDevice();
		beginFrameIfNeeded(mainColor.getWidth(0), mainColor.getHeight(0));
		GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		convertDepth(encoder, device, mainDepth, depth1View, depthUbo1);
		depth1Frame = frame;
		debugPoint(encoder, "gbuffers", mainColor);
		if (!hasStage("deferred")) {
			return;
		}
		Buffer color = buffers.get(0);
		copy(encoder, copyPipeline, mainColor, color.view[color.current], nearest);
		runStage(encoder, mainColor, "deferred");
		copy(encoder, copyToMainPipeline, color.view[color.current], mainColor, nearest);
	}

	private boolean hasStage(String prefix) {
		for (PassState ps : passes) {
			if (ps.pass.name().startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}

	private void copy(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView from, GpuTextureView to, GpuSampler sampler) {
		try (RenderPass pass = descriptor("copy", to).open(encoder)) {
			PackGpu.setPipeline(pass, pipeline);
			PackGpu.bindTexture(pass, "Src", from, sampler);
			pass.draw(3, 1, 0, 0);
		}
	}

	private void convertDepth(CommandEncoder encoder, GpuDevice device, GpuTextureView mcDepth, GpuTextureView out, MappableRingBuffer ubo) {
		ubo.rotate();
		try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
			ByteBuffer data = view.data().order(ByteOrder.nativeOrder());
			values.mcProjection.invert(new org.joml.Matrix4f()).get(0, data);
			values.glProjection.get(64, data);
			boolean reversed = values.mcProjection.m22() > 0f;
			boolean zeroToOne = device.getDeviceInfo().isZZeroToOne();
			data.putFloat(128, reversed ? 1f : 0f);
			data.putFloat(132, zeroToOne ? 1f : 0f);
		}
		try (RenderPass pass = descriptor("depth", out).open(encoder)) {
			PackGpu.setPipeline(pass, depthPipeline);
			pass.setUniform("VeloDepthConv", ubo.currentBuffer());
			PackGpu.bindTexture(pass, "McDepth", mcDepth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			pass.draw(3, 1, 0, 0);
		}
	}

	// Dev: -Dvelo.packTrace=true logs the order of one frame (300): stages, buffer sides, geometry reads
	private static final boolean TRACE = Boolean.getBoolean("velo.packTrace");

	void trace(String what) {
		if (TRACE && frame == 300) {
			StringBuilder sides = new StringBuilder();
			for (Buffer b : buffers.values()) {
				sides.append(' ').append(b.index).append(':').append(b.current);
			}
			VeloClient.LOGGER.info("Shader packs trace: {} |{}", what, sides);
		}
	}

	/** Runs the passes whose names start with one of the prefixes and haven't run this frame (all when prefixes is empty). */
	private void runStage(CommandEncoder encoder, GpuTextureView mainColor, String... prefixes) {
		GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		for (PassState ps : passes) {
			String name = ps.pass.name();
			if (ranStages.contains(name)) {
				continue;
			}
			boolean match = prefixes.length == 0;
			for (String p : prefixes) {
				match |= name.startsWith(p);
			}
			if (!match) {
				continue;
			}
			ranStages.add(name);
			TranslatedProgram tp = ps.pass.program();
			if (ps.pass.compute() != null) {
				runCompute(ps, tp);
				continue;
			}
			if (ps.ubo != null) {
				ps.ubo.rotate();
				try (GpuBufferSlice.MappedView view = ps.ubo.currentBuffer().map(false, true)) {
					writeUniforms(view.data().order(ByteOrder.nativeOrder()), tp.uniforms());
				}
			}
			PackGpu.Desc d = PackGpu.desc(() -> "Velo shader pack " + name);
			int areaW = width;
			int areaH = height;
			for (int out : ps.outputs) {
				if (out < 0) {
					d.withColorAttachment(mainColor);
				} else {
					Buffer b = buffers.get(out);
					d.withColorAttachment(b.view[1 - b.current]);
					// a pass drawing into sized buffers covers their size (all its targets must hold the area)
					areaW = Math.min(areaW, b.w);
					areaH = Math.min(areaH, b.h);
				}
			}
			d.withRenderArea(new RenderPass.RenderArea(0, 0, areaW, areaH));
			try (RenderPass pass = d.open(encoder)) {
				PackGpu.setPipeline(pass, ps.pipeline);
				if (ps.ubo != null) {
					pass.setUniform(TranslatedProgram.BLOCK_NAME, ps.ubo.currentBuffer());
				}
				storage.bind(pass, tp);
				String stage = stageOf(name);
				for (SamplerDecl s : tp.samplers()) {
					bind(pass, s, linear, nearest, stage);
				}
				pass.draw(Boolean.getBoolean("velo.packTriangle") ? 3 : 6, 1, 0, 0); // velo_quadUV: two triangles
			}
			for (int out : ps.outputs) {
				if (out >= 0) {
					Buffer b = buffers.get(out);
					b.current = 1 - b.current;
				}
			}
			// flip.<pass>.colortex<n> = true: the pack swaps a buffer it did not draw into
			for (Buffer b : buffers.values()) {
				if ("true".equals(pack.properties.get("flip." + name + ".colortex" + b.index)) && !contains(ps.outputs, b.index)) {
					b.current = 1 - b.current;
				}
			}
			trace("ran " + name);
			debugPoint(encoder, name);
		}
	}

	private static boolean contains(int[] a, int v) {
		for (int x : a) {
			if (x == v) return true;
		}
		return false;
	}

	/** A compute program of the stage: its uniforms, samplers and images, one dispatch. */
	private void runCompute(PassState ps, TranslatedProgram tp) {
		if (ps.computeFailed) {
			return;
		}
		try {
			if (ps.compute == null) {
				ps.compute = PackCompute.create(ps.pass.name(), tp, ps.pass.compute());
			}
			if (ps.ubo != null) {
				ps.ubo.rotate();
				try (GpuBufferSlice.MappedView view = ps.ubo.currentBuffer().map(false, true)) {
					writeUniforms(view.data().order(ByteOrder.nativeOrder()), tp.uniforms());
				}
			}
			Map<String, GpuTextureView> views = new HashMap<>();
			Map<String, GpuSampler> samplers = new HashMap<>();
			GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
			GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
			String stage = stageOf(ps.pass.name());
			for (SamplerDecl s : tp.samplers()) {
				bind((n, v, smp) -> {
					views.put(n, v);
					samplers.put(n, smp);
				}, s, linear, nearest, stage);
			}
			ps.compute.dispatch(views, samplers, ps.ubo == null ? null : ps.ubo.currentBuffer(), storage.byName(tp), width, height);
			trace("ran " + ps.pass.name());
		} catch (RuntimeException e) {
			ps.computeFailed = true;
			VeloClient.LOGGER.error("Shader packs: compute program {} failed - skipped from now on", ps.pass.name(), e);
		}
	}

	/** Dev view: copies the chosen buffer when the frame reaches the chosen point. */
	private void debugPoint(CommandEncoder encoder, String point) {
		debugPoint(encoder, point, null);
	}

	/** {@code main}: the game's colour target at that point ("m@..." views it - the terrain draws into it). */
	private void debugPoint(CommandEncoder encoder, String point, GpuTextureView main) {
		String spec = System.getProperty("velo.packView");
		if (spec == null || viewTaken) {
			return;
		}
		int at = spec.indexOf('@');
		if (at < 0 || !spec.substring(at + 1).equals(point)) {
			return;
		}
		String what = spec.substring(0, at);
		// "<n>a@...": the buffer's alpha as grey
		boolean alpha = what.length() > 1 && what.endsWith("a") && copyAlphaPipeline != null;
		if (alpha) {
			what = what.substring(0, what.length() - 1);
		}
		GpuTextureView src;
		if (what.equals("m")) {
			if (main == null) {
				return;
			}
			src = main;
		} else if (what.startsWith("d")) {
			src = what.equals("d0") || depth1Frame != frame ? depthView : depth1View;
		} else {
			Buffer b = buffers.get(Integer.parseInt(what));
			if (b == null || b.tex[b.current] == null || PackFormats.isInteger(b.format)) {
				return;
			}
			src = b.view[b.current];
		}
		if (viewTex == null || viewTex.getWidth(0) != width || viewTex.getHeight(0) != height) {
			if (viewTex != null) {
				viewTexView.close();
				viewTex.close();
			}
			GpuDevice device = RenderSystem.getDevice();
			viewTex = device.createTexture("Velo shader pack view", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
					mainFormat(), width, height, 1, 1);
			viewTexView = device.createTextureView(viewTex);
		}
		copy(encoder, alpha ? copyAlphaPipeline : copyToMainPipeline, src, viewTexView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
		viewTaken = true;
	}

	/**
	 * End of the level (main = the game's main target, the level drawn, the hand not yet): depthtex0 from the level's
	 * depth (it is cleared for the hand), then the hand is drawn with the pack's hand programs and {@link #afterHand}
	 * runs the composite passes.
	 */
	public void render(RenderTarget main) {
		GpuDevice device = RenderSystem.getDevice();
		ensurePipelines(device);
		beginFrameIfNeeded(main.width, main.height);
		if (entities != null) {
			entities.flushDeferred();
		}
		CommandEncoder encoder = device.createCommandEncoder();
		if (clearedFrame != frame) {
			// no terrain program ran this frame: clear here
			clearBuffers(encoder);
		}
		// depthtex0: everything; depthtex1/2: before translucents when the terrain hook caught that moment
		convertDepth(encoder, device, main.getDepthTextureView(), depthView, depthUbo);
		handPhase = levelActive && entities != null && !Boolean.getBoolean("velo.packVanillaHand");
		handDrawn = false;
		compositePending = true;
	}

	/** Inside the hand: draws go through the pack's hand programs. */
	boolean handPhase() {
		return handPhase;
	}

	void handDrawn() {
		handDrawn = true;
	}

	/** After the hand (or at the latest before the GUI): the hand's depth into depthtex0/1, then the screen passes. */
	public void afterHand(RenderTarget main) {
		if (!compositePending) {
			return;
		}
		compositePending = false;
		if (entities != null) {
			entities.flushDeferred(); // 26.3: the hand's draws
		}
		handPhase = false;
		levelActive = false;
		if (net.veloclient.velo.client.modules.rendering.VeloShaderPasses.afterHandFallback) {
			afterHandFallbacks++;
		}
		if (frame == 400 || frame == 3000) {
			VeloClient.LOGGER.info("Shader packs: frame {}: {}, composite after the hand from the hand hook {} times, from the fallback {}",
					frame, entities == null ? "no entity programs" : entities.stats(), frame + 1 - afterHandFallbacks, afterHandFallbacks);
		}
		GpuDevice device = RenderSystem.getDevice();
		CommandEncoder encoder = device.createCommandEncoder();
		GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		if (handDrawn) {
			mergeHandDepth(encoder, device, main.getDepthTextureView());
		}
		Buffer color = buffers.get(0);
		copy(encoder, copyPipeline, main.getColorTextureView(), color.view[color.current], nearest);
		debugPoint(encoder, "level");
		runStage(encoder, main.getColorTextureView());
		debugPoint(encoder, "end");
		if (frame == 400 && Boolean.getBoolean("velo.packDumpUniforms")) {
			values.dump();
		}
		if (!hasFinal) {
			copy(encoder, copyToMainPipeline, color.view[color.current], main.getColorTextureView(), nearest);
		}
		if (viewTaken && System.getProperty("velo.packView") != null) {
			copy(encoder, copyToMainPipeline, viewTexView, main.getColorTextureView(), nearest);
		}
		viewTaken = false;
		frame++;
	}

	/** Hand pixels (the game's depth after the hand, cleared before it) into copies of depthtex0/1, at MC_HAND_DEPTH. */
	private void mergeHandDepth(CommandEncoder encoder, GpuDevice device, GpuTextureView mcDepth) {
		var cam = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
		var win = Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState;
		net.minecraft.client.renderer.Projection hud = new net.minecraft.client.renderer.Projection();
		hud.setupPerspective(0.05F, 100.0F, cam.hudFov, win.width, win.height);
		org.joml.Matrix4f handProj = hud.getMatrix(new org.joml.Matrix4f());
		handUbo.rotate();
		try (GpuBufferSlice.MappedView view = handUbo.currentBuffer().map(false, true)) {
			ByteBuffer data = view.data().order(ByteOrder.nativeOrder());
			handProj.invert(new org.joml.Matrix4f()).get(0, data);
			values.glProjection.get(64, data);
			data.putFloat(128, handProj.m22() > 0f || values.mcProjection.m22() > 0f ? 1f : 0f);
			data.putFloat(132, device.getDeviceInfo().isZZeroToOne() ? 1f : 0f);
			data.putFloat(136, 0.125f);
		}
		GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		boolean d1 = depth1Frame == frame;
		for (int i = 0; i < (d1 ? 2 : 1); i++) {
			try (RenderPass pass = descriptor("hand depth", i == 0 ? hand0View : hand1View).open(encoder)) {
				PackGpu.setPipeline(pass, handDepthPipeline);
				pass.setUniform("VeloHandConv", handUbo.currentBuffer());
				PackGpu.bindTexture(pass, "WorldGl", i == 0 ? depthView : depth1View, nearest);
				PackGpu.bindTexture(pass, "McHand", mcDepth, nearest);
				pass.draw(3, 1, 0, 0);
			}
		}
		if (!d1) {
			// no separate depthtex1 this frame: it reads depthtex0
			encoder.copyTextureToTexture(hand0Tex, hand1Tex, 0, 0, 0, 0, 0, width, height);
		}
		handMergedFrame = frame;
	}

	private PackGpu.Desc descriptor(String label, GpuTextureView target) {
		return PackGpu.desc(() -> "Velo shader pack " + label).withColorAttachment(target)
				.withRenderArea(new RenderPass.RenderArea(0, 0, target.getWidth(0), target.getHeight(0)));
	}

	private void bind(RenderPass pass, SamplerDecl s, GpuSampler linear, GpuSampler nearest, String stage) {
		bind((BindTarget) (n, v, smp) -> PackGpu.bindTexture(pass, n, v, smp), s, linear, nearest, stage);
	}

	void bind(BindTarget pass, SamplerDecl s, GpuSampler linear, GpuSampler nearest, String stage) {
		if (s.glslType().contains("image")) {
			// a storage image (Translator.STORAGE_PREFIX): a custom image or colorimg<n> = colortex<n>
			pass.bindTexture(s.name(), images.storageView(s.originalName()), nearest);
			return;
		}
		if (bindCustom(pass, s, stage)) {
			return;
		}
		GpuTextureView imageSampler = images.samplerView(s.originalName());
		if (imageSampler != null) {
			pass.bindTexture(s.name(), imageSampler, PackFormats.isInteger(images.samplerFormat(s.originalName())) ? nearest : linear);
			return;
		}
		if (s.glslType().endsWith("3D")) {
			// a 3D sampler without its texture (not loaded): an empty 1x1x1 volume, never a 2D buffer
			pass.bindTexture(s.name(), emptyVolumeView(), nearest);
			return;
		}
		String c = s.canonicalName();
		if (c.equals("gtexture") && !stage.equals("gbuffers") && !stage.equals("shadow")) {
			// in a screen pass the texture sampler is the colour buffer (the pack format's convention)
			c = "colortex0";
		}
		GpuTextureView view;
		GpuSampler sampler = linear;
		if (c.startsWith("colortex")) {
			int index = Integer.parseInt(c.substring(8));
			Buffer b = buffers.get(index);
			view = stage.equals("gbuffers") && geometryReadsCopy.contains(index) ? b.view[1 - b.current] : b.view[b.current];
			if (stage.equals("gbuffers")) {
				trace("geometry reads " + s.name() + " = colortex" + index + " side " + (view == b.view[0] ? 0 : 1));
			}
			if (PackFormats.isInteger(b.format)) {
				sampler = nearest;
			}
		} else if (c.startsWith("depthtex")) {
			// during the geometry (water) every depthtex is the opaque depth of this frame; afterwards depthtex0 has it all
			view = (stage.equals("gbuffers") || !c.equals("depthtex0")) && depth1Frame == frame ? depth1View : depthView;
			if (handMergedFrame == frame && !stage.equals("gbuffers")) {
				view = view == depth1View ? hand1View : hand0View;
			}
			sampler = nearest;
		} else if (c.equals("noisetex")) {
			view = noiseView;
			sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
		} else if ((c.startsWith("shadowtex") || c.startsWith("shadowcolor")) && terrain != null && terrain.shadow() != null
				&& terrain.shadow().depthView() != null) {
			// the pack's own shadow map, drawn this frame by its shadow program
			PackShadow sh = terrain.shadow();
			view = c.startsWith("shadowtex") ? sh.depthView() : sh.colorView(c.endsWith("1") ? 1 : 0);
			sampler = c.startsWith("shadowtex") ? nearest : linear;
		} else if (c.startsWith("shadowtex") || c.startsWith("shadowcolor") || c.equals("lightmap")) {
			// no pack shadow pass yet: depth 1 everywhere = fully lit, white shadow colour
			view = whiteView;
			sampler = nearest;
		} else {
			view = blackView;
		}
		if (s.shadowCompare()) {
			sampler = nearest;
		}
		pass.bindTexture(s.name(), view, sampler);
	}

	private void writeUniforms(ByteBuffer data, List<UniformDecl> uniforms) {
		for (UniformDecl u : uniforms) {
			double[] v = values.get(u.name());
			String t = u.glslType();
			int off = u.offset();
			int n = Math.max(1, u.arrayLength());
			int stride = u.arrayLength() > 0 ? Std140.arrayStride(t) : 0;
			for (int e = 0; e < n; e++) {
				write(data, off + e * stride, t, v, e);
			}
		}
	}

	/** One value of a declared type; {@code v} may be null (zero), shorter, or of another kind (converted). */
	private static void write(ByteBuffer data, int off, String type, double[] v, int element) {
		int comps;
		boolean integer = type.startsWith("i") || type.startsWith("u") || type.startsWith("b") || type.equals("int");
		switch (type) {
			case "float", "int", "uint", "bool" -> comps = 1;
			case "vec2", "ivec2", "uvec2", "bvec2" -> comps = 2;
			case "vec3", "ivec3", "uvec3", "bvec3" -> comps = 3;
			case "vec4", "ivec4", "uvec4", "bvec4" -> comps = 4;
			case "mat4" -> {
				for (int i = 0; i < 16; i++) {
					data.putFloat(off + i * 4, (float) at(v, element * 16 + i, i % 5 == 0 ? 1 : 0));
				}
				return;
			}
			case "mat3" -> {
				// three columns of vec3, each padded to 16 bytes; a mat4 value gives its upper-left 3x3
				for (int col = 0; col < 3; col++) {
					for (int row = 0; row < 3; row++) {
						double x = v != null && v.length == 16 ? v[col * 4 + row] : at(v, col * 3 + row, col == row ? 1 : 0);
						data.putFloat(off + col * 16 + row * 4, (float) x);
					}
				}
				return;
			}
			case "mat2" -> {
				for (int col = 0; col < 2; col++) {
					for (int row = 0; row < 2; row++) {
						data.putFloat(off + col * 16 + row * 4, (float) at(v, col * 2 + row, col == row ? 1 : 0));
					}
				}
				return;
			}
			default -> {
				return;
			}
		}
		for (int i = 0; i < comps; i++) {
			double x = at(v, element * comps + i, 0);
			if (integer) {
				data.putInt(off + i * 4, (int) Math.round(x));
			} else {
				data.putFloat(off + i * 4, (float) x);
			}
		}
	}

	private static double at(double[] v, int i, double fallback) {
		if (v == null || v.length == 0) {
			return fallback;
		}
		if (v.length == 1) {
			return v[0];
		}
		return i < v.length ? v[i] : fallback;
	}

	private void closeSized() {
		if (depthView != null) {
			depthView.close();
			depthTex.close();
			depthView = null;
			depth1View.close();
			depth1Tex.close();
			hand0View.close();
			hand0Tex.close();
			hand1View.close();
			hand1Tex.close();
			depth1View = null;
		}
		for (Buffer b : buffers.values()) {
			for (int i = 0; i < 2; i++) {
				if (b.view[i] != null) {
					b.view[i].close();
					b.tex[i].close();
					b.view[i] = null;
				}
			}
		}
	}

	@Override
	public void close() {
		levelActive = false;
		PackGpu.release(shaderSource);
		if (entities != null) {
			entities.close();
		}
		if (terrain != null) {
			terrain.close();
		}
		closeSized();
		if (viewTex != null) {
			viewTexView.close();
			viewTex.close();
		}
		images.close();
		storage.close();
		for (String loc : geometryLocations) {
			net.veloclient.velo.client.modules.rendering.PackVulkan.GEOMETRY.remove(loc);
		}
		for (PassState p : passes) {
			if (p.ubo != null) {
				p.ubo.close();
			}
			if (p.compute != null) {
				p.compute.close();
			}
		}
		if (depthUbo != null) {
			depthUbo.close();
		}
		if (depthUbo1 != null) {
			depthUbo1.close();
		}
		if (handUbo != null) {
			handUbo.close();
		}
		for (GpuTextureView v : new GpuTextureView[] {noiseView, whiteView, blackView, flatNormalView}) {
			if (v != null) {
				v.close();
			}
		}
		customViews.values().forEach(GpuTextureView::close);
		customTextures.values().forEach(GpuTexture::close);
		if (emptyVolume != null) {
			emptyVolumeView.close();
			emptyVolume.close();
			emptyVolume = null;
		}
		for (GpuTexture t : new GpuTexture[] {noise, white, black, flatNormal}) {
			if (t != null) {
				t.close();
			}
		}
	}

	// ---- internal shaders -----------------------------------------------------------------------------------

	private static final String INTERNAL_VERTEX = """
			#version 450
			layout(location = 0) out vec2 velo_uv;
			void main() {
			    vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
			    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
			    velo_uv = uv;
			}
			""";

	private static final String COPY_FRAGMENT = """
			#version 450
			uniform sampler2D Src;
			layout(location = 0) in vec2 velo_uv;
			layout(location = 0) out vec4 color;
			void main() {
			    color = texture(Src, velo_uv);
			}
			""";

	private static final String COPY_ALPHA_FRAGMENT = """
			#version 450
			uniform sampler2D Src;
			layout(location = 0) in vec2 velo_uv;
			layout(location = 0) out vec4 color;
			void main() {
			    color = vec4(vec3(texture(Src, velo_uv).a), 1.0);
			}
			""";

	/** The hand's depth (its own projection) at the pack's hand depth range where the hand was drawn, else the level's. */
	private static final String HAND_DEPTH_FRAGMENT = """
			#version 450
			layout(std140) uniform VeloHandConv {
			    mat4 HandInvProj;
			    mat4 GlProj;
			    float Reversed;
			    float ZeroToOne;
			    float HandDepth;
			};
			uniform sampler2D WorldGl;
			uniform sampler2D McHand;
			layout(location = 0) in vec2 velo_uv;
			layout(location = 0) out vec4 depth;
			void main() {
			    float d = texture(McHand, velo_uv).r;
			    bool hand = Reversed > 0.5 ? d > 0.0 : d < 1.0;
			    if (!hand) {
			        depth = vec4(texture(WorldGl, velo_uv).r);
			        return;
			    }
			    float z = ZeroToOne > 0.5 ? d : d * 2.0 - 1.0;
			    vec4 v = HandInvProj * vec4(velo_uv * 2.0 - 1.0, z, 1.0);
			    v /= v.w;
			    vec4 c = GlProj * vec4(v.xyz, 1.0);
			    depth = vec4(clamp(c.z / c.w * HandDepth * 0.5 + 0.5, 0.0, 0.999999));
			}
			""";

	/** Minecraft's depth (reversed Z on Vulkan) -> view position -> the pack's GL projection, 0 near .. 1 sky. */
	private static final String DEPTH_FRAGMENT = """
			#version 450
			layout(std140) uniform VeloDepthConv {
			    mat4 McInvProj;
			    mat4 GlProj;
			    float Reversed;
			    float ZeroToOne;
			};
			uniform sampler2D McDepth;
			layout(location = 0) in vec2 velo_uv;
			layout(location = 0) out vec4 depth;
			void main() {
			    float d = texture(McDepth, velo_uv).r;
			    bool sky = Reversed > 0.5 ? d <= 0.0 : d >= 1.0;
			    if (sky) {
			        depth = vec4(1.0);
			        return;
			    }
			    float z = ZeroToOne > 0.5 ? d : d * 2.0 - 1.0;
			    vec4 v = McInvProj * vec4(velo_uv * 2.0 - 1.0, z, 1.0);
			    v /= v.w;
			    vec4 c = GlProj * vec4(v.xyz, 1.0);
			    depth = vec4(clamp(c.z / c.w * 0.5 + 0.5, 0.0, 0.999999));
			}
			""";
}
