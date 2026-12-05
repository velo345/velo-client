package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Shader packs (dev builds, 26.2): textures the pack runtime creates with {@code PackVulkan.VOLUME_DEPTH} set become
 * 3D images (custom 3D textures, voxel volumes), with {@code PackVulkan.STORAGE} set also storage images. Otherwise
 * untouched.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanGpuTexture.class)
public abstract class VeloShadersVkTextureMixin {

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "<init>", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkImageCreateInfo;imageType(I)Lorg/lwjgl/vulkan/VkImageCreateInfo;"), require = 0)
	private int velo$imageType(int type) {
		return net.veloclient.velo.client.modules.rendering.PackVulkan.VOLUME_DEPTH.get() != null ? 2 : type; // VK_IMAGE_TYPE_3D
	}

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "<init>", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkExtent3D;set(III)Lorg/lwjgl/vulkan/VkExtent3D;"), index = 2, require = 0)
	private int velo$depth(int depth) {
		Integer d = net.veloclient.velo.client.modules.rendering.PackVulkan.VOLUME_DEPTH.get();
		return d != null ? d : depth;
	}

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "<init>", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkImageCreateInfo;usage(I)Lorg/lwjgl/vulkan/VkImageCreateInfo;"), require = 0)
	private int velo$usage(int usage) {
		return Boolean.TRUE.equals(net.veloclient.velo.client.modules.rendering.PackVulkan.STORAGE.get()) ? usage | 8 : usage; // STORAGE_BIT
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "<init>", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$markVolume(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.client.modules.rendering.PackVulkan.VOLUME_DEPTH.get() != null) {
			net.veloclient.velo.client.modules.rendering.PackVulkan.VOLUMES.add(this);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkTextureMixin {
	// Shader pack 3D / storage images: 26.2 only.
}
//?}
