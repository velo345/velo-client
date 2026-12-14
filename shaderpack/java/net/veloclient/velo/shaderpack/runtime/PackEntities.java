package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.EntityWrapper;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.PackOptions;
import net.veloclient.velo.shaderpack.SamplerDecl;
import net.veloclient.velo.shaderpack.Std140;
import net.veloclient.velo.shaderpack.TranslatedProgram;

/**
 * The pack's entity programs ({@code gbuffers_entities}, {@code _block}, {@code _armor_glint}, {@code _spidereyes} and
 * their fallbacks) for the game's own geometry: every world draw of a render type (mobs, players, items, armor, block
 * entities) passes through {@code PreparedRenderType.drawFromBuffer}; while the level is drawn, the ones whose pipeline
 * is known here are drawn instead with a pipeline of ours - the pack's program wrapped for the game's vertex format
 * ({@link EntityWrapper}), the original's blend/depth/cull, the main colour plus the pack's G-buffer targets as
 * attachments. Everything not claimed (text, lines, outlines, beams, GUI) stays vanilla.
 *
 * <p>A failure turns only this part off; the pack keeps running with vanilla-drawn entities.
 */
final class PackEntities implements ShaderPackTerrain.EntityHook {

	/** Which program family a vanilla pipeline is drawn with. */
	private enum Family {
		ENTITIES(PackOptions.RENDER_STAGES.get("ENTITIES"), "gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		ENTITIES_TRANSLUCENT(PackOptions.RENDER_STAGES.get("ENTITIES"), "gbuffers_entities_translucent", "gbuffers_entities",
				"gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		BLOCK(PackOptions.RENDER_STAGES.get("BLOCK_ENTITIES"), "gbuffers_block", "gbuffers_terrain", "gbuffers_textured_lit", "gbuffers_textured",
				"gbuffers_basic"),
		BLOCK_TRANSLUCENT(PackOptions.RENDER_STAGES.get("BLOCK_ENTITIES"), "gbuffers_block_translucent", "gbuffers_block", "gbuffers_terrain",
				"gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		EYES(PackOptions.RENDER_STAGES.get("ENTITIES"), "gbuffers_spidereyes", "gbuffers_textured", "gbuffers_basic"),
		GLINT(PackOptions.RENDER_STAGES.get("ENTITIES"), "gbuffers_armor_glint", "gbuffers_textured", "gbuffers_basic"),
		WEATHER(PackOptions.RENDER_STAGES.get("RAIN_SNOW"), "gbuffers_weather", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		PARTICLES(PackOptions.RENDER_STAGES.get("PARTICLES"), "gbuffers_particles", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		PARTICLES_TRANSLUCENT(PackOptions.RENDER_STAGES.get("PARTICLES"), "gbuffers_particles_translucent", "gbuffers_particles",
				"gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		HAND(PackOptions.RENDER_STAGES.get("HAND_SOLID"), "gbuffers_hand", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic"),
		HAND_TRANSLUCENT(PackOptions.RENDER_STAGES.get("HAND_TRANSLUCENT"), "gbuffers_hand_water", "gbuffers_hand", "gbuffers_textured_lit",
				"gbuffers_textured", "gbuffers_basic"),
		// the sky: passes the sky renderer opens itself, one per element (see SKY_PASSES)
		SKY(PackOptions.RENDER_STAGES.get("SKY"), "gbuffers_skybasic", "gbuffers_basic"),
		SUNSET(PackOptions.RENDER_STAGES.get("SUNSET"), "gbuffers_skybasic", "gbuffers_basic"),
		STARS(PackOptions.RENDER_STAGES.get("STARS"), "gbuffers_skybasic", "gbuffers_basic"),
		SUN(PackOptions.RENDER_STAGES.get("SUN"), "gbuffers_skytextured", "gbuffers_textured", "gbuffers_basic"),
		MOON(PackOptions.RENDER_STAGES.get("MOON"), "gbuffers_skytextured", "gbuffers_textured", "gbuffers_basic"),
		CUSTOM_SKY(PackOptions.RENDER_STAGES.get("CUSTOM_SKY"), "gbuffers_skytextured", "gbuffers_textured", "gbuffers_basic");

		/** The family a pipeline's draws use while the hand is drawn (null: the same as elsewhere). */
		Family hand() {
			return switch (this) {
				case ENTITIES, BLOCK, EYES -> HAND;
				case ENTITIES_TRANSLUCENT, BLOCK_TRANSLUCENT -> HAND_TRANSLUCENT;
				default -> null;
			};
		}

		final int stage;
		final String[] chain;

		Family(int stage, String... chain) {
			this.stage = stage;
			this.chain = chain;
		}
	}

	/** vanilla pipeline path (after "pipeline/") -> family; anything else stays vanilla. */
	private static Family familyOf(String path) {
		return switch (path) {
			case "entity_solid", "entity_solid_z_offset_forward", "entity_solid_offset_forward", "entity_cutout_cull", "entity_cutout", "entity_cutout_z_offset",
					"entity_cutout_dissolve", "armor_cutout_no_cull", "armor_decal_cutout_no_cull", "item_cutout", "banner_pattern" -> Family.ENTITIES;
			case "entity_translucent", "entity_translucent_cull", "entity_translucent_emissive", "armor_translucent", "item_translucent",
					"breeze_wind", "energy_swirl" -> Family.ENTITIES_TRANSLUCENT;
			case "solid_block", "cutout_block" -> Family.BLOCK;
			case "translucent_block" -> Family.BLOCK_TRANSLUCENT;
			case "eyes" -> Family.EYES;
			case "glint" -> Family.GLINT;
			case "weather_depth_write", "weather_no_depth_write", "weather" -> Family.WEATHER;
			case "opaque_particle" -> Family.PARTICLES;
			case "translucent_particle" -> Family.PARTICLES_TRANSLUCENT;
			default -> null;
		};
	}

	/**
	 * The sky renderer's passes by their label: the vanilla pipeline it draws with and the family (render stage) the
	 * pack's program sees. The sun and the moon share a pipeline, so they are told apart by the pass, not the pipeline.
	 */
	private static final Object[][] SKY_PASSES = {
			{"Sky disc", RenderPipelines.SKY, Family.SKY},
			{"Sky dark", RenderPipelines.SKY, Family.SKY},
			{"Sunrise sunset", RenderPipelines.SUNRISE_SUNSET, Family.SUNSET},
			{"Stars", RenderPipelines.STARS, Family.STARS},
			{"Sky sun", RenderPipelines.CELESTIAL, Family.SUN},
			{"Sky moon", RenderPipelines.CELESTIAL, Family.MOON},
			{"End sky", RenderPipelines.END_SKY, Family.CUSTOM_SKY}};

	/** One pack program as used by this family: its uniform block is written once per frame. */
	private static final class Program {
		final TranslatedProgram tp;
		final int stage;
		final MappableRingBuffer ubo;
		final boolean selfReads;
		long writtenFrame = -1;

		Program(TranslatedProgram tp, int stage, boolean selfReads) {
			this.tp = tp;
			this.stage = stage;
			this.selfReads = selfReads;
			this.ubo = tp.uniformBlockSize() > 0 ? new MappableRingBuffer(() -> "Velo shader pack entities " + tp.name(),
					GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, Math.max(16, Std140.roundUp(tp.uniformBlockSize(), 16))) : null;
		}
	}

	private record Entry(RenderPipeline pipeline, Program program, boolean overlay, int[] outputs) {
	}

	private final PackRenderer renderer;
	private final PackTerrain terrain;
	private final Map<RenderPipeline, Entry> entries = new IdentityHashMap<>();
	/** The same vanilla pipelines while the hand is drawn (gbuffers_hand / _water). */
	private final Map<RenderPipeline, Entry> handEntries = new IdentityHashMap<>();
	private final Map<String, Entry> skyEntries = new HashMap<>();
	private final Map<String, Program> programs = new HashMap<>();
	private final Map<String, String> vertexWraps = new HashMap<>();
	private final Map<String, String> fragmentWraps = new HashMap<>();
	private final MappableRingBuffer extra;
	private long extraFrame = -1;
	private boolean failed;
	private int drawsThisFrame;
	private long countedFrame = -1;

	private final LoadedPack pack;

	PackEntities(PackRenderer renderer, LoadedPack pack, PackTerrain terrain) {
		this.renderer = renderer;
		this.pack = pack;
		this.terrain = terrain;
		this.extra = new MappableRingBuffer(() -> "Velo shader pack entities extra", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 80);
		List<String> broken = new ArrayList<>();
		for (RenderPipeline original : PackGpu.staticPipelines()) {
			Identifier loc = original.getLocation();
			if (!loc.getNamespace().equals("minecraft") || !loc.getPath().startsWith("pipeline/")) {
				continue;
			}
			Family family = familyOf(loc.getPath().substring("pipeline/".length()));
			if (family == null) {
				continue;
			}
			TranslatedProgram tp = pack.geometryProgram(family.chain);
			if (tp == null) {
				continue;
			}
			try {
				Program program = programs.computeIfAbsent(tp.name() + "#" + family.stage, k -> new Program(tp, family.stage, selfReads(tp)));
				for (int b : tp.drawBuffers()) {
					renderer.ensureBuffer(b);
				}
				Entry entry = build(original, program, family == Family.PARTICLES || family == Family.PARTICLES_TRANSLUCENT
						|| family == Family.WEATHER, "entity_");
				entries.put(original, entry);
				Family hand = family.hand();
				TranslatedProgram htp = hand == null ? null : pack.geometryProgram(hand.chain);
				if (htp != null) {
					Program hp = programs.computeIfAbsent(htp.name() + "#" + hand.stage, k -> new Program(htp, hand.stage, selfReads(htp)));
					for (int b : htp.drawBuffers()) {
						renderer.ensureBuffer(b);
					}
					handEntries.put(original, build(original, hp, false, "hand_"));
				} else if (family == Family.GLINT) {
					handEntries.put(original, entry);
				}
			} catch (RuntimeException ex) {
				broken.add(loc.getPath() + " (" + tp.name() + "): " + ex.getMessage());
			}
		}
		// the sky's programs (skybasic / skytextured): one pipeline per element, its render stage in its own uniform block
		Map<String, Entry> byFamily = new HashMap<>();
		for (Object[] sp : SKY_PASSES) {
			Family family = (Family) sp[2];
			RenderPipeline original = (RenderPipeline) sp[1];
			TranslatedProgram tp = pack.geometryProgram(family.chain);
			if (tp == null) {
				continue;
			}
			try {
				Entry entry = byFamily.get(family.name());
				if (entry == null) {
					Program program = programs.computeIfAbsent(tp.name() + "#" + family.stage, k -> new Program(tp, family.stage, selfReads(tp)));
					for (int b : tp.drawBuffers()) {
						renderer.ensureBuffer(b);
					}
					entry = build(original, program, false, "sky_" + family.name().toLowerCase(java.util.Locale.ROOT) + "_");
					byFamily.put(family.name(), entry);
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

	/** Our pipelines (compiled by the renderer before the pack starts). */
	List<RenderPipeline> pipelines() {
		java.util.Set<RenderPipeline> all = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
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

	/** A pipeline of ours that didn't compile: that vanilla pipeline stays vanilla. */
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

	void logReady() {
		VeloClient.LOGGER.info("Shader packs: {} entity/weather/particle pipelines, {} hand pipelines and {} sky passes use the pack's programs",
				entries.size(), handEntries.size(), skyEntries.size());
	}

	boolean usable() {
		return !failed && !entries.isEmpty();
	}

	/** Program samples a colortex it also writes (needs a copy to read from, Vulkan can't sample an attachment). */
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

	private Entry build(RenderPipeline original, Program program, boolean alwaysAlphaTest, String prefix) {
		TranslatedProgram tp = program.tp;
		VertexFormat format = original.getVertexFormatBinding(0);
		Set<String> attributes = new java.util.HashSet<>();
		for (VertexFormatElement el : format.getElements()) {
			attributes.add(el.name());
		}
		var defines = original.getShaderDefines();
		boolean overlay = attributes.contains("UV1") && PackGpu.hasSampler(original, "Sampler1")
				&& !defines.flags().contains("NO_OVERLAY");
		boolean textureMatrix = defines.flags().contains("APPLY_TEXTURE_MATRIX");
		boolean alphaTest = alwaysAlphaTest || defines.values().containsKey("ALPHA_CUTOUT") || defines.flags().contains("ALPHA_CUTOUT");
		String name = original.getLocation().getPath().replace('/', '_');
		// many pipelines share a program and the same flags: wrap once (the sources are big - ~7 ms per wrap)
		String vKey = tp.name() + "|" + new java.util.TreeSet<>(attributes) + "|" + overlay + "|" + textureMatrix;
		String fKey = tp.name() + "|" + alphaTest;
		Identifier vs = renderer.registerSource(prefix + name + "_v",
				vertexWraps.computeIfAbsent(vKey, k -> EntityWrapper.wrapVertex(tp.vertex(), attributes, overlay, textureMatrix)));
		Identifier fs = renderer.registerSource(prefix + name + "_f",
				fragmentWraps.computeIfAbsent(fKey, k -> EntityWrapper.wrapFragment(tp.fragment(), tp.vertex(), alphaTest)));
		BindGroupLayout.Builder layout = BindGroupLayout.builder();
		for (SamplerDecl s : tp.samplers()) {
			PackGpu.withSampler(layout, s.name());
		}
		if (overlay) {
			PackGpu.withSampler(layout, "Sampler1");
		}
		if (tp.uniformBlockSize() > 0) {
			layout.withUniform(TranslatedProgram.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
		}
		layout.withUniform("VeloTerrainExtra", UniformType.UNIFORM_BUFFER);
		layout.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER);
		layout.withUniform("Projection", UniformType.UNIFORM_BUFFER);
		PackStorageBuffers.declare(layout, tp);
		renderer.registerGeometry(renderer.pipelineId(prefix + name), tp);
		RenderPipeline.Builder b = RenderPipeline.builder()
				.withLocation(renderer.pipelineId(prefix + name))
				.withVertexShader(vs)
				.withFragmentShader(fs)
				.withBindGroupLayout(layout.build())
				.withCull(original.isCull())
				.withPolygonMode(original.getPolygonMode())
				.withPrimitiveTopology(original.getPrimitiveTopology())
				.withVertexBinding(0, format);
		if (original.getDepthStencilState() != null) {
			b.withDepthStencilState(original.getDepthStencilState());
		}
		Optional<BlendFunction> blend = PackGpu.colorTarget(original).blendFunction();
		boolean translucentBlend = blend.isPresent() && blend.get().equals(BlendFunction.TRANSLUCENT);
		int[] outs = tp.drawBuffers();
		for (int i = 0; i < outs.length; i++) {
			// blend.<program>[.colortex<n>] from the pack wins (packs turn it off where they pack data into a buffer)
			Optional<BlendFunction> packBlend = PackBlend.override(pack, tp.name(), outs[i]);
			if (i == 0) {
				// the program's colour (colortex0 = the main target, or the buffer the pack draws its colour into)
				ColorTargetState main = PackGpu.colorTarget(original);
				GpuFormat format0 = outs[0] == 0 ? GpuFormat.RGBA8_UNORM : renderer.bufferFormat(outs[0]);
				Optional<BlendFunction> blend0 = packBlend != null ? packBlend : main.blendFunction();
				b.withColorTargetState(i, new ColorTargetState(PackFormats.isInteger(format0) ? Optional.empty() : blend0, format0,
						main.writeMask()));
			} else if (packBlend != null) {
				GpuFormat format1 = renderer.bufferFormat(outs[i]);
				b.withColorTargetState(i, new ColorTargetState(PackFormats.isInteger(format1) ? Optional.empty() : packBlend, format1,
						ColorTargetState.WRITE_ALL));
			} else {
				// G-buffer data: written like the terrain's (translucents blend), never through an additive/odd blend
				GpuFormat format1 = renderer.bufferFormat(outs[i]);
				if (blend.isPresent() && !translucentBlend) {
					b.withColorTargetState(i, new ColorTargetState(Optional.empty(), format1, ColorTargetState.WRITE_NONE));
				} else {
					b.withColorTargetState(i, new ColorTargetState(PackFormats.isInteger(format1) ? Optional.empty() : blend, format1,
							ColorTargetState.WRITE_ALL));
				}
			}
		}
		return new Entry(b.build(), program, overlay, outs);
	}

	@Override
	public boolean draw(Object preparedObj, Object vertexBufferObj, Object indexBufferObj, Object indexTypeObj, int baseVertex, int firstIndex,
			int indexCount) {
		if (failed || !renderer.levelActive()) {
			return false;
		}
		PreparedRenderType prepared = (PreparedRenderType) preparedObj;
		boolean hand = renderer.handPhase();
		Entry e = (hand ? handEntries : entries).get(prepared.pipeline());
		if (e == null || PackGpu.outputOverridden() || !PackGpu.mainWorldDraw(prepared, hand)) {
			return false;
		}
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (hand) {
			renderer.handDrawn();
			handDraws++;
		}
		try {
			if (PackGpu.DEFER_DRAWS) {
				// the game's own pass is open (26.3): drawn into the pack's targets once it is closed (flushDeferred)
				GpuBuffer vb = (GpuBuffer) vertexBufferObj;
				GpuBuffer ib = (GpuBuffer) indexBufferObj;
				IndexType it = (IndexType) indexTypeObj;
				deferred.add(() -> draw(prepared, e, main, vb, ib, it, baseVertex, firstIndex, indexCount));
				return true;
			}
			draw(prepared, e, main, (GpuBuffer) vertexBufferObj, (GpuBuffer) indexBufferObj, (IndexType) indexTypeObj, baseVertex, firstIndex,
					indexCount);
			return true;
		} catch (RuntimeException ex) {
			fail(ex);
			return false;
		}
	}

	/** Draws held back while the game's pass was open (26.3), in their order. */
	private final List<Runnable> deferred = new ArrayList<>();

	/** Draws the held-back draws (26.3: after the game's main pass, before the hand's depth is merged). */
	@Override
	public void flushDeferred() {
		if (deferred.isEmpty()) {
			return;
		}
		List<Runnable> draws = new ArrayList<>(deferred);
		deferred.clear();
		if (failed) {
			return;
		}
		try {
			for (Runnable r : draws) {
				r.run();
			}
		} catch (RuntimeException ex) {
			fail(ex);
		}
	}

	private void draw(PreparedRenderType prepared, Entry e, RenderTarget main, GpuBuffer vertexBuffer, GpuBuffer indexBuffer, IndexType indexType,
			int baseVertex, int firstIndex, int indexCount) {
		GpuDevice device = RenderSystem.getDevice();
		CommandEncoder encoder = device.createCommandEncoder();
		long frame = renderer.frameIndex();
		if (countedFrame != frame) {
			countedFrame = frame;
			drawsThisFrame = 0;
		}
		drawsThisFrame++;
		Program p = e.program;
		writeUniforms(p, frame);
		if (p.selfReads) {
			renderer.prepareGeometryReads(encoder, p.tp);
		}
		try (RenderPass pass = descriptor(e, main.getColorTextureView(), PackGpu.depthOf(main)).open(encoder)) {
			PackGpu.setPipeline(pass, e.pipeline);
			var scissor = prepared.scissorState();
			if (scissor.enabled()) {
				pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
			}
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
			if (p.ubo != null) {
				pass.setUniform(TranslatedProgram.BLOCK_NAME, p.ubo.currentBuffer());
			}
			pass.setUniform("VeloTerrainExtra", extra.currentBuffer());
			renderer.storage().bind(pass, p.tp);
			pass.setVertexBuffer(0, vertexBuffer.slice());
			GpuTextureView sampler0 = null;
			GpuSampler sampler0Sampler = null;
			GpuTextureView sampler1 = null;
			GpuSampler sampler1Sampler = null;
			for (PreparedRenderType.Texture t : prepared.textures()) {
				if (t.name().equals("Sampler0")) {
					sampler0 = t.textureView();
					sampler0Sampler = t.sampler();
				} else if (t.name().equals("Sampler1")) {
					sampler1 = t.textureView();
					sampler1Sampler = t.sampler();
				}
			}
			bindTextures(pass, e, sampler0, sampler0Sampler, sampler1, sampler1Sampler);
			pass.setIndexBuffer(indexBuffer, indexType);
			pass.drawIndexed(indexCount, 1, firstIndex, baseVertex, 0);
		}
		if (p.selfReads) {
			renderer.endGeometryReads();
		}
	}

	/** This frame's values in the program's block (once per program and frame) and the shared extra block. */
	private void writeUniforms(Program p, long frame) {
		if (extraFrame != frame) {
			extraFrame = frame;
			extra.rotate();
			try (GpuBufferSlice.MappedView view = extra.currentBuffer().map(false, true)) {
				ByteBuffer extraData = view.data().order(ByteOrder.nativeOrder());
				renderer.glProjection().invert(new org.joml.Matrix4f()).get(0, extraData);
				renderer.writeScreen(extraData, 64);
			}
		}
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

	/** Main colour (or the G-buffer the program writes instead) plus the program's other targets, main depth. */
	private PackGpu.Desc descriptor(Entry e, GpuTextureView color, GpuTextureView depth) {
		PackGpu.Desc d = PackGpu.desc(() -> "Velo shader pack " + e.program.tp.name());
		for (int b : e.outputs) {
			d.withColorAttachment(b == 0 ? color : renderer.writeViewForGeometry(b));
		}
		if (depth != null) {
			d.withDepthAttachment(depth);
		}
		d.withRenderArea(new RenderPass.RenderArea(0, 0, color.getWidth(0), color.getHeight(0)));
		return d;
	}

	// ---- passes the game opens itself (weather, particles): its pass becomes ours, its pipelines ours -------------

	private RenderPass openPass;
	private Entry openEntry;

	@Override
	public Object openPass(String kind, Object encoderObj, Object colorObj, Object depthObj) {
		openPass = null;
		openEntry = null;
		boolean sky = kind.startsWith("sky:");
		if (failed || (!sky && !renderer.levelActive()) || PackGpu.outputOverridden()) {
			return null;
		}
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (colorObj != main.getColorTextureView()) {
			return null;
		}
		if (sky && !Boolean.getBoolean("velo.packSky")) {
			// the pack's sky programs are opt-in (-Dvelo.packSky=true): Complementary's skybasic comes out black here,
			// the other test packs look the same either way (they paint their sky in a screen pass)
			return null;
		}
		if (sky) {
			// the sky comes before the terrain: the frame's G-buffer clear and begin/prepare passes run first
			Entry e = skyEntries.get(kind.substring(4));
			if (e == null) {
				return null;
			}
			try {
				CommandEncoder encoder = (CommandEncoder) encoderObj;
				renderer.beforeTerrain(encoder, main.width, main.height);
				writeUniforms(e.program, renderer.frameIndex());
				RenderPass pass = descriptor(e, (GpuTextureView) colorObj, (GpuTextureView) depthObj).open(encoder);
				// the sky disc, stars and the sunset bind no texture: the program's block and samplers go on here
				if (e.program.ubo != null) {
					pass.setUniform(TranslatedProgram.BLOCK_NAME, e.program.ubo.currentBuffer());
				}
				pass.setUniform("VeloTerrainExtra", extra.currentBuffer());
				renderer.storage().bind(pass, e.program.tp);
				bindTextures(pass, e, null, null, null, null);
				openPass = pass;
				openEntry = e;
				skyPasses++;
				return pass;
			} catch (RuntimeException ex) {
				fail(ex);
				return null;
			}
		}
		RenderPipeline representative = switch (kind) {
			case "weather" -> PackGpu.WEATHER_PIPELINE;
			case "particles" -> RenderPipelines.OPAQUE_PARTICLE;
			case "particles_translucent" -> RenderPipelines.TRANSLUCENT_PARTICLE;
			default -> null;
		};
		Entry e = representative == null ? null : entries.get(representative);
		if (e == null) {
			return null;
		}
		try {
			CommandEncoder encoder = (CommandEncoder) encoderObj;
			writeUniforms(e.program, renderer.frameIndex());
			RenderPass pass = descriptor(e, (GpuTextureView) colorObj, (GpuTextureView) depthObj).open(encoder);
			openPass = pass;
			openEntry = e;
			passesOpened++;
			return pass;
		} catch (RuntimeException ex) {
			fail(ex);
			return null;
		}
	}

	/**
	 * 26.3: a pass the game draws into but this hook can't replace (weather into the open main pass): a stand-in pass
	 * that records the calls, replayed with the pack's pipeline into its own pass at {@link #flushDeferred}. Null: the
	 * game draws it itself.
	 */
	@Override
	public Object recordPass(String kind) {
		if (!PackGpu.DEFER_DRAWS || failed || !renderer.levelActive() || !kind.equals("weather")) {
			return null;
		}
		Entry e = entries.get(PackGpu.WEATHER_PIPELINE);
		if (e == null) {
			return null;
		}
		List<Object[]> calls = new ArrayList<>();
		Object recorder = java.lang.reflect.Proxy.newProxyInstance(RenderPass.class.getClassLoader(), new Class<?>[] {RenderPass.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					case "toString" -> "Velo recorded pass (" + kind + ")";
					default -> {
						calls.add(new Object[] {method, args});
						yield null;
					}
				});
		deferred.add(() -> replay(e, calls));
		passesOpened++;
		return recorder;
	}

	private void replay(Entry e, List<Object[]> calls) {
		if (calls.isEmpty()) {
			return;
		}
		RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		writeUniforms(e.program, renderer.frameIndex());
		try (RenderPass pass = descriptor(e, main.getColorTextureView(), PackGpu.depthOf(main)).open(encoder)) {
			for (Object[] call : calls) {
				java.lang.reflect.Method m = (java.lang.reflect.Method) call[0];
				Object[] args = (Object[]) call[1];
				switch (m.getName()) {
					case "close" -> {
					}
					case "setPipeline" -> PackGpu.setPipeline(pass, e.pipeline);
					default -> {
						try {
							m.invoke(pass, args);
						} catch (ReflectiveOperationException ex) {
							throw new IllegalStateException("replaying " + m.getName(), ex);
						}
						if (m.getName().equals("setUniform") && args.length == 3 && "Sampler0".equals(args[0])) {
							if (e.program.ubo != null) {
								pass.setUniform(TranslatedProgram.BLOCK_NAME, e.program.ubo.currentBuffer());
							}
							pass.setUniform("VeloTerrainExtra", extra.currentBuffer());
							bindTextures(pass, e, (GpuTextureView) args[1], (GpuSampler) args[2], null, null);
						}
					}
				}
			}
		}
	}

	@Override
	public Object pipelineFor(Object pass, Object original) {
		if (pass != openPass || openPass == null) {
			return original;
		}
		Entry e = entries.get((RenderPipeline) original);
		if (e != null && java.util.Arrays.equals(e.outputs, openEntry.outputs)) {
			openEntry = e;
		}
		// same targets as the pass was opened with (a pipeline we don't know draws with the pass's own program)
		return openEntry.pipeline;
	}

	@Override
	public void textureBound(Object passObj, String name, Object view, Object sampler) {
		if (passObj != openPass || openPass == null || !name.equals("Sampler0")) {
			return;
		}
		try {
			RenderPass pass = (RenderPass) passObj;
			Program p = openEntry.program;
			if (p.ubo != null) {
				pass.setUniform(TranslatedProgram.BLOCK_NAME, p.ubo.currentBuffer());
			}
			pass.setUniform("VeloTerrainExtra", extra.currentBuffer());
			renderer.storage().bind(pass, p.tp);
			bindTextures(pass, openEntry, (GpuTextureView) view, (GpuSampler) sampler, null, null);
		} catch (RuntimeException ex) {
			fail(ex);
		}
	}

	private void bindTextures(RenderPass pass, Entry e, GpuTextureView sampler0, GpuSampler sampler0Sampler, GpuTextureView sampler1,
			GpuSampler sampler1Sampler) {
		var cache = RenderSystem.getSamplerCache();
		GpuSampler nearest = cache.getClampToEdge(FilterMode.NEAREST);
		if (e.overlay) {
			if (sampler1 == null) {
				sampler1 = Minecraft.getInstance().gameRenderer.overlayTexture().getTextureView();
				sampler1Sampler = nearest;
			}
			PackGpu.bindTexture(pass, "Sampler1", sampler1, sampler1Sampler);
		}
		for (SamplerDecl s : e.program.tp.samplers()) {
			switch (s.canonicalName()) {
				case "gtexture" -> PackGpu.bindTexture(pass, s.name(), sampler0 != null ? sampler0 : renderer.whiteView(),
						sampler0Sampler != null ? sampler0Sampler : nearest);
				case "lightmap" -> PackGpu.bindTexture(pass, s.name(), Minecraft.getInstance().gameRenderer.lightmap(), cache.getClampToEdge(FilterMode.LINEAR));
				case "normals" -> PackGpu.bindTexture(pass, s.name(), renderer.flatNormalView(), nearest);
				case "specular" -> PackGpu.bindTexture(pass, s.name(), renderer.blackView(), nearest);
				default -> renderer.bindForGeometry(pass, s);
			}
		}
	}

	private void fail(Throwable t) {
		if (!failed) {
			failed = true;
			VeloClient.LOGGER.error("Shader packs: the pack's entity programs failed - entities back to the normal look", t);
		}
	}

	private long handDraws;
	private long passesOpened;
	private long skyPasses;

	/** Diagnostics: draws claimed so far this frame, hand draws and weather/particle passes in total. */
	String stats() {
		return drawsThisFrame + " entity draws this frame, " + handDraws + " hand draws, " + passesOpened + " weather/particle passes, "
				+ skyPasses + " sky passes so far"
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
		deferred.clear();
		extra.close();
		for (Program p : programs.values()) {
			if (p.ubo != null) {
				p.ubo.close();
			}
		}
	}
}
