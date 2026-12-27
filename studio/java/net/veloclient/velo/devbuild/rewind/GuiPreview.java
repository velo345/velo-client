package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.util.Keys;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Lamps;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Poses;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The picture in the middle with everything that can be pulled in it, and the transport bar below. */
final class GuiPreview {

	static final String[] CAM = {"cam_x", "cam_y", "cam_z", "cam_yaw", "cam_pitch"};
	private static final int[] AXIS = {0xFFFF5D5D, 0xFF7BE36B, 0xFF5D9BFF};
	private static final double BAR = 30;

	private final StudioGui gui;
	private final Ui ui;
	private final Canvas c;
	private final GuiPath path;
	/** The frame on the window. */
	private double fx;
	private double fy;
	private double fw;
	private double fh;
	private boolean safe;
	private boolean handles = true;

	/** Flying: eye and direction. */
	private double[] fly;
	private double flown;
	private double speed = 8;
	private long speedAt;
	private boolean freed;

	/** Values when a drag began. */
	private final Map<String, Double> from = new HashMap<>();
	private double[] grab;
	private int wasPlaying;

	GuiPreview(StudioGui gui) {
		this.gui = gui;
		ui = gui.ui;
		c = gui.c;
		path = new GuiPath(gui, this);
	}

	boolean flying() {
		return fly != null && ui.down[1];
	}

	void draw(double x, double y, double w, double h, boolean full) {
		StudioProject p = Studio.project;
		double bar = full ? 0 : BAR;
		double pad = full ? 0 : 10;
		double aw = w - pad * 2;
		double ah = h - bar - pad * 2 + (full ? 0 : 4);
		double aspect = p.width / (double) p.height;
		fw = Math.min(aw, ah * aspect);
		fh = fw / aspect;
		fx = Math.round((x + (w - fw) / 2) / c.pixel()) * c.pixel();
		fy = Math.round((y + pad + (ah - fh) / 2) / c.pixel()) * c.pixel();
		Studio.view = new double[] {fx / c.w, fy / c.h, fw / c.w, fh / c.h};
		boolean glass = ui.glass && !full;
		double r = Math.min(8, ui.round);
		Studio.viewRadius = glass ? r / c.h : -1;
		if (glass) {
			c.outline(fx, fy, fw, fh, r, c.pixel(), 0x30FFFFFF);
		} else {
			int back = full ? 0xFF000000 : Ui.BG;
			c.rect(x, y, w, fy - y, back);
			c.rect(x, fy + fh, w, y + h - fy - fh, back);
			c.rect(x, fy, fx - x, fh, back);
			c.rect(fx + fw, fy, x + w - fx - fw, fh, back);
		}
		if (!full && !glass) {
			c.outline(fx - 1, fy - 1, fw + 2, fh + 2, 1, 1, Ui.LINE);
		}
		if (Studio.playing) {
			Studio.camera = true;
			freed = false;
		}
		c.clip(x, y, w, h - bar);
		if (p.items.isEmpty()) {
			empty(x + w / 2, fy + fh / 2);
		} else {
			fly(x, y, w, h - bar);
			if (safe) {
				safe();
			}
			if (!Studio.playing && handles && !StudioExport.active() && !flying()) {
				if (gui.space == StudioGui.SCENE || gui.space == StudioGui.ANIMATE) {
					scene();
				} else {
					flat();
				}
			}
			String trouble = Studio.trouble();
			if (trouble != null) {
				c.icon("rewind", fx + fw / 2, fy + fh / 2 - 16, 24, Ui.DIM);
				c.middle(trouble, fx + fw / 2, fy + fh / 2 + 10, 11, Canvas.Face.BOLD, Ui.TEXT);
			} else if (Studio.waiting) {
				loading();
			}
			if (freed && fly != null && !full) {
				freeBar();
			}
		}
		c.unclip();
		drop();
		if (full) {
			fullBar(w, h);
		} else {
			transport(x, y + h - BAR, w);
		}
	}

	private void empty(double cx, double cy) {
		c.icon("video", cx, cy - 26, 26, Ui.alpha(Ui.DIM, 0.8));
		c.middle("Nothing here yet", cx, cy - 2, 13, Canvas.Face.TITLE, Ui.TEXT);
		c.middle("Drag recordings, videos, pictures or music into the window", cx, cy + 15, 9, Canvas.Face.TEXT, Ui.SOFT);
		if (ui.button("empty add", "plus", "Add", cx - 38, cy + 29, 76, 21, true, true)) {
			gui.addMenu(cx - 38, cy + 52);
		}
	}

	private void loading() {
		double a = ui.now * 5;
		double cx = fx + fw - 20;
		double cy = fy + 20;
		c.circle(cx, cy, 12, 0xA0101014);
		for (int i = 0; i < 8; i++) {
			double q = a + i * Math.PI / 4;
			c.circle(cx + Math.cos(q) * 6, cy + Math.sin(q) * 6, 1.3, Ui.alpha(0xFFFFFFFF, (i + 1) / 8.0));
		}
	}

	private void safe() {
		int col = 0x70FFFFFF;
		for (double k : new double[] {0.05, 0.1}) {
			c.outline(fx + fw * k, fy + fh * k, fw * (1 - 2 * k), fh * (1 - 2 * k), 0, 0.8, col);
		}
		for (int i = 1; i < 3; i++) {
			c.rect(fx + fw * i / 3, fy, 0.7, fh, 0x40FFFFFF);
			c.rect(fx, fy + fh * i / 3, fw, 0.7, 0x40FFFFFF);
		}
	}

	/** Something from the library let go over the picture. */
	private void drop() {
		if (gui.payload == null || !ui.in(fx, fy, fw, fh)) {
			return;
		}
		c.outline(fx, fy, fw, fh, 3, 2, ui.accent);
		if (ui.released[0]) {
			Object what = gui.payload;
			gui.dropAt(what, Studio.time, gui.payloadKind() == Kind.REWIND, 1);
		}
	}

	// ---- flying ----

