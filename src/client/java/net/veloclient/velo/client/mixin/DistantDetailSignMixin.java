package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Detail, block entities set to "Simple": signs past the distance are drawn without their writing (each line is
 * a run of glyph quads, often with an outline - the costly part of a sign); the board itself stays.
 */
//? if <1.21.2 {
/*@Mixin(net.minecraft.client.render.block.entity.SignBlockEntityRenderer.class)
public abstract class DistantDetailSignMixin {

	@Inject(method = "renderText", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noFarWriting(net.minecraft.util.math.BlockPos pos, net.minecraft.block.entity.SignText signText,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider consumers,
			int light, int lineHeight, int lineWidth, boolean front, CallbackInfo ci) {
		if (DistantDetailModule.blockEntitiesOn()
				&& DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) != 0) {
			ci.cancel();
		}
	}
}
*///?} else if <1.21.9 {
/*@Mixin(net.minecraft.client.render.block.entity.AbstractSignBlockEntityRenderer.class)
public abstract class DistantDetailSignMixin {

	@Inject(method = "renderText", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noFarWriting(net.minecraft.util.math.BlockPos pos, net.minecraft.block.entity.SignText signText,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider consumers,
			int light, int lineHeight, int lineWidth, boolean front, CallbackInfo ci) {
		if (DistantDetailModule.blockEntitiesOn()
				&& DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) != 0) {
			ci.cancel();
		}
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.block.entity.AbstractSignBlockEntityRenderer.class)
public abstract class DistantDetailSignMixin {

	@Inject(method = "renderText", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noFarWriting(net.minecraft.client.render.block.entity.state.SignBlockEntityRenderState state,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			boolean front, CallbackInfo ci) {
		net.minecraft.util.math.BlockPos pos = state.pos;
		if (pos != null && DistantDetailModule.blockEntitiesOn()
				&& DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) != 0) {
			ci.cancel();
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.blockentity.AbstractSignRenderer.class)
public abstract class DistantDetailSignMixin {

	@Inject(method = "submitSignText", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noFarWriting(net.minecraft.client.renderer.blockentity.state.SignRenderState state,
			com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.client.renderer.SubmitNodeCollector collector,
			net.minecraft.world.level.block.entity.SignText signText, CallbackInfo ci) {
		net.minecraft.core.BlockPos pos = state.blockPos;
		if (pos != null && DistantDetailModule.blockEntitiesOn()
				&& DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) != 0) {
			ci.cancel();
		}
	}
}
*///?}
