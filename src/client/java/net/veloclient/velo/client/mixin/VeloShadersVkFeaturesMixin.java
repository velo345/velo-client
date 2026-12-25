package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Shader packs (dev builds, 26.2): the device also gets the storage-image features shader packs use (image stores
 * from vertex/fragment programs - voxelization in the shadow pass -, and format-less write-only images) when the GPU
 * has them. Nothing else changes; a GPU without them simply leaves those packs' voxel effects out.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanBackend.class)
public abstract class VeloShadersVkFeaturesMixin {

	@org.spongepowered.asm.mixin.Shadow
	private static boolean isFeatureSupported(org.lwjgl.vulkan.VkPhysicalDevice device, com.mojang.blaze3d.vulkan.init.VulkanFeature feature) {
		throw new AssertionError();
	}

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "createDevice(JLcom/mojang/blaze3d/shaders/ShaderSource;Lcom/mojang/blaze3d/shaders/GpuDebugOptions;Ljava/lang/Runnable;)Lcom/mojang/blaze3d/systems/GpuDevice;",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vulkan/VulkanBackend;createDevice(Ljava/util/Collection;Lcom/mojang/blaze3d/vulkan/VulkanPhysicalDevice;Ljava/util/Set;)Lorg/lwjgl/vulkan/VkDevice;"),
			index = 2, require = 0)
	private java.util.Set<com.mojang.blaze3d.vulkan.init.VulkanFeature> velo$storageFeatures(java.util.Set<com.mojang.blaze3d.vulkan.init.VulkanFeature> features,
			@com.llamalad7.mixinextras.sugar.Local com.mojang.blaze3d.vulkan.VulkanPhysicalDevice physical) {
		java.util.Set<com.mojang.blaze3d.vulkan.init.VulkanFeature> out = new java.util.HashSet<>(features);
		var s = com.mojang.blaze3d.vulkan.VulkanBackend.VK10_FEATURES_STRUCT;
		for (var f : java.util.List.of(
				new com.mojang.blaze3d.vulkan.init.VulkanFeature(s, "vertexPipelineStoresAndAtomics", org.lwjgl.vulkan.VkPhysicalDeviceFeatures.VERTEXPIPELINESTORESANDATOMICS),
				new com.mojang.blaze3d.vulkan.init.VulkanFeature(s, "fragmentStoresAndAtomics", org.lwjgl.vulkan.VkPhysicalDeviceFeatures.FRAGMENTSTORESANDATOMICS),
				new com.mojang.blaze3d.vulkan.init.VulkanFeature(s, "shaderStorageImageWriteWithoutFormat", org.lwjgl.vulkan.VkPhysicalDeviceFeatures.SHADERSTORAGEIMAGEWRITEWITHOUTFORMAT),
				new com.mojang.blaze3d.vulkan.init.VulkanFeature(s, "shaderStorageImageExtendedFormats", org.lwjgl.vulkan.VkPhysicalDeviceFeatures.SHADERSTORAGEIMAGEEXTENDEDFORMATS),
				new com.mojang.blaze3d.vulkan.init.VulkanFeature(s, "geometryShader", org.lwjgl.vulkan.VkPhysicalDeviceFeatures.GEOMETRYSHADER))) {
			if (isFeatureSupported(physical.vkPhysicalDevice(), f)) {
				out.add(f);
			}
		}
		return out;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkFeaturesMixin {
	// Shader pack storage features: 26.2 only.
}
//?}
