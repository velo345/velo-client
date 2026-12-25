package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * LambDynamicLights searches the cells around a position for every light value the game asks for, also while
 * nothing in the world gives off dynamic light. The answer is 0 then: say so before the search. Same result,
 * and the field is one the search's own rebuild keeps.
 */
@Pseudo
@Mixin(targets = "dev.lambdaurora.lambdynlights.engine.DynamicLightingEngine", remap = false)
public abstract class DynamicLightsIdleMixin {

	@Shadow(remap = false)
	private int lastEntryCount;

	@Inject(method = "getDynamicLightLevel", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
	private void velo$nothingGlows(CallbackInfoReturnable<Double> cir) {
		if (lastEntryCount == 0) {
			cir.setReturnValue(0.0);
		}
	}
}
