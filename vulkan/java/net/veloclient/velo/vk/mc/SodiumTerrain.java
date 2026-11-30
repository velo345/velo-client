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

	private static final String BLOCK = "VeloTerrain";
	private static final int PUSH_BYTES = 16;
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
		final Map<String, Integer> offsets = new HashMap<>();
		ByteBuffer data;
		final long push = MemoryUtil.nmemCalloc(1, PUSH_BYTES);
		boolean dirty = true;
		VkGpuTextureView color;
		VkGpuTextureView depth;
		VkRenderPassImpl.Texture blocks;
		VkRenderPassImpl.Texture light;
		GlBuffer chunkData;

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
		}

		@Override
		public void resetState() {
		}

		@Override
		public void setProjectionMatrix(Matrix4fc matrix) {
			matrix("u_ProjectionMatrix", matrix);
		}

		@Override
		public void setModelViewMatrix(Matrix4fc matrix) {
			matrix("u_ModelViewMatrix", matrix);
		}

		@Override
		public void setRegionOffset(float x, float y, float z) {
			MemoryUtil.memPutFloat(push, x);
			MemoryUtil.memPutFloat(push + 4, y);
			MemoryUtil.memPutFloat(push + 8, z);
		}

		@Override
		public void setChunkData(GlBuffer buffer, int time) {
			chunkData = buffer;
			MemoryUtil.memPutInt(push + 12, time);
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
		return program;
	}

	private Terrain compile(TerrainRenderPass pass, ChunkVertexType vertexType) {
		ShaderConstants constants = new ChunkShaderOptions(ChunkFogMode.SMOOTH, pass, vertexType).constants();
		String vertex = source("blocks/block_layer_opaque.vsh", constants);
		String fragment = source("blocks/block_layer_opaque.fsh", constants);

		// loose uniforms can't exist in Vulkan: the per-region ones become push constants, the rest one block
		Map<String, String> members = new LinkedHashMap<>();
		for (String source : new String[] {vertex, fragment}) {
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
				declare(fragment, block.toString()), INPUTS, attributes.toArray(VkPipelines.Attribute[]::new), stride, PUSH_BYTES,
				"sodium terrain");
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
		VkCommandBuffer commands = stream.beginRendering(color, depth, false, 0, false, 1f);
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
		long pipeline = terrain.pipeline.variant(color.texture().image.format(), depth == null ? 0 : depth.texture().image.format());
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
			switch (bindings[i].name()) {
				case BLOCK -> buffer(at, globalsBuffer, globalsOffset, terrain.data.capacity());
				case "ChunkData" -> buffer(at, commandList.handle(terrain.chunkData), commandList.offset(terrain.chunkData),
						Math.min(device.maxUniformRange, commandList.storage(terrain.chunkData).size));
				case "u_BlockTex" -> texture(at, terrain.blocks);
				case "u_LightTex" -> texture(at, terrain.light);
				default -> {
					if (bindings[i].kind() == VkPipelines.Kind.SAMPLER) {
						texture(at, device.blank);
					} else {
						buffer(at, ((VkGpuBuffer) device.zeroUniform.buffer()).handle(), 0, device.maxUniformRange);
					}
				}
			}
		}
		vkCmdPushDescriptorSetWithTemplateKHR(commands, terrain.pipeline.template, terrain.pipeline.layout, 0, descriptors);
		nvkCmdPushConstants(commands, terrain.pipeline.layout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0,
				PUSH_BYTES, terrain.push);

		long vertices = commandList.handle(tessellation.vertices);
		long vertexOffset = commandList.offset(tessellation.vertices);
		if (vertices != boundVertex || vertexOffset != boundVertexOffset) {
			try (MemoryStack stack = stackPush()) {
				vkCmdBindVertexBuffers(commands, 0, stack.longs(vertices), stack.longs(vertexOffset));
			}
			boundVertex = vertices;
			boundVertexOffset = vertexOffset;
		}
		long indices = commandList.handle(tessellation.indices);
		long indexOffset = commandList.offset(tessellation.indices);
		if (indices != boundIndex || indexOffset != boundIndexOffset) {
			vkCmdBindIndexBuffer(commands, indices, indexOffset, VK_INDEX_TYPE_UINT32);
			boundIndex = indices;
			boundIndexOffset = indexOffset;
		}

		// glMultiDrawElementsBaseVertex's arrays as indirect commands
		int shift = Integer.numberOfTrailingZeros(indexType.getStride());
		VkStream.Slice indirect = stream.allocateForGpu((long) count * 20);
		long out = indirect.address;
		for (int i = 0; i < count; i++) {
			MemoryUtil.memPutInt(out, MemoryUtil.memGetInt(batch.pElementCount + (long) i * 4));
			MemoryUtil.memPutInt(out + 4, 1);
			MemoryUtil.memPutInt(out + 8, (int) (MemoryUtil.memGetAddress(batch.pElementPointer + (long) i * 8) >>> shift));
			MemoryUtil.memPutInt(out + 12, MemoryUtil.memGetInt(batch.pBaseVertex + (long) i * 4));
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
