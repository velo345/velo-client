package net.veloclient.velo.client.report;

/** The longest frame of each of the last 60 seconds, menus and long stalls included. Render thread, no allocation. */
final class FrameTimes {

	private static final int SECONDS = 60;
	private static final float[] worst = new float[SECONDS];
	private static final long[] second = new long[SECONDS];
	private static long last;

	private FrameTimes() {
	}

	/** Every rendered frame. */
	static void frame() {
		long now = System.nanoTime();
		float ms = last == 0 ? 0 : (now - last) / 1e6f;
		last = now;
		long s = now / 1_000_000_000L;
		int at = (int) Math.floorMod(s, (long) SECONDS);
		if (second[at] != s) {
			second[at] = s;
			worst[at] = ms;
		} else if (ms > worst[at]) {
			worst[at] = ms;
		}
	}

	/** {the longest frame in ms, how many seconds ago it was}, or null before the first frame. */
	static float[] worst() {
		long now = System.nanoTime() / 1_000_000_000L;
		float[] best = null;
		for (int i = 0; i < SECONDS; i++) {
			if (worst[i] > 0 && now - second[i] < SECONDS && (best == null || worst[i] > best[0])) {
				best = new float[] {worst[i], now - second[i]};
			}
		}
		return best;
	}
}
