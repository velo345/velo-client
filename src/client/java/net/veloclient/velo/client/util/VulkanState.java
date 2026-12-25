package net.veloclient.velo.client.util;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.LongPredicate;

/**
 * What the last starts on Vulkan did, so a machine it doesn't work on ends up on OpenGL by itself:
 * <ul>
 * <li>a start that crashed before drawing: OpenGL until the next Velo update (if Vulkan has worked here before, two in a row);
 * <li>a crash or lost graphics device later on: the next start uses OpenGL, the one after tries again; two such failures
 * without a good session in between: OpenGL until the next Velo update.
 * </ul>
 * A game that is closed normally counts as neither. A game that just vanished (nothing ran on the way out) is a crash for
 * Velo's own renderer ({@code strict}); for the game's own Vulkan (26.2+) it is one only with a Java crash file, else a
 * player ending a hanging start twice. Plain Java: it runs before Minecraft does.
 */
public final class VulkanState {

	/** The launcher edits this file too (a game stopped from there is not a crash): keep the name and "phase". */
	public static final String FILE = "velo-vulkan-state.properties";
	private static final String IDLE = "idle";
	private static final String STARTING = "starting";
	private static final String RUNNING = "running";

	private final Path file;
	private final String build;
	private final long pid;
	private final LongPredicate alive;
	private final LongPredicate javaCrashSince;
	private final boolean strict;
	/** Set once this game is on its way out: the render thread still draws while shutdown hooks run. */
	private boolean ended;

	/** @param javaCrashSince whether the JVM left a crash file (hs_err) after this time; unused when strict */
	public VulkanState(Path file, String build, long pid, LongPredicate alive, boolean strict, LongPredicate javaCrashSince) {
		this.file = file;
		this.build = build;
		this.pid = pid;
		this.alive = alive;
		this.strict = strict;
		this.javaCrashSince = javaCrashSince;
	}

	/** Called once per start, before deciding: why this start has to use OpenGL, or null. */
	public synchronized String begin() {
		Properties p = load();
		if (!build.equals(p.getProperty("build"))) {
			forget(p);
			p.setProperty("build", build);
		}
		String phase = p.getProperty("phase", IDLE);
		long owner = number(p.getProperty("pid"));
		if (!IDLE.equals(phase) && (owner == pid || !alive.test(owner))) {
			// the last game ended without telling us: it was killed or crashed hard
			boolean crash = strict || javaCrashSince.test(number(p.getProperty("since")));
			p.setProperty("phase", IDLE);
			if (STARTING.equals(phase)) {
				if (crash) {
					startFailed(p);
				} else if (strike(p) >= 2) {
					p.setProperty("off", "two starts in a row never got to the screen");
				}
			} else if (crash) {
				crashed(p, "it ended without closing");
			}
		}
		String off = p.getProperty("off");
		String why = null;
		if (off != null) {
			why = off + " (OpenGL until the next Velo update; pick Vulkan again under Graphics API to retry now)";
		} else if (p.getProperty("skip") != null) {
			why = "the last session on Vulkan crashed (" + p.getProperty("skip") + "): OpenGL this time, Vulkan is tried again next start";
			p.remove("skip");
		}
		store(p);
		return why;
	}

	/** The player picked Vulkan by hand since the last start: earlier failures don't count any more. */
	public synchronized void choice(String value) {
		Properties p = load();
		if ("vulkan".equals(value) && p.getProperty("choice") != null && !value.equals(p.getProperty("choice"))) {
			forget(p);
		}
		p.setProperty("choice", value);
		store(p);
	}

	private static void forget(Properties p) {
		p.remove("off");
		p.remove("skip");
		p.remove("strikes");
	}

	/** The device is about to be made. */
	public synchronized void starting() {
		if (ended) {
			return;
		}
		Properties p = load();
		p.setProperty("build", build);
		p.setProperty("phase", STARTING);
		p.setProperty("pid", Long.toString(pid));
		p.setProperty("since", Long.toString(System.currentTimeMillis()));
		store(p);
	}

	/** Enough frames are on screen: the start was good. */
	public synchronized void drawing() {
		if (ended) {
			return;
		}
		Properties p = load();
		p.setProperty("phase", RUNNING);
		p.setProperty("pid", Long.toString(pid));
		p.setProperty("worked", "true");
		store(p);
	}

	/** The game is going away in an orderly manner (also the way out after a crash report). */
	public synchronized void closed(boolean anythingShown, boolean crashReport) {
		ended = true;
		Properties p = load();
		String phase = p.getProperty("phase", IDLE);
		if (IDLE.equals(phase) || number(p.getProperty("pid")) != pid) {
			return; // nothing open, already recorded, or another game of this profile wrote it
		}
		if (STARTING.equals(phase) && (crashReport || !anythingShown)) {
			startFailed(p);
		} else if (crashReport) {
			crashed(p, "crash report");
		} else {
			p.setProperty("phase", IDLE);
			if (RUNNING.equals(phase)) {
				p.remove("strikes");
			}
		}
		store(p);
	}

	/** The graphics driver dropped the device. */
	public synchronized void deviceLost() {
		ended = true;
		Properties p = load();
		if (!IDLE.equals(p.getProperty("phase", IDLE))) {
			crashed(p, "the graphics device was lost");
			store(p);
		}
	}

	private static void startFailed(Properties p) {
		p.setProperty("phase", IDLE);
		if (!"true".equals(p.getProperty("worked"))) {
			p.setProperty("off", "Vulkan didn't get to the screen last time");
			return;
		}
		if (strike(p) >= 2) {
			p.setProperty("off", "Vulkan failed to start twice in a row");
		}
	}

	private static void crashed(Properties p, String how) {
		p.setProperty("phase", IDLE);
		if (strike(p) >= 2) {
			p.setProperty("off", "two sessions on Vulkan crashed (" + how + ")");
		} else {
			p.setProperty("skip", how);
		}
	}

	/**
	 * Whether a Minecraft crash report points at the Vulkan renderer. Any other crash (a mod's bug, F3+C) happens on
	 * OpenGL just the same and must not send the player there: two of them used to turn Vulkan off until the next update.
	 * Only the part before the system details is read (that part names the graphics API on every report).
	 */
	public static boolean rendererCrash(String report) {
		if (report == null || report.contains("Manually triggered debug crash")) {
			return false;
		}
		int details = report.indexOf("-- System Details --");
		String head = (details >= 0 ? report.substring(0, details) : report).toLowerCase(java.util.Locale.ROOT);
		return head.contains("velo.vk.") || head.contains("lwjgl.vulkan") || head.contains("vk_error") || head.contains("vulkan");
	}

	private static long strike(Properties p) {
		long strikes = number(p.getProperty("strikes")) + 1;
		p.setProperty("strikes", Long.toString(strikes));
		return strikes;
	}

	private static long number(String s) {
		try {
			return s == null ? 0 : Long.parseLong(s.trim());
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private Properties load() {
		Properties p = new Properties();
		try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			p.load(in);
		} catch (IOException | IllegalArgumentException ignored) {
			// none yet, or unreadable: a fresh start
		}
		return p;
	}

	private void store(Properties p) {
		try {
			Files.createDirectories(file.getParent());
			try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				p.store(out, null);
			}
		} catch (IOException ignored) {
			// read-only config folder: no memory between starts, nothing else breaks
		}
	}
}
