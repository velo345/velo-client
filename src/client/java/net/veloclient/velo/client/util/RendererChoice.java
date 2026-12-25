package net.veloclient.velo.client.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import net.fabricmc.loader.api.FabricLoader;

/**
 * The player's choice between Velo's own Vulkan renderer (builds that carry it) and OpenGL. One file in the game folder,
 * shared with the launcher: no file means automatic (Vulkan wherever it can run), "opengl" is never overridden. Read
 * before Minecraft is loaded, so nothing here may touch the game.
 */
public final class RendererChoice {

	public static final String FILE = "velo-renderer.txt";
	/** What the last start really used, written by the game for the launcher. */
	public static final String STATUS_FILE = "velo-renderer-status.txt";

	private RendererChoice() {
	}

	/** Whether this build carries Velo's Vulkan renderer. */
	public static boolean available() {
		return FabricLoader.getInstance().getModContainer("velo-client")
				.map(mod -> mod.findPath("velo-vulkan.mixins.json").isPresent()).orElse(false);
	}

	public static boolean openGlChosen() {
		try {
			return Files.readString(path(FILE), StandardCharsets.UTF_8).strip().equalsIgnoreCase("opengl");
		} catch (IOException e) {
			return false;
		}
	}

	/** Takes effect with the next start. Picking Vulkan again also forgets earlier failures. */
	public static void choose(boolean openGl) {
		try {
			Files.writeString(path(FILE), openGl ? "opengl" : "vulkan", StandardCharsets.UTF_8);
			if (!openGl) {
				Files.deleteIfExists(FabricLoader.getInstance().getConfigDir().resolve("velo-vulkan-state.properties"));
			}
		} catch (IOException ignored) {
			// read-only game folder: the choice stays what it was
		}
	}

	private static Path path(String name) {
		return FabricLoader.getInstance().getGameDir().resolve(name);
	}
}
