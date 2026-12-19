package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo Turbo (26.1+): lookup half of the per-player skin memo ({@link net.veloclient.velo.client.util.PlayerSkinMemo}).
 * Priority 500: runs before every other mod's getSkin hook, and a hit skips them all. The store half is
 * {@link TurboSkinMemoStoreMixin} (priority 5000: sees the answer after all of them).
 */
//? if >=26.1 {
/*@Mixin(value = net.minecraft.client.player.AbstractClientPlayer.class, priority = 500)
public abstract class TurboSkinMemoMixin implements net.veloclient.velo.client.util.PlayerSkinMemo {

	@Unique
	private volatile net.veloclient.velo.client.util.PlayerSkinMemo.Kept velo$kept;

	@Override
	public net.veloclient.velo.client.util.PlayerSkinMemo.Kept velo$skinKept() {
		return velo$kept;
	}

	@Override
	public void velo$skinKept(net.veloclient.velo.client.util.PlayerSkinMemo.Kept kept) {
		velo$kept = kept;
	}

	@Inject(method = "getSkin()Lnet/minecraft/world/entity/player/PlayerSkin;", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$skinHead(CallbackInfoReturnable<net.minecraft.world.entity.player.PlayerSkin> cir) {
		if (!ON || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo) {
			return;
		}
		net.veloclient.velo.client.util.PlayerSkinMemo.Kept kept = velo$kept;
		if (kept != null && System.nanoTime() - kept.until() < 0
				&& kept.skin() instanceof net.minecraft.world.entity.player.PlayerSkin skin) {
			cir.setReturnValue(skin);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboSkinMemoMixin {
	// 26.1+ only
}
//?}
