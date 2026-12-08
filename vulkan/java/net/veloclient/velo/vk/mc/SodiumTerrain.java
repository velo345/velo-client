package net.veloclient.velo.vk.mc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.caffeinemc.mods.sodium.client.gl.attribute.GlVertexAttributeBinding;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderConstants;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderParser;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkFogMode;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.option.TextureFilteringMode;
import net.minecraft.util.Identifier;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRPushDescriptor.vkCmdPushDescriptorSetWithTemplateKHR;
import static org.lwjgl.vulkan.VK13.*;

/**
 * Sodium's terrain on the Vulkan renderer: its own shaders (read from the installed Sodium, so they stay in step with
 * it) with their loose uniforms moved into a uniform block and push constants, and its multi-draws as one indirect draw
 * per region.
 */
public final class SodiumTerrain {

	/**
	 * A shader pack's terrain programs in place of Sodium's (the pack runtime on 26.1 sets it). Sources are Sodium-style
	 * GLSL (Sodium's includes inlined, loose uniforms for its matrices) plus the pack's own blocks and samplers.
	 */
	public interface PackPrograms {
		/**
		 * {vertex, fragment} or {vertex, fragment, geometry} for this pass (the shadow pass's program when {@code shadow}), or null to keep Sodium's (in the
		 * shadow pass: draw nothing). Asked again after {@link #overrideGeneration} changes.
		 */
		String[] sources(TerrainRenderPass pass, boolean shadow);

		/**
		 * Before a pass's draws: the colour targets to draw into ({@code color}/{@code depth} are Sodium's), or null to draw
		 * Sodium's own way this time. In the shadow pass the depth target follows the colour targets (last element), and
		 * null draws nothing. Called outside any render pass.
		 */
		GpuTextureView[] begin(TerrainRenderPass pass, GpuTextureView color, GpuTextureView depth, boolean shadow);

		/** What the pack's program binds as {@code name}: {GpuTextureView, GpuSampler}, a GpuBuffer (uniform block), or null. */
		Object binding(String name);

		/** The pack's program for a pass couldn't be built: Sodium's is used from now on. */
		void failed(TerrainRenderPass pass, Throwable t);
	}

	public static volatile PackPrograms override;
	/**
	 * Inside a shadow pass (render thread): Sodium's draws go to the targets {@link PackPrograms#begin} gives for the
	 * shadow, with the shadow program - or nowhere.
	 */
	public static boolean shadowPass;
	/** Bumped when {@link #override} or its sources change. */
	public static volatile int overrideGeneration;

	private static final String BLOCK = "VeloTerrain";
	private static final int PUSH_BYTES = 16;
	/** What a pipeline binding is fed with; anything else comes from the shader pack. */
	private static final byte GLOBALS = 0, CHUNK_DATA = 1, BLOCK_TEXTURE = 2, LIGHT_TEXTURE = 3, OTHER = 4;
	private static final Pattern LOOSE = Pattern.compile(
			"(?m)^[ \\t]*uniform[ \\t]+(float|int|uint|bool|vec2|vec3|vec4|ivec2|ivec3|ivec4|mat3|mat4)[ \\t]+(\\w+)[ \\t]*;[^\\n]*$");
	private static final List<String> INPUTS = List.of("a_Position", "a_Color", "a_TexCoord", "a_LightAndData");

	/** A program as Sodium sees it, holding our pipeline. */
	private static final class Program extends GlProgram<ChunkShaderInterface> {
		final Terrain terrain;

		Program(Terrain terrain) {
			super(1, context -> terrain);
			this.terrain = terrain;
		}

		@Override
		public void bind() {
		}

		@Override
		public void unbind() {
		}

		@Override
		public void delete() {
		}
	}

