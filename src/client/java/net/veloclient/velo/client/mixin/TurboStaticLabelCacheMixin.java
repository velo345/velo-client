package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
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
 * lines. Off with Turbo. 26.2+ and 1.21.11.
 */
//? if >=26.2 {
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
*///?} else if >=1.21.11 && <26.1 {
// 1.21.11 (Yarn): the same in TextDisplayEntity.refreshData - lines kept, so GPU text meshes stay keyed on them
@Mixin(net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity.class)
public abstract class TurboStaticLabelCacheMixin {

	@org.spongepowered.asm.mixin.Shadow
	private net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity.TextLines textLines;
	@org.spongepowered.asm.mixin.Shadow
	private net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity.Data data;

	@org.spongepowered.asm.mixin.Unique
	private net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity.TextLines velo$keptLines;
	@org.spongepowered.asm.mixin.Unique
	private net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity.Data velo$keptData;

	@org.spongepowered.asm.mixin.injection.Inject(method = "refreshData", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$keepLines(boolean shouldLerp, float lerpProgress, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		velo$keptLines = textLines;
		velo$keptData = data;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "refreshData", at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$restoreLines(boolean shouldLerp, float lerpProgress, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		var old = velo$keptData;
		var now = data;
		if (velo$keptLines != null && old != null && now != null && java.util.Objects.equals(old.text(), now.text()) && old.lineWidth() == now.lineWidth()
				&& net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo) {
			textLines = velo$keptLines;
		}
		velo$keptLines = null;
		velo$keptData = null;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStaticLabelCacheMixin {
	// 1.21.11 and 26.2+ only.
}
*///?}
