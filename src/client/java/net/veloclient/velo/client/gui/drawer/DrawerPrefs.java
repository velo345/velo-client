package net.veloclient.velo.client.gui.drawer;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.veloclient.velo.config.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What R-Shift opens (Settings > Controls): the last size you used (default), always the panel, or always the full menu.
 * Saved in {@code drawer.json}.
 */
public final class DrawerPrefs {

	public static final String LAST = "Last used";
	public static final String PANEL = "Panel";
	public static final String FULL = "Full menu";

	/** The sidebar folded to its icons (the header's minimize button). */
	private static boolean collapsed;
	private static String mode;
	private static boolean lastFull;
	private static boolean toured;
	/** Menu size (Settings > Controls): 1 = the designed size, up to 1.4 for players who find it too small. */
	private static float size = 1f;
	/** Module tile size in the full menu: 0 small, 1 medium (default), 2 large. */
	private static int tiles = 1;
	private static final String[] TILE_NAMES = {"Small", "Medium", "Large"};

	private DrawerPrefs() {
	}

	private static Path file() {
		return VeloPaths.config().resolve("drawer.json");
	}

	private static void load() {
		if (mode != null) {
			return;
		}
		mode = LAST;
		// new players (no drawer.json yet): the big full menu first - it's what people expect from a client menu (owner,
		// 2026-11-29); "Last used" then remembers whatever they switch to
		lastFull = true;
		try {
			if (Files.exists(file())) {
				JsonObject o = new Gson().fromJson(Files.readString(file(), StandardCharsets.UTF_8), JsonObject.class);
				if (o != null && o.has("mode")) {
					String m = o.get("mode").getAsString();
					mode = m.equals(PANEL) || m.equals(FULL) ? m : LAST;
				}
				lastFull = o != null && o.has("lastFull") && o.get("lastFull").getAsBoolean();
				toured = o != null && o.has("toured") && o.get("toured").getAsBoolean();
				collapsed = o != null && o.has("collapsed") && o.get("collapsed").getAsBoolean();
				size = o != null && o.has("size") ? Math.max(1f, Math.min(1.4f, o.get("size").getAsFloat())) : 1f;
				tiles = o != null && o.has("tiles") ? Math.max(0, Math.min(2, o.get("tiles").getAsInt())) : 1;
			}
		} catch (Exception ignored) {
			// unreadable: defaults
		}
	}

	private static void save() {
		try {
			JsonObject o = new JsonObject();
			o.addProperty("mode", mode);
			o.addProperty("lastFull", lastFull);
			o.addProperty("toured", toured);
			o.addProperty("collapsed", collapsed);
			o.addProperty("size", size);
			o.addProperty("tiles", tiles);
			Files.createDirectories(file().getParent());
			Files.writeString(file(), o.toString(), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
			// not saved this time
		}
	}

	public static String mode() {
		load();
		return mode;
	}

	/** Settings row: Last used > Panel > Full menu > ... */
	public static void cycleMode() {
		load();
		mode = mode.equals(LAST) ? PANEL : mode.equals(PANEL) ? FULL : LAST;
		save();
	}

	/** Whether R-Shift opens the full menu. */
	public static boolean startFull() {
		load();
		return mode.equals(FULL) || (mode.equals(LAST) && lastFull);
	}

	/** Whether the short R-Shift tour has been shown (or skipped). */
	public static boolean toured() {
		load();
		return toured;
	}

	/** Settings > Controls "Menu tour": false shows it again the next time the menu opens. */
	public static void setToured(boolean value) {
		load();
		if (toured != value) {
			toured = value;
			save();
		}
	}

	/** How big the R-Shift menu is drawn: 1 (the designed size) to 1.4. */
	public static float size() {
		load();
		return size;
	}

	public static void setSize(float value) {
		load();
		float v = Math.max(1f, Math.min(1.4f, value));
		if (v != size) {
			size = v;
			save();
		}
	}

	public static int tiles() {
		load();
		return tiles;
	}

	public static String tilesName() {
		return TILE_NAMES[tiles()];
	}

	/** Settings row: Small > Medium > Large. */
	public static void cycleTiles() {
		load();
		tiles = (tiles + 1) % TILE_NAMES.length;
		save();
	}

	public static boolean collapsed() {
		load();
		return collapsed;
	}

	public static void toggleCollapsed() {
		load();
		collapsed = !collapsed;
		save();
	}

	/** The size the menu was left in (for "Last used"). */
	public static void rememberFull(boolean full) {
		load();
		if (lastFull != full) {
			lastFull = full;
			save();
		}
	}
}
