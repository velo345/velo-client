package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo Turbo (26.1+): a remote player's skin textures, kept until the next client tick. getSkin() runs the lookup (and
 * every other mod's hook on it: Essential's outfit and profile managers, the skin future) several times per player per
 * frame, and its answer only changes with the game's tick. The local player is never kept (skin try-on, cape picks).
 * Priority 1500: the keep happens after the other mixins on the method have had their say. Off with -Dvelo.skinMemo=false.
 */
//? if >=26.1 {
/*@Mixin(value = net.minecraft.client.player.AbstractClientPlayer.class, priority = 1500)
public abstract class PlayerSkinMemoMixin {

	@Unique
	private static final boolean ON = !"false".equals(System.getProperty("velo.skinMemo"));
	@Unique
	private net.minecraft.world.entity.player.PlayerSkin velo$skin;
	@Unique
	private int velo$skinTick;

	@Inject(method = "getSkin()Lnet/minecraft/world/entity/player/PlayerSkin;", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$kept(CallbackInfoReturnable<net.minecraft.world.entity.player.PlayerSkin> cir) {
		if (velo$skin != null && velo$skinTick == net.veloclient.velo.client.modules.performance.MobTickCache.currentTick()
				&& ON && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			cir.setReturnValue(velo$skin);
		}
	}

	@Inject(method = "getSkin()Lnet/minecraft/world/entity/player/PlayerSkin;", at = @At("RETURN"), require = 0)
	private void velo$keep(CallbackInfoReturnable<net.minecraft.world.entity.player.PlayerSkin> cir) {
		if (!ON || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()
				|| (Object) this == net.minecraft.client.Minecraft.getInstance().player) {
			return;
		}
		velo$skin = cir.getReturnValue();
		velo$skinTick = net.veloclient.velo.client.modules.performance.MobTickCache.currentTick();
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class PlayerSkinMemoMixin {
	// 26.1+ only
}
//?}
