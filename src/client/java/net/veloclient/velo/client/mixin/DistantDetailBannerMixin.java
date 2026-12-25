package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.10 {
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/**
 * Distant Detail, simple banners: a banner past the "Maps & Banners" distance is drawn in its base colour only - each
 * pattern layer is one more draw of the whole cloth. 1.21.10+ (render states); older versions keep their patterns.
 */
//? if <1.21.10 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class DistantDetailBannerMixin {
	// 1.21.1 / 1.21.4: banners are drawn straight from the block entity - left as they are.
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.block.entity.BannerBlockEntityRenderer.class)
public abstract class DistantDetailBannerMixin {

	@Inject(method = "updateRenderState(Lnet/minecraft/block/entity/BannerBlockEntity;Lnet/minecraft/client/render/block/entity/state/BannerBlockEntityRenderState;FLnet/minecraft/util/math/Vec3d;Lnet/minecraft/client/render/command/ModelCommandRenderer$CrumblingOverlayCommand;)V",
			at = @At("RETURN"), require = 0)
	private void velo$plainFar(net.minecraft.block.entity.BannerBlockEntity banner, net.minecraft.client.render.block.entity.state.BannerBlockEntityRenderState state,
			float tickDelta, net.minecraft.util.math.Vec3d cameraPos, net.minecraft.client.render.command.ModelCommandRenderer.CrumblingOverlayCommand crumbling,
			CallbackInfo ci) {
		if (!DistantDetailModule.mapsOn()) {
			return;
		}
		net.minecraft.util.math.BlockPos pos = banner.getPos();
		if (DistantDetailModule.simpleMapOrBanner(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5))) {
			state.bannerPatterns = net.minecraft.component.type.BannerPatternsComponent.DEFAULT;
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.blockentity.BannerRenderer.class)
public abstract class DistantDetailBannerMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/level/block/entity/BannerBlockEntity;Lnet/minecraft/client/renderer/blockentity/state/BannerRenderState;FLnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
			at = @At("RETURN"), require = 0)
	private void velo$plainFar(net.minecraft.world.level.block.entity.BannerBlockEntity banner, net.minecraft.client.renderer.blockentity.state.BannerRenderState state,
			float tickDelta, net.minecraft.world.phys.Vec3 cameraPos, net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling,
			CallbackInfo ci) {
		if (!DistantDetailModule.mapsOn()) {
			return;
		}
		net.minecraft.core.BlockPos pos = banner.getBlockPos();
		if (DistantDetailModule.simpleMapOrBanner(DistantDetailModule.cameraDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5))) {
			state.patterns = net.minecraft.world.level.block.entity.BannerPatternLayers.EMPTY;
		}
	}
}
*///?}
