package net.veloclient.velo.client.report;

import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.config.VeloPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Record lag spikes" in the bug report: 60 seconds of Java Flight Recorder plus the time of every frame, then an
 * analysis on this PC - which frames were slow and what the render thread was doing in exactly those frames (its
 * stacks, garbage collection, waiting on a lock, reading files). Only that short text goes into the report; the raw
 * recording stays in .velo-client/spike-reports for when the team asks for it.
 */
public final class SpikeRecorder {

	/** A finished recording, attached to the next bug report. */
	public record Result(String summary, int spikes, Path file) {
	}

	private static final int MAX_FRAMES = 400_000;
	private static final int STACK_DEPTH = 28;
	private static volatile boolean recording;
	private static volatile boolean analysing;
	private static long endsAtMillis;
	private static long baseNano;
	private static long baseEpochNanos;
	private static long lastFrameNano;
	private static float[] frameMs = new float[0];
	private static long[] frameEnd = new long[0];
	private static int frames;
	private static Recording jfr;
	/** What the game thread was doing in the middle of slow frames, taken by our own watcher (also inside driver calls). */
	private record Seen(long atNanos, String stack) {
	}

	private static final List<Seen> SEEN = java.util.Collections.synchronizedList(new ArrayList<>());
	/** Frame-end time -> what else was true in that slow frame (frame limit, focus, open screen). */
	private static final Map<Long, String> CONTEXT = new java.util.concurrent.ConcurrentHashMap<>();
	private static volatile long frameStartNano;
	private static final int MAX_SEEN = 20_000;
	/** The first seconds are the report screen closing and the recording starting, not the player's lag. */
	private static final long SKIP_NANOS = 2_000_000_000L;
	private static volatile Result last;

	private SpikeRecorder() {
	}

	public static boolean busy() {
		return recording || analysing;
	}

	private static volatile boolean showReport;
	private static int calmTicks;

	/**
	 * Every client tick: once a recording is analysed, the report window opens by itself, so one press on Send is all
	 * that is left (a toast alone was missed). Only from the game view or the pause/title menu, and in the game only
	 * after three seconds without hitting or being hit; until then a line at the top says where to send it.
	 */
	public static void tick(MinecraftClient client) {
		if (!showReport) {
			return;
		}
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		if (screen instanceof net.veloclient.velo.client.gui.BugReportScreen || last == null) {
			showReport = false;
			return;
		}
		boolean menu = screen instanceof net.minecraft.client.gui.screen.TitleScreen || screen instanceof net.minecraft.client.gui.screen.GameMenuScreen;
		boolean fighting = screen == null && client.player != null && fighting(client);
		if (!menu && screen != null || fighting) {
			calmTicks = 0;
			return;
		}
		if (++calmTicks < (menu ? 5 : 60)) {
			return;
		}
		showReport = false;
		client.setScreen(net.veloclient.velo.client.gui.BugReportScreen.afterRecording(screen));
	}

	/** Hit someone or got hit just now. */
	private static boolean fighting(MinecraftClient client) {
		var player = client.player;
		//? if <26.1 {
		int struck = player.getLastAttackTime();
		int age = player.age;
		//?} else {
		/*int struck = player.getLastHurtMobTimestamp();
		int age = player.tickCount;
		*///?}
		return player.hurtTime > 0 || struck > 0 && age - struck < 20;
	}

	public static Result last() {
		return last;
	}

	public static void clear() {
		last = null;
	}

	/** Seconds left while recording, -1 when not recording. */
	public static int secondsLeft() {
		return recording ? (int) Math.max(0, (endsAtMillis - System.currentTimeMillis() + 999) / 1000) : -1;
	}

