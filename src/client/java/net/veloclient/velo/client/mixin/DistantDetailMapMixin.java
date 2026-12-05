package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.4 {
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/**
 * Distant Detail, simple maps: map art in an item frame past the "Maps & Banners" distance is drawn without its
 * markers (player arrows, banner and structure icons and their name labels - each a sprite quad, the labels glyph
 * runs); the picture itself stays. 1.21.4+ (render states).
 */
//? if <1.21.4 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class DistantDetailMapMixin {
	// 1.21.1: maps are drawn straight from the item frame - left as they are.
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.entity.ItemFrameEntityRenderer.class)
public abstract class DistantDetailMapMixin {

	@Inject(method = "updateRenderState(Lnet/minecraft/entity/decoration/ItemFrameEntity;Lnet/minecraft/client/render/entity/state/ItemFrameEntityRenderState;F)V",
			at = @At("RETURN"), require = 0)
	private void velo$noFarMarkers(net.minecraft.entity.decoration.ItemFrameEntity frame, net.minecraft.client.render.entity.state.ItemFrameEntityRenderState state,
			float tickDelta, CallbackInfo ci) {
		if (DistantDetailModule.mapsOn() && state.mapId != null
				&& DistantDetailModule.simpleMapOrBanner(DistantDetailModule.cameraDistanceSq(frame.getX(), frame.getY(), frame.getZ()))) {
			state.mapRenderState.decorations.clear();
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.entity.ItemFrameRenderer.class)
public abstract class DistantDetailMapMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/decoration/ItemFrame;Lnet/minecraft/client/renderer/entity/state/ItemFrameRenderState;F)V",
			at = @At("RETURN"), require = 0)
	private void velo$noFarMarkers(net.minecraft.world.entity.decoration.ItemFrame frame, net.minecraft.client.renderer.entity.state.ItemFrameRenderState state,
			float tickDelta, CallbackInfo ci) {
		if (DistantDetailModule.mapsOn() && state.mapId != null
				&& DistantDetailModule.simpleMapOrBanner(DistantDetailModule.cameraDistanceSq(frame.getX(), frame.getY(), frame.getZ()))) {
			state.mapRenderState.decorations.clear();
		}
	}
}
*///?}
