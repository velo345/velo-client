package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A bag of animatable values: each id has a resting value and, if the user set any, keyframes. Reading is a pure
 * function of the time, so seeking, scrubbing and exporting always agree. Times are seconds in the owner's own time.
 */
public final class Anim {

	public static final class Key {
		public double t;
		public double v;
		/** How the value travels from this key to the next one. */
		public String ease;

		public Key() {
		}

		public Key(double t, double v, String ease) {
			this.t = t;
			this.v = v;
			this.ease = ease;
		}
	}

	/** Keys closer than this are the same key (half a frame at 60 fps). */
	public static final double SAME = 1 / 120.0;

	public Map<String, Double> base = new TreeMap<>();
	public Map<String, List<Key>> keys = new TreeMap<>();

	public double get(Param p, double t) {
		List<Key> k = keys.get(p.id());
		if (k == null || k.isEmpty()) {
			return base.getOrDefault(p.id(), p.def());
		}
		return sample(k, t, p.type());
	}

	public double get(String id, double t, double def) {
		List<Key> k = keys.get(id);
		return k == null || k.isEmpty() ? base.getOrDefault(id, def) : sample(k, t, Param.Type.NUMBER);
	}

	public boolean has(String id) {
		return base.containsKey(id) || animated(id);
	}

	public boolean animated(String id) {
		List<Key> k = keys.get(id);
		return k != null && !k.isEmpty();
	}

	/** The user changed a value: a key while the value is animated, the resting value otherwise. */
	public void set(String id, double t, double v) {
		if (animated(id)) {
			key(id, t, v, null);
		} else {
			base.put(id, v);
		}
	}

	/** Adds a key or moves the value of the one already there; {@code ease} null keeps what it had. */
	public Key key(String id, double t, double v, String ease) {
		List<Key> list = keys.computeIfAbsent(id, x -> new ArrayList<>());
		Key k = at(id, t);
		if (k == null) {
			String before = "Smooth";
			int i = 0;
			while (i < list.size() && list.get(i).t < t) {
				before = list.get(i++).ease;
			}
			k = new Key(t, v, ease == null ? before : ease);
			list.add(i, k);
		} else {
			k.v = v;
			if (ease != null) {
				k.ease = ease;
			}
		}
		return k;
	}

	public Key at(String id, double t) {
		List<Key> list = keys.get(id);
		if (list != null) {
			for (Key k : list) {
				if (Math.abs(k.t - t) < SAME) {
					return k;
				}
			}
		}
		return null;
	}

	/** Removes a key; the last one leaves its value behind as the resting value. */
	public void remove(String id, Key k) {
		List<Key> list = keys.get(id);
		if (list != null && list.remove(k) && list.isEmpty()) {
			keys.remove(id);
			base.put(id, k.v);
		}
	}

	/** Moves a key in time; one it lands on is replaced. */
	public void move(String id, Key k, double t) {
		List<Key> list = keys.get(id);
		if (list != null && list.contains(k)) {
			list.removeIf(o -> o != k && Math.abs(o.t - t) < SAME);
			k.t = t;
			list.sort((a, b) -> Double.compare(a.t, b.t));
		}
	}

	public void clear(String id) {
		base.remove(id);
		keys.remove(id);
	}

	public void shift(double by) {
		keys.values().forEach(l -> l.forEach(k -> k.t += by));
	}

	public Anim copy() {
		Anim a = new Anim();
		a.base.putAll(base);
		keys.forEach((id, l) -> {
			List<Key> c = new ArrayList<>();
			l.forEach(k -> c.add(new Key(k.t, k.v, k.ease)));
			a.keys.put(id, c);
		});
		return a;
	}

	private static double sample(List<Key> list, double t, Param.Type type) {
		int n = list.size();
		if (t <= list.get(0).t) {
			return list.get(0).v;
		}
		if (t >= list.get(n - 1).t) {
			return list.get(n - 1).v;
		}
		int lo = 0;
		int hi = n - 1;
		while (hi - lo > 1) {
			int mid = (lo + hi) >>> 1;
			if (list.get(mid).t <= t) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		Key a = list.get(lo);
		Key b = list.get(hi);
		if (type == Param.Type.TOGGLE || type == Param.Type.CHOICE) {
			return a.v;
		}
		double x = (t - a.t) / Math.max(1e-9, b.t - a.t);
		if (type == Param.Type.COLOR) {
			return Colors.mix((int) a.v, (int) b.v, Math.max(0, Math.min(1, Ease.apply(a.ease, x)))) & 0xFFFFFF;
		}
		if ("Smooth".equals(a.ease)) {
			// a spline through the neighbours that never overshoots: several smooth keys in a row flow instead of stopping
			double d = (b.v - a.v) / (b.t - a.t);
			double before = lo > 0 ? (a.v - list.get(lo - 1).v) / Math.max(1e-9, a.t - list.get(lo - 1).t) : 0;
			double after = hi < n - 1 ? (list.get(hi + 1).v - b.v) / Math.max(1e-9, list.get(hi + 1).t - b.t) : 0;
			double ma = slope(before, d) * (b.t - a.t);
			double mb = slope(d, after) * (b.t - a.t);
			double x2 = x * x;
			double x3 = x2 * x;
			return (2 * x3 - 3 * x2 + 1) * a.v + (x3 - 2 * x2 + x) * ma + (-2 * x3 + 3 * x2) * b.v + (x3 - x2) * mb;
		}
		return a.v + (b.v - a.v) * Ease.apply(a.ease, x);
	}

	private static double slope(double d0, double d1) {
		return d0 * d1 <= 0 ? 0 : 2 * d0 * d1 / (d0 + d1);
	}
}
