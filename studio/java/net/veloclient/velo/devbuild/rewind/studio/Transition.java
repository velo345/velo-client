package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A transition is nothing but animated values over 0..1: where the outgoing (a_) and incoming (b_) pictures are, a wipe
 * shape between them and a few effects. The built-in ones are written with the same values the user gets in the
 * transition maker, so each of them can be opened, changed and saved as an own one.
 */
public final class Transition {

	public static final List<String> WIPES = List.of("Fade", "Line", "Circle", "Clock", "Blinds", "Checker", "Dissolve", "Diamond", "Blocks", "Star", "Heart", "Ink",
			"Near to far", "Far to near", "Rising", "Falling", "Shockwave", "World blocks", "Block rings", "Corruption", "Tops first", "Columns", "Spiral",
			"World sweep", "Layer by layer");
	/** From this one on the shape follows the blocks of the recording, not the screen. */
	public static final int WORLD = WIPES.indexOf("Near to far");

	/** How the two pictures stand in space; anything but the first is driven by "turn" instead of "mix". */
	public static final List<String> SPACES = List.of("Flat", "Cube", "Room", "Flip", "Doors", "Door", "Strips", "Tiles", "Cubes", "Shatter", "Cards", "Page",
			"Tunnel", "Globe", "Fold");

	/** The moves of the camera in the world, by side: a_ and b_ in front. */
	public static final List<String> CAMERA = List.of("yaw", "pitch", "roll", "fwd", "up", "side", "orbit", "fov");

	public static final List<Param> PARAMS = params();

	public String name = "Fade";
	public String group = "Mine";
	public Anim anim = new Anim();
	/** How long it looks best; 0 = no idea. */
	public double seconds;

	public Transition copy() {
		Transition t = new Transition();
		t.name = name;
		t.group = group;
		t.anim = anim.copy();
		t.seconds = seconds;
		return t;
	}

	/** All values at progress p, in the order of PARAMS. */
	public double[] sample(double p) {
		double[] v = new double[PARAMS.size()];
		for (int i = 0; i < v.length; i++) {
			v[i] = anim.get(PARAMS.get(i), p);
		}
		return v;
	}

	private static final Map<String, Integer> INDEX = indexes();

	private static Map<String, Integer> indexes() {
		Map<String, Integer> m = new java.util.HashMap<>();
		for (int i = 0; i < PARAMS.size(); i++) {
			m.put(PARAMS.get(i).id(), i);
		}
		return m;
	}

	/** Where a value is in {@link #sample}. */
	public static int index(String id) {
		return INDEX.get(id);
	}

	private boolean uses(String id) {
		return anim.has(id) && (anim.animated(id) || anim.get(PARAMS.get(index(id)), 0) != PARAMS.get(index(id)).def());
	}

	/** Whether it needs to know how far away everything in the picture is. */
	public boolean deep() {
		return anim.get(PARAMS.get(0), 0) >= WORLD || uses("grid") || uses("a_fog") || uses("b_fog") || uses("a_burst") || uses("b_burst");
	}

	/** The camera's moves of one side, in the order of {@link #CAMERA}; null when it stays where it is. */
	public static double[] camera(double[] v, boolean incoming) {
		int at = index(incoming ? "b_yaw" : "a_yaw");
		double[] c = java.util.Arrays.copyOfRange(v, at, at + CAMERA.size());
		for (double d : c) {
			if (Math.abs(d) > 1e-4) {
				return c;
			}
		}
		return null;
	}

	/** For a side without a camera to move (a video, a picture, a kept frame): about the same as a move of the picture. */
	public static void flat(double[] v, boolean incoming) {
		double[] c = camera(v, incoming);
		if (c == null) {
			return;
		}
		int at = index(incoming ? "b_x" : "a_x");
		v[at] -= c[0] / 95 + c[5] / 14 + c[6] / 95;
		v[at + 1] += -c[1] / 62 + c[4] / 14;
		v[at + 3] -= c[2];
		double fov = Math.toRadians(Math.max(8, Math.min(150, 70 + c[7])) / 2);
		v[at + 2] = Math.max(0.05, Math.min(12, v[at + 2] * Math.exp(Math.max(-3, Math.min(3, c[3] / 12))) * Math.tan(Math.toRadians(35)) / Math.tan(fov)));
	}

