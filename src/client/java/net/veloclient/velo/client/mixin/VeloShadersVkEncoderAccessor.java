package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Shader packs (dev builds, 26.2): the command buffer the game records into, for compute dispatches and 3D uploads. */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanCommandEncoder.class)
public interface VeloShadersVkEncoderAccessor {

	@org.spongepowered.asm.mixin.gen.Invoker("commandBuffer")
	org.lwjgl.vulkan.VkCommandBuffer velo$commandBuffer();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public interface VeloShadersVkEncoderAccessor {
	// Shader pack compute: 26.2 only.
}
//?}
