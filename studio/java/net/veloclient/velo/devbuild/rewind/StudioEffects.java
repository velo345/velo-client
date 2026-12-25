package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.Effects;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The scene's particle effects in the world; where the particles are comes from {@link Effects}. */
final class StudioEffects {

	private static final class Shown {
		final Effects.Swarm swarm = new Effects.Swarm();
		final Scene.Light lamp = new Scene.Light();
		int sprite;
		String file;
		int face;
		double stretch;
		boolean shining;
		int light;
		boolean seen;
	}

	private static final Map<String, Shown> SHOWN = new HashMap<>();
	private static final List<Shown> NOW = new ArrayList<>();
	private static final List<Scene.Light> LIGHTS = new ArrayList<>();
	private static final String SPRITES = "sprites";

	private StudioEffects() {
	}

	static void clear() {
		SHOWN.clear();
		NOW.clear();
		LIGHTS.clear();
		StudioPlace.forget();
	}

	// ---- making them ----

	/** How far above the ground it starts. */
	static double height(Anim a) {
		Map<String, Double> b = a.base;
		if (b.getOrDefault("floor", 0.0) > 0) {
			return b.get("floor");
		}
		int shape = b.getOrDefault("shape", 0.0).intValue();
		return shape == 2 ? Math.max(1.2, b.getOrDefault("tall", 1.0) / 2) : shape == 1 || b.getOrDefault("out", 0.0) > 3 ? 1.1 : 0.06;
	}

	/** A ready-made one, standing on the ground at a place. {@code now} is when a burst goes off. */
	static Scene.Fx create(Scene s, Effects.Preset p, double[] ground, double now) {
		Scene.Fx f = new Scene.Fx();
		int n = 1;
		for (Scene.Fx o : s.fx) {
			n += !o.part && o.name.startsWith(p.name()) ? 1 : 0;
		}
		f.name = n == 1 ? p.name() : p.name() + " " + n;
		s.fx.add(f);
		apply(s, f, p);
		put(f.props, "x", ground[0]);
		put(f.props, "y", ground[1] + height(f.props));
		put(f.props, "z", ground[2]);
		if (f.props.base.getOrDefault("flow", 0.0) > 0.5) {
			f.from = now;
		}
		land(s, f, now);
		return f;
	}

	private static void put(Anim a, String id, double v) {
		a.clear(id);
		a.base.put(id, Math.round(v * 100) / 100.0);
	}

	/** Makes it another ready-made one where it stands. */
	static void apply(Scene s, Scene.Fx f, Effects.Preset p) {
		s.fx.removeAll(s.parts(f));
		f.preset = p.name();
		f.file = null;
		Effects.apply(p.layers().get(0), f.props);
		for (Effects.Layer l : p.layers().subList(1, p.layers().size())) {
			layer(s, f, l);
		}
	}

	/** One more kind of particle that belongs to it. */
	static Scene.Fx layer(Scene s, Scene.Fx f, Effects.Layer l) {
		Scene.Fx o = new Scene.Fx();
		o.part = true;
		o.follow = f.id;
		o.name = l.name();
		Effects.apply(l, o.props);
		s.fx.add(o);
		return o;
	}

	/** Finds the ground below for those that land on it. */
	static void land(Scene s, Scene.Fx f, double now) {
		double[] at = place(f, now);
		if (at == null) {
			return;
		}
		List<Scene.Fx> all = new ArrayList<>(s.parts(f));
		all.add(f);
		double[] hit = StudioWorld.hit(at[0], at[1] - 0.02, at[2], at[0], at[1] - 64, at[2]);
		for (Scene.Fx o : all) {
			if (hit != null && o.props.base.getOrDefault("land", 0.0) > 0.5) {
				put(o.props, "floor", at[1] - hit[1]);
			}
		}
	}

	static List<Scene.Light> lights() {
		return LIGHTS;
	}

	/** How many particles there are right now. */
	static int count() {
		int n = 0;
		for (Shown s : NOW) {
			n += s.swarm.n;
		}
		return n;
	}

	private static Scene.Fx main(Scene.Fx f) {
		return f.part && StudioPlace.thing(f) instanceof Scene.Fx m && m != f ? m : f;
	}

