package net.veloclient.velo.devbuild.rewind.studio;

import net.veloclient.velo.devbuild.rewind.RewindEdits;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Between a recording's ticks and the seconds they take in the cut: a clip with a speed track plays some ticks slower
 * than others. Worked out once per change of the speed.
 */
public final class ClipTime {

	private static final Map<StudioProject.Item, ClipTime> CACHE = new WeakHashMap<>();

	/** at[i] = seconds until tick i of the clip. */
	private final double[] at;
	private final int stamp;

	private ClipTime(RewindEdits.Clip c, int stamp) {
		this.stamp = stamp;
		at = new double[Math.max(1, c.length) + 1];
		RewindEdits.Track speed = c.tracks.get("speed");
		boolean on = speed != null && speed.active();
		for (int i = 1; i < at.length; i++) {
			Double v = on ? c.value("speed", i - 0.5) : null;
			at[i] = at[i - 1] + 0.05 / Math.max(0.05, Math.min(8, v == null ? 1 : v));
		}
	}

	public static synchronized ClipTime of(StudioProject.Item item) {
		int stamp = stamp(item.clip);
		ClipTime t = CACHE.get(item);
		if (t == null || t.stamp != stamp) {
			t = new ClipTime(item.clip, stamp);
			CACHE.put(item, t);
		}
		return t;
	}

	public static synchronized void forget(StudioProject.Item item) {
		CACHE.remove(item);
	}

	private static int stamp(RewindEdits.Clip c) {
		int h = c.length;
		RewindEdits.Track speed = c.tracks.get("speed");
		if (speed != null) {
			h = h * 31 + (speed.global == null ? 0 : speed.global.hashCode());
			for (var e : speed.keys.entrySet()) {
				h = h * 31 + e.getKey();
				h = h * 31 + Double.hashCode(e.getValue().value);
				h = h * 31 + String.valueOf(e.getValue().interp).hashCode();
			}
		}
		return h;
	}

	public double seconds() {
		return at[at.length - 1];
	}

	/** Seconds from the clip's start until a tick (with fraction) of the clip. */
	public double seconds(double tick) {
		if (tick <= 0) {
			return tick * 0.05;
		}
		if (tick >= at.length - 1) {
			return seconds() + (tick - at.length + 1) * 0.05;
		}
		int i = (int) tick;
		return at[i] + (at[i + 1] - at[i]) * (tick - i);
	}

	/** The clip's tick (with fraction) after some seconds. */
	public double tick(double seconds) {
		if (seconds <= 0) {
			return 0;
		}
		if (seconds >= seconds()) {
			return at.length - 1;
		}
		int lo = 0;
		int hi = at.length - 1;
		while (hi - lo > 1) {
			int mid = (lo + hi) >>> 1;
			if (at[mid] <= seconds) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return lo + (seconds - at[lo]) / Math.max(1e-9, at[hi] - at[lo]);
	}
}
