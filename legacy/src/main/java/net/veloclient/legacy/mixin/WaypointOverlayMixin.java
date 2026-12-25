package net.veloclient.legacy.mixin;

import net.minecraft.client.gui.GameGui;
import net.veloclient.legacy.waypoint.WaypointView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Waypoint markers and names over the HUD. */
@Mixin(GameGui.class)
public abstract class WaypointOverlayMixin {

	@Inject(method = "render", at = @At("TAIL"))
	private void velo$waypointLabels(float tickDelta, CallbackInfo ci) {
		WaypointView.overlay();
	}
}
