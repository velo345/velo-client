package net.veloclient.legacy.mixin;

import net.minecraft.client.render.GameRenderer;
import net.veloclient.legacy.waypoint.WaypointView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Waypoint beams: at the end of the world pass, just before the hand, while the camera is still set up. */
@Mixin(GameRenderer.class)
public abstract class WaypointWorldMixin {

	@Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/GameRenderer;renderItemInHand(FI)V"))
	private void velo$waypoints(int anaglyph, float tickDelta, long limit, CallbackInfo ci) {
		WaypointView.world(tickDelta);
	}
}