	private void fly(double x, double y, double w, double h) {
		boolean can = StudioWorld.here() && !Studio.playing && gui.sceneItem() != null && !StudioExport.active() && !ui.popup();
		if (!can) {
			fly = null;
			if (freed && !ui.popup()) {
				// nothing holds the free view any more (another clip, no world): the clip's camera takes over
				freed = false;
				Studio.camera = true;
			}
			return;
		}
		if (ui.pressed[1] && ui.over(x, y, w, h)) {
			flown = 0;
			if (Studio.camera || fly == null) {
				double[] v = StudioWorld.camera();
				fly = v == null ? StudioWorld.viewer(1) : v.clone();
			}
			return;
		}
		if (fly == null) {
			return;
		}
		if (ui.down[1] && flown >= 0) {
			double dx = ui.mx - ui.lastX;
			double dy = ui.my - ui.lastY;
			double[] move = {key(Keys.letter('D')) - key(Keys.letter('A')), key(Keys.SPACE) - key(Keys.LEFT_SHIFT), key(Keys.letter('W')) - key(Keys.letter('S'))};
			boolean moving = move[0] != 0 || move[1] != 0 || move[2] != 0;
			flown += Math.abs(dx) + Math.abs(dy) + (moving ? 10 : 0);
			double wheel = ui.wheel(x, y, w, h);
			if (wheel != 0) {
				speed = Math.max(0.5, Math.min(120, speed * Math.pow(1.2, wheel)));
				speedAt = System.currentTimeMillis();
			}
			if (flown > 3) {
				if (Studio.camera) {
					Studio.camera = false;
					Studio.touch();
				}
				freed = true;
				fly[3] += dx * 0.3;
				fly[4] = Math.max(-90, Math.min(90, fly[4] + dy * 0.3));
				double yaw = Math.toRadians(fly[3]);
				double pitch = Math.toRadians(fly[4]);
				double s = speed * ui.dt * (ui.ctrl ? 4 : 1);
				double[] f = {-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
				double[] r = {-Math.cos(yaw), 0, -Math.sin(yaw)};
				for (int i = 0; i < 3; i++) {
					fly[i] += (f[i] * move[2] + r[i] * move[0] + (i == 1 ? move[1] : 0)) * s;
				}
			}
		}
		if (freed) {
			StudioWorld.moveViewer(fly[0], fly[1], fly[2], fly[3], fly[4]);
		}
		if (ui.released[1]) {
			if (flown >= 0 && flown <= 3) {
				menu();
			} else if (freed && Target.auto && gui.space == StudioGui.SCENE && "camera".equals(gui.thing)) {
				cameraKey();
			}
			flown = -1;
		}
		if (System.currentTimeMillis() - speedAt < 900) {
			String t = String.format(java.util.Locale.ROOT, "%.1f blocks a second", speed);
			c.round(fx + fw / 2 - 55, fy + 12, 110, 18, 6, 0xC0101014);
			c.middle(t, fx + fw / 2, fy + 21, 9, Canvas.Face.TEXT, Ui.TEXT);
		}
	}

	private static double key(int k) {
		return Keys.isKeyDown(k) ? 1 : 0;
	}

	private void freeBar() {
		double w = 226;
		double x = fx + fw / 2 - w / 2;
		double y = fy + fh - 30;
		c.shadow(x, y, w, 23, 8, 0x60000000);
		c.round(x, y, w, 23, 7, 0xE6141417);
		if (ui.button("free key", "key_on", "Camera point here", x + 3, y + 3, 112, 17, true, true)) {
			cameraKey();
		}
		if (ui.button("free back", "camera", "Back to camera", x + 118, y + 3, 105, 17, false, true)) {
			back();
		}
	}

	private void back() {
		freed = false;
		fly = null;
		Studio.camera = true;
		Studio.touch();
	}

	/** Writes where the preview looks from into the camera path. */
	void cameraKey() {
		Item i = gui.sceneItem();
		double[] v = freed && fly != null ? fly : StudioWorld.here() ? StudioWorld.camera() : null;
		if (i == null || v == null) {
			return;
		}
		Target t = StudioGui.tracks(i);
		double now = t.now();
		boolean first = i.clip.track("cam_x").keys.isEmpty();
		for (int k = 0; k < 5; k++) {
			double n = v[k];
			if (k == 3 && !first) {
				// the short way round from the point before
				double was = t.get(t.param(CAM[3]), now);
				n = was + ((n - was) % 360 + 540) % 360 - 180;
			}
			t.put(CAM[k], now, Math.round(n * 1000) / 1000.0);
		}
		if (!StudioCamera.view(i.clip).startsWith("Path")) {
			i.clip.view = "Path";
		}
		ui.changed = true;
		int n = i.clip.track("cam_x").keys.size();
		Studio.say(n == 1 ? "First camera point. Move the playhead, fly on, set the next." : n + " camera points");
		back();
	}

	private void menu() {
		List<Ui.Entry> l = new ArrayList<>();
		double[] at = ground();
		if (gui.space == StudioGui.EDIT || gui.space == StudioGui.COLOR) {
			Item i = bound(ui.mx, ui.my);
			if (i != null) {
				gui.select(i);
				gui.clipMenu(i, ui.mx, ui.my, Studio.time);
				return;
			}
		}
		l.add(Ui.Entry.of("key_on", "Camera point here", this::cameraKey));
		if (freed) {
			l.add(Ui.Entry.of("camera", "Back to the camera", this::back));
		}
		l.add(Ui.Entry.gap());
		if (at != null) {
			l.add(Ui.Entry.of("title", "3D text here", () -> place(at, "text")));
			l.add(Ui.Entry.of("light", "Light here", () -> place(at, "light")));
			l.add(Ui.Entry.of("model", "3D model here..", () -> place(at, "model")));
			l.add(Ui.Entry.of("fx", "Effect here", () -> place(at, "effect")));
			l.add(Ui.Entry.of("mob", "Mob or player here..", () -> place(at, "actor")));
			l.add(Ui.Entry.of("cube", "Build here..", () -> place(at, "build")));
		}
		String[] who = entity(ui.mx, ui.my);
		if (who != null) {
			l.add(Ui.Entry.gap());
			l.add(Ui.Entry.of("person", "Animate " + who[1], () -> {
				gui.go(StudioGui.ANIMATE);
				gui.library.pickActor(who[0], who[1]);
			}));
			l.add(Ui.Entry.of("target", "Camera follows " + who[1], () -> {
				Item i = gui.sceneItem();
				i.clip.viewOf = who[0];
				if (StudioCamera.view(i.clip).equals("Path")) {
					i.clip.view = "Behind";
				}
				ui.changed = true;
				back();
			}));
		}
		ui.menu(ui.mx, ui.my, l);
	}

	private void place(double[] at, String what) {
		gui.go(StudioGui.SCENE);
		gui.library.add(what, at);
	}

	// ---- flat things: texts, pictures, videos ----

	private double px(double u) {
		return fx + u * fw;
	}

	private double py(double v) {
		return fy + v * fh;
	}

	private Item bound(double mx, double my) {
		for (int k = Studio.BOUNDS.size() - 1; k >= 0; k--) {
			Studio.Bound b = Studio.BOUNDS.get(k);
			if (inside(b, mx, my) && Items.param(b.item().kind, "x") != null) {
				return Studio.project.item(b.item().id);
			}
		}
		return null;
	}

	private boolean inside(Studio.Bound b, double mx, double my) {
		double a = Math.toRadians(-b.rot());
		double dx = mx - px(b.x());
		double dy = my - py(b.y());
		double rx = dx * Math.cos(a) - dy * Math.sin(a);
		double ry = dx * Math.sin(a) + dy * Math.cos(a);
		return Math.abs(rx) <= Math.max(6, b.w() * fh / 2) && Math.abs(ry) <= Math.max(6, b.h() * fh / 2);
	}

	private void flat() {
		// writing right in the picture is started with a double click
		List<Studio.Bound> picked = new ArrayList<>();
		for (Studio.Bound b : Studio.BOUNDS) {
			if (gui.selected.contains(b.item().id) && Items.param(b.item().kind, "x") != null) {
				picked.add(b);
			}
		}
		if (picked.size() == 1) {
			corners(picked.get(0));
		}
		String id = "pv move";
		if (ui.pressed[0] && ui.active == null && ui.over(fx, fy, fw, fh)) {
			Item i = bound(ui.mx, ui.my);
			if (i != null && !gui.selected.contains(i.id)) {
				if (!ui.shift) {
					gui.selected.clear();
				}
				gui.select(i);
			} else if (i == null) {
				gui.select(null);
			}
			from.clear();
			for (Item s : gui.items()) {
				if (Items.param(s.kind, "x") != null) {
					Target t = StudioGui.props(s);
					from.put(s.id + "x", t.get(t.param("x"), t.now()));
					from.put(s.id + "y", t.get(t.param("y"), t.now()));
				}
			}
			if (i != null && ui.doubled && i.kind == Kind.TEXT && i.captions == null) {
				gui.go(StudioGui.EDIT);
				ui.type("text " + i.id, i.text.text);
			}
		}
		if (ui.hold(id, fx, fy, fw, fh) && ui.moved && !from.isEmpty()) {
			double dx = (ui.mx - ui.grabX) / fw;
			double dy = (ui.my - ui.grabY) / fh;
			if (ui.shift) {
				if (Math.abs(dx) * fw > Math.abs(dy) * fh) {
					dy = 0;
				} else {
					dx = 0;
				}
			}
			List<Item> l = gui.items();
			if (!l.isEmpty() && !ui.ctrl && from.containsKey(l.get(0).id + "x")) {
				double nx = from.get(l.get(0).id + "x") + dx;
				double ny = from.get(l.get(0).id + "y") + dy;
				if (Math.abs(nx) * fw < 5) {
					dx -= nx;
					c.rect(fx + fw / 2 - 0.5, fy, 1, fh, ui.accent);
				}
				if (Math.abs(ny) * fh < 5) {
					dy -= ny;
					c.rect(fx, fy + fh / 2 - 0.5, fw, 1, ui.accent);
				}
			}
			for (Item s : l) {
				if (from.containsKey(s.id + "x")) {
					Target t = StudioGui.props(s);
					t.set(t.param("x"), round(from.get(s.id + "x") + dx, 1e4));
					t.set(t.param("y"), round(from.get(s.id + "y") + dy, 1e4));
					ui.changed = true;
				}
			}
		}
		for (Studio.Bound b : picked) {
			frame(b, ui.accent, 1.3);
		}
		if (ui.active == null) {
			Item over = ui.over(fx, fy, fw, fh) ? bound(ui.mx, ui.my) : null;
			if (over != null && !gui.selected.contains(over.id)) {
				for (Studio.Bound b : Studio.BOUNDS) {
					if (b.item().id.equals(over.id)) {
						frame(b, 0x90FFFFFF, 1);
					}
				}
			}
		}
	}

	private static double round(double v, double by) {
		return Math.round(v * by) / by;
	}

	private double[] corner(Studio.Bound b, double sx, double sy) {
		double a = Math.toRadians(b.rot());
		double x = b.w() * fh / 2 * sx;
		double y = b.h() * fh / 2 * sy;
		return new double[] {px(b.x()) + x * Math.cos(a) - y * Math.sin(a), py(b.y()) + x * Math.sin(a) + y * Math.cos(a)};
	}

	private void frame(Studio.Bound b, int col, double thick) {
		double[][] p = {corner(b, -1, -1), corner(b, 1, -1), corner(b, 1, 1), corner(b, -1, 1)};
		for (int i = 0; i < 4; i++) {
			double[] q = p[(i + 1) % 4];
			c.line(p[i][0], p[i][1], q[0], q[1], thick, col);
		}
	}

	private void corners(Studio.Bound b) {
		Item i = Studio.project.item(b.item().id);
		if (i == null) {
			return;
		}
		Target t = StudioGui.props(i);
		Param scale = t.param("scale");
		Param rot = t.param("rot");
		double cx = px(b.x());
		double cy = py(b.y());
		if (rot != null) {
			double[] top = corner(b, 0, -1);
			double a = Math.toRadians(b.rot());
			double hx = top[0] + Math.sin(a) * 18;
			double hy = top[1] - Math.cos(a) * 18;
			c.line(top[0], top[1], hx, hy, 1.2, ui.accent);
			boolean first = ui.pressed[0] && ui.over(hx - 7, hy - 7, 14, 14);
			if (first) {
				from.put("rot", t.get(rot, t.now()));
				from.put("angle", Math.toDegrees(Math.atan2(ui.my - cy, ui.mx - cx)));
			}
			if (ui.hold("pv rot", hx - 7, hy - 7, 14, 14) && ui.moved) {
				double now = Math.toDegrees(Math.atan2(ui.my - cy, ui.mx - cx));
				double by = ((now - from.get("angle")) % 360 + 540) % 360 - 180;
				double v = from.get("rot") + by;
				double near = Math.round(v / 45) * 45;
				v = ui.shift ? Math.round(v / 15) * 15 : !ui.ctrl && Math.abs(v - near) < 3 ? near : v;
				t.set(rot, round(v, 10));
				ui.changed = true;
				gui.hint = Math.round(v) + "°";
			}
			dot(hx, hy, 4, ui.held("pv rot") || ui.over(hx - 7, hy - 7, 14, 14));
		}
		if (scale != null) {
			for (int k = 0; k < 4; k++) {
				double[] p = corner(b, k == 0 || k == 3 ? -1 : 1, k < 2 ? -1 : 1);
				String id = "pv scale" + k;
				if (ui.pressed[0] && ui.over(p[0] - 6, p[1] - 6, 12, 12)) {
					from.put("scale", t.get(scale, t.now()));
					from.put("far", Math.max(4, Math.hypot(ui.mx - cx, ui.my - cy)));
				}
				if (ui.hold(id, p[0] - 6, p[1] - 6, 12, 12) && ui.moved) {
					double v = Math.max(0.01, from.get("scale") * Math.hypot(ui.mx - cx, ui.my - cy) / from.get("far"));
					if (!ui.ctrl && Math.abs(v - 1) < 0.02) {
						v = 1;
					}
					t.set(scale, round(scale.clamp(v), 1000));
					ui.changed = true;
					gui.hint = Math.round(v * 100) + " %";
				}
				dot(p[0], p[1], 3.6, ui.held(id) || ui.over(p[0] - 6, p[1] - 6, 12, 12));
			}
		}
	}

	private void dot(double x, double y, double r, boolean hot) {
		c.circle(x, y, r + (hot ? 2 : 1), 0xC0000000);
		c.circle(x, y, r + (hot ? 1 : 0), hot ? ui.accent : 0xFFFFFFFF);
	}

	// ---- the scene ----

	double[] on(double[] p) {
		return p == null ? null : on(p[0], p[1], p[2]);
	}

	/** A place in the world on the window: x, y, how far; null behind the camera. */
	double[] on(double x, double y, double z) {
		double[] q = StudioWorld.project(x, y, z);
		return q == null ? null : new double[] {px(q[0]), py(q[1]), q[2]};
	}

	private double[] ray(double mx, double my) {
		return StudioWorld.ray((mx - fx) / fw, (my - fy) / fh);
	}

	/** The block the mouse is on. */
	private double[] ground() {
		double[] r = ray(ui.mx, ui.my);
		if (r == null) {
			return null;
		}
		double[] h = StudioWorld.hit(r[0], r[1], r[2], r[0] + r[3] * 160, r[1] + r[4] * 160, r[2] + r[5] * 160);
		return h != null ? h : new double[] {r[0] + r[3] * 8, r[1] + r[4] * 8, r[2] + r[5] * 8, 0, 0, 0};
	}

	/** Who is under the mouse: uuid, name. */
	private String[] entity(double mx, double my) {
		String[] best = null;
		double near = Double.MAX_VALUE;
		if (!StudioWorld.here() || !ui.in(fx, fy, fw, fh)) {
			return null;
		}
		float part = Studio.partial();
		double[] cam = StudioWorld.camera();
		for (var e : StudioWorld.entities()) {
			if (!StudioWorld.living(e) || cam == null) {
				continue;
			}
			double[] at = StudioWorld.pos(e, part);
			double d = Math.pow(at[0] - cam[0], 2) + Math.pow(at[1] - cam[1], 2) + Math.pow(at[2] - cam[2], 2);
			if (d < 0.2 || d > 150 * 150 || d > near) {
				continue;
			}
			double[] a = on(at);
			double[] b = on(at[0], at[1] + StudioWorld.height(e), at[2]);
			if (a == null || b == null) {
				continue;
			}
			double tall = Math.hypot(a[0] - b[0], a[1] - b[1]);
			double wide = Math.max(5, tall * StudioWorld.width(e) / Math.max(0.1, StudioWorld.height(e)) * 0.65);
			if (mx > Math.min(a[0], b[0]) - wide && mx < Math.max(a[0], b[0]) + wide && my > Math.min(a[1], b[1]) - 4 && my < Math.max(a[1], b[1]) + 4) {
				near = d;
				best = new String[] {StudioWorld.uuid(e).toString(), StudioWorld.name(e)};
			}
		}
		return best;
	}

	private void scene() {
		Item i = gui.sceneItem();
		if (i == null || !StudioWorld.here() || Studio.waiting) {
			return;
		}
		Scene.Thing t = gui.picked();
		boolean animate = gui.space == StudioGui.ANIMATE;
		if (animate && t instanceof Scene.Actor a) {
			joints(a, i);
		} else if (t != null) {
			handles(t, i);
		}
		if (!animate) {
			path.draw(i);
			markers(t);
		}
		// what is under the mouse
		if (ui.over(fx, fy, fw, fh) && ui.active == null) {
			String[] who = entity(ui.mx, ui.my);
			if (who != null) {
				box(who[0], who[1], 0xD0FFFFFF);
			}
			if (ui.pressed[0]) {
				ui.hold("pv pick", fx, fy, fw, fh);
			}
		}
		if (ui.held("pv pick") && ui.released[0] && !ui.moved) {
			String[] who = entity(ui.mx, ui.my);
			if (who != null) {
				gui.library.pickActor(who[0], who[1]);
				if (ui.doubled) {
					gui.go(StudioGui.ANIMATE);
				}
			} else if (animate) {
				gui.part = null;
			} else {
				gui.thing = "camera";
			}
		}
	}

	private void box(String uuid, String name, int col) {
		var e = StudioWorld.find(UUID.fromString(uuid));
		if (e == null) {
			return;
		}
		double[] at = StudioWorld.pos(e, Studio.partial());
		double[] a = on(at);
		double[] b = on(at[0], at[1] + StudioWorld.height(e) + 0.15, at[2]);
		if (a == null || b == null) {
			return;
		}
		double r = Math.max(5, Math.hypot(a[0] - b[0], a[1] - b[1]) * 0.28);
		double x = Math.min(a[0], b[0]) - r;
		double y = Math.min(a[1], b[1]);
		double w = Math.abs(a[0] - b[0]) + r * 2;
		double h = Math.abs(a[1] - b[1]);
		double k = Math.min(9, h / 4);
		for (int s = 0; s < 4; s++) {
			double cx = s % 2 == 0 ? x : x + w;
			double cy = s < 2 ? y : y + h;
			c.line(cx, cy, cx + (s % 2 == 0 ? k : -k), cy, 1.5, col);
			c.line(cx, cy, cx, cy + (s < 2 ? k : -k), 1.5, col);
		}
		double tw = c.width(name, 8.5, Canvas.Face.BOLD) + 10;
		c.round(x + w / 2 - tw / 2, y - 17, tw, 14, 4, 0xC0101014);
		c.middle(name, x + w / 2, y - 10, 8.5, Canvas.Face.BOLD, Ui.TEXT);
	}

	/** Everything put into the scene has a small sign. */
	private void markers(Scene.Thing picked) {
		Scene s = gui.scene(false);
		if (s == null) {
			return;
		}
		double now = Studio.sceneTime();
		for (Scene.Thing t : s.things()) {
			if (t == picked || t instanceof Scene.Actor a && !a.extra() || t instanceof Scene.Fx f && f.part) {
				continue;
			}
			double[] p = on(place(t, now));
			if (p == null || !ui.in(p[0] - 1, p[1] - 1, 2, 2) && (p[0] < fx || p[0] > fx + fw || p[1] < fy || p[1] > fy + fh)) {
				continue;
			}
			int col = GuiLibrary.color(t);
			boolean hot = ui.over(p[0] - 9, p[1] - 9, 18, 18);
			c.circle(p[0], p[1], hot ? 10 : 8.5, 0xD0141417);
			c.ring(p[0], p[1], hot ? 10 : 8.5, 1.3, t.there(now) ? col : Ui.alpha(col, 0.4));
			c.icon(GuiLibrary.icon(t), p[0], p[1], 9, col);
			ui.tip(t.name, p[0] - 9, p[1] - 9, 18, 18);
			if (ui.click("mark " + t.id, p[0] - 9, p[1] - 9, 18, 18)) {
				gui.thing = t.id;
			}
		}
	}

	private static boolean moved(Scene.Thing t) {
		return t instanceof Scene.Actor a && !a.extra();
	}

	private static double value(Scene.Thing t, String id, double s) {
		for (Param p : t.params()) {
			if (p.id().equals(id)) {
				return t.props.get(p, s);
			}
		}
		return 0;
	}

	/** Its place in the world, or null. */
	private static double[] place(Scene.Thing t, double s) {
		if (moved(t)) {
			var e = StudioWorld.find(uuid(((Scene.Actor) t).uuid));
			if (e == null) {
				return null;
			}
			double[] p = StudioWorld.pos(e, Studio.partial());
			return new double[] {p[0] + value(t, "dx", s), p[1] + value(t, "dy", s), p[2] + value(t, "dz", s)};
		}
		return StudioPlace.at(t, s);
	}

	private static UUID uuid(String s) {
		try {
			return s == null ? null : UUID.fromString(s);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/** Arrows, the free middle, the turning ring and the size knob of what is picked. */
	private void handles(Scene.Thing t, Item i) {
		double now = Studio.sceneTime();
		double[] at = place(t, now);
		double[] o = on(at);
		double[] cam = StudioWorld.camera();
		if (o == null || cam == null) {
			return;
		}
		Target target = StudioGui.thing(t, i);
		String[] ids = moved(t) ? new String[] {"dx", "dy", "dz"} : new String[] {"x", "y", "z"};
		double far = Math.sqrt(Math.pow(at[0] - cam[0], 2) + Math.pow(at[1] - cam[1], 2) + Math.pow(at[2] - cam[2], 2));
		double len = Math.max(0.05, far * 0.16);
		boolean press = ui.pressed[0] && ui.active == null && ui.over(fx, fy, fw, fh);
		if (press) {
			from.clear();
			for (Param p : t.params()) {
				from.put(p.id(), t.props.get(p, now));
			}
			grab = at;
		}
		// the free middle: onto the block under the mouse
		if (ui.hold("3d mid", o[0] - 8, o[1] - 8, 16, 16) && ui.moved && grab != null) {
			double[] g = ground();
			if (g != null) {
				if (t.follow != null && !moved(t)) {
					g = StudioPlace.own(t, g);
					g = new double[] {g[0], g[1], g[2], 0, 0, 0};
					grab = new double[] {from.get(ids[0]), from.get(ids[1]), from.get(ids[2])};
				}
				double[] base = {grab[0] - from.get(ids[0]), grab[1] - from.get(ids[1]), grab[2] - from.get(ids[2])};
				for (int k = 0; k < 3; k++) {
					double v = g[k] - base[k];
					if (t instanceof Scene.Build) {
						v = Math.floor(v + (g[3 + k] < 0 ? -0.5 : 0.001));
					} else if (ui.shift) {
						v = Math.floor(v) + (k == 1 ? 0 : 0.5);
					}
					target.set(target.param(ids[k]), round(v, 100));
				}
				ui.changed = true;
			}
		}
		// arrows
		for (int k = 0; k < 3; k++) {
			double[] w = StudioPlace.axis(t, k);
			double[] e = on(at[0] + w[0] * len, at[1] + w[1] * len, at[2] + w[2] * len);
			if (e == null) {
				continue;
			}
			double ax = e[0] - o[0];
			double ay = e[1] - o[1];
			double al = Math.hypot(ax, ay);
			String id = "3d axis" + k;
			boolean hot = ui.held(id) || ui.over(e[0] - 8, e[1] - 8, 16, 16) || ui.active == null && near(o, e, 5) && ui.over(fx, fy, fw, fh);
			if (al > 6) {
				double hx = hot && !ui.held(id) ? ui.mx - 1 : e[0] - 8;
				double hy = hot && !ui.held(id) ? ui.my - 1 : e[1] - 8;
				if (ui.hold(id, hx, hy, 16, 16) && ui.moved) {
					// along the arrow as it is on the screen
					double by = ((ui.mx - ui.grabX) * ax + (ui.my - ui.grabY) * ay) / (al * al) * len;
					double v = from.get(ids[k]) + by;
					v = t instanceof Scene.Build ? Math.round(v) : ui.shift ? Math.round(v * 2) / 2.0 : v;
					target.set(target.param(ids[k]), round(v, 100));
					ui.changed = true;
					gui.hint = "XYZ".charAt(k) + " " + round(v, 100);
				}
			}
			int col = hot ? 0xFFFFFFFF : AXIS[k];
			c.line(o[0], o[1], e[0], e[1], hot ? 3 : 2.2, col);
			if (al > 6) {
				double nx = ax / al;
				double ny = ay / al;
				c.corners(new double[] {e[0] + nx * 8, e[1] + ny * 8, e[0] - ny * 4.5, e[1] + nx * 4.5, e[0], e[1], e[0] + ny * 4.5, e[1] - nx * 4.5}, col);
			}
		}
		// turning
		boolean lamp = t instanceof Scene.Light;
		int kind = lamp ? (int) Math.round(value(t, "kind", now)) : 0;
		if (lamp) {
			lamp((Scene.Light) t, target, at, kind, now, far);
		}
		String turn = moved(t) ? "turn" : target.param("yaw") != null && (!lamp || kind != Lamps.POINT) ? "yaw" : null;
		if (turn != null) {
			boolean three = t instanceof Scene.Model || t instanceof Scene.Fx || t instanceof Scene.Type3D;
			double[] l = three ? StudioPlace.leader(t) : null;
			double[] x = {1, 0, 0};
			double[] z = {0, 0, 1};
			double[] up = {0, 1, 0};
			ring("3d turn", target, turn, at, z, new double[] {-1, 0, 0}, len * 0.72, 0xE0FFC857);
			if (three) {
				double yaw = Math.toRadians(value(t, "yaw", now) + (l == null ? 0 : l[3]));
				double pitch = Math.toRadians(value(t, "pitch", now) + (l == null ? 0 : l[4]));
				double[] front = {-Math.sin(yaw), 0, Math.cos(yaw)};
				x = new double[] {Math.cos(yaw), 0, Math.sin(yaw)};
				ring("3d pitch", target, "pitch", at, up, front, len * 0.62, Ui.alpha(AXIS[0], 0.85));
				double[] up2 = new double[3];
				for (int k = 0; k < 3; k++) {
					up2[k] = up[k] * Math.cos(pitch) + front[k] * Math.sin(pitch);
				}
				ring("3d roll", target, "roll", at, up2, x, len * 0.52, Ui.alpha(AXIS[2], 0.85));
			}
		}
		// size
		Param size = target.param("scale") != null ? target.param("scale") : !lamp ? null : kind == Lamps.AREA || kind == Lamps.TUBE || Lamps.energy(kind) ? target.param("wide") : kind == Lamps.SPOT ? target.param("cone")
				: kind == Lamps.POINT ? target.param(value(t, "halo", now) > 0 ? "size" : "reach") : null;
		if (size != null) {
			double sx = o[0] + 34;
			double sy = o[1] + 26;
			if (ui.hold("3d size", sx - 7, sy - 7, 14, 14) && ui.moved) {
				double v = size.clamp(from.get(size.id()) * Math.pow(1.012, ui.mx - ui.grabX - (ui.my - ui.grabY)));
				target.set(size, round(v, 100));
				ui.changed = true;
				gui.hint = size.show(v);
			}
			boolean hot = ui.held("3d size") || ui.over(sx - 7, sy - 7, 14, 14);
			c.round(sx - 7, sy - 7, 14, 14, 4, hot ? ui.accent : 0xE0141417);
			c.icon("scale", sx, sy, 8.5, hot ? ui.onAccent : Ui.TEXT);
			ui.tip("Size", sx - 7, sy - 7, 14, 14);
		}
		dot(o[0], o[1], 4.5, ui.held("3d mid") || ui.over(o[0] - 8, o[1] - 8, 16, 16));
	}

	/** The shape of a lamp and, where it shines to, a point to pull: it then shines onto the block under the mouse. */
	private void lamp(Scene.Light l, Target target, double[] at, int kind, double now, double far) {
		int col = Ui.alpha(0xFF000000 | (int) Lamps.now(l.props, now, 0)[0], 0.85);
		double reach = value(l, "reach", now);
		double[][] a = Lamps.axes(at[3], at[4], value(l, "roll", now));
		double[] d = a[0];
		if (Lamps.energy(kind)) {
			circle(at, kind == Lamps.SLASH || kind == Lamps.HOLE ? a[1] : new double[] {1, 0, 0}, kind == Lamps.SLASH || kind == Lamps.HOLE ? d : new double[] {0, 0, 1}, value(l, "wide", now) / 2, col);
			return;
		}
		if (kind == Lamps.POINT) {
			circle(at, new double[] {1, 0, 0}, new double[] {0, 0, 1}, reach, Ui.alpha(col, 0.5));
			return;
		}
		double hw = value(l, "wide", now) / 2;
		double hh = value(l, "tall", now) / 2;
		if (kind == Lamps.TUBE) {
			line(at, d, -hw, at, d, hw, 2.6, col);
			return;
		}
		double[] hit = StudioWorld.hit(at[0] + d[0] * 0.05, at[1] + d[1] * 0.05, at[2] + d[2] * 0.05, at[0] + d[0] * 64, at[1] + d[1] * 64, at[2] + d[2] * 64);
		double to = kind == Lamps.SUN ? Math.min(6, far * 0.4) : reach * 0.6;
		if (hit != null && kind != Lamps.SUN) {
			to = Math.max(0.6, Math.min(reach, Math.sqrt(Math.pow(hit[0] - at[0], 2) + Math.pow(hit[1] - at[1], 2) + Math.pow(hit[2] - at[2], 2))));
		}
		double[] end = {at[0] + d[0] * to, at[1] + d[1] * to, at[2] + d[2] * to};
		if (kind == Lamps.AREA) {
			double[][] c4 = new double[4][];
			for (int k = 0; k < 4; k++) {
				double u = (k == 0 || k == 3 ? -1 : 1) * hw;
				double v = (k < 2 ? -1 : 1) * hh;
				c4[k] = new double[] {at[0] + a[1][0] * u + a[2][0] * v, at[1] + a[1][1] * u + a[2][1] * v, at[2] + a[1][2] * u + a[2][2] * v};
			}
			for (int k = 0; k < 4; k++) {
				line(c4[k], d, 0, c4[(k + 1) % 4], d, 0, 1.8, col);
			}
		} else if (kind == Lamps.SPOT) {
			double r = to * Math.tan(Math.toRadians(Math.min(170, value(l, "cone", now))) / 2);
			circle(end, a[1], a[2], r, col);
			for (int k = 0; k < 4; k++) {
				double[] w = k < 2 ? a[1] : a[2];
				line(at, w, 0, end, w, k % 2 == 0 ? r : -r, 1.2, Ui.alpha(col, 0.6));
			}
		}
		line(at, d, 0, end, d, 0, 1.6, col);
		double[] e = on(end);
		if (e == null) {
			return;
		}
		if (ui.hold("3d aim", e[0] - 8, e[1] - 8, 16, 16) && ui.moved) {
			double[] g = ground();
			if (g != null) {
				double dx = g[0] - at[0];
				double dy = g[1] - at[1];
				double dz = g[2] - at[2];
				double[] lead = StudioPlace.leader(l);
				double yaw = Math.toDegrees(Math.atan2(-dx, dz)) - (lead == null ? 0 : lead[3]);
				double pitch = -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))) - (lead == null ? 0 : lead[4]);
				// the short way round, so keyframes don't spin
				double was = value(l, "yaw", now);
				yaw = was + ((yaw - was) % 360 + 540) % 360 - 180;
				target.set(target.param("yaw"), round(yaw, 10));
				target.set(target.param("pitch"), round(pitch, 10));
				ui.changed = true;
			}
		}
		dot(e[0], e[1], 4, ui.held("3d aim") || ui.over(e[0] - 8, e[1] - 8, 16, 16));
		ui.tip("Shines here", e[0] - 8, e[1] - 8, 16, 16);
	}

