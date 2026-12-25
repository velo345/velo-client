package net.veloclient.velo.devbuild.rewind.studio;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Particle effects in the scene. Where a particle is only depends on the moment and its number, never on the frames
 * before: jumping around, slow motion and an export all show the same.
 */
public final class Effects {

	public static final List<String> SPRITES = List.of("Glow", "Dot", "Pixel", "Flame", "Smoke", "Spark", "Star", "Heart", "Snowflake", "Drop", "Ring", "Leaf",
			"Paper", "Music note", "Bubble", "Cloud", "Picture");
	public static final int PICTURE = SPRITES.size() - 1;
	public static final List<String> SHAPES = List.of("Point", "Ball", "Box", "Disc", "Ring");
	public static final List<String> FACES = List.of("Camera", "Flat", "Tumbling");
	/** So many at most, whatever the values say. */
	public static final int MOST = 6000;

	public static final List<Param> PARAMS = List.of(
			Param.choice("flow", "Comes", "Particles", 0, List.of("Constantly", "In bursts")),
			Param.num("rate", "Per second", "Particles", 0.5, 800, 0.5, 40, ""),
			Param.num("count", "At once", "Particles", 1, 2000, 1, 60, ""),
			Param.num("again", "Again every", "Particles", 0, 60, 0.05, 0, "s"),
			Param.pct("amount", "Amount", "Particles", 1),
			Param.num("life", "Lifetime", "Particles", 0.05, 20, 0.05, 1.5, "s"),
			Param.pct("life_vary", "Lifetime variation", "Particles", 0.3),
			Param.toggle("ready", "Starts full", "Particles", true),
			Param.num("seed", "Variation", "Particles", 1, 99, 1, 1, ""),
			Param.choice("shape", "Comes out of a", "Area", 0, SHAPES),
			Param.num("wide", "Width", "Area", 0, 96, 0.05, 1, ""),
			Param.num("tall", "Height", "Area", 0, 96, 0.05, 1, ""),
			Param.num("deep", "Length", "Area", 0, 96, 0.05, 1, ""),
			Param.num("speed", "Upward speed", "Motion", -40, 40, 0.05, 1, ""),
			Param.pct("speed_vary", "Speed variation", "Motion", 0.3),
			Param.num("spread", "Spread", "Motion", 0, 180, 1, 15, "°"),
			Param.num("out", "Outward speed", "Motion", -40, 40, 0.05, 0, ""),
			Param.num("gravity", "Falling", "Motion", -20, 40, 0.1, 0, ""),
			Param.num("drag", "Slows down", "Motion", 0, 12, 0.05, 0, ""),
			Param.num("swirl", "Swirl", "Motion", -6, 6, 0.05, 0, "x"),
			Param.num("wobble", "Drift around", "Motion", 0, 6, 0.05, 0, ""),
			Param.toggle("land", "Lands on the ground", "Motion", false),
			Param.num("floor", "Ground is below by", "Motion", 0, 64, 0.05, 0, ""),
			Param.toggle("trail", "Leaves a trail", "Motion", true),
			Param.choice("sprite", "Looks like", "Look", 0, SPRITES),
			Param.num("size", "Particle size", "Look", 0.01, 24, 0.01, 0.3, ""),
			Param.num("size_end", "Size at the end", "Look", 0, 12, 0.05, 1, "x"),
			Param.pct("size_vary", "Size variation", "Look", 0.3),
			Param.color("color", "Color", "Look", 0xFFFFFF),
			Param.color("color_mid", "Color halfway", "Look", 0xFFFFFF),
			Param.color("color_end", "Color at the end", "Look", 0xFFFFFF),
			Param.pct("color_vary", "Color variation", "Look", 0),
			Param.toggle("rainbow", "Many colors", "Look", false),
			Param.pct("opacity", "Opacity", "Look", 1),
			Param.pct("fade_in", "Fades in", "Look", 0.1),
			Param.pct("fade_out", "Fades out", "Look", 0.4),
			Param.choice("face", "Faces", "Look", 0, FACES),
			Param.toggle("turned", "Random turn", "Look", false),
			Param.num("spin", "Spin", "Look", -8, 8, 0.05, 0, "x"),
			Param.num("stretch", "Stretch along the way", "Look", 0, 10, 0.05, 0, "x"),
			Param.toggle("shining", "Shines itself", "Look", true),
			Param.num("glow_light", "Light on the world", "Light", 0, 10, 0.05, 0, "x"),
			Param.color("light_color", "Light color", "Light", 0xFFA040),
			Param.num("reach", "Light reach", "Light", 0.5, 96, 0.5, 8, ""),
			Param.num("light", "Minecraft light", "Light", 0, 15, 1, 0, ""),
			Param.toggle("flicker", "Light flickers", "Light", false));

	private static final Map<String, Param> BY_ID = new LinkedHashMap<>();

	static {
		PARAMS.forEach(p -> BY_ID.put(p.id(), p));
	}

	private Effects() {
	}

