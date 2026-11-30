package net.veloclient.legacy.mixin;

import net.minecraft.client.render.Culler;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import net.veloclient.legacy.cosmetics.LegacyKillFx;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the playing kill effects once the world's entities are drawn. */
@Mixin(WorldRenderer.class)
public abstract class KillFxRenderMixin {

	@Inject(method = "renderEntities", at = @At("TAIL"))
	private void velo$killEffects(Entity camera, Culler culler, float tickDelta, CallbackInfo ci) {
		LegacyKillFx.render(camera, tickDelta);
	}
}
