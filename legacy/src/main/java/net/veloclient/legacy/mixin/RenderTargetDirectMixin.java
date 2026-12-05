package net.veloclient.legacy.mixin;

import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.perf.DirectRendering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Direct rendering: the main framebuffer binds the window itself and its copy to the window is skipped. */
@Mixin(RenderTarget.class)
public abstract class RenderTargetDirectMixin {

	@Shadow
	public int viewWidth;
	@Shadow
	public int viewHeight;

	@Inject(method = "bindWrite", at = @At("HEAD"), cancellable = true)
	private void velo$bindWindow(boolean viewport, CallbackInfo ci) {
		if (GLX.useFbo() && DirectRendering.skips((RenderTarget) (Object) this)) {
			ci.cancel();
			GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, 0);
			if (viewport) {
				GlStateManager.viewport(0, 0, viewWidth, viewHeight);
			}
		}
	}

	@Inject(method = "draw(IIZ)V", at = @At("HEAD"), cancellable = true)
	private void velo$noCopy(int width, int height, boolean disableBlend, CallbackInfo ci) {
		if (GLX.useFbo() && DirectRendering.skips((RenderTarget) (Object) this)) {
			ci.cancel();
		}
	}
}
