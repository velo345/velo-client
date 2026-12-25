package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Essential (26.2): first person, every frame, draws the extra cosmetic geometry that hangs on the player's root part.
 * To place it, {@code PlayerMolangQuery.calculatePositionAndRotation} asks the player renderer for the root transform
 * ({@code essential$getTransform}, a method Essential's own mixin adds to the vanilla {@code AvatarRenderer}), which
 * builds and extracts a complete new render state of the player and runs the model's animation, just to read the root
 * rotation back out: about 2.3 % of the render thread at a busy spawn (JFR). Hooked from the vanilla class side (the
 * Essential classes themselves load after Velo's mixin configs): while a standing or crouching player keeps the same body
 * yaw and scale, the answer (a fresh matrix every time, only ever read by the caller) is reused for a few frames.
 * Priority 1500: applied after Essential's mixin has added the method. Nothing happens without Essential
 * ({@code require = 0}); render thread only.
 */
//? if >=26.2 {
/*@Mixin(value = net.minecraft.client.renderer.entity.player.AvatarRenderer.class, priority = 1500)
public abstract class EssentialMolangCacheMixin {

	@Inject(method = "essential$getTransform", remap = false, require = 0, at = @At("HEAD"), cancellable = true)
	private void velo$transformHead(net.minecraft.client.player.AbstractClientPlayer player, float yaw, float partialTicks,
			CallbackInfoReturnable<Object> cir) {
		Object kept = net.veloclient.velo.client.util.EssentialRootTransform.lookup(this, player, yaw);
		if (kept != null) {
			cir.setReturnValue(kept);
		}
	}

	@Inject(method = "essential$getTransform", remap = false, require = 0, at = @At("RETURN"))
	private void velo$transformStore(net.minecraft.client.player.AbstractClientPlayer player, float yaw, float partialTicks,
			CallbackInfoReturnable<Object> cir) {
		net.veloclient.velo.client.util.EssentialRootTransform.store(this, player, yaw, cir.getReturnValue());
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class EssentialMolangCacheMixin {
}
//?}
