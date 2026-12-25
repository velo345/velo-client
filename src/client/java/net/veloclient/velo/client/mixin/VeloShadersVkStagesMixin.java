package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Shader packs (dev builds, 26.2): a pipeline whose compiler handed over a geometry module (PackVulkan.PENDING_GEOMETRY,
 * VeloShadersVkGeometryMixin) gets it as a third stage; the module is destroyed once the pipelines exist.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanRenderPipeline.class)
public abstract class VeloShadersVkStagesMixin {

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "compile", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo;calloc(ILorg/lwjgl/system/MemoryStack;)Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo$Buffer;"),
			index = 0, require = 0)
	private static int velo$stageCount(int count) {
		return net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.get() != null ? count + 1 : count;
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "compile", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo$Buffer;flip()Lorg/lwjgl/system/CustomBuffer;"), require = 0)
	private static org.lwjgl.system.CustomBuffer<?> velo$addGeometry(org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo.Buffer stages,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<org.lwjgl.system.CustomBuffer<?>> original) {
		Long module = net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.get();
		if (module != null) {
			org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackGet();
			stages.put(org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo.calloc(stack).sType$Default()
					.stage(org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_GEOMETRY_BIT).module(module).pName(stack.UTF8("main")));
		}
		return original.call(stages);
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "compile", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private static void velo$destroyGeometry(com.mojang.blaze3d.vulkan.VulkanDevice device, com.mojang.blaze3d.vulkan.VulkanBindGroupLayout layout,
			com.mojang.blaze3d.pipeline.RenderPipeline pipeline, long vertex, long fragment,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.mojang.blaze3d.vulkan.VulkanRenderPipeline> cir) {
		Long module = net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.get();
		if (module != null) {
			net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.remove();
			org.lwjgl.vulkan.VK10.vkDestroyShaderModule(device.vkDevice(), module, null);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkStagesMixin {
	// Shader pack geometry stages: 26.2 only.
}
//?}
