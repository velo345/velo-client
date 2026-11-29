package net.veloclient.launcher.launch;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.management.OperatingSystemMXBean;
import net.veloclient.launcher.data.LauncherSettings;
import net.veloclient.launcher.instance.Instance;
import net.veloclient.launcher.instance.InstancePaths;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Picks how much memory (and which garbage collector) a profile gets, instead of a flat 4 GB that
 * starves heavy modpacks on big PCs and makes small PCs swap.
 *
 * <p>How "Automatic" decides:
 * <ol>
 * <li><b>Learned</b> - after you've played a profile, the game records how much heap it really
 * needed (live data after garbage collection, see {@code MemoryStatsRecorder}) - the highest of
 * recent sessions, slowly forgetting old ones, so one short lobby session can't shrink the next
 * heavy one into an out-of-memory crash. Sessions that came close to running out get extra.</li>
 * <li><b>Estimated</b> - before that: a baseline plus extra for each mod beyond the bundled ones,
 * render distance above 12, resource pack size and installed shader packs.</li>
 * <li><b>Clamped to the PC</b> - a fixed tier per amount of installed RAM (never a big share of
 * it, the game needs 1.5-4 GB outside its heap too). Free memory right now can lower it, but
 * never below what the profile needs - a too-small heap crashes the game just as surely.</li>
 * </ol>
 *
 * <p>The heap is <b>not</b> claimed up front any more: {@code -Xms} starts small and G1 grows it
 * only as the game really needs, and hands unused memory back to the OS when it's idle. Claiming
 * the whole maximum at launch ({@code -Xms=-Xmx} + {@code AlwaysPreTouch}) made every session cost
 * its worst case from the first second, which is exactly what pushed PCs into swap and froze them;
 * on Windows it also reserved the whole heap against the page file (commit limit), so the GPU
 * driver's own allocations failed instead.
 */
public final class MemoryPlanner {

	private static final int BASELINE_MB = 1700;
	private static final int CEILING_MB = 10240;
	private static final int BUNDLED_MODS = 20;
	/** Kept free for the OS, the launcher and short spikes, on top of the whole game process. */
	private static final int SAFETY_MB = 1024;
	/** Below this the game can't even load a world with Velo's modules - lowering further only trades a swap for a crash. */
	private static final int ABSOLUTE_MIN_MB = 2048;

	public enum Gc { G1, ZGC }

	/**
	 * {@code relaxedHeap}: enough free memory right now that the heap may stay bigger between collections (free-ratio
	 * 40-70 instead of 10-30) - half the collections, measured 2026-11-29 (91 -> 41 a minute, +2% FPS, ~180 MB more RAM).
	 */
	public record Plan(int maxMb, int minMb, Gc gc, boolean automatic, List<String> reasons, String warning, boolean relaxedHeap) {
		public String summary() {
			return String.format(Locale.ROOT, "%.1f GB, %s", maxMb / 1024.0, gc == Gc.ZGC ? "ZGC (low-pause)" : "G1");
		}
	}

	private MemoryPlanner() {
	}

