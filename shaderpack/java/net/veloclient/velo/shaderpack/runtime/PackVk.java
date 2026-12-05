package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkCommandBuffer;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vulkan.VulkanCommandEncoder;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanGpuBuffer;
import com.mojang.blaze3d.vulkan.VulkanGpuTexture;

import net.veloclient.velo.client.mixin.VeloShadersVkDeviceAccessor;
import net.veloclient.velo.client.mixin.VeloShadersVkEncoderAccessor;
import net.veloclient.velo.client.modules.rendering.PackVulkan;

/**
 * Below the game's GPU API, for what packs need and it lacks: 3D images, storage images, raw uploads into them and
 * (PackCompute) compute dispatches. Recorded into the game's own command buffer, so it is ordered with its passes;
 * every image stays in the GENERAL layout like the game's.
 */
final class PackVk {
	private PackVk() {
	}

	static VulkanDevice device() {
		return (VulkanDevice) ((VeloShadersVkDeviceAccessor) (Object) RenderSystem.getDevice()).velo$backend();
	}

	static VulkanCommandEncoder encoder() {
		return device().createCommandEncoder();
	}

	/** The command buffer the game records into now (never inside one of its render passes when we call this). */
	static VkCommandBuffer commandBuffer() {
		return ((VeloShadersVkEncoderAccessor) (Object) encoder()).velo$commandBuffer();
	}

	/** Everything before is visible to everything after (the game's own full barrier). */
	static void barrier() {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VulkanCommandEncoder.memoryBarrier(commandBuffer(), stack);
		}
	}

	/** A 2D texture (depth 1) or 3D texture, optionally usable as a storage image. */
	static GpuTexture createTexture(String label, GpuFormat format, int w, int h, int d, boolean storage, int extraUsage) {
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | extraUsage;
		if (d > 1) {
			PackVulkan.VOLUME_DEPTH.set(d);
		}
		if (storage) {
			PackVulkan.STORAGE.set(Boolean.TRUE);
		}
		try {
			return device.createTexture(label, usage, format, w, h, 1, 1);
		} finally {
			PackVulkan.VOLUME_DEPTH.remove();
			PackVulkan.STORAGE.remove();
		}
	}

	/** Zeroes the whole image (2D or 3D, any format; the game's clear needs a render attachment). */
	static void clear(GpuTexture texture) {
		barrier();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			org.lwjgl.vulkan.VkImageSubresourceRange.Buffer range = org.lwjgl.vulkan.VkImageSubresourceRange.calloc(1, stack)
					.aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).baseMipLevel(0).levelCount(1).baseArrayLayer(0).layerCount(1);
			VK12.vkCmdClearColorImage(commandBuffer(), ((VulkanGpuTexture) texture).vkImage(), VK12.VK_IMAGE_LAYOUT_GENERAL,
					org.lwjgl.vulkan.VkClearColorValue.calloc(stack), range);
		}
		barrier();
	}

	/** Tightly packed texel data (already in the texture's format) into the whole texture, 2D or 3D. */
	static void upload(GpuTexture texture, ByteBuffer data, int w, int h, int d) {
		GpuDevice device = RenderSystem.getDevice();
		GpuBuffer staging = device.createBuffer(() -> "Velo shader pack upload", GpuBuffer.USAGE_COPY_SRC, data.duplicate());
		barrier();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
			region.bufferOffset(0).bufferRowLength(0).bufferImageHeight(0);
			region.imageSubresource().aspectMask(VK12.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
			region.imageOffset().set(0, 0, 0);
			region.imageExtent().set(w, h, d);
			VK12.vkCmdCopyBufferToImage(commandBuffer(), ((VulkanGpuBuffer) staging).vkBuffer(), ((VulkanGpuTexture) texture).vkImage(),
					VK12.VK_IMAGE_LAYOUT_GENERAL, region);
		}
		barrier();
		staging.close();
	}
}
