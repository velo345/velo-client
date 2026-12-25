package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.gui.servers.SceneColumn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Back / Esc from the world and server lists over the title's place: the column leaves before the title returns. */
//? if <26.1 {
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class ListLeaveMixin {

	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$leave(net.minecraft.client.gui.screen.Screen next, CallbackInfo ci) {
		if (SceneColumn.holdBack(next)) {
			ci.cancel();
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.gui.Gui.class)
public abstract class ListLeaveMixin {

	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$leave(net.minecraft.client.gui.screens.Screen next, CallbackInfo ci) {
		if (SceneColumn.holdBack(next)) {
			ci.cancel();
		}
	}
}
*///?}
