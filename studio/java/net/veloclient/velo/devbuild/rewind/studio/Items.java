package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What can be set (and animated) on an item of the cut, by its kind, and the ready-made ways in and out. */
public final class Items {

	public static final List<String> BLENDS = List.of("Normal", "Add", "Multiply", "Screen", "Overlay", "Difference");

	/** Place on the picture. Order of the layer values in the mix shader is in StudioPass. */
	public static final List<Param> LAYER = List.of(
			Param.num("x", "X", "Place", -2, 2, 0.01, 0, "%"),
			Param.num("y", "Y", "Place", -2, 2, 0.01, 0, "%"),
			Param.num("scale", "Size", "Place", 0, 8, 0.01, 1, "%"),
			Param.angle("rot", "Rotation", "Place", 0),
			Param.num("tilt_x", "Tilt up", "Place", -80, 80, 1, 0, "°"),
			Param.num("tilt_y", "Tilt side", "Place", -80, 80, 1, 0, "°"),
			Param.toggle("flip", "Mirror", "Place", false),
			Param.pct("opacity", "Opacity", "Look", 1),
			Param.choice("blend", "Blend", "Look", 0, BLENDS),
			Param.num("bright", "Brightness", "Look", 0, 3, 0.01, 1, "%"),
			Param.num("sat", "Color", "Look", 0, 3, 0.01, 1, "%"),
			Param.pct("radius", "Round corners", "Shape", 0),
			Param.pct("crop_l", "Crop left", "Shape", 0),
			Param.pct("crop_t", "Crop top", "Shape", 0),
			Param.pct("crop_r", "Crop right", "Shape", 0),
			Param.pct("crop_b", "Crop bottom", "Shape", 0),
			Param.pct("key", "Green screen", "Green screen", 0),
			Param.color("key_color", "Screen color", "Green screen", 0x00FF00),
			Param.toggle("behind", "Behind the players", "Place", false));

	public static final List<Param> SOUND = List.of(
			Param.num("volume", "Volume", "Sound", 0, 3, 0.01, 1, "%"),
			Param.both("pan", "Left / right", "Sound"),
			Param.num("fade_in", "Fade in", "Sound", 0, 10, 0.05, 0, "s"),
			Param.num("fade_out", "Fade out", "Sound", 0, 10, 0.05, 0, "s"),
			Param.num("bass", "Bass", "Tone", -18, 18, 0.5, 0, "dB"),
			Param.num("mid", "Mids", "Tone", -18, 18, 0.5, 0, "dB"),
			Param.num("treble", "Treble", "Tone", -18, 18, 0.5, 0, "dB"),
			Param.pct("muffle", "Muffled", "Tone", 0),
			Param.pct("thin", "Phone", "Tone", 0),
			Param.pct("echo", "Echo", "Space", 0),
			Param.num("echo_time", "Echo time", "Space", 0.05, 1, 0.01, 0.28, "s"),
			Param.pct("room", "Room", "Space", 0),
			Param.toggle("duck", "Lower others while it plays", "Mix", false));

	private static final Param SPEED = Param.num("speed", "Speed", "Speed", 0.1, 8, 0.05, 1, "x");
	private static final Param COLOR = Param.color("color", "Color", "Color", 0x101218);
	private static final Param COLOR2 = Param.color("color2", "Second color", "Color", 0x101218);
	private static final Param COLOR_ANGLE = Param.angle("color_angle", "Direction", "Color", 90);

	private static final Map<StudioProject.Kind, List<Param>> BY_KIND = new java.util.EnumMap<>(StudioProject.Kind.class);

	static {
		for (StudioProject.Kind k : StudioProject.Kind.values()) {
			List<Param> l = new ArrayList<>();
			if (k == StudioProject.Kind.COLOR) {
				l.addAll(List.of(COLOR, COLOR2, COLOR_ANGLE));
			}
			if (k == StudioProject.Kind.TEXT) {
				l.addAll(TypeStyle.PARAMS);
			}
			if (k.visual()) {
				for (Param p : LAYER) {
					// a text has its own design: no cropping or keying
					if (k != StudioProject.Kind.TEXT || !p.group().equals("Green screen") && !p.group().equals("Shape")) {
						l.add(p);
					}
				}
			}
			if (k == StudioProject.Kind.VIDEO || k == StudioProject.Kind.AUDIO) {
				l.add(SPEED);
				l.add(Param.toggle("pitch", "Keep the pitch", "Speed", true));
				l.addAll(SOUND);
			}
			BY_KIND.put(k, List.copyOf(l));
		}
	}

	/** Places for a picture or video, for frames and pictures of the same shape. */
	public static final Map<String, Map<String, Double>> LAYOUTS = new java.util.LinkedHashMap<>();

	private static void layout(String name, double x, double y, double scale, double side, double top, double radius) {
		Map<String, Double> m = new java.util.LinkedHashMap<>();
		m.put("x", x);
		m.put("y", y);
		m.put("scale", scale);
		m.put("rot", 0.0);
		m.put("crop_l", side);
		m.put("crop_r", side);
		m.put("crop_t", top);
		m.put("crop_b", top);
		m.put("radius", radius);
		LAYOUTS.put(name, m);
	}

