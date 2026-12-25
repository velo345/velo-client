package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The way a clip's camera takes, seen from outside: a glowing ribbon colored by speed with its shadow on the ground, lights
 * running along it, the picture every point sees, and the camera where it is now. The points can be pulled around.
 */
final class GuiPath {

	private static final int SLOW = 0xFF45C8FF;
	private static final int MID = 0xFFB07CFF;
	private static final int FAST = 0xFFFF4F7B;
	private static final double STEP = 1 / 15.0;

	private final StudioGui gui;
	private final GuiPreview pv;
	private final Ui ui;
	private final Canvas c;

	/** Samples: x, y, z, speed, ground. Taken again when a key changes. */
	private double[][] way = new double[0][];
	private double begin;
	private double step;
	private double slowest;
	private double fastest;
	private double length;
	private long made;
	private Item of;

	private double[] start;

	GuiPath(StudioGui gui, GuiPreview pv) {
		this.gui = gui;
		this.pv = pv;
		ui = gui.ui;
		c = gui.c;
	}

	void draw(Item i) {
		if (Studio.camera || !StudioCamera.usesPath(i.clip) || i.clip.tracks.get("cam_x") == null || i.clip.tracks.get("cam_x").keys.isEmpty()) {
			return;
		}
		Target t = StudioGui.tracks(i);
		List<Double> times = t.times("cam_x");
		sample(i, t, times);
		ribbon();
		runners();
		points(i, t, times);
		now(i, t);
	}

	private static double[] at(Target t, double s) {
		return new double[] {t.get(t.param("cam_x"), s), t.get(t.param("cam_y"), s), t.get(t.param("cam_z"), s)};
	}

	private void sample(Item i, Target t, List<Double> times) {
		long h = 17;
		for (String id : GuiPreview.CAM) {
			var track = i.clip.tracks.get(id);
			if (track != null) {
				for (var e : track.keys.entrySet()) {
					h = h * 31 + e.getKey();
					h = h * 31 + Double.hashCode(e.getValue().value);
					h = h * 31 + e.getValue().interp.hashCode();
				}
			}
		}
		h = h * 31 + times.hashCode();
		if (i == of && h == made) {
			return;
		}
		of = i;
		made = h;
		begin = times.get(0);
		double span = times.get(times.size() - 1) - begin;
		int n = (int) Math.min(400, Math.ceil(span / STEP));
		step = n == 0 ? 0 : span / n;
		way = new double[n + 1][];
		length = 0;
		slowest = Double.MAX_VALUE;
		fastest = 0;
		for (int k = 0; k <= n; k++) {
			double[] p = at(t, begin + step * k);
			double v = 0;
			if (k > 0) {
				double[] b = way[k - 1];
				double d = Math.sqrt(Math.pow(p[0] - b[0], 2) + Math.pow(p[1] - b[1], 2) + Math.pow(p[2] - b[2], 2));
				length += d;
				v = d / step;
				slowest = Math.min(slowest, v);
				fastest = Math.max(fastest, v);
			}
			// the ground doesn't need a look at every sample
			double floor = k % 3 == 0 || k == n ? ground(p) : Double.NaN;
			way[k] = new double[] {p[0], p[1], p[2], v, floor};
		}
		if (n > 0) {
			way[0][3] = way[1][3];
		}
	}

	private static double ground(double[] p) {
		double[] hit = StudioWorld.hit(p[0], p[1], p[2], p[0], p[1] - 48, p[2]);
		return hit == null ? Double.NaN : hit[1] + 0.03;
	}

	/** Blue where it's slow, red where it's fast. An even ride is all blue. */
	private int color(double v) {
		double k = fastest - slowest < 0.25 || fastest < slowest * 1.15 ? 0 : (v - slowest) / (fastest - slowest);
		return k < 0.5 ? mix(SLOW, MID, k * 2) : mix(MID, FAST, k * 2 - 1);
	}

	private static int mix(int a, int b, double k) {
		int out = 0;
		for (int s = 0; s < 32; s += 8) {
			out |= (int) Math.round((a >>> s & 0xFF) * (1 - k) + (b >>> s & 0xFF) * k) << s;
		}
		return out;
	}

