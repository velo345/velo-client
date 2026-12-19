package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/** Store half of the per-player skin memo, see {@link TurboSkinMemoMixin}. Remote players only. */
//? if >=26.1 {
/*@Mixin(value = net.minecraft.client.player.AbstractClientPlayer.class, priority = 5000)
public abstract class TurboSkinMemoStoreMixin {

	@Inject(method = "getSkin()Lnet/minecraft/world/entity/player/PlayerSkin;", at = @At("RETURN"), require = 0)
	private void velo$skinStore(CallbackInfoReturnable<net.minecraft.world.entity.player.PlayerSkin> cir) {
		if (!net.veloclient.velo.client.util.PlayerSkinMemo.ON
				|| !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo
				|| !((Object) this instanceof net.veloclient.velo.client.util.PlayerSkinMemo memo)
				|| (Object) this == net.minecraft.client.Minecraft.getInstance().player
				|| cir.getReturnValue() == null) {
			return;
		}
		memo.velo$skinKept(new net.veloclient.velo.client.util.PlayerSkinMemo.Kept(
				System.nanoTime() + net.veloclient.velo.client.util.PlayerSkinMemo.KEEP_NANOS, cir.getReturnValue()));
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboSkinMemoStoreMixin {
	// 26.1+ only
}
//?}
