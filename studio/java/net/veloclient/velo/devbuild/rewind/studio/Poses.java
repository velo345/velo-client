package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Poses for every body in the game. A value is called {@code <part>.<axis>}: the part's path in the entity's model
 * ("head", "right_arm", "body/tail") and rx, ry, rz (degrees from its resting place), px, py, pz (pixels), s (size) or
 * bend (elbows and knees of players). Parts without a value keep moving as the game moves them.
 */
public final class Poses {

	public static final String[] AXES = {"rx", "ry", "rz", "px", "py", "pz", "s", "bend"};

	/** The kinds of bodies presets are made for. */
	public enum Body { PLAYER, VILLAGER, ANIMAL, OTHER }

	public record Preset(String name, String group, Body body, Map<String, Double> values) {
	}

	/** A movement: poses over time, over and over if {@link #loop}. */
	public record Motion(String name, String group, Body body, double seconds, boolean loop, Anim anim) {
	}

	private static final List<Preset> PRESETS = new ArrayList<>();
	private static final List<Motion> MOTIONS = new ArrayList<>();

	private Poses() {
	}

	public static Param param(String id) {
		int dot = id.lastIndexOf('.');
		String axis = id.substring(dot + 1);
		String part = label(id.substring(0, Math.max(0, dot)));
		return switch (axis) {
			case "rx" -> Param.angle(id, "Up / down", part, 0);
			case "ry" -> Param.angle(id, "Turn", part, 0);
			case "rz" -> Param.angle(id, "Side", part, 0);
			case "px" -> Param.num(id, "Move side", part, -48, 48, 0.1, 0, "");
			case "py" -> Param.num(id, "Move down", part, -48, 48, 0.1, 0, "");
			case "pz" -> Param.num(id, "Move back", part, -48, 48, 0.1, 0, "");
			case "bend" -> Param.num(id, part.endsWith("leg") ? "Knee" : "Elbow", part, -10, 150, 1, 0, "°");
			default -> Param.num(id, "Size", part, 0, 6, 0.01, 1, "x");
		};
	}

