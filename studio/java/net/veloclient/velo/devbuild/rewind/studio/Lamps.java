package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What a lamp in the scene can be: its kinds, how it moves in brightness and color, and ready-made ones. */
public final class Lamps {

	public static final int POINT = 0;
	public static final int SPOT = 1;
	public static final int AREA = 2;
	public static final int TUBE = 3;
	public static final int SUN = 4;
	/** Real flames in a circle: they burn, throw sparks, let the air swim and light everything around. */
	public static final int FIRE = 5;
	/** Lightning that strikes again and again around a circle. */
	public static final int STORM = 6;
	/** A black hole: it bends the picture behind it and has a glowing disk. */
	public static final int HOLE = 7;
	/** A dome of energy cells. */
	public static final int SHIELD = 8;
	/** The bright arc a blade leaves in the air. */
	public static final int SLASH = 9;

	public static final List<String> KINDS = List.of("Point", "Spot", "Area", "Tube", "Sun", "Fire", "Lightning storm", "Black hole", "Energy shield", "Slash");

	/** Drawn as a thing of its own, not only light. */
	public static boolean energy(int kind) {
		return kind >= FIRE;
	}
	public static final List<String> PATTERNS = List.of("None", "Picture", "Window", "Blinds", "Dots", "Star", "Rings", "Leaves");
	public static final List<String> MOVES = List.of("Steady", "Flicker", "Pulse", "Strobe", "Two colors", "Police", "Rainbow", "Lightning", "Broken lamp");

	public static final List<Param> PARAMS = List.of(
			Param.choice("kind", "Type", "Light", POINT, KINDS),
			Param.color("color", "Light color", "Light", 0xFFD9A0),
			Param.num("strength", "Strength", "Light", 0, 10, 0.05, 1, "x"),
			Param.both("warmth", "Cold / warm", "Light"),
			Param.num("reach", "Light reach", "Light", 0.5, 96, 0.5, 10, ""),
			Param.num("even", "Evenness", "Light", 0.05, 1.5, 0.01, 0.22, "%"),
			Param.pct("shadow", "Shadows", "Light", 0),
			Param.pct("gloss", "Shine on surfaces", "Light", 0),
			Param.num("light", "Minecraft light", "Light", 0, 15, 1, 15, ""),
			Param.angle("yaw", "Turn", "Shape", 0),
			Param.num("pitch", "Tilt", "Shape", -180, 180, 1, 0, "°"),
			Param.angle("roll", "Roll", "Shape", 0),
			Param.num("cone", "Cone", "Shape", 2, 170, 1, 50, "°"),
			Param.pct("soft", "Soft edge", "Shape", 0.3),
			Param.num("wide", "Width", "Shape", 0.05, 64, 0.05, 2, ""),
			Param.num("tall", "Height", "Shape", 0.05, 64, 0.05, 1, ""),
			Param.num("thick", "Thickness", "Shape", 0.1, 8, 0.05, 1, ""),
			Param.pct("lit", "How much of it", "Shape", 1),
			Param.pct("sparks", "Sparks", "Shape", 0.7),
			Param.choice("pattern", "Pattern", "Pattern", 0, PATTERNS),
			Param.angle("pattern_turn", "Pattern turn", "Pattern", 0),
			Param.num("pattern_size", "Pattern size", "Pattern", 0.1, 4, 0.01, 1, "x"),
			Param.num("beam", "Visible beam", "Glow", 0, 4, 0.01, 0, "%"),
			Param.pct("body", "Visible lamp", "Glow", 0),
			Param.pct("halo", "Visible glow", "Glow", 0),
			Param.num("size", "Glow size", "Glow", 0.1, 16, 0.1, 2, ""),
			Param.choice("move", "Behavior", "Movement", 0, MOVES),
			Param.num("speed", "Speed", "Movement", 0.05, 20, 0.05, 1, "x"),
			Param.pct("amount", "How much", "Movement", 1),
			Param.color("color2", "Second color", "Movement", 0x3A6BFF));

	private static final Map<String, Param> BY_ID = new LinkedHashMap<>();

	static {
		PARAMS.forEach(p -> BY_ID.put(p.id(), p));
	}

	private Lamps() {
	}

