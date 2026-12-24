package net.veloclient.velo.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads/saves one human-editable JSON file per module under
 * {@code ~/.velo-client/config/<module-id>.json} (design spec section 8).
 * Kept intentionally dumb: each module owns a small settings record and is
 * responsible for sane defaults if no file exists yet.
 */
public final class ConfigManager {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private ConfigManager() {
	}

	/** What an account wears - kept per Minecraft account ({@link VeloPaths#accountConfig}). */
	private static final java.util.Set<String> PER_ACCOUNT = java.util.Set.of("cosmetics-cape", "cosmetics-wings", "cosmetics-wear",
			"cosmetics-killfx", "cosmetics-aura", "cosmetics-emotes", "cosmetics-shield");

	private static Path fileFor(String moduleId) {
		return PER_ACCOUNT.contains(moduleId) ? VeloPaths.accountConfig(moduleId + ".json") : VeloPaths.config().resolve(moduleId + ".json");
	}

	/** Returns {@code defaultValue} if no config file exists yet or it fails to parse. */
	public static <T> T load(String moduleId, Class<T> type, T defaultValue) {
		if (SAVED_LATER.contains(moduleId)) {
			flushPending(); // a save still on its way must land before the file is read
		}
		Path file = fileFor(moduleId);
		if (!Files.exists(file)) {
			return defaultValue;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			T parsed = GSON.fromJson(reader, type);
			return parsed != null ? parsed : defaultValue;
		} catch (IOException | com.google.gson.JsonSyntaxException e) {
			return defaultValue;
		}
	}

	public static <T> void save(String moduleId, T value) {
		VeloPaths.ensureDirectories();
		Path file = fileFor(moduleId);
		byte[] bytes = GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
		try {
			// in one rename: the launcher's Locker reads these files while the game runs (and the game reads its writes)
			AtomicFiles.write(file, bytes);
		} catch (IOException e) {
			throw new RuntimeException("Failed to save config for module " + moduleId, e);
		}
		if (PER_ACCOUNT.contains(moduleId)) {
			SHARED_FILES.noteWritten(file, bytes);
		}
	}

	private static final java.util.Map<String, Object> PENDING = new java.util.concurrent.ConcurrentHashMap<>();
	private static final java.util.Set<String> SAVED_LATER = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "velo-config-save");
		t.setDaemon(true);
		return t;
	});

	static {
		// the writer is a daemon thread: whatever is still waiting when the JVM ends is written first
		Runtime.getRuntime().addShutdownHook(new Thread(ConfigManager::flushPending, "velo-config-flush"));
	}

	/**
	 * {@link #save} on a background thread, for periodic saves made from the render thread. {@code value} must be a
	 * snapshot nobody changes afterwards; of several waiting saves of one file only the newest is written.
	 */
	public static void saveLater(String moduleId, Object value) {
		SAVED_LATER.add(moduleId);
		PENDING.put(moduleId, value);
		WRITER.execute(ConfigManager::flushPending);
	}

	private static synchronized void flushPending() {
		for (String moduleId : PENDING.keySet()) {
			Object value = PENDING.remove(moduleId);
			if (value == null) {
				continue;
			}
			try {
				save(moduleId, value);
			} catch (RuntimeException e) {
				org.slf4j.LoggerFactory.getLogger("velo-client").warn("Couldn't save the config of {}", moduleId, e);
			}
		}
	}

	/** The Locker files as this game last read or wrote them - see {@code LockerFileSync}. */
	public static final SharedFileState SHARED_FILES = new SharedFileState(ConfigManager::isJson);

	/** A whole JSON object (not one cut off mid-write, not an empty file a writer just truncated). */
	public static boolean isJson(byte[] bytes) {
		try {
			return bytes.length > 0 && com.google.gson.JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).isJsonObject();
		} catch (RuntimeException e) {
			return false;
		}
	}
}