	private void line(double[] a, double[] d, double k, double[] b, double[] e, double m, double wide, int col) {
		double[] p = on(a[0] + d[0] * k, a[1] + d[1] * k, a[2] + d[2] * k);
		double[] q = on(b[0] + e[0] * m, b[1] + e[1] * m, b[2] + e[2] * m);
		if (p != null && q != null) {
			c.line(p[0], p[1], q[0], q[1], wide, col);
		}
	}

	private void circle(double[] m, double[] u, double[] v, double r, int col) {
		double[] last = null;
		for (int k = 0; k <= 40; k++) {
			double x = Math.cos(k * Math.PI / 20) * r;
			double y = Math.sin(k * Math.PI / 20) * r;
			double[] p = on(m[0] + u[0] * x + v[0] * y, m[1] + u[1] * x + v[1] * y, m[2] + u[2] * x + v[2] * y);
			if (p != null && last != null) {
				c.line(last[0], last[1], p[0], p[1], 1.4, col);
			}
			last = p;
		}
	}

	/** A circle to turn something with: the value grows from {@code a} towards {@code b}. */
	private void ring(String id, Target target, String prop, double[] at, double[] a, double[] b, double r, int col) {
		Param p = target.param(prop);
		if (p == null) {
			return;
		}
		boolean hot = ui.held(id);
		List<double[]> all = new ArrayList<>();
		double[] last = null;
		for (int k = 0; k <= 48; k++) {
			double g = k * Math.PI / 24;
			double c1 = Math.cos(g) * r;
			double s1 = Math.sin(g) * r;
			double[] q = on(at[0] + a[0] * c1 + b[0] * s1, at[1] + a[1] * c1 + b[1] * s1, at[2] + a[2] * c1 + b[2] * s1);
			all.add(q);
			if (q != null && last != null && !hot && ui.active == null && near(last, q, 4) && ui.over(fx, fy, fw, fh)) {
				hot = true;
			}
			last = q;
		}
		if (hot && ui.hold(id, ui.held(id) ? -9 : ui.mx - 1, ui.my - 1, 2, 2)) {
			if (ui.moved && !turned) {
				turned = true;
				round = 0;
				before = around(at, a, b, ui.grabX, ui.grabY);
				axes = new double[][] {a, b};
			}
			if (turned) {
				double now = around(at, axes[0], axes[1], ui.mx, ui.my);
				if (!Double.isNaN(now) && !Double.isNaN(before)) {
					round += ((now - before) % 360 + 540) % 360 - 180;
				}
				before = Double.isNaN(now) ? before : now;
				double v = from.get(prop) + round;
				v = p.clamp(ui.shift ? Math.round(v / 15) * 15 : v);
				target.set(p, round(v, 10));
				ui.changed = true;
				gui.hint = Math.round(v) + "°";
			}
		} else if (!ui.held("3d turn") && !ui.held("3d pitch") && !ui.held("3d roll")) {
			turned = false;
		}
		for (int k = 1; k < all.size(); k++) {
			double[] m = all.get(k - 1);
			double[] n = all.get(k);
			if (m != null && n != null) {
				c.line(m[0], m[1], n[0], n[1], hot ? 2.4 : 1.4, hot ? 0xFFFFFFFF : col);
			}
		}
	}

