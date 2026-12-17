package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.veloclient.velo.client.modules.performance.GuiAnimThrottle;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * The inventory's player preview (and every other GUI entity) rendered its entity into a texture on every frame - ~2.7% of
 * the render thread in the 2026-12-13 crystal profile. Vanilla has a "texture is ready" hook for exactly this: the preview at
 * the same place and size within {@link GuiAnimThrottle#PIP_NS} just shows the last picture again. Two previews of different
 * size/place never match each other's key, so they render like vanilla.
 */
//? if >=26.1 {
/*@Mixin(PictureInPictureRenderer.class)
public abstract class TurboPipEntityMixin {

	@Unique private long velo$key;
	@Unique private int velo$scale;
	@Unique private long velo$at;

	@Inject(method = "textureIsReadyToBlit", at = @At("HEAD"), cancellable = true)
	private void velo$sameAgain(PictureInPictureRenderState state, CallbackInfoReturnable<Boolean> cir) {
		if (!GuiAnimThrottle.PIP_ON || !((Object) this instanceof GuiEntityRenderer)) {
			return;
		}
		long key = (state.x0() & 0xFFFFL) | (state.y0() & 0xFFFFL) << 16 | (state.x1() & 0xFFFFL) << 32 | (state.y1() & 0xFFFFL) << 48;
		int scale = Float.floatToIntBits(state.scale());
		long now = System.nanoTime();
		if (key == this.velo$key && scale == this.velo$scale && now - this.velo$at < GuiAnimThrottle.PIP_NS) {
			cir.setReturnValue(true);
			return;
		}
		this.velo$key = key;
		this.velo$scale = scale;
		this.velo$at = now;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboPipEntityMixin {
	// 26.1+ only (VeloMixinPlugin skips it elsewhere).
}
//?}