	public static Plan plan(Instance instance) {
		LauncherSettings.Data settings = LauncherSettings.get();
		long totalMb = totalSystemMb();
		long availableMb = availableSystemMb();
		List<String> reasons = new ArrayList<>();
		String warning = null;

		boolean profileOverride = instance != null && instance.ramMaxMb() != null && !isLegacyDefault(instance);
		int maxMb;
		int needMb;
		boolean automatic;
		if (profileOverride) {
			maxMb = instance.ramMaxMb();
			needMb = maxMb;
			automatic = false;
			reasons.add("Set manually for this profile");
		} else if (settings.memoryMode == LauncherSettings.MemoryMode.FIXED) {
			maxMb = settings.fixedMemoryMb;
			needMb = maxMb;
			automatic = false;
			reasons.add("Fixed amount from launcher settings");
		} else {
			automatic = true;
			int[] auto = automaticMb(instance, totalMb, reasons);
			maxMb = auto[0];
			needMb = auto[1];
		}

		// Heap + the game's native memory should fit into what's free right now. Automatic may give
		// up its headroom for that, but never what the profile needs; manual amounts are respected.
		int overhead = nativeOverheadMb(instance);
		if (availableMb > 0) {
			long budget = availableMb - overhead - SAFETY_MB;
			if (automatic && maxMb > budget) {
				int fitted = (int) Math.max(needMb, Math.round(budget / 256.0) * 256);
				if (fitted < maxMb) {
					reasons.add(String.format(Locale.ROOT, "Lowered from %.1f GB to fit free memory (%.1f GB free)", maxMb / 1024.0, availableMb / 1024.0));
					maxMb = fitted;
				}
			}
			if (maxMb > budget) {
				warning = String.format(Locale.ROOT, "Only %.1f GB is free right now but this profile needs about %.1f GB (game + safety margin) - close other programs (browser, Discord...) before playing.",
						availableMb / 1024.0, (maxMb + overhead + SAFETY_MB) / 1024.0);
			}
		}
		if (maxMb + overhead > totalMb - 1536) {
			warning = String.format(Locale.ROOT, "%.1f GB for the game is too much for this %.0f GB PC - it may freeze when memory runs out. Switch to Automatic.",
					maxMb / 1024.0, totalMb / 1024.0);
		}

		Gc gc = switch (settings.gc) {
			case ZGC -> Gc.ZGC;
			case G1 -> Gc.G1;
			// Automatic: ZGC where memory allows it. Measured 2026-11-08 (26.2, moving, 4 GB heap): G1's young pauses
			// (10-20 ms, 30+ per 40 s) were 10 of the 11 frames over 15 ms; generational ZGC raised the 1% lows from
			// ~190 to ~230 FPS and the 0.1% lows from ~70 to ~85, but the process used ~1.8 GB more (4.8 vs 3.0 GB).
			// So: ZGC only on 16 GB+ PCs with that much free right now, else G1 (the most memory-efficient).
			default -> {
				long zgcExtra = Math.round(maxMb * 0.45);
				boolean roomy = totalMb >= 15_000 && (availableMb <= 0 || availableMb - overhead - SAFETY_MB - maxMb - zgcExtra >= 0);
				if (roomy) {
					reasons.add("ZGC: smoother frames, enough free memory for it");
				}
				yield roomy ? Gc.ZGC : Gc.G1;
			}
		};
		// A third of the maximum, 1-2 GB (as up to 1.5.1). 1.6.0 started at 512 MB so the game would give its loading peak
		// back, but the small heap then made Java collect two to three times as often while playing - measured 2026-11-28:
		// 77 vs 38 collections in the same 50 s and 4% fewer FPS here, 93 collections a minute with 14.6 ms pauses on a
		// player's Windows PC (VELO-218), worse while recording clips. FPS first: the floor is back.
		int minMb = Math.min(maxMb, Math.max(1024, Math.min(2048, maxMb / 3)));
		// Free memory decides how tightly G1 keeps the heap (owner 2026-11-29: "based on free RAM, not just RAM"): with at least
		// 1.5 GB still free after the whole budget (heap at its maximum + the game's native memory + the safety margin), the
		// heap may stay roomy and Java collects half as often. Tight or unknown: as up to 1.5.1 (gives memory back quickly).
		boolean relaxed = gc == Gc.G1 && availableMb > 0 && availableMb - overhead - SAFETY_MB - maxMb >= 1536;
		if (relaxed) {
			reasons.add("Fewer garbage collections: enough free memory for a roomier heap");
		}
		return new Plan(maxMb, minMb, gc, automatic, reasons, warning, relaxed);
	}

	/**
	 * Old launcher versions saved exactly 4096/4096 whenever the settings dialog was confirmed,
	 * even without touching the sliders - indistinguishable from "never chosen", so treated as
	 * automatic. Any other value is a real choice and respected.
	 */
	public static boolean isLegacyDefault(Instance instance) {
		return instance.ramMaxMb() != null && instance.ramMaxMb() == 4096 && (instance.ramMinMb() == null || instance.ramMinMb() == 4096);
	}

	/** The most heap Automatic ever hands out on a PC with {@code totalMb} of RAM. */
	static int tierCapMb(long totalMb) {
		if (totalMb <= 4608) {
			return 1792;
		}
		if (totalMb <= 6656) {
			return 2560;
		}
		if (totalMb <= 8704) {
			return 3584;
		}
		if (totalMb <= 12800) {
			return 4608;
		}
		if (totalMb <= 16896) {
			return 6144;
		}
		if (totalMb <= 25088) {
			return 7168;
		}
		if (totalMb <= 33280) {
			return 8192;
		}
		return CEILING_MB;
	}

