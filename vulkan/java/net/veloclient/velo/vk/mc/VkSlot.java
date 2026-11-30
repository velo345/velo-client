package net.veloclient.velo.vk.mc;

import com.mojang.blaze3d.buffers.GpuBufferSlice;

/**
 * What was last bound under one name. OpenGL keeps bindings from pass to pass, and pipelines hold on to their slots, so
 * drawing needs no lookups.
 */
final class VkSlot {
	GpuBufferSlice slice;
	VkRenderPassImpl.Texture texture;
}
