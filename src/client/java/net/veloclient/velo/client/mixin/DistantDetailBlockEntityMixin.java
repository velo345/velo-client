package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * Distant Detail, block entities set to "Hidden": chests, signs, banners, heads, beds, shulker boxes... past the
 * distance are not drawn (beacons and end gateways keep their beams). Where render states exist this is the
 * dispatcher's extraction step - returning null there is vanilla's own "nothing to draw"; before 1.21.5 it is the
 * dispatcher's render call. "Simple" is DistantDetailSignMixin / DistantDetailBannerMixin.
 */
//? if <1.21.5 {
/*@Mixin(net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher.class)
public abstract class DistantDetailBlockEntityMixin {

	@Inject(method = "render(Lnet/minecraft/block/entity/BlockEntity;FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;)V",
			at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$hideFar(net.minecraft.block.entity.BlockEntity blockEntity, float tickDelta, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.VertexConsumerProvider consumers, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (DistantDetailModule.blockEntitiesOn() && velo$hidden(blockEntity)) {
			ci.cancel();
		}
	}

	private static boolean velo$hidden(net.minecraft.block.entity.BlockEntity blockEntity) {
		net.minecraft.block.entity.BlockEntityType<?> type = blockEntity.getType();
		if (type == net.minecraft.block.entity.BlockEntityType.BEACON || type == net.minecraft.block.entity.BlockEntityType.END_GATEWAY || type == net.minecraft.block.entity.BlockEntityType.PISTON) {
			return false;
		}
		net.minecraft.util.math.BlockPos pos = blockEntity.getPos();
		return DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) == 2;
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.block.entity.BlockEntityRenderManager.class)
public abstract class DistantDetailBlockEntityMixin {

	@Inject(method = "getRenderState", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$hideFar(net.minecraft.block.entity.BlockEntity blockEntity, float tickDelta,
			net.minecraft.client.render.command.ModelCommandRenderer.CrumblingOverlayCommand crumbling,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Object> cir) {
		if (DistantDetailModule.blockEntitiesOn() && velo$hidden(blockEntity)) {
			cir.setReturnValue(null);
		}
	}

	private static boolean velo$hidden(net.minecraft.block.entity.BlockEntity blockEntity) {
		net.minecraft.block.entity.BlockEntityType<?> type = blockEntity.getType();
		if (type == net.minecraft.block.entity.BlockEntityType.BEACON || type == net.minecraft.block.entity.BlockEntityType.END_GATEWAY || type == net.minecraft.block.entity.BlockEntityType.PISTON) {
			return false;
		}
		net.minecraft.util.math.BlockPos pos = blockEntity.getPos();
		return DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) == 2;
	}
}
//?} else if <26.2 {
/*@Mixin(net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher.class)
public abstract class DistantDetailBlockEntityMixin {

	@Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$hideFar(net.minecraft.world.level.block.entity.BlockEntity blockEntity, float tickDelta,
			net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Object> cir) {
		if (DistantDetailModule.blockEntitiesOn() && velo$hidden(blockEntity)) {
			cir.setReturnValue(null);
		}
	}

	private static boolean velo$hidden(net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
		net.minecraft.world.level.block.entity.BlockEntityType<?> type = blockEntity.getType();
		if (type == net.minecraft.world.level.block.entity.BlockEntityType.BEACON || type == net.minecraft.world.level.block.entity.BlockEntityType.END_GATEWAY || type == net.minecraft.world.level.block.entity.BlockEntityType.PISTON) {
			return false;
		}
		net.minecraft.core.BlockPos pos = blockEntity.getBlockPos();
		return DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) == 2;
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher.class)
public abstract class DistantDetailBlockEntityMixin {

	@Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$hideFar(net.minecraft.world.level.block.entity.BlockEntity blockEntity, float tickDelta,
			net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling, boolean extra,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Object> cir) {
		if (DistantDetailModule.blockEntitiesOn() && velo$hidden(blockEntity)) {
			cir.setReturnValue(null);
		}
	}

	private static boolean velo$hidden(net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
		net.minecraft.world.level.block.entity.BlockEntityType<?> type = blockEntity.getType();
		if (type == net.minecraft.world.level.block.entity.BlockEntityTypes.BEACON || type == net.minecraft.world.level.block.entity.BlockEntityTypes.END_GATEWAY || type == net.minecraft.world.level.block.entity.BlockEntityTypes.PISTON) {
			return false;
		}
		net.minecraft.core.BlockPos pos = blockEntity.getBlockPos();
		return DistantDetailModule.blockEntityMode(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) == 2;
	}
}
*///?}