	private void ribbon() {
		// the shadow with a thread down to it now and then
		double[] low = null;
		for (int k = 0; k < way.length; k++) {
			double[] w = way[k];
			if (k % 3 != 0 && k != way.length - 1) {
				continue;
			}
			double[] g = Double.isNaN(w[4]) ? null : pv.on(w[0], w[4], w[2]);
			if (g != null && low != null) {
				c.line(low[0], low[1], g[0], g[1], Math.max(1.2, Math.min(5, 26 / g[2])), 0x50000000);
			}
			if (g != null && k % 9 == 0) {
				double[] p = pv.on(w[0], w[1], w[2]);
				if (p != null) {
					int col = color(w[3]);
					c.line(p[0], p[1], g[0], g[1], 1, Ui.alpha(col, 0.45), Ui.alpha(col, 0.05));
				}
			}
			low = g;
		}
		double[][] on = new double[way.length][];
		for (int k = 0; k < way.length; k++) {
			on[k] = pv.on(way[k][0], way[k][1], way[k][2]);
		}
		// wide and faint first, the bright core last
		double[] thick = {3.4, 1.9, 1, 0.34};
		double[] alpha = {0.10, 0.20, 1, 0.75};
		for (int pass = 0; pass < 4; pass++) {
			for (int k = 1; k < way.length; k++) {
				double[] a = on[k - 1];
				double[] b = on[k];
				if (a == null || b == null) {
					continue;
				}
				double w = wide((a[2] + b[2]) / 2) * thick[pass];
				int ca = pass == 3 ? 0xFFFFFFFF : color(way[k - 1][3]);
				int cb = pass == 3 ? 0xFFFFFFFF : color(way[k][3]);
				c.line(a[0], a[1], b[0], b[1], w, Ui.alpha(ca, alpha[pass]), Ui.alpha(cb, alpha[pass]));
			}
		}
	}

	private static double wide(double far) {
		return Math.max(1.6, Math.min(6, 34 / Math.max(1, far)));
	}

	/** Lights that ride along as fast as the camera will. */
	private void runners() {
		if (way.length < 3) {
			return;
		}
		double span = step * (way.length - 1);
		int n = (int) Math.max(1, Math.min(24, Math.round(span / 1.2)));
		for (int r = 0; r < n; r++) {
			double k = (ui.now / span + r / (double) n) % 1 * (way.length - 1);
			int a = Math.min(way.length - 2, (int) k);
			double f = k - a;
			double[] w = way[a];
			double[] q = way[a + 1];
			double[] p = pv.on(w[0] + (q[0] - w[0]) * f, w[1] + (q[1] - w[1]) * f, w[2] + (q[2] - w[2]) * f);
			if (p != null) {
				double wide = wide(p[2]);
				c.circle(p[0], p[1], wide * 1.5, Ui.alpha(color(w[3]), 0.35));
				c.circle(p[0], p[1], wide * 0.75, 0xFFFFFFFF);
			}
		}
	}

	private void points(Item i, Target t, List<Double> times) {
		double now = t.now();
		int k = 0;
		for (double s : times) {
			k++;
			double[] w = at(t, s);
			double[] p = pv.on(w);
			if (p == null) {
				continue;
			}
			String id = "cam " + k;
			boolean here = Math.abs(s - now) <= Target.tolerance();
			boolean over = ui.over(p[0] - 9, p[1] - 9, 18, 18);
			boolean hot = over || ui.held(id);
			int col = way.length > 1 ? color(way[(int) Math.min(way.length - 1, Math.round((s - begin) / Math.max(1e-9, step)))][3]) : SLOW;
			if (!here) {
				double far = Math.min(1.1, Math.max(0.45, p[2] * 0.07));
				frustum(w, look(i, t, s, w), t.get(t.param("fov"), s), t.get(t.param("cam_roll"), s), far, hot ? 0xFFFFFFFF : Ui.alpha(col, 0.85), hot ? 0.16 : 0.06);
			}
			c.circle(p[0], p[1], hot ? 11.5 : 9.5, Ui.alpha(col, 0.35));
			c.circle(p[0], p[1], hot ? 8.5 : 7.5, 0xF0141417);
			c.ring(p[0], p[1], hot ? 8.5 : 7.5, 1.4, here ? 0xFFFFFFFF : col);
			c.middle(String.valueOf(k), p[0], p[1], 8, Canvas.Face.BOLD, 0xFFFFFFFF);
			if (over && ui.pressed[0]) {
				start = w;
			}
			boolean held = ui.hold(id, p[0] - 9, p[1] - 9, 18, 18);
			if (held && ui.moved && start != null) {
				pull(t, s);
			} else if (hot) {
				gui.hint = "Point " + k + "  " + time(s - begin) + "  " + String.format(Locale.ROOT, "%.1f blocks/s", speed(s));
			}
			if (ui.held(id) && ui.released[0] && !ui.moved) {
				Studio.seek(t.toProject(s));
				gui.thing = "camera";
			}
		}
	}

	/** Sideways and up in the plane that faces the viewer, or with Shift along the floor. */
	private void pull(Target t, double s) {
		double[] a;
		double[] b;
		if (ui.shift) {
			a = pv.floor(start, ui.grabX, ui.grabY);
			b = pv.floor(start, ui.mx, ui.my);
		} else {
			a = pv.across(start, ui.grabX, ui.grabY);
			b = pv.across(start, ui.mx, ui.my);
		}
		if (a == null || b == null) {
			return;
		}
		double[] to = {start[0] + b[0] - a[0], start[1] + b[1] - a[1], start[2] + b[2] - a[2]};
		for (int k = 0; k < 3; k++) {
			String id = GuiPreview.CAM[k];
			double key = t.near(id, s);
			if (!Double.isNaN(key)) {
				String ease = t.ease(id, key);
				t.put(id, key, Math.round(to[k] * 1000) / 1000.0);
				if (ease != null) {
					t.ease(id, key, ease);
				}
			}
		}
		ui.changed = true;
		gui.hint = String.format(Locale.ROOT, "%.1f  %.1f  %.1f", to[0], to[1], to[2]);
	}