	/** The state Sodium sets on its shader interface, kept until the draw. */
	private final class Terrain implements ChunkShaderInterface {
		VkPipelines.Compiled pipeline;
		/** {@link #GLOBALS} and so on, per binding of the pipeline: names are compared once, not on every draw. */
		byte[] slots;
		final Map<String, Integer> offsets = new HashMap<>();
		ByteBuffer data;
		final long push = MemoryUtil.nmemCalloc(1, PUSH_BYTES);
		boolean dirty = true;
		VkGpuTextureView color;
		VkGpuTextureView depth;
		VkRenderPassImpl.Texture blocks;
		VkRenderPassImpl.Texture light;
		GlBuffer chunkData;
		/** The pack's programs for this pass ([0] camera, [1] shadow; null: none) and the sources' generations. */
		final Terrain[] packs = new Terrain[2];
		final int[] packGenerations = {-1, -1};
		/** What this pass draws with now (set up by setupState; null: Sodium's way), its targets and (shadow) depth. */
		Terrain drawPack;
		VkGpuTextureView packDepth;
		VkGpuTextureView[] packTargets;
		VkGpuTextureView[] packExtra;
		int packKey;
		int[] packFormats;
		TerrainRenderPass terrainPass;

		@Override
		public void setupState(TerrainRenderPass pass, FogParameters fog, GpuSampler blockSampler) {
			Framebuffer target = pass.getTarget();
			color = (VkGpuTextureView) target.getColorAttachmentView();
			depth = (VkGpuTextureView) target.getDepthAttachmentView();
			MinecraftClient client = MinecraftClient.getInstance();
			GpuTextureView atlas = pass.getAtlas();
			blocks = new VkRenderPassImpl.Texture((VkGpuTextureView) atlas, (VkGpuSampler) blockSampler);
			light = new VkRenderPassImpl.Texture((VkGpuTextureView) client.gameRenderer.getLightmapTextureManager().getGlTextureView(),
					(VkGpuSampler) RenderSystem.getSamplerCache().get(FilterMode.LINEAR));

			double width = atlas.getWidth(0);
			double height = atlas.getHeight(0);
			double subTexels = 1 << device.core.limits.subTexelPrecisionBits();
			put2("u_TexCoordShrink", (float) (1.0 / 32768 - 1.0 / width / subTexels), (float) (1.0 / 32768 - 1.0 / height / subTexels));
			put2("u_TexelSize", (float) (1.0 / width), (float) (1.0 / height));
			put1("u_FadePeriodInv", (float) (1.0 / (client.options.getChunkFade().getValue() * 1000.0)));
			putInt("u_UseRGSS", client.options.getTextureFiltering().getValue() == TextureFilteringMode.RGSS ? 1 : 0);
			put4("u_FogColor", fog.red(), fog.green(), fog.blue(), fog.alpha());
			put2("u_EnvironmentFog", fog.environmentalStart(), fog.environmentalEnd());
			put2("u_RenderFog", fog.renderStart(), fog.renderEnd());
			packTargets = null;
			packDepth = null;
			drawPack = null;
			PackPrograms o = override;
			int slot = shadowPass ? 1 : 0;
			Terrain pack = packs[slot];
			if (pack != null && o != null) {
				pack.setupState(pass, fog, blockSampler);
				try {
					GpuTextureView[] targets = o.begin(pass, color, depth, shadowPass);
					int colors = targets == null ? 0 : shadowPass ? targets.length - 1 : targets.length;
					if (colors > 0) {
						packTargets = new VkGpuTextureView[colors];
						packFormats = new int[colors];
						for (int i = 0; i < colors; i++) {
							packTargets[i] = (VkGpuTextureView) targets[i];
							packFormats[i] = packTargets[i].texture().image.format();
						}
						packKey = colors > 1 ? VkPipelines.targetKey(packFormats) : packFormats[0];
						packDepth = shadowPass ? (VkGpuTextureView) targets[colors] : null;
						drawPack = pack;
					}
				} catch (RuntimeException e) {
					packs[slot] = null;
					device.stream.defer(pack::destroy);
					o.failed(pass, e);
				}
			}
		}

		@Override
		public void resetState() {
		}

		@Override
		public void setProjectionMatrix(Matrix4fc matrix) {
			matrix("u_ProjectionMatrix", matrix);
			if (drawPack != null) {
				drawPack.setProjectionMatrix(matrix);
			}
		}

		@Override
		public void setModelViewMatrix(Matrix4fc matrix) {
			matrix("u_ModelViewMatrix", matrix);
			if (drawPack != null) {
				drawPack.setModelViewMatrix(matrix);
			}
		}

