package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Cut;
import net.veloclient.velo.devbuild.rewind.studio.Ease;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Swatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** A column of settings: groups that fold, a row per value with its keyframe button. */
final class Rows {

	static final double ROW = 21;
	private static final Map<String, Boolean> OPEN = new HashMap<>();

	private final Ui ui;
	private final Canvas c;
	double x;
	double y;
	double w;
	String path = "";

	Rows(Ui ui) {
		this.ui = ui;
		this.c = ui.c;
	}

	Rows at(double x, double y, double w, String path) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.path = path;
		return this;
	}

	private double valueX() {
		return x + w * 0.44;
	}

	private double valueW() {
		return w * 0.56 - 18;
	}

	/** A group's head; true = it is open. */
	boolean group(String name, boolean open, boolean touched, Runnable reset) {
		String key = path + "/" + name;
		boolean on = OPEN.getOrDefault(key, open);
		y += 3;
		c.rect(x - 10, y, w + 20, c.pixel(), Ui.LINE);
		boolean over = ui.over(x - 10, y, w + 20, 22);
		c.icon(on ? "down" : "next", x + 2, y + 11.5, 8, over ? Ui.TEXT : Ui.DIM);
		c.text(name, x + 11, y + 11.5, 9, Canvas.Face.BOLD, over || on ? Ui.TEXT : Ui.SOFT);
		if (touched && reset != null) {
			if (ui.icon(key + "/reset", "undo", x + w - 15, y + 3.5, 15, false, true, "Back to normal")) {
				reset.run();
				ui.changed = true;
			}
		}
		if (ui.click(key, x - 10, y, w - 8, 22)) {
			OPEN.put(key, !on);
		}
		y += 23;
		return on;
	}

	void head(String name) {
		c.text(name, x, y + 9, 8, Canvas.Face.BOLD, Ui.DIM);
		y += 18;
	}

	void note(String text) {
		for (String l : c.wrap(text, w, 8.5, Canvas.Face.TEXT)) {
			c.text(l, x, y + 7, 8.5, Ui.DIM);
			y += 12;
		}
		y += 4;
	}

	void gap(double by) {
		y += by;
	}

	private boolean out() {
		return !c.visible(x, y, w, ROW);
	}

	private void label(String text, boolean lit) {
		c.text(c.fit(text, w * 0.44 - 6, 9, Canvas.Face.TEXT), x, y + ROW / 2, 9, lit ? Ui.TEXT : Ui.SOFT);
	}

	/** All values of a list, folded by their groups; the first group is open. */
	void all(Target t, List<Param> params, String... open) {
		List<String> groups = new ArrayList<>();
		for (Param p : params) {
			if (!groups.contains(p.group())) {
				groups.add(p.group());
			}
		}
		List<String> opened = List.of(open);
		for (String g : groups) {
			boolean touched = false;
			for (Param p : params) {
				touched |= p.group().equals(g) && t.has(p.id());
			}
			if (group(g, opened.contains(g), touched, () -> params.stream().filter(p -> p.group().equals(g)).forEach(p -> t.clear(p.id())))) {
				for (Param p : params) {
					if (p.group().equals(g)) {
						param(t, p);
					}
				}
				y += 3;
			}
		}
	}

	/** One value. */
	void param(Target t, Param p) {
		if (out()) {
			y += ROW;
			return;
		}
		double now = t.now();
		double v = t.get(p, now);
		boolean animated = t.animated(p.id());
		boolean touched = t.has(p.id());
		String id = path + "/" + t.name + "/" + p.id();
		label(p.label(), touched);
		boolean overLabel = ui.over(x, y, w * 0.44, ROW);
		if (overLabel && ui.doubled) {
			t.clear(p.id());
			ui.changed = true;
		}
		if (ui.rightClick(x, y, w, ROW)) {
			menu(t, p, ui.mx, ui.my);
		}
		if (c.width(p.label(), 9, Canvas.Face.TEXT) > w * 0.44 - 6) {
			ui.tip(p.label(), x, y, w * 0.44, ROW);
		}
		double vx = valueX();
		double vw = valueW();
		double h = ROW - 4;
		double vy = y + 2;
		switch (p.type()) {
			case NUMBER, ANGLE -> {
				double range = p.max() - p.min();
				boolean bounded = range <= 1000 && p.type() == Param.Type.NUMBER;
				double per = p.type() == Param.Type.ANGLE ? 1 : bounded ? Math.max(p.step() / 4, range / 260) : Math.max(p.step(), 0.05);
				double fill = !bounded ? -1 : (v - p.min()) / range;
				double n = ui.number(id, v, p.show(v), per, fill, vx, vy, vw, h, p::parse);
				if (!Double.isNaN(n)) {
					double step = p.step() > 0 && !ui.shift ? p.step() : p.step() / 10;
					n = step > 0 ? Math.round(n / step) * step : n;
					t.set(p, p.clamp(n));
					ui.changed = true;
				}
			}
			case COLOR -> {
				int rgb = (int) v & 0xFFFFFF;
				c.round(vx, vy, vw, h, 4, rgb | 0xFF000000);
				c.outline(vx, vy, vw, h, 4, ui.over(vx, vy, vw, h) ? 0x66FFFFFF : Ui.EDGE);
				int lum = (rgb >> 16 & 255) * 3 + (rgb >> 8 & 255) * 6 + (rgb & 255);
				c.middle(String.format("%06X", rgb), vx + vw / 2, vy + h / 2, 8, Canvas.Face.MONO, lum > 1400 ? 0xFF101014 : 0xFFF2F2F2);
				if (ui.click(id, vx, vy, vw, h)) {
					ui.color(vx - 190, vy, rgb, to -> t.set(p, to));
				}
			}
			case TOGGLE -> {
				if (ui.toggle(id, v >= 0.5, vx + vw - 22, y + ROW / 2)) {
					t.set(p, v >= 0.5 ? 0 : 1);
					ui.changed = true;
				}
			}
			case CHOICE -> {
				int at = Math.max(0, Math.min(p.options().size() - 1, (int) Math.round(v)));
				choice(id, p.options().get(at), p.options(), vx, vy, vw, h, o -> t.set(p, p.options().indexOf(o)));
			}
		}
		key(t, p, animated, id);
		y += ROW;
	}

	private void key(Target t, Param p, boolean animated, String id) {
		double kx = x + w - 15;
		double ky = y + (ROW - 15) / 2;
		boolean here = animated && !Double.isNaN(t.near(p.id(), t.now()));
		boolean over = ui.over(kx, ky, 15, 15);
		int col = here ? Ui.KEY : animated ? Ui.alpha(Ui.KEY, 0.75) : over ? Ui.TEXT : 0xFF55505A;
		c.icon(here ? "key_on" : "key", kx + 7.5, ky + 7.5, 9.5, col);
		ui.tip(here ? "Remove this keyframe" : animated ? "Keyframe here" : "Animate this: first keyframe here", kx, ky, 15, 15);
		if (ui.click(id + "/key", kx, ky, 15, 15)) {
			t.flip(p);
			ui.changed = true;
		}
		if (ui.pressed[1] && over) {
			menu(t, p, ui.mx, ui.my);
		}
	}

	private void menu(Target t, Param p, double mx, double my) {
		List<Ui.Entry> l = new ArrayList<>();
		String id = p.id();
		boolean keys = t.animated(id);
		l.add(Ui.Entry.of("prev", "Previous keyframe", "", !Double.isNaN(t.beside(id, -1)), () -> Studio.seek(t.toProject(t.beside(id, -1)))));
		l.add(Ui.Entry.of("next", "Next keyframe", "", !Double.isNaN(t.beside(id, 1)), () -> Studio.seek(t.toProject(t.beside(id, 1)))));
		double here = keys ? t.near(id, t.now()) : Double.NaN;
		if (!Double.isNaN(here)) {
			l.add(Ui.Entry.of("curve", "Movement to the next…", () -> easing(ui, t, List.of(id), here, mx, my)));
		}
		l.add(Ui.Entry.gap());
		l.add(Ui.Entry.of("undo", "Back to normal", "Double-click", t.has(id), () -> {
			t.clear(id);
			ui.changed = true;
		}));
		if (keys) {
			l.add(Ui.Entry.of("trash", "Remove all keyframes", () -> {
				double v = t.get(p, t.now());
				t.clear(id);
				boolean a = Target.auto;
				Target.auto = false;
				t.set(p, v);
				Target.auto = a;
				ui.changed = true;
			}));
		}
		ui.menu(mx, my, l);
	}

	/** A drop-down of names. */
	void choice(String id, String now, List<String> options, double x, double y, double w, double h, Consumer<String> to) {
		boolean over = ui.over(x, y, w, h);
		c.round(x, y, w, h, 4, over ? Ui.FIELD_HOT : Ui.FIELD);
		c.outline(x, y, w, h, 4, over ? Ui.EDGE : Ui.LINE);
		c.text(c.fit(now, w - 20, 9, Canvas.Face.TEXT), x + 6, y + h / 2, 9, over ? Ui.TEXT : Ui.SOFT);
		c.icon("down", x + w - 9, y + h / 2, 7, Ui.DIM);
		if (ui.click(id, x, y, w, h)) {
			List<Ui.Entry> l = new ArrayList<>();
			for (String o : options) {
				l.add(Ui.Entry.pick(o, o.equals(now), () -> {
					to.accept(o);
					ui.changed = true;
				}));
			}
			ui.menu(x, y + h + 2, w, l);
		}
	}

	void choice(String label, String now, List<String> options, Consumer<String> to) {
		label(label, true);
		choice(path + "/" + label, now, options, valueX(), y + 2, valueW() + 18, ROW - 4, to);
		y += ROW;
	}

	/** A value that is chosen in a window of its own. */
	void pick(String label, String now, Runnable open) {
		label(label, true);
		double vx = valueX();
		double vw = valueW() + 18;
		boolean over = ui.over(vx, y + 2, vw, ROW - 4);
		c.round(vx, y + 2, vw, ROW - 4, 4, over ? Ui.FIELD_HOT : Ui.FIELD);
		c.text(c.fit(now, vw - 20, 8.5, Canvas.Face.TEXT), vx + 6, y + ROW / 2.0, 8.5, Ui.TEXT);
		c.icon("down", vx + vw - 9, y + ROW / 2.0, 7, Ui.DIM);
		if (ui.click(path + "/" + label, vx, y + 2, vw, ROW - 4)) {
			open.run();
		}
		y += ROW;
	}

	private static final int[] QUICK = {0xFFFFFF, 0x000000, 0xFFE11A, 0xFF8A1A, 0xFF2A2A, 0xFF4FD8, 0x8A3BFF, 0x2A8CFF, 0x2FE0FF, 0x3AFF5A};

	/** Outlines to pick from, one's own first, and the usual colors. */
	void outlines(Cut cut, Target t) {
		head("Outline");
		Map<String, Map<String, Double>> own = Studio.project.outlines;
		Map<String, Map<String, Double>> all = new LinkedHashMap<>(own);
		Cut.styles().forEach(all::putIfAbsent);
		int cols = 4;
		double each = (w - (cols - 1) * 5) / cols;
		double high = each * 0.86;
		int k = 0;
		boolean known = false;
		for (var e : all.entrySet()) {
			String n = e.getKey();
			double tx = x + k % cols * (each + 5);
			double ty = y + k / cols * (high + 17);
			k++;
			boolean on = cut.is(e.getValue());
			known |= on;
			if (!c.visible(tx, ty, each, high + 14)) {
				continue;
			}
			boolean over = ui.over(tx, ty, each, high + 14);
			int pw = (int) Math.max(1, c.px(each));
			int ph = (int) Math.max(1, c.px(high));
			c.small("outline " + n + e.getValue().hashCode(), tx, ty, each, high, () -> Swatch.outline(e.getValue(), pw, ph), 0xFFFFFFFF);
			c.outline(tx, ty, each, high, 4, on ? 1.5 : c.pixel(), on ? ui.accent : over ? 0x80FFFFFF : 0x18FFFFFF);
			c.middle(c.fit(n, each, 7.5, Canvas.Face.TEXT), tx + each / 2, ty + high + 7, 7.5, Canvas.Face.TEXT, on || over ? Ui.TEXT : Ui.DIM);
			if (ui.click(path + "/outline " + n, tx, ty, each, high + 14)) {
				cut.style(e.getValue());
				ui.changed = true;
			}
			if (own.containsKey(n) && ui.rightClick(tx, ty, each, high + 14)) {
				ui.menu(ui.mx, ui.my, List.of(Ui.Entry.of("trash", "Delete", () -> {
					own.remove(n);
					ui.changed = true;
				})));
			}
		}
		y += (k + cols - 1) / cols * (high + 17) + 2;
		double dot = (w - (QUICK.length - 1) * 4) / QUICK.length;
		double high2 = Math.min(dot, 16);
		for (int i = 0; i < QUICK.length; i++) {
			double qx = x + i * (dot + 4);
			int rgb = QUICK[i];
			boolean on = (int) t.get(Cut.param("line_color"), t.now()) == rgb && (int) t.get(Cut.param("line_color2"), t.now()) == rgb;
			c.round(qx, y, dot, high2, 4, rgb | 0xFF000000);
			c.outline(qx, y, dot, high2, 4, on ? 1.5 : c.pixel(), on ? ui.accent : ui.over(qx, y, dot, high2) ? 0xAAFFFFFF : Ui.EDGE);
			if (ui.click(path + "/quick " + i, qx, y, dot, high2)) {
				t.set(Cut.param("line_color"), rgb);
				t.set(Cut.param("line_color2"), rgb);
				if (t.get(Cut.param("line"), t.now()) < 0.5) {
					t.set(Cut.param("line"), 9);
				}
				ui.changed = true;
			}
		}
		y += high2 + 7;
		if (!known && button("save", "Keep as my outline", false, true)) {
			int n = 1;
			while (own.containsKey("Mine " + n)) {
				n++;
			}
			own.put("Mine " + n, cut.styled(t.now()));
			ui.changed = true;
		}
	}

	void toggle(String label, boolean on, Consumer<Boolean> to) {
		label(label, true);
		if (ui.toggle(path + "/" + label, on, x + w - 22, y + ROW / 2)) {
			to.accept(!on);
			ui.changed = true;
		}
		y += ROW;
	}

	void number(String label, double v, double min, double max, double step, String unit, Consumer<Double> to) {
		label(label, true);
		Param p = Param.num(label, label, "", min, max, step, 0, unit);
		double n = ui.number(path + "/" + label, v, p.show(v), max - min > 1000 ? step : Math.max(step / 4, (max - min) / 260),
				max - min > 1000 ? -1 : (v - min) / (max - min), valueX(), y + 2, valueW() + 18, ROW - 4, p::parse);
		if (!Double.isNaN(n)) {
			to.accept(p.clamp(step > 0 ? Math.round(n / step) * step : n));
			ui.changed = true;
		}
		y += ROW;
	}

	void name(String label, String v, Consumer<String> to) {
		label(label, true);
		String t = ui.field(path + "/" + label, v, "", valueX(), y + 2, valueW() + 18, ROW - 4, false);
		if (t != null) {
			to.accept(t);
			ui.changed = true;
		}
		y += ROW;
	}

	boolean button(String icon, String label, boolean main, boolean enabled) {
		boolean r = ui.button(path + "/" + label, icon, label, x, y + 2, w, 20, main, enabled);
		y += 25;
		return r;
	}

	/** Two or three buttons in a line; gives the pressed one or -1. */
	int buttons(String... iconsAndLabels) {
		int n = iconsAndLabels.length / 2;
		double each = (w - (n - 1) * 5) / n;
		int r = -1;
		for (int i = 0; i < n; i++) {
			if (ui.button(path + "/" + iconsAndLabels[i * 2 + 1], iconsAndLabels[i * 2], iconsAndLabels[i * 2 + 1], x + i * (each + 5), y + 2, each, 20, false, true)) {
				r = i;
			}
		}
		y += 25;
		return r;
	}

	// ---- how a value gets from one key to the next ----

	private static double[] copied;

	static void easing(Ui ui, Target t, List<String> ids, double at, double x, double y) {
		easing(ui, x, y, t.ease(ids.get(0), at), t.eases(), t.curves(), e -> ids.forEach(id -> t.ease(id, at, e)));
	}

	static void easing(Ui ui, double x, double y, String was, List<String> names, boolean curves, Consumer<String> to) {
		Ui.Popup p = new Ui.Popup() {
			String now = was;
			int grip = -1;

			private void take(String e) {
				now = e;
				to.accept(e);
				ui.changed = true;
			}

			@Override
			void draw(Ui u) {
				Canvas c = u.c;
				int cols = 4;
				double each = (w - 16) / cols;
				double ty = y + 8;
				for (int i = 0; i < names.size(); i++) {
					String n = names.get(i);
					double tx = x + 8 + i % cols * each;
					double yy = ty + i / cols * 46;
					boolean on = n.equals(now);
					boolean over = u.over(tx, yy, each - 4, 42);
					c.round(tx, yy, each - 4, 42, 4, on ? Ui.alpha(u.accent, 0.18) : over ? Ui.HOVER : Ui.FIELD);
					curve(c, n, tx + 7, yy + 6, each - 18, 20, on ? u.accent : Ui.SOFT);
					c.middle(c.fit(n, each - 8, 7, Canvas.Face.TEXT), tx + (each - 4) / 2, yy + 35, 7, Canvas.Face.TEXT, on ? Ui.TEXT : Ui.DIM);
					if (u.click("ease/" + i, tx, yy, each - 4, 42)) {
						take(n);
					}
				}
				if (!curves) {
					return;
				}
				double by = ty + (names.size() + cols - 1) / cols * 46 + 4;
				double size = w - 16;
				double bh = 104;
				double[] b = Ease.bezier(now);
				boolean own = b != null;
				if (b == null) {
					b = new double[] {0.3, 0, 0.3, 1};
				}
				c.round(x + 8, by, size, bh, 5, own ? Ui.FIELD : 0xFF131317);
				// room above and below: a curve may overshoot
				double x0 = x + 20;
				double wx = size - 24;
				double y0 = by + bh - 24;
				double hy = bh - 48;
				c.fine(x0, y0, wx, c.pixel(), Ui.LINE);
				c.fine(x0, y0 - hy, wx, c.pixel(), Ui.LINE);
				double[] px = {x0, x0 + b[0] * wx, x0 + b[2] * wx, x0 + wx};
				double[] py = {y0, y0 - b[1] * hy, y0 - b[3] * hy, y0 - hy};
				int col = own ? u.accent : Ui.DIM;
				double lx = px[0];
				double ly = py[0];
				for (int i = 1; i <= 40; i++) {
					double q = i / 40.0;
					double m = 1 - q;
					double nx = m * m * m * px[0] + 3 * m * m * q * px[1] + 3 * m * q * q * px[2] + q * q * q * px[3];
					double ny = m * m * m * py[0] + 3 * m * m * q * py[1] + 3 * m * q * q * py[2] + q * q * q * py[3];
					c.line(lx, ly, nx, ny, 1.6, col);
					lx = nx;
					ly = ny;
				}
				c.line(px[0], py[0], px[1], py[1], 1, 0x55FFFFFF);
				c.line(px[3], py[3], px[2], py[2], 1, 0x55FFFFFF);
				c.circle(px[1], py[1], 4, Ui.KEY);
				c.circle(px[2], py[2], 4, Ui.KEY);
				if (u.hold("ease curve", x + 8, by, size, bh)) {
					if (u.pressed[0]) {
						grip = Math.hypot(u.mx - px[1], u.my - py[1]) < Math.hypot(u.mx - px[2], u.my - py[2]) ? 0 : 2;
					}
					if (grip >= 0) {
						b[grip] = Math.max(0, Math.min(1, (u.mx - x0) / wx));
						b[grip + 1] = Math.max(-0.4, Math.min(1.4, (y0 - u.my) / hy));
						take(Ease.bezierName(b[0], b[1], b[2], b[3]));
					}
				}
				c.text(own ? "Own curve" : "Drag for an own curve", x + 14, by + 9, 7.5, Ui.DIM);
				if (own && u.icon("ease copy", "copy", x + w - 26, by + 3, 14, false, true, "Copy this curve")) {
					copied = b.clone();
				}
				if (copied != null && u.icon("ease paste", "save", x + w - 42, by + 3, 14, false, true, "Use the copied curve")) {
					take(Ease.bezierName(copied[0], copied[1], copied[2], copied[3]));
				}
			}
		};
		p.w = 236;
		p.h = 12 + (names.size() + 3) / 4 * 46 + (curves ? 112 : 0);
		p.x = x - p.w / 2;
		p.y = y - p.h - 8;
		ui.open(p);
	}

	/** A little picture of an easing. */
	static void curve(Canvas c, String ease, double x, double y, double w, double h, int col) {
		double lx = x;
		double ly = y + h;
		for (int i = 1; i <= 22; i++) {
			double q = i / 22.0;
			double v = ease.equals("Hold") ? q < 1 ? 0 : 1 : Ease.apply(ease, q);
			double nx = x + q * w;
			double ny = y + h - v * h;
			c.line(lx, ly, nx, ny, 1.3, col);
			lx = nx;
			ly = ny;
		}
	}
}