	/** Which of the values do something right now. */
	public static List<Param> shown(List<Param> all, Anim a, double t, boolean follows) {
		boolean burst = a.get(BY_ID.get("flow"), t) > 0.5;
		int shape = (int) Math.round(a.get(BY_ID.get("shape"), t));
		boolean land = a.get(BY_ID.get("land"), t) > 0.5;
		boolean rainbow = a.get(BY_ID.get("rainbow"), t) > 0.5;
		boolean lit = a.get(BY_ID.get("glow_light"), t) > 0;
		return all.stream().filter(p -> switch (p.id()) {
			case "rate", "ready" -> !burst;
			case "count", "again" -> burst;
			case "wide" -> shape != 0;
			case "tall" -> shape == 2;
			case "deep" -> shape == 2;
			case "floor" -> land;
			case "trail" -> follows;
			case "color", "color_mid", "color_end", "color_vary" -> !rainbow;
			case "light_color", "reach" -> lit;
			case "flicker" -> lit;
			default -> true;
		}).toList();
	}

	// ---- where they are ----

	/** All particles of a moment. Places are in the world. */
	public static final class Swarm {
		public int n;
		public double[] x = new double[64];
		public double[] y = new double[64];
		public double[] z = new double[64];
		/** Where to and how fast, per second. */
		public float[] vx = new float[64];
		public float[] vy = new float[64];
		public float[] vz = new float[64];
		public float[] size = new float[64];
		public float[] turn = new float[64];
		/** A direction of its own, for those that tumble. */
		public float[] tumble = new float[64];
		public int[] color = new int[64];
		/** What they were made from; null = has to be made anew. */
		private double[] made;

		private void room() {
			if (n < x.length) {
				return;
			}
			int m = x.length * 2;
			x = java.util.Arrays.copyOf(x, m);
			y = java.util.Arrays.copyOf(y, m);
			z = java.util.Arrays.copyOf(z, m);
			vx = java.util.Arrays.copyOf(vx, m);
			vy = java.util.Arrays.copyOf(vy, m);
			vz = java.util.Arrays.copyOf(vz, m);
			size = java.util.Arrays.copyOf(size, m);
			turn = java.util.Arrays.copyOf(turn, m);
			tumble = java.util.Arrays.copyOf(tumble, m);
			color = java.util.Arrays.copyOf(color, m);
		}
	}

	/** Where the effect stands at a moment: x, y, z, yaw, pitch, roll (degrees), scale; null = nowhere. */
	public interface Place {
		double[] at(double t);
	}

	private static double chance(long seed, long i, int what) {
		long h = seed * 0x9E3779B97F4A7C15L + i * 0xC2B2AE3D27D4EB4FL + what * 0x165667B19E3779F9L;
		h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
		h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
		return ((h ^ h >>> 31) >>> 11) / (double) (1L << 53);
	}

	/** One moment's values that are the same for every particle. */
	private static final class Now {
		double life, lifeVary, speed, speedVary, cone, out, gravity, drag, swirl, wobble, size, sizeEnd, sizeVary, colorVary, opacity, fadeIn, fadeOut, spin, wide, tall, deep, floor;
		int shape, face, color, mid, end;
		boolean land, rainbow, turned;
		long seed;
	}

	private static double v(Anim a, String id, double t) {
		return a.get(BY_ID.get(id), t);
	}