		@Override
		public void setRegionOffset(float x, float y, float z) {
			MemoryUtil.memPutFloat(push, x);
			MemoryUtil.memPutFloat(push + 4, y);
			MemoryUtil.memPutFloat(push + 8, z);
			if (drawPack != null) {
				drawPack.setRegionOffset(x, y, z);
			}
		}

		@Override
		public void setChunkData(GlBuffer buffer, int time) {
			chunkData = buffer;
			MemoryUtil.memPutInt(push + 12, time);
			if (drawPack != null) {
				drawPack.setChunkData(buffer, time);
			}
		}

		private void matrix(String name, Matrix4fc matrix) {
			Integer at = offsets.get(name);
			if (at != null) {
				matrix.get(at, data);
				dirty = true;
			}
		}

		private void put1(String name, float a) {
			Integer at = offsets.get(name);
			if (at != null) {
				data.putFloat(at, a);
				dirty = true;
			}
		}

		private void putInt(String name, int a) {
			Integer at = offsets.get(name);
			if (at != null) {
				data.putInt(at, a);
				dirty = true;
			}
		}

		private void put2(String name, float a, float b) {
			Integer at = offsets.get(name);
			if (at != null) {
				data.putFloat(at, a).putFloat(at + 4, b);
				dirty = true;
			}
		}

		private void put4(String name, float a, float b, float c, float d) {
			Integer at = offsets.get(name);
			if (at != null) {
				data.putFloat(at, a).putFloat(at + 4, b).putFloat(at + 8, c).putFloat(at + 12, d);
				dirty = true;
			}
		}

		void destroy() {
			for (int i = 0; i < packs.length; i++) {
				if (packs[i] != null) {
					packs[i].destroy();
					packs[i] = null;
				}
			}
			pipeline.destroy();
			MemoryUtil.memFree(data);
			MemoryUtil.nmemFree(push);
		}
	}

	private final VkGpuDevice device;
	private final Map<TerrainRenderPass, Program> programs = new IdentityHashMap<>();
	private Terrain active;

	private long epoch;
	private long boundPipeline;
	private long boundVertex;
	private long boundVertexOffset;
	private long boundIndex;
	private long boundIndexOffset;
	private long globalsBuffer;
	private long globalsOffset;
	private long globalsSubmission;
	private Terrain globalsOwner;
	private final long descriptors = MemoryUtil.nmemCalloc(16, VkPipelines.DESCRIPTOR_STRIDE);

	SodiumTerrain(VkGpuDevice device) {
		this.device = device;
	}

	/** The program for a terrain pass; it becomes the one the next draws use. */
	public GlProgram<ChunkShaderInterface> program(TerrainRenderPass pass, ChunkVertexType vertexType) {
		Program program = programs.get(pass);
		if (program == null) {
			program = new Program(compile(pass, vertexType));
			programs.put(pass, program);
		}
		active = program.terrain;
		updatePack(program.terrain, pass, vertexType);
		return program;
	}

	/** Builds (or drops) the pack's program for this pass when the override or its sources changed. */
	private void updatePack(Terrain terrain, TerrainRenderPass pass, ChunkVertexType vertexType) {
		PackPrograms o = override;
		int generation = overrideGeneration;
		int slot = shadowPass ? 1 : 0;
		terrain.terrainPass = pass;
		if (terrain.packGenerations[slot] == generation) {
			return;
		}
		terrain.packGenerations[slot] = generation;
		if (terrain.packs[slot] != null) {
			Terrain old = terrain.packs[slot];
			terrain.packs[slot] = null;
			device.stream.defer(old::destroy);
		}
		if (o == null) {
			return;
		}
		try {
			String[] sources = o.sources(pass, shadowPass);
			if (sources != null) {
				terrain.packs[slot] = compile(pass, vertexType, sources[0], sources.length > 2 ? sources[2] : null, sources[1],
						shadowPass ? "shader pack shadow" : "shader pack terrain");
			}
		} catch (RuntimeException e) {
			o.failed(pass, e);
		}
	}

	private Terrain compile(TerrainRenderPass pass, ChunkVertexType vertexType) {
		ShaderConstants constants = new ChunkShaderOptions(ChunkFogMode.SMOOTH, pass, vertexType).constants();
		String vertex = source("blocks/block_layer_opaque.vsh", constants);
		String fragment = source("blocks/block_layer_opaque.fsh", constants);
		return compile(pass, vertexType, vertex, null, fragment, "sodium terrain");
	}