	/** @return {target heap, least heap this profile should run with} */
	private static int[] automaticMb(Instance instance, long totalMb, List<String> reasons) {
		// What the setup needs (mods, render distance, packs, shaders) - always the floor.
		int need = BASELINE_MB;
		if (instance != null) {
			int mods = countJars(InstancePaths.modsDir(instance.id()));
			if (mods > BUNDLED_MODS) {
				need += (mods - BUNDLED_MODS) * 45; // 2026-11-16: big modpacks (100-160 mods) ran short at 35
				reasons.add(mods + " mods installed");
			}
			int renderDistance = readRenderDistance(InstancePaths.gameDir(instance.id()));
			if (renderDistance > 12) {
				need += (renderDistance - 12) * 90;
				reasons.add("Render distance " + renderDistance);
			}
			long packsMb = folderSizeMb(InstancePaths.resourcePacksDir(instance.id()));
			if (packsMb > 50) {
				need += (int) Math.min(1536, packsMb * 0.8);
				reasons.add(packsMb + " MB of resource packs");
			}
			if (countFiles(InstancePaths.shaderPacksDir(instance.id())) > 0) {
				need += 700;
				reasons.add("Shader packs installed");
			}
		}
		int target = (int) (need * 1.5);
		int minimumNeed = (int) (need * 1.2);
		// What recent sessions really used can only RAISE that: a session spent in the menu or a quiet area measured
		// ~700 MB, and Automatic then handed a 50-mod profile on a 32 GB PC just 2 GB (2026-11-06, bug report).
		Learned learned = instance == null ? null : readLearned(instance);
		if (learned != null) {
			double headroom = learned.gcPercent > 3 || learned.nearOom ? 2.0 : 1.7;
			int learnedTarget = (int) (learned.peakLiveMb * headroom) + 384;
			int learnedNeed = (int) (learned.peakLiveMb * (learned.nearOom ? 1.6 : 1.35)) + 384;
			if (learnedTarget > target) {
				reasons.add(String.format(Locale.ROOT, "Recent sessions needed up to %.1f GB%s", learned.peakLiveMb / 1024.0,
						learned.nearOom ? " and nearly ran out" : learned.gcPercent > 3
								? String.format(Locale.ROOT, " and spent %.0f%% of the time collecting garbage", learned.gcPercent) : ""));
			}
			target = Math.max(target, learnedTarget);
			minimumNeed = Math.max(minimumNeed, learnedNeed);
		}
		// A PC with plenty of RAM gets plenty: fewer, shorter garbage collections cost nothing there.
		int pcFloor = totalMb >= 30_000 ? 6144 : totalMb >= 15_000 ? 4096 : totalMb >= 11_000 ? 3072 : 0;
		if (pcFloor > target) {
			target = pcFloor;
			reasons.add(String.format(Locale.ROOT, "Room to spare on this %.0f GB PC", totalMb / 1024.0));
		}
		if (reasons.isEmpty()) {
			reasons.add("Standard setup");
		}

		// A start that ran out of memory never gets to write its stats - remember it from its crash report instead.
		int oomFloor = instance == null ? 0 : recentOomFloorMb(instance);
		if (oomFloor > minimumNeed) {
			minimumNeed = oomFloor;
			target = Math.max(target, oomFloor);
			reasons.add("The last start ran out of memory");
		}
		int cap = tierCapMb(totalMb);
		minimumNeed = Math.max(Math.min(ABSOLUTE_MIN_MB, cap), Math.min(minimumNeed, cap));
		int result = Math.max(minimumNeed, Math.min(cap, target));
		if (result == cap && target > cap) {
			reasons.add(String.format(Locale.ROOT, "Capped to keep your %.0f GB PC responsive", totalMb / 1024.0));
		}
		return new int[] {roundUp256(result), roundUp256(minimumNeed)};
	}

	private static int roundUp256(int mb) {
		return (mb + 255) / 256 * 256;
	}