	/**
	 * @param from when it begins (scene seconds)
	 * @param still the place never changes: then it is only asked for once
	 */
	public static void swarm(Anim a, long id, double from, double t, Place place, boolean still, Swarm s) {
		if (t < from) {
			s.n = 0;
			s.made = null;
			return;
		}
		Now w = new Now();
		w.life = Math.max(0.02, v(a, "life", t));
		w.lifeVary = v(a, "life_vary", t);
		w.speed = v(a, "speed", t);
		w.speedVary = v(a, "speed_vary", t);
		w.cone = 1 - Math.cos(Math.toRadians(v(a, "spread", t)));
		w.out = v(a, "out", t);
		w.gravity = v(a, "gravity", t);
		w.drag = v(a, "drag", t);
		w.swirl = v(a, "swirl", t) * Math.PI * 2;
		w.wobble = v(a, "wobble", t);
		w.size = v(a, "size", t);
		w.sizeEnd = v(a, "size_end", t);
		w.sizeVary = v(a, "size_vary", t);
		w.color = (int) v(a, "color", t);
		w.mid = (int) v(a, "color_mid", t);
		w.end = (int) v(a, "color_end", t);
		w.colorVary = v(a, "color_vary", t);
		w.rainbow = v(a, "rainbow", t) > 0.5;
		w.opacity = v(a, "opacity", t);
		w.fadeIn = v(a, "fade_in", t);
		w.fadeOut = v(a, "fade_out", t);
		w.spin = v(a, "spin", t);
		w.turned = v(a, "turned", t) > 0.5;
		w.face = (int) Math.round(v(a, "face", t));
		w.shape = (int) Math.round(v(a, "shape", t));
		w.wide = v(a, "wide", t) / 2;
		w.tall = v(a, "tall", t) / 2;
		w.deep = v(a, "deep", t) / 2;
		w.land = v(a, "land", t) > 0.5;
		w.floor = v(a, "floor", t);
		w.seed = id * 31 + Math.round(v(a, "seed", t));
		double longest = w.life * (1 + w.lifeVary);
		boolean amounts = a.animated("amount");
		double amount = v(a, "amount", t);
		double[] one = still ? place.at(t) : null;
		Matrix4f turn = still && one != null ? turn(one) : new Matrix4f();
		boolean flows = v(a, "flow", t) < 0.5;
		double rate = Math.max(0.01, a.get(BY_ID.get("rate"), from));
		boolean ready = v(a, "ready", t) > 0.5;
		double again = v(a, "again", t);
		int count = (int) Math.round(v(a, "count", t));
		// a paused scene asks for the same ones again and again
		double[] made = !still || one == null || amounts ? null : new double[] {t, from, w.life, w.lifeVary, w.speed, w.speedVary, w.cone, w.out, w.gravity,
				w.drag, w.swirl, w.wobble, w.size, w.sizeEnd, w.sizeVary, w.colorVary, w.opacity, w.fadeIn, w.fadeOut, w.spin, w.wide, w.tall, w.deep, w.floor,
				w.shape, w.face, w.color, w.mid, w.end, w.land ? 1 : 0, w.rainbow ? 1 : 0, w.turned ? 1 : 0, v(a, "seed", t), amount, flows ? 1 : 0, rate, ready ? 1 : 0,
				again, count, one[0], one[1], one[2], one[3], one[4], one[5], one[6]};
		if (made != null && java.util.Arrays.equals(made, s.made)) {
			return;
		}
		s.made = made;
		s.n = 0;
		if (still && one == null) {
			return;
		}
		if (flows) {
			long last = (long) Math.floor((t - from) * rate);
			long first = (long) Math.ceil((t - from - longest) * rate);
			if (!ready) {
				first = Math.max(0, first);
			}
			first = Math.max(first, last - MOST);
			for (long i = first; i <= last; i++) {
				// not like a metronome
				double born = from + (i + (chance(w.seed, i, 0) - 1) * 0.9) / rate;
				if (!ready && born < from) {
					born = from;
				}
				if (chance(w.seed, i, 1) >= (amounts ? v(a, "amount", born) : amount)) {
					continue;
				}
				one(s, w, i, t - born, still ? one : place.at(born), turn, still);
			}
		} else {
			long last = again <= 0 ? 0 : (long) Math.floor((t - from) / again);
			long first = again <= 0 ? 0 : Math.max(0, (long) Math.ceil((t - from - longest) / again));
			for (long k = Math.max(first, last - 200); k <= last && s.n < MOST; k++) {
				double born = from + k * Math.max(0, again);
				double[] at = still ? one : place.at(born);
				double some = amounts ? v(a, "amount", born) : amount;
				for (int i = 0; i < count && s.n < MOST; i++) {
					long number = k * 2003 + i;
					if (chance(w.seed, number, 1) < some) {
						one(s, w, number, t - born, at, turn, still);
					}
				}
			}
		}
	}

	private static Matrix4f turn(double[] p) {
		return new Matrix4f().rotateY((float) -Math.toRadians(p[3])).rotateX((float) Math.toRadians(p[4])).rotateZ((float) -Math.toRadians(p[5]));
	}

	private static final Vector3f V = new Vector3f();

