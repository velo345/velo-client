package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.veloclient.velo.client.modules.pvp.OldAnimationsModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 1.8 swing: since 1.9 the held item sinks after every attack and rises with the attack cooldown
 * (the hand-height target is the player's "item swap scale"). Reporting a full scale keeps the
 * hand up; swapping items still plays its own lower/raise animation.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.item.HeldItemRenderer.class)
public abstract class OldAnimationsHandTickMixin {

	@ModifyExpressionValue(method = "updateHeldItems", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;getHandEquippingProgress(F)F"), require = 0)
	private float velo$noCooldownDrop(float progress) {
		return OldAnimationsModule.noCooldownDrop() ? 1f : progress;
	}
}
//?} else if <26.3 {
/*@Mixin(net.minecraft.client.renderer.ItemInHandRenderer.class)
public abstract class OldAnimationsHandTickMixin {

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/player/LocalPlayer;getItemSwapScale(F)F"), require = 0)
	private float velo$noCooldownDrop(float progress) {
		return OldAnimationsModule.noCooldownDrop() ? 1f : progress;
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.player.FirstPersonHandsAndItems.class)
public abstract class OldAnimationsHandTickMixin {

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/player/LocalPlayer;getItemSwapScale(F)F"), require = 0)
	private float velo$noCooldownDrop(float progress) {
		return OldAnimationsModule.noCooldownDrop() ? 1f : progress;
	}
}
*///?}
