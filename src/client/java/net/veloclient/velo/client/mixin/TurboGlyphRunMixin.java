package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import net.veloclient.velo.client.util.GlyphRuns;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?} else if >=26.1 {
/*import net.veloclient.velo.client.util.GlyphRuns;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo: the letters of one text go into the GUI layer as a few glyph runs instead of one render state per letter
 * (see {@link net.veloclient.velo.client.util.GlyphRuns}). 1.21.11 and 26.1+ (VeloMixinPlugin).
 */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.gui.render.GuiRenderer.class)
public abstract class TurboGlyphRunMixin {

	@Shadow
	@Final
	net.minecraft.client.gui.render.state.GuiRenderState state;

	@Inject(method = "prepareTextElements", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$runs(CallbackInfo ci) {
		if (!GlyphRuns.active()) {
			return;
		}
		GlyphRuns.prepare(state);
		ci.cancel();
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.gui.render.GuiRenderer.class)
public abstract class TurboGlyphRunMixin {

	@Shadow
	@Final
	private net.minecraft.client.renderer.state.gui.GuiRenderState renderState;

	@Inject(method = "prepareText", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$runs(CallbackInfo ci) {
		if (!GlyphRuns.active()) {
			return;
		}
		GlyphRuns.prepare(renderState);
		ci.cancel();
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboGlyphRunMixin {
	// 1.21.11 and 26.1+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}
