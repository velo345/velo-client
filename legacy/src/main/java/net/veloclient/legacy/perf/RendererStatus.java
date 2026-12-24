package net.veloclient.legacy.perf;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.legacy.VeloLegacy;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Tells the launcher what this start really drew with. On Vulkan, 1.8.9's OpenGL runs on Zink (OpenGL over Vulkan);
 * the launcher writes "vulkan-starting" into the file first, so a start that never gets this far makes the next one
 * use plain OpenGL.
 */
public final class RendererStatus {

	private static int ticks;

	private RendererStatus() {
	}

	public static void tick() {
		// a few seconds of running: a driver that dies on the first frames leaves "vulkan-starting" behind
		if (ticks > 100 || ++ticks != 100) {
			return;
		}
		String renderer = String.valueOf(GL11.glGetString(GL11.GL_RENDERER));
		boolean vulkan = renderer.startsWith("zink");
		VeloLegacy.LOGGER.info("Renderer: {}", renderer);
		try {
			Files.writeString(FabricLoader.getInstance().getGameDir().resolve("velo-renderer-status.txt"),
					(vulkan ? "vulkan: " : "opengl: ") + renderer, StandardCharsets.UTF_8);
		} catch (IOException ignored) {
			// read-only game folder: the launcher just knows nothing
		}
	}
}