	private boolean turned;
	private double round;
	private double before;
	private double[][] axes;

	/** The angle at which the mouse is on the circle through a and b around a place. */
	private double around(double[] at, double[] a, double[] b, double mx, double my) {
		double[] r = ray(mx, my);
		if (r == null) {
			return Double.NaN;
		}
		double nx = a[1] * b[2] - a[2] * b[1];
		double ny = a[2] * b[0] - a[0] * b[2];
		double nz = a[0] * b[1] - a[1] * b[0];
		double d = nx * r[3] + ny * r[4] + nz * r[5];
		double k = Math.abs(d) < 0.02 ? -1 : (nx * (at[0] - r[0]) + ny * (at[1] - r[1]) + nz * (at[2] - r[2])) / d;
		if (k <= 0) {
			return Double.NaN;
		}
		double x = r[0] + r[3] * k - at[0];
		double y = r[1] + r[4] * k - at[1];
		double z = r[2] + r[5] * k - at[2];
		return Math.toDegrees(Math.atan2(x * b[0] + y * b[1] + z * b[2], x * a[0] + y * a[1] + z * a[2]));
	}

	private boolean near(double[] a, double[] b, double by) {
		double dx = b[0] - a[0];
		double dy = b[1] - a[1];
		double l = dx * dx + dy * dy;
		double k = l < 1e-9 ? 0 : Math.max(0, Math.min(1, ((ui.mx - a[0]) * dx + (ui.my - a[1]) * dy) / l));
		return Math.hypot(ui.mx - a[0] - dx * k, ui.my - a[1] - dy * k) < by;
	}

