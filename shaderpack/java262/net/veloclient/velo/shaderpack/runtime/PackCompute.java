package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.util.spvc.Spv;
import org.lwjgl.util.spvc.Spvc;
import org.lwjgl.util.spvc.SpvcReflectedResource;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vulkan.VulkanGpuBuffer;
import com.mojang.blaze3d.vulkan.VulkanGpuSampler;
import com.mojang.blaze3d.vulkan.VulkanGpuTextureView;

import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.TranslatedProgram;

/**
 * One compute program of a pack: compiled and reflected here, its own Vulkan pipeline with push descriptors, dispatched
 * into the game's command buffer between the screen passes (never inside one of the game's render passes).
 */
final class PackCompute implements AutoCloseable {
	private record Binding(int binding, int type, String name) {
	}

	private final String name;
	private final LoadedPack.Compute dispatch;
	private final long module;
	private final long setLayout;
	private final long pipelineLayout;
	private final long pipeline;
	private final List<Binding> bindings;

	private PackCompute(String name, LoadedPack.Compute dispatch, long module, long setLayout, long pipelineLayout, long pipeline,
			List<Binding> bindings) {
		this.name = name;
		this.dispatch = dispatch;
		this.module = module;
		this.setLayout = setLayout;
		this.pipelineLayout = pipelineLayout;
		this.pipeline = pipeline;
		this.bindings = bindings;
	}

