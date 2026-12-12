package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo: a text display keeps its laid-out lines when only its transformation (or another non-text value) changed.
 * Vanilla throws the line cache away on every render-state update; servers animate holograms by sending a new
 * transformation every few ticks (LuckySMP's spawn, 2026-12-12: 99 of 165 text displays), so the lines were split again
 * and - new line objects - Velo's GPU text meshes were built again every time. Same text object, same line width: same
 * lines. Off with Turbo. 26.2.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.world.entity.Display.TextDisplay.class)
public abstract class TurboStaticLabelCacheMixin {

	@Shadow
	private net.minecraft.world.entity.Display.TextDisplay.CachedInfo clientDisplayCache;
	@Shadow
	private net.minecraft.world.entity.Display.TextDisplay.TextRenderState textRenderState;

	@Unique
	private net.minecraft.world.entity.Display.TextDisplay.CachedInfo velo$keptCache;
	@Unique
	private net.minecraft.world.entity.Display.TextDisplay.TextRenderState velo$keptState;

	@Inject(method = "updateRenderSubState", at = @At("HEAD"), require = 0)
	private void velo$keepLines(boolean shouldInterpolate, float progress, CallbackInfo ci) {
		velo$keptCache = clientDisplayCache;
		velo$keptState = textRenderState;
	}

	@Inject(method = "updateRenderSubState", at = @At("TAIL"), require = 0)
	private void velo$restoreLines(boolean shouldInterpolate, float progress, CallbackInfo ci) {
		var old = velo$keptState;
		var now = textRenderState;
		if (velo$keptCache != null && old != null && now != null && java.util.Objects.equals(old.text(), now.text()) && old.lineWidth() == now.lineWidth()
				&& net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo) {
			clientDisplayCache = velo$keptCache;
		}
		velo$keptCache = null;
		velo$keptState = null;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStaticLabelCacheMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
