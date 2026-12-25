package net.veloclient.legacy.mixin;

import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.veloclient.legacy.cosmetics.LegacyKillFx;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Kill effects: remembers whom you hit, to know whose death was your kill. */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class KillFxAttackMixin {

	@Inject(method = "attackEntity", at = @At("HEAD"))
	private void velo$hit(PlayerEntity player, Entity target, CallbackInfo ci) {
		LegacyKillFx.onAttack(target);
		net.veloclient.legacy.feature.Combat.onAttack(target);
	}
}
