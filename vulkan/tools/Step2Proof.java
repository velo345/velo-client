import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import net.veloclient.velo.vk.core.*;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRPushDescriptor.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK13.*;

/**
 * Step 2 proof, outside the game: a window without OpenGL, Minecraft's own position_color shader through the
 * translator, drawn into an OpenGL-layout target and flipped onto the screen. args: client.jar [seconds]
 * Expected picture: a triangle with its blue corner at the TOP, red bottom left, green bottom right.
 */
public class Step2Proof {
	public static void main(String[] args) throws Exception {
		if (!GLFW.glfwInit()) {
			throw new IllegalStateException("glfwInit");
		}
		long window = VkCore.glfwWindowNoApi(854, 480, "Velo Vulkan step 2");
		try (VkCore core = new VkCore(window, true); ShaderCompiler compiler = new ShaderCompiler(); MemoryStack stack = stackPush()) {
			System.out.println("device: " + core.deviceName);
			core.createSwapchain(854, 480);
			int width = core.swapWidth(), height = core.swapHeight();
			VkDevice device = core.device;

			ShaderTranslator.Program program;
			try (ZipFile jar = new ZipFile(args[0])) {
				program = ShaderTranslator.translate(read(jar, "core/position_color.vsh"), read(jar, "core/position_color.fsh"),
						id -> read(jar, "include/" + id.substring(id.indexOf(':') + 1)), Map.of(), List.of("Position", "Color"));
			}
			System.out.println("uniform blocks " + program.uniformBlocks() + ", inputs " + program.vertexInputs());
			long vs = module(device, compiler.compile(program.vertex(), true, "position_color.vsh"));
			long fs = module(device, compiler.compile(program.fragment(), false, "position_color.fsh"));

			LongBuffer p = stack.mallocLong(1);
			VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(program.uniformBlocks().size(), stack);
			int i = 0;
			for (int binding : program.uniformBlocks().values()) {
				bindings.get(i++).binding(binding).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1)
						.stageFlags(VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT);
			}
			VkCore.check(vkCreateDescriptorSetLayout(device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
					.flags(VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(bindings), null, p), "set layout");
			long setLayout = p.get(0);
			VkCore.check(vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
					.pSetLayouts(stack.longs(setLayout)), null, p), "pipeline layout");
			long layout = p.get(0);
			long pipeline = pipeline(device, layout, vs, fs, stack);

			VkCore.Image target = core.createImage(width, height, VK_FORMAT_R8G8B8A8_UNORM,
					VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT, 1, 1, false);
			long targetView = core.createView(target, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, false);

			VkCore.Buffer vertices = core.createBuffer(48, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, true);
			ByteBuffer v = MemoryUtil.memByteBuffer(vertices.mapped(), 48);
			vertex(v, -0.6f, -0.6f, 0xFF0000FF); // red (ABGR bytes)
			vertex(v, 0.6f, -0.6f, 0xFF00FF00);  // green
			vertex(v, 0.0f, 0.7f, 0xFFFF0000);   // blue
			VkCore.Buffer transforms = core.createBuffer(160, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, true);
			MemoryUtil.memSet(transforms.mapped(), 0, 160);
			ByteBuffer t = MemoryUtil.memByteBuffer(transforms.mapped(), 160);
			identity(t, 0);
			for (int c = 0; c < 4; c++) {
				t.putFloat(64 + c * 4, 1f); // ColorModulator
			}
			identity(t, 96);
			VkCore.Buffer projection = core.createBuffer(64, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, true);
			MemoryUtil.memSet(projection.mapped(), 0, 64);
			identity(MemoryUtil.memByteBuffer(projection.mapped(), 64), 0);

			VkCommandBuffer cmd = core.allocateCommandBuffers(1).get(0);
			VkCore.check(vkCreateSemaphore(device, VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, p), "semaphore");
			long acquired = p.get(0);
			long[] rendered = new long[core.swapImageCount()];
			for (int k = 0; k < rendered.length; k++) {
				VkCore.check(vkCreateSemaphore(device, VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, p), "semaphore");
				rendered[k] = p.get(0);
			}

			long end = System.nanoTime() + (long) ((args.length > 1 ? Double.parseDouble(args[1]) : 4) * 1e9);
			int frames = 0;
			while (System.nanoTime() < end && !GLFW.glfwWindowShouldClose(window)) {
				GLFW.glfwPollEvents();
				try (MemoryStack frame = stackPush()) {
					IntBuffer index = frame.mallocInt(1);
					int result = vkAcquireNextImageKHR(device, core.swapchain(), Long.MAX_VALUE, acquired, 0, index);
					if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
						throw new IllegalStateException("acquire " + result);
					}
					long swap = core.swapImage(index.get(0));
					VkCore.check(vkBeginCommandBuffer(cmd, VkCommandBufferBeginInfo.calloc(frame).sType$Default()), "begin");
					VkCore.layoutBarrier(cmd, target.handle(), VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED,
							VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, 1, 1);

					VkRenderingAttachmentInfo.Buffer color = VkRenderingAttachmentInfo.calloc(1, frame);
					color.get(0).sType$Default().imageView(targetView).imageLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
							.loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_STORE);
					color.get(0).clearValue().color().float32(0, 0.08f).float32(1, 0.09f).float32(2, 0.12f).float32(3, 1f);
					VkRenderingInfo rendering = VkRenderingInfo.calloc(frame).sType$Default().layerCount(1).pColorAttachments(color);
					rendering.renderArea().extent().set(width, height);
					vkCmdBeginRendering(cmd, rendering);
					vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
					VkViewport.Buffer viewport = VkViewport.calloc(1, frame);
					viewport.get(0).width(width).height(height).maxDepth(1f);
					vkCmdSetViewport(cmd, 0, viewport);
					VkRect2D.Buffer scissor = VkRect2D.calloc(1, frame);
					scissor.get(0).extent().set(width, height);
					vkCmdSetScissor(cmd, 0, scissor);
					VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(2, frame);
					write(writes.get(0), program.uniformBlocks().get("DynamicTransforms"), transforms, frame);
					write(writes.get(1), program.uniformBlocks().get("Projection"), projection, frame);
					vkCmdPushDescriptorSetKHR(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, writes);
					vkCmdBindVertexBuffers(cmd, 0, frame.longs(vertices.handle()), frame.longs(0));
					vkCmdDraw(cmd, 3, 1, 0, 0);
					vkCmdEndRendering(cmd);

					// to the screen, upside down relative to memory (the target is laid out like OpenGL's)
					VkCore.layoutBarrier(cmd, target.handle(), VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
							VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, 1, 1);
					VkCore.layoutBarrier(cmd, swap, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED,
							VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, 1);
					VkImageBlit.Buffer blit = VkImageBlit.calloc(1, frame);
					blit.get(0).srcSubresource().set(VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1);
					blit.get(0).dstSubresource().set(VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1);
					blit.get(0).srcOffsets(0).set(0, height, 0);
					blit.get(0).srcOffsets(1).set(width, 0, 1);
					blit.get(0).dstOffsets(0).set(0, 0, 0);
					blit.get(0).dstOffsets(1).set(width, height, 1);
					vkCmdBlitImage(cmd, target.handle(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, swap, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
							blit, VK_FILTER_NEAREST);
					VkCore.layoutBarrier(cmd, swap, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
							VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, 1, 1);
					VkCore.check(vkEndCommandBuffer(cmd), "end");

					VkSubmitInfo submit = VkSubmitInfo.calloc(frame).sType$Default().waitSemaphoreCount(1)
							.pWaitSemaphores(frame.longs(acquired)).pWaitDstStageMask(frame.ints(VK_PIPELINE_STAGE_ALL_COMMANDS_BIT))
							.pCommandBuffers(frame.pointers(cmd)).pSignalSemaphores(frame.longs(rendered[index.get(0)]));
					VkCore.check(vkQueueSubmit(core.queue, submit, 0), "submit");
					VkPresentInfoKHR present = VkPresentInfoKHR.calloc(frame).sType$Default()
							.pWaitSemaphores(frame.longs(rendered[index.get(0)])).swapchainCount(1)
							.pSwapchains(frame.longs(core.swapchain())).pImageIndices(index);
					vkQueuePresentKHR(core.queue, present);
					vkQueueWaitIdle(core.queue);
					frames++;
				}
			}
			System.out.println("frames presented: " + frames);
		}
		GLFW.glfwDestroyWindow(window);
		GLFW.glfwTerminate();
	}

	private static String read(ZipFile jar, String name) {
		try (InputStream in = jar.getInputStream(jar.getEntry("assets/minecraft/shaders/" + name))) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (Exception e) {
			throw new IllegalStateException(name, e);
		}
	}

	private static long module(VkDevice device, ByteBuffer code) {
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			VkCore.check(vkCreateShaderModule(device, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code), null, p), "module");
			MemoryUtil.memFree(code);
			return p.get(0);
		}
	}

	private static long pipeline(VkDevice device, long layout, long vs, long fs, MemoryStack stack) {
		VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
		stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vs).pName(stack.UTF8("main"));
		stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(fs).pName(stack.UTF8("main"));
		VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(1, stack);
		binding.get(0).binding(0).stride(16).inputRate(VK_VERTEX_INPUT_RATE_VERTEX);
		VkVertexInputAttributeDescription.Buffer attributes = VkVertexInputAttributeDescription.calloc(2, stack);
		attributes.get(0).location(0).format(VK_FORMAT_R32G32B32_SFLOAT).offset(0);
		attributes.get(1).location(1).format(VK_FORMAT_R8G8B8A8_UNORM).offset(12);
		VkPipelineColorBlendAttachmentState.Buffer blend = VkPipelineColorBlendAttachmentState.calloc(1, stack);
		blend.get(0).colorWriteMask(0xF);
		VkPipelineRenderingCreateInfo rendering = VkPipelineRenderingCreateInfo.calloc(stack).sType$Default()
				.colorAttachmentCount(1).pColorAttachmentFormats(stack.ints(VK_FORMAT_R8G8B8A8_UNORM));
		VkGraphicsPipelineCreateInfo.Buffer info = VkGraphicsPipelineCreateInfo.calloc(1, stack);
		info.get(0).sType$Default().pNext(rendering.address()).pStages(stages).layout(layout)
				.pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default()
						.pVertexBindingDescriptions(binding).pVertexAttributeDescriptions(attributes))
				.pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
						.topology(VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
				.pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default().viewportCount(1).scissorCount(1))
				.pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
						.polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE).frontFace(VK_FRONT_FACE_CLOCKWISE).lineWidth(1f))
				.pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
						.rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
				.pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default().pAttachments(blend))
				.pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
						.pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR)));
		LongBuffer p = stack.mallocLong(1);
		VkCore.check(vkCreateGraphicsPipelines(device, 0, info, null, p), "pipeline");
		return p.get(0);
	}

	private static void write(VkWriteDescriptorSet write, int binding, VkCore.Buffer buffer, MemoryStack stack) {
		VkDescriptorBufferInfo.Buffer info = VkDescriptorBufferInfo.calloc(1, stack);
		info.get(0).buffer(buffer.handle()).range(buffer.size());
		write.sType$Default().dstBinding(binding).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).pBufferInfo(info);
	}

	private static void vertex(ByteBuffer b, float x, float y, int abgr) {
		b.putFloat(x).putFloat(y).putFloat(0f).putInt(abgr);
	}

	private static void identity(ByteBuffer b, int at) {
		for (int i = 0; i < 4; i++) {
			b.putFloat(at + i * 20, 1f);
		}
	}
}
