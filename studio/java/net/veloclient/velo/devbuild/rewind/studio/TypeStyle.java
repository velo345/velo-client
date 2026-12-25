package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A text on the picture or in the world. What it says, its font and its movement are here; every number and colour is a
 * {@link Param} in the owner's {@link Anim}, so all of it can have keyframes.
 */
public final class TypeStyle {

	public static final List<String> FILLS = List.of("Solid", "Gradient", "Rainbow", "Gold", "Chrome", "Ice", "Lava", "Stripes");
	public static final List<String> LOOPS = List.of("None", "Wave", "Float", "Shake", "Pulse", "Swing", "Jitter", "Rainbow", "Flicker", "Heartbeat");
	public static final List<String> ALIGN = List.of("Left", "Middle", "Right");

	public static final List<Param> PARAMS = List.of(
			Param.num("size", "Font size", "Text", 0.01, 0.8, 0.005, 0.11, "%"),
			Param.choice("align", "Align", "Text", 1, ALIGN),
			Param.num("spacing", "Letter spacing", "Text", -0.3, 2, 0.01, 0, "%"),
			Param.num("line", "Line height", "Text", 0.5, 3, 0.01, 1.15, "%"),
			Param.num("slant", "Slant", "Text", -0.6, 0.6, 0.01, 0, "%"),
			Param.num("arc", "Arc", "Text", -1, 1, 0.01, 0, "%"),
			Param.choice("fill", "Fill", "Color", 0, FILLS),
			Param.color("color", "Color", "Color", 0xFFFFFF),
			Param.color("color2", "Second color", "Color", 0x7FB4FF),
			Param.angle("fill_angle", "Direction", "Color", 90),
			Param.num("fill_move", "Color movement", "Color", -3, 3, 0.05, 0, "x"),
			Param.num("outline", "Outline", "Outline", 0, 0.5, 0.005, 0, "%"),
			Param.color("outline_color", "Outline color", "Outline", 0x000000),
			Param.num("outline2", "Second outline", "Outline", 0, 0.5, 0.005, 0, "%"),
			Param.color("outline2_color", "Second color", "Outline", 0xFFFFFF),
			Param.pct("shadow", "Shadow", "Shadow", 0),
			Param.num("shadow_x", "Shadow side", "Shadow", -0.6, 0.6, 0.01, 0.05, "%"),
			Param.num("shadow_y", "Shadow down", "Shadow", -0.6, 0.6, 0.01, 0.06, "%"),
			Param.pct("shadow_soft", "Softness", "Shadow", 0.2),
			Param.color("shadow_color", "Shadow color", "Shadow", 0x000000),
			Param.pct("glow", "Glow", "Glow", 0),
			Param.pct("glow_size", "Glow size", "Glow", 0.4),
			Param.color("glow_color", "Glow color", "Glow", 0x5AA0FF),
			Param.pct("shine", "Shading", "Shading", 0),
			Param.num("bevel", "Bevel", "Shading", 0, 0.3, 0.005, 0, "%"),
			Param.pct("box", "Box", "Box", 0),
			Param.color("box_color", "Box color", "Box", 0x000000),
			Param.num("box_pad", "Box margin", "Box", 0, 2, 0.02, 0.3, "%"),
			Param.pct("box_round", "Box corners", "Box", 0.3),
			Param.num("loop_power", "Movement", "Movement", 0, 3, 0.05, 1, "%"),
			Param.num("loop_speed", "Movement speed", "Movement", 0, 5, 0.05, 1, "x"),
			Param.color("cap_color", "Spoken word", "Spoken word", 0xFFE234),
			Param.toggle("cap_keep", "Keep the color", "Spoken word", false),
			Param.num("cap_size", "Spoken word size", "Spoken word", 0.7, 1.8, 0.01, 1.08, "%"),
			Param.pct("cap_rest", "Other words", "Spoken word", 1),
			Param.pct("cap_box", "Box behind it", "Spoken word", 0),
			Param.color("cap_box_color", "Box color", "Spoken word", 0x22C55E),
			Param.num("value", "Value", "Number", -1e9, 1e9, 1, 0, ""),
			Param.num("decimals", "Decimals", "Number", 0, 4, 1, 0, ""),
			Param.num("timer", "Timer from", "Number", 0, 86400, 1, 10, "s"),
			Param.num("clock_speed", "Clock speed", "Number", 0, 100, 0.1, 1, "x"));

