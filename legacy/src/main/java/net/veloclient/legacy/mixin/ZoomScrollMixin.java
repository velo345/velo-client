package net.veloclient.legacy.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.living.player.PlayerInventory;
import net.veloclient.legacy.feature.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Zoom: the mouse wheel zooms further while zooming instead of switching hotbar slots. */
@Mixin(Minecraft.class)
public abstract class ZoomScrollMixin {

	@WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/living/player/PlayerInventory;scrollInHotbar(I)V"))
	private boolean velo$zoomScroll(PlayerInventory inventory, int amount) {
		return !Modules.zoomScroll(amount);
	}
}
