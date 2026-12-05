package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Detail, flat liquids (Sodium): in a far section every corner of a water or lava surface sits at a source
 * block's height, so the renderer skips sampling the neighbouring fluid heights (up to eight lookups per corner) and the
 * surface is one flat plane. Only with Sodium ({@code @Pseudo}); the method's arguments differ between Sodium versions,
 * so none are taken.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", remap = false)
public abstract class DistantDetailSodiumFluidMixin {

	@Inject(method = "fluidCornerHeight", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void velo$flat(CallbackInfoReturnable<Float> cir) {
		if (DistantDetailModule.farFlatLiquids()) {
			cir.setReturnValue(8.0f / 9.0f);
		}
	}
}
