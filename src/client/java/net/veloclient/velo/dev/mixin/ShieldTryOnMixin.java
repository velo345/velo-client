package net.veloclient.velo.dev.mixin;

import net.veloclient.velo.dev.shields.ShieldTryOn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shield try-on: you hold the previewed shield in your off hand while the Store or Locker shows it (see ShieldTryOn). */
//? if <26.1 {
@Mixin(net.minecraft.entity.LivingEntity.class)
public abstract class ShieldTryOnMixin {

	@Inject(method = "getOffHandStack", at = @At("HEAD"), cancellable = true)
	private void velo$tryOn(CallbackInfoReturnable<net.minecraft.item.ItemStack> cir) {
		net.minecraft.item.ItemStack shown = ShieldTryOn.offhand(this);
		if (shown != null) {
			cir.setReturnValue(shown);
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.world.entity.LivingEntity.class)
public abstract class ShieldTryOnMixin {

	@Inject(method = "getOffhandItem", at = @At("HEAD"), cancellable = true)
	private void velo$tryOn(CallbackInfoReturnable<net.minecraft.world.item.ItemStack> cir) {
		net.minecraft.world.item.ItemStack shown = ShieldTryOn.offhand(this);
		if (shown != null) {
			cir.setReturnValue(shown);
		}
	}
}
*///?}