	/** The mouse on the level floor through a place. */
	double[] floor(double[] at, double mx, double my) {
		double[] r = ray(mx, my);
		if (r == null || Math.abs(r[4]) < 1e-4) {
			return null;
		}
		double k = (at[1] - r[1]) / r[4];
		return k <= 0 ? null : new double[] {r[0] + r[3] * k, at[1], r[2] + r[5] * k};
	}

	// ---- limbs ----

	private double[] start;
	private double[] startEnd;

	private void joints(Scene.Actor a, Item i) {
		List<Joint> l = StudioScene.joints(a);
		if (l.isEmpty()) {
			return;
		}
		Target t = StudioGui.pose(a, i);
		var body = Poses.body(StudioScene.parts(a));
		// lines first, handles over them
		Map<Joint, double[][]> at = new LinkedHashMap<>();
		for (Joint j : l) {
			double[] m = on(j.middle());
			double[] e = on(j.end(j.now()));
			if (m != null && e != null) {
				at.put(j, new double[][] {m, e});
				boolean on = j.part().equals(gui.part);
				c.line(m[0], m[1], e[0], e[1], on ? 2.6 : 1.6, on ? ui.accent : 0x90FFFFFF);
			}
		}
		for (var q : at.entrySet()) {
			Joint j = q.getKey();
			double[] m = q.getValue()[0];
			double[] e = q.getValue()[1];
			String id = "limb " + j.part();
			boolean on = j.part().equals(gui.part);
			boolean over = ui.over(e[0] - 7, e[1] - 7, 14, 14);
			if (over && ui.pressed[0]) {
				gui.part = j.part();
				start = j.now().clone();
				startEnd = j.end(j.now());
			}
			if (ui.hold(id, e[0] - 7, e[1] - 7, 14, 14) && ui.moved && start != null) {
				double[] to = across(startEnd, ui.mx, ui.my);
				if (to != null) {
					// from the last rotation on, so it never flips over
					double[] v = j.reach(to, j.now());
					turn(t, body, j, v);
				}
			}
			if (on) {
				ring(t, body, j, m);
				if (j.bends()) {
					bend(t, body, j, m, e);
				}
			}
			boolean hot = ui.held(id) || over;
			dot(e[0], e[1], on ? 4.5 : 3.5, hot);
			if (hot) {
				gui.hint = Poses.label(j.part());
			}
		}
	}