	private static void one(Swarm s, Now w, long i, double age, double[] at, Matrix4f turn, boolean still) {
		double life = w.life * (1 + (chance(w.seed, i, 2) * 2 - 1) * w.lifeVary);
		if (age < 0 || age >= life || at == null) {
			return;
		}
		double k = age / life;
		double in = w.fadeIn <= 0 ? 1 : Math.min(1, k / w.fadeIn);
		double out = w.fadeOut <= 0 ? 1 : Math.min(1, (1 - k) / w.fadeOut);
		double alpha = w.opacity * in * out;
		double size = w.size * (1 + (w.sizeEnd - 1) * k) * (1 + (chance(w.seed, i, 3) * 2 - 1) * w.sizeVary) * at[6];
		if (alpha < 0.004 || size < 0.0005) {
			return;
		}
		if (!still) {
			turn = turn(at);
		}
		// where in the shape
		double a = chance(w.seed, i, 4) * Math.PI * 2;
		double b = chance(w.seed, i, 5) * 2 - 1;
		double c = chance(w.seed, i, 6);
		double ox = 0;
		double oy = 0;
		double oz = 0;
		double level = Math.sqrt(1 - b * b);
		double rx = Math.cos(a) * level;
		double ry = b;
		double rz = Math.sin(a) * level;
		switch (w.shape) {
			case 1 -> {
				double r = Math.cbrt(c) * w.wide;
				ox = rx * r;
				oy = ry * r;
				oz = rz * r;
			}
			case 2 -> {
				ox = (chance(w.seed, i, 4) * 2 - 1) * w.wide;
				oy = b * w.tall;
				oz = (c * 2 - 1) * w.deep;
				double l = Math.sqrt(ox * ox + oy * oy + oz * oz);
				if (l > 1e-6) {
					rx = ox / l;
					ry = oy / l;
					rz = oz / l;
				}
			}
			case 3, 4 -> {
				double r = (w.shape == 3 ? Math.sqrt(c) : 1) * w.wide;
				rx = Math.cos(a);
				ry = 0;
				rz = Math.sin(a);
				ox = rx * r;
				oz = rz * r;
			}
			default -> {
			}
		}
		// its way: a cone around "up"
		double upright = 1 - chance(w.seed, i, 7) * w.cone;
		double aside = Math.sqrt(Math.max(0, 1 - upright * upright));
		double round = chance(w.seed, i, 8) * Math.PI * 2;
		double fast = 1 + (chance(w.seed, i, 9) * 2 - 1) * w.speedVary;
		double dx = aside * Math.cos(round) * w.speed * fast + rx * w.out * fast;
		double dy = upright * w.speed * fast + ry * w.out * fast;
		double dz = aside * Math.sin(round) * w.speed * fast + rz * w.out * fast;
		double[] p = PLACE;
		boolean lies = false;
		double low = at[1] - w.floor * at[6] + 0.03;
		move(w, i, age, ox, oy, oz, dx, dy, dz, at, turn, p);
		if (w.land && p[1] < low) {
			// where it touched down
			double lo = 0;
			double hi = age;
			for (int q = 0; q < 14; q++) {
				double m = (lo + hi) / 2;
				move(w, i, m, ox, oy, oz, dx, dy, dz, at, turn, p);
				if (p[1] < low) {
					hi = m;
				} else {
					lo = m;
				}
			}
			move(w, i, hi, ox, oy, oz, dx, dy, dz, at, turn, p);
			p[1] = low + (i & 15) * 0.0015;
			lies = true;
			age = hi;
		}
		s.room();
		int n = s.n++;
		s.x[n] = p[0];
		s.y[n] = p[1];
		s.z[n] = p[2];
		s.vx[n] = 0;
		s.vy[n] = 0;
		s.vz[n] = 0;
		if (!lies) {
			double x0 = p[0];
			double y0 = p[1];
			double z0 = p[2];
			move(w, i, age + 0.01, ox, oy, oz, dx, dy, dz, at, turn, p);
			s.vx[n] = (float) ((p[0] - x0) * 100);
			s.vy[n] = (float) ((p[1] - y0) * 100);
			s.vz[n] = (float) ((p[2] - z0) * 100);
		}
		s.size[n] = (float) size;
		double way = chance(w.seed, i, 10) < 0.5 ? -1 : 1;
		s.turn[n] = (float) ((w.turned ? chance(w.seed, i, 11) * Math.PI * 2 : 0) + w.spin * way * age * Math.PI * 2);
		s.tumble[n] = (float) (chance(w.seed, i, 12) * Math.PI * 2 + age * (3 + 4 * chance(w.seed, i, 13)));
		int color;
		if (w.rainbow) {
			color = java.awt.Color.HSBtoRGB((float) chance(w.seed, i, 14), 0.8f, 1) & 0xFFFFFF;
		} else {
			color = k < 0.5 ? mix(w.color, w.mid, k * 2) : mix(w.mid, w.end, k * 2 - 1);
			if (w.colorVary > 0) {
				double by = 1 + (chance(w.seed, i, 14) * 2 - 1) * w.colorVary;
				color = (int) Math.min(255, (color >> 16 & 255) * by) << 16 | (int) Math.min(255, (color >> 8 & 255) * by) << 8 | (int) Math.min(255, (color & 255) * by);
			}
		}
		s.color[n] = (int) Math.round(Math.min(1, alpha) * 255) << 24 | color;
	}

	private static final double[] PLACE = new double[3];

	private static void move(Now w, long i, double age, double ox, double oy, double oz, double dx, double dy, double dz, double[] at, Matrix4f turn, double[] to) {
		double k = w.drag < 1e-3 ? age : (1 - Math.exp(-w.drag * age)) / w.drag;
		double fall = w.drag < 1e-3 ? age * age / 2 : (age - k) / w.drag;
		double x = ox + dx * k;
		double y = oy + dy * k;
		double z = oz + dz * k;
		if (w.swirl != 0) {
			double c = Math.cos(w.swirl * age);
			double s = Math.sin(w.swirl * age);
			double q = x * c + z * s;
			z = -x * s + z * c;
			x = q;
		}
		if (w.wobble > 0) {
			double by = w.wobble * Math.min(1, age) * 0.35;
			double f = chance(w.seed, i, 15) * 20;
			x += by * (Math.sin(age * 1.7 + f) + 0.5 * Math.sin(age * 3.9 + f * 2) - Math.sin(f) * 0.6);
			y += by * 0.6 * (Math.sin(age * 1.3 + f * 3) + 0.5 * Math.sin(age * 3.1 + f));
			z += by * (Math.cos(age * 1.5 + f * 1.7) + 0.5 * Math.sin(age * 4.3 + f * 1.3) - Math.cos(f * 1.7) * 0.6);
		}
		turn.transformDirection(V.set((float) x, (float) y, (float) z));
		to[0] = at[0] + V.x * at[6];
		to[1] = at[1] + V.y * at[6] - w.gravity * fall * at[6];
		to[2] = at[2] + V.z * at[6];
	}

