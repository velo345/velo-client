package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.Ease;
import net.veloclient.velo.devbuild.rewind.studio.Param;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;

/** Something with values that can change over time - what the inspector's rows and the keyframe lanes work on. */
abstract class Target {

	/** Every change makes a keyframe. */
	static boolean auto;

	final String name;

	Target(String name) {
		this.name = name;
	}

	abstract Param param(String id);

	/** The playhead in this thing's own time. */
	abstract double now();

	abstract double toProject(double t);

	abstract double fromProject(double t);

	abstract double get(Param p, double t);

	abstract void set(Param p, double v);

	abstract List<String> animated();

	abstract List<Double> times(String id);

	abstract void put(String id, double t, double v);

	abstract void drop(String id, double t);

	abstract void move(String id, double from, double to);

	abstract String ease(String id, double t);

	abstract void ease(String id, double t, String ease);

	abstract void clear(String id);

	abstract boolean has(String id);

	List<String> eases() {
		return Ease.NAMES;
	}

	boolean curves() {
		return true;
	}

	boolean animated(String id) {
		return !times(id).isEmpty();
	}

	static double tolerance() {
		return Studio.project == null ? 0.01 : 0.5 / Math.max(10, Studio.project.fps);
	}

	/** The key at {@code t}, NaN if there is none. */
	double near(String id, double t) {
		double best = Double.NaN;
		for (double k : times(id)) {
			if (Math.abs(k - t) <= tolerance() && (Double.isNaN(best) || Math.abs(k - t) < Math.abs(best - t))) {
				best = k;
			}
		}
		return best;
	}

	/** Key here: away with it; none: one with the value it has now. */
	void flip(Param p) {
		double at = near(p.id(), now());
		if (Double.isNaN(at)) {
			put(p.id(), now(), get(p, now()));
		} else {
			double v = get(p, at);
			drop(p.id(), at);
			if (!animated(p.id())) {
				boolean a = auto;
				auto = false;
				set(p, v);
				auto = a;
			}
		}
	}

	/** The next key in a direction, NaN if there is none. */
	double beside(String id, int dir) {
		double best = Double.NaN;
		for (double k : times(id)) {
			if (dir > 0 ? k > now() + tolerance() && (Double.isNaN(best) || k < best) : k < now() - tolerance() && (Double.isNaN(best) || k > best)) {
				best = k;
			}
		}
		return best;
	}

	/** Values kept in an {@link Anim}. */
	static final class Of extends Target {
		final Anim anim;
		/** More of the same kind that get the same values (several clips selected). */
		final List<Anim> also = new ArrayList<>();
		private final Function<String, Param> params;
		private final DoubleSupplier now;
		private final DoubleUnaryOperator to;
		private final DoubleUnaryOperator from;

		Of(String name, Anim anim, Function<String, Param> params, DoubleSupplier now, DoubleUnaryOperator to, DoubleUnaryOperator from) {
			super(name);
			this.anim = anim;
			this.params = params;
			this.now = now;
			this.to = to;
			this.from = from;
		}

		@Override
		Param param(String id) {
			return params.apply(id);
		}

		@Override
		double now() {
			return now.getAsDouble();
		}

		@Override
		double toProject(double t) {
			return to.applyAsDouble(t);
		}

		@Override
		double fromProject(double t) {
			return from.applyAsDouble(t);
		}

		@Override
		double get(Param p, double t) {
			return anim.get(p, t);
		}

		@Override
		void set(Param p, double v) {
			set(anim, p, v);
			also.forEach(a -> set(a, p, v));
		}

		private void set(Anim a, Param p, double v) {
			double at = near(p.id(), now());
			if (a == anim && !Double.isNaN(at)) {
				a.key(p.id(), at, v, null);
			} else if (auto && a == anim) {
				a.key(p.id(), now(), v, null);
			} else {
				a.set(p.id(), now(), v);
			}
		}

		@Override
		List<String> animated() {
			List<String> l = new ArrayList<>();
			anim.keys.forEach((id, k) -> {
				if (!k.isEmpty() && param(id) != null) {
					l.add(id);
				}
			});
			return l;
		}

		@Override
		List<Double> times(String id) {
			List<Anim.Key> k = anim.keys.get(id);
			return k == null ? List.of() : k.stream().map(x -> x.t).toList();
		}

		private Anim.Key exact(String id, double t) {
			List<Anim.Key> l = anim.keys.get(id);
			Anim.Key best = null;
			if (l != null) {
				for (Anim.Key k : l) {
					if (Math.abs(k.t - t) < 0.02 && (best == null || Math.abs(k.t - t) < Math.abs(best.t - t))) {
						best = k;
					}
				}
			}
			return best;
		}

