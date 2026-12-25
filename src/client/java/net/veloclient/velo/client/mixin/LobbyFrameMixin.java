package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the title screen's place between the emptied picture and the GUI (26.1+: see Lobby.paint). */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class LobbyFrameMixin {

	// method = {"render"}: see PostEffectsFrameMixin
	@Inject(method = {"render"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"), require = 0)
	private void velo$lobby(CallbackInfo ci) {
		net.veloclient.velo.client.lobby.Lobby.paint();
	}
}
*///?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class LobbyFrameMixin {

	@Inject(method = {"render"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"), require = 0)
	private void velo$lobby(CallbackInfo ci) {
		net.veloclient.velo.client.lobby.Lobby.paint();
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class LobbyFrameMixin {
	// before 26.1 the place is an ordinary GUI texture (SoftLobby)
}
//?}