	/** Where the end of a limb is in the window. */
	double[] limb(Scene.Actor a, String part) {
		for (Joint j : StudioScene.joints(a)) {
			if (j.part().equals(part)) {
				return on(j.end(j.now()));
			}
		}
		return null;
	}

	private void turn(Target t, Poses.Body body, Joint j, double[] v) {
		String[] ax = {".rx", ".ry", ".rz"};
		for (int k = 0; k < 3; k++) {
			Param p = Poses.param(j.part() + ax[k]);
			t.set(p, round(p.clamp(Poses.limit(body, j.part() + ax[k], v[k] - j.rest()[k])), 10));
		}
		ui.changed = true;
	}

	/** Turning a limb around itself: a small ring around where it is fixed. */
	private void ring(Target t, Poses.Body body, Joint j, double[] m) {
		String id = "twist " + j.part();
		double r = 15;
		double d = Math.hypot(ui.mx - m[0], ui.my - m[1]);
		boolean hot = ui.held(id) || ui.active == null && Math.abs(d - r) < 4 && ui.over(m[0] - r - 5, m[1] - r - 5, r * 2 + 10, r * 2 + 10);
		c.ring(m[0], m[1], r, hot ? 2.6 : 1.6, hot ? 0xFFFFFFFF : AXIS[1]);
		String p = j.part() + ".ry";
		if (hot && ui.pressed[0]) {
			from.put(p, t.get(Poses.param(p), t.now()));
		}
		if (hot && ui.hold(id, ui.held(id) ? -9 : ui.mx - 1, ui.my - 1, 2, 2) && ui.moved && from.containsKey(p)) {
			double a0 = Math.atan2(ui.grabY - m[1], ui.grabX - m[0]);
			double a1 = Math.atan2(ui.my - m[1], ui.mx - m[0]);
			double by = ((Math.toDegrees(a1 - a0)) % 360 + 540) % 360 - 180;
			double v = Poses.limit(body, p, from.get(p) + by);
			t.set(Poses.param(p), round(v, 10));
			ui.changed = true;
			gui.hint = "Twist " + Math.round(v) + "°";
		}
	}

