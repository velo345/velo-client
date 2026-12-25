package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Scene;

import java.util.List;
import java.util.UUID;

/** Where a thing of the scene is, also when it follows somebody or the camera: its own place is then seen from there. */
final class StudioPlace {

	static final String CAMERA = "camera";

	private StudioPlace() {
	}

	static double value(Scene.Thing t, String id, double at) {
		for (Param p : t.params()) {
			if (p.id().equals(id)) {
				return t.props.get(p, at);
			}
		}
		return 0;
	}

	private static int deep;

	/** Another thing of the scene it goes along with, or null. */
	static Scene.Thing thing(Scene.Thing t) {
		Scene s = t.follow == null || StudioPlace.CAMERA.equals(t.follow) ? null : Studio.scene();
		return s == null ? null : s.thing(t.follow);
	}

	/** Whether {@code t} moves when {@code by} does. */
	static boolean goesWith(Scene.Thing t, Scene.Thing by) {
		for (int i = 0; t != null && i < 32; i++) {
			if (t == by) {
				return true;
			}
			t = thing(t);
		}
		return false;
	}

	static double[] leader(Scene.Thing t) {
		return leader(t, Studio.sceneTime());
	}

	/** x, y, z, yaw, pitch of what it follows; null = nothing, or it isn't there. */
	static double[] leader(Scene.Thing t, double time) {
		double[] l = raw(t, time);
		if (l != null && l[4] != 0 && t instanceof Scene.Fx f && value(f, "shape", time) == 2) {
			// rain and snow stay above, wherever the camera looks
			return new double[] {l[0], l[1], l[2], l[3], 0};
		}
		return l;
	}

