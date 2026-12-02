package net.veloclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.feature.PvpModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Low Fire: the first-person fire overlay lower (or gone with Fire Resistance). */
@Mixin(ItemInHandRenderer.class)
public abstract class LowFireMixin {

	@Unique
	private boolean velo$pushed;

	@Inject(method = "renderOnFireEffect", at = @At("HEAD"), cancellable = true)
	private void velo$fireHead(float tickDelta, CallbackInfo ci) {
		float off = PvpModules.LowFire.offset(Minecraft.getInstance());
		if (off < 0f) {
			ci.cancel();
			return;
		}
		if (off > 0f) {
			GlStateManager.pushMatrix();
			GlStateManager.translatef(0f, -off, 0f);
			velo$pushed = true;
		}
	}

	@Inject(method = "renderOnFireEffect", at = @At("TAIL"))
	private void velo$fireTail(float tickDelta, CallbackInfo ci) {
		if (velo$pushed) {
			velo$pushed = false;
			GlStateManager.popMatrix();
		}
	}
}