	/** Starts a recording of {@code seconds} (render thread). */
	public static void start(int seconds) {
		if (busy()) {
			return;
		}
		frames = 0;
		frameMs = new float[60_000];
		frameEnd = new long[60_000];
		baseNano = System.nanoTime();
		Instant now = Instant.now();
		baseEpochNanos = now.getEpochSecond() * 1_000_000_000L + now.getNano();
		lastFrameNano = 0;
		try {
			Recording r = new Recording(Configuration.getConfiguration("profile"));
			r.setName("Velo lag spikes");
			r.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(5));
			r.enable("jdk.NativeMethodSample").withPeriod(Duration.ofMillis(10));
			r.enable("jdk.JavaMonitorEnter").withThreshold(Duration.ofMillis(4)).withStackTrace();
			r.enable("jdk.ThreadPark").withThreshold(Duration.ofMillis(4)).withStackTrace();
			r.enable("jdk.FileRead").withThreshold(Duration.ofMillis(4)).withStackTrace();
			r.enable("jdk.FileWrite").withThreshold(Duration.ofMillis(4)).withStackTrace();
			r.enable("jdk.SocketRead").withThreshold(Duration.ofMillis(4)).withStackTrace();
			r.enable("jdk.ThreadSleep").withThreshold(Duration.ofMillis(4)).withStackTrace();
			r.setToDisk(true);
			r.start();
			jfr = r;
		} catch (Throwable t) {
			// a Java without Flight Recorder: frame times only
			VeloClient.LOGGER.warn("Velo: Flight Recorder isn't available - recording frame times only", t);
			jfr = null;
		}
		endsAtMillis = System.currentTimeMillis() + seconds * 1000L;
		SEEN.clear();
		CONTEXT.clear();
		frameStartNano = System.nanoTime();
		recording = true;
		watch(Thread.currentThread());
		toast("Recording lag spikes", "Keep playing like when it lags - " + seconds + " seconds. Velo tells you when it's done.");
	}

	/** Every rendered frame (end of GameRenderer#render). */
	/** Dev: -Dvelo.frameLog=true logs every frame over 30 ms while recording (with the open screen). */
	private static final boolean FRAME_LOG = Boolean.getBoolean("velo.frameLog");
	private static final float FRAME_LOG_MS = Float.parseFloat(System.getProperty("velo.frameLogMs", "30"));

	private static void watch(Thread game) {
		Thread.ofPlatform().daemon().name("velo-spike-watch").start(() -> {
			while (recording) {
				try {
					Thread.sleep(8);
				} catch (InterruptedException e) {
					return;
				}
				long late = System.nanoTime() - frameStartNano;
				if (late < 25_000_000L || SEEN.size() >= MAX_SEEN) {
					continue;
				}
				StringBuilder b = new StringBuilder();
				StackTraceElement[] trace = game.getStackTrace();
				for (int i = 0; i < trace.length && i < STACK_DEPTH; i++) {
					b.append(trace[i].getClassName()).append('.').append(trace[i].getMethodName());
					if (trace[i].getLineNumber() > 0) {
						b.append(':').append(trace[i].getLineNumber());
					}
					b.append('\n');
				}
				long now = System.nanoTime();
				SEEN.add(new Seen(baseEpochNanos + (now - baseNano), b.toString().strip()));
			}
		});
	}

	private static String context() {
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		boolean focused = client.isWindowFocused();
		//?} else {
		/*boolean focused = client.isWindowActive();
		*///?}
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		int limit = net.veloclient.velo.client.util.FrameCaps.lastLimit();
		return "frame limit " + (limit <= 0 || limit >= 260 ? "none" : limit) + (focused ? "" : ", window not focused")
				+ (screen == null ? "" : ", menu open: " + screen.getClass().getSimpleName());
	}

	public static void frame() {
		FreezeWatchdog.beat();
		FrameTimes.frame();
		if (!recording) {
			return;
		}
		long now = System.nanoTime();
		if (lastFrameNano != 0 && frames < MAX_FRAMES) {
			if (frames == frameMs.length) {
				frameMs = Arrays.copyOf(frameMs, Math.min(MAX_FRAMES, frames * 2));
				frameEnd = Arrays.copyOf(frameEnd, frameMs.length);
			}
			frameMs[frames] = (now - lastFrameNano) / 1_000_000f;
			if (FRAME_LOG && frameMs[frames] > FRAME_LOG_MS) {
				VeloClient.LOGGER.info("spike-probe frame {} ms at {} s, screen {}", frameMs[frames], (now - baseNano) / 1e9,
						net.veloclient.velo.client.util.ClientCompat.currentScreen() == null ? "none"
								: net.veloclient.velo.client.util.ClientCompat.currentScreen().getClass().getSimpleName());
			}
			frameEnd[frames] = baseEpochNanos + (now - baseNano);
			if (frameMs[frames] >= 33f && CONTEXT.size() < 2000) {
				CONTEXT.put(frameEnd[frames], context());
			}
			frames++;
		}
		lastFrameNano = now;
		frameStartNano = now;
		if (System.currentTimeMillis() >= endsAtMillis) {
			finish();
		}
	}

	private static void finish() {
		recording = false;
		analysing = true;
		Recording r = jfr;
		jfr = null;
		float[] ms = Arrays.copyOf(frameMs, frames);
		long[] ends = Arrays.copyOf(frameEnd, frames);
		frameMs = new float[0];
		frameEnd = new long[0];
		toast("Lag spikes recorded", "Looking through the recording...");
		Thread.ofPlatform().daemon().name("velo-spike-analysis").start(() -> {
			Path file = null;
			String summary;
			int spikes = 0;
			try {
				Path dir = VeloPaths.root().resolve("spike-reports");
				Files.createDirectories(dir);
				cleanup(dir);
				if (r != null) {
					file = dir.resolve("spikes-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".jfr");
					r.stop();
					r.dump(file);
				}
				Analysis a = analyse(ms, ends, file);
				summary = a.text;
				spikes = a.spikes;
			} catch (Throwable t) {
				VeloClient.LOGGER.warn("Velo: lag spike analysis failed", t);
				summary = "Lag spike analysis failed: " + t;
			} finally {
				if (r != null) {
					try {
						r.close();
					} catch (Throwable ignored) {
						// already closed
					}
				}
			}
			Result result = new Result(summary, spikes, file);
			MinecraftClient.getInstance().execute(() -> {
				last = result;
				analysing = false;
				calmTicks = 0;
				showReport = true;
				toast("Performance report ready", (result.spikes() == 0 ? "No big spikes - it still shows what costs the most."
						: result.spikes() + " lag spikes found.") + " Open Report a bug (pause menu) and press Send - it also opens by itself after any fight.");
			});
		});
	}

	/** Keeps the newest 5 recordings. */
	private static void cleanup(Path dir) {
		try (var files = Files.list(dir)) {
			List<Path> all = files.filter(p -> p.getFileName().toString().endsWith(".jfr")).sorted(Comparator.reverseOrder()).toList();
			for (int i = 4; i < all.size(); i++) {
				Files.deleteIfExists(all.get(i));
			}
		} catch (Exception ignored) {
			// not important
		}
	}

	// ---------------------------------------------------------------- analysis

	private record Analysis(String text, int spikes) {
	}

	private record Spike(long fromNanos, long toNanos, float ms, Map<String, Integer> stacks, List<String> causes) {
	}

	static Analysis analyse(float[] ms, long[] ends, Path file) throws Exception {
		StringBuilder out = new StringBuilder(32_000);
		out.append("==== Velo lag spike report (").append(Math.round(sum(ms) / 1000)).append(" s, ").append(ms.length).append(" frames) ====\n");
		if (ms.length < 10) {
			out.append("Too few frames were drawn (game minimised or in a menu without rendering).\n");
			return new Analysis(out.toString(), 0);
		}
		float[] sorted = ms.clone();
		Arrays.sort(sorted);
		float median = sorted[sorted.length / 2];
		float p99 = sorted[Math.min(sorted.length - 1, (int) (sorted.length * 0.99))];
		float p999 = sorted[Math.min(sorted.length - 1, (int) (sorted.length * 0.999))];
		float max = sorted[sorted.length - 1];
		float threshold = Math.max(33f, median * 3f);
		out.append(String.format(Locale.ROOT, "Average %.0f FPS, median frame %.2f ms, 1%% low %.0f FPS (%.1f ms), 0.1%% %.1f ms, worst %.1f ms%n",
				ms.length / (sum(ms) / 1000.0), median, 1000 / p99, p99, p999, max));
		out.append(String.format(Locale.ROOT, "A spike = a frame over %.0f ms (3x the median, at least 33 ms)%n", threshold));
		List<Spike> spikes = new ArrayList<>();
		long firstFrame = ends[0] - (long) (ms[0] * 1_000_000L);
		for (int i = 0; i < ms.length; i++) {
			if (ms[i] >= threshold && ends[i] - firstFrame >= SKIP_NANOS) {
				spikes.add(new Spike(ends[i] - (long) (ms[i] * 1_000_000L), ends[i], ms[i], new HashMap<>(), new ArrayList<>()));
			}
		}
		out.append("Spikes: ").append(spikes.size()).append('\n');
		int realSpikes = spikes.size();
		if (spikes.isEmpty()) {
			// nothing over the threshold: the slowest frames still show what costs the most on this PC
			Integer[] order = new Integer[ms.length];
			for (int i = 0; i < ms.length; i++) {
				order[i] = i;
			}
			Arrays.sort(order, (a, b) -> Float.compare(ms[b], ms[a]));
			for (Integer i : order) {
				if (spikes.size() >= 40) {
					break;
				}
				if (ends[i] - firstFrame >= SKIP_NANOS) {
					spikes.add(new Spike(ends[i] - (long) (ms[i] * 1_000_000L), ends[i], ms[i], new HashMap<>(), new ArrayList<>()));
				}
			}
			out.append("No frame over the threshold - the ").append(spikes.size()).append(" slowest frames are analysed instead\n");
		}
		// when in the recording they happened (seconds from the start), to see a rhythm (e.g. every 10 s)
		if (!spikes.isEmpty()) {
			long t0 = ends[0] - (long) (ms[0] * 1_000_000L);
			StringBuilder when = new StringBuilder();
			for (Spike s : spikes.subList(0, Math.min(60, spikes.size()))) {
				when.append(String.format(Locale.ROOT, "%.1fs(%.0fms) ", (s.fromNanos - t0) / 1e9, s.ms));
			}
			out.append("When: ").append(when.toString().strip()).append('\n');
		}
		if (file == null) {
			out.append("(No Flight Recorder on this Java - frame times only.)\n");
			return new Analysis(out.toString(), realSpikes);
		}
		Map<String, Integer> allStacks = new HashMap<>();
		// the whole recording, not only spikes: where the render thread spends its time, by stack and by method
		Map<String, Integer> wholeStacks = new HashMap<>();
		Map<String, Integer> wholeMethods = new HashMap<>();
		int wholeSamples = 0;
		Map<String, Long> allocations = new HashMap<>();
		// A thread's first allocation sample carries everything it allocated since it started, not since the recording:
		// it once reported 43 GB for a line of the interface code. Remembered per thread and taken out at the end.
		record First(java.time.Instant at, String what, long weight) {
		}
		Map<Long, First> first = new HashMap<>();
		long gcCount = 0;
		double gcTotal = 0;
		double gcMax = 0;
		String renderThread = null;
		List<RecordedEvent> events = new ArrayList<>();
		try (RecordingFile rf = new RecordingFile(file)) {
			while (rf.hasMoreEvents()) {
				RecordedEvent e = rf.readEvent();
				String type = e.getEventType().getName();
				switch (type) {
					case "jdk.GarbageCollection" -> {
						double pause = e.getDuration("longestPause").toNanos() / 1e6;
						gcCount++;
						gcTotal += e.getDuration("sumOfPauses").toNanos() / 1e6;
						gcMax = Math.max(gcMax, pause);
						events.add(e);
					}
					case "jdk.ObjectAllocationSample" -> {
						String frame = topFrame(e.getStackTrace(), true);
						if (frame.startsWith(SpikeRecorder.class.getName())) {
							// the sample taken while the recording starts carries everything allocated before it
							break;
						}
						jdk.jfr.consumer.RecordedClass made = e.getClass("objectClass");
						String what = (made == null ? "" : made.getName().replaceAll("^.*\\.", "") + "  in  ") + frame;
						long weight = e.getLong("weight");
						allocations.merge(what, weight, Long::sum);
						RecordedThread by = e.getThread();
						if (by != null) {
							First before = first.get(by.getJavaThreadId());
							if (before == null || e.getStartTime().isBefore(before.at())) {
								first.put(by.getJavaThreadId(), new First(e.getStartTime(), what, weight));
							}
						}
					}
					case "jdk.ExecutionSample", "jdk.NativeMethodSample", "jdk.JavaMonitorEnter", "jdk.ThreadPark", "jdk.FileRead", "jdk.FileWrite",
							"jdk.SocketRead", "jdk.ThreadSleep", "jdk.SafepointBegin" -> {
						RecordedThread t = thread(e);
						if (t != null && renderThread == null && "Render thread".equals(t.getJavaName())) {
							renderThread = t.getJavaName();
						}
						if (t == null || !"Render thread".equals(t.getJavaName())) {
							if (!type.equals("jdk.SafepointBegin")) {
								continue;
							}
						}
						events.add(e);
					}
					default -> {
						// not used
					}
				}
			}
		}
		for (RecordedEvent e : events) {
			long from = nanos(e.getStartTime());
			long to = nanos(e.getEndTime());
			String type = e.getEventType().getName();
			if (type.equals("jdk.ExecutionSample") || type.equals("jdk.NativeMethodSample")) {
				wholeSamples++;
				wholeStacks.merge(stack(e.getStackTrace(), 14), 1, Integer::sum);
				wholeMethods.merge(topFrame(e.getStackTrace(), false), 1, Integer::sum);
			}
			for (Spike s : spikes) {
				if (to < s.fromNanos - 2_000_000L || from > s.toNanos + 2_000_000L) {
					continue;
				}
				switch (type) {
					case "jdk.ExecutionSample", "jdk.NativeMethodSample" -> {
						String stack = stack(e.getStackTrace(), STACK_DEPTH);
						s.stacks.merge(stack, 1, Integer::sum);
						allStacks.merge(stack, 1, Integer::sum);
					}
					case "jdk.GarbageCollection" -> s.causes.add(String.format(Locale.ROOT, "GC %s, pause %.1f ms", e.getString("name"),
							e.getDuration("longestPause").toNanos() / 1e6));
					case "jdk.SafepointBegin" -> {
						double d = (to - from) / 1e6;
						if (d >= 4) {
							s.causes.add(String.format(Locale.ROOT, "JVM safepoint %.1f ms", d));
						}
					}
					default -> s.causes.add(String.format(Locale.ROOT, "%s %.1f ms at %s", type.substring(4), (to - from) / 1e6,
							topFrame(e.getStackTrace(), false)));
				}
			}
		}
		synchronized (SEEN) {
			for (Seen seen : SEEN) {
				for (Spike s : spikes) {
					if (seen.atNanos >= s.fromNanos && seen.atNanos <= s.toNanos) {
						s.stacks.merge(seen.stack, 1, Integer::sum);
						allStacks.merge(seen.stack, 1, Integer::sum);
						break;
					}
				}
			}
		}
		for (Spike s : spikes) {
			String context = CONTEXT.get(s.toNanos);
			if (context != null) {
				s.causes.add(0, context);
			}
		}
		out.append(String.format(Locale.ROOT, "Garbage collection: %d runs, %.0f ms paused in total, longest pause %.1f ms%n", gcCount, gcTotal, gcMax));
		out.append("Java: ").append(System.getProperty("java.vm.name")).append(' ').append(System.getProperty("java.version"))
				.append(", heap max ").append(Runtime.getRuntime().maxMemory() / (1024 * 1024)).append(" MB\n");
		if (renderThread == null) {
			out.append("(The render thread wasn't seen in the samples.)\n");
		}
		out.append(String.format(Locale.ROOT, "%n---- Where the render thread spends its time (whole recording, %d samples) ----%n", wholeSamples));
		if (wholeSamples > 0) {
			int totalSamples = wholeSamples;
			wholeMethods.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(25)
					.forEach(en -> out.append(String.format(Locale.ROOT, "%5.1f%%  %s%n", 100.0 * en.getValue() / totalSamples, en.getKey())));
			out.append("\n---- Hottest render thread stacks (whole recording) ----\n");
			appendTop(out, wholeStacks, 10);
		}
		out.append("\n---- What the render thread did during the ").append(realSpikes > 0 ? "spikes" : "slowest frames").append(" (all together) ----\n");
		appendTop(out, allStacks, 12);
		out.append("\n---- The worst spikes ----\n");
		List<Spike> worst = new ArrayList<>(spikes);
		worst.sort((a, b) -> Float.compare(b.ms, a.ms));
		long t0 = ends[0] - (long) (ms[0] * 1_000_000L);
		for (Spike s : worst.subList(0, Math.min(12, worst.size()))) {
			out.append(String.format(Locale.ROOT, "%n# %.1f ms at %.1f s%n", s.ms, (s.fromNanos - t0) / 1e9));
			s.causes.stream().distinct().limit(6).forEach(c -> out.append("  ! ").append(c).append('\n'));
			appendTop(out, s.stacks, 3);
		}
		first.values().forEach(f -> allocations.merge(f.what(), -f.weight(), Long::sum));
		allocations.values().removeIf(bytes -> bytes <= 0);
		out.append("\n---- Biggest allocators (whole recording, causes GC) ----\n");
		allocations.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(10)
				.forEach(en -> out.append(String.format(Locale.ROOT, "%8.1f MB  %s%n", en.getValue() / 1048576.0, en.getKey())));
		String text = out.length() > 120_000 ? out.substring(0, 120_000) + "\n[... cut ...]\n" : out.toString();
		return new Analysis(text, realSpikes);
	}

	private static void appendTop(StringBuilder out, Map<String, Integer> stacks, int count) {
		if (stacks.isEmpty()) {
			out.append("  (no samples - the time went to waiting for the GPU/driver or outside Java)\n");
			return;
		}
		int total = stacks.values().stream().mapToInt(Integer::intValue).sum();
		stacks.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(count).forEach(en -> {
			out.append(String.format(Locale.ROOT, "  %d samples (%d%%):%n", en.getValue(), Math.round(100.0 * en.getValue() / total)));
			for (String line : en.getKey().split("\n")) {
				out.append("      ").append(line).append('\n');
			}
		});
	}

	private static RecordedThread thread(RecordedEvent e) {
		if (e.hasField("sampledThread")) {
			return e.getThread("sampledThread");
		}
		return e.getThread();
	}

	private static long nanos(Instant t) {
		return t.getEpochSecond() * 1_000_000_000L + t.getNano();
	}

	private static String stack(RecordedStackTrace trace, int depth) {
		if (trace == null) {
			return "(no stack)";
		}
		StringBuilder b = new StringBuilder();
		int n = 0;
		for (RecordedFrame f : trace.getFrames()) {
			if (n++ >= depth) {
				break;
			}
			b.append(f.getMethod().getType().getName()).append('.').append(f.getMethod().getName());
			if (f.getLineNumber() > 0) {
				b.append(':').append(f.getLineNumber());
			}
			b.append('\n');
		}
		return b.toString().strip();
	}

	/** The first frame that isn't the JDK itself (where the game/mod code asked for it). */
	private static String topFrame(RecordedStackTrace trace, boolean skipJdk) {
		if (trace == null || trace.getFrames().isEmpty()) {
			return "(no stack)";
		}
		for (RecordedFrame f : trace.getFrames()) {
			String type = f.getMethod().getType().getName();
			if (!type.startsWith("java.") && !type.startsWith("jdk.") && !type.startsWith("sun.")) {
				return type + "." + f.getMethod().getName() + (f.getLineNumber() > 0 ? ":" + f.getLineNumber() : "");
			}
		}
		RecordedFrame f = trace.getFrames().get(0);
		return f.getMethod().getType().getName() + "." + f.getMethod().getName();
	}

	private static double sum(float[] values) {
		double s = 0;
		for (float v : values) {
			s += v;
		}
		return s;
	}

	private static void toast(String title, String body) {
		NotificationOverlay.show(new NotificationOverlay.Toast(null, null, title, body, 7000, null, null, null));
	}

	/** A small "recording" label at the top while it runs. */
	public static void renderHud(DrawContext context, int screenWidth) {
		int left = secondsLeft();
		boolean waiting = showReport;
		if (left < 0 && !analysing && !waiting) {
			return;
		}
		TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
		String label = left >= 0 ? "Recording lag spikes  " + left + " s" : analysing ? "Analysing lag spikes..."
				: "Lag report ready: open Report a bug and press Send";
		int w = textRenderer.getWidth(label) + 18;
		int x = (screenWidth - w) / 2;
		net.veloclient.velo.client.gui.widget.VeloDraw.fillRounded(context, x, 4, w, 14, 7, 0xC0101014);
		boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
		net.veloclient.velo.client.gui.widget.VeloDraw.fillCircle(context, x + 8f, 11f, 2.5f, blink || left < 0 && !waiting ? 0xFFFF3B47 : 0x60FF3B47);
		context.drawTextWithShadow(textRenderer, label, x + 14, 7, 0xFFFFFFFF);
	}
}
