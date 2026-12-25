package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the user put into (or changed about) a recorded scene: posed and extra actors, builds, texts in the world and
 * lights. Times are the recording's seconds (tick / 20), so a cut or a slower clip never moves them.
 */
public final class Scene {

	/** Anything with a place in the world. Its place is in {@link #props}: x, y, z, yaw, pitch, roll, scale. */
	public abstract static class Thing {
		public String id = StudioProject.newId();
		public String name = "";
		public boolean hidden;
		public Anim props = new Anim();
		/** When it is there; end 0 = to the end. */
		public double from;
		public double to;
		/** "camera" or the uuid of who it goes along with: its place is then seen from there. */
		public String follow;

		public boolean there(double t) {
			return !hidden && t >= from - 1e-9 && (to <= 0 || t < to);
		}

		public double[] at(double t) {
			return new double[] {props.get("x", t, 0), props.get("y", t, 0), props.get("z", t, 0)};
		}

		public abstract List<Param> params();
	}

	/** Somebody of the recording ({@link #uuid}) or an extra one ({@link #type}), with a pose. */
	public static final class Actor extends Thing {
		public String uuid;
		/** Extra actors: the entity's id, e.g. minecraft:villager; for players a skin's owner in {@link #skin}. */
		public String type;
		public String skin;
		/** Extra actors: what they hold and wear, slot (see {@link #SLOTS}) to item id. */
		public Map<String, String> gear = new LinkedHashMap<>();
		public boolean baby;
		/** Part and axis ("head.rx") in degrees, pixels or factors: see {@link Poses}. */
		public Anim pose = new Anim();

		public boolean extra() {
			return type != null;
		}

		@Override
		public List<Param> params() {
			return extra() ? EXTRA : ACTOR;
		}
	}

	/** A build that comes block by block. */
	public static final class Build extends Thing {
		public String file;
		public int turn;
		public BuildPlan.Way way = new BuildPlan.Way();

		@Override
		public List<Param> params() {
			return BUILD;
		}
	}

	public static final class Type3D extends Thing {
		public TypeStyle text = new TypeStyle();
		public StudioProject.InOut inAnim = new StudioProject.InOut();
		public StudioProject.InOut outAnim = new StudioProject.InOut();

		@Override
		public List<Param> params() {
			return TEXT;
		}
	}

	public static final class Light extends Thing {
		/** The picture a spot throws, see {@link Lamps#PATTERNS}. */
		public String file;

		@Override
		public List<Param> params() {
			return LIGHT;
		}
	}

	/** A 3D model out of a file, with its animations. */
	public static final class Model extends Thing {
		public String file;
		/** The animation it plays, null = none, and one it can blend into. */
		public String clip;
		public String clip2;

		@Override
		public List<Param> params() {
			return MODEL;
		}
	}

	/** Particles, see {@link Effects}. */
	public static final class Fx extends Thing {
		/** The ready-made one it came from. */
		public String preset;
		/** The particles' own picture. */
		public String file;
		/** Belongs to the one it follows: shares its size and times, and goes when that one goes. */
		public boolean part;

		@Override
		public List<Param> params() {
			return FX;
		}
	}

	/** Where gear goes, and what it is called. */
	public static final Map<String, String> SLOTS = new LinkedHashMap<>();

	static {
		SLOTS.put("mainhand", "Hand");
		SLOTS.put("offhand", "Other hand");
		SLOTS.put("head", "Head");
		SLOTS.put("chest", "Body");
		SLOTS.put("legs", "Legs");
		SLOTS.put("feet", "Feet");
	}

	/** A copy of {@code t} beside it, already in the scene. */
	public Thing copy(Thing t, double dx, double dz) {
		Thing n = StudioProject.GSON.fromJson(StudioProject.GSON.toJson(t), t.getClass());
		n.id = StudioProject.newId();
		shift(n.props, "x", dx);
		shift(n.props, "z", dz);
		switch (n) {
			case Actor a -> {
				a.uuid = java.util.UUID.randomUUID().toString();
				actors.put(a.uuid, a);
			}
			case Build b -> builds.add(b);
			case Type3D d -> texts.add(d);
			case Light l -> lights.add(l);
			case Model m -> models.add(m);
			case Fx f -> {
				fx.add(f);
				for (Fx p : parts(t)) {
					((Fx) copy(p, 0, 0)).follow = f.id;
				}
			}
			default -> throw new IllegalArgumentException();
		}
		return n;
	}

	/** What belongs to an effect. */
	public List<Fx> parts(Thing t) {
		return fx.stream().filter(f -> f.part && t.id.equals(f.follow)).toList();
	}

	private static void shift(Anim a, String id, double by) {
		a.base.merge(id, by, Double::sum);
		if (a.keys.get(id) != null) {
			a.keys.get(id).forEach(k -> k.v += by);
		}
	}

	public Map<String, Actor> actors = new LinkedHashMap<>();
	public List<Build> builds = new ArrayList<>();
	public List<Type3D> texts = new ArrayList<>();
	public List<Light> lights = new ArrayList<>();
	public List<Model> models = new ArrayList<>();
	public List<Fx> fx = new ArrayList<>();

	private static final double FAR = 3e7;

