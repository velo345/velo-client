package net.veloclient.velo.client.devtools;

/**
 * Dev-only ({@code -Dvelo.allocMeter=MS}): every MS milliseconds logs how many bytes the render thread allocated per
 * frame, its MB/s and how many young collections ran - exact numbers from the JVM's per-thread allocation counter, no
 * profiler needed (allMB/s = every thread, so work moved to helper threads still counts). Called once per frame from the entity extraction hook (26.x) or the frame probe hook.
 * Line format: {@code [AllocMeter] t=<epoch ms> frames=<n> bytes/frame=<b> renderMB/s=<x> allMB/s=<y> youngGCs=<n>}.
 */
public final class AllocMeter {

	public static final long PERIOD_MS = Long.getLong("velo.allocMeter", 0L);
	private static long windowStart;
	private static long bytesStart;
	private static long gcStart;
	private static long totalStart;
	private static int frames;
	private static com.sun.management.ThreadMXBean threads;
	private static java.util.List<java.lang.management.GarbageCollectorMXBean> young;

	private AllocMeter() {
	}

	/** One frame on the render thread. */
	public static void frame() {
		if (PERIOD_MS <= 0) {
			return;
		}
		try {
			if (threads == null) {
				threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
				young = new java.util.ArrayList<>();
				for (var gc : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
					String name = gc.getName();
					if (name.contains("Young") || name.contains("Minor") || name.equals("ZGC Minor Cycles")) {
						young.add(gc);
					}
				}
			}
			long now = System.currentTimeMillis();
			frames++;
			if (windowStart == 0 || now - windowStart >= PERIOD_MS) {
				long bytes = threads.getCurrentThreadAllocatedBytes();
				long total = -1;
				try {
					total = threads.getTotalThreadAllocatedBytes();
				} catch (Throwable ignored) {
					// older runtime: render thread only
				}
				long gcs = 0;
				for (var gc : young) {
					gcs += gc.getCollectionCount();
				}
				if (windowStart != 0 && frames > 1) {
					double secs = (now - windowStart) / 1000.0;
					net.veloclient.velo.VeloClient.LOGGER.info("[AllocMeter] t={} frames={} bytes/frame={} renderMB/s={} allMB/s={} youngGCs={}",
							now, frames, (bytes - bytesStart) / frames, String.format(java.util.Locale.ROOT, "%.1f", (bytes - bytesStart) / 1e6 / secs),
							String.format(java.util.Locale.ROOT, "%.1f", (total - totalStart) / 1e6 / secs), gcs - gcStart);
				}
				windowStart = now;
				bytesStart = bytes;
				totalStart = total;
				gcStart = gcs;
				frames = 0;
			}
		} catch (Throwable ignored) {
			// dev tool only
		}
	}
}
