package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.chat.ChatBar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chat Tabs: only lines of the picked tab reach the visible chat (the log keeps them all), new ones are counted. */
//? if <26.1 {
@Mixin(net.minecraft.client.gui.hud.ChatHud.class)
public abstract class ChatTabsHudMixin {

	@Inject(method = "addVisibleMessage", at = @At("HEAD"), cancellable = true)
	private void velo$filter(net.minecraft.client.gui.hud.ChatHudLine line, CallbackInfo ci) {
		ChatBar.bind(((net.minecraft.client.gui.hud.ChatHud) (Object) this)::reset);
		if (!ChatBar.shows(line.content().getString())) {
			ci.cancel();
		}
	}

	@Inject(method = "logChatMessage", at = @At("HEAD"), require = 0)
	private void velo$count(net.minecraft.client.gui.hud.ChatHudLine line, CallbackInfo ci) {
		ChatBar.arrived(line.content().getString());
	}
}
//?} else {
/*@Mixin(net.minecraft.client.gui.components.ChatComponent.class)
public abstract class ChatTabsHudMixin {

	@Inject(method = "addMessageToDisplayQueue", at = @At("HEAD"), cancellable = true)
	private void velo$filter(net.minecraft.client.multiplayer.chat.GuiMessage line, CallbackInfo ci) {
		ChatBar.bind(((net.minecraft.client.gui.components.ChatComponent) (Object) this)::rescaleChat);
		if (!ChatBar.shows(line.content().getString())) {
			ci.cancel();
		}
	}

	@Inject(method = "logChatMessage", at = @At("HEAD"), require = 0)
	private void velo$count(net.minecraft.client.multiplayer.chat.GuiMessage line, CallbackInfo ci) {
		ChatBar.arrived(line.content().getString());
	}
}
*///?}
