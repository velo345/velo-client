package net.veloclient.velo.client.hud;

import java.util.Arrays;

/**
 * Real frame times, fed once every frame by {@link HudManager} - also on the frames the HUD is only replayed from
 * {@link HudFrameCache}, where a module's render is not called. Kept twice: as time slots of {@link #SLOT_MS} with the
 * longest frame of each (a graph over wall-clock time that never loses a spike), and as the last frames for the stats.
 */
public final class FrameSampler {

	public static final int SLOT_MS = 32;
	/** Slots kept: 4 s. */
	public static final int SLOTS = 125;

	private static final float[] slotMs = new float[SLOTS];
	private static long slot;
	private static final float[] frames = new float[2000];
	private static int cursor;
	private static int count;
	private static long lastNanos;

	private static long statsAt;
	private static int fps;
	private static int lowFps;
	private static float typicalMs;

	private FrameSampler() {
	}

	public static void frame() {
		long now = System.nanoTime();
		long before = lastNanos;
		lastNanos = now;
		long current = now / (SLOT_MS * 1_000_000L);
		float ms = (now - before) / 1e6f;
		if (before == 0 || ms > 1000) {
			// the first frame, or the HUD was away (F1, a world change): not a frame time
			Arrays.fill(slotMs, 0);
			slot = current;
			return;
		}
		// slots no frame ended in belong to this long frame
		for (long s = Math.max(slot + 1, current - SLOTS + 1); s <= current; s++) {
			slotMs[(int) (s % SLOTS)] = ms;
		}
		int at = (int) (current % SLOTS);
		slotMs[at] = Math.max(slotMs[at], ms);
		slot = current;
		frames[cursor] = ms;
		cursor = (cursor + 1) % frames.length;
		count = Math.min(frames.length, count + 1);
		if (now - statsAt > 250_000_000L) {
			statsAt = now;
			stats();
		}
	}

	private static void stats() {
		float total = 0;
		int recent = 0;
		for (int i = 1; i <= count && total < 500; i++) {
			total += frames[(cursor - i + frames.length) % frames.length];
			recent++;
		}
		fps = total <= 0 ? 0 : Math.round(recent * 1000f / total);
		float[] sorted = Arrays.copyOf(frames, count);
		Arrays.sort(sorted);
		typicalMs = sorted[count / 2];
		int worst = Math.max(1, count / 100);
		float worstTotal = 0;
		for (int i = count - worst; i < count; i++) {
			worstTotal += sorted[i];
		}
		lowFps = worstTotal <= 0 ? 0 : Math.round(worst * 1000f / worstTotal);
	}

	/** FPS over the last half second. */
	public static int fps() {
		return fps;
	}

	/** FPS of the slowest 1% of the last frames. */
	public static int lowFps() {
		return lowFps;
	}

	/** The median frame time in ms. */
	public static float typicalMs() {
		return typicalMs;
	}

	/** The last frame's time in ms. */
	public static float lastMs() {
		return frames[(cursor - 1 + frames.length) % frames.length];
	}

	/** Longest frame of the slot {@code back} slots ago (0: the running one). */
	public static float slotMs(int back) {
		return slotMs[(int) ((slot - back + SLOTS) % SLOTS)];
	}

	/** Whether a frame of {@code ms} stands out of the usual ones. */
	public static boolean spike(float ms) {
		return ms > Math.max(typicalMs * 2f, typicalMs + 4f);
	}
}
