package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Inventory Size: the loom's banner picture has a fixed size; it grows with the screen it was added on. */
//? if >=1.21.9 {
//? if <26.1 {
@Mixin(net.minecraft.client.gui.render.state.special.BannerResultGuiElementRenderState.class)
//?} else {
/*@Mixin(net.minecraft.client.renderer.state.gui.pip.GuiBannerResultRenderState.class)
*///?}
public abstract class InventoryScaleBannerMixin {

	@org.spongepowered.asm.mixin.Unique
	private float velo$scale;

	@org.spongepowered.asm.mixin.injection.Inject(method = "<init>*", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
	private void velo$remember(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		velo$scale = net.veloclient.velo.client.modules.qol.InventoryScale.drawing();
	}

	@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "scale", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
	private float velo$bigger(float original) {
		return original * velo$scale;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class InventoryScaleBannerMixin {
	// Older versions draw the banner with the pose.
}
*///?}