	/** A number that stays with it: its particles are always the same ones. */
	private static long number(Scene.Fx f) {
		long h = 7;
		for (int i = 0; i < f.id.length(); i++) {
			h = h * 131 + f.id.charAt(i);
		}
		return h;
	}

	private static double[] place(Scene.Fx f, double t) {
		double[] a = StudioPlace.at(f, t);
		return a == null ? null : new double[] {a[0], a[1], a[2], a[3], a[4], StudioPlace.value(f, "roll", t), StudioPlace.scale(f, t)};
	}

	static void update(Scene scene, double t) {
		NOW.clear();
		LIGHTS.clear();
		if (scene.fx.isEmpty()) {
			return;
		}
		StudioPlace.remember(scene, t);
		for (Scene.Fx f : scene.fx) {
			Scene.Fx m = main(f);
			if (f.hidden || !m.there(t) || !f.there(t)) {
				continue;
			}
			double[] at = place(f, t);
			if (at == null) {
				continue;
			}
			double from = Math.max(m.from, f.from);
			Shown s = SHOWN.computeIfAbsent(f.id, i -> new Shown());
			s.seen = true;
			boolean still = StudioPlace.still(f) || m.follow != null && StudioPlace.value(m, "trail", t) < 0.5;
			Map<Double, double[]> places = new HashMap<>();
			Effects.swarm(f.props, number(f), from, t, still ? q -> at : q -> places.computeIfAbsent(Math.round(q * 120) / 120.0, k -> place(f, k)), still, s.swarm);
			s.sprite = (int) Math.round(StudioPlace.value(f, "sprite", t));
			s.file = f.file;
			s.face = (int) Math.round(StudioPlace.value(f, "face", t));
			s.stretch = StudioPlace.value(f, "stretch", t);
			s.shining = StudioPlace.value(f, "shining", t) > 0.5;
			s.light = s.shining ? StudioDraw.bright(15, 15) : StudioDraw.light(at[0], at[1] + 0.2, at[2]);
			if (s.swarm.n > 0) {
				NOW.add(s);
			}
			lamp(s, f, from, t, at);
		}
		SHOWN.values().removeIf(s -> !s.seen);
		SHOWN.values().forEach(s -> s.seen = false);
	}

	private static void lamp(Shown s, Scene.Fx f, double from, double t, double[] at) {
		double strong = StudioPlace.value(f, "glow_light", t) * StudioPlace.value(f, "amount", t);
		double block = StudioPlace.value(f, "light", t);
		if (StudioPlace.value(f, "flow", t) > 0.5) {
			// a burst's light goes out with it
			double again = StudioPlace.value(f, "again", t);
			double age = again <= 0 ? t - from : (t - from) % again;
			double left = Math.max(0, 1 - age / Math.max(0.05, StudioPlace.value(f, "life", t)));
			strong *= left * left;
			block = Math.round(block * left);
		}
		if (strong < 0.004 && block < 1) {
			return;
		}
		Map<String, Double> b = s.lamp.props.base;
		s.lamp.id = f.id + " light";
		b.put("x", at[0]);
		b.put("y", at[1] + 0.35 * at[6]);
		b.put("z", at[2]);
		b.put("kind", 0.0);
		b.put("color", StudioPlace.value(f, "light_color", t));
		b.put("strength", strong);
		b.put("reach", StudioPlace.value(f, "reach", t) * at[6]);
		b.put("light", block);
		b.put("body", 0.0);
		b.put("halo", 0.0);
		b.put("shadow", 0.0);
		b.put("move", StudioPlace.value(f, "flicker", t) > 0.5 ? 1.0 : 0.0);
		LIGHTS.add(s.lamp);
	}

	// ---- drawing ----