	private static double[] raw(Scene.Thing t, double time) {
		if (t.follow == null) {
			return null;
		}
		Scene.Thing o = thing(t);
		if (o != null && !(o instanceof Scene.Actor)) {
			if (deep > 16) {
				return null;
			}
			deep++;
			try {
				return at(o, time);
			} finally {
				deep--;
			}
		}
		String who = o == null ? t.follow : ((Scene.Actor) o).uuid;
		double now = Studio.sceneTime();
		if (Math.abs(time - now) > 1e-6) {
			double[] was = been(who, time);
			if (was != null) {
				return was;
			}
		}
		if (CAMERA.equals(who)) {
			return StudioWorld.camera();
		}
		try {
			var e = who == null ? null : StudioWorld.find(UUID.fromString(who));
			return e == null ? null : StudioWorld.standing(e);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/** Where those that something goes along with have been: what they leave behind stays there. */
	private static final java.util.Map<String, java.util.TreeMap<Double, double[]>> BEEN = new java.util.HashMap<>();

	/** Every frame, before anything asks. */
	static void remember(Scene s, double time) {
		for (Scene.Thing t : s.fx) {
			if (t.follow == null) {
				continue;
			}
			Scene.Thing o = t;
			for (int i = 0; i < 16 && thing(o) != null && !(thing(o) instanceof Scene.Actor); i++) {
				o = thing(o);
			}
			if (o.follow == null) {
				continue;
			}
			String who = thing(o) instanceof Scene.Actor a ? a.uuid : o.follow;
			double[] at = who == null ? null : raw(o, time);
			if (at != null) {
				var all = BEEN.computeIfAbsent(who, k -> new java.util.TreeMap<>());
				all.put(Math.round(time * 100) / 100.0, at.clone());
				if (all.size() > 20000) {
					all.pollFirstEntry();
				}
			}
		}
	}

	static void forget() {
		BEEN.clear();
	}

	private static double[] been(String who, double time) {
		var all = who == null ? null : BEEN.get(who);
		if (all == null) {
			return null;
		}
		var a = all.floorEntry(time);
		var b = all.ceilingEntry(time);
		if (a == null || b == null) {
			var one = a == null ? b : a;
			return one != null && Math.abs(one.getKey() - time) < 0.1 ? one.getValue() : null;
		}
		double gap = b.getKey() - a.getKey();
		if (gap > 0.6) {
			return time - a.getKey() < 0.1 ? a.getValue() : b.getKey() - time < 0.1 ? b.getValue() : null;
		}
		double k = gap < 1e-9 ? 0 : (time - a.getKey()) / gap;
		double[] out = new double[5];
		for (int i = 0; i < 5; i++) {
			double by = b.getValue()[i] - a.getValue()[i];
			if (i == 3) {
				by = by - 360 * Math.round(by / 360);
			}
			out[i] = a.getValue()[i] + by * k;
		}
		return out;
	}

	/** Its own size times that of what it belongs to. */
	static double scale(Scene.Thing t, double time) {
		double s = value(t, "scale", time);
		Scene.Thing by = t instanceof Scene.Fx f && f.part ? thing(t) : null;
		return by == null || by == t ? s : s * scale(by, time);
	}

	/** Whether it stays in one place for good. */
	static boolean still(Scene.Thing t) {
		for (int i = 0; t != null && i < 16; i++) {
			for (String p : List.of("x", "y", "z", "yaw", "pitch", "roll", "scale")) {
				if (t.props.animated(p)) {
					return false;
				}
			}
			if (t.follow == null) {
				return true;
			}
			t = thing(t);
			if (t instanceof Scene.Actor) {
				return false;
			}
		}
		return false;
	}

	/** x, y, z, yaw, pitch in the world; null = it follows somebody who isn't there. */
	static double[] at(Scene.Thing t, double time) {
		double x = value(t, "x", time);
		double y = value(t, "y", time);
		double z = value(t, "z", time);
		double yaw = value(t, "yaw", time);
		double pitch = value(t, "pitch", time);
		if (t.follow == null) {
			return new double[] {x, y, z, yaw, pitch};
		}
		double[] l = leader(t, time);
		if (l == null) {
			return null;
		}
		double[] d = out(l, x, y, z);
		return new double[] {l[0] + d[0], l[1] + d[1], l[2] + d[2], yaw + l[3], pitch + l[4]};
	}

	/** From the leader's right (-x), up and front (z) to the world's axes. */
	private static double[] out(double[] l, double x, double y, double z) {
		double a = Math.toRadians(l[3]);
		double b = Math.toRadians(l[4]);
		double y2 = y * Math.cos(b) - z * Math.sin(b);
		double z2 = y * Math.sin(b) + z * Math.cos(b);
		return new double[] {x * Math.cos(a) - z2 * Math.sin(a), y2, x * Math.sin(a) + z2 * Math.cos(a)};
	}

	/** A place in the world as the thing's own x, y, z. */
	static double[] own(Scene.Thing t, double[] world) {
		double[] l = leader(t);
		if (l == null) {
			return new double[] {world[0], world[1], world[2]};
		}
		double dx = world[0] - l[0];
		double dy = world[1] - l[1];
		double dz = world[2] - l[2];
		double a = Math.toRadians(l[3]);
		double b = Math.toRadians(l[4]);
		double x = dx * Math.cos(a) + dz * Math.sin(a);
		double z2 = -dx * Math.sin(a) + dz * Math.cos(a);
		return new double[] {x, dy * Math.cos(b) + z2 * Math.sin(b), -dy * Math.sin(b) + z2 * Math.cos(b)};
	}

	/** One of its own axes (0 x, 1 y, 2 z) in the world. */
	static double[] axis(Scene.Thing t, int k) {
		double[] l = leader(t);
		double[] a = {k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0};
		return l == null ? a : out(l, a[0], a[1], a[2]);
	}

	/** Lets it follow somebody (an entity's id), the camera or nobody, without moving it now if it is close. */
	static void follow(Scene.Thing t, String who, double time) {
		double[] was = at(t, time);
		t.follow = who;
		double[] l = leader(t);
		double[] own = {0, t instanceof Scene.Fx f ? StudioEffects.height(f.props) : CAMERA.equals(who) || thing(t) != null || t instanceof Scene.Model ? 0 : 1.2, 0};
		if (was != null && (who == null || l != null && Math.hypot(Math.hypot(was[0] - l[0], was[1] - l[1]), was[2] - l[2]) < 6)) {
			own = own(t, was);
		}
		String[] ids = {"x", "y", "z"};
		for (int i = 0; i < 3; i++) {
			t.props.clear(ids[i]);
			t.props.base.put(ids[i], Math.round(own[i] * 100) / 100.0);
		}
	}
}
