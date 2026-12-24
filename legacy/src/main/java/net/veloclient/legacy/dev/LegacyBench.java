package net.veloclient.legacy.dev;

import net.minecraft.client.Minecraft;
import net.veloclient.legacy.VeloLegacy;

import java.util.Arrays;

/** Dev only ({@code -Dvelo.legacyBench=true} with the tour): 20 s of turning in a normal world, average and 1% low. */
public final class LegacyBench {

	private static final boolean ON = Boolean.getBoolean("velo.legacyBench");
	private static final long[] NANOS = new long[400_000];
	private static int count;
	private static long last;
	private static boolean measuring;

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
		if (ticks == 400) {
			measuring = true;
		}
		if (ticks == 800) {
			measuring = false;
			report();
			mc.stop();
		}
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
		VeloLegacy.LOGGER.info(String.format("BENCH frames=%d avg=%.0f low1=%.0f worstMs=%.1f", count,
				count * 1e9 / total, tail * 1e9 / slow, sorted[count - 1] / 1e6));
	}
}
