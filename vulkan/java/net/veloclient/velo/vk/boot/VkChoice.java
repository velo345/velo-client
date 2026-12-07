package net.veloclient.velo.vk.boot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.client.util.RendererChoice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Velo's Vulkan renderer is the default. This is the half of the decision that needs no graphics library, taken before
 * any class of the game is loaded, so a start that stays on OpenGL gets none of the renderer's mixins. The graphics card
 * is asked later, when the window is made.
 */
public final class VkChoice {

	private static final Logger LOGGER = LoggerFactory.getLogger("velo-vulkan");

	private static boolean decided;
	private static boolean wanted;
	private static VkState state;

	private VkChoice() {
	}

	public static synchronized boolean wanted() {
		if (!decided) {
			decided = true;
			String why;
			try {
				why = why();
			} catch (Throwable t) {
				LOGGER.warn("Vulkan check failed", t);
				why = t.toString();
			}
			wanted = why == null;
			if (!wanted) {
				openGl(why);
			}
		}
		return wanted;
	}

	public static synchronized VkState state() {
		if (state == null) {
			String build = FabricLoader.getInstance().getModContainer("velo-client")
					.map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("?");
			state = new VkState(FabricLoader.getInstance().getConfigDir().resolve(VkState.FILE), build, ProcessHandle.current().pid(),
					pid -> ProcessHandle.of(pid).map(p -> p.isAlive() && p.info().command().map(c -> c.contains("java")).orElse(true)).orElse(false));
		}
		return state;
	}

	/** Logs why this start uses OpenGL, and leaves it where the launcher can show it. */
	public static void openGl(String why) {
		LOGGER.warn("Using OpenGL, not Velo's Vulkan renderer: {}", why);
		status("opengl: " + why);
	}

	public static void status(String value) {
		try {
			Files.writeString(FabricLoader.getInstance().getGameDir().resolve(RendererChoice.STATUS_FILE), value, StandardCharsets.UTF_8);
		} catch (IOException ignored) {
		}
	}

	private static String why() {
		if ("false".equalsIgnoreCase(System.getProperty("velo.vulkan"))) {
			return "turned off with -Dvelo.vulkan=false";
		}
		if (RendererChoice.openGlChosen()) {
			return "OpenGL is chosen under Graphics API";
		}
		if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
			return "not on macOS";
		}
		Path config = FabricLoader.getInstance().getConfigDir();
		String mods = VkModScan.reason(config.resolve("velo-vulkan-mods.properties"));
		if (mods != null) {
			return mods;
		}
		if (Boolean.getBoolean("velo.vulkan.ignoreMarker")) {
			return null;
		}
		return state().begin();
	}
}