	/** Sodium's include ("chunk_vertex.glsl", "chunk_matrices.glsl", ...) with Sodium's #version/#import lines left out. */
	public static String include(String name) {
		return ShaderLoader.getShaderSource(Identifier.of("sodium", "include/" + name)).lines()
				.filter(l -> !l.startsWith("#version") && !l.startsWith("#import")).reduce("", (a, l) -> a + l + "\n");
	}

	private Terrain compile(TerrainRenderPass pass, ChunkVertexType vertexType, String vertex, String geometry, String fragment,
			String label) {

		// loose uniforms can't exist in Vulkan: the per-region ones become push constants, the rest one block
		Map<String, String> members = new LinkedHashMap<>();
		for (String source : geometry == null ? new String[] {vertex, fragment} : new String[] {vertex, geometry, fragment}) {
			for (Matcher m = LOOSE.matcher(source); m.find(); ) {
				if (!m.group(2).equals("u_RegionOffset") && !m.group(2).equals("u_CurrentTime")) {
					members.putIfAbsent(m.group(2), m.group(1));
				}
			}
		}
		Terrain terrain = new Terrain();
		StringBuilder block = new StringBuilder("layout(push_constant) uniform VeloPush { vec3 u_RegionOffset; int u_CurrentTime; };\n")
				.append("layout(std140) uniform ").append(BLOCK).append(" {\n");
		int size = 0;
		for (Map.Entry<String, String> member : members.entrySet()) {
			String type = member.getValue();
			int align = switch (type) {
				case "float", "int", "uint", "bool" -> 4;
				case "vec2", "ivec2" -> 8;
				default -> 16;
			};
			int bytes = switch (type) {
				case "float", "int", "uint", "bool" -> 4;
				case "vec2", "ivec2" -> 8;
				case "vec3", "ivec3" -> 12;
				case "mat3" -> 48;
				case "mat4" -> 64;
				default -> 16;
			};
			size = (size + align - 1) / align * align;
			terrain.offsets.put(member.getKey(), size);
			size += bytes;
			block.append("    ").append(type).append(' ').append(member.getKey()).append(";\n");
		}
		block.append("};\n");
		terrain.data = MemoryUtil.memCalloc((size + 15) / 16 * 16);

		List<VkPipelines.Attribute> attributes = new ArrayList<>();
		GlVertexAttributeBinding[] bindings = vertexType.getVertexFormat().getShaderBindings();
		int stride = vertexType.getVertexFormat().getStride();
		for (GlVertexAttributeBinding binding : bindings) {
			attributes.add(new VkPipelines.Attribute(binding.getIndex(), format(binding), binding.getPointer()));
		}
		terrain.pipeline = device.pipelines.custom(pass.getPipeline(), declare(vertex, block.toString()),
				geometry == null ? null : declare(geometry, block.toString()), declare(fragment, block.toString()), INPUTS, attributes.toArray(VkPipelines.Attribute[]::new), stride, PUSH_BYTES,
				label);
		VkPipelines.Binding[] declared = terrain.pipeline.bindings;
		terrain.slots = new byte[declared.length];
		for (int i = 0; i < declared.length; i++) {
			terrain.slots[i] = switch (declared[i].name()) {
				case BLOCK -> GLOBALS;
				case "ChunkData" -> CHUNK_DATA;
				case "u_BlockTex" -> BLOCK_TEXTURE;
				case "u_LightTex" -> LIGHT_TEXTURE;
				default -> OTHER;
			};
		}
		return terrain;
	}

	private static String source(String name, ShaderConstants constants) {
		return ShaderParser.parseShader(ShaderLoader.getShaderSource(Identifier.of("sodium", name)), constants).src();
	}

	/** Takes the loose declarations out and puts the blocks after the #version and #define lines. */
	private static String declare(String source, String block) {
		String body = LOOSE.matcher(source).replaceAll("");
		Matcher main = Pattern.compile("(?m)^[ \\t]*(?:precision|in|out|uniform|layout|const|struct|vec\\d|uvec\\d|uint|float|void|bool)\\b").matcher(body);
		int at = main.find() ? main.start() : body.length();
		return body.substring(0, at) + block + body.substring(at);
	}

