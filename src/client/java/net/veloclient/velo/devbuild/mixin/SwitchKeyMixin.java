package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Account switch: while its loading cover is up, keys reach nothing (the mouse and typing already don't). */
//? if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class SwitchKeyMixin {
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.Keyboard.class)
public abstract class SwitchKeyMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "onKey", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$switching(long window, int action, net.minecraft.client.input.KeyInput input,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		// releases pass, or a key held at the click stays down
		if (action != 0 && net.veloclient.velo.devbuild.accounts.SwitchKeys.blocked()) {
			ci.cancel();
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.KeyboardHandler.class)
public abstract class SwitchKeyMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "keyPress", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$switching(long window, int action, net.minecraft.client.input.KeyEvent input,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (action != 0 && net.veloclient.velo.devbuild.accounts.SwitchKeys.blocked()) {
			ci.cancel();
		}
	}
}
*///?}
