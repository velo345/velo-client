package net.veloclient.velo.config;

import com.google.gson.Gson;

import java.nio.file.Files;
import java.nio.file.Path;

/** Offline bench stub of the real ConfigManager: reads/writes {id}.json under VeloPaths.config() (default: no folder). */
public final class ConfigManager {
	private static final Gson GSON = new Gson();

	public static <T> T load(String id, Class<T> type, T defaultValue) {
		Path file = VeloPaths.config().resolve(id + ".json");
		try {
			if (Files.exists(file)) {
				T v = GSON.fromJson(Files.readString(file), type);
				return v != null ? v : defaultValue;
			}
		} catch (Exception e) {
			// like the real one: unreadable = default
		}
		return defaultValue;
	}

	public static <T> void save(String id, T value) {
		try {
			Path dir = VeloPaths.config();
			if (Files.isDirectory(dir)) {
				Files.writeString(dir.resolve(id + ".json"), GSON.toJson(value));
			}
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}
}
