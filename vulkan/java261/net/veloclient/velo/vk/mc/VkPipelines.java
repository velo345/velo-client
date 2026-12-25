package net.veloclient.velo.vk.mc;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.UniformType;
import net.veloclient.velo.vk.core.ShaderCompiler;
import net.veloclient.velo.vk.core.ShaderTranslator;
import net.veloclient.velo.vk.core.VkCore;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static net.veloclient.velo.vk.core.VkCore.check;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR;
import static org.lwjgl.vulkan.VK13.*;

/** Turns Minecraft's render pipelines into Vulkan ones. */
final class VkPipelines {

	private static final Logger LOGGER = LoggerFactory.getLogger("velo-vulkan");
	/** Bytes one descriptor takes in the data an update template reads. */
	static final int DESCRIPTOR_STRIDE = 24;

	enum Kind {
		UNIFORM, TEXEL, SAMPLER, STORAGE_IMAGE, STORAGE_BUFFER
	}

	/** One vertex attribute of binding 0. */
	record Attribute(int location, int format, int offset) {
	}

	/** What goes into binding {@code index}: looked up by {@code name} at draw time. */
	record Binding(String name, Kind kind, int texelFormat, boolean cube, VkSlot slot, boolean volume) {

		Binding(String name, Kind kind, int texelFormat, boolean cube, VkSlot slot) {
			this(name, kind, texelFormat, cube, slot, false);
		}
	}

	/** A shader pack's compute program: its pipeline and bindings (looked up by name in the device's slots). */
	final class ComputeCompiled {
		Binding[] bindings = new Binding[0];
		long setLayout;
		long layout;
		long template;
		long pipeline;
		long module;

		void destroy() {
			VkDevice device = core.device;
			vkDestroyPipeline(device, pipeline, null);
			if (template != 0) {
				vkDestroyDescriptorUpdateTemplate(device, template, null);
			}
			vkDestroyPipelineLayout(device, layout, null);
			vkDestroyDescriptorSetLayout(device, setLayout, null);
			vkDestroyShaderModule(device, module, null);
		}
	}