	static void draw(Object queue, Matrix4fc at, double ax, double ay, double az) {
		if (NOW.isEmpty()) {
			return;
		}
		double[] g = StudioWorld.geometry(null);
		double[] eye = StudioWorld.camera();
		if (g == null || eye == null) {
			return;
		}
		Vector3f right = new Vector3f((float) g[1], (float) g[2], (float) g[3]).normalize();
		Vector3f up = new Vector3f((float) g[4], (float) g[5], (float) g[6]).normalize();
		Vector3f front = new Vector3f((float) g[7], (float) g[8], (float) g[9]).normalize();
		for (Shown s : NOW) {
			String picture;
			float u0 = 0;
			float v0 = 0;
			float wide = 1;
			if (s.sprite >= Effects.PICTURE) {
				String key = s.file == null ? null : StudioPictures.world(s.file);
				if (key == null) {
					if (s.file != null && !StudioPictures.failed(s.file)) {
						continue;
					}
					s.sprite = 0;
				}
				picture = key == null ? sprites() : StudioDraw.id(key);
			} else {
				picture = sprites();
			}
			if (s.sprite < Effects.PICTURE) {
				u0 = (s.sprite & 3) / 4f + 0.5f / 512;
				v0 = (s.sprite >> 2) / 4f + 0.5f / 512;
				wide = 127f / 512;
			}
			int[] order = order(s.swarm, eye, front);
			double mx = 0;
			double my = 0;
			double mz = 0;
			for (int i = 0; i < s.swarm.n; i++) {
				mx += s.swarm.x[i];
				my += s.swarm.y[i];
				mz += s.swarm.z[i];
			}
			double many = Math.max(1, s.swarm.n);
			StudioModels.far(at, mx / many - ax, my / many - ay, mz / many - az);
			Matrix4f m = new Matrix4f(at);
			float fu = u0;
			float fv = v0;
			float fw = wide;
			StudioDraw.mesh(queue, out -> faces(out, s, order, eye, m, ax, ay, az, right, up, front, fu, fv, fw), picture,
					s.shining ? StudioDraw.EYES : StudioDraw.SOFT, s.light);
		}
	}

	/** The far ones first. */
	private static int[] order(Effects.Swarm s, double[] eye, Vector3f front) {
		long[] k = new long[s.n];
		for (int i = 0; i < s.n; i++) {
			double far = (s.x[i] - eye[0]) * front.x + (s.y[i] - eye[1]) * front.y + (s.z[i] - eye[2]) * front.z;
			k[i] = (long) (-far * 4096) << 20 | i;
		}
		Arrays.sort(k);
		int[] out = new int[s.n];
		int n = 0;
		for (long l : k) {
			int i = (int) (l & 0xFFFFF);
			// behind the viewer
			if (-(l >> 20) / 4096.0 > -s.size[i] * 2 - 2) {
				out[n++] = i;
			}
		}
		return n == s.n ? out : Arrays.copyOf(out, n);
	}

	private static void faces(StudioMesh.Out out, Shown shown, int[] order, double[] eye, Matrix4f m, double ax, double ay, double az, Vector3f right, Vector3f up, Vector3f front,
			float u0, float v0, float wide) {
		Effects.Swarm s = shown.swarm;
		Vector3f r = new Vector3f();
		Vector3f u = new Vector3f();
		Vector3f way = new Vector3f();
		Vector3f p = new Vector3f();
		for (int i : order) {
			if (i >= s.n) {
				continue;
			}
			float half = s.size[i] / 2;
			float tall = half;
			switch (shown.face) {
				case 1 -> {
					r.set(1, 0, 0);
					u.set(0, 0, -1);
				}
				case 2 -> {
					double a = s.tumble[i];
					double b = s.tumble[i] * 0.7 + i;
					r.set((float) Math.cos(b), 0, (float) Math.sin(b));
					u.set((float) (-Math.sin(b) * Math.sin(a)), (float) Math.cos(a), (float) (Math.cos(b) * Math.sin(a)));
				}
				default -> {
					r.set(right);
					u.set(up);
				}
			}
			float turn = s.turn[i];
			if (shown.stretch > 0) {
				way.set(s.vx[i], s.vy[i], s.vz[i]);
				float fast = way.length();
				way.fma(-way.dot(front), front);
				float l = way.length();
				if (l > 1e-3f) {
					u.set(way).div(l);
					u.cross(front, r).normalize();
					r.negate();
					tall = half * (float) (1 + shown.stretch * fast * 0.12 * l / Math.max(fast, 1e-3f));
					turn = 0;
				}
			}
			if (turn != 0) {
				float c = (float) Math.cos(turn);
				float n = (float) Math.sin(turn);
				float x = r.x * c + u.x * n;
				float y = r.y * c + u.y * n;
				float z = r.z * c + u.z * n;
				u.set(u.x * c - r.x * n, u.y * c - r.y * n, u.z * c - r.z * n);
				r.set(x, y, z);
			}
			double x = s.x[i] - ax;
			double y = s.y[i] - ay;
			double z = s.z[i] - az;
			int color = s.color[i];
			// right in front of the camera one of them would fill the picture
			double near = ((s.x[i] - eye[0]) * front.x + (s.y[i] - eye[1]) * front.y + (s.z[i] - eye[2]) * front.z - 0.3) / Math.max(0.5, tall * 2);
			if (near < 1) {
				if (near <= 0.02) {
					continue;
				}
				color = (int) ((color >>> 24) * near) << 24 | color & 0xFFFFFF;
			}
			for (int q = 0; q < 4; q++) {
				float sx = q < 2 ? -half : half;
				float sy = q == 0 || q == 3 ? tall : -tall;
				m.transformPosition(p.set((float) (x + r.x * sx + u.x * sy), (float) (y + r.y * sx + u.y * sy), (float) (z + r.z * sx + u.z * sy)));
				out.corner(p.x, p.y, p.z, color, q < 2 ? u0 : u0 + wide, q == 0 || q == 3 ? v0 : v0 + wide, 0, 1, 0);
			}
		}
	}

