package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Shader packs (dev builds, 26.2): storage image bindings are pushed as STORAGE_IMAGE descriptors (VeloShadersVkBindMixin). */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanRenderPass.class)
public abstract class VeloShadersVkPushMixin {

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "pushDescriptors", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkWriteDescriptorSet;descriptorType(I)Lorg/lwjgl/vulkan/VkWriteDescriptorSet;"), require = 0)
	private int velo$storageType(int type, @com.llamalad7.mixinextras.sugar.Local com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.Entry binding) {
		if (type == 1 && net.veloclient.velo.client.modules.rendering.PackVulkan.isStorage(binding.name())) return 3;
		if (type == 6 && net.veloclient.velo.client.modules.rendering.PackVulkan.isStorageBuffer(binding.name())) return 7;
		return type;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkPushMixin {
	// Shader pack storage images: 26.2 only.
}
//?}
