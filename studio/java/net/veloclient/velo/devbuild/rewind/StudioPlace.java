package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Scene;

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

	/** x, y, z, yaw, pitch of what it follows; null = nothing, or it isn't there. */
	static double[] leader(Scene.Thing t) {
		if (t.follow == null) {
			return null;
		}
		if (CAMERA.equals(t.follow)) {
			return StudioWorld.camera();
		}
		try {
			var e = StudioWorld.find(UUID.fromString(t.follow));
			if (e == null) {
				return null;
			}
			double[] p = StudioWorld.pos(e, Studio.partial());
			return new double[] {p[0], p[1], p[2], StudioWorld.bodyYaw(e, Studio.partial()), 0};
		} catch (IllegalArgumentException e) {
			return null;
		}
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
		double[] l = leader(t);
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
		double[] own = {0, CAMERA.equals(who) ? 0 : 1.2, 0};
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