	// ---- the built-in pictures ----

	private static BufferedImage drawn;

	private static String sprites() {
		if (StudioDraw.kept(SPRITES) == null) {
			StudioDraw.texture(SPRITES, atlas(), false);
		}
		return StudioDraw.id(SPRITES);
	}

	/** One of them for a button. */
	static BufferedImage sprite(int i) {
		return atlas().getSubimage((i & 3) * 128, (i >> 2) * 128, 128, 128);
	}

	private static BufferedImage atlas() {
		if (drawn == null) {
			BufferedImage out = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
			for (int s = 0; s < Effects.PICTURE; s++) {
				for (int y = 0; y < 128; y++) {
					for (int x = 0; x < 128; x++) {
						out.setRGB((s & 3) * 128 + x, (s >> 2) * 128 + y, pixel(s, x, y));
					}
				}
			}
			drawn = out;
		}
		return drawn;
	}

	private static int pixel(int s, int x, int y) {
		double dx = (x + 0.5) / 64 - 1;
		double dy = (y + 0.5) / 64 - 1;
		double r = Math.sqrt(dx * dx + dy * dy);
		if (s == 0) {
			double k = Math.max(0, 1 - r);
			return gray(1, Math.min(1, k * k * 1.15 + Math.max(0, 1 - r * 3.2) * 0.9));
		}
		if (s == 10) {
			double k = Math.max(0, 1 - Math.abs(r - 0.82) / 0.15);
			return gray(1, k * k * (3 - 2 * k) * 0.95 + (r < 0.82 ? 0.1 * r * r : 0));
		}
		int c = PIXELS[s] == null ? 0 : PIXELS[s][y / 8].charAt(x / 8);
		return switch (c) {
			case '#' -> gray(1, 1);
			case '+' -> gray(0.86, 1);
			case '=' -> gray(0.72, 1);
			case '-' -> gray(0.55, 1);
			case 'o' -> gray(1, 0.55);
			case ':' -> gray(1, 0.28);
			default -> 0xFFFFFF;
		};
	}

	private static int gray(double v, double a) {
		int g = (int) Math.round(v * 255);
		return (int) Math.round(Math.max(0, Math.min(1, a)) * 255) << 24 | g << 16 | g << 8 | g;
	}

	private static final String[][] PIXELS = new String[Effects.PICTURE][];

