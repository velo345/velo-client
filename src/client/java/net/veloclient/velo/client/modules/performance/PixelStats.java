package net.veloclient.velo.client.modules.performance;

import java.util.HashMap;
import java.util.Map;

/** Profiling aid (-Dvelo.renderProfile=true): how big, in pixels at 1080p, are the entities the extraction looks at. */
public final class PixelStats {

	private static final boolean ON = Boolean.getBoolean("velo.renderProfile");
	private static final Map<String, int[]> HIST = new HashMap<>();
	private static long last;
	private static int frames;

	private PixelStats() {
	}

	public static void sample(String type, double extent, double distSq) {
		if (!ON) {
			return;
		}
		double px = extent / Math.max(0.5, Math.sqrt(distSq)) * 771.0;
		int b = px < 0.5 ? 0 : px < 1 ? 1 : px < 2 ? 2 : px < 4 ? 3 : px < 8 ? 4 : px < 16 ? 5 : px < 64 ? 6 : 7;
		HIST.computeIfAbsent(type, k -> new int[8])[b]++;
	}

	public static void frame() {
		if (!ON) {
			return;
		}
		frames++;
		long now = System.nanoTime();
		if (now - last > 8_000_000_000L) {
			if (last != 0) {
				StringBuilder sb = new StringBuilder("Velo entity px histogram per frame (<.5,<1,<2,<4,<8,<16,<64,more): ");
				HIST.forEach((k, v) -> {
					sb.append(k).append('[');
					for (int i = 0; i < 8; i++) {
						sb.append(Math.round(v[i] * 10.0 / frames) / 10.0).append(i < 7 ? " " : "");
					}
					sb.append("] ");
				});
				net.veloclient.velo.VeloClient.LOGGER.info(sb.toString());
			}
			last = now;
			frames = 0;
			HIST.clear();
		}
	}
}
