package net.veloclient.velo.client.util;

/**
 * Dev measuring aid: {@code -Dvelo.perfAB=name,name} switches the named optimisations off in every odd period of
 * {@code -Dvelo.perfABms} (default 1000 ms) of wall-clock time, so one run measures both sides under the same load (the
 * bench script splits frames by the same clock). A daemon thread flips one static flag, so the hot paths only read a
 * boolean. Without the property nothing runs and every optimisation stays on.
 */
public final class PerfAB {

	// names separated by "," or "+" (the bench scripts turn commas into spaces)
	private static final String NAMES = "," + System.getProperty("velo.perfAB", "").replace('+', ',') + ",";
	private static final long PERIOD = Long.getLong("velo.perfABms", 1000L);
	/** True while the A/B "off" half is running. */
	public static volatile boolean offPhase;
	/** Dev checks: when set, the timer thread stops flipping {@link #offPhase} and {@link #setManual} decides. */
	private static volatile boolean manual;

	static {
		if (NAMES.length() > 2) {
			Thread t = new Thread(() -> {
				while (true) {
					if (!manual) {
						offPhase = (System.currentTimeMillis() / PERIOD) % 2 == 1;
					}
					try {
						Thread.sleep(1);
					} catch (InterruptedException e) {
						return;
					}
				}
			}, "Velo perf A/B");
			t.setDaemon(true);
			t.start();
		}
	}

	private PerfAB() {
	}

	/** Pixel checks: fixes the A/B half by hand (true = the optimisations are off) until the run ends. */
	public static void setManual(boolean off) {
		manual = true;
		offPhase = off;
	}

	/** Whether the named optimisation takes part in the A/B (read once into a static final by the caller). */
	public static boolean listed(String name) {
		return NAMES.contains("," + name + ",");
	}
}
