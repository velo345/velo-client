package net.veloclient.velo.client.util;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.config.ConfigManager;

/**
 * Where F2 screenshots go. Default: the normal Minecraft folder's {@code screenshots/} (Linux {@code ~/.minecraft},
 * Windows {@code %APPDATA%\.minecraft}, macOS {@code ~/Library/Application Support/minecraft}) - the folder most players
 * know. The other choice keeps them in the Velo instance's own {@code screenshots/}. When the Minecraft folder can't be
 * created or written, the instance folder is used.
 * <p>
 * The choice is shared with the launcher through {@code ~/.velo-client/config/screenshots.json}
 * ({@code {"folder": "minecraft" | "instance"}}). Only vanilla's F2 path is moved (ScreenshotFolderMixin); named shots
 * from Velo's own tools stay in the instance folder.
 */
public final class ScreenshotFolder {

	public static final String MINECRAFT = "minecraft";
	public static final String INSTANCE = "instance";

	private record Data(String folder) {
	}

	private ScreenshotFolder() {
	}

	private static volatile Data cached;
	private static volatile long cachedAt;
	/** The Minecraft folder's screenshots/ was checked writable at this time (0 = not yet / failed). */
	private static volatile long writableCheckedAt;
	private static volatile boolean writable;

	private static Data data() {
		long now = System.currentTimeMillis();
		Data d = cached;
		if (d == null || now - cachedAt > 2000) {
			d = ConfigManager.load("screenshots", Data.class, new Data(MINECRAFT));
			if (d == null || d.folder() == null) {
				d = new Data(MINECRAFT);
			}
			cached = d;
			cachedAt = now;
		}
		return d;
	}

	/** True = the Minecraft folder (default), false = the Velo instance. */
	public static boolean useMinecraftFolder() {
		return !INSTANCE.equals(data().folder());
	}

	public static void setUseMinecraftFolder(boolean minecraft) {
		Data d = new Data(minecraft ? MINECRAFT : INSTANCE);
		ConfigManager.save("screenshots", d);
		cached = d;
		cachedAt = System.currentTimeMillis();
		writableCheckedAt = 0;
	}

	/** The standard Minecraft folder of this OS (may not exist). */
	public static Path minecraftDir() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String home = System.getProperty("user.home");
		if (os.contains("win")) {
			String appData = System.getenv("APPDATA");
			return (appData != null && !appData.isBlank() ? Path.of(appData) : Path.of(home, "AppData", "Roaming")).resolve(".minecraft");
		}
		if (os.contains("mac") || os.contains("darwin")) {
			return Path.of(home, "Library", "Application Support", "minecraft");
		}
		return Path.of(home, ".minecraft");
	}

	/** The game (instance) folder's own screenshots/. */
	public static Path instanceDir() {
		return FabricLoader.getInstance().getGameDir().resolve("screenshots").toAbsolutePath().normalize();
	}

	/** The folder F2 saves into right now (created if needed; the instance folder when the Minecraft one can't be written). */
	public static Path dir() {
		if (!useMinecraftFolder()) {
			return instanceDir();
		}
		Path target = minecraftDir().resolve("screenshots").toAbsolutePath().normalize();
		long now = System.currentTimeMillis();
		if (writableCheckedAt == 0 || now - writableCheckedAt > 30_000) {
			boolean ok;
			try {
				Files.createDirectories(target);
				ok = Files.isDirectory(target) && Files.isWritable(target);
			} catch (Exception e) {
				ok = false;
			}
			writable = ok;
			writableCheckedAt = now;
		}
		return writable ? target : instanceDir();
	}

	/**
	 * For vanilla's F2 save, which appends "screenshots" to the folder it's given: the parent of {@link #dir()}, or
	 * {@code gameDir} unchanged when the instance folder is the target.
	 */
	public static File gameDirFor(File gameDir) {
		try {
			Path target = dir();
			if (target.equals(instanceDir())) {
				return gameDir;
			}
			return target.getParent().toFile();
		} catch (Throwable t) {
			return gameDir;
		}
	}

	/** Every folder screenshots are shown from: the current one first, then the instance folder (older shots). */
	public static List<Path> listFolders() {
		List<Path> out = new ArrayList<>();
		out.add(dir());
		Path instance = instanceDir();
		if (!out.contains(instance)) {
			out.add(instance);
		}
		return out;
	}
}
