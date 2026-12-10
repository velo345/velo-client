package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * A GUI picture-in-picture element (entity preview, item model, book) laid out with no width or height - a screen
 * closing while it shrinks, a tiny window - made vanilla ask the driver for a texture of negative size; Mesa answers
 * GL_INVALID_VALUE and the game crashed with "OpenGL error 1281" (VELO-293, 26.2 leaving a world). An empty element
 * shows nothing anyway, so it is skipped.
 */
//? if <26.1 {
// 1.21.x has no such crash report; left out there.
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class PipSizeGuardMixin {
}
//?} else {
/*@Mixin(net.minecraft.client.gui.render.pip.PictureInPictureRenderer.class)
public abstract class PipSizeGuardMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "prepare", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
	private void velo$skipEmpty(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState state) {
		if (state.x1() <= state.x0() || state.y1() <= state.y0() || !(state.scale() > 0f)) {
			ci.cancel();
		}
	}
}
*///?}
