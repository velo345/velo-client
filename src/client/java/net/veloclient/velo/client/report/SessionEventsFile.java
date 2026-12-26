package net.veloclient.velo.client.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

/**
 * Keeps this session's events (already cleaned) in {@code <game dir>/logs/velo-events/<start in ms>-<process id>.txt}, so they survive a
 * crash: the next report from the game and the launcher's reports attach them (launcher-rs/velo-system/src/session.rs).
 * Written by its own thread, at once after a quiet time and then every {@value #PAUSE_MS} ms at most. Never sent by itself.
 */
public final class SessionEventsFile {

	private static final long PAUSE_MS = 2000;
	private static final int KEPT = 6;
	private static final int REPORT_CHARS = 20_000;
	/** Among the last events of a session that ended by itself, see {@link #previous()}. */
	static final String CLOSED = "Game closed";

	private static final Object LOCK = new Object();
	private static boolean dirty = true;
	private static String header;
	private static volatile Path own;

	private SessionEventsFile() {
	}

	/** {@code about}: versions and graphics card, the first line of the file. */
	static void start(String about) {
		// the time too: in a sandbox every game has the same process id
		own = dir().resolve(System.currentTimeMillis() + "-" + ProcessHandle.current().pid() + ".txt");
		header = ReportScrubber.line("Session of " + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
				.format(Instant.now()) + ", " + about, 400);
		Thread writer = new Thread(SessionEventsFile::run, "velo-session-events");
		writer.setDaemon(true);
		writer.setPriority(Thread.MIN_PRIORITY);
		writer.start();
		// what happened in the last two seconds, also when Minecraft ends itself after a crash
		Runtime.getRuntime().addShutdownHook(new Thread(SessionEventsFile::write, "velo-session-events-end"));
	}

	/** There is something new. Cheap, any thread. */
	static void changed() {
		synchronized (LOCK) {
			if (!dirty) {
				dirty = true;
				LOCK.notifyAll();
			}
		}
	}

	private static void run() {
		prune();
		while (true) {
			try {
				synchronized (LOCK) {
					while (!dirty) {
						LOCK.wait();
					}
				}
				write();
				Thread.sleep(PAUSE_MS);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private static Path dir() {
		return BugReporter.gameDir().resolve("logs").resolve("velo-events");
	}

	private static synchronized void write() {
		synchronized (LOCK) {
			if (!dirty) {
				return;
			}
			dirty = false;
		}
		try {
			Path file = own;
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, header + "\n" + String.join("\n", SessionEvents.lines()) + "\n", StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException ignored) {
			// tried again with the next event
		}
	}

	/** Newest first, without this session's. */
	private static List<Path> others() throws IOException {
		if (!Files.isDirectory(dir())) {
			return List.of();
		}
		try (var files = Files.list(dir())) {
			return files.filter(f -> f.getFileName().toString().endsWith(".txt") && !f.equals(own))
					.sorted(Comparator.comparingLong((Path f) -> f.toFile().lastModified()).reversed()).toList();
		}
	}

	private static void prune() {
		try {
			List<Path> others = others();
			for (Path old : others.subList(Math.min(KEPT - 1, others.size()), others.size())) {
				Files.deleteIfExists(old);
			}
			if (Files.isDirectory(dir())) { // half written when a game was killed
				long hourAgo = System.currentTimeMillis() - 3600_000L;
				try (var files = Files.list(dir())) {
					for (Path tmp : files.filter(f -> f.toString().endsWith(".tmp") && f.toFile().lastModified() < hourAgo).toList()) {
						Files.deleteIfExists(tmp);
					}
				}
			}
		} catch (IOException | RuntimeException ignored) {
			// next start
		}
	}

	/**
	 * The session before this one, for a report. If that one was closed normally, also the last one that wasn't: players
	 * report after starting again. Empty when there is none of the last week. Reads files: not on the render thread.
	 */
	public static String previous() {
		StringBuilder out = new StringBuilder();
		try {
			long since = System.currentTimeMillis() - 7L * 24 * 3600_000L;
			boolean first = true;
			for (Path file : others()) {
				if (file.toFile().lastModified() < since) {
					break;
				}
				String text = Files.readString(file, StandardCharsets.UTF_8).strip();
				boolean closed = text.contains(" " + CLOSED + "\n") || text.endsWith(" " + CLOSED);
				if (first || !closed) {
					out.append(first ? "\n-- Session before this one --\n" : "\n-- Last session that didn't close normally --\n")
							.append(cut(text)).append('\n');
				}
				if (!closed) {
					break;
				}
				first = false;
			}
		} catch (IOException | RuntimeException e) {
			out.append("\n(events of the last session unreadable: ").append(e.getClass().getSimpleName()).append(")\n");
		}
		return ReportScrubber.clean(out.toString());
	}

	private static String cut(String text) {
		int body = text.indexOf('\n') + 1;
		return text.length() <= REPORT_CHARS ? text
				: text.substring(0, body) + "...\n" + text.substring(Math.max(body, text.length() - REPORT_CHARS));
	}
}