	/** Which of the values do something for this lamp right now. */
	public static List<Param> shown(List<Param> all, Anim a, double t) {
		int kind = (int) Math.round(a.get(BY_ID.get("kind"), t));
		int move = (int) Math.round(a.get(BY_ID.get("move"), t));
		boolean pattern = a.get(BY_ID.get("pattern"), t) > 0.5;
		List<Param> out = new ArrayList<>();
		for (Param p : all) {
			boolean on = switch (p.id()) {
				case "yaw" -> kind != POINT;
				case "pitch" -> kind != POINT && kind != FIRE && kind != STORM && kind != SHIELD;
				case "roll" -> kind == AREA || kind == SPOT || kind == HOLE || kind == SLASH;
				case "cone", "soft" -> kind == SPOT;
				case "pattern" -> kind == SPOT;
				case "pattern_turn", "pattern_size" -> kind == SPOT && pattern;
				case "wide" -> kind == AREA || kind == TUBE || energy(kind);
				case "tall" -> kind == AREA || kind == FIRE || kind == STORM;
				case "thick" -> kind == FIRE || kind == STORM || kind == SLASH;
				case "lit" -> energy(kind);
				case "sparks" -> energy(kind) && kind != HOLE;
				case "reach" -> kind != SUN;
				case "beam" -> !energy(kind) && kind != SUN || kind == FIRE || kind == SHIELD;
				case "even", "body", "halo", "size" -> kind != SUN && !energy(kind);
				case "shadow" -> !energy(kind);
				case "speed" -> move != 0 || energy(kind);
				case "amount" -> move != 0;
				case "color2" -> move == 4 || move == 5;
				default -> true;
			};
			if (on || a.keys.get(p.id()) != null) {
				out.add(p);
			}
		}
		return out;
	}

	/** Its colour (0xRRGGBB) and strength at this moment: the same every time the recording is there. */
	public static double[] now(Anim a, double t, int seed) {
		int color = (int) a.get(BY_ID.get("color"), t) & 0xFFFFFF;
		double strength = a.get(BY_ID.get("strength"), t);
		double much = a.get(BY_ID.get("amount"), t);
		double at = t * a.get(BY_ID.get("speed"), t);
		double part = Math.floorMod(seed, 997) * 1.37;
		double k = 1;
		switch ((int) Math.round(a.get(BY_ID.get("move"), t))) {
			case 1 -> k = 0.45 + 0.75 * (noise(at * 7 + part) * 0.6 + noise(at * 17 + part + 50) * 0.4);
			case 2 -> k = 0.5 - 0.5 * Math.cos(at * Math.PI * 2);
			case 3 -> k = frac(at * 6) < 0.35 ? 1 : 0;
			case 4 -> color = mix(color, (int) a.get(BY_ID.get("color2"), t), much * (0.5 - 0.5 * Math.cos(at * Math.PI)));
			case 5 -> {
				double p = frac(at * 1.2);
				double f = frac(p * 6);
				color = p < 0.5 ? color : (int) a.get(BY_ID.get("color2"), t);
				k = frac(p * 2) < 0.7 && f < 0.6 ? 1 : 0.05;
			}
			case 6 -> color = mix(color, java.awt.Color.HSBtoRGB((float) frac(at * 0.2), 0.9f, 1) & 0xFFFFFF, much);
			case 7 -> {
				// a few flashes, then a long dark
				double slot = Math.floor(at * 0.7 + part);
				double in = frac(at * 0.7 + part) - hash(slot) * 0.6;
				k = in < 0 ? 0 : Math.exp(-in * 22) + (in > 0.09 ? Math.exp(-(in - 0.09) * 14) * 0.8 : 0) + (in > 0.2 ? Math.exp(-(in - 0.2) * 20) * hash(slot + 9) : 0);
				k = Math.min(1.2, k);
			}
			case 8 -> {
				double n = noise(at * 1.3 + part);
				k = n < 0.45 ? (hash(Math.floor(at * 22) + part) < 0.5 ? 0.08 : 0.9) : 1;
			}
			default -> {
			}
		}
		int move = (int) Math.round(a.get(BY_ID.get("move"), t));
		if (move != 4 && move != 6) {
			k = 1 + (k - 1) * much;
		}
		return new double[] {warm(color, a.get(BY_ID.get("warmth"), t)), Math.max(0, strength * k)};
	}

	/** Colder (bluer) or warmer (more orange), as bright as before. */
	static int warm(int c, double by) {
		if (Math.abs(by) < 0.005) {
			return c;
		}
		int to = by > 0 ? 0xFF9A3C : 0x7AB0FF;
		double k = Math.abs(by);
		int out = 0;
		for (int s = 16; s >= 0; s -= 8) {
			double v = c >> s & 255;
			double tint = v * (to >> s & 255) / 255.0;
			out |= (int) Math.round(v + (tint - v) * k) << s;
		}
		return out;
	}

