package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.NoLightModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No Light with Sodium: the flat lighter gives every face full brightness without looking up the light of the
 * neighbouring block (the per-direction face shade stays). Only with Sodium ({@code @Pseudo}).
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.flat.FlatLightPipeline", remap = false)
public abstract class NoLightSodiumFlatMixin {

	@Inject(method = "getOffsetLightmap", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void velo$noLookup(CallbackInfoReturnable<Integer> cir) {
		if (NoLightModule.active()) {
			cir.setReturnValue(NoLightModule.FULL);
		}
	}

	// the light coordinates the lighter writes for the quad's four corners
	@ModifyArg(method = "calculate", at = @At(value = "INVOKE", target = "Ljava/util/Arrays;fill([II)V"), index = 1, remap = false, require = 0)
	private int velo$full(int light) {
		return NoLightModule.active() ? NoLightModule.FULL : light;
	}
}