	/** Elbow and knee: the diamond in the middle, up and down. */
	private void bend(Target t, Poses.Body body, Joint j, double[] m, double[] e) {
		double x = (m[0] + e[0]) / 2;
		double y = (m[1] + e[1]) / 2;
		String id = "bend " + j.part();
		String p = j.part() + ".bend";
		boolean hot = ui.held(id) || ui.over(x - 7, y - 7, 14, 14);
		if (hot && ui.pressed[0]) {
			from.put(p, t.get(Poses.param(p), t.now()));
		}
		if (ui.hold(id, x - 7, y - 7, 14, 14) && ui.moved && from.containsKey(p)) {
			double v = Poses.limit(body, p, from.get(p) + (ui.mx - ui.grabX) - (ui.my - ui.grabY));
			t.set(Poses.param(p), round(v, 10));
			ui.changed = true;
			gui.hint = (j.part().contains("leg") ? "Knee " : "Elbow ") + Math.round(v) + "°";
		}
		double r = hot ? 7 : 5.5;
		c.corners(new double[] {x, y - r - 1.5, x + r + 1.5, y, x, y + r + 1.5, x - r - 1.5, y}, 0xC0000000);
		c.corners(new double[] {x, y - r, x + r, y, x, y + r, x - r, y}, hot ? ui.accent : Ui.KEY);
	}