	public static int mix(int a, int b, double k) {
		int out = 0;
		for (int s = 16; s >= 0; s -= 8) {
			double v = a >> s & 255;
			out |= (int) Math.round(v + ((b >> s & 255) - v) * Math.max(0, Math.min(1, k))) << s;
		}
		return out;
	}

	private static double frac(double v) {
		return v - Math.floor(v);
	}

	static double hash(double n) {
		return frac(Math.sin(n * 127.1 + 311.7) * 43758.5453);
	}

	static double noise(double x) {
		double i = Math.floor(x);
		double f = x - i;
		f = f * f * (3 - 2 * f);
		return hash(i) + (hash(i + 1) - hash(i)) * f;
	}

	/** Which way it shines: Minecraft's yaw, pitch down. */
	public static double[] way(double yaw, double pitch) {
		double a = Math.toRadians(yaw);
		double b = Math.toRadians(pitch);
		return new double[] {-Math.sin(a) * Math.cos(b), -Math.sin(b), Math.cos(a) * Math.cos(b)};
	}

	/** Direction, right and up of a lamp. */
	public static double[][] axes(double yaw, double pitch, double roll) {
		double[] d = way(yaw, pitch);
		double a = Math.toRadians(yaw);
		double[] r = {-Math.cos(a), 0, -Math.sin(a)};
		double[] u = {r[1] * d[2] - r[2] * d[1], r[2] * d[0] - r[0] * d[2], r[0] * d[1] - r[1] * d[0]};
		double c = Math.cos(Math.toRadians(roll));
		double s = Math.sin(Math.toRadians(roll));
		double[] r2 = new double[3];
		double[] u2 = new double[3];
		for (int i = 0; i < 3; i++) {
			r2[i] = r[i] * c + u[i] * s;
			u2[i] = u[i] * c - r[i] * s;
		}
		return new double[][] {d, r2, u2};
	}

	// ---- ready-made ----

	public record Preset(String name, Map<String, Double> values) {
	}

	private static final List<Preset> PRESETS = new ArrayList<>();

	private static void preset(String name, int kind, int color, double strength, double reach, Object... more) {
		Map<String, Double> v = new LinkedHashMap<>();
		v.put("kind", (double) kind);
		v.put("color", (double) color);
		v.put("strength", strength);
		v.put("reach", reach);
		v.put("shadow", 0.8);
		for (int i = 0; i < more.length; i += 2) {
			v.put((String) more[i], ((Number) more[i + 1]).doubleValue());
		}
		for (String id : v.keySet()) {
			if (!BY_ID.containsKey(id)) {
				throw new IllegalArgumentException(id);
			}
		}
		PRESETS.add(new Preset(name, v));
	}

