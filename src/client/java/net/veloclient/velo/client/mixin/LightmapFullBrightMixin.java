package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Full Bright (and No Light) on 26.x (2026-11-26, owner: "es ist einfach Nacht"): 26.x's lightmap shader multiplies brightness into
 * what's there - at light level 0 that's black, so no gamma value can lift it. A white ambient colour fills every light
 * level up to full brightness in the world's real colours (no Night Vision tint). 1.21.x keeps the gamma route
 * (its shader has a minimum light the gamma can stretch) - there this is an empty stub.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.LightmapRenderStateExtractor.class)
public abstract class LightmapFullBrightMixin {

	// whether the last extracted lightmap was a full-bright one
	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$wasFullBright;

	// when No Light last let a white lightmap through (refreshed once a second, else no lightmap work at all)
	@org.spongepowered.asm.mixin.Unique
	private static long velo$whiteAt;

	// the extractor's own "redraw on the next frame" flag (vanilla sets it every tick; BadOptimizations only when the sky changed)
	@org.spongepowered.asm.mixin.Shadow
	private boolean needsUpdate;

	// No Light: the lightmap is already white - skip vanilla's extraction and the lightmap pass (vanilla asks for one every
	// tick). Switching Full Bright / No Light on or off (and No Light's once-a-second refresh) forces a real extraction,
	// else mods that only redraw on sky changes (BadOptimizations) never let the white through.
	@org.spongepowered.asm.mixin.injection.Inject(method = "extract", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$noLight(net.minecraft.client.renderer.state.LightmapRenderState state, float partialTick,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		boolean noLight = net.veloclient.velo.client.modules.performance.NoLightModule.active();
		boolean on = noLight || net.veloclient.velo.client.modules.performance.FullBrightModule.isActive();
		if (on != velo$wasFullBright) {
			needsUpdate = true;
		} else if (noLight) {
			if (System.nanoTime() - velo$whiteAt < 1_000_000_000L) {
				state.needsUpdate = false;
				ci.cancel();
				return;
			}
			needsUpdate = true;
		}
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "extract", at = @org.spongepowered.asm.mixin.injection.At("TAIL"))
	private void velo$fullBright(net.minecraft.client.renderer.state.LightmapRenderState state, float partialTick,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		boolean noLight = net.veloclient.velo.client.modules.performance.NoLightModule.active();
		boolean on = noLight || net.veloclient.velo.client.modules.performance.FullBrightModule.isActive();
		if (noLight) {
			state.needsUpdate = true;
			velo$whiteAt = System.nanoTime();
		}
		if (on) {
			state.ambientColor = net.minecraft.client.renderer.LightmapRenderStateExtractor.WHITE;
			state.darknessEffectScale = 0f;
			state.bossOverlayWorldDarkening = 0f;
			state.nightVisionEffectIntensity = 0f;
		}
		// the lightmap is only redrawn when it changes: when Full Bright turns on or off (vanilla flags its own changes) -
		// forcing it every frame redrew it every frame for nothing
		if (on != velo$wasFullBright) {
			state.needsUpdate = true;
			velo$wasFullBright = on;
		}
	}
}
*///?} else {
@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "net.veloclient.velo.client.mixin.NoLightmapExtractorBefore26")
public abstract class LightmapFullBrightMixin {
}
//?}