	static {
		PIXELS[1] = rows("................", "................", ".....######.....", "...##########...", "...##########...", "..############..", "..############..", "..############..",
				"..############..", "..############..", "..############..", "...##########...", "...##########...", ".....######.....", "................", "................");
		String full = "..############..";
		PIXELS[2] = rows("................", "................", full, full, full, full, full, full, full, full, full, full, full, full, "................", "................");
		PIXELS[3] = rows(".......+........", ".......++.......", "......+++.......", "......+##+......", "..+..++##+......", "..+..+###++..+..", ".++.+####++.++..", ".++++#####++++..",
				".+++######++++..", ".++########+++..", ".++########+++..", ".++########+++..", "..++######+++...", "..++++###+++....", "....+++++++.....", "................");
		PIXELS[4] = rows("................", ".....oooo.......", "...oo####oo.....", "..o########oo...", "..o####+####oo..", ".o####++#####o..", ".o###+++######o.", ".o##++++##+##oo.",
				".o##+++##++##o..", "..o#++###++##o..", "..o+++##+++##o..", "...o++++++##o...", "....oo++++oo....", "......oooo......", "................", "................");
		PIXELS[5] = rows("................", ".......##.......", ".......##.......", ".......##.......", "......o##o......", "......o##o......", ".....o####o.....", ".##############.",
				".##############.", ".....o####o.....", "......o##o......", "......o##o......", ".......##.......", ".......##.......", ".......##.......", "................");
		PIXELS[6] = rows("................", ".......##.......", ".......##.......", "......####......", "......####......", ".....######.....", "###############.", ".#############+.",
				"..###########+..", "...#########+...", "...#########+...", "..##########++..", "..####++++###+..", ".####+....+###+.", ".##+........+#+.", "................");
		PIXELS[7] = rows("................", "................", "..####....####..", ".######..######.", "################", "##o#############", "#oo############+", "################",
				"###############+", ".#############+.", "..###########+..", "...#########+...", "....#######+....", ".....#####+.....", "......###+......", ".......#+.......");
		PIXELS[8] = rows(".......##.......", "....#..##..#....", ".....#.##.#.....", ".#....####....#.", "..#....##....#..", ".####..##..####.", "....##.##.##....", "################",
				"################", "....##.##.##....", ".####..##..####.", "..#....##....#..", ".#....####....#.", ".....#.##.#.....", "....#..##..#....", ".......##.......");
		PIXELS[9] = rows("................", ".......#........", ".......#........", "......###.......", "......###.......", ".....#####......", ".....#####......", "....###+###.....",
				"....##++###.....", "...##+++####....", "...##+++####....", "...##++#####....", "...#########....", "....#######.....", ".....#####......", "................");
		PIXELS[11] = rows("................", "...........###..", ".........#####..", ".......#####+#..", "......####+-##..", ".....####-+##+..", "....####-+###+..", "...####-####+...",
				"...###-#####+...", "..###-#####+....", "..##-#####+.....", "..#-####++......", "..-++++.........", ".-..............", "-...............", "................");
		PIXELS[12] = rows("................", "................", "................", "................", ".##############.", ".##############.", ".##############.", ".##############.",
				".##############.", ".++++++++++++++.", ".++++++++++++++.", ".==============.", "................", "................", "................", "................");
		PIXELS[13] = rows("................", ".......#######..", ".......########.", ".......##....##.", ".......##....##.", ".......##....##.", ".......##....##.", ".......##....##.",
				".......##....##.", "...######..####.", "..#######.#####.", "..#######.#####.", "..######...###..", "...###..........", "................", "................");
		PIXELS[14] = rows("................", ".....oooooo.....", "...oo::::::oo...", "..o::##::::::o..", "..o:##:::::::o..", ".o::#:::::::::o.", ".o::::::::::::o.", ".o::::::::::::o.",
				".o::::::::::::o.", ".o::::::::::::o.", ".o:::::::::#::o.", "..o:::::::##:o..", "..o::::::##::o..", "...oo::::::oo...", ".....oooooo.....", "................");
		PIXELS[15] = rows("................", "................", "................", "......####......", "....########....", "...##########...", "..###########...", ".##############.",
				"################", "################", "################", "++############++", ".++++++++++++++.", "...==========...", "................", "................");
	}

	private static String[] rows(String... r) {
		if (r.length != 16) {
			throw new IllegalArgumentException();
		}
		for (int i = 0; i < 16; i++) {
			r[i] = (r[i] + "................").substring(0, 16);
		}
		return r;
	}
}