	private static List<Param> params() {
		List<Param> l = new ArrayList<>();
		l.add(Param.choice("wipe", "Shape", "Mix", 0, WIPES));
		l.add(Param.pct("mix", "Progress", "Mix", 0));
		l.add(Param.pct("soft", "Soft edge", "Mix", 0.05));
		l.add(Param.angle("angle", "Direction", "Mix", 0));
		l.add(Param.num("count", "Pieces", "Mix", 1, 60, 1, 8, ""));
		for (String side : new String[] {"a", "b"}) {
			String g = side.equals("a") ? "Outgoing" : "Incoming";
			l.add(Param.num(side + "_x", "Move X", g, -3, 3, 0.01, 0, ""));
			l.add(Param.num(side + "_y", "Move Y", g, -3, 3, 0.01, 0, ""));
			l.add(Param.num(side + "_scale", "Zoom", g, 0.05, 12, 0.01, 1, "x"));
			l.add(Param.num(side + "_rot", "Rotate", g, -1080, 1080, 1, 0, "°"));
			l.add(Param.pct(side + "_blur", "Blur", g, 0));
			l.add(Param.num(side + "_light", "Brightness", g, 0, 6, 0.01, 1, "x"));
			l.add(Param.num(side + "_warp", "Swirl", g, -10, 10, 0.1, 0, ""));
		}
		l.add(Param.pct("split", "Color split", "Effects", 0));
		l.add(Param.pct("glitch", "Glitch", "Effects", 0));
		l.add(Param.pct("shake", "Shake", "Effects", 0));
		l.add(Param.pct("pixel", "Pixelate", "Effects", 0));
		l.add(Param.pct("flash", "Flash", "Effects", 0));
		l.add(Param.color("flash_color", "Flash color", "Effects", 0xFFFFFF));
		l.add(Param.pct("whip", "Motion streak", "Effects", 0));
		l.add(Param.toggle("mirror", "Mirror the edges", "Effects", true));
		l.add(Param.choice("space", "In space", "3D", 0, SPACES));
		l.add(Param.pct("turn", "Progress", "3D", 0));
		l.add(Param.color("back", "Behind it", "3D", 0x08090C));
		l.add(Param.choice("on", "Follows the blocks of", "World", 0, List.of("Outgoing", "Incoming")));
		l.add(Param.num("reach", "Reach", "World", 4, 256, 1, 64, "blocks"));
		l.add(Param.num("cell", "Piece size", "World", 1, 16, 1, 1, "blocks"));
		l.add(Param.pct("edge", "Glowing edge", "World", 0));
		l.add(Param.color("edge_color", "Glow color", "World", 0x4FD8FF));
		l.add(Param.pct("a_fog", "Fog outgoing", "World", 0));
		l.add(Param.pct("b_fog", "Fog incoming", "World", 0));
		l.add(Param.color("fog_color", "Fog color", "World", 0xC8D8EA));
		l.add(Param.pct("grid", "Block outlines", "World", 0));
		l.add(Param.pct("a_burst", "Burst outgoing", "World", 0));
		l.add(Param.pct("b_burst", "Burst incoming", "World", 0));
		for (String side : new String[] {"a", "b"}) {
			String g = side.equals("a") ? "Camera outgoing" : "Camera incoming";
			l.add(Param.num(side + "_yaw", "Look sideways", g, -720, 720, 1, 0, "°"));
			l.add(Param.num(side + "_pitch", "Look up / down", g, -180, 180, 1, 0, "°"));
			l.add(Param.num(side + "_roll", "Roll", g, -1080, 1080, 1, 0, "°"));
			l.add(Param.num(side + "_fwd", "Fly forward", g, -200, 200, 0.1, 0, "blocks"));
			l.add(Param.num(side + "_up", "Fly up", g, -300, 300, 0.1, 0, "blocks"));
			l.add(Param.num(side + "_side", "Fly sideways", g, -200, 200, 0.1, 0, "blocks"));
			l.add(Param.num(side + "_orbit", "Around the subject", g, -720, 720, 1, 0, "°"));
			l.add(Param.num(side + "_fov", "Field of view", g, -60, 80, 1, 0, "°"));
		}
		return List.copyOf(l);
	}

	// ------------------------------------------------------------------ built-in ones

	private static final Map<String, Transition> BUILT_IN = new LinkedHashMap<>();

	public static synchronized Map<String, Transition> builtIn() {
		if (BUILT_IN.isEmpty()) {
			create();
		}
		return BUILT_IN;
	}

	private static final class B {
		final Transition t = new Transition();

		B(String group, String name) {
			t.name = name;
			t.group = group;
		}

		B set(String id, double v) {
			t.anim.base.put(id, v);
			return this;
		}

		B wipe(String shape) {
			return set("wipe", WIPES.indexOf(shape));
		}