	/**
	 * Memory the game uses outside its heap: class metadata and JIT code for every mod, native
	 * buffers (Sodium, LWJGL), the GPU driver's own allocations (Vulkan on 26.2 maps a lot of it
	 * into the process), thread stacks. Measured: 1.5-4 GB resident beyond the heap with big packs.
	 */
	public static int nativeOverheadMb(Instance instance) {
		int overhead = 1300;
		if (instance != null) {
			overhead += countJars(InstancePaths.modsDir(instance.id())) * 15;
			if (countFiles(InstancePaths.shaderPacksDir(instance.id())) > 0) {
				overhead += 450;
			}
		}
		return overhead;
	}

	/** The JVM memory/GC flags for {@code plan} on a game runtime of Java {@code javaFeature}. */
	public static List<String> jvmArgs(Plan plan, int javaFeature) {
		List<String> args = new ArrayList<>();
		args.add("-Xmx" + plan.maxMb() + "m");
		args.add("-Xms" + plan.minMb() + "m");
		// Start-up: the metaspace high-water mark starts at ~21 MB and only grows by collecting - with 130+ mods that was
		// three full-heap "Metadata GC Threshold" collections while the game loads (~0.4 s of stop-the-world, profiled
		// 2026-11-24; the game ends start-up at ~75 MB). Only a threshold, nothing is reserved or touched up front.
		args.add("-XX:MetaspaceSize=192m");
		if (plan.gc() == Gc.ZGC && javaFeature >= 15) {
			// Generational ZGC: pauses well under a millisecond regardless of heap size, and it
			// returns unused memory (ZUncommit, on by default). SoftMaxHeapSize keeps it aiming lower
			// unless the game genuinely needs more.
			args.add("-XX:+UseZGC");
			if (javaFeature >= 21 && javaFeature <= 22) {
				args.add("-XX:+ZGenerational");
			}
			args.add("-XX:SoftMaxHeapSize=" + (int) (plan.maxMb() * 0.8) + "m");
		} else {
			// G1 with a strict pause target and young-gen sizing tuned for Minecraft's huge
			// allocation rate of short-lived objects (the widely used Aikar-style recipe);
			// region size scales with the heap so humongous allocations stay rare.
			args.add("-XX:+UseG1GC");
			// 15 ms instead of the classic 40: same 1% lows in the 2026-11-08 bench, less memory (2.3-2.6 vs 2.9-3.0 GB).
			args.add("-XX:MaxGCPauseMillis=15");
			args.add("-XX:+UnlockExperimentalVMOptions");
			args.add("-XX:G1NewSizePercent=" + (plan.maxMb() >= 8192 ? 30 : 20));
			args.add("-XX:G1MaxNewSizePercent=" + (plan.maxMb() >= 8192 ? 40 : 50));
			args.add("-XX:G1ReservePercent=20");
			args.add("-XX:G1HeapRegionSize=" + (plan.maxMb() > 8192 ? "32M" : plan.maxMb() > 4096 ? "16M" : "8M"));
			args.add("-XX:G1MixedGCCountTarget=4");
			args.add("-XX:InitiatingHeapOccupancyPercent=15");
			args.add("-XX:G1RSetUpdatingPauseTimePercent=5");
			args.add("-XX:+ParallelRefProcEnabled");
			// Give memory back: a periodic concurrent cycle when no GC ran for a while (menus, AFK)
			// lets G1 shrink the heap, and the free-ratio bounds stop it keeping lots of empty heap.
			if (javaFeature >= 12) {
				args.add("-XX:G1PeriodicGCInterval=30000"); // JDK 12+: Java 8 (1.8.9) refuses to start with it
			}
			// how much empty heap G1 keeps: roomy when free memory allows (half the collections), else tight as up to 1.5.1
			args.add("-XX:MinHeapFreeRatio=" + (plan.relaxedHeap() ? 40 : 10));
			args.add("-XX:MaxHeapFreeRatio=" + (plan.relaxedHeap() ? 70 : 30));
			// Velo asks for one collection when the game sits idle in a menu (MemoryTrim): concurrent, so it never pauses
			// the game - and G1 hands the unused heap back to the system at its end.
			args.add("-XX:+ExplicitGCInvokesConcurrent");
		}
		return args;
	}

	// ---- Inputs ----

