package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Essential (26.2): twice a frame (before and after the entity pass) it walks every player of the level and runs the cosmetics
 * update on each: wearables, pose manager, pose computation, locators, event dispatch (~1 % of the render thread at a
 * busy spawn). Players that are not in view are never drawn this frame, so the walk only gets the players that are:
 * inside the camera's cull frustum (their box grown by 2 blocks for wings and other hanging geometry) or within 6 blocks,
 * plus the camera's own entity. A player coming into view is updated in the very frame it appears (the update runs before
 * the draw and the animations are time based). Hooked on the vanilla class (the Essential classes load after Velo's
 * configs), priority 1500: after Essential's mixin has added the methods. Nothing happens without Essential
 * ({@code require = 0}). Off with -Dvelo.essentialCull=false.
 */
//? if >=26.2 {
/*@Mixin(value = net.minecraft.client.renderer.LevelRenderer.class, priority = 1500)
public abstract class EssentialCosmeticsCullMixin {

	@org.spongepowered.asm.mixin.Unique
	private static final boolean ON = !"false".equals(System.getProperty("velo.essentialCull"));
	@org.spongepowered.asm.mixin.Unique
	private static final java.util.ArrayList<net.minecraft.client.player.AbstractClientPlayer> KEPT = new java.util.ArrayList<>();

	@WrapOperation(method = "essential$updateCosmeticsPreRender", remap = false, require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;players()Ljava/util/List;"))
	private java.util.List<net.minecraft.client.player.AbstractClientPlayer> velo$prePlayers(net.minecraft.client.multiplayer.ClientLevel level,
			Operation<java.util.List<net.minecraft.client.player.AbstractClientPlayer>> original) {
		return velo$visible(original.call(level));
	}

	@WrapOperation(method = "essential$updateCosmeticsPostRender", remap = false, require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;players()Ljava/util/List;"))
	private java.util.List<net.minecraft.client.player.AbstractClientPlayer> velo$postPlayers(net.minecraft.client.multiplayer.ClientLevel level,
			Operation<java.util.List<net.minecraft.client.player.AbstractClientPlayer>> original) {
		return velo$visible(original.call(level));
	}

	@org.spongepowered.asm.mixin.Unique
	private static java.util.List<net.minecraft.client.player.AbstractClientPlayer> velo$visible(
			java.util.List<net.minecraft.client.player.AbstractClientPlayer> all) {
		if (!ON || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo || all.size() < 4) {
			return all;
		}
		net.minecraft.client.Camera camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
		if (camera == null || !camera.isInitialized() || camera.isPanoramicMode()) {
			return all;
		}
		net.minecraft.client.renderer.culling.Frustum frustum = camera.getCullFrustum();
		net.minecraft.world.entity.Entity self = camera.entity();
		net.minecraft.world.phys.Vec3 eye = camera.position();
		java.util.ArrayList<net.minecraft.client.player.AbstractClientPlayer> kept = KEPT;
		kept.clear();
		for (int i = 0, n = all.size(); i < n; i++) {
			net.minecraft.client.player.AbstractClientPlayer player = all.get(i);
			if (player == self || player.distanceToSqr(eye) < 36.0
					|| frustum.isVisible(player.getBoundingBox().inflate(2.0))) {
				kept.add(player);
			}
		}
		return kept;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class EssentialCosmeticsCullMixin {
	// 26.2 only
}
//?}
