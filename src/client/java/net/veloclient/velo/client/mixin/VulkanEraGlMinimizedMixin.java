package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import net.veloclient.velo.client.util.MinimizedPresentGuard;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * OpenGL backend on 26.2 / 26.3 (old Intel graphics without Vulkan): no blit and no buffer swap while Windows has the
 * game window minimized.
 *
 * <p>Intel's old OpenGL driver (ig7icd64 / ig8icd64 / ig9icd64) crashes the whole game in {@code glBlitFramebuffer}
 * when the window was minimized - alt-tab out of fullscreen minimizes it. Vanilla only decides "minimized?" once, at
 * the start of a frame, from the window flag its event callbacks keep; the minimize lands while the frame renders
 * (tens of ms on such a laptop) or the callback arrives late (Ixeris polls events on its own thread), and the blit at
 * the end of the frame then hits the driver bug: EXCEPTION_ACCESS_VIOLATION in ig8icd64.dll under
 * {@code GlSurface.blitFromTexture} (HAshooter_, Intel HD 5500, 26.3, reports a9cafdf87b05 / fd3d040c2222). Sodium's
 * own workaround (INTEL_FRAMEBUFFER_BLIT_CRASH_WHEN_UNFOCUSED) still covers 1.21.x and 26.1, where its hook decides the
 * blit; on 26.2+ the blit moved behind the surface's acquire and Sodium's hook no longer guards it.
 *
 * <p>Asks Windows itself ({@code IsIconic}) right before the blit and the swap - the backend's own calls, so the
 * surface's acquired/presented bookkeeping in vanilla stays untouched. The Vulkan backend isn't affected (different
 * class). VeloMixinPlugin applies this only where a Vulkan-era renderer exists (26.2+).
 */
//? if >=26.3 {
/*@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlSurface")
*///?} else if >=26.2 {
/*@Mixin(targets = "com.mojang.blaze3d.opengl.GlSurface")
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
//?}
public abstract class VulkanEraGlMinimizedMixin {
	//? if >=26.2 {
	/*@Inject(method = "blitFromTexture", at = @At("HEAD"), cancellable = true)
	private void velo$noBlitWhileMinimized(CallbackInfo ci) {
		if (MinimizedPresentGuard.minimized()) {
			ci.cancel();
		}
	}

	@Inject(method = "present", at = @At("HEAD"), cancellable = true)
	private void velo$noSwapWhileMinimized(CallbackInfo ci) {
		if (MinimizedPresentGuard.minimized()) {
			ci.cancel();
		}
	}
	*///?}
	// Before 26.2 never applied (VeloMixinPlugin skips Vulkan-era mixins there; Sodium guards the blit itself).
}