	private record Learned(long peakLiveMb, double gcPercent, boolean nearOom) {
	}

	private static final java.util.regex.Pattern XMX = java.util.regex.Pattern.compile("-Xmx(\\d+)([mMgG])");

	/**
	 * The heap a crash report from the last two weeks ran out of (plus 1 GB), when that crash is newer than the
	 * memory stats; 0 when there's none.
	 */
	static int recentOomFloorMb(Instance instance) {
		Path dir = InstancePaths.gameDir(instance.id()).resolve("crash-reports");
		Path stats = InstancePaths.gameDir(instance.id()).resolve("velo").resolve("memory-stats.json");
		try (var files = Files.list(dir)) {
			long since = System.currentTimeMillis() - 14L * 24 * 3600 * 1000;
			if (Files.exists(stats)) {
				since = Math.max(since, Files.getLastModifiedTime(stats).toMillis());
			}
			long after = since;
			int floor = 0;
			for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".txt")).toList()) {
				if (Files.getLastModifiedTime(file).toMillis() < after || Files.size(file) > 4_000_000) {
					continue;
				}
				String text = Files.readString(file, StandardCharsets.UTF_8);
				if (!text.contains("java.lang.OutOfMemoryError: Java heap space")) {
					continue;
				}
				java.util.regex.Matcher m = XMX.matcher(text);
				if (m.find()) {
					int mb = Integer.parseInt(m.group(1)) * (m.group(2).equalsIgnoreCase("g") ? 1024 : 1);
					floor = Math.max(floor, mb + 1024);
				}
			}
			return floor;
		} catch (Exception e) {
			return 0;
		}
	}

	private static Learned readLearned(Instance instance) {
		Path file = InstancePaths.gameDir(instance.id()).resolve("velo").resolve("memory-stats.json");
		try {
			if (!Files.exists(file)) {
				return null;
			}
			JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
			long peak = json.get("peakLiveAfterGcMb").getAsLong();
			// Highest of recent sessions (decays slowly), so one light session can't undersize the next.
			if (json.has("recentPeakMb")) {
				peak = Math.max(peak, json.get("recentPeakMb").getAsLong());
			}
			double gc = json.has("gcTimePercent") ? json.get("gcTimePercent").getAsDouble() : 0;
			boolean nearOom = json.has("nearOom") && json.get("nearOom").getAsBoolean();
			return peak > 256 ? new Learned(peak, gc, nearOom) : null;
		} catch (Exception e) {
			return null;
		}
	}

	public static int readRenderDistance(Path gameDir) {
		try {
			Path options = gameDir.resolve("options.txt");
			if (!Files.exists(options)) {
				return 12;
			}
			for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
				if (line.startsWith("renderDistance:")) {
					return Integer.parseInt(line.substring("renderDistance:".length()).trim());
				}
			}
		} catch (Exception ignored) {
			// Default below.
		}
		return 12;
	}

	private static int countJars(Path dir) {
		try (Stream<Path> files = Files.list(dir)) {
			return (int) files.filter(p -> p.toString().endsWith(".jar")).count();
		} catch (Exception e) {
			return 0;
		}
	}

	private static int countFiles(Path dir) {
		try (Stream<Path> files = Files.list(dir)) {
			return (int) files.count();
		} catch (Exception e) {
			return 0;
		}
	}

	private static long folderSizeMb(Path dir) {
		try (Stream<Path> files = Files.walk(dir)) {
			return files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum() / (1024 * 1024);
		} catch (Exception e) {
			return 0;
		}
	}

	public static long totalSystemMb() {
		try {
			return ((OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getTotalMemorySize() / (1024 * 1024);
		} catch (Exception e) {
			return 8192;
		}
	}

	/** Memory the OS can hand out right now (Linux: MemAvailable, which counts reclaimable cache), or -1. */
	public static long availableSystemMb() {
		try {
			if (isLinux()) {
				for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
					if (line.startsWith("MemAvailable:")) {
						return Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
					}
				}
			}
			if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
				// macOS counts file cache as used, so "free" is always tiny there - not a useful limit.
				return -1;
			}
			return ((OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getFreeMemorySize() / (1024 * 1024);
		} catch (Exception e) {
			return -1;
		}
	}

	public static boolean isLinux() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
	}
}