	private static List<Param> place(boolean tilt, Param... more) {
		List<Param> l = new ArrayList<>(List.of(
				Param.num("x", "X", "Place", -FAR, FAR, 0.05, 0, ""),
				Param.num("y", "Y", "Place", -2048, 2048, 0.05, 0, ""),
				Param.num("z", "Z", "Place", -FAR, FAR, 0.05, 0, "")));
		if (tilt) {
			l.add(Param.angle("yaw", "Turn", "Place", 0));
			l.add(Param.angle("pitch", "Tilt", "Place", 0));
			l.add(Param.angle("roll", "Roll", "Place", 0));
			l.add(Param.num("scale", "Size", "Place", 0.01, 50, 0.01, 1, "x"));
		}
		l.addAll(List.of(more));
		return List.copyOf(l);
	}

	/** Somebody recorded: moved from where they were. */
	public static final List<Param> ACTOR = List.of(
			Param.num("dx", "Move X", "Place", -256, 256, 0.05, 0, ""),
			Param.num("dy", "Move Y", "Place", -256, 256, 0.05, 0, ""),
			Param.num("dz", "Move Z", "Place", -256, 256, 0.05, 0, ""),
			Param.angle("turn", "Turn", "Place", 0),
			Param.angle("lean", "Lean", "Place", 0),
			Param.angle("roll", "Roll", "Place", 0),
			Param.num("scale", "Size", "Place", 0.05, 16, 0.01, 1, "x"),
			Param.num("wide", "Width", "Place", 0.05, 8, 0.01, 1, "x"),
			Param.pct("pose", "Pose strength", "Pose", 1),
			Param.toggle("still", "Hold still", "Pose", false),
			Param.toggle("safe", "Keep limbs apart", "Pose", true));

	public static final List<Param> EXTRA = place(true,
			Param.num("wide", "Width", "Place", 0.05, 8, 0.01, 1, "x"),
			Param.pct("pose", "Pose strength", "Pose", 1),
			Param.toggle("still", "Hold still", "Pose", false),
			Param.toggle("safe", "Keep limbs apart", "Pose", true),
			Param.toggle("ground", "Walk when moved", "Pose", true));

	public static final List<Param> BUILD = place(false,
			Param.pct("progress", "Built", "Animation", 1),
			Param.num("fly", "Flight height", "Animation", -32, 64, 0.5, 6, ""),
			Param.num("spread", "Flight spread", "Animation", 0, 64, 0.5, 0, ""),
			Param.num("spin", "Spin", "Animation", 0, 4, 0.25, 0, "x"),
			Param.pct("start_size", "Starting size", "Animation", 0.2),
			Param.pct("overlap", "Blocks at once", "Animation", 0.12));

	public static final List<Param> TEXT;

	static {
		List<Param> l = new ArrayList<>(place(true,
				Param.num("depth", "Depth", "3D", 0, 2, 0.01, 0.22, "%"),
				Param.color("side_color", "Side color", "3D", 0x4A5A78),
				Param.toggle("face_camera", "Always face the camera", "3D", false),
				Param.toggle("cast", "Cast shadows", "Light", true),
				Param.num("shade", "Shadow strength", "Light", 0, 1, 0.01, 0.5, "%"),
				Param.num("glow_light", "Glow on the world", "Light", 0, 4, 0.05, 1, "x"),
				Param.num("reach", "Glow reach", "Light", 0.1, 6, 0.05, 1, "x"),
				Param.num("light", "Lights the area", "Light", 0, 15, 1, 0, ""),
				Param.pct("shining", "Shines itself", "Light", 0),
				Param.pct("opacity", "Opacity", "Look", 1)));
		for (Param p : TypeStyle.PARAMS) {
			// (the flat shadow is for texts on the picture: this one casts a real one)
			if (!p.id().equals("size") && !p.id().startsWith("shadow")) {
				l.add(p);
			}
		}
		TEXT = List.copyOf(l);
	}

	public static final List<Param> LIGHT = place(false, Lamps.PARAMS.toArray(new Param[0]));

	public static final List<String> ENDS = List.of("Repeat", "Stay at the end", "Back and forth");
	public static final List<String> MIDDLES = List.of("Feet", "Middle", "As in the file");

	public static final List<Param> MODEL = place(true,
			Param.choice("middle", "Turns around", "Place", 0, MIDDLES),
			Param.num("speed", "Speed", "Animation", -8, 8, 0.05, 1, "x"),
			Param.num("start", "Starts at", "Animation", 0, 600, 0.05, 0, "s"),
			Param.choice("end", "At the end", "Animation", 0, ENDS),
			Param.pct("mix", "Blend to the second", "Animation", 0),
			Param.color("tint", "Tint", "Look", 0xFFFFFF),
			Param.pct("opacity", "Opacity", "Look", 1),
			Param.pct("shining", "Shines itself", "Look", 0));

	public static final List<Param> FX = place(true, Effects.PARAMS.toArray(new Param[0]));

	public List<Thing> things() {
		List<Thing> out = new ArrayList<>(actors.values());
		out.addAll(builds);
		out.addAll(texts);
		out.addAll(lights);
		out.addAll(models);
		out.addAll(fx);
		return out;
	}

	public Thing thing(String id) {
		for (Thing t : things()) {
			if (t.id.equals(id)) {
				return t;
			}
		}
		return null;
	}

	public void remove(Thing t) {
		actors.values().removeIf(a -> a == t);
		builds.remove(t);
		texts.remove(t);
		lights.remove(t);
		models.remove(t);
		fx.removeAll(parts(t));
		fx.remove(t);
	}

	public boolean empty() {
		return actors.isEmpty() && builds.isEmpty() && texts.isEmpty() && lights.isEmpty() && models.isEmpty() && fx.isEmpty();
	}
}
