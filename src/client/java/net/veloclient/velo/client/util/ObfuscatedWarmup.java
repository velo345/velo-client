package net.veloclient.velo.client.util;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
//? if >=26.1 {
/*import net.minecraft.client.Minecraft;
*///?} else {
import net.minecraft.client.MinecraftClient;
//?}

/**
 * The first obfuscated (\u00a7k) text builds the font's table of glyphs by width: 60-90 ms, and it hit the moment a name tag
 * with \u00a7k came into view (BUG-197, BUG-199). It is built while joining, behind the loading screen.
 */
public final class ObfuscatedWarmup {

	private static final String TEXT = "\u00a7kv";

	private ObfuscatedWarmup() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(ObfuscatedWarmup::run));
	}

	private static void run() {
		try {
			//? if >=26.1 {
			/*Minecraft.getInstance().font.prepareText(TEXT, 0, 0, 0xFFFFFFFF, false, 0);
			*///?} else if >=1.21.10 {
			MinecraftClient.getInstance().textRenderer.prepare(TEXT, 0, 0, 0xFFFFFFFF, false, 0);
			//?} else {
			/*try (var memory = new net.minecraft.client.util.BufferAllocator(1536)) {
				MinecraftClient.getInstance().textRenderer.draw(TEXT, 0, 0, 0xFFFFFFFF, false, new org.joml.Matrix4f(),
						net.minecraft.client.render.VertexConsumerProvider.immediate(memory),
						net.minecraft.client.font.TextRenderer.TextLayerType.NORMAL, 0, 0xF000F0);
			}
			*///?}
		} catch (RuntimeException e) {
			net.veloclient.velo.VeloClient.LOGGER.debug("Obfuscated text not prepared", e);
		}
	}
}
