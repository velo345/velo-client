package net.veloclient.legacy.lobby;

import com.google.gson.JsonObject;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** The title screen place's style: off (the normal panorama), clear, dusk or misty. */
public final class LobbyPrefs {

	public static final String[] STYLES = {"off", "clear", "dusk", "misty"};
	private static String style;

	private LobbyPrefs() {
	}

	private static Path file() {
		return VeloPaths.root().resolve("lobby").resolve("legacy-choice.json");
	}

	public static String style() {
		if (style == null) {
			String s = Json.string(Json.read(file()), "style");
			style = "clear";
			for (String known : STYLES) {
				if (known.equals(s)) {
					style = s;
				}
			}
		}
		return style;
	}

	public static void next() {
		String now = style();
		int i = 0;
		while (i < STYLES.length && !STYLES[i].equals(now)) {
			i++;
		}
		style = STYLES[(i + 1) % STYLES.length];
		try {
			Files.createDirectories(file().getParent());
			JsonObject o = new JsonObject();
			o.addProperty("style", style);
			Files.write(file(), o.toString().getBytes(StandardCharsets.UTF_8));
		} catch (Exception ignored) {
		}
	}

	public static String label() {
		String s = style();
		return "Place: " + Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