		@Override
		void put(String id, double t, double v) {
			anim.key(id, t, v, null);
		}

		@Override
		void drop(String id, double t) {
			Anim.Key k = exact(id, t);
			if (k != null) {
				anim.remove(id, k);
			}
		}

		@Override
		void move(String id, double from, double to) {
			Anim.Key k = exact(id, from);
			if (k != null) {
				anim.move(id, k, to);
			}
		}

		@Override
		String ease(String id, double t) {
			Anim.Key k = exact(id, t);
			return k == null || k.ease == null ? "Smooth" : k.ease;
		}

		@Override
		void ease(String id, double t, String ease) {
			Anim.Key k = exact(id, t);
			if (k != null) {
				k.ease = ease;
			}
		}

		@Override
		void clear(String id) {
			anim.clear(id);
			also.forEach(a -> a.clear(id));
		}

		@Override
		boolean has(String id) {
			return anim.has(id);
		}
	}

	/** What a recording's clip keeps by tick: the camera, the world, the game's sounds. */
	static final class Tracks extends Target {
		private final RewindEdits.Clip clip;
		private final DoubleSupplier now;
		private final DoubleUnaryOperator to;
		private final DoubleUnaryOperator from;

		Tracks(String name, RewindEdits.Clip clip, DoubleSupplier now, DoubleUnaryOperator to, DoubleUnaryOperator from) {
			super(name);
			this.clip = clip;
			this.now = now;
			this.to = to;
			this.from = from;
		}

		static Param of(String id) {
			RewindEdits.Property p = RewindEdits.property(id);
			if (p == null) {
				return null;
			}
			return new Param(p.id(), p.label(), p.group(), "°".equals(p.unit()) && !p.id().equals("fov") ? Param.Type.ANGLE : Param.Type.NUMBER, p.min(), p.max(),
					p.step(), p.def(), p.unit(), List.of());
		}

		@Override
		Param param(String id) {
			return of(id);
		}

		@Override
		double now() {
			return now.getAsDouble();
		}

		@Override
		double toProject(double t) {
			return to.applyAsDouble(t);
		}

		@Override
		double fromProject(double t) {
			return from.applyAsDouble(t);
		}

		private static int tick(double t) {
			return (int) Math.round(t * 20);
		}

		@Override
		double get(Param p, double t) {
			Double v = clip.value(p.id(), t * 20);
			return v == null ? p.def() : v;
		}

		@Override
		void set(Param p, double v) {
			RewindEdits.Track t = clip.track(p.id());
			if (!t.keys.isEmpty() || auto) {
				put(p.id(), now(), v);
			} else {
				t.global = v;
			}
		}

		@Override
		List<String> animated() {
			List<String> l = new ArrayList<>();
			clip.tracks.forEach((id, t) -> {
				if (!t.keys.isEmpty() && RewindEdits.property(id) != null) {
					l.add(id);
				}
			});
			return l;
		}

		@Override
		List<Double> times(String id) {
			RewindEdits.Track t = clip.tracks.get(id);
			return t == null ? List.of() : t.keys.keySet().stream().map(k -> k / 20.0).toList();
		}

		@Override
		double near(String id, double t) {
			RewindEdits.Track k = clip.tracks.get(id);
			return k != null && k.keys.containsKey(tick(t)) ? tick(t) / 20.0 : Double.NaN;
		}

		@Override
		void put(String id, double t, double v) {
			RewindEdits.Key k = clip.track(id).keys.computeIfAbsent(tick(t), x -> new RewindEdits.Key());
			k.value = v;
		}

		@Override
		void drop(String id, double t) {
			clip.track(id).keys.remove(tick(t));
		}

		@Override
		void move(String id, double from, double to) {
			RewindEdits.Key k = clip.track(id).keys.remove(tick(from));
			if (k != null) {
				clip.track(id).keys.put(Math.max(0, tick(to)), k);
			}
		}

		@Override
		String ease(String id, double t) {
			RewindEdits.Key k = clip.track(id).keys.get(tick(t));
			return k == null ? "Smooth" : k.interp;
		}

		@Override
		void ease(String id, double t, String ease) {
			RewindEdits.Key k = clip.track(id).keys.get(tick(t));
			if (k != null) {
				k.interp = ease;
			}
		}

		@Override
		List<String> eases() {
			return RewindEdits.INTERPOLATIONS;
		}

		@Override
		boolean curves() {
			return false;
		}

		@Override
		void clear(String id) {
			clip.tracks.remove(id);
		}

		@Override
		boolean has(String id) {
			RewindEdits.Track t = clip.tracks.get(id);
			return t != null && t.active();
		}
	}
}
