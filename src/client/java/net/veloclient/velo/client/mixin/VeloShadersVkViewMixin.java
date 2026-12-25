package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Shader packs (dev builds, 26.2): views of 3D textures (VeloShadersVkTextureMixin) get the 3D view type. */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanGpuTextureView.class)
public abstract class VeloShadersVkViewMixin {

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "<init>", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkImageViewCreateInfo;viewType(I)Lorg/lwjgl/vulkan/VkImageViewCreateInfo;"), require = 0)
	private static int velo$viewType(int type, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) com.mojang.blaze3d.vulkan.VulkanGpuTexture texture) {
		return net.veloclient.velo.client.modules.rendering.PackVulkan.VOLUMES.contains(texture) ? 2 : type; // VK_IMAGE_VIEW_TYPE_3D
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkViewMixin {
	// Shader pack 3D images: 26.2 only.
}
//?}
