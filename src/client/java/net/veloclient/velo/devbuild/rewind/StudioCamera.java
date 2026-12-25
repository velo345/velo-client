package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.entity.Entity;

import java.util.List;
import java.util.UUID;

/**
 * What a clip is filmed with: a path of keyframes, a camera that goes with somebody (behind, in front, orbiting, through
 * their eyes) or a path that keeps somebody in view. Everything comes out of the clip's own tick, never out of real time,
 * so the export shows exactly what the preview showed.
 */
final class StudioCamera {

	/** Clip.view: null picks the path when there is one and "Behind" otherwise. */
	static final List<String> VIEWS = List.of("Behind", "In front", "Side", "Orbit", "Top", "Eyes", "Path", "Path, looking at");

	private StudioCamera() {
	}

	private static boolean has(RewindEdits.Clip c, String id) {
		RewindEdits.Track t = c.tracks.get(id);
		return t != null && t.active();
	}

	static boolean path(RewindEdits.Clip c) {
		return has(c, "cam_x") || has(c, "cam_y") || has(c, "cam_z");
	}

	static String view(RewindEdits.Clip c) {
		return c.view != null && VIEWS.contains(c.view) ? c.view : path(c) ? "Path" : "Behind";
	}

	static boolean usesPath(RewindEdits.Clip c) {
		return view(c).startsWith("Path");
	}

	/** Who the camera goes with: the picked one, else who recorded it. */
	static UUID target(RewindEdits.Clip c) {
		if (c.viewOf != null) {
			try {
				return UUID.fromString(c.viewOf);
			} catch (IllegalArgumentException ignored) {
			}
		}
		RewindPlayer p = RewindPlayer.current();
		return p == null ? null : p.replaySelfUuid();
	}

	/** Whether the world is seen through the clip's camera now (else the viewer flies freely). */
	static boolean looking() {
		return Studio.camera || StudioExport.active();
	}

	/** Through somebody's eyes: they themselves aren't drawn. */
	static boolean hides(Entity e) {
		if (Studio.project == null || !looking()) {
			return false;
		}
		RewindPlayer p = RewindPlayer.current();
		return p != null && "Eyes".equals(view(p.edits.clip())) && e.getUuid().equals(target(p.edits.clip()));
	}

	static double value(RewindEdits.Clip c, String id, double tick) {
		Double v = c.value(id, tick);
		return v != null ? v : RewindEdits.property(id).def();
	}

	// Smoothed target, by tick
	private static double lastTick = Double.NaN;
	private static UUID lastOf;
	private static RewindEdits.Clip lastClip;
	private static double[] soft;
	private static double[] last;

	/** Eye x, y, z, yaw, pitch or null for the free viewer. */
	static double[] view(RewindPlayer p, double tick, float partial) {
		if (!looking() || !StudioWorld.here()) {
			return null;
		}
		RewindEdits.Clip c = p.edits.clip();
		String view = view(c);
		double[] out;
		if (view.equals("Path")) {
			double[] v = StudioWorld.viewer(partial);
			out = new double[] {or(c, "cam_x", tick, v[0]), or(c, "cam_y", tick, v[1]), or(c, "cam_z", tick, v[2]),
					or(c, "cam_yaw", tick, v[3]), or(c, "cam_pitch", tick, v[4])};
		} else {
			out = with(c, view, tick, partial);
		}
		if (out == null) {
			return last; // out of the recording's range for now: the camera stays as it was
		}
		double shake = value(c, "cam_shake", tick);
		if (shake > 0) {
			double s = tick / 20 * value(c, "cam_shake_speed", tick);
			out[0] += noise(s, 1) * shake * 0.12;
			out[1] += noise(s, 2) * shake * 0.12;
			out[2] += noise(s, 3) * shake * 0.12;
			out[3] += noise(s, 4) * shake * 2.2;
			out[4] += noise(s, 5) * shake * 1.8;
		}
		last = out.clone();
		double[] push = Studio.push();
		return push == null ? out : pushed(out, push, target(c), partial);
	}

	// What a transition does to the camera: Transition.CAMERA
	private static double[] pushed(double[] at, double[] m, UUID of, float partial) {
		double[] out = at.clone();
		double yaw = Math.toRadians(out[3]);
		double pitch = Math.toRadians(out[4]);
		if (m[6] != 0) {
			double[] s = subject(of, partial);
			if (s == null) {
				s = new double[] {out[0] - Math.sin(yaw) * 6, out[1], out[2] + Math.cos(yaw) * 6};
			}
			double a = Math.toRadians(m[6]);
			double dx = out[0] - s[0];
			double dz = out[2] - s[2];
			out[0] = s[0] + dx * Math.cos(a) - dz * Math.sin(a);
			out[2] = s[2] + dx * Math.sin(a) + dz * Math.cos(a);
			out[3] += m[6];
			yaw += a;
		}
		out[0] += -Math.sin(yaw) * Math.cos(pitch) * m[3] - Math.cos(yaw) * m[5];
		out[1] += -Math.sin(pitch) * m[3] + m[4];
		out[2] += Math.cos(yaw) * Math.cos(pitch) * m[3] - Math.sin(yaw) * m[5];
		out[3] += m[0];
		out[4] += m[1];
		return out;
	}

