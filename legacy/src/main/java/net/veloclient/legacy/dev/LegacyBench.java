package net.veloclient.legacy.dev;

import net.minecraft.client.Minecraft;
import net.veloclient.legacy.VeloLegacy;

import java.util.Arrays;

/** Dev only ({@code -Dvelo.legacyBench=true} with the tour): 30 s of turning in a normal world, average and 1% low. */
public final class LegacyBench {

	private static final boolean ON = Boolean.getBoolean("velo.legacyBench");
	private static final long[] NANOS = new long[600_000];
	private static int count;
	private static long last;
	private static boolean measuring;
	/** Render distance and number of client-side mobs of the scene. */
	private static final int DISTANCE = Integer.getInteger("velo.legacyBenchRD", 12);
	private static final int MOBS = Integer.getInteger("velo.legacyBenchMobs", 60);
	private static long cpuStart;
	private static long cpu;
	/** async-profiler library and output file ({@code path,file}): samples every thread while measuring. */
	private static final String PROFILE = System.getProperty("velo.legacyBenchProfile");
	private static java.util.Map<String, Long> threadStart;

	private LegacyBench() {
	}

	static boolean enabled() {
		return ON;
	}

	/** Every frame, from the HUD. */
	public static void frame() {
		if (!measuring) {
			return;
		}
		long now = System.nanoTime();
		if (last != 0 && count < NANOS.length) {
			NANOS[count++] = now - last;
		}
		last = now;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			// one turn in 10 s whatever the frame rate
			mc.player.yaw = (now / 10_000_000_000f * 360f) % 360f;
			mc.player.pitch = 12f;
		}
	}

	static void tick(Minecraft mc, int ticks) {
		if (ticks == 2) {
			mc.options.viewDistance = DISTANCE;
			mc.options.vsync = false;
			mc.options.fpsLimit = 100000;
			org.lwjgl.opengl.Display.setVSyncEnabled(false);
		}
		if (ticks == 100) {
			for (int i = 0; i < MOBS; i++) {
				net.minecraft.entity.living.mob.monster.ZombieEntity mob = new net.minecraft.entity.living.mob.monster.ZombieEntity(mc.world);
				double angle = i * Math.PI * 2 / MOBS;
				double radius = 6 + i % 4 * 4;
				mob.setPosition(mc.player.x + Math.cos(angle) * radius, mc.player.y, mc.player.z + Math.sin(angle) * radius);
				mc.world.addEntity(mob);
			}
		}
		// the world is new in every run: give chunk building time to finish before measuring
		if (ticks == 900) {
			measuring = true;
			cpuStart = cpuTime();
			threadStart = threadTimes();
			profile("start,event=ctimer,interval=1ms,threads");
		}
		if (ticks == 1500) {
			measuring = false;
			cpu = cpuTime() - cpuStart;
			profile("stop,collapsed,threads");
			report();
			reportThreads();
			mc.stop();
		}
	}

	/** CPU nanoseconds of every thread of the process, driver threads included (Linux only, else empty). */
	private static java.util.Map<String, Long> threadTimes() {
		java.util.Map<String, Long> times = new java.util.HashMap<>();
		java.io.File[] tasks = new java.io.File("/proc/self/task").listFiles();
		if (tasks == null) {
			return times;
		}
		for (java.io.File task : tasks) {
			try {
				String name = java.nio.file.Files.readString(task.toPath().resolve("comm")).trim();
				String ran = java.nio.file.Files.readString(task.toPath().resolve("schedstat"));
				times.put(task.getName() + " " + name, Long.parseLong(ran.substring(0, ran.indexOf(' '))));
			} catch (java.io.IOException | RuntimeException gone) {
				// a thread that ended while we listed it
			}
		}
		return times;
	}

	/** Busy milliseconds per frame of each thread that used more than 2 % of one. */
	private static void reportThreads() {
		StringBuilder line = new StringBuilder();
		threadTimes().entrySet().stream()
				.map(e -> java.util.Map.entry(e.getKey(), (e.getValue() - threadStart.getOrDefault(e.getKey(), 0L)) / 1e6 / count))
				.filter(e -> e.getValue() > 0.02 * 30_000 / count)
				.sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
				.forEach(e -> line.append(String.format(" [%s]=%.3f", e.getKey(), e.getValue())));
		VeloLegacy.LOGGER.info("BENCH-THREADS msPerFrame" + line);
	}

	private static void profile(String command) {
		if (PROFILE == null) {
			return;
		}
		String[] p = PROFILE.split(",");
		try {
			java.lang.management.ManagementFactory.getPlatformMBeanServer().invoke(
					new javax.management.ObjectName("com.sun.management:type=DiagnosticCommand"), "jvmtiAgentLoad",
					new Object[]{new String[]{p[0], command + ",file=" + p[1]}}, new String[]{String[].class.getName()});
		} catch (javax.management.JMException e) {
			VeloLegacy.LOGGER.warn("BENCH profiler: " + e);
		}
	}

	private static long cpuTime() {
		return java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
	}

	private static void report() {
		long[] sorted = Arrays.copyOf(NANOS, count);
		Arrays.sort(sorted);
		long total = 0;
		for (long n : sorted) {
			total += n;
		}
		long slow = 0;
		int tail = Math.max(1, count / 100);
		for (int i = count - tail; i < count; i++) {
			slow += sorted[i];
		}
		// the virtual compositor holds a buffer swap for ~36 ms twice a second once the frame limit is off; also
		// report the figures without those frames (they swamp the 1 % low and the worst frame)
		int kept = count;
		while (kept > 0 && sorted[kept - 1] > 25_000_000) {
			kept--;
		}
		long keptSlow = 0;
		int keptTail = Math.max(1, kept / 100);
		for (int i = kept - keptTail; i < kept; i++) {
			keptSlow += sorted[i];
		}
		VeloLegacy.LOGGER.info(String.format("BENCH-NOSTALL stalls=%d low1=%.0f worstMs=%.1f", count - kept, keptTail * 1e9 / keptSlow,
				sorted[kept - 1] / 1e6));
		VeloLegacy.LOGGER.info(String.format("BENCH frames=%d avg=%.0f low1=%.0f worstMs=%.1f frameMs=%.3f renderCpuMs=%.3f rd=%d mobs=%d", count,
				count * 1e9 / total, tail * 1e9 / slow, sorted[count - 1] / 1e6, total / 1e6 / count, cpu / 1e6 / count, DISTANCE, MOBS));
	}
}