		/** Keys as time, value, time, value ... */
		B keys(String id, String ease, double... tv) {
			for (int i = 0; i < tv.length; i += 2) {
				t.anim.key(id, tv[i], tv[i + 1], ease);
			}
			return this;
		}

		/** Runs a 3D arrangement over the whole length. */
		B space(String kind, String ease) {
			return set("space", SPACES.indexOf(kind)).keys("turn", ease, 0, 0, 1, 1);
		}

		/** Outgoing: from rest to v in the middle; incoming: from w in the middle to rest. */
		B move(String id, double v, double w) {
			if (v != rest(id)) {
				keys("a_" + id, "Ease in", 0, rest(id), 0.5, v);
			}
			return w == rest(id) ? this : keys("b_" + id, "Ease out", 0.5, w, 1, rest(id));
		}

		private static double rest(String id) {
			return id.equals("scale") || id.equals("light") ? 1 : 0;
		}

		/** An effect that swells to v in the middle. */
		B peak(String id, double v) {
			return keys(id, "Smooth", 0, 0, 0.5, v, 1, 0);
		}

		/** A flash of this color, strongest in the middle. */
		B flash(int color, double v) {
			return set("flash_color", color).peak("flash", v);
		}

		/** A glowing front. */
		B glow(int color) {
			return set("edge", 1).set("edge_color", color);
		}

		B secs(double s) {
			t.seconds = s;
			return this;
		}

		/** The mix over the whole length. */
		B mix(String ease) {
			return keys("mix", ease, 0, 0, 1, 1);
		}

		/** A hard change in the middle, hidden by whatever the effects do there. */
		B cut() {
			return keys("mix", "Linear", 0.47, 0, 0.53, 1);
		}

		void add() {
			BUILT_IN.put(t.name, t);
		}
	}

	private static B b(String group, String name) {
		return new B(group, name);
	}

	private static void slide(String name, double x, double y) {
		b("Slide", name).set("mirror", 0).wipe("Line").set("soft", 0).mix("Ease in-out").keys("a_x", "Ease in-out", 0, 0, 1, x).keys("b_x", "Ease in-out", 0, -x, 1, 0)
				.keys("a_y", "Ease in-out", 0, 0, 1, y).keys("b_y", "Ease in-out", 0, -y, 1, 0).set("angle", Math.toDegrees(Math.atan2(y, x))).add();
	}

	private static void whip(String name, double x, double y) {
		b("Slide", name).move("x", x * 1.5, -x * 1.5).move("y", y * 1.5, -y * 1.5).peak("whip", 1).set("angle", Math.toDegrees(Math.atan2(y, x))).cut().secs(0.45).add();
	}

