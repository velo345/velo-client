package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Shader packs (dev builds, 26.2): the device's backend (the game's VulkanDevice) for 3D images and compute. */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.systems.GpuDevice.class)
public interface VeloShadersVkDeviceAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("backend")
	com.mojang.blaze3d.systems.GpuDeviceBackend velo$backend();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public interface VeloShadersVkDeviceAccessor {
	// Shader pack compute: 26.2 only.
}
//?}