	static {
		layout("Full frame", 0, 0, 1, 0, 0, 0);
		layout("Small, top left", -0.33, -0.33, 0.28, 0, 0, 0.12);
		layout("Small, top right", 0.33, -0.33, 0.28, 0, 0, 0.12);
		layout("Small, bottom left", -0.33, 0.33, 0.28, 0, 0, 0.12);
		layout("Small, bottom right", 0.33, 0.33, 0.28, 0, 0, 0.12);
		layout("Card in the middle", 0, 0, 0.7, 0, 0, 0.06);
		layout("Left half", -0.25, 0, 1, 0.25, 0, 0);
		layout("Right half", 0.25, 0, 1, 0.25, 0, 0);
		layout("Upper half", 0, -0.25, 1, 0, 0.25, 0);
		layout("Lower half", 0, 0.25, 1, 0, 0.25, 0);
		layout("Quarter, top left", -0.25, -0.25, 0.5, 0, 0, 0);
		layout("Quarter, top right", 0.25, -0.25, 0.5, 0, 0, 0);
		layout("Quarter, bottom left", -0.25, 0.25, 0.5, 0, 0, 0);
		layout("Quarter, bottom right", 0.25, 0.25, 0.5, 0, 0, 0);
		layout("Circle, bottom right", 0.38, 0.3, 0.34, 0.21875, 0, 1);
	}

	private Items() {
	}

	public static List<Param> params(StudioProject.Kind kind) {
		return BY_KIND.get(kind);
	}

	public static Param param(StudioProject.Kind kind, String id) {
		for (Param p : BY_KIND.get(kind)) {
			if (p.id().equals(id)) {
				return p;
			}
		}
		return null;
	}

	public static double speed(StudioProject.Item i, double t) {
		return i.kind == StudioProject.Kind.VIDEO || i.kind == StudioProject.Kind.AUDIO ? Math.max(0.05, i.props.get(SPEED, t)) : 1;
	}

	/** Seconds of the file that {@code t} seconds of the item use up. */
	public static double sourceSpan(StudioProject.Item i, double t) {
		if (!i.props.animated("speed")) {
			return t * speed(i, 0);
		}
		double sum = 0;
		int n = (int) Math.ceil(Math.abs(t) * 60);
		for (int k = 0; k < n; k++) {
			sum += speed(i, (k + 0.5) * t / n) * t / n;
		}
		return sum;
	}

	/** The second of the file shown (or heard) at item time {@code t}. */
	public static double source(StudioProject.Item i, double t) {
		return i.in + sourceSpan(i, t);
	}

	/** Fades of sounds: 0..1. */
	public static double fade(StudioProject.Item i, double t) {
		double in = i.props.get("fade_in", 0, 0);
		double out = i.props.get("fade_out", 0, 0);
		double f = 1;
		if (in > 0) {
			f = Math.min(f, Math.max(0, t / in));
		}
		if (out > 0) {
			f = Math.min(f, Math.max(0, (i.length - t) / out));
		}
		return f;
	}

	// ---- ways in and out ----

	private static final Map<String, StudioProject.InOut> MOVES = new java.util.LinkedHashMap<>();

	static {
		move("None", 0, 0, 0, 1, 0, 1, "Ease out", "All", 0);
		move("Fade", 0.5, 0, 0, 1, 0, 0, "Smooth", "All", 0);
		move("Slide up", 0.5, 0, 1.2, 1, 0, 0, "Ease out", "All", 0);
		move("Slide down", 0.5, 0, -1.2, 1, 0, 0, "Ease out", "All", 0);
		move("From left", 0.6, -4, 0, 1, 0, 0, "Ease out", "All", 0);
		move("From right", 0.6, 4, 0, 1, 0, 0, "Ease out", "All", 0);
		move("Pop", 0.45, 0, 0, 0, 0, 1, "Back out", "All", 0);
		move("Bounce", 0.9, 0, -3, 1, 0, 0, "Bounce", "All", 0);
		move("Elastic", 1, 0, 0, 0, 0, 1, "Elastic", "All", 0);
		move("Zoom out", 0.5, 0, 0, 3, 0, 0, "Ease out", "All", 0);
		move("Spin", 0.7, 0, 0, 0, -180, 0, "Ease out", "All", 0);
		move("Blur", 0.6, 0, 0, 1.15, 0, 0, "Ease out", "All", 0).blur = 1;
		move("Typewriter", 1.2, 0, 0, 1, 0, 1, "Linear", "Letter", 1).type = true;
		move("Word by word", 1.2, 0, 0, 1, 0, 1, "Linear", "Word", 1).type = true;
		move("Letters rise", 0.9, 0, 1, 1, 0, 0, "Back out", "Letter", 0.7);
		move("Letters drop", 1.1, 0, -1.6, 1, 0, 0, "Bounce", "Letter", 0.7);
		move("Letters pop", 0.9, 0, 0, 0, 0, 1, "Back out", "Letter", 0.75);
		move("Letters spin", 1, 0, 0.4, 0.2, 140, 0, "Ease out", "Letter", 0.7);
		move("Letters fly in", 1, 5, 0, 1, 25, 0, "Ease out", "Letter", 0.75);
		StudioProject.InOut scatter = move("Scatter", 1, 2.5, -2, 0.4, 200, 0, "Ease out", "Letter", 0.5);
		scatter.order = "Random";
		move("From the middle", 0.9, 0, 0.8, 0.5, 0, 0, "Back out", "Letter", 0.7).order = "Middle";
		move("Words pop", 0.9, 0, 0, 0, 0, 1, "Back out", "Word", 0.75);
		move("Words slam", 0.9, 0, 0, 2.6, 0, 0, "Sharp in-out", "Word", 0.8);
		move("Lines slide", 1, -6, 0, 1, 0, 0, "Ease out", "Line", 0.6);
	}

