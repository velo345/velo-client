package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.hud.FrameSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every frame, whatever the HUD caches: the frame times behind the FPS counter's live graph and the frame time graph. */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.GameRenderer.class)
*///?} else {
@Mixin(net.minecraft.client.render.GameRenderer.class)
//?}
public abstract class FrameSampleMixin {

	@Inject(method = {"render"}, at = @At("HEAD"), require = 0)
	private void velo$frame(CallbackInfo ci) {
		FrameSampler.frame();
	}
}