	/** Compiles a compute program (Vulkan GLSL from a pack, bindings numbered here); throws with the compiler's message. */
	ComputeCompiled compute(String source, String name) {
		ShaderTranslator.Compute program = ShaderTranslator.translateCompute(source);
		ComputeCompiled compiled = new ComputeCompiled();
		ByteBuffer code = compiler.compileCompute(program.source(), name);
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateShaderModule(core.device, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code), null, p),
					"compute module " + name);
			compiled.module = p.get(0);
		} finally {
			MemoryUtil.memFree(code);
		}
		int count = program.uniformBlocks().size() + program.samplers().size();
		Binding[] bindings = new Binding[count];
		program.uniformBlocks().forEach((n, index) -> bindings[index] = new Binding(n,
				program.storageBuffers().contains(n) ? Kind.STORAGE_BUFFER : Kind.UNIFORM, 0, false, slots.apply(n)));
		program.samplers().forEach((n, index) -> bindings[index] = new Binding(n,
				program.storageImages().contains(n) ? Kind.STORAGE_IMAGE : Kind.SAMPLER, 0, program.cubeSamplers().contains(n), slots.apply(n),
				program.volumeSamplers().contains(n)));
		compiled.bindings = bindings;
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			VkDescriptorSetLayoutCreateInfo info = VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
					.flags(VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR);
			if (count > 0) {
				VkDescriptorSetLayoutBinding.Buffer entries = VkDescriptorSetLayoutBinding.calloc(count, stack);
				for (int i = 0; i < count; i++) {
					entries.get(i).binding(i).descriptorType(type(bindings[i].kind())).descriptorCount(1).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
				}
				info.pBindings(entries);
			}
			check(vkCreateDescriptorSetLayout(core.device, info, null, p), "compute set layout");
			compiled.setLayout = p.get(0);
			check(vkCreatePipelineLayout(core.device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
					.pSetLayouts(stack.longs(compiled.setLayout)), null, p), "compute pipeline layout");
			compiled.layout = p.get(0);
			if (count > 0) {
				VkDescriptorUpdateTemplateEntry.Buffer entries = VkDescriptorUpdateTemplateEntry.calloc(count, stack);
				for (int i = 0; i < count; i++) {
					entries.get(i).dstBinding(i).descriptorCount(1).descriptorType(type(bindings[i].kind()))
							.offset((long) i * DESCRIPTOR_STRIDE).stride(DESCRIPTOR_STRIDE);
				}
				check(vkCreateDescriptorUpdateTemplate(core.device, VkDescriptorUpdateTemplateCreateInfo.calloc(stack).sType$Default()
						.pDescriptorUpdateEntries(entries)
						.templateType(org.lwjgl.vulkan.KHRPushDescriptor.VK_DESCRIPTOR_UPDATE_TEMPLATE_TYPE_PUSH_DESCRIPTORS_KHR)
						.pipelineBindPoint(VK_PIPELINE_BIND_POINT_COMPUTE).pipelineLayout(compiled.layout).set(0), null, p),
						"compute update template");
				compiled.template = p.get(0);
			}
			VkComputePipelineCreateInfo.Buffer pipeline = VkComputePipelineCreateInfo.calloc(1, stack);
			pipeline.get(0).sType$Default().layout(compiled.layout).stage().sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT)
					.module(compiled.module).pName(stack.UTF8("main"));
			check(vkCreateComputePipelines(core.device, pipelineCache, pipeline, null, p), "compute pipeline " + name);
			compiled.pipeline = p.get(0);
		}
		return compiled;
	}

	final class Compiled implements CompiledRenderPipeline {
		final RenderPipeline info;
		boolean valid;
		Binding[] bindings = new Binding[0];
		final Map<String, Integer> byName = new HashMap<>();
		long setLayout;
		long layout;
		long template;
		private Attribute[] attributes = new Attribute[0];
		private int stride;
		private int pushBytes;
		private long vertexModule;
		private long fragmentModule;
		/** Shader packs' geometry stage, or 0. */
		private long geometryModule;
		// the one or two target formats a pipeline is actually used with
		private long[] variantKeys = new long[2];
		private long[] variants = new long[2];
		private int variantCount;

		Compiled(RenderPipeline info) {
			this.info = info;
		}

		@Override
		public boolean isValid() {
			return valid;
		}

		/**
		 * The pipeline for these target formats. Blending is read each time: mods change a RenderPipeline's blend function
		 * while the game runs (Gnetum, to keep alpha in its HUD cache), and OpenGL applies whatever it says then.
		 */
		long variant(int colorFormat, int depthFormat) {
			return variant(colorFormat, null, depthFormat);
		}

		/**
		 * {@code targets}: all colour formats of a multi-target pass (see {@link #targetKey}), {@code colorKey} then is
		 * that tuple's key; null for a plain one-target pass.
		 */
		long variant(int colorKey, int[] targets, int depthFormat) {
			int colorFormat = colorKey;
			long key = (long) colorFormat << 40 | (long) depthFormat << 20 | blendCode(info);
			for (int i = 0; i < variantCount; i++) {
				if (variantKeys[i] == key) {
					return variants[i];
				}
			}
			long pipeline = createVariant(this, targets == null ? new int[] {colorFormat} : targets, depthFormat);
			if (variantCount == variants.length) {
				variantKeys = java.util.Arrays.copyOf(variantKeys, variantCount * 2);
				variants = java.util.Arrays.copyOf(variants, variantCount * 2);
			}
			variantKeys[variantCount] = key;
			variants[variantCount++] = pipeline;
			return pipeline;
		}

		void destroy() {
			VkDevice device = core.device;
			for (int i = 0; i < variantCount; i++) {
				vkDestroyPipeline(device, variants[i], null);
			}
			variantCount = 0;
			if (template != 0) {
				vkDestroyDescriptorUpdateTemplate(device, template, null);
			}
			if (layout != 0) {
				vkDestroyPipelineLayout(device, layout, null);
			}
			if (setLayout != 0) {
				vkDestroyDescriptorSetLayout(device, setLayout, null);
			}
		}
	}

	/** Compiled pipelines (and their variants) alive. */
	String stats() {
		int variants = 0;
		for (Compiled compiled : pipelines.values()) {
			variants += compiled.variantCount;
		}
		return pipelines.size() + " pipelines (" + variants + " variants)";
	}

	private static int blendCode(RenderPipeline pipeline) {
		java.util.Optional<BlendFunction> blend = pipeline.getColorTargetState().blendFunction();
		if (blend.isEmpty()) {
			return 0;
		}
		BlendFunction b = blend.get();
		return 1 | b.sourceColor().ordinal() << 1 | b.destColor().ordinal() << 5 | b.sourceAlpha().ordinal() << 9
				| b.destAlpha().ordinal() << 13;
	}

	private final VkCore core;
	private final java.util.function.Function<String, VkSlot> slots;
	private final ShaderSource defaultSources;
	private final Path cacheDir;
	private final ShaderCompiler compiler = new ShaderCompiler();
	private final Map<RenderPipeline, Compiled> pipelines = new IdentityHashMap<>();
	private final Map<String, Long> modules = new HashMap<>();
	private final long pipelineCache;

	VkPipelines(VkCore core, java.util.function.Function<String, VkSlot> slots, ShaderSource defaultSources, Path cacheDir) {
		this.core = core;
		this.slots = slots;
		this.defaultSources = defaultSources;
		this.cacheDir = cacheDir;
		try {
			Files.createDirectories(cacheDir.resolve("spv"));
		} catch (IOException e) {
			LOGGER.warn("No shader cache: {}", e.toString());
		}
		ByteBuffer initial = null;
		try {
			Path file = cacheDir.resolve("pipelines.bin");
			if (Files.exists(file)) {
				byte[] bytes = Files.readAllBytes(file);
				initial = MemoryUtil.memAlloc(bytes.length).put(bytes).flip();
			}
		} catch (IOException ignored) {
		}
		try (MemoryStack stack = stackPush()) {
			VkPipelineCacheCreateInfo info = VkPipelineCacheCreateInfo.calloc(stack).sType$Default();
			if (initial != null) {
				info.pInitialData(initial);
			}
			LongBuffer p = stack.mallocLong(1);
			check(vkCreatePipelineCache(core.device, info, null, p), "pipeline cache");
			pipelineCache = p.get(0);
		} finally {
			if (initial != null) {
				MemoryUtil.memFree(initial);
			}
		}
	}

	/** The compiled pipeline for drawing, using the resource manager's shader sources. */
	Compiled get(RenderPipeline pipeline) {
		Compiled compiled = pipelines.get(pipeline);
		if (compiled == null) {
			compiled = compile(pipeline, defaultSources);
			pipelines.put(pipeline, compiled);
		}
		return compiled;
	}

	Compiled precompile(RenderPipeline pipeline, ShaderSource sources) {
		Compiled compiled = pipelines.get(pipeline);
		if (compiled == null) {
			compiled = compile(pipeline, sources == null ? defaultSources : sources);
			pipelines.put(pipeline, compiled);
		}
		return compiled;
	}

	private Compiled compile(RenderPipeline pipeline, ShaderSource sources) {
		Compiled compiled = new Compiled(pipeline);
		try {
			String vertex = sources.get(pipeline.getVertexShader(), ShaderType.VERTEX);
			String fragment = sources.get(pipeline.getFragmentShader(), ShaderType.FRAGMENT);
			if (vertex == null || fragment == null) {
				LOGGER.error("No shader source for pipeline {} ({} / {})", pipeline.getLocation(), pipeline.getVertexShader(),
						pipeline.getFragmentShader());
				return compiled;
			}
			Map<String, String> defines = new LinkedHashMap<>(pipeline.getShaderDefines().values());
			for (String flag : pipeline.getShaderDefines().flags()) {
				defines.put(flag, "");
			}
			List<String> inputs = pipeline.getVertexFormat().getElementAttributeNames();
			ShaderTranslator.Program program = ShaderTranslator.translate(vertex, fragment, id -> null, defines, inputs);
			compiled.vertexModule = module(program.vertex(), true, pipeline.getVertexShader().toString());
			compiled.fragmentModule = module(program.fragment(), false, pipeline.getFragmentShader().toString());
			VertexFormat format = pipeline.getVertexFormat();
			List<VertexFormatElement> elements = format.getElements();
			compiled.attributes = new Attribute[elements.size()];
			compiled.stride = format.getVertexSize();
			for (int i = 0; i < elements.size(); i++) {
				VertexFormatElement element = elements.get(i);
				int offset = format.getOffset(element);
				compiled.attributes[i] = new Attribute(i, VkFormats.attribute(element, format.getVertexSize() - offset,
						program.floatInputs().contains(inputs.get(i))), offset);
			}
			createLayout(compiled, program);
			compiled.valid = true;
		} catch (RuntimeException e) {
			LOGGER.error("Couldn't compile pipeline {}: {}", pipeline.getLocation(), e.getMessage());
		}
		return compiled;
	}

	/**
	 * A pipeline from shaders and a vertex layout of our own (Sodium's terrain): {@code state} supplies blending, depth
	 * and culling, {@code pushBytes} a push constant range.
	 */
	Compiled custom(RenderPipeline state, String vertex, String fragment, List<String> inputs, Attribute[] attributes, int stride,
			int pushBytes, String name) {
		return custom(state, vertex, null, fragment, inputs, attributes, stride, pushBytes, name);
	}

	/** With a geometry stage ({@code geometry} may be null; shader packs' .gsh). */
	Compiled custom(RenderPipeline state, String vertex, String geometry, String fragment, List<String> inputs, Attribute[] attributes,
			int stride, int pushBytes, String name) {
		if (geometry != null && !core.geometryShader) {
			throw new IllegalStateException("This graphics card has no geometry shaders (" + name + ")");
		}
		Compiled compiled = new Compiled(state);
		ShaderTranslator.Program program = ShaderTranslator.translate(vertex, geometry, fragment, id -> null, Map.of(), inputs);
		compiled.vertexModule = module(program.vertex(), true, name + ".vsh");
		compiled.fragmentModule = module(program.fragment(), false, name + ".fsh");
		if (program.geometry() != null) {
			compiled.geometryModule = module(program.geometry(), 2, name + ".gsh");
		}
		compiled.attributes = attributes;
		compiled.stride = stride;
		compiled.pushBytes = pushBytes;
		createLayout(compiled, program);
		compiled.valid = true;
		return compiled;
	}

	private long module(String glsl, boolean vertex, String name) {
		return module(glsl, vertex ? 0 : 1, name);
	}

	/** {@code stage}: 0 vertex, 1 fragment, 2 geometry. */
	private long module(String glsl, int stage, String name) {
		String key = hash((stage == 0 ? "v" : stage == 1 ? "f" : "g") + glsl);
		Long known = modules.get(key);
		if (known != null) {
			return known;
		}
		ByteBuffer code = null;
		Path file = cacheDir.resolve("spv").resolve(key + ".spv");
		try {
			if (Files.exists(file)) {
				byte[] bytes = Files.readAllBytes(file);
				if (bytes.length > 0 && bytes.length % 4 == 0) {
					code = MemoryUtil.memAlloc(bytes.length).put(bytes).flip();
				}
			}
		} catch (IOException ignored) {
		}
		if (code == null) {
			code = stage == 2 ? compiler.compileGeometry(glsl, name) : compiler.compile(glsl, stage == 0, name);
			try {
				byte[] bytes = new byte[code.remaining()];
				code.duplicate().get(bytes);
				Files.write(file, bytes);
			} catch (IOException ignored) {
			}
		}
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateShaderModule(core.device, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code), null, p),
					"shader module " + name);
			modules.put(key, p.get(0));
			return p.get(0);
		} finally {
			MemoryUtil.memFree(code);
		}
	}

	private static String hash(String text) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)), 0, 16);
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private void createLayout(Compiled compiled, ShaderTranslator.Program program) {
		int count = program.uniformBlocks().size() + program.samplers().size();
		Binding[] bindings = new Binding[count];
		program.uniformBlocks().forEach((name, index) -> bindings[index] = new Binding(name,
				program.storageBuffers().contains(name) ? Kind.STORAGE_BUFFER : Kind.UNIFORM, 0, false, slots.apply(name)));
		program.samplers().forEach((name, index) -> {
			if (program.texelBuffers().contains(name)) {
				int format = VK_FORMAT_R8G8B8A8_UNORM;
				for (RenderPipeline.UniformDescription uniform : compiled.info.getUniforms()) {
					if (uniform.type() == UniformType.TEXEL_BUFFER && uniform.name().equals(name)) {
						format = VkFormats.of(uniform.textureFormat());
					}
				}
				bindings[index] = new Binding(name, Kind.TEXEL, format, false, slots.apply(name));
			} else if (program.storageImages().contains(name)) {
				bindings[index] = new Binding(name, Kind.STORAGE_IMAGE, 0, false, slots.apply(name));
			} else {
				bindings[index] = new Binding(name, Kind.SAMPLER, 0, program.cubeSamplers().contains(name), slots.apply(name),
						program.volumeSamplers().contains(name));
			}
		});
		compiled.bindings = bindings;
		for (int i = 0; i < count; i++) {
			compiled.byName.put(bindings[i].name(), i);
		}
		try (MemoryStack stack = stackPush()) {
			VkDescriptorSetLayoutCreateInfo info = VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
					.flags(VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR);
			if (count > 0) {
				VkDescriptorSetLayoutBinding.Buffer entries = VkDescriptorSetLayoutBinding.calloc(count, stack);
				for (int i = 0; i < count; i++) {
					entries.get(i).binding(i).descriptorType(type(bindings[i].kind())).descriptorCount(1)
							.stageFlags(VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT
									| (compiled.geometryModule != 0 ? VK_SHADER_STAGE_GEOMETRY_BIT : 0));
				}
				info.pBindings(entries);
			}
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateDescriptorSetLayout(core.device, info, null, p), "set layout");
			compiled.setLayout = p.get(0);
			VkPipelineLayoutCreateInfo layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
					.pSetLayouts(stack.longs(compiled.setLayout));
			if (compiled.pushBytes > 0) {
				VkPushConstantRange.Buffer range = VkPushConstantRange.calloc(1, stack);
				range.get(0).stageFlags(VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT).size(compiled.pushBytes);
				layoutInfo.pPushConstantRanges(range);
			}
			check(vkCreatePipelineLayout(core.device, layoutInfo, null, p), "pipeline layout");
			compiled.layout = p.get(0);
			if (count > 0) {
				VkDescriptorUpdateTemplateEntry.Buffer entries = VkDescriptorUpdateTemplateEntry.calloc(count, stack);
				for (int i = 0; i < count; i++) {
					entries.get(i).dstBinding(i).descriptorCount(1).descriptorType(type(bindings[i].kind()))
							.offset((long) i * DESCRIPTOR_STRIDE).stride(DESCRIPTOR_STRIDE);
				}
				check(vkCreateDescriptorUpdateTemplate(core.device, VkDescriptorUpdateTemplateCreateInfo.calloc(stack).sType$Default()
						.pDescriptorUpdateEntries(entries)
						.templateType(org.lwjgl.vulkan.KHRPushDescriptor.VK_DESCRIPTOR_UPDATE_TEMPLATE_TYPE_PUSH_DESCRIPTORS_KHR)
						.pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).pipelineLayout(compiled.layout).set(0), null, p),
						"update template");
				compiled.template = p.get(0);
			}
		}
	}

	private static int type(Kind kind) {
		return switch (kind) {
			case UNIFORM -> VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
			case TEXEL -> VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER;
			case SAMPLER -> VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
			case STORAGE_IMAGE -> VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
			case STORAGE_BUFFER -> VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
		};
	}

	/** Colour format tuples of multi-target passes, each with its own key (above any single format's bits). */
	private static final Map<java.util.List<Integer>, Integer> TARGET_KEYS = new java.util.concurrent.ConcurrentHashMap<>();

	/** The variant key of these colour formats together. */
	static int targetKey(int[] formats) {
		java.util.List<Integer> list = new java.util.ArrayList<>(formats.length);
		for (int f : formats) {
			list.add(f);
		}
		return TARGET_KEYS.computeIfAbsent(list, k -> 0x800000 | TARGET_KEYS.size());
	}

	/** Per pipeline: colour attachments (bit i) that never blend, though the pipeline blends (packs' blend.<program>.<buffer>=off). */
	final Map<RenderPipeline, Integer> blendOff = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

	private long createVariant(Compiled compiled, int[] colorFormats, int depthFormat) {
		RenderPipeline pipeline = compiled.info;
		try (MemoryStack stack = stackPush()) {
			VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(compiled.geometryModule != 0 ? 3 : 2, stack);
			ByteBuffer main = stack.UTF8("main");
			stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(compiled.vertexModule).pName(main);
			stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(compiled.fragmentModule).pName(main);
			if (compiled.geometryModule != 0) {
				stages.get(2).sType$Default().stage(VK_SHADER_STAGE_GEOMETRY_BIT).module(compiled.geometryModule).pName(main);
			}

			VkPipelineVertexInputStateCreateInfo vertexInput = VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default();
			if (compiled.attributes.length > 0) {
				VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(1, stack);
				binding.get(0).binding(0).stride(compiled.stride).inputRate(VK_VERTEX_INPUT_RATE_VERTEX);
				VkVertexInputAttributeDescription.Buffer attributes = VkVertexInputAttributeDescription
						.calloc(compiled.attributes.length, stack);
				for (int i = 0; i < compiled.attributes.length; i++) {
					Attribute attribute = compiled.attributes[i];
					attributes.get(i).location(attribute.location()).binding(0).offset(attribute.offset()).format(attribute.format());
				}
				vertexInput.pVertexBindingDescriptions(binding).pVertexAttributeDescriptions(attributes);
			}

			VkPipelineInputAssemblyStateCreateInfo assembly = VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
					.topology(VkFormats.topology(pipeline.getVertexFormatMode()));
			VkPipelineViewportStateCreateInfo viewport = VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
					.viewportCount(1).scissorCount(1);

			// render targets keep OpenGL's memory layout, so OpenGL's counter-clockwise front faces arrive clockwise
			VkPipelineRasterizationStateCreateInfo raster = VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
					.polygonMode(pipeline.getPolygonMode() == PolygonMode.WIREFRAME && core.fillModeNonSolid
							? VK_POLYGON_MODE_LINE : VK_POLYGON_MODE_FILL)
					.cullMode(pipeline.isCull() ? VK_CULL_MODE_BACK_BIT : VK_CULL_MODE_NONE)
					.frontFace(VK_FRONT_FACE_CLOCKWISE).lineWidth(1f);
			// 26.1: depth test, writes and bias live in the pipeline's DepthStencilState (null = no depth at all)
			DepthStencilState depthState = pipeline.getDepthStencilState();
			if (depthState != null && (depthState.depthBiasConstant() != 0 || depthState.depthBiasScaleFactor() != 0)) {
				raster.depthBiasEnable(true).depthBiasConstantFactor(depthState.depthBiasConstant())
						.depthBiasSlopeFactor(depthState.depthBiasScaleFactor());
			}
			VkPipelineMultisampleStateCreateInfo multisample = VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
					.rasterizationSamples(VK_SAMPLE_COUNT_1_BIT);

			// as with OpenGL: no depth test means no depth writes either
			boolean test = depthFormat != 0 && depthState != null && depthState.depthTest() != CompareOp.ALWAYS_PASS;
			VkPipelineDepthStencilStateCreateInfo depth = VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default()
					.depthTestEnable(test).depthWriteEnable(test && depthState.writeDepth())
					.depthCompareOp(test ? VkFormats.compare(depthState.depthTest()) : VK_COMPARE_OP_ALWAYS);

			ColorTargetState color = pipeline.getColorTargetState();
			int targets = colorFormats.length;
			Integer off = blendOff.get(pipeline);
			VkPipelineColorBlendAttachmentState.Buffer attachment = VkPipelineColorBlendAttachmentState.calloc(targets, stack);
			for (int t = 0; t < targets; t++) {
				attachment.get(t).colorWriteMask((color.writeRed() ? VK_COLOR_COMPONENT_R_BIT : 0) | (color.writeGreen() ? VK_COLOR_COMPONENT_G_BIT : 0)
						| (color.writeBlue() ? VK_COLOR_COMPONENT_B_BIT : 0) | (color.writeAlpha() ? VK_COLOR_COMPONENT_A_BIT : 0));
				if (color.blendFunction().isPresent() && (off == null || (off >> t & 1) == 0)) {
					BlendFunction blend = color.blendFunction().get();
					attachment.get(t).blendEnable(true)
							.srcColorBlendFactor(VkFormats.factor(blend.sourceColor().name()))
							.dstColorBlendFactor(VkFormats.factor(blend.destColor().name()))
							.srcAlphaBlendFactor(VkFormats.factor(blend.sourceAlpha().name()))
							.dstAlphaBlendFactor(VkFormats.factor(blend.destAlpha().name()))
							.colorBlendOp(VK_BLEND_OP_ADD).alphaBlendOp(VK_BLEND_OP_ADD);
				}
			}
			VkPipelineColorBlendStateCreateInfo colorBlend = VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default()
					.pAttachments(attachment);
			VkPipelineDynamicStateCreateInfo dynamic = VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
					.pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR));
			VkPipelineRenderingCreateInfo rendering = VkPipelineRenderingCreateInfo.calloc(stack).sType$Default()
					.colorAttachmentCount(targets).pColorAttachmentFormats(stack.ints(colorFormats)).depthAttachmentFormat(depthFormat);

			VkGraphicsPipelineCreateInfo.Buffer info = VkGraphicsPipelineCreateInfo.calloc(1, stack);
			info.get(0).sType$Default().pNext(rendering.address()).pStages(stages).pVertexInputState(vertexInput)
					.pInputAssemblyState(assembly).pViewportState(viewport).pRasterizationState(raster)
					.pMultisampleState(multisample).pDepthStencilState(depth).pColorBlendState(colorBlend)
					.pDynamicState(dynamic).layout(compiled.layout);
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateGraphicsPipelines(core.device, pipelineCache, info, null, p), "pipeline " + pipeline.getLocation());
			return p.get(0);
		}
	}

	/** Forgets every pipeline and shader (resource reload). The GPU must be idle. */
	void clear() {
		pipelines.values().forEach(Compiled::destroy);
		pipelines.clear();
		modules.values().forEach(module -> vkDestroyShaderModule(core.device, module, null));
		modules.clear();
	}

	void save() {
		try (MemoryStack stack = stackPush()) {
			org.lwjgl.PointerBuffer size = stack.mallocPointer(1);
			check(vkGetPipelineCacheData(core.device, pipelineCache, size, null), "pipeline cache size");
			ByteBuffer data = MemoryUtil.memAlloc((int) size.get(0));
			try {
				check(vkGetPipelineCacheData(core.device, pipelineCache, size, data), "pipeline cache data");
				byte[] bytes = new byte[data.remaining()];
				data.get(bytes);
				Files.write(cacheDir.resolve("pipelines.bin"), bytes);
			} finally {
				MemoryUtil.memFree(data);
			}
		} catch (Exception e) {
			LOGGER.warn("Couldn't save the pipeline cache: {}", e.toString());
		}
	}

	void close() {
		save();
		clear();
		vkDestroyPipelineCache(core.device, pipelineCache, null);
		compiler.close();
	}
}