	/** GL's attribute description to a Vulkan format. */
	private static int format(GlVertexAttributeBinding binding) {
		int count = binding.getCount();
		int[] formats = switch (binding.getFormat()) {
			case 0x1405 -> binding.isIntType()
					? new int[] {VK_FORMAT_R32_UINT, VK_FORMAT_R32G32_UINT, VK_FORMAT_R32G32B32_UINT, VK_FORMAT_R32G32B32A32_UINT}
					: null;
			case 0x1403 -> binding.isIntType()
					? new int[] {VK_FORMAT_R16_UINT, VK_FORMAT_R16G16_UINT, VK_FORMAT_R16G16B16_UINT, VK_FORMAT_R16G16B16A16_UINT}
					: binding.isNormalized()
							? new int[] {VK_FORMAT_R16_UNORM, VK_FORMAT_R16G16_UNORM, VK_FORMAT_R16G16B16_UNORM, VK_FORMAT_R16G16B16A16_UNORM}
							: new int[] {VK_FORMAT_R16_USCALED, VK_FORMAT_R16G16_USCALED, VK_FORMAT_R16G16B16_USCALED,
									VK_FORMAT_R16G16B16A16_USCALED};
			case 0x1401 -> binding.isIntType()
					? new int[] {VK_FORMAT_R8_UINT, VK_FORMAT_R8G8_UINT, VK_FORMAT_R8G8B8_UINT, VK_FORMAT_R8G8B8A8_UINT}
					: binding.isNormalized()
							? new int[] {VK_FORMAT_R8_UNORM, VK_FORMAT_R8G8_UNORM, VK_FORMAT_R8G8B8_UNORM, VK_FORMAT_R8G8B8A8_UNORM}
							: new int[] {VK_FORMAT_R8_USCALED, VK_FORMAT_R8G8_USCALED, VK_FORMAT_R8G8B8_USCALED, VK_FORMAT_R8G8B8A8_USCALED};
			case 0x1406 -> new int[] {VK_FORMAT_R32_SFLOAT, VK_FORMAT_R32G32_SFLOAT, VK_FORMAT_R32G32B32_SFLOAT,
					VK_FORMAT_R32G32B32A32_SFLOAT};
			default -> null;
		};
		if (formats == null) {
			throw new IllegalStateException("Unknown Sodium vertex attribute type " + binding.getFormat());
		}
		return formats[count - 1];
	}

