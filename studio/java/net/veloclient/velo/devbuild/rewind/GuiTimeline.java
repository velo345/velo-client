package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.util.Keys;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.StudioMixer;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.Transition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The lower part of the editor: the clips on their lanes, or the keyframes of what is selected. */
final class GuiTimeline {

	private static final double HEAD = 96;
	private static final double RULER = 18;
	private static final double TOOLS = 25;

	private final StudioGui gui;
	private final Ui ui;
	private final Canvas c;

	/** Units per second and the second at the left edge. */
	double zoom = 40;
	double off;
	private double zoomTo = 40;
	private double zoomAt = Double.NaN;
	private double zoomX;
	private boolean fit = true;
	private double scroll = Double.NaN;
	boolean snap = true;
	/** 0 = clips, 1 = keyframes. */
	int view;
	private double snapLine = Double.NaN;

	// what is being dragged
	private Item drag;
	private double grabTime;
	private double grabStart;
	private double applied;
	private boolean shifted;
	private final Map<String, Double> starts = new HashMap<>();

	/** Selected keys: "target/id" to times. */
	final Map<String, Set<Double>> picked = new LinkedHashMap<>();
	private double[] box;

	GuiTimeline(StudioGui gui) {
		this.gui = gui;
		this.ui = gui.ui;
		this.c = gui.c;
	}

	static int color(Kind k) {
		return switch (k) {
			case REWIND -> 0xFF6C93FF;
			case VIDEO -> 0xFF3DC7B8;
			case IMAGE -> 0xFFC08BFF;
			case COLOR -> 0xFFA79DA0;
			case TEXT -> 0xFFFFC857;
			case LOOK -> 0xFFFF86B8;
			case AUDIO -> 0xFF6BE39A;
		};
	}

	static String icon(Kind k) {
		return switch (k) {
			case REWIND -> "rewind";
			case VIDEO -> "video";
			case IMAGE -> "image";
			case COLOR -> "palette";
			case TEXT -> "title";
			case LOOK -> "wand";
			case AUDIO -> "music";
		};
	}

	void fit() {
		fit = true;
	}

	private double x;
	private double y;
	private double w;
	private double h;
	private double tx;
	private double tw;

	private double at(double t) {
		return tx + (t - off) * zoom;
	}

	private double time(double px) {
		return off + (px - tx) / zoom;
	}

	private double frame(double t) {
		double f = Studio.project.fps;
		return Math.max(0, Math.round(t * f) / f);
	}

	private double snapped(double t, Item without, double length) {
		snapLine = Double.NaN;
		if (!snap || ui.ctrl) {
			return frame(t);
		}
		List<Double> points = Studio.project.snaps(without);
		points.add(Studio.time);
		double best = 6 / zoom;
		double to = frame(t);
		for (double p : points) {
			if (Math.abs(p - t) < best) {
				best = Math.abs(p - t);
				to = p;
				snapLine = p;
			}
			if (length > 0 && Math.abs(p - t - length) < best) {
				best = Math.abs(p - t - length);
				to = p - length;
				snapLine = p;
			}
		}
		return Math.max(0, to);
	}

