package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo GPU block displays, the recording side: the display's block state is kept on its render state, and a display
 * GpuBlockDisplays takes is not submitted to vanilla's block model path this frame. 26.1, 26.2 and 26.3 (VeloMixinPlugin).
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.DisplayRenderer.BlockDisplayRenderer.class)
public abstract class TurboEntityBlockDisplayMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$BlockDisplay;Lnet/minecraft/client/renderer/entity/state/BlockDisplayEntityRenderState;F)V",
			at = @At("TAIL"), require = 0)
	private void velo$keepBlock(net.minecraft.world.entity.Display.BlockDisplay entity,
			net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state, float partialTicks, CallbackInfo ci) {
		var block = entity.blockRenderState();
		((net.veloclient.velo.client.modules.performance.GpuBlockDisplays.Keyed) state).velo$setBlock(block == null ? null : block.blockState());
		((net.veloclient.velo.client.modules.performance.GpuBlockDisplays.Keyed) state).velo$setFrozen(
				entity instanceof net.veloclient.velo.client.modules.performance.StaticDisplays.Holder holder ? holder.velo$frozen() : null);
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
*///?} else if >=1.21.9 && <26.1 {
// 1.21.11 / 1.21.10: block commands (block displays, TNT, minecart contents) are written by FallingBlockCommandRenderer - only the
// first renderBlockAsEntity call (the block itself) is taken; a glowing block's outline copy stays vanilla's.
@Mixin(net.minecraft.client.render.command.FallingBlockCommandRenderer.class)
public abstract class TurboEntityBlockDisplayMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lnet/minecraft/client/render/block/BlockRenderManager;renderBlockAsEntity(Lnet/minecraft/block/BlockState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;II)V",
					ordinal = 0), require = 0)
	private void velo$onGpu(net.minecraft.client.render.block.BlockRenderManager manager, net.minecraft.block.BlockState state,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider consumers, int light, int overlay,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (!net.veloclient.velo.client.modules.performance.GpuBlockDisplays.record(state, matrices, light, overlay)) {
			original.call(manager, state, matrices, consumers, light, overlay);
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayMixin {
	// 26.2+, 26.1, 1.21.11 and 1.21.10 only (VeloMixinPlugin skips it elsewhere).
}
*///?}