	/** "right_front_leg" as "Right front leg". */
	public static String label(String part) {
		String s = part.substring(part.lastIndexOf('/') + 1).replace('_', ' ');
		return s.isEmpty() ? "Body" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	public static Body body(Collection<String> parts) {
		if (parts.contains("right_arm") && parts.contains("right_leg")) {
			return Body.PLAYER;
		}
		if (parts.contains("arms") && parts.contains("right_leg")) {
			return Body.VILLAGER;
		}
		return parts.contains("right_front_leg") ? Body.ANIMAL : Body.OTHER;
	}

	/** The part of this model a preset's part means: names differ a little between mobs, and some models nest. */
	public static String find(String part, Collection<String> parts) {
		if (parts.contains(part)) {
			return part;
		}
		for (String p : parts) {
			if (p.endsWith("/" + part)) {
				return p;
			}
		}
		return switch (part) {
			case "right_arm", "left_arm" -> parts.contains("arms") ? "arms" : null;
			case "tail" -> parts.stream().filter(p -> p.contains("tail")).findFirst().orElse(null);
			default -> null;
		};
	}

	/** A preset's values for a model with these parts. */
	public static Map<String, Double> fit(Map<String, Double> values, Set<String> parts) {
		Map<String, Double> out = new TreeMap<>();
		values.forEach((id, v) -> {
			int dot = id.lastIndexOf('.');
			String p = find(id.substring(0, dot), parts);
			if (p != null && !(p.equals("arms") && (id.startsWith("left") || !id.endsWith(".rx")))) {
				// joined arms sit in front of the chest: a full raise would end inside the head
				out.put(p + id.substring(dot), p.equals("arms") && !id.startsWith("arms.") ? v * 0.33 : v);
			}
		});
		return out;
	}

	public static List<Preset> presets(Body body) {
		return PRESETS.stream().filter(p -> p.body() == body || body == Body.VILLAGER && p.body() == Body.PLAYER).toList();
	}

	public static List<Motion> motions(Body body) {
		return MOTIONS.stream().filter(p -> p.body() == body || body == Body.VILLAGER && p.body() == Body.PLAYER || p.body() == Body.OTHER).toList();
	}

	private static Map<String, Double> values(Object... kv) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
		}
		return m;
	}

	private static void pose(String group, String name, Body body, Object... kv) {
		// short names keep the table readable: h head, b body, ra/la arms, rl/ll legs; animals: fr/fl/hr/hl
		Map<String, Double> m = new LinkedHashMap<>();
		values(kv).forEach((k, v) -> m.put(full(k), v));
		PRESETS.add(new Preset(name, group, body, m));
	}

	private static String full(String k) {
		int dot = k.indexOf('.');
		String p = switch (k.substring(0, dot)) {
			case "h" -> "head";
			case "b" -> "body";
			case "ra" -> "right_arm";
			case "la" -> "left_arm";
			case "rl" -> "right_leg";
			case "ll" -> "left_leg";
			case "fr" -> "right_front_leg";
			case "fl" -> "left_front_leg";
			case "hr" -> "right_hind_leg";
			case "hl" -> "left_hind_leg";
			default -> k.substring(0, dot);
		};
		String a = k.substring(dot + 1);
		return p + "." + switch (a) {
			case "x" -> "rx";
			case "y" -> "ry";
			case "z" -> "rz";
			default -> a;
		};
	}

	private static void motion(String group, String name, Body body, double seconds, boolean loop, Object... rows) {
		// rows: id, then time, value, time, value ... as one double[]
		Anim a = new Anim();
		for (int i = 0; i < rows.length; i += 2) {
			double[] tv = (double[]) rows[i + 1];
			for (int k = 0; k < tv.length; k += 2) {
				a.key(full((String) rows[i]), tv[k] * seconds, tv[k + 1], "Smooth");
			}
		}
		MOTIONS.add(new Motion(name, group, body, seconds, loop, a));
	}

	private static double[] k(double... tv) {
		return tv;
	}

	static {
		Body p = Body.PLAYER;
		pose("Stand", "Rest", p, "h.x", 0, "h.y", 0, "h.z", 0, "b.x", 0, "b.y", 0, "b.z", 0, "ra.x", 0, "ra.y", 0, "ra.z", 3, "la.x", 0, "la.y", 0, "la.z", -3, "rl.x", 0, "rl.y", 0, "rl.z", 0, "ll.x", 0, "ll.y", 0, "ll.z", 0);
		pose("Stand", "Relaxed", p, "h.x", 4, "h.y", -12, "ra.x", 6, "ra.z", 6, "ra.bend", 18, "la.x", -8, "la.z", -6, "la.bend", 26, "rl.x", -6, "rl.z", 4, "ll.x", 6, "ll.z", -4, "ll.bend", 8);
		pose("Stand", "Hands on hips", p, "h.x", -4, "ra.x", 18, "ra.y", 10, "ra.z", 38, "ra.bend", 82, "la.x", 18, "la.y", -10, "la.z", -38, "la.bend", 82, "rl.z", 7, "ll.z", -7);
		pose("Stand", "Arms crossed", p, "h.x", 4, "ra.x", -48, "ra.y", -38, "ra.z", 0, "ra.bend", 68, "la.x", -42, "la.y", 38, "la.z", 0, "la.bend", 68, "rl.z", 5, "ll.z", -5);
		pose("Stand", "Hero", p, "h.x", -12, "h.y", 18, "ra.x", 14, "ra.z", 24, "la.x", 14, "la.z", -24, "rl.z", 12, "ll.z", -12);
		pose("Stand", "Lean back", p, "h.x", 14, "b.x", -10, "ra.x", 26, "ra.z", 10, "la.x", 26, "la.z", -10, "rl.x", -14, "ll.x", -6);
		pose("Talk", "Explain", p, "h.y", -8, "ra.x", -58, "ra.y", 22, "ra.z", 12, "ra.bend", 46, "la.x", -34, "la.y", -18, "la.z", -10, "la.bend", 52);
		pose("Talk", "Shrug", p, "h.z", 10, "h.x", -4, "ra.x", -32, "ra.y", 48, "ra.z", 28, "ra.bend", 78, "la.x", -32, "la.y", -48, "la.z", -28, "la.bend", 78);
		pose("Talk", "Point ahead", p, "h.x", 0, "ra.x", -90, "ra.y", -4, "ra.z", 0, "la.x", 8, "la.z", -8);
		pose("Talk", "Point at camera", p, "h.y", 0, "ra.x", -92, "ra.y", -14, "la.x", 20, "la.z", -32, "la.bend", 80);
		pose("Talk", "Point up", p, "h.x", -28, "ra.x", -168, "ra.z", 6, "la.z", -8);
		pose("Talk", "Think", p, "h.x", 10, "h.y", 14, "h.z", 6, "ra.x", -64, "ra.y", -28, "ra.bend", 104, "la.x", -40, "la.y", 40, "la.bend", 72);
		pose("Talk", "Facepalm", p, "h.x", 28, "ra.x", -112, "ra.y", -32, "ra.bend", 66, "la.x", 6, "la.z", -6);
		pose("Talk", "Whisper", p, "h.z", -12, "h.y", 24, "ra.x", -108, "ra.y", -8, "ra.bend", 74, "la.x", 4, "la.z", -6);
		pose("Happy", "Cheer", p, "h.x", -20, "ra.x", -168, "ra.z", 24, "la.x", -168, "la.z", -24, "rl.z", 9, "ll.z", -9);
		pose("Happy", "Victory", p, "h.x", -14, "ra.x", -160, "ra.z", 38, "ra.bend", 20, "la.x", 18, "la.z", -36, "la.bend", 80, "rl.x", -10, "ll.x", 12);
		pose("Happy", "Wave", p, "h.z", 6, "ra.x", -158, "ra.z", 22, "ra.bend", 22, "la.z", -7);
		pose("Happy", "Jump", p, "h.x", -16, "ra.x", -150, "ra.z", 30, "la.x", -150, "la.z", -30, "rl.x", -34, "rl.bend", 70, "ll.x", 20, "ll.bend", 58);
		pose("Happy", "Dab", p, "h.x", 28, "h.y", 38, "ra.x", -88, "ra.y", -44, "ra.bend", 62, "la.x", -98, "la.y", -62, "la.z", -18);
		pose("Happy", "T-pose", p, "h.x", 0, "ra.x", 0, "ra.z", 90, "la.x", 0, "la.z", -90, "rl.x", 0, "ll.x", 0);
		pose("Sad", "Sad", p, "h.x", 38, "ra.x", -6, "ra.z", 2, "la.x", -6, "la.z", -2, "b.x", 8);
		pose("Sad", "Scared", p, "h.x", -10, "ra.x", -118, "ra.y", -18, "ra.bend", 88, "la.x", -118, "la.y", 18, "la.bend", 88, "rl.x", 10, "ll.x", -16, "ll.bend", 24);
		pose("Sad", "Cry", p, "h.x", 30, "ra.x", -124, "ra.y", -26, "ra.bend", 84, "la.x", -124, "la.y", 26, "la.bend", 84);
		pose("Sad", "Surrender", p, "h.x", -4, "ra.x", -172, "ra.z", 16, "la.x", -172, "la.z", -16);
		pose("Action", "Run", p, "h.x", -4, "b.x", 8, "ra.x", 58, "ra.bend", 84, "la.x", -62, "la.bend", 84, "rl.x", -62, "rl.bend", 48, "ll.x", 44, "ll.bend", 62);
		pose("Action", "Walk", p, "ra.x", 26, "ra.bend", 14, "la.x", -28, "la.bend", 20, "rl.x", -28, "rl.bend", 6, "ll.x", 26, "ll.bend", 22);
		pose("Action", "Fighting stance", p, "h.x", 4, "b.y", 14, "ra.x", -58, "ra.y", -20, "ra.bend", 88, "la.x", -78, "la.y", 12, "la.bend", 62, "rl.x", 20, "rl.bend", 18, "ll.x", -20, "ll.bend", 20);
		pose("Action", "Punch", p, "b.y", -18, "ra.x", -92, "ra.y", -8, "la.x", -48, "la.y", 22, "la.bend", 98, "rl.x", 26, "rl.bend", 12, "ll.x", -28, "ll.bend", 28);
		pose("Action", "Kick", p, "h.x", 6, "b.x", -8, "ra.x", 32, "ra.z", 26, "la.x", -46, "la.z", -20, "la.bend", 50, "rl.x", -88, "ll.x", 6);
		pose("Action", "Sword up", p, "h.x", -8, "ra.x", -150, "ra.y", 8, "ra.bend", 32, "la.x", -28, "la.z", -18, "la.bend", 40, "rl.x", 18, "ll.x", -18);
		pose("Action", "Bow", p, "h.y", 0, "b.y", 18, "ra.x", -90, "ra.y", -12, "ra.bend", 96, "la.x", -90, "la.y", 22);
		pose("Action", "Superhero landing", p, "h.x", -26, "b.x", 26, "ra.x", 52, "ra.z", 46, "la.x", -42, "la.z", -6, "rl.x", 34, "rl.bend", 104, "ll.x", -84, "ll.bend", 92);
		pose("Action", "Fly", p, "h.x", -52, "ra.x", -176, "ra.z", 4, "la.x", 8, "la.z", -8, "rl.x", 6, "ll.x", 10);
		pose("Action", "Fall", p, "h.x", -18, "ra.x", -146, "ra.z", 56, "ra.bend", 30, "la.x", -138, "la.z", -58, "la.bend", 34, "rl.x", -32, "rl.bend", 46, "ll.x", 24, "ll.bend", 40);
		pose("Down", "Sit", p, "ra.x", -14, "ra.z", 6, "la.x", -14, "la.z", -6, "rl.x", -86, "rl.y", 12, "ll.x", -86, "ll.y", -12, "rl.bend", 4, "ll.bend", 4);
		pose("Down", "Sit on a chair", p, "ra.x", -36, "ra.bend", 28, "la.x", -36, "la.bend", 28, "rl.x", -88, "rl.y", 6, "rl.bend", 88, "ll.x", -88, "ll.y", -6, "ll.bend", 88);
		pose("Down", "Kneel", p, "h.x", 12, "ra.x", -24, "ra.bend", 32, "la.x", -10, "rl.x", 4, "rl.bend", 92, "ll.x", -84, "ll.bend", 86);
		pose("Down", "Crawl", p, "h.x", -58, "ra.x", -168, "la.x", -128, "la.bend", 34, "rl.x", 14, "rl.bend", 30, "ll.x", -12);
		pose("Down", "Asleep", p, "h.x", 4, "h.y", 26, "ra.x", 0, "ra.z", 12, "la.x", -24, "la.y", 34, "la.bend", 60, "rl.z", 4, "ll.z", -4);

		Body a = Body.ANIMAL;
		pose("Stand", "Rest", a, "h.x", 0, "h.y", 0, "h.z", 0, "fr.x", 0, "fl.x", 0, "hr.x", 0, "hl.x", 0);
		pose("Stand", "Proud", a, "h.x", -22, "fr.x", -6, "fl.x", 6);
		pose("Stand", "Curious", a, "h.x", -6, "h.y", 14, "h.z", 24, "fr.x", -24);
		pose("Stand", "Look up", a, "h.x", -46);
		pose("Stand", "Look at camera", a, "h.y", 0, "h.x", 0);
		pose("Action", "Gallop", a, "h.x", -8, "fr.x", -58, "fl.x", -42, "hr.x", 52, "hl.x", 38);
		pose("Action", "Gather", a, "h.x", 8, "fr.x", 42, "fl.x", 30, "hr.x", -46, "hl.x", -34);
		pose("Action", "Walk", a, "fr.x", -26, "fl.x", 26, "hr.x", 26, "hl.x", -26);
		pose("Action", "Paw up", a, "h.x", -10, "fr.x", -74);
		pose("Down", "Eat", a, "h.x", 62, "fr.x", -8, "fl.x", 8);
		pose("Down", "Sad", a, "h.x", 44, "h.z", 6);
		pose("Down", "Lie down", a, "h.x", 12, "fr.x", -88, "fl.x", -88, "hr.x", -84, "hl.x", -84);

		motion("Gesture", "Wave", p, 0.9, true, "ra.x", k(0, -158, 1, -158), "ra.z", k(0, 10, 0.5, 40, 1, 10), "ra.bend", k(0, 14, 0.5, 34, 1, 14));
		motion("Gesture", "Nod", p, 0.7, true, "h.x", k(0, 0, 0.4, 24, 1, 0));
		motion("Gesture", "Shake head", p, 0.8, true, "h.y", k(0, -24, 0.5, 24, 1, -24));
		motion("Gesture", "Talk with hands", p, 1.6, true, "ra.x", k(0, -38, 0.3, -66, 0.6, -44, 1, -38), "ra.bend", k(0, 58, 0.3, 34, 0.6, 64, 1, 58),
				"la.x", k(0, -44, 0.4, -30, 0.75, -62, 1, -44), "la.bend", k(0, 50, 0.4, 68, 0.75, 36, 1, 50), "h.z", k(0, -3, 0.5, 4, 1, -3), "h.x", k(0, 0, 0.3, 5, 0.6, -2, 1, 0));
		motion("Gesture", "Clap", p, 0.45, true, "ra.x", k(0, -78, 1, -78), "la.x", k(0, -78, 1, -78), "ra.y", k(0, 8, 0.5, -32, 1, 8), "la.y", k(0, -8, 0.5, 32, 1, -8),
				"ra.bend", k(0, 34, 1, 34), "la.bend", k(0, 34, 1, 34));
		motion("Gesture", "Laugh", p, 0.36, true, "h.x", k(0, -16, 0.5, -8, 1, -16), "b.x", k(0, -4, 0.5, 2, 1, -4), "ra.x", k(0, -30, 0.5, -26, 1, -30), "la.x", k(0, -30, 0.5, -26, 1, -30),
				"ra.y", k(0, -34, 1, -34), "la.y", k(0, 34, 1, 34), "ra.bend", k(0, 74, 1, 74), "la.bend", k(0, 74, 1, 74));
		motion("Move", "Walk", p, 1.0, true, "ra.x", k(0, 28, 0.5, -28, 1, 28), "la.x", k(0, -28, 0.5, 28, 1, -28), "rl.x", k(0, -30, 0.5, 30, 1, -30), "ll.x", k(0, 30, 0.5, -30, 1, 30),
				"rl.bend", k(0, 4, 0.5, 14, 0.75, 46, 1, 4), "ll.bend", k(0, 14, 0.25, 46, 0.5, 4, 1, 14), "ra.bend", k(0, 12, 0.5, 26, 1, 12), "la.bend", k(0, 26, 0.5, 12, 1, 26));
		motion("Move", "Run", p, 0.56, true, "ra.x", k(0, 58, 0.5, -58, 1, 58), "la.x", k(0, -58, 0.5, 58, 1, -58), "rl.x", k(0, -58, 0.5, 48, 1, -58), "ll.x", k(0, 48, 0.5, -58, 1, 48),
				"rl.bend", k(0, 34, 0.5, 30, 0.75, 96, 1, 34), "ll.bend", k(0, 30, 0.25, 96, 0.5, 34, 1, 30), "ra.bend", k(0, 84, 1, 84), "la.bend", k(0, 84, 1, 84), "b.x", k(0, 9, 1, 9));
		motion("Move", "Sneak walk", p, 1.4, true, "ra.x", k(0, -46, 0.5, -60, 1, -46), "la.x", k(0, -60, 0.5, -46, 1, -60), "ra.bend", k(0, 70, 1, 70), "la.bend", k(0, 70, 1, 70),
				"rl.x", k(0, -46, 0.5, 10, 1, -46), "ll.x", k(0, 10, 0.5, -46, 1, 10), "rl.bend", k(0, 40, 0.5, 34, 0.75, 80, 1, 40), "ll.bend", k(0, 34, 0.25, 80, 0.5, 40, 1, 34), "h.x", k(0, 8, 1, 8));
		motion("Dance", "Groove", p, 1.0, true, "h.z", k(0, -9, 0.5, 9, 1, -9), "ra.x", k(0, -46, 0.5, -84, 1, -46), "la.x", k(0, -84, 0.5, -46, 1, -84), "ra.bend", k(0, 88, 1, 88), "la.bend", k(0, 88, 1, 88),
				"rl.x", k(0, -12, 0.5, 6, 1, -12), "ll.x", k(0, 6, 0.5, -12, 1, 6), "rl.bend", k(0, 26, 0.5, 4, 1, 26), "ll.bend", k(0, 4, 0.5, 26, 1, 4), "b.z", k(0, -4, 0.5, 4, 1, -4));
		motion("Dance", "Disco", p, 0.9, true, "ra.x", k(0, -164, 0.5, -22, 1, -164), "ra.z", k(0, 32, 0.5, -8, 1, 32), "la.x", k(0, 18, 1, 18), "la.z", k(0, -36, 1, -36), "la.bend", k(0, 80, 1, 80),
				"rl.z", k(0, 12, 0.5, 4, 1, 12), "h.y", k(0, -20, 0.5, 14, 1, -20));
		motion("Dance", "Jumping jacks", p, 0.8, true, "ra.z", k(0, 6, 0.5, 158, 1, 6), "la.z", k(0, -6, 0.5, -158, 1, -6), "rl.z", k(0, 2, 0.5, 24, 1, 2), "ll.z", k(0, -2, 0.5, -24, 1, -2));
		motion("Dance", "Zombie", p, 1.6, true, "ra.x", k(0, -92, 0.5, -84, 1, -92), "la.x", k(0, -84, 0.5, -92, 1, -84), "h.z", k(0, 12, 0.5, 20, 1, 12), "rl.x", k(0, -16, 0.5, 16, 1, -16), "ll.x", k(0, 16, 0.5, -16, 1, 16));
		motion("Rest", "Breathe", p, 3.2, true, "ra.z", k(0, 4, 0.5, 8, 1, 4), "la.z", k(0, -4, 0.5, -8, 1, -4), "h.x", k(0, 1, 0.5, -2, 1, 1));
		motion("Rest", "Look around", p, 4, true, "h.y", k(0, 0, 0.2, -42, 0.4, -38, 0.65, 40, 0.85, 36, 1, 0), "h.x", k(0, 0, 0.3, -6, 0.7, 6, 1, 0));

		motion("Move", "Trot", a, 0.8, true, "fr.x", k(0, -34, 0.5, 34, 1, -34), "fl.x", k(0, 34, 0.5, -34, 1, 34), "hr.x", k(0, 34, 0.5, -34, 1, 34), "hl.x", k(0, -34, 0.5, 34, 1, -34), "h.x", k(0, -2, 0.25, 4, 0.5, -2, 0.75, 4, 1, -2));
		motion("Move", "Gallop", a, 0.5, true, "fr.x", k(0, -58, 0.5, 44, 1, -58), "fl.x", k(0, -44, 0.55, 50, 1, -44), "hr.x", k(0, 52, 0.5, -44, 1, 52), "hl.x", k(0, 38, 0.55, -50, 1, 38), "h.x", k(0, -12, 0.5, 8, 1, -12));
		motion("Gesture", "Nod", a, 0.7, true, "h.x", k(0, 0, 0.4, 26, 1, 0));
		motion("Gesture", "Head tilt", a, 2.4, true, "h.z", k(0, 0, 0.15, 26, 0.45, 26, 0.6, -20, 0.85, -20, 1, 0));
		motion("Rest", "Graze", a, 3, true, "h.x", k(0, 58, 0.3, 66, 0.6, 58, 1, 58), "h.y", k(0, -6, 0.5, 6, 1, -6));
	}

	// ---- limits: limbs stay out of each other ----

	/** Rotation of a part as the game does it: around x, then y, then z. {@code v} = a point in the part. */
	static double[] turn(double rx, double ry, double rz, double x, double y, double z) {
		double c = Math.cos(rx);
		double s = Math.sin(rx);
		double y1 = y * c - z * s;
		double z1 = y * s + z * c;
		c = Math.cos(ry);
		s = Math.sin(ry);
		double x2 = x * c + z1 * s;
		double z2 = -x * s + z1 * c;
		c = Math.cos(rz);
		s = Math.sin(rz);
		return new double[] {x2 * c - y1 * s, x2 * s + y1 * c, z2};
	}

	/** Distance from a point to a box (0 inside). */
	private static double toBox(double[] p, double x0, double y0, double z0, double x1, double y1, double z1) {
		double dx = Math.max(0, Math.max(x0 - p[0], p[0] - x1));
		double dy = Math.max(0, Math.max(y0 - p[1], p[1] - y1));
		double dz = Math.max(0, Math.max(z0 - p[2], p[2] - z1));
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/**
	 * Turn and side angle (degrees) at which an arm no longer goes through the chest or the head: the smallest change that
	 * does it. {@code side} -1 = right arm, 1 = left arm. The part by the shoulder touches the chest in every pose and does
	 * not count.
	 */
	public static double[] clearArm(int side, double rx, double ry, double rz, double bend) {
		if (!armHits(side, rx, ry, rz, bend)) {
			return new double[] {ry, rz};
		}
		for (int step = 1; step <= 45; step++) {
			double k = step * 2;
			for (int way = 0; way <= 4; way++) {
				double y = ry + side * k * (1 - way / 4.0) * -1;
				double z = rz - side * k * way / 4.0;
				if (!armHits(side, rx, y, z, bend)) {
					return new double[] {y, z};
				}
			}
		}
		return new double[] {ry, rz};
	}

	private static boolean armHits(int side, double rx, double ry, double rz, double bend) {
		double a = Math.toRadians(rx);
		double b = Math.toRadians(ry);
		double c = Math.toRadians(rz);
		double e = -Math.toRadians(bend);
		for (int i = 0; i <= 6; i++) {
			// along the middle of the arm: 10 pixels down from the shoulder, folded at the elbow (4 down)
			double d = 3 + i * 7 / 6.0;
			double y = d;
			double z = 0;
			if (d > 4 && bend != 0) {
				y = 4 + (d - 4) * Math.cos(e);
				z = (d - 4) * Math.sin(e);
			}
			double[] p = turn(a, b, c, side * 1.0, y, z);
			p[0] += side * 5;
			p[1] += 2;
			// chest 8 x 12 x 4, head 8 x 8 x 8; an arm is 4 thick, a little touching is what a folded arm looks like
			if (toBox(p, -4, 0, -2, 4, 12, 2) < 1.3 || toBox(p, -4, -8, -4, 4, 0, 4) < 1.1) {
				return true;
			}
		}
		return false;
	}

	/** The side angles at which the two legs no longer cross: {right, left}, degrees. */
	public static double[] clearLegs(double rx, double ry, double rz, double lx, double ly, double lz) {
		double r = rz;
		double l = lz;
		for (int step = 0; step <= 40; step++) {
			boolean hit = false;
			for (int i = 2; i <= 6 && !hit; i++) {
				double[] a = turn(Math.toRadians(rx), Math.toRadians(ry), Math.toRadians(r), 0, i * 2, 0);
				a[0] -= 1.9;
				for (int k = 2; k <= 6; k++) {
					double[] b = turn(Math.toRadians(lx), Math.toRadians(ly), Math.toRadians(l), 0, k * 2, 0);
					b[0] += 1.9;
					double dx = b[0] - a[0];
					// side by side is their normal place; only deeper than that is through each other
					if (Math.abs(b[1] - a[1]) < 2 && Math.abs(b[2] - a[2]) < 3.6 && dx < 3.4) {
						hit = true;
						break;
					}
				}
			}
			if (!hit) {
				break;
			}
			r += 1;
			l -= 1;
		}
		return new double[] {r, l};
	}

	/** How far joints of people go; other bodies turn freely. */
	public static double limit(Body body, String id, double v) {
		if (body != Body.PLAYER && body != Body.VILLAGER) {
			return v;
		}
		return switch (id) {
			case "head.rx" -> clamp(v, -90, 90);
			case "head.ry" -> clamp(v, -110, 110);
			case "head.rz" -> clamp(v, -60, 60);
			case "right_leg.rx", "left_leg.rx" -> clamp(v, -130, 90);
			case "right_leg.ry", "left_leg.ry" -> clamp(v, -75, 75);
			case "right_leg.rz" -> clamp(v, -25, 100);
			case "left_leg.rz" -> clamp(v, -100, 25);
			default -> id.endsWith(".bend") ? clamp(v, -5, 150) : v;
		};
	}

	private static double clamp(double v, double lo, double hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
