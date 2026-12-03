package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo GPU block displays, the recording side: the display's block state is kept on its render state, and a display
 * GpuBlockDisplays takes is not submitted to vanilla's block model path this frame. 26.2 only (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.entity.DisplayRenderer.BlockDisplayRenderer.class)
public abstract class TurboEntityBlockDisplayMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$BlockDisplay;Lnet/minecraft/client/renderer/entity/state/BlockDisplayEntityRenderState;F)V",
			at = @At("TAIL"), require = 0)
	private void velo$keepBlock(net.minecraft.world.entity.Display.BlockDisplay entity,
			net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state, float partialTicks, CallbackInfo ci) {
		var block = entity.blockRenderState();
		((net.veloclient.velo.client.modules.performance.GpuBlockDisplays.Keyed) state).velo$setBlock(block == null ? null : block.blockState());
	}

	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/BlockDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$onGpu(net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack,
			net.minecraft.client.renderer.SubmitNodeCollector collector, int lightCoords, float interpolationProgress, CallbackInfo ci) {
		if (net.veloclient.velo.client.modules.performance.GpuBlockDisplays.submit(state, poseStack, collector, lightCoords)) {
			ci.cancel();
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
