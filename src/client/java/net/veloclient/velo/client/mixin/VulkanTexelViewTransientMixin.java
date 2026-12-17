package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import net.veloclient.velo.client.modules.performance.TexelViewCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Texel view cache, transient side (see {@link net.veloclient.velo.client.modules.performance.TexelViewCache}): the
 * per-frame transient blocks are freed with {@code vmaDestroyBuffer} directly, not through {@code VulkanGpuBuffer.Direct}.
 * Their cached views have to go with them: the driver hands the freed buffer handle out again, and a view cached for the
 * old block then reached a descriptor push - the NVIDIA driver crashed in GuiRenderer (BUG-172, 26.2).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanTransientMemory.class)
public abstract class VulkanTexelViewTransientMixin {

	@Shadow
	@Final
	private VulkanDevice device;

	@WrapOperation(method = "freeVulkanBlock", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/vma/Vma;vmaDestroyBuffer(JJJ)V"))
	private void velo$dropTransientViews(long allocator, long buffer, long allocation, Operation<Void> original) {
		org.lwjgl.vulkan.VkDevice vk = device.vkDevice();
		TexelViewCache.drop(buffer, view -> org.lwjgl.vulkan.VK10.vkDestroyBufferView(vk, view, null));
		original.call(allocator, buffer, allocation);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VulkanTexelViewTransientMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
