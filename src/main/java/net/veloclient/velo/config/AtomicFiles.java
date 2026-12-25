package net.veloclient.velo.config;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Writes a file so a reader never sees half of it: the bytes go to a temp file next to the target (named with this
 * process's pid, so the game and the launcher never share one), which then replaces the target in one rename.
 *
 * <p>The launcher's Locker and the game share the equip files ({@code config/accounts/<uuid>/cosmetics-*.json}). A plain
 * write truncates first: whoever read in that moment got an empty file - the game took that as "nothing equipped", the
 * launcher started over from {} and its next equip wiped the game's per-item settings.
 */
public final class AtomicFiles {

	private static final long PID = ProcessHandle.current().pid();

	private AtomicFiles() {
	}

	public static void write(Path target, byte[] bytes) throws IOException {
		Path dir = target.toAbsolutePath().getParent();
		if (dir != null) {
			Files.createDirectories(dir);
		}
		Path temp = (dir != null ? dir : Path.of(".")).resolve("." + target.getFileName() + "." + PID + "." + System.nanoTime() + ".tmp");
		try {
			Files.write(temp, bytes);
			moveIntoPlace(temp, target);
		} finally {
			Files.deleteIfExists(temp);
		}
	}

	private static void moveIntoPlace(Path temp, Path target) throws IOException {
		for (int attempt = 0; ; attempt++) {
			try {
				try {
					Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				} catch (AtomicMoveNotSupportedException e) {
					Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
				}
				return;
			} catch (AccessDeniedException e) {
				// Windows: the other process has the file open for a moment (a reader without delete sharing, an
				// antivirus scan). Retry briefly, then write in place rather than lose the change.
				if (attempt >= 8) {
					Files.write(target, Files.readAllBytes(temp));
					return;
				}
				sleep(attempt);
			} catch (FileSystemException e) {
				if (attempt >= 8) {
					throw e;
				}
				sleep(attempt);
			}
		}
	}

	private static void sleep(int attempt) {
		try {
			Thread.sleep(10L + attempt * 10L);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
