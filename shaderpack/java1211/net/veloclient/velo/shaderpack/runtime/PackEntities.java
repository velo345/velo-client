package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gl.UniformType;
import net.minecraft.util.Identifier;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.EntityWrapper;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.PackOptions;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TranslatedProgram;
import net.veloclient.velo.shaderpack.runtime.compat.GpuBufferSlice;
import net.veloclient.velo.shaderpack.runtime.compat.GpuFormat;
import net.veloclient.velo.shaderpack.runtime.compat.MappableRingBuffer;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPass;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPipeline;
import net.veloclient.velo.shaderpack.runtime.compat.RenderSystem;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 1.21.11's pack entity programs (twin of shaderpack/java/.../PackEntities, 26.2) on Velo's Vulkan device: the game's
 * own passes into the main target (entities, block entities, items, armor, particles, weather, the hand, the sky) are
 * seen through {@link VeloVkExtras#passHook}; a pipeline known here is drawn with a pipeline of ours instead - the
 * pack's program wrapped for the game's vertex format ({@link EntityWrapper}), the original's blend/depth/cull, the main
 * colour plus the pack's G-buffer targets as the pass's targets. Everything else (text, lines, outlines, beams, GUI)
 * stays vanilla.
 *
 * <p>A failure turns only this part off; the pack keeps running with vanilla-drawn entities.
 */
final class PackEntities implements ShaderPackTerrain.EntityHook, VeloVkExtras.PassHook {

	private enum Family {
		ENTITIES("ENTITIES", "gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		ENTITIES_TRANSLUCENT("ENTITIES", "gbuffers_entities_translucent", "gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured",
				"gbuffers_basic"),
		BLOCK("BLOCK_ENTITIES", "gbuffers_block", "gbuffers_terrain", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		BLOCK_TRANSLUCENT("BLOCK_ENTITIES", "gbuffers_block_translucent", "gbuffers_block", "gbuffers_terrain", "gbuffers_textured_lit",
				"gbuffers_textured", "gbuffers_basic"),
		EYES("ENTITIES", "gbuffers_spidereyes", "gbuffers_textured", "gbuffers_basic"),
		GLINT("ENTITIES", "gbuffers_armor_glint", "gbuffers_textured", "gbuffers_basic"),
		WEATHER("RAIN_SNOW", "gbuffers_weather", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		PARTICLES("PARTICLES", "gbuffers_particles", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		PARTICLES_TRANSLUCENT("PARTICLES", "gbuffers_particles_translucent", "gbuffers_particles", "gbuffers_textured_lit", "gbuffers_textured",
				"gbuffers_basic"),
		HAND("HAND_SOLID", "gbuffers_hand", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		HAND_TRANSLUCENT("HAND_TRANSLUCENT", "gbuffers_hand_water", "gbuffers_hand", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		SKY("SKY", "gbuffers_skybasic", "gbuffers_basic"),
		SUNSET("SUNSET", "gbuffers_skybasic", "gbuffers_basic"),
		STARS("STARS", "gbuffers_skybasic", "gbuffers_basic"),
		SUN("SUN", "gbuffers_skytextured", "gbuffers_textured", "gbuffers_basic"),
		MOON("MOON", "gbuffers_skytextured", "gbuffers_textured", "gbuffers_basic"),
		CUSTOM_SKY("CUSTOM_SKY", "gbuffers_skytextured", "gbuffers_textured", "gbuffers_basic");

		Family hand() {
			return switch (this) {
				case ENTITIES, BLOCK, EYES -> HAND;
				case ENTITIES_TRANSLUCENT, BLOCK_TRANSLUCENT -> HAND_TRANSLUCENT;
				default -> null;
			};
		}

		final int stage;
		final String[] chain;

		Family(String stage, String... chain) {
			Integer s = PackOptions.RENDER_STAGES.get(stage);
			this.stage = s == null ? 0 : s;
			this.chain = chain;
		}
	}

	/** 1.21.11's pipeline path (after "pipeline/") -> family; anything else stays vanilla. */
	private static Family familyOf(String path) {
		return switch (path) {
			case "entity_solid", "entity_solid_offset_forward", "entity_cutout", "entity_cutout_no_cull", "entity_cutout_no_cull_z_offset",
					"entity_smooth_cutout", "entity_no_outline", "entity_decal", "armor_cutout_no_cull", "armor_decal_cutout_no_cull" -> Family.ENTITIES;
			case "entity_translucent", "entity_translucent_emissive", "item_entity_translucent_cull", "armor_translucent", "breeze_wind",
					"energy_swirl" -> Family.ENTITIES_TRANSLUCENT;
			case "solid_block", "cutout_block", "tripwire_block" -> Family.BLOCK;
			case "translucent_moving_block" -> Family.BLOCK_TRANSLUCENT;
			case "eyes" -> Family.EYES;
			case "glint" -> Family.GLINT;
			case "weather_depth_write", "weather_no_depth_write" -> Family.WEATHER;
			case "opaque_particle" -> Family.PARTICLES;
			case "translucent_particle" -> Family.PARTICLES_TRANSLUCENT;
			default -> null;
		};
	}

	/** The sky renderer's passes by label: its pipeline there and the family (render stage) the pack's program sees. */
	private static final Object[][] SKY_PASSES = {
			{"Sky disc", RenderPipelines.POSITION_SKY, Family.SKY},
			{"Sky dark", RenderPipelines.POSITION_SKY, Family.SKY},
			{"Sunrise sunset", RenderPipelines.POSITION_COLOR_SUNRISE_SUNSET, Family.SUNSET},
			{"Stars", RenderPipelines.POSITION_STARS, Family.STARS},
			{"Sky sun", RenderPipelines.POSITION_TEX_COLOR_CELESTIAL, Family.SUN},
			{"Sky moon", RenderPipelines.POSITION_TEX_COLOR_CELESTIAL, Family.MOON},
			{"End sky", RenderPipelines.POSITION_TEX_COLOR_END_SKY, Family.CUSTOM_SKY}};

	private static final class Program {
		final TranslatedProgram tp;
		final int stage;
		final MappableRingBuffer ubo;
		long writtenFrame = -1;

		Program(TranslatedProgram tp, int stage) {
			this.tp = tp;
			this.stage = stage;
			this.ubo = tp.uniformBlockSize() > 0 ? new MappableRingBuffer(() -> "Velo shader pack entities " + tp.name(),
					GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, Math.max(16, Std140.roundUp(tp.uniformBlockSize(), 16))) : null;
		}
	}

	private record Entry(com.mojang.blaze3d.pipeline.RenderPipeline original, RenderPipeline pipeline, Program program, boolean overlay,
			int[] outputs) {
	}

	private final PackRenderer renderer;
	private final PackTerrain terrain;
	private final Map<com.mojang.blaze3d.pipeline.RenderPipeline, Entry> entries = new IdentityHashMap<>();
	private final Map<com.mojang.blaze3d.pipeline.RenderPipeline, Entry> handEntries = new IdentityHashMap<>();
	private final Map<String, Entry> skyEntries = new HashMap<>();
	private final Map<String, Program> programs = new HashMap<>();
	private final Map<String, String> vertexWraps = new HashMap<>();
	private final Map<String, String> fragmentWraps = new HashMap<>();
	private final MappableRingBuffer extra;
	private final boolean packSky = Boolean.getBoolean("velo.packSky");
	private long extraFrame = -1;
	private boolean failed;
	private int drawsThisFrame;
	private long countedFrame = -1;

	PackEntities(PackRenderer renderer, LoadedPack pack, PackTerrain terrain) {
		this.renderer = renderer;
		this.terrain = terrain;
		this.extra = new MappableRingBuffer(() -> "Velo shader pack entities extra", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
		if (!VeloVkExtras.active()) {
			return;
		}
		List<String> broken = new ArrayList<>();
		for (com.mojang.blaze3d.pipeline.RenderPipeline original : RenderPipelines.getAll()) {
			Identifier loc = original.getLocation();
			if (!loc.getNamespace().equals("minecraft") || !loc.getPath().startsWith("pipeline/")) {
				continue;
			}
			Family family = familyOf(loc.getPath().substring("pipeline/".length()));
			if (family == null) {
				continue;
			}
			TranslatedProgram tp = pack.geometryProgram(family.chain);
			if (tp == null || selfReads(tp)) {
				continue;
			}
			try {
				Entry entry = build(original, program(tp, family), family == Family.PARTICLES || family == Family.PARTICLES_TRANSLUCENT
						|| family == Family.WEATHER, "entity_");
				entries.put(original, entry);
				Family hand = family.hand();
				TranslatedProgram htp = hand == null ? null : pack.geometryProgram(hand.chain);
				if (htp != null && !selfReads(htp)) {
					handEntries.put(original, build(original, program(htp, hand), false, "hand_"));
				} else if (family == Family.GLINT) {
					handEntries.put(original, entry);
				}
			} catch (RuntimeException ex) {
				broken.add(loc.getPath() + " (" + tp.name() + "): " + ex.getMessage());
			}
		}
		Map<String, Entry> byFamily = new HashMap<>();
		for (Object[] sp : SKY_PASSES) {
			Family family = (Family) sp[2];
			com.mojang.blaze3d.pipeline.RenderPipeline original = (com.mojang.blaze3d.pipeline.RenderPipeline) sp[1];
			TranslatedProgram tp = pack.geometryProgram(family.chain);
			if (tp == null || selfReads(tp)) {
				continue;
			}
			try {
				String key = family.name() + "|" + original.getLocation();
				Entry entry = byFamily.get(key);
				if (entry == null) {
					entry = build(original, program(tp, family), false, "sky_" + family.name().toLowerCase(java.util.Locale.ROOT) + "_");
					byFamily.put(key, entry);
				}
				skyEntries.put((String) sp[0], entry);
			} catch (RuntimeException ex) {
				broken.add(original.getLocation().getPath() + " (" + tp.name() + "): " + ex.getMessage());
			}
		}
		if (!broken.isEmpty()) {
			VeloClient.LOGGER.warn("Shader packs: these entity pipelines stay vanilla: {}", broken);
		}
	}

	private Program program(TranslatedProgram tp, Family family) {
		Program p = programs.computeIfAbsent(tp.name() + "#" + family.stage, k -> new Program(tp, family.stage));
		for (int b : tp.drawBuffers()) {
			renderer.ensureBuffer(b);
		}
		return p;
	}

	List<RenderPipeline> pipelines() {
		Set<RenderPipeline> all = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Entry e : entries.values()) {
			all.add(e.pipeline);
		}
		for (Entry e : handEntries.values()) {
			all.add(e.pipeline);
		}
		for (Entry e : skyEntries.values()) {
			all.add(e.pipeline);
		}
		return new ArrayList<>(all);
	}

	void drop(RenderPipeline ours) {
		handEntries.values().removeIf(e -> e.pipeline == ours);
		skyEntries.values().removeIf(e -> e.pipeline == ours);
		entries.values().removeIf(e -> {
			if (e.pipeline == ours) {
				VeloClient.LOGGER.warn("Shader packs: entity pipeline {} ({}) didn't compile - stays vanilla", ours.getLocation(), e.program.tp.name());
				return true;
			}
			return false;
		});
	}

	/** All pipelines compiled: from here on the game's passes go through {@link #pipeline}. */
	void logReady() {
		VeloClient.LOGGER.info("Shader packs: {} entity/weather/particle pipelines, {} hand pipelines and {} sky passes use the pack's programs{}",
				entries.size(), handEntries.size(), skyEntries.size(), packSky ? "" : " (sky programs off: -Dvelo.packSky=true)");
		if (usable()) {
			VeloVkExtras.passHook = this;
		}
	}

	boolean usable() {
		return !failed && !entries.isEmpty();
	}

	private static boolean selfReads(TranslatedProgram tp) {
		Set<Integer> writes = new TreeSet<>();
		for (int b : tp.drawBuffers()) {
			writes.add(b);
		}
		for (SamplerDecl s : tp.samplers()) {
			String c = s.canonicalName();
			if (c.startsWith("colortex") && !c.equals("colortex0") && writes.contains(Integer.parseInt(c.substring(8)))) {
				return true;
			}
		}
		return false;
	}

	private Entry build(com.mojang.blaze3d.pipeline.RenderPipeline original, Program program, boolean alwaysAlphaTest, String prefix) {
		TranslatedProgram tp = program.tp;
		Set<String> attributes = new HashSet<>(original.getVertexFormat().getElementAttributeNames());
		var defines = original.getShaderDefines();
		boolean overlay = attributes.contains("UV1") && original.getSamplers().contains("Sampler1") && !defines.flags().contains("NO_OVERLAY");
		boolean textureMatrix = defines.flags().contains("APPLY_TEXTURE_MATRIX");
		boolean alphaTest = alwaysAlphaTest || defines.values().containsKey("ALPHA_CUTOUT") || defines.flags().contains("ALPHA_CUTOUT");
		String name = original.getLocation().getPath().replace('/', '_');
		String vKey = tp.name() + "|" + new TreeSet<>(attributes) + "|" + overlay + "|" + textureMatrix;
		String fKey = tp.name() + "|" + alphaTest;
		Identifier vs = renderer.registerSource(prefix + name + "_v",
				vertexWraps.computeIfAbsent(vKey, k -> EntityWrapper.wrapVertex(tp.vertex(), attributes, overlay, textureMatrix)));
		Identifier fs = renderer.registerSource(prefix + name + "_f",
				fragmentWraps.computeIfAbsent(fKey, k -> EntityWrapper.wrapFragment(tp.fragment(), tp.vertex(), alphaTest)));
		com.mojang.blaze3d.pipeline.RenderPipeline.Builder b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(renderer.pipelineId(prefix + name))
				.withVertexShader(vs)
				.withFragmentShader(fs)
				.withVertexFormat(original.getVertexFormat(), original.getVertexFormatMode())
				.withCull(original.isCull())
				.withPolygonMode(original.getPolygonMode())
				.withDepthTestFunction(original.getDepthTestFunction())
				.withDepthWrite(original.isWriteDepth())
				.withColorWrite(original.isWriteColor(), original.isWriteAlpha());
		if (original.getDepthBiasScaleFactor() != 0 || original.getDepthBiasConstant() != 0) {
			b.withDepthBias(original.getDepthBiasScaleFactor(), original.getDepthBiasConstant());
		}
		for (SamplerDecl s : tp.samplers()) {
			b.withSampler(s.name());
		}
		if (overlay) {
			b.withSampler("Sampler1");
		}
		if (tp.uniformBlockSize() > 0) {
			b.withUniform(TranslatedProgram.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
		}
		b.withUniform("VeloTerrainExtra", UniformType.UNIFORM_BUFFER);
		b.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER);
		b.withUniform("Projection", UniformType.UNIFORM_BUFFER);
		Optional<BlendFunction> blend = original.getBlendFunction();
		boolean translucentBlend = blend.isPresent() && blend.get().equals(BlendFunction.TRANSLUCENT);
		int[] outs = tp.drawBuffers();
		if (blend.isPresent() && !translucentBlend && outs.length > 1) {
			// additive/odd blends: only the colour (the G-buffer data isn't written through such a blend)
			outs = new int[] {outs[0]};
		}
		if (blend.isPresent()) {
			b.withBlend(blend.get());
		} else {
			b.withoutBlend();
		}
		int blendOff = 0;
		for (int i = 0; i < outs.length; i++) {
			GpuFormat f = outs[i] == 0 ? GpuFormat.RGBA8_UNORM : renderer.bufferFormat(outs[i]);
			if (blend.isPresent() && PackFormats.isInteger(f)) {
				blendOff |= 1 << i;
			}
		}
		com.mojang.blaze3d.pipeline.RenderPipeline real = b.build();
		if (blendOff != 0) {
			VeloVkExtras.blendOff(real, blendOff);
		}
		return new Entry(original, RenderPipeline.of(real), program, overlay, intern(outs));
	}

	@Override
	public boolean draw(Object preparedRenderType, Object vertexBuffer, Object indexBuffer, Object indexType, int baseVertex, int firstIndex,
			int indexCount) {
		return false;
	}

	// ---- the game's passes (Velo's Vulkan device) ------------------------------------------------------------------

	private Entry pendingSky;
	private Object skyPass;
	private Entry skyEntry;
	private Object swappedPass;
	private Entry swappedEntry;
	private boolean binding;
	/** Per output list (the same int[] for the same buffers, see {@link #intern}): the swap's colour targets. */
	private final Map<int[], GpuTextureView[]> swapColors = new IdentityHashMap<>();
	private final List<int[]> outputLists = new ArrayList<>();

	private int[] intern(int[] outs) {
		for (int[] o : outputLists) {
			if (java.util.Arrays.equals(o, outs)) {
				return o;
			}
		}
		outputLists.add(outs);
		return outs;
	}
	/** The pack's bindings for a swapped pass, recorded through a compat pass and set on the game's. */
	private final Map<String, Object> bindings = new HashMap<>();
	private final RenderPass recorder = RenderPass.recorder(bindings);

	private static Framebuffer main() {
		return MinecraftClient.getInstance().getFramebuffer();
	}

	private static boolean outputOverridden() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	@Override
	public void opening(Supplier<String> label, GpuTextureView color, GpuTextureView depth) {
		pendingSky = null;
		if (failed || outputOverridden()) {
			return;
		}
		Framebuffer main = main();
		if (color != main.getColorAttachmentView()) {
			return;
		}
		try {
			if (packSky && !skyEntries.isEmpty()) {
				Entry sky = skyEntries.get(label.get());
				if (sky != null) {
					// the sky comes before the terrain: the frame's G-buffer clear and begin/prepare passes run first
					renderer.beforeTerrain(RenderSystem.getDevice().createCommandEncoder(), main.textureWidth, main.textureHeight);
					pendingSky = sky;
				}
			}
			if (renderer.levelActive()) {
				// the blocks are mapped here (no pass open yet), once per frame
				long frame = renderer.frameIndex();
				writeExtra(frame);
				for (Program p : programs.values()) {
					writeUniforms(p, frame);
				}
			}
		} catch (RuntimeException ex) {
			fail(ex);
		}
	}

	@Override
	public VeloVkExtras.Swap pipeline(com.mojang.blaze3d.systems.RenderPass pass, GpuTextureView color, GpuTextureView depth,
			com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
		swappedPass = null;
		if (failed) {
			return null;
		}
		if (pendingSky != null) {
			skyPass = pass;
			skyEntry = pendingSky;
			pendingSky = null;
		}
		Entry e;
		if (pass == skyPass) {
			e = skyEntry.original == pipeline ? skyEntry : null;
			if (e != null) {
				skyPasses++;
			}
		} else {
			skyPass = null;
			if (!renderer.levelActive() || outputOverridden() || color != main().getColorAttachmentView()) {
				return null;
			}
			boolean hand = renderer.handPhase();
			e = (hand ? handEntries : entries).get(pipeline);
			if (e != null && hand) {
				renderer.handDrawn();
				handDraws++;
			}
		}
		if (e == null) {
			return null;
		}
		try {
			long frame = renderer.frameIndex();
			if (countedFrame != frame) {
				countedFrame = frame;
				drawsThisFrame = 0;
			}
			drawsThisFrame++;
			if (e.program.ubo != null) {
				pass.setUniform(TranslatedProgram.BLOCK_NAME, e.program.ubo.currentBuffer().buffer());
			}
			pass.setUniform("VeloTerrainExtra", extra.currentBuffer().buffer());
			renderer.storage().byName(e.program.tp).forEach(pass::setUniform);
			GpuTextureView[] colors = swapColors.get(e.outputs);
			boolean same = colors != null;
			for (int i = 0; same && i < colors.length; i++) {
				same = colors[i] == (e.outputs[i] == 0 ? color : renderer.writeViewForGeometry(e.outputs[i]));
			}
			if (!same) {
				// a new array only when a target changed: Velo's Vulkan keeps rendering across passes with the same one
				colors = new GpuTextureView[e.outputs.length];
				for (int i = 0; i < colors.length; i++) {
					colors[i] = e.outputs[i] == 0 ? color : renderer.writeViewForGeometry(e.outputs[i]);
				}
				swapColors.put(e.outputs, colors);
			}
			swappedPass = pass;
			swappedEntry = e;
			bindTextures(pass, e, null, null);
			return new VeloVkExtras.Swap(e.pipeline.real(), colors);
		} catch (RuntimeException ex) {
			fail(ex);
			swappedPass = null;
			return null;
		}
	}

	@Override
	public void textureBound(com.mojang.blaze3d.systems.RenderPass pass, String name, GpuTextureView view, GpuSampler sampler) {
		if (binding || pass != swappedPass || !name.equals("Sampler0")) {
			return;
		}
		try {
			bindTextures(pass, swappedEntry, view, sampler);
		} catch (RuntimeException ex) {
			fail(ex);
		}
	}

	private void writeExtra(long frame) {
		if (extraFrame != frame) {
			extraFrame = frame;
			extra.rotate();
			try (GpuBufferSlice.MappedView view = extra.currentBuffer().map(false, true)) {
				ByteBuffer extraData = view.data().order(ByteOrder.nativeOrder());
				renderer.glProjection().invert(new org.joml.Matrix4f()).get(0, extraData);
				renderer.writeScreen(extraData, 64);
			}
		}
	}

	private void writeUniforms(Program p, long frame) {
		if (p.ubo != null && p.writtenFrame != frame) {
			p.writtenFrame = frame;
			p.ubo.rotate();
			Map<String, double[]> o = terrain.geometryOverrides();
			o.put("renderStage", new double[] {p.stage});
			o.put("entityId", new double[] {0});
			try (GpuBufferSlice.MappedView view = p.ubo.currentBuffer().map(false, true)) {
				ByteBuffer data = view.data().order(ByteOrder.nativeOrder());
				renderer.writeUniforms(data, p.tp.uniforms(), o);
			}
		}
	}

	private void bindTextures(com.mojang.blaze3d.systems.RenderPass real, Entry e, GpuTextureView sampler0, GpuSampler sampler0Sampler) {
		binding = true;
		try {
			bindings.clear();
			RenderPass pass = recorder;
			var cache = RenderSystem.getSamplerCache();
			GpuSampler nearest = cache.getClampToEdge(FilterMode.NEAREST);
			MinecraftClient mc = MinecraftClient.getInstance();
			for (SamplerDecl s : e.program.tp.samplers()) {
				switch (s.canonicalName()) {
					case "gtexture" -> pass.bindTexture(s.name(), sampler0 != null ? sampler0 : renderer.whiteView(),
							sampler0Sampler != null ? sampler0Sampler : nearest);
					case "lightmap" -> pass.bindTexture(s.name(), mc.gameRenderer.getLightmapTextureManager().getGlTextureView(),
							cache.getClampToEdge(FilterMode.LINEAR));
					case "normals" -> pass.bindTexture(s.name(), renderer.flatNormalView(), nearest);
					case "specular" -> pass.bindTexture(s.name(), renderer.blackView(), nearest);
					default -> renderer.bindForGeometry(pass, s);
				}
			}
			if (e.overlay && sampler0 == null) {
				// the draw binds its own overlay texture after this; until then the game's
				pass.bindTexture("Sampler1", mc.gameRenderer.getOverlayTexture().getTextureView(), nearest);
			}
			for (Map.Entry<String, Object> b : bindings.entrySet()) {
				if (b.getValue() instanceof Object[] t) {
					real.bindTexture(b.getKey(), (GpuTextureView) t[0], (GpuSampler) t[1]);
				} else {
					real.setUniform(b.getKey(), (GpuBuffer) b.getValue());
				}
			}
		} finally {
			binding = false;
		}
	}

	private void fail(Throwable t) {
		if (!failed) {
			failed = true;
			if (VeloVkExtras.passHook == this) {
				VeloVkExtras.passHook = null;
			}
			VeloClient.LOGGER.error("Shader packs: the pack's entity programs failed - entities back to the normal look", t);
		}
	}

	private long handDraws;
	private long skyPasses;

	String stats() {
		return drawsThisFrame + " entity pipeline swaps this frame, " + handDraws + " hand swaps, " + skyPasses + " sky swaps so far"
				+ (failed ? " (entity programs FAILED)" : "");
	}

	List<String> describe() {
		Set<String> names = new TreeSet<>();
		for (Entry e : entries.values()) {
			names.add(e.program.tp.name());
		}
		return List.of("entities: " + entries.size() + " pipelines via " + names);
	}

	void close() {
		if (VeloVkExtras.passHook == this) {
			VeloVkExtras.passHook = null;
		}
		extra.close();
		for (Program p : programs.values()) {
			if (p.ubo != null) {
				p.ubo.close();
			}
		}
	}
}
