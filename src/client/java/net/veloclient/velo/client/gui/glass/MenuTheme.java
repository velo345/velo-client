package net.veloclient.velo.client.gui.glass;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.veloclient.velo.config.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Which look Velo's menus wear (2026-12-03): {@code glass} (frosted glass over the blurred game, the default) or
 * {@code classic} (the R-Shift look from before the glass redesign: solid warm-black panels, red accent, no blur). Same
 * layout either way. Saved in {@code menu-theme.json}, which the launcher writes too (first-start setup, or asked once
 * after the update): {@code {"theme": "classic", "chosen": true}}. No file = glass.
 */
public final class MenuTheme {

	public static final String GLASS = "glass";
	public static final String CLASSIC = "classic";

	private static boolean loaded;
	private static boolean classic;
	private static boolean chosen;
	private static long checkedAt;
	private static long fileTime = -1;

	/** Tours only: a look for this run that is never written (the tour shares the player's real config folder). */
	private static String override;

	private MenuTheme() {
	}

	private static Path file() {
		return VeloPaths.config().resolve("menu-theme.json");
	}

	private static void load() {
		if (loaded) {
			// asked many times a frame: the file is looked at twice a second at most (the launcher may change it meanwhile)
			long now = System.currentTimeMillis();
			if (now - checkedAt < 500) {
				return;
			}
			checkedAt = now;
			if (net.veloclient.velo.client.util.FileStamps.stamp(file()) == fileTime) {
				return;
			}
		}
		loaded = true;
		checkedAt = System.currentTimeMillis();
		fileTime = net.veloclient.velo.client.util.FileStamps.stamp(file());
		boolean c = false;
		boolean ch = false;
		try {
			if (Files.exists(file())) {
				JsonObject o = new Gson().fromJson(Files.readString(file(), StandardCharsets.UTF_8), JsonObject.class);
				if (o != null) {
					c = o.has("theme") && CLASSIC.equalsIgnoreCase(o.get("theme").getAsString().trim());
					ch = o.has("chosen") && o.get("chosen").getAsBoolean();
				}
			}
		} catch (Exception ignored) {
			// unreadable: glass
		}
		classic = c;
		chosen = ch;
	}

	/** True in the Classic look (solid panels, no blur). */
	public static boolean classic() {
		if (override != null) {
			return CLASSIC.equals(override);
		}
		load();
		return classic;
	}

	public static String name() {
		return classic() ? "Classic" : "Glass";
	}

	public static void set(boolean toClassic) {
		if (override != null) {
			override = toClassic ? CLASSIC : GLASS;
			return;
		}
		load();
		classic = toClassic;
		chosen = true;
		try {
			JsonObject o = new JsonObject();
			o.addProperty("theme", toClassic ? CLASSIC : GLASS);
			o.addProperty("chosen", true);
			Files.createDirectories(file().getParent());
			Path tmp = file().resolveSibling("menu-theme.json.tmp");
			Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
			Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			fileTime = net.veloclient.velo.client.util.FileStamps.stamp(file());
		} catch (Exception ignored) {
			// not saved this time
		}
	}

	/** Dev tours: {@code "classic"} / {@code "glass"} for this run only, null to follow the file again. */
	public static void tourOverride(String look) {
		override = look;
	}
}
