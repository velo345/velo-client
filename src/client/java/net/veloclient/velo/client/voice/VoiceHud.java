package net.veloclient.velo.client.voice;

import net.minecraft.client.MinecraftClient;

/** Party voice feedback on the HUD. */
public final class VoiceHud {

	private VoiceHud() {
	}

	/** A short action-bar line (hotkey feedback). */
	public static void flash(String message) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player != null) {
			//? if <26.1 {
			client.inGameHud.setOverlayMessage(net.minecraft.text.Text.literal(message), false);
			//?} else if <26.2 {
			/*client.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal(message), false);
			*///?} else {
			/*client.gui.hud.setOverlayMessage(net.minecraft.network.chat.Component.literal(message), false);
			*///?}
		}
	}
}
