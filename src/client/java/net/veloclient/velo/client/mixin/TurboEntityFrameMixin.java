package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.3 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo GPU entities on 26.3: a frame's model submits are recorded while vanilla prepares the frame and uploaded when it
 * is done preparing - before vanilla opens the pass its model groups draw into (nothing may be written to a buffer while
 * a pass is open). 26.3 only (VeloMixinPlugin).
 */
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.FeatureRenderDispatcher.class)
public abstract class TurboEntityFrameMixin {

	@Inject(method = "prepareFrameWithContext", at = @At("HEAD"), require = 0)
	private void velo$beginRecording(net.minecraft.client.renderer.feature.FeatureFrameContext context, net.minecraft.client.renderer.SubmitNodeStorage storage,
			CallbackInfoReturnable<?> cir) {
		net.veloclient.velo.client.modules.performance.GpuModelMeshes.beginPrepare(context);
		net.veloclient.velo.client.modules.performance.GpuHeldMeshes.beginPrepare(context);
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.beginPrepare(context);
	}

	@Inject(method = "prepareFrameWithContext", at = @At("RETURN"), require = 0)
	private void velo$upload(net.minecraft.client.renderer.feature.FeatureFrameContext context, net.minecraft.client.renderer.SubmitNodeStorage storage,
			CallbackInfoReturnable<?> cir) {
		net.veloclient.velo.client.modules.performance.GpuModelMeshes.endPrepare(context);
		net.veloclient.velo.client.modules.performance.GpuHeldMeshes.endPrepare(context);
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.endPrepare(context, storage);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboEntityFrameMixin {
	// 26.3 only (VeloMixinPlugin skips it elsewhere).
}
//?}