	private static void create() {
		b("Basic", "Fade").mix("Linear").add();
		b("Basic", "Dip to black").flash(0, 1).keys("flash", "Smooth", 0.45, 1, 0.55, 1).cut().add();
		b("Basic", "Dip to white").flash(0xFFFFFF, 1).keys("flash", "Smooth", 0.45, 1, 0.55, 1).cut().add();
		b("Basic", "Blur").keys("a_blur", "Ease in", 0, 0, 1, 1).keys("b_blur", "Ease out", 0, 1, 1, 0).mix("Smooth").add();
		b("Basic", "Dissolve").wipe("Dissolve").set("soft", 0.08).mix("Linear").add();
		b("Basic", "Soft wipe").wipe("Line").set("soft", 0.5).mix("Smooth").add();
		b("Basic", "Dream").peak("a_blur", 0.8).keys("b_blur", "Ease out", 0, 0.8, 1, 0).keys("a_light", "Smooth", 0, 1, 0.7, 1.6).keys("b_light", "Smooth", 0.3, 1.6, 1, 1)
				.mix("Smooth").secs(1.2).add();

		// --- they run through the blocks of the recording
		b("World", "Shockwave").wipe("Shockwave").set("soft", 0.02).glow(0x4FD8FF).peak("shake", 0.25).mix("Ease in").secs(1.3).add();
		b("World", "Fire ring").wipe("Shockwave").set("soft", 0.03).glow(0xFF6A1A).peak("grid", 0.4).mix("Smooth").secs(1.3).add();
		b("World", "Scanner").wipe("Near to far").set("soft", 0).glow(0x35FF9E).peak("grid", 1).mix("Smooth").secs(1.6).add();
		b("World", "Reach out").wipe("Near to far").set("soft", 0.12).mix("Ease in-out").secs(1.2).add();
		b("World", "Closing in").wipe("Far to near").set("soft", 0.06).glow(0xB36BFF).mix("Smooth").secs(1.3).add();
		b("World", "Flood").wipe("Rising").set("soft", 0.01).set("edge", 1).set("edge_color", 0x2A8CFF).set("reach", 40).mix("Smooth").secs(1.5).add();
		b("World", "Lava rise").wipe("Rising").set("soft", 0.015).glow(0xFF5A0A).set("reach", 40).peak("shake", 0.2).mix("Ease in").secs(1.6).add();
		b("World", "From the sky").wipe("Falling").set("soft", 0.02).glow(0xFFF3B0).set("reach", 60).mix("Smooth").secs(1.5).add();
		b("World", "Layer by layer").wipe("Layer by layer").set("soft", 0).set("reach", 40).set("on", 1).mix("Linear").secs(1.8).add();
		b("World", "Block by block").wipe("World blocks").set("soft", 0).mix("Linear").secs(1.4).add();
		b("World", "Glowing blocks").wipe("World blocks").set("soft", 0.02).glow(0xFFC24A).mix("Linear").secs(1.5).add();
		b("World", "Big pieces").wipe("World blocks").set("soft", 0).set("cell", 4).glow(0xFFFFFF).mix("Linear").secs(1.2).add();
		b("World", "Chunk loading").wipe("Block rings").set("soft", 0).set("cell", 16).set("reach", 160).set("on", 1).mix("Linear").secs(1.5).add();
		b("World", "Square rings").wipe("Block rings").set("soft", 0).glow(0x7DFF5A).mix("Ease in-out").secs(1.3).add();
		b("World", "Corruption").wipe("Corruption").set("soft", 0.03).glow(0xC03BFF).peak("glitch", 0.25).mix("Linear").secs(1.6).add();
		b("World", "Sculk").wipe("Corruption").set("soft", 0.04).glow(0x0FD3C8).keys("a_light", "Ease in", 0, 1, 1, 0.45).mix("Smooth").secs(1.7).add();
		b("World", "Burning away").wipe("Corruption").set("soft", 0.05).glow(0xFF7A1E).keys("a_light", "Ease in", 0, 1, 1, 0.3).mix("Linear").secs(1.5).add();
		b("World", "Grass first").wipe("Tops first").set("soft", 0.08).mix("Smooth").secs(1.4).add();
		b("World", "Snowfall").wipe("Tops first").set("soft", 0.15).glow(0xFFFFFF).keys("b_light", "Ease out", 0, 1.5, 1, 1).mix("Smooth").secs(1.6).add();
		b("World", "Pillars").wipe("Columns").set("soft", 0).set("cell", 2).glow(0x62B7FF).mix("Linear").secs(1.4).add();
		b("World", "Tornado").wipe("Spiral").set("soft", 0.04).glow(0xDDE7F2).keys("a_warp", "Ease in", 0, 0, 1, 2.5).mix("Smooth").secs(1.5).add();
		b("World", "Spiral").wipe("Spiral").set("soft", 0).glow(0xFF4FA3).mix("Linear").secs(1.5).add();
		b("World", "Laser sweep").wipe("World sweep").set("soft", 0).glow(0xFF2D3D).peak("grid", 0.6).mix("Smooth").secs(1.3).add();
		b("World", "Curtain of light").wipe("World sweep").set("soft", 0.15).glow(0xFFE9A8).mix("Smooth").secs(1.3).add();
		b("World", "Into the fog").keys("a_fog", "Ease in", 0, 0, 0.5, 1).keys("b_fog", "Ease out", 0.5, 1, 1, 0).cut().secs(1.4).add();
		b("World", "Darkness").set("fog_color", 0).keys("a_fog", "Ease in", 0, 0, 0.5, 1).keys("b_fog", "Ease out", 0.5, 1, 1, 0).cut().secs(1.4).add();
		b("World", "Nether fog").set("fog_color", 0x5A0C08).keys("a_fog", "Ease in", 0, 0, 0.5, 1).keys("b_fog", "Ease out", 0.5, 1, 1, 0).peak("shake", 0.3).cut().secs(1.4).add();
		b("World", "Blueprint").set("edge_color", 0x5FD0FF).peak("grid", 1).keys("a_light", "Ease in", 0, 1, 0.5, 0.12).keys("b_light", "Ease out", 0.5, 0.12, 1, 1).cut().secs(1.4).add();
		b("World", "World explodes").keys("a_burst", "Ease in", 0, 0, 1, 1).keys("a_light", "Ease in", 0, 1, 1, 2).peak("shake", 0.6).mix("Ease in").secs(0.9).add();
		b("World", "World assembles").keys("b_burst", "Ease out", 0, 1, 1, 0).keys("mix", "Ease out", 0, 0, 0.35, 1).secs(1.1).add();
		b("World", "Torn apart").keys("a_burst", "Ease in", 0, 0, 0.5, 1).keys("b_burst", "Ease out", 0.5, 1, 1, 0).peak("split", 0.5).cut().secs(0.9).add();

		// --- the camera itself flies
		b("Camera", "Up into the sky").move("pitch", -90, -90).cut().secs(1.2).add();
		b("Camera", "Down to the ground").move("pitch", 90, 90).cut().secs(1.2).add();
		b("Camera", "Look away left").move("yaw", -110, 110).peak("whip", 0.6).cut().secs(0.7).add();
		b("Camera", "Look away right").move("yaw", 110, -110).peak("whip", 0.6).cut().secs(0.7).add();
		b("Camera", "Full turn").move("yaw", 180, -180).peak("whip", 0.35).cut().secs(1.1).add();
		b("Camera", "Rocket start").move("up", 120, 120).move("pitch", 80, 80).peak("a_blur", 0.2).cut().secs(1.5).add();
		b("Camera", "Falling in").keys("b_up", "Ease out", 0, 160, 1, 0).keys("b_pitch", "Ease out", 0, 90, 1, 0).keys("mix", "Linear", 0, 0, 0.15, 1).secs(1.8).add();
		b("Camera", "Satellite").move("up", 250, 250).move("pitch", 90, 90).move("fov", -30, -30).cut().secs(2).add();
		b("Camera", "Fly through").move("fwd", 45, -45).move("fov", 45, 45).cut().secs(0.9).add();
		b("Camera", "Pull back").move("fwd", -45, 45).move("fov", -20, -20).cut().secs(1).add();
		b("Camera", "Underground").move("up", -30, -30).flash(0x120C08, 0.9).cut().secs(1).add();
		b("Camera", "Elevator").move("up", 40, -40).flash(0x120C08, 0.5).cut().secs(1.1).add();
		b("Camera", "Around them").move("orbit", 180, -180).cut().secs(1.3).add();
		b("Camera", "Whirl around").move("orbit", 360, -360).peak("whip", 0.5).peak("split", 0.3).cut().secs(1.3).add();
		b("Camera", "Barrel roll").move("roll", 180, -180).cut().secs(0.9).add();
		b("Camera", "Corkscrew").move("roll", 360, -360).move("fwd", 30, -30).cut().secs(1.2).add();
		b("Camera", "Dolly zoom").move("fwd", -14, -14).move("fov", -40, -40).cut().secs(1.4).add();
		b("Camera", "Fisheye rush").move("fov", 75, 75).move("fwd", 18, -18).peak("split", 0.5).cut().secs(0.7).add();
		b("Camera", "Sniper").move("fov", -58, 60).peak("a_blur", 0.15).cut().secs(0.8).add();
		b("Camera", "Truck left").move("side", -40, 40).peak("whip", 0.4).cut().secs(0.8).add();
		b("Camera", "Truck right").move("side", 40, -40).peak("whip", 0.4).cut().secs(0.8).add();
		b("Camera", "Helicopter").move("up", 45, 45).move("orbit", 120, -120).move("pitch", 25, 25).cut().secs(1.8).add();
		b("Camera", "Dizzy fall").move("up", 50, 50).move("roll", 200, -200).move("pitch", 85, 85).cut().secs(1.5).add();
		b("Camera", "Backflip").move("pitch", -180, 180).cut().secs(1).add();

		// --- the two pictures as things in space
		String[] ways = {"left", "right", "up", "down"};
		double[] angles = {0, 180, 90, -90};
		for (int i = 0; i < 4; i++) {
			b("3D", "Cube " + ways[i]).space("Cube", "Ease in-out").set("angle", angles[i]).secs(0.8).add();
		}
		b("3D", "Inside the cube").space("Room", "Ease in-out").secs(0.9).add();
		b("3D", "Inside the cube up").space("Room", "Ease in-out").set("angle", 90).secs(0.9).add();
		b("3D", "Flip").space("Flip", "Ease in-out").secs(0.8).add();
		b("3D", "Flip over").space("Flip", "Ease in-out").set("angle", 90).secs(0.8).add();
		b("3D", "Double doors").space("Doors", "Ease in-out").secs(1).add();
		b("3D", "Hatch").space("Doors", "Ease in-out").set("angle", 90).secs(1).add();
		b("3D", "Open the door").space("Door", "Ease in-out").secs(1).add();
		b("3D", "Drawbridge").space("Door", "Bounce").set("angle", -90).secs(1.2).add();
		b("3D", "Slats").space("Strips", "Smooth").set("count", 9).secs(1).add();
		b("3D", "Slats lying").space("Strips", "Smooth").set("count", 7).set("angle", 90).secs(1).add();
		b("3D", "Flipping tiles").space("Tiles", "Smooth").set("count", 5).secs(1.2).add();
		b("3D", "Tiny tiles").space("Tiles", "Smooth").set("count", 12).secs(1.3).add();
		b("3D", "Turning cubes").space("Cubes", "Smooth").set("count", 4).secs(1.2).add();
		b("3D", "Cube wall").space("Cubes", "Smooth").set("count", 9).set("angle", 90).secs(1.3).add();
		b("3D", "Broken glass").space("Shatter", "Ease in").keys("shake", "Ease out", 0, 0.8, 0.3, 0).secs(1.2).add();
		b("3D", "Cards").space("Cards", "Ease in-out").secs(0.9).add();
		b("3D", "Cards up").space("Cards", "Ease in-out").set("angle", 90).secs(0.9).add();
		b("3D", "Turn the page").space("Page", "Smooth").secs(1).add();
		b("3D", "Peel off the corner").space("Page", "Smooth").set("angle", 35).secs(1.1).add();
		b("3D", "Roll up").space("Page", "Smooth").set("angle", 90).secs(1).add();
		b("3D", "Tunnel").space("Tunnel", "Ease in-out").secs(1.2).add();
		b("3D", "Globe").space("Globe", "Smooth").secs(1.5).add();
		b("3D", "Folding").space("Fold", "Ease in-out").set("count", 6).secs(0.9).add();
		b("3D", "Map fold").space("Fold", "Ease in-out").set("count", 4).set("angle", 90).secs(0.9).add();

		slide("Slide left", -1, 0);
		slide("Slide right", 1, 0);
		slide("Slide up", 0, -1);
		slide("Slide down", 0, 1);
		slide("Slide corner", -1, -1);
		whip("Whip left", -1, 0);
		whip("Whip right", 1, 0);
		whip("Whip up", 0, -1);
		whip("Whip down", 0, 1);
		b("Slide", "Bounce drop").wipe("Line").set("soft", 0).set("mirror", 0).set("angle", 90).keys("mix", "Bounce", 0, 0, 1, 1).keys("b_y", "Bounce", 0, -1, 1, 0).secs(0.9).add();
		b("Slide", "Cover").wipe("Line").set("soft", 0).set("mirror", 0).set("angle", 180).mix("Ease out").keys("b_x", "Ease out", 0, 1, 1, 0)
				.keys("a_x", "Ease out", 0, 0, 1, -0.3).keys("a_light", "Ease out", 0, 1, 1, 0.35).add();
		b("Slide", "Elastic push").wipe("Line").set("soft", 0).set("angle", 180).keys("mix", "Elastic", 0, 0, 1, 1).keys("a_x", "Elastic", 0, 0, 1, -1)
				.keys("b_x", "Elastic", 0, 1, 1, 0).secs(1).add();

		b("Zoom", "Zoom in").move("scale", 5, 0.3).move("blur", 0.6, 0.6).cut().add();
		b("Zoom", "Zoom out").move("scale", 0.25, 4).move("blur", 0.6, 0.6).cut().add();
		b("Zoom", "Spin zoom").move("rot", 180, -180).move("scale", 3, 3).move("blur", 0.7, 0.7).cut().add();
		b("Zoom", "Spin left").move("rot", -120, 120).move("scale", 1.8, 1.8).peak("whip", 0.4).cut().add();
		b("Zoom", "Vortex").move("warp", 9, -9).move("scale", 2.5, 2.5).cut().secs(0.9).add();
		b("Zoom", "Black hole").set("mirror", 0).move("warp", 10, -10).move("scale", 0.05, 0.05).cut().secs(1.1).add();
		b("Zoom", "Punch").keys("b_scale", "Back out", 0, 1.6, 1, 1).keys("shake", "Ease out", 0, 0.8, 0.7, 0).keys("split", "Ease out", 0, 0.7, 0.8, 0).set("mix", 1).secs(0.4).add();
		b("Zoom", "Heartbeat").keys("a_scale", "Smooth", 0, 1, 0.15, 1.15, 0.28, 1, 0.42, 1.3).keys("b_scale", "Elastic", 0.45, 1.3, 1, 1).keys("mix", "Linear", 0.42, 0, 0.46, 1)
				.secs(0.9).add();
		b("Zoom", "Through the lens").wipe("Circle").set("soft", 0.01).keys("a_scale", "Ease in", 0, 1, 1, 3.5).mix("Ease in").keys("b_scale", "Ease out", 0, 0.5, 1, 1).secs(0.8).add();

		b("Shapes", "Wipe").wipe("Line").mix("Ease in-out").add();
		b("Shapes", "Diagonal wipe").wipe("Line").set("angle", 35).set("soft", 0.01).mix("Ease in-out").add();
		b("Shapes", "Circle open").wipe("Circle").set("soft", 0.02).mix("Ease in-out").add();
		b("Shapes", "Clock").wipe("Clock").set("soft", 0.01).mix("Smooth").add();
		b("Shapes", "Blinds").wipe("Blinds").set("count", 9).mix("Ease in-out").add();
		b("Shapes", "Slanted blinds").wipe("Blinds").set("count", 7).set("angle", 45).mix("Ease in-out").add();
		b("Shapes", "Checkerboard").wipe("Checker").set("count", 8).mix("Ease in-out").add();
		b("Shapes", "Diamond").wipe("Diamond").set("soft", 0.01).mix("Ease in-out").add();
		b("Shapes", "Star").wipe("Star").set("soft", 0.01).mix("Ease in").add();
		b("Shapes", "Heart").wipe("Heart").set("soft", 0.01).mix("Ease in").add();
		b("Shapes", "Ink").wipe("Ink").set("soft", 0.12).set("count", 5).mix("Smooth").secs(1).add();
		b("Shapes", "Neon circle").wipe("Circle").set("soft", 0).glow(0xFF3DF0).mix("Ease in-out").secs(0.8).add();
		b("Shapes", "Neon line").wipe("Line").set("soft", 0).glow(0x37F2FF).mix("Ease in-out").secs(0.8).add();
		b("Shapes", "Burnt paper").wipe("Ink").set("soft", 0.02).set("count", 6).glow(0xFF7A1E).mix("Smooth").secs(1.1).add();

		b("Minecraft", "Pixel blocks").wipe("Blocks").set("count", 16).set("soft", 0).mix("Linear").add();
		b("Minecraft", "Nether portal").flash(0x7B1FD6, 0.8).move("warp", 4, 4).cut().secs(1.2).add();
		b("Minecraft", "End portal").flash(0x04110F, 0.95).move("fwd", 12, 0).move("roll", 90, 0).peak("split", 0.5).cut().secs(1).add();
		b("Minecraft", "Pixel world").peak("pixel", 1).cut().add();
		b("Minecraft", "Totem").set("flash_color", 0xFFE45C).keys("flash", "Ease out", 0, 0, 0.35, 0.9, 1, 0).peak("shake", 1)
				.keys("b_scale", "Elastic", 0.4, 1.5, 1, 1).keys("mix", "Linear", 0.34, 0, 0.4, 1).secs(0.9).add();
		b("Minecraft", "Ender pearl").set("flash_color", 0x1FBF9A).keys("a_fwd", "Ease in", 0, 0, 0.45, 60).keys("flash", "Ease out", 0.3, 0, 0.45, 0.8, 1, 0)
				.keys("a_fov", "Ease in", 0, 0, 0.45, 40).keys("mix", "Linear", 0.44, 0, 0.48, 1).keys("b_scale", "Back out", 0.46, 1.4, 1, 1).secs(0.9).add();
		b("Minecraft", "TNT").keys("flash", "Linear", 0, 0, 0.1, 0.6, 0.2, 0, 0.3, 0.6, 0.4, 0, 0.5, 1, 1, 0).keys("a_burst", "Ease in", 0.35, 0, 0.55, 1)
				.keys("shake", "Ease out", 0.45, 0, 0.5, 1, 1, 0).keys("mix", "Linear", 0.5, 0, 0.56, 1).secs(1.2).add();
		b("Minecraft", "Lightning").keys("flash", "Linear", 0, 0, 0.06, 1, 0.16, 0.1, 0.24, 0.9, 1, 0).keys("mix", "Linear", 0.05, 0, 0.09, 1).keys("shake", "Ease out", 0.05, 0.7, 0.7, 0)
				.secs(0.7).add();
		b("Minecraft", "Beacon").wipe("Shockwave").set("soft", 0.06).glow(0xBFF6FF).keys("b_light", "Ease out", 0, 2.4, 1, 1).mix("Ease in").secs(1.2).add();
		b("Minecraft", "Respawn").set("flash_color", 0x8E0B0B).keys("flash", "Smooth", 0, 0, 0.45, 0.85, 1, 0).keys("a_roll", "Ease in", 0, 0, 0.45, 80)
				.keys("a_up", "Ease in", 0, 0, 0.45, -1).cut().secs(1.1).add();

		b("Glitch", "Glitch").peak("glitch", 1).peak("split", 1).cut().add();
		b("Glitch", "Tiny glitch").peak("glitch", 0.45).peak("split", 0.4).cut().secs(0.3).add();
		b("Glitch", "Broken TV").wipe("Blinds").set("count", 40).peak("glitch", 0.8).peak("split", 0.6).keys("a_light", "Linear", 0, 1, 0.5, 2).mix("Smooth").add();
		b("Glitch", "Data loss").wipe("Blocks").set("count", 26).set("soft", 0).peak("glitch", 0.9).peak("pixel", 0.35).mix("Linear").add();
		b("Glitch", "Broken world").wipe("World blocks").set("soft", 0).peak("glitch", 0.7).peak("a_burst", 0.5).peak("split", 0.7).mix("Linear").secs(0.9).add();
		b("Glitch", "Simulation ends").wipe("Far to near").set("soft", 0).glow(0x25FF6A).set("edge_color", 0x25FF6A).peak("grid", 1).peak("glitch", 0.4).mix("Smooth").secs(1.6).add();

		b("Light", "Camera flash").keys("flash", "Ease out", 0, 0, 0.08, 1, 1, 0).keys("mix", "Linear", 0.06, 0, 0.1, 1).keys("b_light", "Ease out", 0.08, 4, 1, 1).add();
		b("Light", "Light leak").flash(0xFF7A2A, 0.75).keys("a_light", "Ease in", 0, 1, 0.6, 3).keys("b_light", "Ease out", 0.4, 3, 1, 1).mix("Smooth").add();
		b("Light", "Overexposed").move("light", 6, 6).move("blur", 0.4, 0.4).cut().add();
		b("Light", "Lights out").move("light", 0, 0).cut().add();
		b("Light", "Police").keys("flash", "Linear", 0, 0, 0.2, 0.6, 0.4, 0, 0.6, 0.6, 0.8, 0).keys("flash_color", "Hold", 0, 0xFF1530, 0.4, 0x1550FF).cut().add();

		b("Crazy", "Earthquake").peak("shake", 1).move("blur", 0.3, 0.3).cut().add();
		b("Crazy", "Hyper spin").move("rot", 720, -720).move("blur", 1, 1).peak("split", 1).cut().secs(0.9).add();
		b("Crazy", "Cube quake").space("Cube", "Elastic").peak("shake", 0.7).peak("split", 0.5).secs(1.2).add();
		b("Crazy", "Exploding tiles").space("Tiles", "Back out").set("count", 6).peak("shake", 0.5).peak("whip", 0.3).secs(1.1).add();
		b("Crazy", "Shattered world").space("Shatter", "Ease in").keys("a_burst", "Ease in", 0, 0, 0.8, 1).peak("split", 0.6).secs(1.3).add();
		b("Crazy", "Wormhole").space("Tunnel", "Ease in-out").peak("split", 1).peak("shake", 0.3).move("warp", 3, -3).secs(1.4).add();
		b("Crazy", "Orbit strike").keys("a_up", "Ease in", 0, 0, 0.5, 200).keys("a_pitch", "Ease in", 0, 0, 0.5, 90).keys("b_up", "Ease out", 0.5, 200, 1, 0)
				.keys("b_pitch", "Ease out", 0.5, 90, 1, 0).peak("split", 0.6).keys("flash", "Ease out", 0.46, 0, 0.5, 0.9, 0.8, 0).cut().secs(1.6).add();
		b("Crazy", "Gravity gone").keys("a_roll", "Ease in", 0, 0, 0.5, 45).keys("a_up", "Ease in", 0, 0, 0.5, 25).keys("a_burst", "Ease in", 0, 0, 0.5, 0.8)
				.keys("b_burst", "Ease out", 0.5, 0.8, 1, 0).keys("b_roll", "Ease out", 0.5, -45, 1, 0).keys("b_up", "Ease out", 0.5, 25, 1, 0).cut().secs(1.4).add();
		b("Crazy", "Drunk").peak("a_warp", 2).keys("b_warp", "Smooth", 0, 2, 1, 0).peak("split", 0.8).peak("a_blur", 0.4).keys("b_blur", "Smooth", 0, 0.5, 1, 0).mix("Smooth").secs(1.2).add();
	}
}
