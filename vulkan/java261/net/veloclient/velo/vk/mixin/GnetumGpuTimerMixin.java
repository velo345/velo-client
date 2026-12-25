package net.veloclient.velo.vk.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gnetum's GPU timer is its only direct OpenGL code: under Vulkan it reports "not supported" and Gnetum times the CPU. */
@Pseudo
@Mixin(targets = "me.decce.gnetum.GpuTimer", remap = false)
public abstract class GnetumGpuTimerMixin {
	@Inject(method = "supported", at = @At("HEAD"), cancellable = true, remap = false)
	private static void velo$noOpenGl(CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}
}