	static {
		preset("Lamp", POINT, 0xFFD9A0, 1.4, 12);
		preset("Torch", POINT, 0xFF9A3C, 1.6, 9, "move", 1, "amount", 0.6, "halo", 0.5, "size", 1.2);
		preset("Candle", POINT, 0xFFB45A, 1.1, 5, "move", 1, "amount", 0.35, "speed", 0.6, "light", 6, "halo", 0.4, "size", 0.6);
		preset("Campfire", POINT, 0xFF7A28, 2.2, 14, "move", 1, "amount", 0.8, "beam", 0.05);
		preset("Fire ring", FIRE, 0xFF7A1F, 1, 16, "wide", 7, "tall", 2.6, "beam", 1, "light", 0, "gloss", 0.4);
		preset("Soul fire ring", FIRE, 0x2FB8FF, 1, 16, "wide", 7, "tall", 2.6, "beam", 1, "light", 0, "gloss", 0.4);
		preset("Wall of flames", FIRE, 0xFF7A1F, 1.1, 24, "wide", 14, "tall", 5, "thick", 1.6, "beam", 1, "light", 0, "gloss", 0.4);
		preset("Bonfire", FIRE, 0xFF7A1F, 1, 12, "wide", 0.3, "tall", 2.2, "thick", 1.1, "beam", 0.7, "light", 0);
		preset("Lightning storm", STORM, 0x7A9BFF, 1.2, 24, "wide", 8, "tall", 14, "thick", 1, "lit", 0.7, "sparks", 0.8, "light", 0);
		preset("Violet storm", STORM, 0xB04BFF, 1.2, 24, "wide", 8, "tall", 14, "thick", 1, "lit", 0.7, "sparks", 0.8, "light", 0);
		preset("Black hole", HOLE, 0xFF8C32, 1.1, 24, "wide", 7, "pitch", 12, "light", 0);
		preset("Blue black hole", HOLE, 0x3C9BFF, 1.1, 24, "wide", 7, "pitch", 12, "light", 0);
		preset("Energy shield", SHIELD, 0x4696FF, 1.1, 14, "wide", 5, "beam", 1, "sparks", 0.8, "light", 0);
		preset("Slash", SLASH, 0xFF2A3C, 1.5, 12, "wide", 4.4, "thick", 1, "roll", 35, "light", 0);
		preset("Ice slash", SLASH, 0x3CAAFF, 1.5, 12, "wide", 4.4, "thick", 1, "roll", -35, "light", 0);
		preset("Spotlight", SPOT, 0xFFFFFF, 3, 24, "pitch", 60, "cone", 40, "beam", 0.35, "light", 0, "even", 0.6);
		preset("Stage beam", SPOT, 0x5A7BFF, 4, 32, "pitch", 50, "cone", 14, "soft", 0.4, "beam", 1.2, "light", 0, "even", 0.8);
		preset("Flashlight", SPOT, 0xF4F7FF, 3, 28, "cone", 34, "soft", 0.6, "beam", 0.15, "light", 0, "even", 0.5);
		preset("Window", SPOT, 0xFFE2B0, 3.5, 24, "pitch", 40, "cone", 45, "soft", 0.05, "pattern", 2, "beam", 0.25, "light", 0, "even", 0.9);
		preset("Leaves", SPOT, 0xFFF0C8, 3, 30, "pitch", 70, "cone", 80, "pattern", 7, "beam", 0.15, "light", 0, "even", 0.9);
		preset("Softbox", AREA, 0xFFFFFF, 1.8, 14, "wide", 2, "tall", 2, "light", 0, "even", 0.4, "body", 1);
		preset("Rim light", AREA, 0x7FC8FF, 3, 10, "wide", 1, "tall", 3, "light", 0, "gloss", 0.4);
		preset("Screen", AREA, 0x7FA8FF, 1.6, 8, "wide", 1.6, "tall", 0.9, "light", 0, "body", 1, "move", 1, "amount", 0.4, "speed", 0.5);
		preset("Neon tube", TUBE, 0xFF3DC8, 1.8, 9, "wide", 3, "light", 0, "body", 1, "beam", 0.06, "gloss", 0.6);
		preset("Broken lamp", TUBE, 0xDFF2FF, 1.8, 10, "wide", 1.5, "light", 0, "move", 8, "beam", 0.05, "body", 1);
		preset("Sunset", SUN, 0xFF8A3C, 1.6, 10, "yaw", 90, "pitch", 14, "light", 0);
		preset("Moonlight", SUN, 0x7FA0FF, 0.9, 10, "yaw", -60, "pitch", 50, "light", 0);
		preset("Police", POINT, 0xFF1E1E, 3.5, 20, "color2", 0x1E4BFF, "move", 5, "light", 0, "gloss", 0.5, "beam", 0.05, "even", 0.5);
		preset("Disco", SPOT, 0xFF3DC8, 4, 24, "pitch", 60, "cone", 60, "pattern", 4, "move", 6, "beam", 0.6, "light", 0, "even", 0.8);
		preset("Strobe", POINT, 0xFFFFFF, 4, 24, "even", 0.5, "move", 3, "light", 0);
		preset("Lightning", SUN, 0xBFD4FF, 5, 10, "pitch", 65, "move", 7, "light", 0);
		preset("Magic", POINT, 0xA04DFF, 2, 10, "move", 2, "speed", 0.5, "amount", 0.5, "beam", 0.12, "halo", 0.6);
	}

	public static List<Preset> presets() {
		return PRESETS;
	}

	public static Preset preset(String name) {
		return PRESETS.stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	/** Turns a lamp into this one; where it is (and, if it had one, its direction) stays. */
	public static void apply(Preset p, Anim a) {
		boolean aimed = a.base.containsKey("yaw") || a.base.containsKey("pitch");
		for (Param q : PARAMS) {
			boolean way = q.id().equals("yaw") || q.id().equals("pitch") || q.id().equals("roll");
			if (way && aimed) {
				continue;
			}
			a.clear(q.id());
			Double v = p.values().get(q.id());
			if (v != null && v != q.def()) {
				a.base.put(q.id(), v);
			}
		}
	}
}
