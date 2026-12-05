package net.veloclient.legacy.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The menu's own memory on 1.8.9 (.velo-client/legacy-menu.json): pinned modules and whether R-Shift opens the full menu. */
final class MenuPrefs {

	private static List<String> pinned;
	private static boolean full;

	private MenuPrefs() {
	}

	private static Path file() {
		return VeloPaths.root().resolve("legacy-menu.json");
	}

	private static void load() {
		if (pinned != null) {
			return;
		}
		pinned = new ArrayList<>();
		JsonObject o = Json.read(file());
		if (o == null) {
			// first start: the PvP essentials at hand
			pinned.add("keystrokes");
			pinned.add("toggle-sprint");
			pinned.add("custom-crosshair");
			return;
		}
		if (o.has("pinned") && o.get("pinned").isJsonArray()) {
			for (JsonElement e : o.getAsJsonArray("pinned")) {
				pinned.add(e.getAsString());
			}
		}
		full = Json.bool(o, "full");
	}

	static List<String> pinned() {
		load();
		return pinned;
	}

	static boolean isPinned(String id) {
		return pinned().contains(id);
	}

	static void setPinned(String id, boolean on) {
		load();
		pinned.remove(id);
		if (on) {
			pinned.add(id);
		}
		save();
	}

	static boolean full() {
		load();
		return full;
	}

	static void setFull(boolean on) {
		load();
		full = on;
		save();
	}

	private static void save() {
		JsonObject o = new JsonObject();
		JsonArray a = new JsonArray();
		for (String id : pinned) {
			a.add(new com.google.gson.JsonPrimitive(id));
		}
		o.add("pinned", a);
		o.addProperty("full", full);
		try {
			Files.createDirectories(file().getParent());
			Files.write(file(), o.toString().getBytes(StandardCharsets.UTF_8));
		} catch (Exception ignored) {
			// not worth bothering the player
		}
	}
}