	/** Compiles (shaderc, the game's Vulkan options) and creates the pipeline; throws with the compiler's message. */
	static PackCompute create(String name, TranslatedProgram program, LoadedPack.Compute dispatch) {
		ByteBuffer spirv = compile(program.fragment(), name);
		try {
			List<Binding> bindings = reflect(spirv);
			VkDevice device = PackVk.device().vkDevice();
			try (MemoryStack stack = MemoryStack.stackPush()) {
				LongBuffer out = stack.mallocLong(1);
				check(VK12.vkCreateShaderModule(device, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv), null, out),
						"shader module");
				long module = out.get(0);
				VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(bindings.size(), stack);
				for (Binding binding : bindings) {
					b.get().binding(binding.binding).descriptorType(binding.type).descriptorCount(1).stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT);
				}
				b.flip();
				check(VK12.vkCreateDescriptorSetLayout(device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
						.flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(b), null, out), "set layout");
				long setLayout = out.get(0);
				check(VK12.vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pSetLayouts(stack.longs(setLayout)),
						null, out), "pipeline layout");
				long pipelineLayout = out.get(0);
				VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
				info.get(0).sType$Default().layout(pipelineLayout).stage().sType$Default().stage(VK12.VK_SHADER_STAGE_COMPUTE_BIT).module(module)
						.pName(stack.UTF8("main"));
				check(VK12.vkCreateComputePipelines(device, VK12.VK_NULL_HANDLE, info, null, out), "compute pipeline");
				return new PackCompute(name, dispatch, module, setLayout, pipelineLayout, out.get(0), bindings);
			}
		} finally {
			MemoryUtil.memFree(spirv);
		}
	}

	/**
	 * Binds and dispatches. {@code textures} resolves the program's samplers and storage images (by binding name),
	 * {@code ubo} is its uniform block (or null).
	 */
	void dispatch(Map<String, GpuTextureView> views, Map<String, GpuSampler> samplers, GpuBuffer ubo, Map<String, GpuBuffer> storage,
			int screenW, int screenH) {
		int gx, gy, gz;
		if (dispatch.render()) {
			gx = (int) Math.ceil(Math.ceil(screenW * dispatch.rx()) / dispatch.lx());
			gy = (int) Math.ceil(Math.ceil(screenH * dispatch.ry()) / dispatch.ly());
			gz = 1;
		} else {
			gx = dispatch.x();
			gy = dispatch.y();
			gz = dispatch.z();
		}
		PackVk.barrier();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			var cmd = PackVk.commandBuffer();
			VK12.vkCmdBindPipeline(cmd, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
			VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(bindings.size(), stack);
			int n = 0;
			for (Binding b : bindings) {
				VkWriteDescriptorSet w = writes.get(n).sType$Default().dstBinding(b.binding).descriptorCount(1).descriptorType(b.type);
				if (b.type == VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER) {
					if (ubo == null) {
						continue;
					}
					w.pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(((VulkanGpuBuffer) ubo).vkBuffer()).offset(0).range(ubo.size()));
				} else if (b.type == VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER) {
					GpuBuffer sb = storage.get(b.name);
					if (sb == null) {
						continue;
					}
					w.pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(((VulkanGpuBuffer) sb).vkBuffer()).offset(0).range(sb.size()));
				} else {
					GpuTextureView v = views.get(b.name);
					if (v == null) {
						continue;
					}
					VkDescriptorImageInfo.Buffer img = VkDescriptorImageInfo.calloc(1, stack).imageView(((VulkanGpuTextureView) v).vkImageView())
							.imageLayout(VK12.VK_IMAGE_LAYOUT_GENERAL);
					if (b.type == VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER) {
						img.sampler(((VulkanGpuSampler) samplers.get(b.name)).vkSampler());
					}
					w.pImageInfo(img);
				}
				n++;
			}
			writes.limit(n);
			if (n > 0) {
				KHRPushDescriptor.vkCmdPushDescriptorSetKHR(cmd, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, writes);
			}
			VK12.vkCmdDispatch(cmd, Math.max(1, gx), Math.max(1, gy), Math.max(1, gz));
		}
		PackVk.barrier();
	}

	String name() {
		return name;
	}

	@Override
	public void close() {
		VkDevice device = PackVk.device().vkDevice();
		VK12.vkDeviceWaitIdle(device);
		VK12.vkDestroyPipeline(device, pipeline, null);
		VK12.vkDestroyPipelineLayout(device, pipelineLayout, null);
		VK12.vkDestroyDescriptorSetLayout(device, setLayout, null);
		VK12.vkDestroyShaderModule(device, module, null);
	}

	private static void check(int result, String what) {
		if (result != VK12.VK_SUCCESS) {
			throw new IllegalStateException("vkCreate " + what + " failed: " + result);
		}
	}

	/** SPIR-V (caller frees) or an exception with the compiler's message. */
	private static ByteBuffer compile(String source, String name) {
		long compiler = Shaderc.shaderc_compiler_initialize();
		long options = Shaderc.shaderc_compile_options_initialize();
		ByteBuffer src = MemoryUtil.memUTF8(source, false);
		ByteBuffer file = MemoryUtil.memUTF8(name, true);
		ByteBuffer entry = MemoryUtil.memUTF8("main", true);
		long r = 0;
		try {
			Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, 4202496);
			Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options, true);
			Shaderc.shaderc_compile_options_set_auto_map_locations(options, true);
			r = Shaderc.shaderc_compile_into_spv(compiler, src, Shaderc.shaderc_glsl_compute_shader, file, entry, options);
			if (Shaderc.shaderc_result_get_compilation_status(r) != Shaderc.shaderc_compilation_status_success) {
				throw new IllegalStateException(name + ": " + Shaderc.shaderc_result_get_error_message(r));
			}
			ByteBuffer spv = Shaderc.shaderc_result_get_bytes(r);
			ByteBuffer copy = MemoryUtil.memAlloc(spv.remaining());
			copy.put(spv).flip();
			return copy;
		} finally {
			if (r != 0) {
				Shaderc.shaderc_result_release(r);
			}
			MemoryUtil.memFree(src);
			MemoryUtil.memFree(file);
			MemoryUtil.memFree(entry);
			Shaderc.shaderc_compile_options_release(options);
			Shaderc.shaderc_compiler_release(compiler);
		}
	}

	/** Every uniform block, sampler and storage image with its binding (shaderc's auto bindings, set 0). */
	private static List<Binding> reflect(ByteBuffer spirv) {
		List<Binding> out = new ArrayList<>();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer p = stack.mallocPointer(1);
			Spvc.spvc_context_create(p);
			long context = p.get(0);
			try {
				IntBuffer words = spirv.asIntBuffer();
				Spvc.spvc_context_parse_spirv(context, words, words.remaining(), p);
				long ir = p.get(0);
				Spvc.spvc_context_create_compiler(context, Spvc.SPVC_BACKEND_NONE, ir, Spvc.SPVC_CAPTURE_MODE_TAKE_OWNERSHIP, p);
				long compiler = p.get(0);
				Spvc.spvc_compiler_create_shader_resources(compiler, p);
				long resources = p.get(0);
				int[][] kinds = { { Spvc.SPVC_RESOURCE_TYPE_UNIFORM_BUFFER, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER },
						{ Spvc.SPVC_RESOURCE_TYPE_SAMPLED_IMAGE, VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER },
						{ Spvc.SPVC_RESOURCE_TYPE_STORAGE_IMAGE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE },
						{ Spvc.SPVC_RESOURCE_TYPE_STORAGE_BUFFER, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER } };
				Map<Integer, Boolean> seen = new HashMap<>();
				for (int[] k : kinds) {
					PointerBuffer list = stack.mallocPointer(1);
					PointerBuffer count = stack.mallocPointer(1);
					Spvc.spvc_resources_get_resource_list_for_type(resources, k[0], list, count);
					SpvcReflectedResource.Buffer res = SpvcReflectedResource.create(list.get(0), (int) count.get(0));
					for (SpvcReflectedResource r : res) {
						int binding = Spvc.spvc_compiler_get_decoration(compiler, r.id(), Spv.SpvDecorationBinding);
						if (seen.put(binding, Boolean.TRUE) == null) {
							out.add(new Binding(binding, k[1], r.nameString()));
						}
					}
				}
			} finally {
				Spvc.spvc_context_destroy(context);
			}
		}
		return out;
	}
}
