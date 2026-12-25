package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.NoLightModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No Light with Sodium: every block and fluid asks Sodium's light pipeline provider for its lighter - with No Light it
 * always gets the flat one, so Sodium's smooth lighting / ambient occlusion (eight neighbour reads per face corner) never
 * runs. NoLightSodiumFlatMixin then skips the flat lighter's light lookups too. Only with Sodium ({@code @Pseudo}); typed
 * by name (no Sodium classes needed), so the same code fits every Sodium version.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.LightPipelineProvider", remap = false)
public abstract class NoLightSodiumMixin {

	@Shadow(remap = false)
	@Final
	private java.util.EnumMap<?, ?> lighters;

	@Unique
	private Object velo$flat;

	@Inject(method = "getLighter", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void velo$flatOnly(CallbackInfoReturnable<Object> cir) {
		// No Light everywhere; Distant Detail's flat shading in far sections
		if (!NoLightModule.active() && !net.veloclient.velo.client.modules.performance.DistantDetailModule.farFlatShading()) {
			return;
		}
		Object flat = velo$flat;
		if (flat == null) {
			for (var entry : lighters.entrySet()) {
				if (entry.getKey().name().equals("FLAT")) {
					flat = entry.getValue();
				}
			}
			velo$flat = flat;
		}
		if (flat != null) {
			cir.setReturnValue(flat);
		}
	}
}