	private static int mix(int a, int b, double k) {
		int r = (int) Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * k);
		int g = (int) Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * k);
		int l = (int) Math.round((a & 255) + ((b & 255) - (a & 255)) * k);
		return r << 16 | g << 8 | l;
	}

	// ---- ready-made ones ----

	/** One kind of particle in a ready-made effect. */
	public record Layer(String name, Map<String, Double> values) {
	}

	/** The first layer is the effect; the others go along with it. */
	public record Preset(String name, List<Layer> layers) {
	}

	private static final List<Preset> PRESETS = new ArrayList<>();

	private static Layer layer(String name, Object... v) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (int i = 0; i < v.length; i += 2) {
			String id = (String) v[i];
			if (id.equals("colors")) {
				int[] c = (int[]) v[i + 1];
				m.put("color", (double) c[0]);
				m.put("color_mid", (double) c[1]);
				m.put("color_end", (double) c[2]);
				continue;
			}
			Param p = BY_ID.get(id);
			if (p == null) {
				throw new IllegalArgumentException(id);
			}
			Object o = v[i + 1];
			m.put(id, o instanceof String s ? p.options().indexOf(s) : o instanceof Boolean b ? b ? 1.0 : 0.0 : ((Number) o).doubleValue());
		}
		return new Layer(name, m);
	}

	private static int[] rgb(int... c) {
		return c;
	}

	private static void preset(String name, Layer... layers) {
		PRESETS.add(new Preset(name, List.of(layers)));
	}

	static {
		preset("Fire",
				layer("Fire", "sprite", "Flame", "rate", 45, "life", 0.9, "shape", "Disc", "wide", 0.9, "speed", 1.7, "spread", 12, "size", 0.75, "size_end", 0.25,
						"colors", rgb(0xFFF2B0, 0xFF9A2E, 0xE0341A), "fade_in", 0.12, "fade_out", 0.35, "wobble", 0.25, "opacity", 0.9,
						"glow_light", 1.6, "light_color", 0xFF8A30, "reach", 9, "light", 14, "flicker", true),
				layer("Smoke", "sprite", "Smoke", "rate", 9, "life", 3.2, "shape", "Disc", "wide", 0.6, "speed", 1.5, "spread", 10, "size", 0.6, "size_end", 3,
						"colors", rgb(0x3A3636, 0x55514F, 0x7A7674), "opacity", 0.45, "fade_in", 0.35, "fade_out", 0.6, "wobble", 0.5, "turned", true, "spin", 0.05, "shining", false),
				layer("Embers", "sprite", "Pixel", "rate", 12, "life", 1.9, "shape", "Disc", "wide", 0.8, "speed", 2.4, "spread", 22, "size", 0.06, "size_end", 0.4,
						"colors", rgb(0xFFE08A, 0xFF8A2E, 0xC23A12), "wobble", 0.9));
		preset("Small flame",
				layer("Small flame", "sprite", "Flame", "rate", 26, "life", 0.55, "speed", 0.7, "spread", 8, "size", 0.3, "size_end", 0.2,
						"colors", rgb(0xFFF6C8, 0xFFB040, 0xFF5A1E), "fade_out", 0.35, "glow_light", 0.9, "light_color", 0xFFA24A, "reach", 6, "light", 12, "flicker", true));
		preset("Blue fire",
				layer("Blue fire", "sprite", "Flame", "rate", 45, "life", 0.9, "shape", "Disc", "wide", 0.9, "speed", 1.7, "spread", 12, "size", 0.75, "size_end", 0.25,
						"colors", rgb(0xE8FFFF, 0x4AD2FF, 0x2455E8), "fade_out", 0.35, "wobble", 0.25, "opacity", 0.9, "glow_light", 1.6, "light_color", 0x3FB8FF,
						"reach", 9, "light", 12, "flicker", true),
				layer("Embers", "sprite", "Pixel", "rate", 12, "life", 1.8, "shape", "Disc", "wide", 0.8, "speed", 2.4, "spread", 22, "size", 0.06, "size_end", 0.4,
						"colors", rgb(0xE8FFFF, 0x6AE0FF, 0x2A62FF), "wobble", 0.9));
		preset("Explosion",
				layer("Explosion", "flow", "In bursts", "count", 70, "sprite", "Cloud", "life", 0.75, "life_vary", 0.4, "speed", 0, "out", 11, "speed_vary", 0.7, "drag", 5, "size", 1.3,
						"size_end", 1.9, "colors", rgb(0xFFF3C4, 0xFF9026, 0x8A2A12), "turned", true, "fade_in", 0, "fade_out", 0.6, "glow_light", 4, "light_color", 0xFFA24A,
						"reach", 18, "light", 15),
				layer("Flash", "flow", "In bursts", "count", 1, "sprite", "Glow", "life", 0.22, "life_vary", 0, "speed", 0, "size", 9, "size_vary", 0, "size_end", 0.4,
						"colors", rgb(0xFFFFFF, 0xFFE9B0, 0xFFB050), "fade_in", 0, "fade_out", 0.8),
				layer("Smoke", "flow", "In bursts", "count", 60, "sprite", "Smoke", "life", 3, "life_vary", 0.4, "speed", 0.7, "out", 7, "speed_vary", 0.8, "drag", 3.2, "gravity", -0.4,
						"size", 1.5, "size_end", 2.2, "colors", rgb(0x4A4240, 0x5E5856, 0x7C7876), "opacity", 0.75, "turned", true, "fade_in", 0.3, "fade_out", 0.6, "shining", false),
				layer("Sparks", "flow", "In bursts", "count", 90, "sprite", "Spark", "life", 1.1, "life_vary", 0.6, "speed", 4, "spread", 180, "out", 13, "speed_vary", 0.7, "drag", 1.4,
						"gravity", 14, "size", 0.1, "stretch", 1.6, "colors", rgb(0xFFFBE0, 0xFFC24A, 0xFF5A1E), "fade_in", 0));
		preset("Shockwave",
				layer("Shockwave", "flow", "In bursts", "count", 1, "sprite", "Ring", "face", "Flat", "life", 0.8, "life_vary", 0, "speed", 0, "size", 1, "size_vary", 0, "size_end", 12,
						"colors", rgb(0xFFFFFF, 0xBFE6FF, 0x7FC2FF), "fade_in", 0, "fade_out", 0.8),
				layer("Dust", "flow", "In bursts", "count", 90, "sprite", "Smoke", "shape", "Ring", "wide", 1, "life", 0.9, "speed", 0.7, "out", 13, "speed_vary", 0.25, "drag", 2.2, "size", 0.7,
						"size_end", 2, "colors", rgb(0xD9CDB8, 0xCFC3AE, 0xC2B6A2), "opacity", 0.55, "turned", true, "fade_in", 0.05, "fade_out", 0.7, "shining", false));
		preset("Sparks",
				layer("Sparks", "sprite", "Spark", "rate", 90, "life", 0.8, "life_vary", 0.5, "speed", 5.5, "speed_vary", 0.5, "spread", 40, "gravity", 13, "size", 0.07, "stretch", 1.8,
						"colors", rgb(0xFFFDE8, 0xFFD060, 0xFF6A1E), "fade_in", 0, "glow_light", 0.8, "light_color", 0xFFC060, "reach", 6, "light", 9, "flicker", true));
		preset("Firework",
				layer("Firework", "flow", "In bursts", "count", 220, "again", 2.4, "sprite", "Star", "life", 1.9, "life_vary", 0.2, "speed", 0, "out", 14, "speed_vary", 0.12, "drag", 2.2,
						"gravity", 3.2, "size", 0.28, "size_end", 0.3, "colors", rgb(0xFFFFFF, 0xFF5AA8, 0x8A3AFF), "fade_in", 0, "fade_out", 0.5, "glow_light", 1.8, "light_color", 0xFF6AB8,
						"reach", 24),
				layer("Glitter", "flow", "In bursts", "count", 120, "again", 2.4, "sprite", "Glow", "life", 1.5, "life_vary", 0.4, "speed", 0, "out", 11, "speed_vary", 0.6, "drag", 2.6,
						"gravity", 2.4, "size", 0.12, "colors", rgb(0xFFF6D0, 0xFFE38A, 0xFFC04A), "fade_in", 0));
		preset("Magic",
				layer("Magic", "sprite", "Star", "rate", 34, "life", 1.8, "shape", "Ring", "wide", 1.7, "speed", 1.3, "spread", 4, "swirl", 0.45, "size", 0.17, "size_end", 0.3,
						"colors", rgb(0xFFFFFF, 0xC89AFF, 0x6A4AFF), "spin", 0.5, "turned", true, "glow_light", 0.9, "light_color", 0x9A6AFF, "reach", 7, "light", 8),
				layer("Shimmer", "sprite", "Glow", "rate", 40, "life", 1.6, "shape", "Ring", "wide", 1.7, "speed", 1.2, "swirl", 0.45, "size", 0.09, "size_end", 0.2,
						"colors", rgb(0xF2E6FF, 0x9A6AFF, 0x4A7AFF), "wobble", 0.4));
		preset("Portal",
				layer("Portal", "sprite", "Pixel", "rate", 150, "life", 1.1, "life_vary", 0.2, "shape", "Ball", "wide", 4, "speed", 0, "out", -1.7, "swirl", 0.35, "size", 0.1, "size_end", 0.2,
						"colors", rgb(0xE8B4FF, 0xA03CFF, 0x4A10B0), "glow_light", 1.2, "light_color", 0xA040FF, "reach", 8, "light", 11),
				layer("Core", "sprite", "Glow", "rate", 8, "life", 0.8, "speed", 0, "size", 1.6, "size_end", 0.5, "colors", rgb(0xF0D0FF, 0x9A3AFF, 0x3A0AA0), "opacity", 0.5, "fade_in", 0.5,
						"fade_out", 0.5));
		preset("Charging up",
				layer("Charging up", "sprite", "Glow", "rate", 90, "life", 0.8, "life_vary", 0.2, "shape", "Ball", "wide", 5, "speed", 0, "out", -3, "size", 0.13, "size_end", 0.4, "stretch", 0.8,
						"colors", rgb(0x3AD2FF, 0x9AF0FF, 0xFFFFFF), "fade_in", 0.3, "fade_out", 0.1, "glow_light", 1.6, "light_color", 0x4AD8FF, "reach", 9, "light", 12),
				layer("Orb", "sprite", "Glow", "rate", 14, "life", 0.5, "speed", 0, "size", 1.3, "size_end", 0.7, "colors", rgb(0xFFFFFF, 0x7AE8FF, 0x2AA0FF), "opacity", 0.6, "fade_in", 0.4,
						"fade_out", 0.6));
		preset("Aura",
				layer("Aura", "sprite", "Flame", "rate", 60, "life", 0.9, "shape", "Ring", "wide", 1.2, "speed", 2.6, "spread", 5, "size", 0.55, "size_end", 0.3,
						"colors", rgb(0xFFFBD0, 0xFFD63A, 0xFF9A1E), "opacity", 0.55, "fade_in", 0.2, "fade_out", 0.6, "glow_light", 1.2, "light_color", 0xFFD040, "reach", 7, "light", 11,
						"trail", false));
		preset("Level up",
				layer("Level up", "flow", "In bursts", "count", 70, "sprite", "Star", "life", 1.4, "shape", "Ring", "wide", 1.3, "speed", 2.6, "speed_vary", 0.7, "spread", 3, "swirl", 0.6, "size", 0.2,
						"size_end", 0.2, "colors", rgb(0xF2FFD0, 0x9CFF4A, 0x2EC84A), "spin", 0.6, "glow_light", 1.6, "light_color", 0x8CFF5A, "reach", 8, "light", 10, "trail", false));
		preset("Hearts",
				layer("Hearts", "sprite", "Heart", "rate", 6, "life", 1.8, "shape", "Ball", "wide", 1.3, "speed", 0.9, "spread", 12, "size", 0.3, "size_end", 1.15, "wobble", 0.35,
						"colors", rgb(0xFF6A8A, 0xFF3A5E, 0xE8284E), "fade_out", 0.3));
		preset("Music",
				layer("Music", "sprite", "Music note", "rate", 4, "life", 2, "shape", "Disc", "wide", 1, "speed", 1, "spread", 18, "size", 0.32, "wobble", 0.6, "rainbow", true, "fade_out", 0.3));
		preset("Snow",
				layer("Snow", "sprite", "Snowflake", "rate", 170, "life", 7, "life_vary", 0.1, "shape", "Box", "wide", 24, "tall", 1, "deep", 24, "speed", -1.7, "speed_vary", 0.25, "spread", 6,
						"size", 0.13, "wobble", 1.4, "turned", true, "spin", 0.1, "land", true, "floor", 10, "fade_in", 0.05, "fade_out", 0.12, "shining", false,
						"colors", rgb(0xFFFFFF, 0xFFFFFF, 0xEFF6FF)));
		preset("Rain",
				layer("Rain", "sprite", "Drop", "rate", 420, "life", 0.9, "life_vary", 0, "shape", "Box", "wide", 22, "tall", 1, "deep", 22, "speed", -15, "speed_vary", 0.12, "spread", 2,
						"size", 0.09, "stretch", 4, "land", true, "floor", 10, "fade_in", 0.05, "fade_out", 0.02, "opacity", 0.7, "shining", false,
						"colors", rgb(0x9CC4F2, 0x9CC4F2, 0xBCD8FA)));
		preset("Fireflies",
				layer("Fireflies", "sprite", "Glow", "rate", 9, "life", 5, "shape", "Box", "wide", 10, "tall", 3, "deep", 10, "speed", 0.05, "spread", 180, "size", 0.16, "wobble", 3.2,
						"colors", rgb(0xE8FF7A, 0xC8FF4A, 0x9CE82E), "fade_in", 0.35, "fade_out", 0.45));
		preset("Confetti",
				layer("Confetti", "flow", "In bursts", "count", 260, "sprite", "Paper", "face", "Tumbling", "life", 5, "life_vary", 0.2, "speed", 11, "speed_vary", 0.6, "spread", 38, "drag", 1.9,
						"gravity", 5, "size", 0.13, "wobble", 0.8, "rainbow", true, "fade_in", 0, "fade_out", 0.15, "land", true, "shining", false));
		preset("Confetti rain",
				layer("Confetti rain", "sprite", "Paper", "face", "Tumbling", "rate", 90, "life", 6, "life_vary", 0.1, "shape", "Box", "wide", 14, "tall", 1, "deep", 14, "speed", -1.8, "spread", 10,
						"size", 0.13, "wobble", 1.6, "rainbow", true, "land", true, "floor", 8, "fade_in", 0.04, "fade_out", 0.12, "shining", false));
		preset("Leaves",
				layer("Leaves", "sprite", "Leaf", "face", "Tumbling", "rate", 14, "life", 7, "life_vary", 0.1, "shape", "Box", "wide", 12, "tall", 1, "deep", 12, "speed", -1.2, "spread", 14,
						"size", 0.2, "wobble", 2.4, "land", true, "floor", 7, "colors", rgb(0xE8A03A, 0xD8782E, 0xB8542A), "color_vary", 0.3, "fade_in", 0.05, "fade_out", 0.15, "shining", false));
		preset("Bubbles",
				layer("Bubbles", "sprite", "Bubble", "rate", 14, "life", 2.8, "shape", "Disc", "wide", 1.2, "speed", 1.2, "spread", 10, "size", 0.2, "size_vary", 0.6, "wobble", 0.7,
						"colors", rgb(0xCFF2FF, 0xBFEAFF, 0xFFFFFF), "fade_out", 0.08, "shining", false));
		preset("Fountain",
				layer("Fountain", "sprite", "Drop", "rate", 260, "life", 1.6, "life_vary", 0.1, "speed", 8.5, "speed_vary", 0.12, "spread", 9, "gravity", 12, "size", 0.12, "stretch", 0.5,
						"colors", rgb(0xEAF8FF, 0x7CC6FF, 0x4A9AF0), "fade_in", 0, "fade_out", 0.1, "opacity", 0.85, "land", true, "shining", false),
				layer("Mist", "sprite", "Smoke", "rate", 14, "life", 1.4, "shape", "Disc", "wide", 2.6, "speed", 0.5, "size", 0.8, "size_end", 1.8, "colors", rgb(0xEAF6FF, 0xDDF0FF, 0xDDF0FF),
						"opacity", 0.3, "turned", true, "fade_in", 0.3, "fade_out", 0.6, "shining", false));
		preset("Tornado",
				layer("Tornado", "sprite", "Smoke", "rate", 230, "life", 2.6, "life_vary", 0.2, "shape", "Ring", "wide", 0.8, "speed", 3.4, "speed_vary", 0.15, "spread", 0, "out", 0.95, "swirl", 1.3,
						"size", 0.6, "size_end", 2.6, "colors", rgb(0x8A8378, 0x9C968C, 0xB4B0A8), "opacity", 0.55, "turned", true, "fade_in", 0.12, "fade_out", 0.35, "shining", false),
				layer("Debris", "sprite", "Pixel", "rate", 40, "life", 2.4, "shape", "Ring", "wide", 1.4, "speed", 3, "spread", 6, "out", 1.1, "swirl", 1.5, "size", 0.12, "size_vary", 0.6,
						"colors", rgb(0x6A5038, 0x5C4632, 0x4A3A2A), "shining", false));
		preset("Smoke",
				layer("Smoke", "sprite", "Smoke", "rate", 16, "life", 4, "shape", "Disc", "wide", 0.7, "speed", 1.4, "spread", 9, "size", 0.8, "size_end", 3.2,
						"colors", rgb(0x6A6664, 0x8A8684, 0xA8A4A2), "opacity", 0.6, "fade_in", 0.2, "fade_out", 0.65, "wobble", 0.6, "turned", true, "spin", 0.05, "shining", false));
		preset("Ground fog",
				layer("Ground fog", "sprite", "Glow", "rate", 10, "life", 8, "shape", "Box", "wide", 16, "tall", 0.4, "deep", 16, "speed", 0.05, "size", 5, "size_end", 1.4,
						"colors", rgb(0xE6ECF4, 0xDCE4EE, 0xE6ECF4), "opacity", 0.2, "fade_in", 0.4, "fade_out", 0.4, "wobble", 1.2, "turned", true, "spin", 0.02, "shining", false));
		preset("Dust in the air",
				layer("Dust in the air", "sprite", "Dot", "rate", 40, "life", 6, "shape", "Box", "wide", 12, "tall", 5, "deep", 12, "speed", 0.05, "spread", 180, "size", 0.03, "size_vary", 0.6,
						"wobble", 1.2, "colors", rgb(0xFFF4DC, 0xFFF4DC, 0xFFF4DC), "opacity", 0.7, "fade_in", 0.3, "fade_out", 0.4));
		preset("Running dust",
				layer("Running dust", "sprite", "Smoke", "rate", 22, "life", 0.9, "shape", "Disc", "wide", 0.5, "speed", 0.7, "spread", 40, "size", 0.3, "size_end", 2.4, "drag", 1.5,
						"colors", rgb(0xCDBFA6, 0xD6CAB4, 0xE0D6C4), "opacity", 0.6, "fade_in", 0.05, "fade_out", 0.7, "turned", true, "shining", false));
		preset("Glitter trail",
				layer("Glitter trail", "sprite", "Star", "rate", 50, "life", 1.4, "shape", "Ball", "wide", 0.7, "speed", 0.2, "spread", 180, "gravity", 0.5, "size", 0.14, "size_end", 0.1, "spin", 0.5,
						"turned", true, "colors", rgb(0xFFFFFF, 0xFFE67A, 0xFFB83A)));
		preset("Rainbow trail",
				layer("Rainbow trail", "sprite", "Pixel", "rate", 90, "life", 1.3, "shape", "Ball", "wide", 0.8, "speed", 0.1, "spread", 180, "size", 0.16, "size_end", 0.1, "rainbow", true));
	}

	public static List<Preset> presets() {
		return PRESETS;
	}

	public static Preset preset(String name) {
		return PRESETS.stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	public static void apply(Layer l, Anim a) {
		for (Param p : PARAMS) {
			a.clear(p.id());
			Double v = l.values().get(p.id());
			if (v != null && v != p.def()) {
				a.base.put(p.id(), v);
			}
		}
	}
}
