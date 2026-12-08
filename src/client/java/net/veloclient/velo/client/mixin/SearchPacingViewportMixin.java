package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.ChunkSearchPacing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fewer chunk searches: where this frame's camera is and looks. */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.viewport.Viewport", remap = false)
public abstract class SearchPacingViewportMixin {

	@Inject(method = "<init>", at = @At("RETURN"))
	private void velo$remember(@Coerce Object frustum, org.joml.Vector3d position, CallbackInfo ci) {
		ChunkSearchPacing.view(frustum, position.x, position.y, position.z);
	}
}
