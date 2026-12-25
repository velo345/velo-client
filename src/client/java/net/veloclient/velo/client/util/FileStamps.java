package net.veloclient.velo.client.util;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Did this file change?" for settings the launcher may rewrite while the game runs. {@code Files.exists} and
 * {@code Files.getLastModifiedTime} throw (and on Windows catch) an exception for a file that isn't there - a player's
 * recording had 30 of them a second on the render thread (2026-11-30). {@link java.io.File#lastModified} just says 0.
 *
 * <p>The files are looked at twice a second on a thread of their own: with a busy disk even one stat call took 20-60 ms,
 * and the frame waited for it (BUG-177 to BUG-180, BUG-195).
 */
public final class FileStamps {

	private static final long EVERY_MILLIS = 500;
	private static final Map<Path, Long> KNOWN = new ConcurrentHashMap<>();
	private static boolean watching;

	private FileStamps() {
	}

	/** When the file was last written, or -1 when there is none - as of the last look, at most half a second ago. */
	public static long stamp(Path file) {
		Long known = KNOWN.get(file);
		return known != null ? known : now(file);
	}

	/** Looks right now: after writing the file yourself, or before anything has been drawn. */
	public static long now(Path file) {
		long stamp = read(file);
		KNOWN.put(file, stamp);
		watch();
		return stamp;
	}

	private static long read(Path file) {
		long modified = file.toFile().lastModified();
		return modified == 0 ? -1 : modified;
	}

	private static synchronized void watch() {
		if (watching) {
			return;
		}
		watching = true;
		Thread thread = new Thread(() -> {
			while (true) {
				try {
					Thread.sleep(EVERY_MILLIS);
				} catch (InterruptedException e) {
					return;
				}
				for (Path file : KNOWN.keySet()) {
					KNOWN.put(file, read(file));
				}
			}
		}, "velo-file-stamps");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}
}
