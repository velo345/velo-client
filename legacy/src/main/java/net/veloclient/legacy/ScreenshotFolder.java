package net.veloclient.legacy;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Where F2 screenshots go on 1.8.9 - the same choice as the modern client (config/screenshots.json, shared with the
 * launcher): the normal Minecraft folder's screenshots/ by default, or "instance" for the game folder's own. Falls back
 * to the game folder when the Minecraft folder can't be written.
 */
public final class ScreenshotFolder {

	private ScreenshotFolder() {
	}

	public static Path minecraftDir() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String home = System.getProperty("user.home");
		if (os.contains("win")) {
			String appData = System.getenv("APPDATA");
			return (appData != null && !appData.isEmpty() ? Path.of(appData) : Path.of(home, "AppData", "Roaming")).resolve(".minecraft");
		}
		if (os.contains("mac") || os.contains("darwin")) {
			return Path.of(home, "Library", "Application Support", "minecraft");
		}
		return Path.of(home, ".minecraft");
	}

	/** The folder to hand vanilla's F2 save (it appends "screenshots" itself). */
	public static File gameDirFor(File gameDir) {
		try {
			if ("instance".equals(Json.string(Json.read(VeloPaths.config().resolve("screenshots.json")), "folder"))) {
				return gameDir;
			}
			Path mc = minecraftDir().toAbsolutePath().normalize();
			if (mc.equals(gameDir.toPath().toAbsolutePath().normalize())) {
				return gameDir;
			}
			Path shots = mc.resolve("screenshots");
			Files.createDirectories(shots);
			return Files.isWritable(shots) ? mc.toFile() : gameDir;
		} catch (Throwable t) {
			return gameDir;
		}
	}
}
