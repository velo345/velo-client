package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * A GUI picture-in-picture element (entity preview, item model, book) laid out with no width or height - a screen
 * closing while it shrinks, a tiny window - made vanilla ask the driver for a texture of negative size; Mesa answers
 * GL_INVALID_VALUE and the game crashed with "OpenGL error 1281" (VELO-293, 26.2 leaving a world). An empty element
 * shows nothing anyway, so it is skipped. 1.21.6-1.21.11 use Yarn's SpecialGuiElementRenderer.
 */
//? if <1.21.6 {
/*// no picture-in-picture GUI elements before 1.21.6.
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class PipSizeGuardMixin {
}
*///?} elif <26.1 {
// Same crash on 1.21.11 (VELO-232: "OpenGL error 1281 ... width, height or depth values are negative").
@Mixin(net.minecraft.client.gui.render.SpecialGuiElementRenderer.class)
public abstract class PipSizeGuardMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/gui/render/state/special/SpecialGuiElementRenderState;Lnet/minecraft/client/gui/render/state/GuiRenderState;I)V",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
	private void velo$skipEmpty(net.minecraft.client.gui.render.state.special.SpecialGuiElementRenderState element,
			net.minecraft.client.gui.render.state.GuiRenderState state, int windowScaleFactor,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (element.x2() <= element.x1() || element.y2() <= element.y1() || !(element.scale() > 0f)) {
			ci.cancel();
		}
	}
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
