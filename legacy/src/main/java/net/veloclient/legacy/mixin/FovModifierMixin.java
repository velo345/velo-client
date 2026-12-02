package net.veloclient.legacy.mixin;

import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.veloclient.legacy.feature.PvpModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** FOV: how much sprinting, speed and drawing a bow change your field of view. */
@Mixin(ClientPlayerEntity.class)
public abstract class FovModifierMixin {

	@Inject(method = "getFovModifier", at = @At("RETURN"), cancellable = true)
	private void velo$fov(CallbackInfoReturnable<Float> cir) {
		float v = cir.getReturnValueF();
		float m = PvpModules.Fov.modifier(v);
		if (m != v) {
			cir.setReturnValue(m);
		}
	}
}