	/** The middle of somebody. */
	static double[] subject(UUID of, float partial) {
		Entity e = StudioWorld.find(of);
		if (e == null) {
			return null;
		}
		double[] at = StudioWorld.pos(e, partial);
		return new double[] {at[0], at[1] + StudioWorld.height(e) * 0.5, at[2]};
	}

	private static double or(RewindEdits.Clip c, String id, double tick, double other) {
		Double v = c.value(id, tick);
		return v == null ? other : v;
	}

	private static double[] with(RewindEdits.Clip c, String view, double tick, float partial) {
		UUID of = target(c);
		Entity e = StudioWorld.find(of);
		if (e == null) {
			return null;
		}
		double[] at = StudioWorld.pos(e, partial);
		double[] look = StudioWorld.look(e, partial);
		if (view.equals("Eyes")) {
			return new double[] {at[0], at[1] + StudioWorld.eye(e), at[2], look[0], Math.max(-90, Math.min(90, look[1]))};
		}
		at[1] += Math.min(1.6, StudioWorld.height(e) * 0.7);
		double yaw;
		if (StudioWorld.living(e)) {
			yaw = look[0];
		} else {
			double[] v = StudioWorld.velocity(e);
			yaw = v[0] * v[0] + v[2] * v[2] > 1e-4 ? Math.toDegrees(Math.atan2(-v[0], v[2])) : soft != null ? soft[3] : 0;
		}
		// it follows softly: how far it catches up only depends on the ticks that passed
		double passed = tick - lastTick;
		if (soft == null || !of.equals(lastOf) || lastClip != c || Double.isNaN(passed) || passed < 0 || passed > 6) {
			soft = new double[] {at[0], at[1], at[2], yaw};
		} else {
			double k = 1 - Math.exp(-passed / Math.max(0.05, 4 * value(c, "view_smooth", tick)));
			for (int i = 0; i < 3; i++) {
				soft[i] += (at[i] - soft[i]) * k;
			}
			soft[3] += (((yaw - soft[3]) % 360 + 540) % 360 - 180) * k;
		}
		lastTick = tick;
		lastOf = of;
		lastClip = c;
		double x = soft[0];
		double y = soft[1] + value(c, "view_aim", tick);
		double z = soft[2];
		double[] cam;
		if (view.equals("Path, looking at")) {
			double[] v = StudioWorld.viewer(partial);
			cam = new double[] {or(c, "cam_x", tick, v[0]), or(c, "cam_y", tick, v[1]), or(c, "cam_z", tick, v[2])};
		} else {
			double turn = value(c, "view_turn", tick);
			double around = switch (view) {
				case "In front" -> soft[3] + 180;
				case "Side" -> soft[3] + 90;
				case "Orbit" -> 0;
				default -> soft[3];
			} + turn;
			if (view.equals("Orbit")) {
				around += tick / 20 * value(c, "view_spin", tick);
			}
			double r = Math.toRadians(around);
			double dist = value(c, "view_dist", tick);
			double up = value(c, "view_height", tick);
			double side = value(c, "view_side", tick);
			if (view.equals("Top")) {
				up += dist;
				dist = 0.35;
			}
			cam = new double[] {x + Math.sin(r) * dist - Math.cos(r) * side, y + up, z - Math.cos(r) * dist - Math.sin(r) * side};
			// over the shoulder the view goes past it, not at it
			x -= Math.cos(r) * side;
			z -= Math.sin(r) * side;
			double[] hit = StudioWorld.hit(at[0], at[1], at[2], cam[0], cam[1], cam[2]);
			if (hit != null) {
				double bx = at[0] - hit[0];
				double by = at[1] - hit[1];
				double bz = at[2] - hit[2];
				double n = Math.max(1e-3, Math.sqrt(bx * bx + by * by + bz * bz));
				double back = Math.min(0.35, n);
				cam = new double[] {hit[0] + bx / n * back, hit[1] + by / n * back, hit[2] + bz / n * back};
			}
		}
		double dx = x - cam[0];
		double dy = y - cam[1];
		double dz = z - cam[2];
		return new double[] {cam[0], cam[1], cam[2], Math.toDegrees(Math.atan2(-dx, dz)), -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))};
	}

	private static double noise(double x, int seed) {
		double i = Math.floor(x);
		double f = x - i;
		f = f * f * (3 - 2 * f);
		return (rnd((long) i, seed) * (1 - f) + rnd((long) i + 1, seed) * f) * 2 - 1;
	}

	private static double rnd(long i, int seed) {
		long h = i * 0x9E3779B97F4A7C15L + seed * 0xC2B2AE3D27D4EB4FL;
		h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
		h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
		return ((h ^ h >>> 31) >>> 11) / (double) (1L << 53);
	}
}
//?}