	void draw(double x, double y, double w, double h) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.h = h;
		tx = x + HEAD;
		tw = w - HEAD;
		StudioProject p = Studio.project;
		c.rect(x, y, w, h, Ui.PANEL);
		tools();
		double top = y + TOOLS;
		if (fit) {
			fit = false;
			zoomTo = Math.max(0.5, Math.min(400, (tw - 40) / Math.max(4, p.length())));
			zoom = zoomTo;
			off = 0;
			zoomAt = Double.NaN;
		}
		moveView(top);
		double body = top + RULER;
		double bh = y + h - body;
		if (view == 0) {
			clips(body, bh);
		} else {
			keys(body, bh);
		}
		ruler(top);
		playhead(top);
		ui.bars();
	}

	private void moveView(double top) {
		double wheel = ui.ctrl ? ui.wheel(x, top, w, h) : 0;
		if (wheel != 0) {
			zoomTo = Math.max(0.3, Math.min(900, zoomTo * Math.pow(1.25, wheel)));
			zoomX = Math.max(tx, Math.min(tx + tw, ui.mx));
			zoomAt = time(zoomX);
		}
		if (Math.abs(zoom - zoomTo) > 0.001 * zoomTo) {
			zoom += (zoomTo - zoom) * (1 - Math.exp(-ui.dt * 20));
			if (!Double.isNaN(zoomAt)) {
				off = zoomAt - (zoomX - tx) / zoom;
			}
		} else {
			zoom = zoomTo;
		}
		if (ui.shift) {
			double side = ui.wheel(x, top, w, h);
			off -= side * 60 / zoom;
		}
		// middle mouse: grab the whole strip
		if (ui.pressed[2] && ui.active == null && ui.in(x, top, w, h)) {
			ui.active = "tl pan";
		}
		if (ui.held("tl pan")) {
			off -= (ui.mx - ui.lastX) / zoom;
			scrollBy(-(ui.my - ui.lastY));
		}
		double end = Studio.project.length();
		if (Studio.playing && !ui.held("tl head") && !ui.held("tl pan")) {
			double px = at(Studio.time);
			if (px > tx + tw * 0.92 || px < tx) {
				off = Studio.time - tw * 0.1 / zoom;
			}
		}
		off = Math.max(0, Math.min(Math.max(0, end - tw * 0.3 / zoom), off));
	}

	private void scrollBy(double by) {
		if (!Double.isNaN(scroll)) {
			scroll += by;
		}
	}

	void show(double t) {
		if (at(t) < tx || at(t) > tx + tw) {
			off = Math.max(0, t - tw * 0.3 / zoom);
		}
	}

	void zoomBy(double k) {
		zoomTo = Math.max(0.3, Math.min(900, zoomTo * k));
		zoomX = Math.max(tx, Math.min(tx + tw, at(Studio.time)));
		zoomAt = time(zoomX);
	}

	// ---- tools ----

	private void tools() {
		c.rect(x, y, w, TOOLS, 0xFF17171B);
		c.fine(x, y, w, c.pixel(), Ui.LINE);
		int v = ui.segments("tl view", List.of("Clips", "Keyframes"), view, x + 6, y + 4, 124, 17);
		if (v != view) {
			view = v;
			picked.clear();
		}
		double ix = x + 140;
		boolean any = !gui.selected.isEmpty();
		if (view == 0) {
			if (ui.icon("tl split", "cut", ix, y + 4, 17, false, true, "Split at the playhead (S)")) {
				gui.split();
			}
			ix += 20;
			if (ui.icon("tl copy", "copy", ix, y + 4, 17, false, any, "Duplicate (Ctrl+D)")) {
				gui.duplicate();
			}
			ix += 20;
			if (ui.icon("tl del", "trash", ix, y + 4, 17, false, any, "Delete (Del)")) {
				gui.delete();
			}
			ix += 26;
			c.fine(ix - 5, y + 7, c.pixel(), 11, Ui.EDGE);
		} else {
			int n = picked.values().stream().mapToInt(Set::size).sum();
			if (ui.icon("tl kdel", "trash", ix, y + 4, 17, false, n > 0, "Delete the selected keyframes (Del)")) {
				deleteKeys();
			}
			ix += 20;
			if (ui.icon("tl kease", "curve", ix, y + 4, 17, false, n > 0, "How the selected keyframes move to the next ones")) {
				easeKeys(ui.mx, ui.my);
			}
			ix += 26;
			c.fine(ix - 5, y + 7, c.pixel(), 11, Ui.EDGE);
		}
		if (ui.icon("tl snap", "magnet", ix, y + 4, 17, snap, true, "Snap to edges, markers and the playhead (N). Hold Ctrl for free")) {
			snap = !snap;
		}
		ix += 20;
		if (ui.icon("tl mark", "flag", ix, y + 4, 17, false, true, "Marker at the playhead (M)")) {
			gui.marker();
		}
		ix += 20;
		if (ui.icon("tl auto", Target.auto ? "key_on" : "key", ix, y + 4, 17, Target.auto, true,
				"Auto keyframes: every change you make is set as a keyframe at the playhead")) {
			Target.auto = !Target.auto;
		}
		ix += 26;
		if (view == 0) {
			c.fine(ix - 5, y + 7, c.pixel(), 11, Ui.EDGE);
			if (ui.button("tl add", "plus", "Add", ix, y + 4, 50, 17, false, true)) {
				gui.addMenu(ix, y + 22);
			}
		}
		double zx = x + w - 124;
		if (ui.icon("tl fit", "full", x + w - 22, y + 4, 17, false, true, "Show everything (Shift+Z)")) {
			fit();
		}
		double k = Math.log(zoomTo / 0.5) / Math.log(900 / 0.5);
		double n = ui.slide("tl zoom", k, zx, y + 12.5, 90);
		if (!Double.isNaN(n)) {
			zoomTo = 0.5 * Math.pow(900 / 0.5, n);
			zoomX = Math.max(tx, Math.min(tx + tw, at(Studio.time)));
			zoomAt = time(zoomX);
		}
	}

	private void ruler(double top) {
		c.rect(x, top, w, RULER, Ui.PANEL);
		c.fine(x, top + RULER - c.pixel(), w, c.pixel(), Ui.LINE);
		double[] steps = {1 / 30.0, 0.1, 0.25, 0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 1800};
		double step = steps[steps.length - 1];
		for (double s : steps) {
			if (s * zoom >= 56) {
				step = s;
				break;
			}
		}
		c.clip(tx, top, tw, RULER);
		for (long i = (long) Math.floor(off / step); i * step < off + tw / zoom; i++) {
			double px = at(i * step);
			c.fine(px, top + 11, c.pixel(), 7, 0x40FFFFFF);
			c.text(label(i * step, step), px + 3.5, top + 8.5, 7.5, Canvas.Face.MONO, Ui.DIM);
			for (int q = 1; q < 5; q++) {
				c.fine(px + q * step * zoom / 5, top + 14.5, c.pixel(), 3.5, 0x22FFFFFF);
			}
		}
		List<StudioProject.Marker> marks = Studio.project.markers;
		for (int i = 0; i < marks.size(); i++) {
			StudioProject.Marker m = marks.get(i);
			double px = at(m.t);
			if (px < tx - 60 || px > tx + tw) {
				continue;
			}
			String id = "marker " + i;
			boolean over = ui.over(px - 5, top, 11, RULER);
			c.icon("flag", px + 3.5, top + 7, 10, m.color | 0xFF000000);
			c.fine(px, top + 2, c.pixel(), RULER, m.color | 0xFF000000);
			ui.tip(m.name, px - 5, top, 11, RULER);
			if (ui.rightClick(px - 5, top, 11, RULER) || over && ui.doubled) {
				gui.markerMenu(m, ui.mx, ui.my);
				ui.active = null;
			} else if (ui.hold(id, px - 5, top, 11, RULER)) {
				if (ui.moved && ui.mx != ui.lastX) {
					m.t = frame(time(ui.mx));
					ui.changed = true;
				}
				if (ui.released[0] && !ui.moved) {
					Studio.seek(m.t);
				}
			}
		}
		c.unclip();
		if (ui.hold("tl head", tx - 4, top, tw + 4, RULER)) {
			if (ui.pressed[0]) {
				gui.wasPlaying = Studio.playing;
			}
			Studio.play(false);
			Studio.scrubbing = !ui.released[0];
			double t = Math.max(0, Math.min(Studio.project.length(), time(ui.mx)));
			Studio.seek(ui.shift ? snapped(t, null, 0) : frame(t));
			if (ui.mx > tx + tw - 8) {
				off += ui.dt * 200 / zoom;
			} else if (ui.mx < tx + 4) {
				off = Math.max(0, off - ui.dt * 200 / zoom);
			}
		}
	}

	static String label(double t, double step) {
		int m = (int) (t / 60 + 1e-9);
		double s = t - m * 60;
		if (step < 1) {
			return String.format(java.util.Locale.ROOT, step < 0.1 ? "%d:%05.2f" : "%d:%04.1f", m, Math.max(0, s));
		}
		return String.format(java.util.Locale.ROOT, "%d:%02d", m, Math.round(s));
	}

	private void playhead(double top) {
		c.clip(tx - 5, top, tw + 5, h - TOOLS);
		if (!Double.isNaN(snapLine) && ui.active != null) {
			c.fine(at(snapLine), top + RULER, c.pixel(), h, 0xFFFFC857);
		}
		double px = at(Studio.time);
		if (px >= tx - 5) {
			c.fine(px - c.pixel() / 2, top + 8, Math.max(1, c.pixel()), h, ui.accent);
			c.shape("tl head", px - 4.5, top + 2, 9, 11, () -> {
				java.awt.geom.Path2D g = new java.awt.geom.Path2D.Double();
				g.moveTo(0.1, 0);
				g.lineTo(0.9, 0);
				g.quadTo(1, 0, 1, 0.1);
				g.lineTo(1, 0.6);
				g.lineTo(0.5, 1);
				g.lineTo(0, 0.6);
				g.lineTo(0, 0.1);
				g.quadTo(0, 0, 0.1, 0);
				g.closePath();
				return g;
			}, ui.accent);
		}
		c.unclip();
	}

	// ---- clips ----

	private record Row(int lane, double y, double h, boolean empty) {
	}

	private List<Row> rows(double body, double bh) {
		StudioProject p = Studio.project;
		List<Row> out = new ArrayList<>();
		double all = 0;
		int top = p.topLane() + 1;
		int low = p.bottomLane() - 1;
		for (int l = top; l >= low; l--) {
			boolean empty = l == top || l == low;
			double rh = l == 0 ? 44 : empty ? 15 : l > 0 ? 23 : 28;
			out.add(new Row(l, all, rh, empty));
			all += rh + 2;
		}
		double max = Math.max(0, all - bh);
		if (Double.isNaN(scroll)) {
			scroll = 0;
		}
		if (!ui.ctrl && !ui.shift) {
			double wheel = ui.wheel(x, body, w, bh);
			if (max > 1) {
				scroll -= wheel * 26;
			} else {
				off -= wheel * 60 / zoom;
			}
		}
		scroll = Math.max(0, Math.min(max, scroll));
		double shift = max > 0 ? -scroll : Math.min(20, (bh - all) / 2);
		return out.stream().map(r -> new Row(r.lane, body + r.y + shift, r.h, r.empty)).toList();
	}

	private Row laneAt(List<Row> rows, double my) {
		Row best = rows.get(0);
		for (Row r : rows) {
			if (my >= r.y - 1) {
				best = r;
			}
		}
		return best;
	}

	private void clips(double body, double bh) {
		StudioProject p = Studio.project;
		List<Row> rows = rows(body, bh);
		c.clip(x, body, w, bh);
		for (Row r : rows) {
			boolean main = r.lane == 0;
			if (!r.empty) {
				c.rect(tx, r.y, tw, r.h, main ? 0xFF1B1B20 : 0xFF17171B);
			}
			if (main && p.main().isEmpty()) {
				c.outline(tx + 4, r.y + 3, tw - 8, r.h - 6, 5, Ui.LINE);
				c.middle("Drop recordings, videos or pictures here", tx + tw / 2, r.y + r.h / 2, 9, Canvas.Face.TEXT, Ui.DIM);
			}
			lane(r);
		}
		c.unclip();
		c.clip(tx, body, tw, bh);
		grabCut(rows);
		for (Row r : rows) {
			for (Item i : List.copyOf(p.items)) {
				if (i.lane == r.lane && i != drag) {
					clip(i, at(i.start), r.y, i.length * zoom, r.h, rows, false);
				}
			}
			if (r.lane == 0) {
				cuts(r);
			}
		}
		if (drag != null && p.items.contains(drag)) {
			dragging(rows);
		} else {
			drag = null;
		}
		drop(rows, body, bh);
		for (Row r : rows) {
			if (p.laneHidden.getOrDefault(r.lane, false) || p.laneMuted.getOrDefault(r.lane, false) && r.lane < 0) {
				c.rect(tx, r.y, tw, r.h, 0x8017171B);
			}
		}
		// empty space: a box to pick several, or away with the selection
		if (ui.pressed[0] && ui.active == null && ui.in(tx, body, tw, bh)) {
			ui.active = "tl box";
			box = new double[] {time(ui.mx), ui.my};
			if (!ui.shift) {
				gui.select(null);
			}
		}
		if (ui.held("tl box") && box != null) {
			if (ui.moved) {
				double ax = Math.min(at(box[0]), ui.mx);
				double ay = Math.min(box[1], ui.my);
				double aw = Math.abs(at(box[0]) - ui.mx);
				double ah = Math.abs(box[1] - ui.my);
				c.rect(ax, ay, aw, ah, Ui.alpha(ui.accent, 0.08));
				c.outline(ax, ay, aw, ah, 1, Ui.alpha(ui.accent, 0.5));
				gui.selected.clear();
				for (Row r : rows) {
					if (r.y < ay + ah && r.y + r.h > ay) {
						for (Item i : p.items) {
							if (i.lane == r.lane && at(i.start) < ax + aw && at(i.end()) > ax) {
								gui.selected.add(i.id);
							}
						}
					}
				}
			} else if (ui.released[0]) {
				Studio.seek(Math.min(p.length(), frame(time(ui.mx))));
			}
		}
		if (ui.pressed[1] && ui.over(tx, body, tw, bh)) {
			gui.addMenuAt = time(ui.mx);
			gui.addMenu(ui.mx, ui.my);
		}
		c.unclip();
	}

	private void lane(Row r) {
		StudioProject p = Studio.project;
		c.rect(x, r.y, HEAD, r.h, 0xFF17171B);
		c.fine(x + HEAD - c.pixel(), r.y - 1, c.pixel(), r.h + 2, Ui.LINE);
		if (r.empty) {
			return;
		}
		double cy = r.y + r.h / 2;
		String name = r.lane == 0 ? "Main" : r.lane > 0 ? "Layer " + r.lane : "Sound " + -r.lane;
		c.icon(r.lane == 0 ? "video" : r.lane > 0 ? "layers" : "music", x + 12, cy, 10, Ui.DIM);
		c.text(name, x + 22, cy, 8.5, r.lane == 0 ? Canvas.Face.BOLD : Canvas.Face.TEXT, Ui.SOFT);
		boolean muted = p.laneMuted.getOrDefault(r.lane, false);
		if (ui.icon("lane mute " + r.lane, muted ? "sound_off" : "sound", x + HEAD - 18, cy - 7.5, 15, false, true, muted ? "Sound on" : "Mute this lane")) {
			p.laneMuted.put(r.lane, !muted);
			ui.changed = true;
		}
		if (r.lane > 0) {
			boolean hidden = p.laneHidden.getOrDefault(r.lane, false);
			if (ui.icon("lane eye " + r.lane, hidden ? "eye_off" : "eye", x + HEAD - 33, cy - 7.5, 15, false, true, hidden ? "Show this layer" : "Hide this layer")) {
				p.laneHidden.put(r.lane, !hidden);
				ui.changed = true;
			}
		}
	}

	private void clip(Item i, double cx, double cy, double cw, double ch, List<Row> rows, boolean ghost) {
		if (cx > tx + tw || cx + cw < tx) {
			return;
		}
		boolean on = gui.selected.contains(i.id);
		int col = color(i.kind);
		String id = "clip " + i.id;
		double vis = Math.max(tx, cx);
		double visW = Math.min(tx + tw, cx + cw) - vis;
		boolean over = !ghost && ui.over(vis, cy, visW, ch);
		double was = c.fade;
		c.fade = was * (i.hidden ? 0.4 : 1) * (ghost ? 0.85 : 1);
		double bx = cx + 0.5;
		double bw = Math.max(2, cw - 1);
		int fill = Ui.mix(0xFF16161A, col, on ? 0.42 : over ? 0.36 : 0.28);
		c.round(bx, cy, bw, ch, 4, fill);
		c.clip(bx, cy, bw, ch);
		if (i.kind == Kind.VIDEO || i.kind == Kind.IMAGE || i.kind == Kind.REWIND) {
			film(i, bx, cy, bw, ch);
		}
		if (i.kind == Kind.AUDIO || i.kind == Kind.VIDEO && ch > 30) {
			wave(i, bx, i.kind == Kind.AUDIO ? cy + 9 : cy + ch - 14, bw, i.kind == Kind.AUDIO ? ch - 10 : 13, Ui.alpha(col, 0.75));
		}
		if (i.kind == Kind.COLOR) {
			c.rect(bx, cy + ch - 5, bw, 5, (int) i.prop("color", 0) | 0xFF000000);
		}
		double nx = Math.max(bx, tx) + 5;
		if (visW > 26) {
			double ty = ch > 26 ? cy + 7.5 : cy + ch / 2;
			String label = i.kind == Kind.TEXT ? i.text.text.replace('\n', ' ') : i.name;
			String problem = Studio.problem(i);
			c.icon(problem != null ? "alert" : icon(i.kind), nx + 4.5, ty, 9, problem != null ? Ui.BAD : Ui.mix(col, -1, 0.35));
			String fitted = c.fit(label, visW - 24, 8.5, Canvas.Face.TEXT);
			if (i.kind == Kind.VIDEO || i.kind == Kind.IMAGE || i.kind == Kind.REWIND) {
				c.text(fitted, nx + 12.5, ty + 0.7, 8.5, 0xB0000000);
			}
			c.text(fitted, nx + 12, ty, 8.5, 0xFFF4EEEE);
			if (problem != null && !ghost) {
				ui.tip(problem, vis, cy, visW, ch);
			}
		}
		fades(i, bx, cy, bw, ch);
		// the clip's own keyframes
		if (!i.props.keys.isEmpty() || !i.look.keys.isEmpty()) {
			Set<Double> ts = new HashSet<>();
			i.props.keys.values().forEach(l -> l.forEach(k -> ts.add(k.t)));
			i.look.keys.values().forEach(l -> l.forEach(k -> ts.add(k.t)));
			for (double t : ts) {
				if (t >= 0 && t <= i.length) {
					c.icon("key_on", cx + t * zoom, cy + ch - 5, 6, Ui.KEY);
				}
			}
		}
		c.unclip();
		if (on) {
			c.outline(bx, cy, bw, ch, 4, 1.4, ui.accent);
		}
		if (i.muted) {
			c.icon("sound_off", bx + bw - 8, cy + ch - 7, 9, Ui.SOFT);
		}
		c.fade = was;
		if (ghost) {
			return;
		}
		// edges first, then the body
		double grip = Math.min(6, bw / 4);
		for (int side = 0; side < 2; side++) {
			boolean left = side == 0;
			double gx = left ? cx : cx + cw - grip;
			String gid = id + (left ? "<" : ">");
			boolean hot = ui.over(gx, cy, grip, ch) || ui.held(gid);
			if (hot) {
				c.round(left ? bx : bx + bw - 3, cy, 3, ch, 1.5, ui.accent);
			}
			if (ui.hold(gid, gx, cy, grip, ch)) {
				trim(i, left);
			}
		}
		if (ui.rightClick(vis, cy, visW, ch)) {
			if (!on) {
				gui.select(i);
			}
			gui.clipMenu(i, ui.mx, ui.my, time(ui.mx));
			ui.active = "menu open";
			return;
		}
		if (ui.hold(id, vis, cy, visW, ch)) {
			if (ui.pressed[0]) {
				if (ui.doubled) {
					gui.openClip(i);
				}
				shifted = false;
				if (ui.shift || ui.ctrl) {
					shifted = true;
					if (!gui.selected.remove(i.id)) {
						gui.selected.add(i.id);
					}
				} else if (!on) {
					gui.select(i);
				}
				grabTime = time(ui.mx);
				grabStart = i.start;
				starts.clear();
				for (Item o : gui.items()) {
					starts.put(o.id, o.start);
				}
			}
			if (ui.moved && !shifted && drag == null) {
				drag = i;
			}
			if (ui.released[0] && !ui.moved && !shifted) {
				gui.select(i);
				gui.focusClip(i);
			}
		}
	}

	private void film(Item i, double bx, double cy, double bw, double ch) {
		if (i.media == null || ch < 20) {
			return;
		}
		double tile = ch * 16 / 9;
		double from = Math.max(0, Math.floor((tx - bx) / tile));
		for (double k = from; bx + k * tile < Math.min(tx + tw, bx + bw); k++) {
			GuiThumbs.Pic pic = gui.thumbs.film(i, i.kind == Kind.IMAGE ? 0 : (k + 0.5) * tile / zoom);
			if (pic != null) {
				gui.thumbs.cover(pic, bx + k * tile, cy, tile, ch, 0x8CFFFFFF);
			}
		}
	}

	private void wave(Item i, double bx, double wy, double bw, double wh, int col) {
		if (i.media == null) {
			return;
		}
		StudioMixer.Pcm pcm = StudioSound.mixer().pcm(i.media, 1);
		if (pcm == null) {
			return;
		}
		double step = 1.5;
		double from = Math.max(bx, tx);
		double to = Math.min(bx + bw, tx + tw);
		double speed = net.veloclient.velo.devbuild.rewind.studio.Items.speed(i, 0);
		for (double px = from; px < to; px += step) {
			double a = (i.in + (px - bx) / zoom * speed) * 100;
			double b = (i.in + (px + step - bx) / zoom * speed) * 100;
			int m = 0;
			int s = Math.max(1, (int) ((b - a) / 8));
			for (int k = Math.max(0, (int) a); k <= b && k < pcm.peaks.length; k += s) {
				m = Math.max(m, pcm.peaks[k]);
			}
			double v = Math.pow(m / 127.0, 0.7) * wh;
			c.fine(px, wy + (wh - v) / 2, 1, Math.max(0.5, v), col);
		}
	}

	/** How something comes and goes, drawn as slopes over the clip. */
	private void fades(Item i, double bx, double cy, double bw, double ch) {
		double in = Math.max(i.kind == Kind.AUDIO ? i.prop("fade_in", 0) : 0, i.inAnim.none() ? 0 : i.inAnim.seconds) * zoom;
		double out = Math.max(i.kind == Kind.AUDIO ? i.prop("fade_out", 0) : 0, i.outAnim.none() ? 0 : i.outAnim.seconds) * zoom;
		if (in > 2) {
			c.corners(new double[] {bx, cy, bx + in, cy, bx, cy + ch, bx, cy + ch}, 0x70000000);
			c.line(bx, cy + ch, bx + in, cy, 1, 0x88FFFFFF);
		}
		if (out > 2) {
			c.corners(new double[] {bx + bw - out, cy, bx + bw, cy, bx + bw, cy + ch, bx + bw, cy + ch}, 0x70000000);
			c.line(bx + bw - out, cy, bx + bw, cy + ch, 1, 0x88FFFFFF);
		}
	}

	private void trim(Item i, boolean left) {
		StudioProject p = Studio.project;
		if (ui.pressed[0]) {
			gui.select(i);
			grabTime = time(ui.mx);
			applied = 0;
			grabStart = left ? i.start : i.end();
			return;
		}
		if (!ui.moved) {
			return;
		}
		if (left && i.lane == 0) {
			// the main track closes up while the front moves: work with how far the mouse went
			double want = snapped(grabStart + time(ui.mx) - grabTime, i, 0) - grabStart;
			snapLine = Double.NaN;
			double before = i.length;
			if (Math.abs(want - applied) > 1e-6) {
				p.trim(i, true, i.start + want - applied);
				applied += before - i.length;
				ui.changed = true;
			}
			hint(String.format(java.util.Locale.ROOT, "%+.2f s", -applied));
		} else {
			double to = snapped(grabStart + time(ui.mx) - grabTime, i, 0);
			if (Math.abs(to - (left ? i.start : i.end())) > 1e-6) {
				p.trim(i, left, to);
				ui.changed = true;
			}
			hint(String.format(java.util.Locale.ROOT, "%.2f s", i.length));
		}
	}

	private void hint(String text) {
		gui.hint = text;
	}

	/** Where between the main track's clips something would go. */
	private double slot(double t, Item without) {
		double at = 0;
		for (Item o : Studio.project.main()) {
			if (o == without) {
				continue;
			}
			if (t < o.start + o.length / 2) {
				return o.start;
			}
			at = o.end();
		}
		return at;
	}

	private void dragging(List<Row> rows) {
		StudioProject p = Studio.project;
		Row r = laneAt(rows, ui.my);
		Row own = rows.stream().filter(q -> q.lane == drag.lane).findFirst().orElse(r);
		boolean several = gui.selected.size() > 1 && gui.items().stream().noneMatch(q -> q.lane == 0);
		double raw = grabStart + time(ui.mx) - grabTime;
		boolean audio = drag.kind == Kind.AUDIO;
		boolean toMain = !several && drag.kind.onMain() && (drag.kind == Kind.REWIND || r.lane == 0);
		double start = toMain ? raw : snapped(raw, drag, drag.length);
		int lane = drag.kind == Kind.REWIND ? 0 : audio ? Math.min(-1, r.lane) : toMain ? 0 : Math.max(1, r.lane);
		Row to = rows.stream().filter(q -> q.lane == lane).findFirst().orElse(own);
		if (several) {
			double by = Math.max(-starts.values().stream().mapToDouble(d -> d).min().orElse(0), start - grabStart);
			for (Item o : gui.items()) {
				Row q = rows.stream().filter(z -> z.lane == o.lane).findFirst().orElse(own);
				clip(o, at(starts.getOrDefault(o.id, o.start) + by), q.y, o.length * zoom, q.h, rows, true);
			}
			if (ui.released[0]) {
				List<Item> all = gui.items();
				p.items.removeAll(all);
				for (Item o : all) {
					p.place(o, starts.getOrDefault(o.id, o.start) + by, o.lane);
					p.items.add(o);
				}
				ui.changed = true;
				drag = null;
			}
			return;
		}
		if (toMain) {
			double mark = slot(time(ui.mx), drag);
			c.fine(at(mark) - 1, to.y - 2, 2.5, to.h + 4, ui.accent);
			clip(drag, ui.mx - (grabTime - grabStart) * zoom, to.y + 4, Math.min(drag.length * zoom, 260), to.h - 8, rows, true);
		} else {
			clip(drag, at(start), to.y, drag.length * zoom, to.h, rows, true);
			gui.hint = label(start, 0.01);
		}
		if (ui.released[0]) {
			if (toMain) {
				p.reorder(drag, time(ui.mx));
			} else {
				boolean was = drag.lane == 0;
				p.place(drag, start, lane);
				if (was) {
					drag.trans = null;
					p.layout();
				}
			}
			ui.changed = true;
			drag = null;
			snapLine = Double.NaN;
		}
	}

	/** Transitions: a handle at every cut of the main track. */
	private void cuts(Row r) {
		StudioProject p = Studio.project;
		Item last = null;
		for (Item i : p.main()) {
			if (last != null) {
				double over = StudioProject.overlap(last, i);
				double a = at(i.start);
				double b = at(i.start + over);
				double mid = (a + b) / 2;
				String id = "cut " + i.id;
				if (over > 0) {
					boolean on = i.id.equals(gui.cut);
					boolean hot = ui.over(a, r.y, b - a, r.h);
					c.round(a, r.y, b - a, r.h, 4, Ui.alpha(on ? ui.accent : 0xFFEDE6E6, on ? 0.34 : hot ? 0.28 : 0.2));
					c.outline(a, r.y, b - a, r.h, 4, on ? ui.accent : 0x66FFFFFF);
					c.line(a, r.y + r.h, b, r.y, 1, 0x77FFFFFF);
					c.icon("transition", mid, r.y + r.h / 2, Math.min(13, Math.max(7, b - a - 4)), -1);
					ui.tip(i.trans.look.name, a, r.y, b - a, r.h);
					if (ui.held(id + ">") && ui.moved) {
						double half = Math.abs(time(ui.mx) - (i.start + over / 2));
						i.trans.seconds = Math.max(0.1, Math.min(8, frame(half * 2)));
						p.layout();
						ui.changed = true;
						gui.hint = String.format(java.util.Locale.ROOT, "%.2f s", i.trans.seconds);
					}
				} else {
					boolean hot = ui.over(mid - 7, r.y + r.h / 2 - 7, 14, 14);
					boolean near = ui.over(mid - 16, r.y, 32, r.h) || gui.payload instanceof Transition;
					if (near) {
						c.round(mid - 7, r.y + r.h / 2 - 7, 14, 14, 4, hot ? ui.accent : 0xFF2E2E36);
						c.outline(mid - 7, r.y + r.h / 2 - 7, 14, 14, 4, 0x55FFFFFF);
						c.icon("plus", mid, r.y + r.h / 2, 8, hot ? ui.onAccent : Ui.TEXT);
						ui.tip("Add a transition", mid - 7, r.y + r.h / 2 - 7, 14, 14);
						if (ui.click(id, mid - 7, r.y + r.h / 2 - 7, 14, 14)) {
							gui.cutMenu(i, mid, r.y + r.h / 2);
						}
					}
				}
			}
			last = i;
		}
	}

	/** The transitions lie over the clips, so they get the mouse before them. */
	private void grabCut(List<Row> rows) {
		if (ui.active != null || !ui.pressed[0] && !ui.pressed[1]) {
			return;
		}
		Row r = rows.stream().filter(q -> q.lane == 0).findFirst().orElse(null);
		Item last = null;
		for (Item i : Studio.project.main()) {
			if (last != null && r != null) {
				double over = StudioProject.overlap(last, i);
				double a = at(i.start);
				double b = at(i.start + over);
				if (over <= 0) {
					if (ui.pressed[0] && ui.over(a - 7, r.y + r.h / 2 - 7, 14, 14)) {
						ui.active = "cut " + i.id;
						return;
					}
				} else if (ui.over(a - 3, r.y, b - a + 6, r.h)) {
					gui.pickCut(i);
					if (ui.pressed[1]) {
						gui.cutMenu(i, ui.mx, ui.my);
						ui.active = "menu open";
					} else {
						boolean edge = ui.mx > b - 4 || ui.mx < a + 4;
						if (ui.doubled) {
							Studio.seek(i.start + over / 2);
						}
						ui.active = "cut " + i.id + (edge ? ">" : "");
					}
					return;
				}
			}
			last = i;
		}
	}

	/** The cut nearest to a place on the strip, or null: the item after it. */
	private Item cutAt(double px) {
		Item last = null;
		Item best = null;
		double d = 40;
		for (Item i : Studio.project.main()) {
			if (last != null && Math.abs(at(i.start) - px) < d) {
				d = Math.abs(at(i.start) - px);
				best = i;
			}
			last = i;
		}
		return best;
	}

	/** Something from the library is held over the strip. */
	private void drop(List<Row> rows, double body, double bh) {
		Object load = gui.payload;
		boolean here = ui.mx >= tx && ui.mx < tx + tw && ui.my >= body && ui.my < body + bh;
		if (load == null || !here) {
			return;
		}
		Row r = laneAt(rows, ui.my);
		if (load instanceof Transition t) {
			Item i = cutAt(ui.mx);
			if (i != null) {
				Row main = rows.stream().filter(q -> q.lane == 0).findFirst().orElse(r);
				c.round(at(i.start) - 12, main.y, 24, main.h, 4, Ui.alpha(ui.accent, 0.4));
				if (ui.released[0]) {
					gui.setTransition(i, t);
				}
			}
			return;
		}
		boolean main = r.lane == 0 && gui.payloadMain() || gui.payloadKind() == Kind.REWIND;
		double t = main ? time(ui.mx) : snapped(time(ui.mx), null, 0);
		if (main) {
			Row q = rows.stream().filter(z -> z.lane == 0).findFirst().orElse(r);
			c.fine(at(slot(t, null)) - 1, q.y - 2, 2.5, q.h + 4, ui.accent);
		} else {
			double len = Math.max(60, 3 * zoom);
			c.round(at(t), r.y, len, r.h, 4, Ui.alpha(ui.accent, 0.22));
			c.outline(at(t), r.y, len, r.h, 4, Ui.alpha(ui.accent, 0.7));
		}
		if (ui.released[0]) {
			gui.dropAt(load, main ? t : frame(t), main, r.lane);
		}
	}

	// ---- keyframes ----

	private record Lane(Target target, String id, String label, double y) {
	}

	private void keys(double body, double bh) {
		List<Target> targets = gui.targets();
		List<Lane> lanes = new ArrayList<>();
		double row = 18;
		double all = 4;
		Map<Target, Double> heads = new LinkedHashMap<>();
		for (Target t : targets) {
			List<String> ids = t.animated();
			if (ids.isEmpty()) {
				continue;
			}
			heads.put(t, all);
			all += row;
			for (String id : ids) {
				Param p = t.param(id);
				String l = p.label();
				if (id.contains(".")) {
					l = p.group() + " · " + l;
				}
				lanes.add(new Lane(t, id, l, all));
				all += row;
			}
		}
		if (lanes.isEmpty()) {
			c.icon("key", tx + tw / 2, body + bh / 2 - 12, 20, Ui.DIM);
			c.middle(gui.selectionName() == null ? "Select something to see its keyframes" : "No keyframes on " + gui.selectionName() + " yet", tx + tw / 2, body + bh / 2 + 6, 10,
					Canvas.Face.BOLD, Ui.SOFT);
			c.middle("Click the diamond next to a value on the right to animate it", tx + tw / 2, body + bh / 2 + 20, 9, Canvas.Face.TEXT, Ui.DIM);
			return;
		}
		double s = ui.shift ? 0 : ui.scroll("tl keys", x, body, w, bh, all + 10);
		c.clip(x, body, w, bh);
		boolean hitKey = false;
		double base = body - s;
		for (Map.Entry<Target, Double> e : heads.entrySet()) {
			double hy = base + e.getValue();
			c.rect(x, hy, w, row, 0xFF1A1A1F);
			c.text(c.fit(e.getKey().name, HEAD - 12, 8.5, Canvas.Face.BOLD), x + 8, hy + row / 2, 8.5, Canvas.Face.BOLD, Ui.TEXT);
			Set<Long> seen = new HashSet<>();
			for (String id : e.getKey().animated()) {
				for (double t : e.getKey().times(id)) {
					if (seen.add(Math.round(t * 60))) {
						double kx = at(e.getKey().toProject(t));
						if (kx > tx - 4) {
							c.icon("key_on", kx, hy + row / 2, 7, 0x88FFFFFF);
							if (ui.pressed[0] && ui.over(kx - 5, hy, 10, row)) {
								hitKey = true;
								if (!ui.shift) {
									picked.clear();
								}
								for (String o : e.getKey().animated()) {
									double n = e.getKey().near(o, t);
									if (!Double.isNaN(n)) {
										pick(e.getKey(), o, n);
									}
								}
								startKeys(t, e.getKey());
							}
						}
					}
				}
			}
		}
		for (Lane l : lanes) {
			double ly = base + l.y;
			if (ly > body + bh || ly + row < body) {
				continue;
			}
			c.fine(x, ly + row - c.pixel(), w, c.pixel(), 0x0CFFFFFF);
			c.text(c.fit(l.label, HEAD - 18, 8, Canvas.Face.TEXT), x + 14, ly + row / 2, 8, Ui.SOFT);
			ui.tip(c.width(l.label, 8, Canvas.Face.TEXT) > HEAD - 18 ? l.label : null, x, ly, HEAD, row);
			List<Double> times = l.target.times(l.id);
			c.clip(tx, ly, tw, row);
			for (int i = 0; i + 1 < times.size(); i++) {
				double a = at(l.target.toProject(times.get(i)));
				double b = at(l.target.toProject(times.get(i + 1)));
				boolean hold = l.target.ease(l.id, times.get(i)).equals("Hold");
				c.fine(a, ly + row / 2 - 0.5, b - a, 1, hold ? 0x22FFFFFF : 0x55FFC857);
			}
			for (double t : times) {
				double kx = at(l.target.toProject(t));
				boolean on = picked.getOrDefault(key(l.target, l.id), Set.of()).contains(t);
				boolean over = ui.over(kx - 5, ly, 10, row);
				c.icon("key_on", kx, ly + row / 2, over ? 10 : 9, on ? ui.accent : Ui.KEY);
				if (on) {
					c.icon("key", kx, ly + row / 2, 12, ui.accent);
				}
				if (over && (ui.pressed[0] || ui.pressed[1])) {
					hitKey = true;
					if (!on) {
						if (!ui.shift) {
							picked.clear();
						}
						pick(l.target, l.id, t);
					}
					if (ui.pressed[1]) {
						keyMenu(l.target, l.id, t);
						ui.active = "menu open";
					} else if (ui.doubled) {
						Studio.seek(l.target.toProject(t));
						easeKeys(ui.mx, ui.my);
						ui.active = "menu open";
					} else {
						startKeys(t, l.target);
					}
				}
			}
			if (!hitKey && ui.doubled && ui.over(tx, ly, tw, row)) {
				double t = Math.max(0, l.target.fromProject(frame(time(ui.mx))));
				l.target.put(l.id, t, l.target.get(l.target.param(l.id), t));
				ui.changed = true;
				hitKey = true;
				ui.active = "menu open";
			}
			c.unclip();
		}
		moveKeys(targets);
		if (!hitKey && ui.pressed[0] && ui.active == null && ui.in(tx, body, tw, bh)) {
			ui.active = "tl kbox";
			box = new double[] {time(ui.mx), ui.my + s};
			if (!ui.shift) {
				picked.clear();
			}
		}
		if (ui.held("tl kbox") && box != null) {
			if (ui.moved) {
				double by = box[1] - s;
				double ax = Math.min(at(box[0]), ui.mx);
				double ay = Math.min(by, ui.my);
				double aw = Math.abs(at(box[0]) - ui.mx);
				double ah = Math.abs(by - ui.my);
				c.rect(ax, ay, aw, ah, Ui.alpha(ui.accent, 0.08));
				c.outline(ax, ay, aw, ah, 1, Ui.alpha(ui.accent, 0.5));
				picked.clear();
				for (Lane l : lanes) {
					double my = base + l.y + row / 2;
					if (my > ay && my < ay + ah) {
						for (double t : l.target.times(l.id)) {
							double kx = at(l.target.toProject(t));
							if (kx > ax && kx < ax + aw) {
								pick(l.target, l.id, t);
							}
						}
					}
				}
			} else if (ui.released[0]) {
				Studio.seek(Math.min(Studio.project.length(), frame(time(ui.mx))));
			}
		}
		c.unclip();
	}

	private static String key(Target t, String id) {
		return t.name + "/" + id;
	}

	private void pick(Target t, String id, double at) {
		picked.computeIfAbsent(key(t, id), k -> new HashSet<>()).add(at);
	}

	private double keyGrab;
	private double keyMoved;
	private Target keyTarget;

	private void startKeys(double t, Target target) {
		ui.active = "tl keys";
		keyGrab = t;
		keyMoved = 0;
		keyTarget = target;
	}

	private void moveKeys(List<Target> targets) {
		if (!ui.held("tl keys") || !ui.moved || keyTarget == null) {
			return;
		}
		double want = keyTarget.fromProject(snapped(keyTarget.toProject(keyGrab) + (ui.mx - ui.grabX) / zoom, null, 0)) - keyGrab;
		double by = want - keyMoved;
		if (Math.abs(by) < 1e-4) {
			return;
		}
		double least = Double.MAX_VALUE;
		for (Set<Double> s : picked.values()) {
			for (double t : s) {
				least = Math.min(least, t);
			}
		}
		by = Math.max(by, -least);
		for (Target t : targets) {
			for (String id : t.animated()) {
				Set<Double> s = picked.get(key(t, id));
				if (s == null || s.isEmpty()) {
					continue;
				}
				List<Double> order = new ArrayList<>(s);
				double b = by;
				order.sort((p, q) -> b > 0 ? Double.compare(q, p) : Double.compare(p, q));
				Set<Double> to = new HashSet<>();
				for (double k : order) {
					t.move(id, k, k + by);
				}
				for (double k : order) {
					double n = t.near(id, k + by);
					to.add(Double.isNaN(n) ? k + by : n);
				}
				picked.put(key(t, id), to);
			}
		}
		keyMoved += by;
		ui.changed = true;
		gui.hint = label(keyTarget.toProject(keyGrab + keyMoved), 0.01);
	}

	boolean keysPicked() {
		return view == 1 && picked.values().stream().anyMatch(s -> !s.isEmpty());
	}

	void deleteKeys() {
		for (Target t : gui.targets()) {
			for (String id : t.animated()) {
				for (double k : picked.getOrDefault(key(t, id), Set.of())) {
					t.drop(id, k);
				}
			}
		}
		picked.clear();
		ui.changed = true;
	}

	private void easeKeys(double mx, double my) {
		Target first = null;
		String was = "Smooth";
		for (Target t : gui.targets()) {
			for (String id : t.animated()) {
				for (double k : picked.getOrDefault(key(t, id), Set.of())) {
					if (first == null) {
						first = t;
						was = t.ease(id, k);
					}
				}
			}
		}
		if (first == null) {
			return;
		}
		Rows.easing(ui, mx, my, was, first.eases(), first.curves(), e -> {
			for (Target t : gui.targets()) {
				for (String id : t.animated()) {
					for (double k : picked.getOrDefault(key(t, id), Set.of())) {
						if (t.eases().contains(e) || t.curves()) {
							t.ease(id, k, e);
						}
					}
				}
			}
		});
	}

	private List<Object[]> clipboard = List.of();

	void copyKeys() {
		List<Object[]> l = new ArrayList<>();
		double least = Double.MAX_VALUE;
		for (Target t : gui.targets()) {
			for (String id : t.animated()) {
				for (double k : picked.getOrDefault(key(t, id), Set.of())) {
					l.add(new Object[] {id, k, t.get(t.param(id), k), t.ease(id, k)});
					least = Math.min(least, k);
				}
			}
		}
		for (Object[] o : l) {
			o[1] = (double) o[1] - least;
		}
		clipboard = l;
	}

	boolean pasteKeys() {
		if (clipboard.isEmpty()) {
			return false;
		}
		picked.clear();
		for (Target t : gui.targets()) {
			for (Object[] o : clipboard) {
				String id = (String) o[0];
				if (t.param(id) != null) {
					double at = Math.max(0, t.now()) + (double) o[1];
					t.put(id, at, (double) o[2]);
					if (t.curves() || t.eases().contains((String) o[3])) {
						t.ease(id, at, (String) o[3]);
					}
					pick(t, id, at);
				}
			}
		}
		ui.changed = true;
		return true;
	}

	private void keyMenu(Target t, String id, double at) {
		double mx = ui.mx;
		double my = ui.my;
		List<Ui.Entry> l = new ArrayList<>();
		l.add(Ui.Entry.of("clock", "Go to it", () -> Studio.seek(t.toProject(at))));
		l.add(Ui.Entry.of("curve", "Movement to the next…", () -> easeKeys(mx, my)));
		l.add(Ui.Entry.of("copy", "Copy", "Ctrl+C", true, this::copyKeys));
		l.add(Ui.Entry.of("save", "Paste at the playhead", "Ctrl+V", !clipboard.isEmpty(), this::pasteKeys));
		l.add(Ui.Entry.gap());
		l.add(Ui.Entry.of("trash", "Delete", "Del", true, this::deleteKeys));
		ui.menu(mx, my, l);
	}

	boolean key(int k) {
		if (k == Keys.letter('N')) {
			snap = !snap;
			return true;
		}
		return false;
	}
}