	private double speed(double s) {
		return way.length < 2 ? 0 : way[(int) Math.max(0, Math.min(way.length - 1, Math.round((s - begin) / step)))][3];
	}

	private static String time(double s) {
		return String.format(Locale.ROOT, "%.1f s", s);
	}

	/** Yaw and pitch at a moment. */
	private static double[] look(Item i, Target t, double s, double[] w) {
		if (!"Path".equals(StudioCamera.view(i.clip))) {
			double[] who = StudioCamera.subject(StudioCamera.target(i.clip), Studio.partial());
			if (who != null) {
				double x = who[0] - w[0];
				double y = who[1] + t.get(t.param("view_aim"), s) - w[1];
				double z = who[2] - w[2];
				return new double[] {Math.toDegrees(Math.atan2(-x, z)), -Math.toDegrees(Math.atan2(y, Math.hypot(x, z)))};
			}
		}
		return new double[] {t.get(t.param("cam_yaw"), s), t.get(t.param("cam_pitch"), s)};
	}

	private void now(Item i, Target t) {
		double s = t.now();
		double[] w = at(t, s);
		double[] p = pv.on(w);
		if (p == null) {
			return;
		}
		double far = Math.min(2.6, Math.max(0.9, p[2] * 0.15));
		frustum(w, look(i, t, s, w), t.get(t.param("fov"), s), t.get(t.param("cam_roll"), s), far, ui.accent, 0.2);
		c.circle(p[0], p[1], 12, Ui.alpha(ui.accent, 0.3));
		c.circle(p[0], p[1], 9.5, ui.accent);
		c.icon("camera", p[0], p[1], 10, ui.onAccent);
		if (length > 0.5) {
			String l = String.format(Locale.ROOT, "%.0f blocks  %s  %.1f/s", length, time(step * (way.length - 1)), speed(s));
			double wide = c.width(l, 8, Canvas.Face.MONO) + 12;
			c.round(p[0] - wide / 2, p[1] + 15, wide, 14, 5, 0xC0101014);
			c.middle(l, p[0], p[1] + 22, 8, Canvas.Face.MONO, 0xFFFFFFFF);
		}
	}

	/** The pyramid of what a camera sees, with a mark on top. */
	private void frustum(double[] w, double[] look, double fov, double roll, double far, int col, double fill) {
		double yaw = Math.toRadians(look[0]);
		double pitch = Math.toRadians(look[1]);
		double[] f = {-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
		double[] r = {-Math.cos(yaw), 0, -Math.sin(yaw)};
		double[] u = {r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
		double a = Math.toRadians(roll);
		double h = Math.tan(Math.toRadians(Math.max(10, Math.min(130, fov))) / 2) * far;
		double b = h * Studio.project.width / Studio.project.height;
		double k = Math.min(1, far * 1.1 / Math.max(h, b)); // a very wide view keeps its shape, not its size
		double[][] q = new double[5][];
		double[][] in = {{-1, 1}, {1, 1}, {1, -1}, {-1, -1}, {0, 1.45}};
		for (int n = 0; n < 5; n++) {
			double x = in[n][0] * b * k;
			double y = in[n][1] * h * k;
			double rx = x * Math.cos(a) - y * Math.sin(a);
			double ry = x * Math.sin(a) + y * Math.cos(a);
			q[n] = pv.on(w[0] + f[0] * far + r[0] * rx + u[0] * ry, w[1] + f[1] * far + r[1] * rx + u[1] * ry, w[2] + f[2] * far + r[2] * rx + u[2] * ry);
			if (q[n] == null) {
				return;
			}
		}
		double[] p = pv.on(w);
		if (p == null) {
			return;
		}
		c.corners(new double[] {q[0][0], q[0][1], q[1][0], q[1][1], q[2][0], q[2][1], q[3][0], q[3][1]}, Ui.alpha(col, fill));
		for (int n = 0; n < 4; n++) {
			double[] e = q[(n + 1) % 4];
			c.line(p[0], p[1], q[n][0], q[n][1], 1.1, Ui.alpha(col, 0.35), Ui.alpha(col, 0.9));
			c.line(q[n][0], q[n][1], e[0], e[1], 1.6, col);
		}
		// which way is up
		c.line(q[4][0], q[4][1], q[0][0] * 0.7 + q[1][0] * 0.3, q[0][1] * 0.7 + q[1][1] * 0.3, 1.4, col);
		c.line(q[4][0], q[4][1], q[0][0] * 0.3 + q[1][0] * 0.7, q[0][1] * 0.3 + q[1][1] * 0.7, 1.4, col);
	}
}
