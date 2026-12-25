package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.client.MinecraftClient;
//?} else {
/*import net.minecraft.client.Minecraft;
*///?}
import net.veloclient.velo.client.lobby.Lobby;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stores the place you are leaving for the title screen, while the world is still there. */
//? if <26.1 {
@Mixin(MinecraftClient.class)
public abstract class LobbyLeaveMixin {

	//? if <1.21.11 {
	/*@Inject(method = {"disconnect(Lnet/minecraft/client/gui/screen/Screen;Z)V"}, at = @At("HEAD"), require = 0)
	*///?} else {
	@Inject(method = {"disconnect(Lnet/minecraft/client/gui/screen/Screen;ZZ)V", "disconnect(Lnet/minecraft/client/gui/screen/Screen;Z)V"}, at = @At("HEAD"), require = 0)
	//?}
	private void velo$keepPlace(CallbackInfo ci) {
		if (MinecraftClient.getInstance().isOnThread()) {
			Lobby.leaving();
		}
	}
}
//?} else {
/*@Mixin(Minecraft.class)
public abstract class LobbyLeaveMixin {

	@Inject(method = {"disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V"}, at = @At("HEAD"), require = 0)
	private void velo$keepPlace(CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) {
			Lobby.leaving();
		}
	}
}
*///?}
