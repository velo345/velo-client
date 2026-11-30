package net.veloclient.velo.client.util;

import java.nio.file.Path;

/**
 * "Did this file change?" for settings the launcher may rewrite while the game runs. {@code Files.exists} and
 * {@code Files.getLastModifiedTime} throw (and on Windows catch) an exception for a file that isn't there - a player's
 * recording had 30 of them a second on the render thread (2026-11-30). {@link java.io.File#lastModified} just says 0.
 */
public final class FileStamps {

	private FileStamps() {
	}

	/** When the file was last written, or -1 when there is none. */
	public static long stamp(Path file) {
		long modified = file.toFile().lastModified();
		return modified == 0 ? -1 : modified;
	}
}