	void draw(SodiumCommands commandList, SodiumTessellation tessellation, MultiDrawBatch batch, GlIndexType indexType) {
		Terrain terrain = active;
		int count = batch.size;
		if (terrain == null || tessellation == null || count <= 0 || !terrain.pipeline.valid) {
			return;
		}
		VkStream stream = device.stream;
		VkGpuTextureView color = terrain.color;
		VkGpuTextureView depth = terrain.depth;
		VkGpuTextureView[] extra = null;
		int colorKey;
		int[] formats = null;
		PackPrograms packOverride = override;
		if (shadowPass && (terrain.drawPack == null || !terrain.drawPack.pipeline.valid || packOverride == null)) {
			return; // a shadow pass without the pack's shadow program draws nothing
		}
		if (terrain.drawPack != null && terrain.packTargets != null && terrain.drawPack.pipeline.valid && packOverride != null) {
			VkGpuTextureView[] targets = terrain.packTargets;
			color = targets[0];
			if (terrain.packDepth != null) {
				depth = terrain.packDepth;
			}
			extra = targets.length > 1 ? (terrain.packExtra != null && terrain.packExtra.length == targets.length - 1
					&& sameViews(terrain.packExtra, targets) ? terrain.packExtra
					: (terrain.packExtra = java.util.Arrays.copyOfRange(targets, 1, targets.length))) : null;
			colorKey = terrain.packKey;
			formats = targets.length > 1 ? terrain.packFormats : null;
			terrain = terrain.drawPack;
		} else {
			packOverride = null;
			colorKey = color.texture().image.format();
		}
		VkCommandBuffer commands = stream.beginRendering(color, extra, depth, false, 0, false, 1f);
		stream.statDraws++;
		if (epoch != stream.epoch || stream.boundBy != this) {
			epoch = stream.epoch;
			stream.boundBy = this;
			boundPipeline = 0;
			boundVertex = 0;
			boundIndex = 0;
			try (MemoryStack stack = stackPush()) {
				VkViewport.Buffer viewport = VkViewport.calloc(1, stack);
				viewport.get(0).width(color.getWidth(0)).height(color.getHeight(0)).maxDepth(1f);
				vkCmdSetViewport(commands, 0, viewport);
				VkRect2D.Buffer scissor = VkRect2D.calloc(1, stack);
				scissor.get(0).extent().set(color.getWidth(0), color.getHeight(0));
				vkCmdSetScissor(commands, 0, scissor);
			}
		}
		long pipeline = terrain.pipeline.variant(colorKey, formats, depth == null ? 0 : depth.texture().image.format());
		if (pipeline != boundPipeline) {
			vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
			boundPipeline = pipeline;
		}
		if (terrain.dirty || globalsOwner != terrain || globalsSubmission != stream.serial()) {
			int size = terrain.data.capacity();
			VkStream.Slice slice = stream.allocateForGpu(size);
			MemoryUtil.memCopy(MemoryUtil.memAddress(terrain.data, 0), slice.address, size);
			globalsBuffer = slice.buffer;
			globalsOffset = slice.offset;
			globalsSubmission = stream.serial();
			globalsOwner = terrain;
			terrain.dirty = false;
		}

		VkPipelines.Binding[] bindings = terrain.pipeline.bindings;
		for (int i = 0; i < bindings.length; i++) {
			long at = descriptors + (long) i * VkPipelines.DESCRIPTOR_STRIDE;
			switch (terrain.slots[i]) {
				case GLOBALS -> buffer(at, globalsBuffer, globalsOffset, terrain.data.capacity());
				case CHUNK_DATA -> {
					if (tessellation.chunkData != terrain.chunkData) {
						tessellation.chunkData = terrain.chunkData;
						tessellation.chunkStorage = commandList.storage(terrain.chunkData);
					}
					SodiumCommands.Storage data = tessellation.chunkStorage;
					buffer(at, commandList.handle(data), SodiumCommands.offset(data), Math.min(device.maxUniformRange, data.size));
				}
				case BLOCK_TEXTURE -> texture(at, terrain.blocks);
				case LIGHT_TEXTURE -> texture(at, terrain.light);
				default -> {
					Object bound = packOverride == null ? null : packOverride.binding(bindings[i].name());
					VkPipelines.Kind kind = bindings[i].kind();
					if (bound instanceof Object[] pair && kind == VkPipelines.Kind.SAMPLER) {
						texture(at, new VkRenderPassImpl.Texture((VkGpuTextureView) pair[0], (VkGpuSampler) pair[1]));
					} else if (bound instanceof Object[] pair && kind == VkPipelines.Kind.STORAGE_IMAGE) {
						buffer(at, 0, ((VkGpuTextureView) pair[0]).sampled, VK_IMAGE_LAYOUT_GENERAL);
					} else if (bound instanceof VkGpuBuffer ubo && kind == VkPipelines.Kind.UNIFORM) {
						buffer(at, ubo.handle(), ubo.offset(), Math.min(device.maxUniformRange, ubo.size()));
					} else if (bound instanceof VkGpuBuffer ssbo && kind == VkPipelines.Kind.STORAGE_BUFFER) {
						buffer(at, ssbo.handle(), ssbo.offset(), ssbo.size());
					} else if (kind == VkPipelines.Kind.SAMPLER) {
						texture(at, bindings[i].volume() ? device.blankVolume : bindings[i].cube() ? device.blankCube : device.blank);
					} else if (kind == VkPipelines.Kind.STORAGE_IMAGE) {
						buffer(at, 0, device.blankStorage.sampled, VK_IMAGE_LAYOUT_GENERAL);
					} else if (kind == VkPipelines.Kind.STORAGE_BUFFER) {
						VkGpuBuffer zero = (VkGpuBuffer) device.zeroUniform.buffer();
						buffer(at, zero.handle(), zero.offset() + device.zeroUniform.offset(), device.zeroUniform.length());
					} else {
						buffer(at, ((VkGpuBuffer) device.zeroUniform.buffer()).handle(), 0, device.maxUniformRange);
					}
				}
			}
		}
		vkCmdPushDescriptorSetWithTemplateKHR(commands, terrain.pipeline.template, terrain.pipeline.layout, 0, descriptors);
		nvkCmdPushConstants(commands, terrain.pipeline.layout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0,
				PUSH_BYTES, terrain.push);

		SodiumCommands.Storage vertexStorage = tessellation.vertexStorage;
		if (vertexStorage == null) {
			tessellation.vertexStorage = vertexStorage = commandList.storage(tessellation.vertices);
		}
		long vertices = commandList.handle(vertexStorage);
		long vertexOffset = SodiumCommands.offset(vertexStorage);
		if (vertices != boundVertex || vertexOffset != boundVertexOffset) {
			try (MemoryStack stack = stackPush()) {
				vkCmdBindVertexBuffers(commands, 0, stack.longs(vertices), stack.longs(vertexOffset));
			}
			boundVertex = vertices;
			boundVertexOffset = vertexOffset;
		}
		SodiumCommands.Storage indexStorage = tessellation.indexStorage;
		if (indexStorage == null) {
			tessellation.indexStorage = indexStorage = commandList.storage(tessellation.indices);
		}
		long indices = commandList.handle(indexStorage);
		long indexOffset = SodiumCommands.offset(indexStorage);
		if (indices != boundIndex || indexOffset != boundIndexOffset) {
			vkCmdBindIndexBuffer(commands, indices, indexOffset, VK_INDEX_TYPE_UINT32);
			boundIndex = indices;
			boundIndexOffset = indexOffset;
		}

		// glMultiDrawElementsBaseVertex's arrays as indirect commands
		int shift = Integer.numberOfTrailingZeros(indexType.getStride());
		VkStream.Slice indirect = stream.allocateForGpu((long) count * 20);
		long out = indirect.address;
		long elementCounts = batch.pElementCount;
		long elementPointers = batch.pElementPointer;
		long baseVertices = batch.pBaseVertex;
		for (int i = 0; i < count; i++) {
			// indexCount + instanceCount 1, firstIndex + vertexOffset, firstInstance 0
			MemoryUtil.memPutLong(out, MemoryUtil.memGetInt(elementCounts + (long) i * 4) & 0xFFFFFFFFL | 1L << 32);
			MemoryUtil.memPutLong(out + 8, MemoryUtil.memGetAddress(elementPointers + (long) i * 8) >>> shift & 0xFFFFFFFFL
					| (long) MemoryUtil.memGetInt(baseVertices + (long) i * 4) << 32);
			MemoryUtil.memPutInt(out + 16, 0);
			out += 20;
		}
		if (device.core.multiDrawIndirect) {
			vkCmdDrawIndexedIndirect(commands, indirect.buffer, indirect.offset, count, 20);
		} else {
			for (int i = 0; i < count; i++) {
				vkCmdDrawIndexedIndirect(commands, indirect.buffer, indirect.offset + i * 20L, 1, 20);
			}
		}
	}

	/** Whether {@code extra} holds targets 1.. (the array object stays the same while they do: the rendering instance continues). */
	private static boolean sameViews(VkGpuTextureView[] extra, VkGpuTextureView[] targets) {
		for (int i = 0; i < extra.length; i++) {
			if (extra[i] != targets[i + 1]) {
				return false;
			}
		}
		return true;
	}

	private static void buffer(long at, long buffer, long offset, long range) {
		MemoryUtil.memPutLong(at, buffer);
		MemoryUtil.memPutLong(at + 8, offset);
		MemoryUtil.memPutLong(at + 16, range);
	}

	private static void texture(long at, VkRenderPassImpl.Texture texture) {
		MemoryUtil.memPutLong(at, texture.sampler().handle);
		MemoryUtil.memPutLong(at + 8, texture.view().sampled);
		MemoryUtil.memPutLong(at + 16, VK_IMAGE_LAYOUT_GENERAL);
	}

	/** Forgets compiled programs (shader reload). The GPU must be idle. */
	void clear() {
		programs.values().forEach(program -> program.terrain.destroy());
		programs.clear();
		active = null;
		globalsOwner = null;
	}

	void close() {
		clear();
		MemoryUtil.nmemFree(descriptors);
	}
}
