package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 {
import net.veloclient.velo.devbuild.rewind.StudioScreen;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/** No hotbar, chat, titles or toasts over the picture in Rewind Studio. */
//? if <26.1 {
@Mixin({net.minecraft.client.gui.hud.InGameHud.class, net.minecraft.client.toast.ToastManager.class})
//?} else if <26.2 {
/*@Mixin({net.minecraft.client.gui.Gui.class, net.minecraft.client.gui.components.toasts.ToastManager.class})
*///?} else {
/*@Mixin({net.minecraft.client.gui.Hud.class, net.minecraft.client.gui.components.toasts.ToastManager.class})
*///?}
public abstract class StudioHudMixin {

	//? if >=1.21.11 {
	//? if <26.1 {
	@Inject(method = {"render", "draw"}, at = @At("HEAD"), cancellable = true, require = 0)
	//?} else {
	/*@Inject(method = {"extractRenderState"}, at = @At("HEAD"), cancellable = true, require = 0)
	*///?}
	private void velo$studio(CallbackInfo ci) {
		if (StudioScreen.hidesHud()) {
			ci.cancel();
		}
	}
	//?}
}
