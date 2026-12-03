package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo GPU block displays, the capture: a block-model renderer writes one display (identity pose, no light) into Velo's
 * own buffer instead of the frame's - the exact vertices it would write every frame, kept on the GPU from then on.
 * 26.2 only (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer.class)
public abstract class TurboEntityBlockDisplayCaptureMixin<S extends net.minecraft.client.renderer.feature.submit.SubmitNode>
		implements net.veloclient.velo.client.modules.performance.GpuBlockDisplays.CaptureHost {

	@Shadow
	protected abstract void buildGroup(net.minecraft.client.renderer.feature.FeatureFrameContext context, java.util.List<S> submits);

	@Override
	@SuppressWarnings("unchecked")
	public void velo$capture(Object context, java.util.List<?> submits) {
		buildGroup((net.minecraft.client.renderer.feature.FeatureFrameContext) context, (java.util.List<S>) submits);
	}

	@Inject(method = "getVertexBuilder", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$captureWrites(net.minecraft.client.renderer.rendertype.RenderType type,
			CallbackInfoReturnable<com.mojang.blaze3d.vertex.VertexConsumer> cir) {
		if (net.veloclient.velo.client.modules.performance.GpuBlockDisplays.capturing()) {
			cir.setReturnValue(net.veloclient.velo.client.modules.performance.GpuBlockDisplays.captureBuffer(type));
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayCaptureMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
