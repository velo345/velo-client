package net.veloclient.legacy.mixin;

import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import net.veloclient.legacy.feature.MoreModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hitbox Visualizer: hitboxes in your colour and line width, filtered by kind. */
@Mixin(EntityRenderDispatcher.class)
public abstract class HitboxMixin {

	@Inject(method = "renderHitbox", at = @At("HEAD"), cancellable = true)
	private void velo$hitbox(Entity entity, double dx, double dy, double dz, float yaw, float tickDelta, CallbackInfo ci) {
		if (MoreModules.HitboxVisualizer.active()) {
			ci.cancel();
			MoreModules.HitboxVisualizer.draw(entity, dx, dy, dz, tickDelta);
		}
	}
}
