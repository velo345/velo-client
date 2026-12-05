package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Shader packs (dev builds, 26.2): bindings named {@code PackVulkan.STORAGE_PREFIX...} are storage images - their
 * descriptor set layout entry and the pushed descriptor use VK_DESCRIPTOR_TYPE_STORAGE_IMAGE (the image stays in the
 * GENERAL layout the game keeps every image in).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.class)
public abstract class VeloShadersVkBindMixin {

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "create", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkDescriptorSetLayoutBinding;descriptorType(I)Lorg/lwjgl/vulkan/VkDescriptorSetLayoutBinding;"), require = 0)
	private static int velo$storageType(int type, @com.llamalad7.mixinextras.sugar.Local com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.Entry binding) {
		if (type == 1 && net.veloclient.velo.client.modules.rendering.PackVulkan.isStorage(binding.name())) return 3;
		if (type == 6 && net.veloclient.velo.client.modules.rendering.PackVulkan.isStorageBuffer(binding.name())) return 7;
		return type;
	}

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "create", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkDescriptorSetLayoutBinding;stageFlags(I)Lorg/lwjgl/vulkan/VkDescriptorSetLayoutBinding;"), require = 0)
	private static int velo$geometryStage(int flags) {
		// a pipeline with a pack geometry stage: every binding is visible to it too
		return net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.get() != null ? flags | org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_GEOMETRY_BIT : flags;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkBindMixin {
	// Shader pack storage images: 26.2 only.
}
//?}
