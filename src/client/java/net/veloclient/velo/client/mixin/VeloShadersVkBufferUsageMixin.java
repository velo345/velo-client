package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Shader packs (dev builds, 26.2): buffers created while PackVulkan.STORAGE is set can be storage buffers too. */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanConst.class)
public abstract class VeloShadersVkBufferUsageMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "bufferUsageToVk", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true, require = 0)
	private static void velo$storage(int usage, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
		if (net.veloclient.velo.client.modules.rendering.PackVulkan.STORAGE.get() != null) {
			cir.setReturnValue(cir.getReturnValueI() | org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkBufferUsageMixin {
	// Shader pack storage buffers: 26.2 only.
}
//?}