	/** The mouse on the plane through a place that faces the camera. */
	double[] across(double[] at, double mx, double my) {
		double[] r = ray(mx, my);
		double[] f = ray(fx + fw / 2, fy + fh / 2);
		if (r == null || f == null) {
			return null;
		}
		double d = r[3] * f[3] + r[4] * f[4] + r[5] * f[5];
		if (Math.abs(d) < 1e-5) {
			return null;
		}
		double k = ((at[0] - r[0]) * f[3] + (at[1] - r[1]) * f[4] + (at[2] - r[2]) * f[5]) / d;
		return new double[] {r[0] + r[3] * k, r[1] + r[4] * k, r[2] + r[5] * k};
	}

	// ---- below the picture ----

	private void transport(double x, double y, double w) {
		if (ui.glass) {
			ui.panel(x + 6, y, w - 12, BAR, Ui.BAR);
			x += 4;
			w -= 8;
		} else {
			c.rect(x, y, w, BAR, Ui.BAR);
			c.fine(x, y, w, c.pixel(), Ui.LINE);
		}
		double cy = y + BAR / 2;
		double mid = x + w / 2;
		if (ui.icon("tp start", "start", mid - 66, cy - 9, 18, false, true, "To the start (Home)")) {
			Studio.seek(0);
		}
		if (ui.icon("tp prev", "prev", mid - 42, cy - 9, 18, false, true, "One frame back (Left)")) {
			step(-1);
		}
		boolean over = ui.over(mid - 13, cy - 12, 26, 24);
		c.circle(mid, cy, 11.5, over ? Ui.mix(ui.accent, 0xFFFFFFFF, 0.18) : ui.accent);
		c.icon(Studio.playing ? "pause" : "play", mid + (Studio.playing ? 0 : 0.8), cy, 10, ui.onAccent);
		ui.tip("Play and pause (Space)", mid - 13, cy - 12, 26, 24);
		if (ui.click("tp play", mid - 13, cy - 12, 26, 24)) {
			gui.stopAt = Double.NaN;
			Studio.play(!Studio.playing);
		}
		if (ui.icon("tp next", "next", mid + 24, cy - 9, 18, false, true, "One frame on (Right)")) {
			step(1);
		}
		if (ui.icon("tp end", "finish", mid + 48, cy - 9, 18, false, true, "To the end (End)")) {
			Studio.seek(Studio.project.length());
		}
		String now = GuiTimeline.label(Studio.time, 0.01);
		double tw = c.text(now, x + 12, cy, 10.5, Canvas.Face.MONO, Ui.TEXT);
		c.text("/ " + GuiTimeline.label(Studio.project.length(), 0.01), x + 18 + tw, cy, 9, Canvas.Face.MONO, Ui.DIM);
		meters(x + w - 14, y + 6, BAR - 12);
		double rx = x + w - 46;
		if (ui.icon("tp full", "full", rx, cy - 9, 18, false, true, "Only the picture (F)")) {
			gui.full = true;
		}
		if (ui.icon("tp safe", "target", rx - 21, cy - 9, 18, safe, true, "Guides")) {
			safe = !safe;
		}
		if (ui.icon("tp handles", "eye", rx - 42, cy - 9, 18, handles, true, "Handles in the picture")) {
			handles = !handles;
		}
		if (ui.icon("tp auto", Target.auto ? "key_on" : "key", rx - 63, cy - 9, 18, Target.auto, true, "Auto-key: every change makes a keyframe at the playhead")) {
			Target.auto = !Target.auto;
		}
	}

	private void step(int by) {
		Studio.play(false);
		double f = Studio.project.fps;
		Studio.seek((Math.round(Studio.time * f) + by) / f);
	}

	private void meters(double x, double y, double h) {
		float[] v = {StudioSound.left, StudioSound.right};
		for (int k = 0; k < 2; k++) {
			double l = Studio.playing ? Math.max(0, Math.min(1, 1 + Math.log10(Math.max(1e-4, v[k])) / 2.4)) : 0;
			double mx = x + k * 4.5;
			c.rect(mx, y, 3, h, Ui.FIELD);
			c.rect(mx, y + h * (1 - l), 3, h * l, l > 0.97 ? Ui.BAD : l > 0.85 ? Ui.KEY : Ui.GOOD);
		}
	}

	private void fullBar(double w, double h) {
		if (ui.my < h - 60) {
			return;
		}
		c.down(0, h - 60, w, 60, 0x00000000, 0xC0000000);
		double at = Studio.time / Math.max(0.01, Studio.project.length());
		double to = ui.slide("full at", at, 50, h - 16, w - 150);
		if (!Double.isNaN(to)) {
			Studio.play(false);
			Studio.seek(to * Studio.project.length());
		}
		if (ui.icon("full play", Studio.playing ? "pause" : "play", 18, h - 26, 20, false, true, null)) {
			Studio.play(!Studio.playing);
		}
		c.right(GuiTimeline.label(Studio.time, 0.1), w - 48, h - 16, 9.5, Canvas.Face.MONO, 0xFFFFFFFF);
		if (ui.icon("full back", "close", w - 36, h - 26, 20, false, true, "Back to the editor (Esc)")) {
			gui.full = false;
		}
	}
}