	public String text = "Text";
	/** A bundled font's name, "Minecraft", an installed font's family or the path of a .ttf/.otf file. */
	public String font = "Archivo Expanded";
	public boolean upper;
	public String loop = "None";

	/** Subtitles: the word being said (-1 = none is marked), how far it has popped up, and whether later words wait. */
	transient int spoken = -1;
	transient double pop = 1;
	transient boolean build;

	/** What a picture of this text depends on besides its saved values. */
	public String state() {
		return spoken < 0 ? "" : spoken + ":" + pop + build;
	}

	public static Param param(String id) {
		for (Param p : PARAMS) {
			if (p.id().equals(id)) {
				return p;
			}
		}
		return null;
	}

	/** Ready-made designs: values and a font. */
	public record Design(String name, String group, String font, Map<String, Double> values) {
	}

	private static final List<Design> DESIGNS = new ArrayList<>();

	private static void design(String group, String name, String font, Object... kv) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
		}
		DESIGNS.add(new Design(name, group, font, m));
	}

	static {
		design("Clean", "Plain", "Archivo Expanded");
		design("Clean", "Soft shadow", "Archivo Expanded", "shadow", 0.7, "shadow_soft", 0.5);
		design("Clean", "Caption", "Inter", "size", 0.055, "box", 0.72, "box_pad", 0.35, "box_round", 0.35);
		design("Clean", "Tag", "Space Grotesk", "size", 0.05, "color", 0x101218, "box", 1, "box_color", 0xFFFFFF, "box_round", 1);
		design("Clean", "Mono", "Geist Mono", "size", 0.06, "shadow", 0.5);
		design("Bold", "YouTube", "Archivo Expanded", "outline", 0.09, "shadow", 0.9, "shadow_y", 0.1, "shadow_x", 0, "shadow_soft", 0.1);
		design("Bold", "Yellow punch", "Archivo Expanded", "color", 0xFFE234, "outline", 0.1, "shadow", 1, "shadow_soft", 0, "shadow_x", 0.06, "shadow_y", 0.08);
		design("Bold", "Double outline", "Gabarito", "color", 0xFF3B4E, "outline", 0.07, "outline_color", 0xFFFFFF, "outline2", 0.07, "outline2_color", 0x15171C);
		design("Bold", "Sticker", "Poppins", "fill", 1, "color", 0xFFB02E, "color2", 0xFF5A36, "outline", 0.1, "outline_color", 0xFFFFFF, "shadow", 0.5, "shadow_soft", 0.4);
		design("Bold", "Red alert", "Archivo Expanded", "color", 0xFFFFFF, "box", 1, "box_color", 0xE3212E, "box_round", 0.1, "slant", 0.18);
		design("Glow", "Neon blue", "Audiowide", "color", 0xE8F4FF, "glow", 1, "glow_size", 0.6, "glow_color", 0x2A8CFF);
		design("Glow", "Neon pink", "Audiowide", "color", 0xFFE6F6, "glow", 1, "glow_size", 0.6, "glow_color", 0xFF2FA8);
		design("Glow", "Ender", "Sora", "fill", 1, "color", 0xE9B8FF, "color2", 0x8A35E8, "glow", 0.9, "glow_size", 0.7, "glow_color", 0x7A1FE0);
		design("Glow", "Fire", "Archivo Expanded", "fill", 6, "glow", 0.9, "glow_size", 0.6, "glow_color", 0xFF5A14);
		design("Glow", "Frost", "Sora", "fill", 5, "glow", 0.6, "glow_size", 0.5, "glow_color", 0x9ADFFF, "outline", 0.03, "outline_color", 0x2D6FA8);
		design("Material", "Gold", "Archivo Expanded", "fill", 3, "outline", 0.05, "outline_color", 0x4A2A00, "shine", 0.8, "bevel", 0.05, "shadow", 0.7);
		design("Material", "Chrome", "Archivo Expanded", "fill", 4, "outline", 0.04, "outline_color", 0x15181F, "shine", 1, "bevel", 0.05, "shadow", 0.6);
		design("Material", "Diamond", "Gabarito", "fill", 1, "color", 0xC9FFFA, "color2", 0x2BC7C0, "shine", 0.9, "bevel", 0.07, "outline", 0.05, "outline_color", 0x0B4F55);
		design("Material", "Rainbow", "Gabarito", "fill", 2, "fill_move", 0.5, "outline", 0.06, "shadow", 0.6);
		design("Material", "Candy", "Gabarito", "fill", 7, "color", 0xFFFFFF, "color2", 0xFF5C8A, "outline", 0.07, "outline_color", 0x8E1F46, "shine", 0.5);
		design("Minecraft", "Chat", "Minecraft", "size", 0.06, "shadow", 1, "shadow_soft", 0, "shadow_x", 0.125, "shadow_y", 0.125, "shadow_color", 0x3F3F3F);
		design("Minecraft", "Title", "Minecraft", "size", 0.16, "shadow", 1, "shadow_soft", 0, "shadow_x", 0.125, "shadow_y", 0.125, "shadow_color", 0x3F3F3F);
		design("Minecraft", "Blocky outline", "Minecraft", "size", 0.14, "outline", 0.125, "color", 0xFFE75A);
		design("Minecraft", "Emerald", "Minecraft", "size", 0.14, "fill", 1, "color", 0x9CFFB4, "color2", 0x17B84A, "outline", 0.125, "outline_color", 0x06361A);
	}

	public static List<Design> designs() {
		return DESIGNS;
	}

	/** Puts a design on a text: everything about its look goes back to the start first, place and size on screen stay. */
	public static void apply(Design d, TypeStyle style, Anim a) {
		for (Param p : PARAMS) {
			if (!List.of("Number", "Movement", "Spoken word").contains(p.group())) {
				a.clear(p.id());
			}
		}
		style.font = d.font();
		d.values().forEach((k, v) -> a.base.put(k, v));
	}

	// ---- values in the text ----

	/** Placeholders the user can put in, with what they do. */
	public static final Map<String, String> VALUES = new LinkedHashMap<>();

	static {
		VALUES.put("{stopwatch}", "Counts up: 0:03.25");
		VALUES.put("{timer}", "Counts down from \"Timer from\"");
		VALUES.put("{seconds}", "Whole seconds since the text came");
		VALUES.put("{countdown}", "Whole seconds left of the timer: 3, 2, 1");
		VALUES.put("{value}", "The Value below - give it keyframes to count");
		VALUES.put("{percent}", "How far the text's time is: 0% to 100%");
		VALUES.put("{project}", "The time in the video");
		VALUES.put("{frame}", "The frame number");
		VALUES.put("{random:1:100}", "A rolling number");
		VALUES.put("{count:0:100}", "Counts from one number to another");
		VALUES.put("{date}", "Today's date");
		VALUES.put("{clock}", "The time now");
	}

	/** The text to draw at {@code t} seconds of an item {@code length} long. */
	public String shown(Anim a, double t, double length, double project) {
		String s = text == null ? "" : text;
		if (s.indexOf('{') >= 0) {
			StringBuilder out = new StringBuilder();
			int at = 0;
			while (at < s.length()) {
				int open = s.indexOf('{', at);
				int close = open < 0 ? -1 : s.indexOf('}', open);
				if (close < 0) {
					out.append(s, at, s.length());
					break;
				}
				out.append(s, at, open);
				String v = value(s.substring(open + 1, close), a, t, length, project);
				out.append(v == null ? s.substring(open, close + 1) : v);
				at = close + 1;
			}
			s = out.toString();
		}
		return upper ? s.toUpperCase(java.util.Locale.ROOT) : s;
	}

	public boolean changing() {
		return text != null && text.indexOf('{') >= 0;
	}

	private static String value(String token, Anim a, double t, double length, double project) {
		String[] p = token.split(":");
		double clock = t * a.get(param("clock_speed"), t);
		double left = Math.max(0, a.get(param("timer"), t) - clock);
		int decimals = (int) a.get(param("decimals"), t);
		try {
			return switch (p[0]) {
				case "stopwatch" -> watch(clock, true);
				case "timer" -> watch(left, left < 60);
				case "time" -> watch(clock, false);
				case "seconds" -> String.valueOf((long) Math.floor(clock + 1e-6));
				case "countdown" -> String.valueOf((long) Math.ceil(left - 1e-6));
				case "value" -> number(a.get(param("value"), t), decimals);
				case "percent" -> Math.round(100 * Math.min(1, t / Math.max(1e-6, length))) + "%";
				case "project" -> watch(project, false);
				case "frame" -> String.valueOf(Math.round(project * 60));
				case "count" -> number(Double.parseDouble(p[1]) + (Double.parseDouble(p[2]) - Double.parseDouble(p[1])) * Math.min(1, t / Math.max(1e-6, length)), decimals);
				case "random" -> {
					long lo = Long.parseLong(p[1]);
					long hi = Long.parseLong(p[2]);
					yield String.valueOf(lo + (long) (new java.util.Random((long) (t * 15) * 7919 + 13).nextDouble() * (hi - lo + 1)));
				}
				case "date" -> java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"));
				case "clock" -> java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
				default -> null;
			};
		} catch (RuntimeException e) {
			return null; // half-typed: show it as it is
		}
	}

	static String number(double v, int decimals) {
		return String.format(java.util.Locale.ROOT, "%,." + Math.max(0, Math.min(4, decimals)) + "f", v);
	}

	public static String watch(double seconds, boolean hundredths) {
		long c = (long) Math.floor(Math.max(0, seconds) * 100 + 1e-6);
		long s = c / 100;
		String out = s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
		return hundredths ? out + String.format(".%02d", c % 100) : out;
	}

	/** The endless movement of one letter. */
	public static void loop(String loop, Items.Pose p, int n, int count, double t, double power, double speed) {
		double w = t * speed;
		switch (loop) {
			case "Wave" -> p.dy += Math.sin(w * 5 - n * 0.55) * 0.14 * power;
			case "Float" -> {
				p.dy += Math.sin(w * 1.8) * 0.1 * power;
				p.rot += Math.sin(w * 1.1) * 1.5 * power;
			}
			case "Shake" -> {
				long f = (long) (w * 30);
				p.dx += noise(f, 1) * 0.05 * power;
				p.dy += noise(f, 2) * 0.05 * power;
				p.rot += noise(f, 3) * 1.5 * power;
			}
			case "Jitter" -> {
				long f = (long) (w * 12);
				p.dx += noise(f, n * 3 + 1) * 0.05 * power;
				p.dy += noise(f, n * 3 + 2) * 0.06 * power;
				p.rot += noise(f, n * 3 + 3) * 7 * power;
			}
			case "Pulse" -> p.scale *= 1 + (0.5 + 0.5 * Math.sin(w * 6)) * 0.08 * power;
			case "Swing" -> p.rot += Math.sin(w * 3) * 6 * power;
			case "Rainbow" -> p.hue = ((w * 0.4 - n * 0.05) % 1 + 1) % 1;
			case "Flicker" -> p.alpha *= noise((long) (w * 24), 5) > 0.55 ? 1 - 0.75 * Math.min(1, power) : 1;
			case "Heartbeat" -> {
				double b = w * 1.2 % 1;
				p.scale *= 1 + (Math.exp(-b * 14) + 0.7 * Math.exp(-Math.abs(b - 0.22) * 18)) * 0.12 * power;
			}
			default -> {
			}
		}
	}

	private static double noise(long a, int b) {
		long h = a * 0x9E3779B97F4A7C15L + b * 0xC2B2AE3D27D4EB4FL;
		h ^= h >>> 29;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 32;
		return (h & 0xFFFFFF) / (double) 0xFFFFFF * 2 - 1;
	}
}
