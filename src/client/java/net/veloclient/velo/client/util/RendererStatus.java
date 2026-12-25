package net.veloclient.velo.client.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

/**
 * Which graphics API this game really draws with, and why if it is not Vulkan. {@link #current()} is what performance
 * telemetry reads. Plain Java: it is set before Minecraft is loaded.
 */
public final class RendererStatus {

	/**
	 * @param api "vulkan" or "opengl"
	 * @param reason empty on Vulkan, otherwise a short code: {@code chosen} (the player's own choice), {@code mod:<id>},
	 * {@code gpu} (integrated, software or unlisted graphics), {@code driver} (no usable Vulkan), {@code failed} (an
	 * earlier start or session crashed), {@code fallback} (the game tried Vulkan and fell back), {@code macos},
	 * {@code property} (turned off on the command line), {@code error}, {@code unsupported} (no Vulkan for this version),
	 * or empty when nothing decided it
	 */
	public record Status(String api, String reason) {
	}

	private static volatile Status current = new Status("opengl", "unsupported");

	private RendererStatus() {
	}

	public static Status current() {
		return current;
	}

	public static void vulkan() {
		set(new Status("vulkan", ""), "vulkan");
	}

	/** Logs why this start uses OpenGL, and leaves it where the launcher can show it. */
	public static void openGl(String reason, String detail) {
		LoggerFactory.getLogger("velo-vulkan").warn("Using OpenGL, not Vulkan: {}", detail);
		set(new Status("opengl", reason), "opengl: " + detail);
	}

	private static void set(Status status, String line) {
		current = status;
		try {
			Files.writeString(FabricLoader.getInstance().getGameDir().resolve(RendererChoice.STATUS_FILE), line, StandardCharsets.UTF_8);
		} catch (IOException ignored) {
			// only the launcher's display depends on it
		}
	}
}
