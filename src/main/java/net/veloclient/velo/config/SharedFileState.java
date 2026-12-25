package net.veloclient.velo.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * What this process last knew of each shared file (the Locker files the launcher writes too), by content - not by
 * modified time alone: two writes in the same clock tick with the same size (one-second mtimes on some file systems,
 * "phoenix" -> "dragon_" style ids) looked unchanged and the second one was never picked up.
 *
 * <p>{@link #changed} answers "did someone else change this since I last read or wrote it?". Our own writes are
 * recorded with {@link #noteWritten}, so they never come back as a change. A file that doesn't parse yet (half-written
 * by an older launcher that still writes in place) is not recorded: the next check reads it again.
 */
public final class SharedFileState {

	/** A file whose mtime is this recent is always read again (coarse clocks); older ones only when mtime/size moved. */
	static final long RECENT_MILLIS = 3_000;

	private record Known(long modified, long size, int hash, boolean exists) {
	}

	private final Map<Path, Known> known = new HashMap<>();
	private final Predicate<byte[]> complete;

	/** {@code complete}: whether the bytes are a whole file (e.g. a JSON object). A missing file is a state of its own. */
	public SharedFileState(Predicate<byte[]> complete) {
		this.complete = complete;
	}

	/** Forgets everything (another account's files now): the next {@link #changed} of each file is a baseline. */
	public synchronized void clear() {
		known.clear();
	}

	public synchronized boolean knows(Path file) {
		return known.containsKey(file);
	}

	/** Remembers what we just wrote, so the watcher doesn't take our own write for someone else's. */
	public synchronized void noteWritten(Path file, byte[] bytes) {
		long modified = 0;
		long size = bytes.length;
		try {
			modified = Files.getLastModifiedTime(file).toMillis();
			size = Files.size(file);
		} catch (IOException ignored) {
			// recorded by content alone; the next check reads it once
		}
		known.put(file, new Known(modified, size, Arrays.hashCode(bytes), true));
	}

	/** Takes the file as it is now as known, without reporting a change (the first look after start or account switch). */
	public synchronized void baseline(Path file) {
		Read now = read(file);
		if (now != null) {
			known.put(file, now.known);
		}
	}

	/**
	 * True when the file's content differs from what this process last read or wrote. False while it's half-written
	 * (it stays unrecorded, so the next call looks again) or when only its mtime moved.
	 */
	public synchronized boolean changed(Path file) {
		Known before = known.get(file);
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
			if (!recent && exists == before.exists && modified == before.modified && size == before.size) {
				return false;
			}
		}
		Read now = read(file);
		if (now == null) {
			return false;
		}
		known.put(file, now.known);
		return before == null ? now.known.exists : before.hash != now.known.hash || before.exists != now.known.exists;
	}

	private record Read(Known known) {
	}

	private Read read(Path file) {
		try {
			long modified = Files.getLastModifiedTime(file).toMillis();
			byte[] bytes = Files.readAllBytes(file);
			if (!complete.test(bytes)) {
				// cut off by an in-place writer that is still writing (for JSON an empty file too: a real state is "{}")
				return null;
			}
			return new Read(new Known(modified, bytes.length, Arrays.hashCode(bytes), true));
		} catch (NoSuchFileException e) {
			return new Read(new Known(0, 0, 0, false));
		} catch (IOException e) {
			return null;
		}
	}
}
