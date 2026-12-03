package net.veloclient.launcher.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The Locker files the launcher shares with a running game ({@code config/accounts/<uuid>/cosmetics-*.json},
 * {@code name-style.json}, {@code loadout-active.txt}, {@code pets.json}) - the game's twin is
 * {@code net.veloclient.velo.config.AtomicFiles} + {@code SharedFileState}.
 *
 * <ul>
 * <li>{@link #write}: in one rename (a temp named with this process's pid), so the game never reads half a file - it
 * took an empty one as "nothing equipped".</li>
 * <li>{@link #readObject}: a file the game is writing in place (game versions before this one) is read again for a
 * moment instead of being taken as {} - the launcher's next equip then wrote {} plus its one change, wiping the
 * game's per-item settings.</li>
 * <li>{@link #changed}: the Locker watch asks whether someone else changed a file, by content. It used to ignore every
 * change that arrived while the launcher window had focus (assumed to be its own) and lost the game's equips for
 * good when you clicked back into the launcher within a second.</li>
 * </ul>
 */
public final class LockerFiles {

	private static final long PID = ProcessHandle.current().pid();
	/** A file whose mtime is this recent is always read again (coarse clocks); older ones only when mtime/size moved. */
	private static final long RECENT_MILLIS = 3_000;

	private record Known(long modified, long size, int hash, boolean exists) {
	}

	private static final Map<Path, Known> KNOWN = new HashMap<>();

	private LockerFiles() {
	}

	// ---- writing ----

	public static void write(Path target, String text) throws IOException {
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		Path dir = target.toAbsolutePath().getParent();
		Files.createDirectories(dir);
		Path temp = dir.resolve("." + target.getFileName() + "." + PID + "." + System.nanoTime() + ".tmp");
		try {
			Files.write(temp, bytes);
			for (int attempt = 0; ; attempt++) {
				try {
					try {
						Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
					} catch (AtomicMoveNotSupportedException e) {
						Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
					}
					break;
				} catch (AccessDeniedException e) {
					// Windows: the game has it open this very moment - retry, then write in place rather than lose it
					if (attempt >= 8) {
						Files.write(target, bytes);
						break;
					}
					pause(attempt);
				} catch (FileSystemException e) {
					if (attempt >= 8) {
						throw e;
					}
					pause(attempt);
				}
			}
		} finally {
			Files.deleteIfExists(temp);
		}
		noteWritten(target, bytes);
	}

	private static void pause(int attempt) {
		try {
			Thread.sleep(10L + attempt * 10L);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	// ---- equipped means visible ----

	/**
	 * Something of {@code slot} (cape, wings, aura, killfx, pets, emotes; null = nothing) was equipped here: the game
	 * switches that module (and its "Show Mine") on - now if it runs, else at its next start - so "equipped" always
	 * means "visible". The launcher can't flip the game's modules itself; {@code locker-show.json} holds {slot: when},
	 * the game remembers what it already applied (its {@code LockerVisibility}).
	 */
	public static void requestShow(String slot) {
		if (slot == null) {
			return;
		}
		Path file = VeloPaths.accountConfig("locker-show.json");
		synchronized (LockerFiles.class) {
			JsonObject o = readObject(file);
			o.addProperty(slot, System.currentTimeMillis());
			try {
				write(file, o.toString());
			} catch (IOException ignored) {
				// read-only config: the equip itself still goes through
			}
		}
	}

	// ---- reading ----

	/** A file that stayed broken through the retries (path -> modified^size): read as {} at once until it changes. */
	private static final Map<Path, Long> BROKEN = new java.util.concurrent.ConcurrentHashMap<>();

	/** The file's JSON object; {} when it's missing or stays broken. Waits up to ~200 ms for a half-written one. */
	public static JsonObject readObject(Path file) {
		long stamp = 0;
		for (int attempt = 0; attempt < 6; attempt++) {
			try {
				if (!Files.exists(file)) {
					return new JsonObject();
				}
				stamp = Files.getLastModifiedTime(file).toMillis() ^ Files.size(file) << 40;
				Long broken = BROKEN.get(file);
				if (broken != null && broken == stamp) {
					return new JsonObject();
				}
				String text = Files.readString(file, StandardCharsets.UTF_8);
				if (!text.isBlank()) {
					var parsed = JsonParser.parseString(text);
					if (parsed.isJsonObject()) {
						BROKEN.remove(file);
						return parsed.getAsJsonObject();
					}
				}
			} catch (IOException | RuntimeException ignored) {
				// cut off mid-write: look again in a moment
			}
			pause(attempt);
		}
		BROKEN.put(file, stamp);
		return new JsonObject();
	}

	/** A whole JSON object (not cut off mid-write, not just truncated); any other file is whole by definition. */
	static boolean complete(Path file, byte[] bytes) {
		if (!file.getFileName().toString().endsWith(".json")) {
			return true;
		}
		try {
			return bytes.length > 0 && JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).isJsonObject();
		} catch (RuntimeException e) {
			return false;
		}
	}

	// ---- who changed it ----

	private static synchronized void noteWritten(Path file, byte[] bytes) {
		long modified = 0;
		long size = bytes.length;
		try {
			modified = Files.getLastModifiedTime(file).toMillis();
			size = Files.size(file);
		} catch (IOException ignored) {
			// by content alone then
		}
		KNOWN.put(file, new Known(modified, size, Arrays.hashCode(bytes), true));
	}

	/** Takes the file as it is now as seen (first look, or another account's files now). */
	public static synchronized void baseline(Path file) {
		Known now = read(file);
		if (now != null) {
			KNOWN.put(file, now);
		}
	}

	/** True when the file's content differs from what the launcher last read here or wrote itself. */
	public static synchronized boolean changed(Path file) {
		Known before = KNOWN.get(file);
		if (before != null) {
			long modified;
			long size;
			boolean exists;
			try {
				modified = Files.getLastModifiedTime(file).toMillis();
				size = Files.size(file);
				exists = true;
			} catch (NoSuchFileException e) {
				modified = 0;
				size = 0;
				exists = false;
			} catch (IOException e) {
				return false;
			}
			boolean recent = exists && Math.abs(System.currentTimeMillis() - modified) < RECENT_MILLIS;
			if (!recent && exists == before.exists() && modified == before.modified() && size == before.size()) {
				return false;
			}
		}
		Known now = read(file);
		if (now == null) {
			return false;
		}
		KNOWN.put(file, now);
		return before == null ? now.exists() : before.hash() != now.hash() || before.exists() != now.exists();
	}

	private static Known read(Path file) {
		try {
			long modified = Files.getLastModifiedTime(file).toMillis();
			byte[] bytes = Files.readAllBytes(file);
			if (!complete(file, bytes)) {
				return null;
			}
			return new Known(modified, bytes.length, Arrays.hashCode(bytes), true);
		} catch (NoSuchFileException e) {
			return new Known(0, 0, 0, false);
		} catch (IOException e) {
			return null;
		}
	}
}
