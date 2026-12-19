package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import net.veloclient.velo.client.cosmetics.render.GpuCosmetics;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * The inventory's player model is a picture-in-picture pass: it took the CPU cosmetic path (every cosmetic vertex
 * transformed and written each frame - the FPS drop when opening the inventory). While one runs, GpuCosmetics may draw.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.gui.render.pip.PictureInPictureRenderer.class)
public abstract class GpuCosmeticsPipMixin {

	@Inject(method = "prepare", at = @At("HEAD"), require = 0)
	private void velo$pipStart(CallbackInfo ci) {
		GpuCosmetics.inPip = true;
	}

	@Inject(method = "prepare", at = @At("RETURN"), require = 0)
	private void velo$pipEnd(CallbackInfo ci) {
		GpuCosmetics.inPip = false;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class GpuCosmeticsPipMixin {
}
//?}
