package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo GPU block displays: when vanilla is done preparing a frame (no pass open yet), new block states are captured
 * through the dispatcher's own block model renderers and the frame's displays are uploaded. 26.2 only (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.FeatureRenderDispatcher.class)
public abstract class TurboEntityBlockDisplayFrameMixin {

	@Shadow
	@Final
	private net.minecraft.client.renderer.feature.FeatureRendererMap featureRenderers;

	@Inject(method = "prepareFrameWithContext", at = @At("RETURN"), require = 0)
	private void velo$uploadBlockDisplays(net.minecraft.client.renderer.feature.FeatureFrameContext context,
			net.minecraft.client.renderer.SubmitNodeStorage storage, CallbackInfoReturnable<?> cir) {
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.prepare(context, storage, featureRenderers);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayFrameMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