	private static StudioProject.InOut move(String name, double seconds, double dx, double dy, double scale, double rot, double alpha, String ease,
			String unit, double stagger) {
		StudioProject.InOut a = new StudioProject.InOut();
		a.name = name;
		a.seconds = seconds;
		a.dx = dx;
		a.dy = dy;
		a.scale = scale;
		a.rot = rot;
		a.alpha = alpha;
		a.ease = ease;
		a.unit = unit;
		a.stagger = stagger;
		MOVES.put(name, a);
		return a;
	}

	public static Map<String, StudioProject.InOut> moves() {
		return MOVES;
	}

	/** One piece of a text (or the whole picture) at a moment. */
	public static final class Pose {
		public double dx;
		public double dy;
		public double scale = 1;
		public double rot;
		public double alpha = 1;
		public double blur;
		/** Turns the hue (rainbow), -1 = off. */
		public double hue = -1;

		public boolean still() {
			return dx == 0 && dy == 0 && scale == 1 && rot == 0 && alpha == 1 && blur == 0 && hue < 0;
		}
	}

	/** How far in (0 = away, 1 = there) piece {@code n} of {@code count} is after {@code x} (0..1) of the animation. */
	static double part(StudioProject.InOut a, int n, int count, double x) {
		if (count <= 1) {
			return x;
		}
		double place = switch (a.order) {
			case "Backward" -> count - 1 - n;
			case "Middle" -> Math.abs(n - (count - 1) / 2.0) * 2 * (count - 1) / Math.max(1, count - 1);
			case "Random" -> shuffled(count)[n];
			default -> n;
		} / (count - 1);
		double span = 1 - a.stagger * (a.type ? 1 : 0.85);
		double from = place * (1 - span);
		return span < 1e-6 ? x >= from ? 1 : 0 : Math.max(0, Math.min(1, (x - from) / span));
	}

	private static int[] shuffled(int count) {
		int[] o = new int[count];
		for (int i = 0; i < count; i++) {
			o[i] = i;
		}
		java.util.Random r = new java.util.Random(count * 31L + 7);
		for (int i = count - 1; i > 0; i--) {
			int j = r.nextInt(i + 1);
			int s = o[i];
			o[i] = o[j];
			o[j] = s;
		}
		return o;
	}

	private static void add(Pose p, StudioProject.InOut a, int n, int count, double x) {
		double k = part(a, n, count, x);
		if (a.type) {
			p.alpha *= k > 0 && x > 0 || k >= 1 ? 1 : 0;
			return;
		}
		double e = Ease.apply(a.ease, k);
		double away = 1 - e;
		p.dx += a.dx * away;
		p.dy += a.dy * away;
		p.scale *= Math.max(0, a.scale + (1 - a.scale) * e);
		p.rot += a.rot * away;
		p.alpha *= Math.max(0, Math.min(1, a.alpha + (1 - a.alpha) * Math.min(1, k * 1.6)));
		p.blur = Math.max(p.blur, a.blur * Math.max(0, away));
	}

	/** Where a piece is at item time {@code t} of an item {@code length} long. */
	public static Pose pose(StudioProject.InOut in, StudioProject.InOut out, double t, double length, int n, int count) {
		Pose p = new Pose();
		if (!in.none() && t < in.seconds) {
			add(p, in, n, count, t / in.seconds);
		}
		if (!out.none() && t > length - out.seconds) {
			add(p, out, n, count, Math.max(0, (length - t) / out.seconds));
		}
		return p;
	}

	public static Pose pose(StudioProject.Item i, double t) {
		return pose(i.inAnim, i.outAnim, t, i.length, 0, 1);
	}

	/** Values as a plain map (for presets). */
	public static Map<String, Double> values(Anim a, double t, List<Param> params) {
		Map<String, Double> out = new TreeMap<>();
		for (Param p : params) {
			double v = a.get(p, t);
			if (v != p.def()) {
				out.put(p.id(), v);
			}
		}
		return out;
	}
}
