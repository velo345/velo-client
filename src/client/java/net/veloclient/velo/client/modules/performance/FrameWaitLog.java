package net.veloclient.velo.client.modules.performance;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/**
 * Frame-wait log (macOS present experiment, 26.2+): how long the render thread sits inside the calls that can park it
 * (swapchain acquire, the end-of-frame submit with its GPU throttle, present), next to FPS and the 1 % / 0.1 % lows, written
 * to {@code logs/velo-present-wait.log} every 10 seconds plus a whole-run line every minute and at exit.
 *
 * <p>Off unless the launcher passes {@code -Dvelo.macPresentStats=true} (Settings > Frame timing log, macOS); with it off the
 * mixin that feeds this class isn't even applied. It measures and changes nothing: no call is delayed, skipped or reordered.
 * {@code -Dvelo.macPresentArm=} names the experiment arm in the file header. See docs/macos_present_wait.md.
 *
 * <p>Everything runs on the render thread except the exit hook, so the methods are synchronized (uncontended = cheap).
 */
public final class FrameWaitLog {

	public static final boolean ON = Boolean.getBoolean("velo.macPresentStats");

	private static final long WINDOW_NANOS = 10_000_000_000L;
	private static final long TOTAL_EVERY_NANOS = 60_000_000_000L;
	/** A "frame" longer than this is a pause (alt-tab, world load, minimized), not rendering: left out. */
	private static final long PAUSE_NANOS = 5_000_000_000L;

	private static final FrameStats WINDOW = new FrameStats();
	private static final FrameStats TOTAL = new FrameStats();
	private static final long[] WAITS = new long[FrameStats.Phase.values().length];

	private static long lastFrame;
	private static long windowStart;
	private static long lastTotal;
	private static long runStart;
	private static boolean presentedThisFrame;
	private static boolean inFrameSubmit;
	private static BufferedWriter out;
	private static boolean failed;

	private FrameWaitLog() {
	}

	/** Start of {@code renderFrame}: closes the previous frame. */
	public static synchronized void frameBegin() {
		long now = System.nanoTime();
		if (out == null && !failed) {
			open(now);
		}
		if (lastFrame != 0) {
			long dt = now - lastFrame;
			if (dt > 0 && dt < PAUSE_NANOS) {
				WINDOW.add(dt, WAITS, presentedThisFrame);
				TOTAL.add(dt, WAITS, presentedThisFrame);
			} else {
				windowStart = 0;
			}
		}
		java.util.Arrays.fill(WAITS, 0L);
		presentedThisFrame = false;
		lastFrame = now;
		if (windowStart == 0) {
			windowStart = now;
			WINDOW.reset();
		} else if (now - windowStart >= WINDOW_NANOS && WINDOW.frames() >= 50) {
			write("window", WINDOW, now);
			WINDOW.reset();
			windowStart = now;
		}
		if (now - lastTotal >= TOTAL_EVERY_NANOS && TOTAL.frames() >= 50) {
			write("total ", TOTAL, now);
			lastTotal = now;
		}
	}

	public static synchronized void add(FrameStats.Phase phase, long nanos) {
		if (nanos <= 0) {
			return;
		}
		FrameStats.Phase p = phase;
		if (phase == FrameStats.Phase.THROTTLE_IN_SUBMIT && !inFrameSubmit) {
			p = FrameStats.Phase.THROTTLE_OTHER;
		}
		WAITS[p.ordinal()] += nanos;
	}

	public static synchronized void submitBegin() {
		inFrameSubmit = true;
	}

	public static synchronized void submitEnd(long nanos) {
		inFrameSubmit = false;
		add(FrameStats.Phase.SUBMIT, nanos);
	}

	public static synchronized void presented() {
		presentedThisFrame = true;
	}

	private static void open(long now) {
		runStart = now;
		lastTotal = now;
		try {
			Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("logs");
			Files.createDirectories(dir);
			Path file = dir.resolve("velo-present-wait.log");
			if (Files.exists(file)) {
				Files.move(file, dir.resolve("velo-present-wait.prev.log"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			out = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			Runtime.getRuntime().addShutdownHook(new Thread(FrameWaitLog::finish, "Velo frame-wait log"));
			header();
		} catch (IOException | RuntimeException e) {
			failed = true;
			net.veloclient.velo.VeloClient.LOGGER.warn("[FrameWaitLog] cannot write the log: {}", e.toString());
		}
	}

	private static void header() {
		StringBuilder h = new StringBuilder();
		h.append("# velo present-wait log v1 - frame times and render-thread waits; nothing here changes how frames are shown\n");
		h.append("# arm=").append(System.getProperty("velo.macPresentArm", "unset")).append('\n');
		h.append("# os=").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version")).append(' ')
				.append(System.getProperty("os.arch")).append(" java=").append(System.getProperty("java.version")).append('\n');
		try {
			h.append("# gpu=").append(net.veloclient.velo.client.util.GpuInfo.describe()).append('\n');
		} catch (RuntimeException | LinkageError e) {
			h.append("# gpu=unknown (").append(e.getClass().getSimpleName()).append(")\n");
		}
		try {
			net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
			h.append("# vsync=").append(client.options.getEnableVsync().getValue())
					.append(" maxFps=").append(client.options.getMaxFps().getValue()).append('\n');
		} catch (RuntimeException | LinkageError e) {
			h.append("# vsync=unknown\n");
		}
		StringBuilder mvk = new StringBuilder();
		System.getenv().entrySet().stream().filter(e -> e.getKey().startsWith("MVK_")).sorted(java.util.Map.Entry.comparingByKey())
				.forEach(e -> mvk.append(e.getKey()).append('=').append(e.getValue()).append(' '));
		h.append("# env ").append(mvk.length() == 0 ? "(no MVK_* variables)" : mvk.toString().trim()).append('\n');
		h.append("# columns: wait_ms/frame = average milliseconds the render thread spent inside that call; present_calls = frames that called present()\n");
		h.append("# lows: 1% low = fps of the slowest 1% of frames (mean frame time), 0.1% low likewise\n");
		raw(h.toString());
	}

	private static void write(String kind, FrameStats stats, long now) {
		raw(String.format(Locale.ROOT, "t=+%03ds %s %s%n", (now - runStart) / 1_000_000_000L, kind, stats.line()));
	}

	private static void raw(String text) {
		if (out == null) {
			return;
		}
		try {
			out.write(text);
			out.flush();
		} catch (IOException e) {
			failed = true;
			out = null;
		}
	}

	private static synchronized void finish() {
		if (out != null && TOTAL.frames() > 0) {
			write("FINAL ", TOTAL, System.nanoTime());
		}
	}
}
