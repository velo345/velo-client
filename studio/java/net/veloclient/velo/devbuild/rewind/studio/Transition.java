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

	public static final List<String> WIPES = List.of("Fade", "Line", "Circle", "Clock", "Blinds", "Checker", "Dissolve", "Diamond", "Blocks", "Star", "Heart", "Ink");

	public static final List<Param> PARAMS = params();

	public String name = "Fade";
	public String group = "Mine";
	public Anim anim = new Anim();

	public Transition copy() {
		Transition t = new Transition();
		t.name = name;
		t.group = group;
		t.anim = anim.copy();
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
		return List.copyOf(l);
	}

	// ------------------------------------------------------------------ built-in ones

	private static final Map<String, Transition> BUILT_IN = new LinkedHashMap<>();

	public static Map<String, Transition> builtIn() {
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

	private static void create() {
		b("Basic", "Fade").mix("Linear").add();
		b("Basic", "Dip to black").set("flash_color", 0).keys("flash", "Smooth", 0, 0, 0.45, 1, 0.55, 1, 1, 0).cut().add();
		b("Basic", "Dip to white").keys("flash", "Smooth", 0, 0, 0.45, 1, 0.55, 1, 1, 0).cut().add();
		b("Basic", "Blur").keys("a_blur", "Ease in", 0, 0, 1, 1).keys("b_blur", "Ease out", 0, 1, 1, 0).mix("Smooth").add();
		b("Basic", "Dissolve").wipe("Dissolve").set("soft", 0.08).mix("Linear").add();

		b("Move", "Slide left").set("mirror", 0).wipe("Line").set("soft", 0).mix("Ease in-out").keys("a_x", "Ease in-out", 0, 0, 1, -1)
				.keys("b_x", "Ease in-out", 0, 1, 1, 0).set("angle", 180).add();
		b("Move", "Slide up").set("mirror", 0).wipe("Line").set("soft", 0).mix("Ease in-out").keys("a_y", "Ease in-out", 0, 0, 1, -1)
				.keys("b_y", "Ease in-out", 0, 1, 1, 0).set("angle", -90).add();
		b("Move", "Whip left").keys("a_x", "Ease in", 0, 0, 0.5, -1.5).keys("b_x", "Ease out", 0.5, 1.5, 1, 0)
				.keys("whip", "Smooth", 0, 0, 0.5, 1, 1, 0).cut().add();
		b("Move", "Whip up").keys("a_y", "Ease in", 0, 0, 0.5, -1.5).keys("b_y", "Ease out", 0.5, 1.5, 1, 0)
				.keys("whip", "Smooth", 0, 0, 0.5, 1, 1, 0).set("angle", 90).cut().add();
		b("Move", "Bounce drop").wipe("Line").set("soft", 0).set("mirror", 0).set("angle", 90).keys("mix", "Bounce", 0, 0, 1, 1)
				.keys("b_y", "Bounce", 0, -1, 1, 0).add();

		b("Zoom", "Zoom in").keys("a_scale", "Ease in", 0, 1, 0.5, 5).keys("b_scale", "Ease out", 0.5, 0.3, 1, 1)
				.keys("a_blur", "Ease in", 0, 0, 0.5, 0.6).keys("b_blur", "Ease out", 0.5, 0.6, 1, 0).cut().add();
		b("Zoom", "Zoom out").keys("a_scale", "Ease in", 0, 1, 0.5, 0.25).keys("b_scale", "Ease out", 0.5, 4, 1, 1)
				.keys("a_blur", "Ease in", 0, 0, 0.5, 0.6).keys("b_blur", "Ease out", 0.5, 0.6, 1, 0).cut().add();
		b("Zoom", "Spin zoom").keys("a_rot", "Ease in", 0, 0, 0.5, 180).keys("b_rot", "Ease out", 0.5, -180, 1, 0)
				.keys("a_scale", "Ease in", 0, 1, 0.5, 3).keys("b_scale", "Ease out", 0.5, 3, 1, 1)
				.keys("a_blur", "Ease in", 0, 0, 0.5, 0.7).keys("b_blur", "Ease out", 0.5, 0.7, 1, 0).cut().add();
		b("Zoom", "Vortex").keys("a_warp", "Ease in", 0, 0, 0.5, 9).keys("b_warp", "Ease out", 0.5, -9, 1, 0)
				.keys("a_scale", "Ease in", 0, 1, 0.5, 2.5).keys("b_scale", "Ease out", 0.5, 2.5, 1, 1).cut().add();
		b("Zoom", "Punch").keys("b_scale", "Back out", 0, 1.6, 1, 1).keys("shake", "Ease out", 0, 0.8, 0.7, 0).keys("split", "Ease out", 0, 0.7, 0.8, 0)
				.set("mix", 1).add();

		b("Shapes", "Wipe").wipe("Line").mix("Ease in-out").add();
		b("Shapes", "Circle open").wipe("Circle").set("soft", 0.02).mix("Ease in-out").add();
		b("Shapes", "Clock").wipe("Clock").set("soft", 0.01).mix("Smooth").add();
		b("Shapes", "Blinds").wipe("Blinds").set("count", 9).mix("Ease in-out").add();
		b("Shapes", "Checkerboard").wipe("Checker").set("count", 8).mix("Ease in-out").add();
		b("Shapes", "Diamond").wipe("Diamond").set("soft", 0.01).mix("Ease in-out").add();
		b("Shapes", "Star").wipe("Star").set("soft", 0.01).mix("Ease in").add();
		b("Shapes", "Heart").wipe("Heart").set("soft", 0.01).mix("Ease in").add();
		b("Shapes", "Ink").wipe("Ink").set("soft", 0.12).set("count", 5).mix("Smooth").add();

		b("Minecraft", "Block by block").wipe("Blocks").set("count", 16).set("soft", 0).mix("Linear").add();
		b("Minecraft", "Nether portal").set("flash_color", 0x7B1FD6).keys("flash", "Smooth", 0, 0, 0.5, 0.8, 1, 0)
				.keys("a_warp", "Ease in", 0, 0, 0.5, 4).keys("b_warp", "Ease out", 0.5, 4, 1, 0).cut().add();
		b("Minecraft", "Pixel world").keys("pixel", "Smooth", 0, 0, 0.5, 1, 1, 0).cut().add();
		b("Minecraft", "Totem").set("flash_color", 0xFFE45C).keys("flash", "Ease out", 0, 0, 0.35, 0.9, 1, 0).keys("shake", "Smooth", 0, 0, 0.4, 1, 1, 0)
				.keys("b_scale", "Elastic", 0.4, 1.5, 1, 1).keys("mix", "Linear", 0.34, 0, 0.4, 1).add();

		b("Crazy", "Glitch").keys("glitch", "Smooth", 0, 0, 0.5, 1, 1, 0).keys("split", "Smooth", 0, 0, 0.5, 1, 1, 0).cut().add();
		b("Crazy", "Earthquake").keys("shake", "Smooth", 0, 0, 0.5, 1, 1, 0).keys("a_blur", "Ease in", 0, 0, 0.5, 0.3)
				.keys("b_blur", "Ease out", 0.5, 0.3, 1, 0).cut().add();
		b("Crazy", "Camera flash").keys("flash", "Ease out", 0, 0, 0.08, 1, 1, 0).keys("mix", "Linear", 0.06, 0, 0.1, 1)
				.keys("b_light", "Ease out", 0.08, 4, 1, 1).add();
		b("Crazy", "Light leak").set("flash_color", 0xFF7A2A).keys("flash", "Smooth", 0, 0, 0.5, 0.75, 1, 0).keys("a_light", "Ease in", 0, 1, 0.6, 3)
				.keys("b_light", "Ease out", 0.4, 3, 1, 1).mix("Smooth").add();
		b("Crazy", "Broken TV").set("wipe", WIPES.indexOf("Blinds")).set("count", 40).keys("glitch", "Smooth", 0, 0, 0.5, 0.8, 1, 0)
				.keys("split", "Smooth", 0, 0, 0.5, 0.6, 1, 0).keys("a_light", "Linear", 0, 1, 0.5, 2).mix("Smooth").add();
		b("Crazy", "Hyper spin").keys("a_rot", "Ease in", 0, 0, 0.5, 720).keys("b_rot", "Ease out", 0.5, -720, 1, 0).keys("a_blur", "Ease in", 0, 0, 0.5, 1)
				.keys("b_blur", "Ease out", 0.5, 1, 1, 0).keys("split", "Smooth", 0, 0, 0.5, 1, 1, 0).cut().add();
	}
}
