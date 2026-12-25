package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.util.Keys;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The studio's widgets. Everything is drawn anew each frame and answers right there whether it was used; what is held or
 * typed into is remembered by name. Lengths are the editor's own units (1280 x 720 at 1080p).
 */
final class Ui {

	static final int TEXT = 0xFFEDE6E6;
	static final int KEY = 0xFFFFC857;
	static final int BAD = 0xFFFF6B6B;
	static final int GOOD = 0xFF6BE39A;

	// the rest depends on the style the client is in: see theme()
	static int BG;
	static int PANEL;
	static int RAISED;
	static int HOVER;
	static int FIELD;
	static int FIELD_HOT;
	static int LINE;
	static int EDGE;
	static int SOFT;
	static int DIM;
	/** The top bar and the one with the play button. */
	static int BAR;
	/** Menus, tips and dialogs. */
	static int POPUP;
	static int TIP;
	static int TRACK;
	static int VEIL;
	static int TOOLS;
	static int LANE;
	static int LANE_MAIN;
	static int LANE_OFF;
	/** What a clip's colour is mixed into. */
	static int CLIP;

	/** The client's Glass style: the panels are translucent cards over the soft picture. */
	boolean glass;
	/** Round corners of the glass cards. */
	double round = 9;

	private void theme() {
		glass = host.glass();
		round = Math.min(15, host.radius(9));
		if (glass) {
			BG = 0xFF0B0B0E;
			PANEL = host.tint(0x500C0C11);
			BAR = host.tint(0x420C0C11);
			RAISED = 0x17FFFFFF;
			HOVER = 0x2BFFFFFF;
			FIELD = 0x47000000;
			FIELD_HOT = 0x2E000000;
			LINE = 0x14FFFFFF;
			EDGE = 0x2EFFFFFF;
			SOFT = 0xFFCDC6C8;
			DIM = 0xFFA39B9E;
			POPUP = 0xF0141418;
			TIP = 0xF026262D;
			TRACK = 0x33FFFFFF;
			VEIL = 0x73000000;
			TOOLS = 0;
			LANE = 0x0BFFFFFF;
			LANE_MAIN = 0x17FFFFFF;
			LANE_OFF = 0x73101014;
			CLIP = 0xA6101014;
		} else {
			BG = 0xFF0D0D10;
			PANEL = 0xFF141417;
			BAR = 0xFF111114;
			RAISED = 0xFF1C1C21;
			HOVER = 0xFF26262C;
			FIELD = 0xFF0F0F12;
			FIELD_HOT = 0xFF18181D;
			LINE = 0x17FFFFFF;
			EDGE = 0x24FFFFFF;
			SOFT = 0xFFB3A8A9;
			DIM = 0xFF8E8384;
			POPUP = 0xFF1A1A1F;
			TIP = 0xFF2A2A31;
			TRACK = 0xFF2E2E35;
			VEIL = 0x99000000;
			TOOLS = 0xFF17171B;
			LANE = 0xFF17171B;
			LANE_MAIN = 0xFF1B1B20;
			LANE_OFF = 0x8017171B;
			CLIP = 0xFF16161A;
		}
	}

	/** The background of a part of the editor: a flat rectangle, or a card of glass with light on its upper edge. */
	void panel(double x, double y, double w, double h, int color) {
		if (!glass) {
			c.rect(x, y, w, h, color);
			return;
		}
		c.round(x, y, w, h, round, color);
		c.outline(x, y, w, h, round, c.pixel(), 0x24FFFFFF);
		c.fine(x + round, y, w - round * 2, c.pixel(), 0x38FFFFFF);
	}

	/** What the window offers. */
	interface Host {
		String paste();

		void copy(String text);

		boolean glass();

		/** A glass colour as dark as the user wants glass. */
		int tint(int argb);

		double radius(double base);

		int accent();

		int onAccent();
	}

	final Canvas c;
	final Host host;
	int accent = -1;
	int onAccent = 0xFF101014;

	// ---- what the user did since the last frame ----

	double mx = -100;
	double my = -100;
	double lastX;
	double lastY;
	/** The test presses the buttons, not the real mouse. */
	boolean testing;
	boolean shift;
	boolean ctrl;
	final boolean[] down = new boolean[3];
	final boolean[] pressed = new boolean[3];
	final boolean[] released = new boolean[3];
	boolean doubled;
	double wheel;
	final List<Integer> keys = new ArrayList<>();
	final StringBuilder typed = new StringBuilder();
	double now;
	double dt = 0.016;

	/** What holds the mouse (null = nothing) and where it was taken. */
	String active;
	double grabX;
	double grabY;
	boolean moved;
	/** What is typed into. */
	String focus;
	/** Something in the project changed and hasn't been remembered for undo yet. */
	boolean changed;

	private final Map<String, Double> ease = new HashMap<>();
	private final Map<String, double[]> scrolls = new HashMap<>();

	Ui(Canvas c, Host host) {
		this.c = c;
		this.host = host;
		theme();
	}

	// ---- layers: what is on top gets the mouse ----

	private record Cover(double x, double y, double w, double h, int level) {
	}

	private List<Cover> covers = new ArrayList<>();
	private List<Cover> next = new ArrayList<>();
	private int level;
	private boolean wheelUsed;

	void begin(double seconds) {
		dt = Math.min(0.1, Math.max(0.001, seconds - now));
		now = seconds;
		covers = next;
		next = new ArrayList<>();
		level = 0;
		wheelUsed = false;
		tip = null;
		theme();
		accent = host.accent() | 0xFF000000;
		onAccent = host.onAccent() | 0xFF000000;
		for (int i = 0; i < 3; i++) {
			if (pressed[i]) {
				grabX = mx;
				grabY = my;
				moved = false;
			}
		}
		if (Math.hypot(mx - grabX, my - grabY) > 2.5) {
			moved = true;
		}
	}

	void end() {
		popups();
		drawTip();
		if (released[0] || released[1] || released[2]) {
			if (!down[0] && !down[1] && !down[2]) {
				active = null;
			}
		}
		if (pressed[0] && focus != null && !focusSeen) {
			focus = null;
		}
		focusSeen = false;
		for (int i = 0; i < 3; i++) {
			pressed[i] = false;
			released[i] = false;
		}
		doubled = false;
		wheel = 0;
		keys.clear();
		typed.setLength(0);
		lastX = mx;
		lastY = my;
	}

	/** Something went wrong in the middle of a frame: lets go of everything and starts the next one clean. */
	void recover() {
		popups.clear();
		late.clear();
		covers = new ArrayList<>();
		next = new ArrayList<>();
		level = 0;
		active = null;
		focus = null;
		focusSeen = false;
		tip = null;
		java.util.Arrays.fill(down, false);
		java.util.Arrays.fill(pressed, false);
		java.util.Arrays.fill(released, false);
		doubled = false;
		wheel = 0;
		keys.clear();
		typed.setLength(0);
	}

	/** From here to {@link #raise}(-1) things lie over the rest. */
	void raise(int by) {
		level += by;
	}

	/** Nothing below this rectangle gets the mouse. */
	void cover(double x, double y, double w, double h) {
		next.add(new Cover(x, y, w, h, level));
	}

	private boolean covered() {
		for (Cover r : covers) {
			if (r.level > level && mx >= r.x && my >= r.y && mx < r.x + r.w && my < r.y + r.h) {
				return true;
			}
		}
		return false;
	}

	boolean in(double x, double y, double w, double h) {
		return mx >= x && my >= y && mx < x + w && my < y + h && !c.clipped(mx, my) && !covered();
	}

	/** Under the mouse, and nothing else is being dragged. */
	boolean over(double x, double y, double w, double h) {
		return active == null && in(x, y, w, h);
	}

	/** Takes the mouse when it is pressed here; true while held. */
	boolean hold(String id, double x, double y, double w, double h) {
		if (pressed[0] && active == null && in(x, y, w, h)) {
			active = id;
		}
		return id.equals(active);
	}

	boolean held(String id) {
		return id.equals(active);
	}

	/** Pressed and let go here. */
	boolean click(String id, double x, double y, double w, double h) {
		return hold(id, x, y, w, h) && released[0] && in(x, y, w, h);
	}

	boolean rightClick(double x, double y, double w, double h) {
		return pressed[1] && over(x, y, w, h);
	}

	boolean let(String id) {
		return id.equals(active) && released[0];
	}

	double wheel(double x, double y, double w, double h) {
		if (wheel == 0 || wheelUsed || !in(x, y, w, h)) {
			return 0;
		}
		wheelUsed = true;
		return wheel;
	}

	boolean key(int key) {
		return focus == null && keys.contains(key);
	}

	/** 0..1 softly following {@code on}. */
	double soft(String id, boolean on) {
		double v = ease.getOrDefault(id, on ? 1.0 : 0.0);
		v += ((on ? 1 : 0) - v) * (1 - Math.exp(-dt * 18));
		if (Math.abs((on ? 1 : 0) - v) < 0.004) {
			v = on ? 1 : 0;
		}
		ease.put(id, v);
		return v;
	}

	static int mix(int a, int b, double k) {
		k = Math.max(0, Math.min(1, k));
		int r = 0;
		for (int i = 0; i < 32; i += 8) {
			int x = a >>> i & 255;
			int y = b >>> i & 255;
			r |= (int) Math.round(x + (y - x) * k) << i;
		}
		return r;
	}

	static int alpha(int c, double a) {
		return c & 0xFFFFFF | (int) Math.round((c >>> 24) * Math.max(0, Math.min(1, a))) << 24;
	}

	// ---- tips ----

	private String tip;
	private String tipWas;
	private double tipSince;

	void tip(String text, double x, double y, double w, double h) {
		if (text != null && !text.isEmpty() && over(x, y, w, h)) {
			tip = text;
		}
	}

	private void drawTip() {
		if (tip == null || !tip.equals(tipWas) || pressed[0]) {
			tipWas = tip;
			tipSince = now;
			return;
		}
		if (now - tipSince < 0.45) {
			return;
		}
		List<String> lines = c.wrap(tip, 230, 8.5, Canvas.Face.TEXT);
		double wide = 0;
		for (String l : lines) {
			wide = Math.max(wide, c.width(l, 8.5, Canvas.Face.TEXT));
		}
		double tw = wide + 14;
		double th = lines.size() * 12 + 7;
		double x = Math.max(4, Math.min(c.w - tw - 4, mx - tw / 2));
		double y = my + 18;
		if (y + th > c.h - 4) {
			y = my - th - 8;
		}
		c.layer();
		c.shadow(x, y, tw, th, 8, 0x66000000);
		c.round(x, y, tw, th, 5, TIP);
		c.outline(x, y, tw, th, 5, EDGE);
		for (int i = 0; i < lines.size(); i++) {
			c.text(lines.get(i), x + 7, y + 9.5 + i * 12, 8.5, TEXT);
		}
	}

	// ---- buttons ----

	/** A plain button; {@code main} = the one to press. */
	boolean button(String id, String icon, String label, double x, double y, double w, double h, boolean main, boolean enabled) {
		boolean over = enabled && over(x, y, w, h);
		double k = soft(id, over || held(id) && enabled);
		double fade = c.fade;
		c.fade = fade * (enabled ? 1 : 0.4);
		c.round(x, y, w, h, 5, main ? mix(accent, 0xFFFFFFFF, k * 0.18) : mix(RAISED, HOVER, k));
		if (!main) {
			c.outline(x, y, w, h, 5, LINE);
		}
		int col = main ? onAccent : mix(SOFT, TEXT, k);
		double tw = label.isEmpty() ? 0 : c.width(label, 9, Canvas.Face.BOLD);
		double iw = icon == null ? 0 : label.isEmpty() ? 11 : 15;
		double tx = x + (w - tw - iw) / 2;
		if (icon != null) {
			c.icon(icon, tx + 5.5, y + h / 2, 11, col);
		}
		if (tw > 0) {
			c.text(c.fit(label, w - iw - 6, 9, Canvas.Face.BOLD), tx + iw, y + h / 2, 9, Canvas.Face.BOLD, col);
		}
		c.fade = fade;
		return enabled && click(id, x, y, w, h);
	}

	/** An icon with nothing around it until the mouse is there. */
	boolean icon(String id, String icon, double x, double y, double size, boolean on, boolean enabled, String tip) {
		boolean over = enabled && over(x, y, size, size);
		double k = soft(id, over);
		if (on) {
			c.round(x, y, size, size, 4, alpha(accent, 0.16 + 0.08 * k));
		} else if (k > 0) {
			c.round(x, y, size, size, 4, alpha(HOVER, k));
		}
		c.icon(icon, x + size / 2, y + size / 2, size * 0.62, alpha(on ? accent : mix(SOFT, TEXT, k), enabled ? 1 : 0.3));
		tip(tip, x, y, size, size);
		return enabled && click(id, x, y, size, size);
	}

	/** Choices side by side; gives the picked one. */
	int segments(String id, List<String> names, int now, double x, double y, double w, double h) {
		c.round(x, y, w, h, 5, FIELD);
		double each = w / names.size();
		int out = now;
		for (int i = 0; i < names.size(); i++) {
			double bx = x + i * each;
			String bid = id + "/" + i;
			double on = soft(bid + "+", i == now);
			if (on > 0) {
				c.round(bx + 1.5, y + 1.5, each - 3, h - 3, 4, alpha(HOVER, on));
			}
			boolean over = over(bx, y, each, h);
			c.middle(c.fit(names.get(i), each - 4, 8.5, i == now ? Canvas.Face.BOLD : Canvas.Face.TEXT), bx + each / 2, y + h / 2, 8.5,
					i == now ? Canvas.Face.BOLD : Canvas.Face.TEXT, i == now ? TEXT : over ? SOFT : DIM);
			if (click(bid, bx, y, each, h)) {
				out = i;
			}
		}
		return out;
	}

	boolean toggle(String id, boolean on, double x, double cy) {
		double k = soft(id + "+", on);
		double w = 22;
		double h = 12;
		double y = cy - h / 2;
		c.round(x, y, w, h, 6, mix(TRACK, accent, k));
		c.circle(x + 6 + (w - 12) * k, cy, 4.2, mix(0xFFB9B2B3, onAccent, k));
		return click(id, x - 2, y - 2, w + 4, h + 4);
	}

	// ---- typing ----

	private boolean focusSeen;
	private String was;
	private int caret;
	private int mark;
	private double caretAt;
	private double textScroll;
	/** The text of the focused field while it is typed. */
	private String draft = "";
	/** The field that was left with Enter or a click elsewhere, for one frame. */
	private String left;
	private String leftText;

	void type(String id, String text) {
		leave(true);
		focus = id;
		was = text;
		draft = text;
		caret = text.length();
		mark = 0;
		caretAt = now;
		textScroll = 0;
		focusSeen = true;
	}

	private void leave(boolean keep) {
		if (focus != null) {
			left = focus;
			leftText = keep ? draft : was;
		}
		focus = null;
	}

	/**
	 * A line of text. Gives the new text when it was changed: at every letter if {@code live}, else once it is left.
	 */
	String field(String id, String value, String hint, double x, double y, double w, double h, boolean live) {
		return field(id, value, hint, x, y, w, h, live, false, 9);
	}

	String field(String id, String value, String hint, double x, double y, double w, double h, boolean live, boolean lines, double size) {
		String out = null;
		boolean mine = id.equals(focus);
		boolean over = in(x, y, w, h);
		if (!mine && click(id, x, y, w, h)) {
			type(id, value);
			mine = true;
		}
		if (left != null && left.equals(id) && !mine) {
			String t = leftText;
			left = null;
			if (!t.equals(value)) {
				out = t;
			}
		}
		c.round(x, y, w, h, 4, FIELD);
		c.outline(x, y, w, h, 4, mine ? alpha(accent, 0.7) : over ? EDGE : LINE);
		if (mine) {
			focusSeen = true;
			String before = draft;
			edit(lines);
			if (id.equals(focus)) {
				if (live && !draft.equals(before)) {
					out = draft;
				}
				if (pressed[0] && !over) {
					leave(true);
					if (left != null && !leftText.equals(value)) {
						out = leftText;
					}
					left = null;
				}
			} else {
				if (left != null && !leftText.equals(value)) {
					out = leftText;
				}
				left = null;
			}
		}
		String shown = id.equals(focus) ? draft : out != null ? out : value;
		if (id.startsWith("secret")) {
			shown = "•".repeat(shown.length());
		}
		c.clip(x + 1, y + 1, w - 2, h - 2);
		if (lines) {
			area(id, shown, hint, x, y, w, h, size);
		} else {
			line(id, shown, hint, x, y, w, h, size);
		}
		c.unclip();
		return out;
	}

	private void line(String id, String shown, String hint, double x, double y, double w, double h, double size) {
		boolean mine = id.equals(focus);
		double cy = y + h / 2;
		double cw = c.width(shown.substring(0, mine ? Math.min(caret, shown.length()) : 0), size, Canvas.Face.TEXT);
		if (mine) {
			textScroll = Math.max(cw - (w - 12), Math.min(textScroll, cw));
			textScroll = Math.max(0, textScroll);
		}
		double tx = x + 6 - (mine ? textScroll : 0);
		if (mine && caret != mark) {
			double a = c.width(shown.substring(0, Math.min(caret, mark)), size, Canvas.Face.TEXT);
			double b = c.width(shown.substring(0, Math.max(caret, mark)), size, Canvas.Face.TEXT);
			c.rect(tx + a, y + 3, b - a, h - 6, alpha(accent, 0.28));
		}
		if (shown.isEmpty() && !mine) {
			c.text(hint, tx, cy, size, DIM);
		} else {
			c.text(mine ? shown : c.fit(shown, w - 10, size, Canvas.Face.TEXT), tx, cy, size, TEXT);
		}
		if (mine) {
			if ((now - caretAt) % 1 < 0.55) {
				c.rect(tx + cw, y + 4, 1, h - 8, accent);
			}
			if (down[0] && id.equals(active) || pressed[0] && in(x, y, w, h)) {
				active = id;
				int at = hit(shown, mx - tx, size);
				if (moved || !pressed[0] && !was.equals(draft)) {
					caret = at;
				}
				if (pressed[0]) {
					caret = at;
					mark = at;
				}
				if (doubled) {
					mark = 0;
					caret = shown.length();
				}
			}
		}
	}

	private String wrapped;
	private double wrappedW;
	private double wrappedSize;
	private List<int[]> wrappedRows = List.of();

	/** Where a text breaks to fit: begin and end of every row, without the space it broke at. */
	private List<int[]> rows(String t, double w, double size) {
		if (t.equals(wrapped) && w == wrappedW && size == wrappedSize) {
			return wrappedRows;
		}
		List<int[]> l = new ArrayList<>();
		int from = 0;
		for (String line : t.split("\n", -1)) {
			int end = from + line.length();
			int at = from;
			while (c.width(t.substring(at, end), size, Canvas.Face.TEXT) > w) {
				int cut = at + 1;
				int space = -1;
				while (cut < end && c.width(t.substring(at, cut + 1), size, Canvas.Face.TEXT) <= w) {
					cut++;
				}
				for (int i = cut; i > at; i--) {
					if (t.charAt(i) == ' ') {
						space = i;
						break;
					}
				}
				l.add(new int[] {at, space > 0 ? space : cut});
				at = space > 0 ? space + 1 : cut;
			}
			l.add(new int[] {at, end});
			from = end + 1;
		}
		wrapped = t;
		wrappedW = w;
		wrappedSize = size;
		wrappedRows = l;
		return l;
	}

	private void area(String id, String shown, String hint, double x, double y, double w, double h, double size) {
		boolean mine = id.equals(focus);
		double row = size * 1.4;
		if (shown.isEmpty() && !mine) {
			double hy = y + 4;
			for (String l : c.wrap(hint, w - 14, size, Canvas.Face.TEXT)) {
				c.text(l, x + 6, hy + row / 2, size, DIM);
				hy += row;
			}
			return;
		}
		List<int[]> rows = rows(shown, w - 14, size);
		if (mine && upDown != 0) {
			for (int k = 0; k < rows.size(); k++) {
				if (caret >= rows.get(k)[0] && caret <= rows.get(k)[1]) {
					int to = Math.max(0, Math.min(rows.size() - 1, k + upDown));
					double cx = c.width(shown.substring(rows.get(k)[0], caret), size, Canvas.Face.TEXT);
					caret = to == k ? upDown < 0 ? 0 : shown.length() : rows.get(to)[0] + hit(shown.substring(rows.get(to)[0], rows.get(to)[1]), cx, size);
					if (!shift) {
						mark = caret;
					}
					break;
				}
			}
		}
		upDown = 0;
		double room = h - 8;
		double off = 0;
		if (mine) {
			double turn = wheel(x, y, w, h);
			if (turn != 0) {
				textScroll -= turn * row * 2;
			} else if (caretAt == now) {
				for (int k = 0; k < rows.size(); k++) {
					if (caret >= rows.get(k)[0] && caret <= rows.get(k)[1]) {
						textScroll = Math.max((k + 1) * row - room, Math.min(textScroll, k * row));
						break;
					}
				}
			}
			textScroll = Math.max(0, Math.min(textScroll, rows.size() * row - room));
			off = textScroll;
		}
		double ry = y + 4 - off;
		for (int k = 0; k < rows.size(); k++) {
			int at = rows.get(k)[0];
			int end = rows.get(k)[1];
			String r = shown.substring(at, end);
			if (mine) {
				int a = Math.max(Math.min(caret, mark), at);
				int b = Math.min(Math.max(caret, mark), end);
				if (b > a) {
					double xa = c.width(r.substring(0, a - at), size, Canvas.Face.TEXT);
					double xb = c.width(r.substring(0, b - at), size, Canvas.Face.TEXT);
					c.rect(x + 6 + xa, ry, xb - xa, row, alpha(accent, 0.28));
				}
				if (caret >= at && caret <= end && (now - caretAt) % 1 < 0.55 && (k + 1 == rows.size() || caret < rows.get(k + 1)[0])) {
					c.rect(x + 6 + c.width(r.substring(0, caret - at), size, Canvas.Face.TEXT), ry + 1, 1, row - 2, accent);
				}
				if ((pressed[0] || down[0] && id.equals(active) && moved) && in(x, y, w, h) && (my >= ry || k == 0) && (my < ry + row || k + 1 == rows.size())) {
					active = id;
					caret = at + hit(r, mx - x - 6, size);
					if (pressed[0]) {
						mark = caret;
					}
				}
			}
			if (ry > y - row && ry < y + h) {
				c.text(r, x + 6, ry + row / 2, size, TEXT);
			}
			ry += row;
		}
	}

	/** Up or down was pressed in a field with several lines. */
	private int upDown;

	private int hit(String t, double x, double size) {
		double last = 0;
		for (int i = 1; i <= t.length(); i++) {
			double cw = c.width(t.substring(0, i), size, Canvas.Face.TEXT);
			if (x < (last + cw) / 2) {
				return i - 1;
			}
			last = cw;
		}
		return t.length();
	}

	private void insert(String t) {
		int a = Math.min(caret, mark);
		int b = Math.max(caret, mark);
		draft = draft.substring(0, a) + t + draft.substring(b);
		caret = a + t.length();
		mark = caret;
	}

	private void edit(boolean lines) {
		if (typed.length() > 0) {
			insert(typed.toString());
			caretAt = now;
		}
		for (int k : keys) {
			caretAt = now;
			if (k == Keys.ESCAPE) {
				leave(false);
				used(k);
				return;
			} else if ((k == Keys.ENTER || k == Keys.KP_ENTER) && lines && !ctrl) {
				insert("\n");
			} else if (k == Keys.ENTER || k == Keys.KP_ENTER || k == Keys.TAB) {
				leave(true);
				used(k);
				return;
			} else if (k == Keys.BACKSPACE) {
				if (caret == mark && caret > 0) {
					mark = ctrl ? word(-1) : caret - 1;
				}
				insert("");
			} else if (k == Keys.DELETE) {
				if (caret == mark && caret < draft.length()) {
					mark = ctrl ? word(1) : caret + 1;
				}
				insert("");
			} else if (k == Keys.LEFT || k == Keys.RIGHT) {
				int dir = k == Keys.LEFT ? -1 : 1;
				if (caret != mark && !shift) {
					caret = dir < 0 ? Math.min(caret, mark) : Math.max(caret, mark);
				} else {
					caret = ctrl ? word(dir) : Math.max(0, Math.min(draft.length(), caret + dir));
				}
				if (!shift) {
					mark = caret;
				}
			} else if (lines && (k == Keys.UP || k == Keys.DOWN)) {
				upDown = k == Keys.UP ? -1 : 1;
			} else if (k == Keys.HOME || k == Keys.END) {
				caret = k == Keys.HOME ? 0 : draft.length();
				if (!shift) {
					mark = caret;
				}
			} else if (ctrl && k == Keys.letter('A')) {
				mark = 0;
				caret = draft.length();
			} else if (ctrl && (k == Keys.letter('C') || k == Keys.letter('X'))) {
				if (caret != mark) {
					host.copy(draft.substring(Math.min(caret, mark), Math.max(caret, mark)));
					if (k == Keys.letter('X')) {
						insert("");
					}
				}
			} else if (ctrl && k == Keys.letter('V')) {
				String t = host.paste();
				if (t != null) {
					insert(lines ? t.replace("\r", "") : t.replaceAll("[\r\n]+", " "));
				}
			}
		}
		keys.clear();
	}

	private void used(int key) {
		keys.clear();
	}

	private int word(int dir) {
		int i = caret;
		if (dir < 0) {
			while (i > 0 && draft.charAt(i - 1) == ' ') {
				i--;
			}
			while (i > 0 && draft.charAt(i - 1) != ' ') {
				i--;
			}
		} else {
			while (i < draft.length() && draft.charAt(i) == ' ') {
				i++;
			}
			while (i < draft.length() && draft.charAt(i) != ' ') {
				i++;
			}
		}
		return i;
	}

	// ---- numbers ----

	private double dragFrom;
	private double dragSum;

	/**
	 * A number to drag sideways (Shift = finer, Ctrl = coarser) or to click and type. {@code fill} (0..1, or below 0 for none)
	 * draws how much of its range it is. NaN = nothing happened.
	 */
	double number(String id, double value, String shown, double perPixel, double fill, double x, double y, double w, double h,
			java.util.function.Function<String, Double> parse) {
		if ((id + "#").equals(focus) || (id + "#").equals(left)) {
			String t = field(id + "#", shown, "", x, y, w, h, false);
			Double v = t == null ? null : parse.apply(t);
			return v == null ? Double.NaN : v;
		}
		boolean hold = hold(id, x, y, w, h);
		boolean over = over(x, y, w, h);
		double k = soft(id, over || hold);
		c.round(x, y, w, h, 4, mix(FIELD, FIELD_HOT, k));
		if (fill >= 0) {
			double fw = Math.max(0, Math.min(1, fill)) * (w - 2);
			c.clip(x + 1, y + 1, fw, h - 2);
			c.round(x + 1, y + 1, w - 2, h - 2, 3, alpha(accent, 0.14 + 0.1 * k));
			c.unclip();
		}
		c.outline(x, y, w, h, 4, hold ? alpha(accent, 0.6) : k > 0.05 ? EDGE : LINE);
		c.middle(c.fit(shown, w - 6, 9, Canvas.Face.MONO), x + w / 2, y + h / 2, 9, Canvas.Face.MONO, mix(SOFT, TEXT, k));
		if (hold && pressed[0]) {
			dragFrom = value;
			dragSum = 0;
		}
		if (hold && released[0] && !moved && in(x, y, w, h)) {
			type(id + "#", shown);
			return Double.NaN;
		}
		if (hold && moved && mx != lastX) {
			dragSum += (mx - lastX) * (shift ? 0.1 : ctrl ? 5 : 1);
			return dragFrom + dragSum * perPixel;
		}
		return Double.NaN;
	}

	/** A bare slider 0..1; NaN = not touched. */
	double slide(String id, double v, double x, double cy, double w) {
		boolean hold = hold(id, x - 4, cy - 7, w + 8, 14);
		double k = soft(id, hold || over(x - 4, cy - 7, w + 8, 14));
		v = Math.max(0, Math.min(1, v));
		c.round(x, cy - 1.5, w, 3, 1.5, TRACK);
		c.round(x, cy - 1.5, Math.max(3, w * v), 3, 1.5, alpha(accent, 0.85));
		c.circle(x + w * v, cy, 3.6 + k, accent);
		return hold ? Math.max(0, Math.min(1, (mx - x) / w)) : Double.NaN;
	}

	// ---- scrolling ----

	/** Call before drawing the content of a scrolled box; gives how far it is scrolled. */
	double scroll(String id, double x, double y, double w, double h, double content) {
		double[] s = scrolls.computeIfAbsent(id, k -> new double[2]);
		double max = Math.max(0, content - h);
		if (!ctrl) {
			s[1] -= wheel(x, y, w, h) * 46;
		}
		if (max > 0) {
			double bh = Math.max(20, h * h / content);
			double by = y + (h - bh) * s[0] / max;
			String bid = id + "|";
			boolean was = held(bid);
			if (hold(bid, x + w - 6, y, 6, h)) {
				if (!was) {
					grabY = my - Math.max(0, Math.min(bh, my - by));
				}
				double grip = Math.max(0, Math.min(bh, was ? barGrip : my - by));
				barGrip = grip;
				s[1] = (my - grip - y) / (h - bh) * max;
				s[0] = s[1];
			}
			double k = soft(bid, held(bid) || over(x, y, w, h));
			if (k > 0) {
				late.add(() -> c.round(x + w - 4, y + (h - bh) * s[0] / max, 2.5, bh, 1.2, alpha(0x66FFFFFF, held(bid) ? 1 : k * 0.6)));
			}
		}
		s[1] = Math.max(0, Math.min(max, s[1]));
		s[0] += (s[1] - s[0]) * (1 - Math.exp(-dt * 22));
		if (Math.abs(s[0] - s[1]) < 0.3) {
			s[0] = s[1];
		}
		return s[0];
	}

	private double barGrip;
	private final List<Runnable> late = new ArrayList<>();

	/** Draws the scroll bars over the content that was scrolled. */
	void bars() {
		late.forEach(Runnable::run);
		late.clear();
	}

	void scrollTo(String id, double to) {
		scrolls.computeIfAbsent(id, k -> new double[2])[1] = to;
	}

	// ---- popups ----

	/** A line of a menu; {@code run} null = a heading, name null = a gap. */
	record Entry(String icon, String name, String hint, boolean on, boolean enabled, Runnable run) {
		static Entry of(String icon, String name, Runnable run) {
			return new Entry(icon, name, "", false, true, run);
		}

		static Entry of(String icon, String name, String hint, boolean enabled, Runnable run) {
			return new Entry(icon, name, hint, false, enabled, run);
		}

		static Entry pick(String name, boolean on, Runnable run) {
			return new Entry(null, name, "", on, true, run);
		}

		static Entry head(String name) {
			return new Entry(null, name, "", false, false, null);
		}

		static Entry gap() {
			return new Entry(null, null, "", false, false, null);
		}
	}

	/** Something that opens over the rest and goes away with a click next to it. */
	abstract static class Popup {
		double x;
		double y;
		double w;
		double h;
		boolean fresh = true;
		/** Dims everything and stays until it is closed. */
		boolean modal;
		/** Escape closes it even while its search field is typed in. */
		boolean quick;

		abstract void draw(Ui ui);

		void closed(Ui ui) {
		}
	}

	private final List<Popup> popups = new ArrayList<>();

	boolean popup() {
		return !popups.isEmpty();
	}

	void open(Popup p) {
		popups.add(p);
	}

	void close(Popup p) {
		if (popups.remove(p)) {
			p.closed(this);
		}
	}

	void closeTop() {
		if (!popups.isEmpty()) {
			close(popups.get(popups.size() - 1));
		}
	}

	void closeAll() {
		while (!popups.isEmpty()) {
			closeTop();
		}
	}

	void menu(double x, double y, List<Entry> entries) {
		open(new Menu(x, y, 0, entries));
	}

	void menu(double x, double y, double minW, List<Entry> entries) {
		open(new Menu(x, y, minW, entries));
	}

	private void popups() {
		for (Popup p : List.copyOf(popups)) {
			if (!popups.contains(p)) {
				continue;
			}
			int at = popups.indexOf(p) + 1;
			level = at;
			c.layer();
			if (p.modal) {
				c.rect(0, 0, c.w, c.h, VEIL);
			}
			cover(0, 0, c.w, c.h);
			if (!p.modal) {
				p.x = Math.max(4, Math.min(c.w - p.w - 4, p.x));
				p.y = Math.max(4, Math.min(c.h - p.h - 4, p.y));
			}
			boolean outside = mx < p.x || my < p.y || mx >= p.x + p.w || my >= p.y + p.h;
			if (!p.fresh && !p.modal && outside && at == popups.size() && (pressed[0] || pressed[1] || pressed[2])) {
				close(p);
				continue;
			}
			c.shadow(p.x, p.y, p.w, p.h, 16, 0x8C000000);
			c.round(p.x, p.y, p.w, p.h, 7, POPUP);
			c.outline(p.x, p.y, p.w, p.h, 7, EDGE);
			if (p.quick && at == popups.size() && keys.contains(Keys.ESCAPE)) {
				// a list to pick from: one press is enough, also while typing
				keys.clear();
				focus = null;
				close(p);
				continue;
			}
			p.draw(this);
			bars();
			p.fresh = false;
			if (at == popups.size() && focus == null && keys.contains(Keys.ESCAPE)) {
				keys.clear();
				close(p);
			}
		}
		level = 0;
	}

	private static final class Menu extends Popup {
		private final List<Entry> entries;
		private String find = "";
		private final boolean search;

		Menu(double x, double y, double minW, List<Entry> entries) {
			this.x = x;
			this.y = y;
			this.w = minW;
			this.entries = entries;
			search = entries.size() > 14;
			quick = true;
		}

		@Override
		void draw(Ui ui) {
			Canvas c = ui.c;
			if (fresh) {
				double wide = Math.max(w, 90);
				double all = 8;
				for (Entry e : entries) {
					all += e.name == null ? 7 : 19;
					if (e.name != null) {
						wide = Math.max(wide, c.width(e.name, 9, Canvas.Face.TEXT) + 44 + (e.hint.isEmpty() ? 0 : c.width(e.hint, 8, Canvas.Face.TEXT) + 14));
					}
				}
				w = Math.min(320, wide);
				h = Math.min(all + (search ? 24 : 0), 330);
				x = Math.max(4, Math.min(c.w - w - 4, x));
				y = Math.max(4, Math.min(c.h - h - 4, y));
				c.shadow(x, y, w, h, 16, 0x8C000000);
				c.round(x, y, w, h, 7, POPUP);
				c.outline(x, y, w, h, 7, EDGE);
				if (search) {
					ui.type("menu find", "");
				}
			}
			double top = y + 4;
			if (search) {
				String t = ui.field("menu find", find, "Search", x + 5, y + 5, w - 10, 18, true);
				if (t != null) {
					find = t;
				}
				top += 24;
			}
			List<Entry> show = entries;
			if (!find.isBlank()) {
				String f = find.toLowerCase(java.util.Locale.ROOT).strip();
				show = entries.stream().filter(e -> e.run != null && e.name.toLowerCase(java.util.Locale.ROOT).contains(f)).toList();
			}
			double all = 0;
			for (Entry e : show) {
				all += e.name == null ? 7 : 19;
			}
			double box = y + h - 4 - top;
			double off = ui.scroll("menu" + System.identityHashCode(this), x, top, w, box, all);
			c.clip(x, top, w, box);
			double ey = top - off;
			int i = 0;
			for (Entry e : show) {
				i++;
				if (e.name == null) {
					c.rect(x + 8, ey + 3, w - 16, c.pixel(), LINE);
					ey += 7;
					continue;
				}
				if (e.run == null) {
					c.text(e.name, x + 10, ey + 10, 8, Canvas.Face.BOLD, DIM);
					ey += 19;
					continue;
				}
				boolean over = e.enabled && ui.over(x + 4, ey, w - 8, 19);
				if (over || ui.held("menu/" + i) && e.enabled) {
					c.round(x + 4, ey, w - 8, 19, 4, HOVER);
				}
				int col = alpha(over ? TEXT : SOFT, e.enabled ? 1 : 0.4);
				if (e.on) {
					c.icon("check", x + 14, ey + 9.5, 10, ui.accent);
				} else if (e.icon != null) {
					c.icon(e.icon, x + 14, ey + 9.5, 11, col);
				}
				double tx = x + 25;
				c.text(c.fit(e.name, w - 34 - c.width(e.hint, 8, Canvas.Face.TEXT), 9, Canvas.Face.TEXT), tx, ey + 9.5, 9, e.on ? alpha(TEXT, 1) : col);
				if (!e.hint.isEmpty()) {
					c.right(e.hint, x + w - 10, ey + 9.5, 8, Canvas.Face.TEXT, DIM);
				}
				if (e.enabled && ui.click("menu/" + i, x + 4, ey, w - 8, 19)) {
					ui.focus = null;
					ui.close(this);
					e.run.run();
				}
				ey += 19;
			}
			c.unclip();
		}
	}

	// ---- colours ----

	void color(double x, double y, int rgb, java.util.function.IntConsumer to) {
		open(new Picker(x, y, rgb, to));
	}

	private static final int[] SWATCHES = {0xFFFFFF, 0xB3A8A9, 0x55555C, 0x101014, 0xFF5555, 0xFF8A3D, 0xFFC857, 0x6BE39A, 0x3DDCFF, 0x4C7DFF, 0x9B5CFF, 0xFF6BD0};
	private static final List<Integer> RECENT = new ArrayList<>();

	private static final class Picker extends Popup {
		private final java.util.function.IntConsumer to;
		private final float[] hsv;
		private int rgb;

		Picker(double x, double y, int rgb, java.util.function.IntConsumer to) {
			this.x = x;
			this.y = y;
			w = 176;
			h = 196;
			this.rgb = rgb & 0xFFFFFF;
			this.to = to;
			hsv = Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
		}

		private void take(Ui ui, int v) {
			rgb = v & 0xFFFFFF;
			to.accept(rgb);
			ui.changed = true;
		}

		@Override
		void closed(Ui ui) {
			RECENT.remove((Integer) rgb);
			RECENT.add(0, rgb);
			if (RECENT.size() > 12) {
				RECENT.remove(12);
			}
		}

		@Override
		void draw(Ui ui) {
			Canvas c = ui.c;
			double px = x + 8;
			double py = y + 8;
			double pw = w - 16;
			double ph = 92;
			int hue = Color.HSBtoRGB(hsv[0], 1, 1) | 0xFF000000;
			c.across(px, py, pw, ph, 0xFFFFFFFF, hue);
			c.down(px, py, pw, ph, 0x00000000, 0xFF000000);
			if (ui.hold("color sv", px, py, pw, ph)) {
				hsv[1] = (float) Math.max(0, Math.min(1, (ui.mx - px) / pw));
				hsv[2] = (float) Math.max(0, Math.min(1, 1 - (ui.my - py) / ph));
				take(ui, Color.HSBtoRGB(hsv[0], hsv[1], hsv[2]));
			}
			double dx = px + hsv[1] * pw;
			double dy = py + (1 - hsv[2]) * ph;
			c.circle(dx, dy, 5, 0xFF000000);
			c.circle(dx, dy, 4.2, -1);
			c.circle(dx, dy, 3, rgb | 0xFF000000);
			py += ph + 7;
			c.small("hue", px, py, pw, 8, () -> {
				BufferedImage i = new BufferedImage(256, 1, BufferedImage.TYPE_INT_ARGB);
				for (int k = 0; k < 256; k++) {
					i.setRGB(k, 0, Color.HSBtoRGB(k / 255f, 1, 1));
				}
				return i;
			}, -1);
			if (ui.hold("color hue", px, py - 2, pw, 12)) {
				hsv[0] = (float) Math.max(0, Math.min(0.9999, (ui.mx - px) / pw));
				take(ui, Color.HSBtoRGB(hsv[0], hsv[1], hsv[2]));
			}
			c.round(px + hsv[0] * pw - 2, py - 2, 4, 12, 2, -1);
			py += 15;
			c.round(px, py, 22, 18, 4, rgb | 0xFF000000);
			c.outline(px, py, 22, 18, 4, EDGE);
			String t = ui.field("color hex", String.format("#%06X", rgb), "", px + 27, py, pw - 27, 18, false);
			if (t != null) {
				try {
					int v = Integer.parseInt(t.replace("#", "").strip(), 16) & 0xFFFFFF;
					Color.RGBtoHSB(v >> 16, v >> 8 & 255, v & 255, hsv);
					take(ui, v);
				} catch (NumberFormatException ignored) {
				}
			}
			py += 24;
			for (int row = 0; row < 2; row++) {
				for (int i = 0; i < 12; i++) {
					Integer v = row == 0 ? (Integer) SWATCHES[i] : i < RECENT.size() ? RECENT.get(i) : null;
					double sx = px + i * (pw + 2) / 12;
					double size = (pw + 2) / 12 - 2;
					if (v == null) {
						c.outline(sx, py, size, size, 3, LINE);
						continue;
					}
					c.round(sx, py, size, size, 3, v | 0xFF000000);
					if (ui.over(sx, py, size, size)) {
						c.outline(sx, py, size, size, 3, -1);
					}
					if (ui.click("color " + row + "/" + i, sx, py, size, size)) {
						Color.RGBtoHSB(v >> 16, v >> 8 & 255, v & 255, hsv);
						take(ui, v);
					}
				}
				py += 16;
			}
		}
	}

	/** A question with one answer that does it. */
	void ask(String title, String text, String yes, Runnable run) {
		Popup p = new Popup() {
			@Override
			void draw(Ui ui) {
				c.text(title, x + 16, y + 20, 11, Canvas.Face.BOLD, TEXT);
				int i = 0;
				for (String l : c.wrap(text, w - 32, 9, Canvas.Face.TEXT)) {
					c.text(l, x + 16, y + 40 + i++ * 13, 9, SOFT);
				}
				if (ui.button("ask no", null, "Cancel", x + w - 176, y + h - 34, 76, 22, false, true)) {
					ui.close(this);
				}
				if (ui.button("ask yes", null, yes, x + w - 92, y + h - 34, 76, 22, true, true)) {
					ui.close(this);
					run.run();
				}
			}
		};
		p.modal = true;
		p.w = 300;
		p.h = 118;
		p.x = (c.w - p.w) / 2;
		p.y = (c.h - p.h) / 2;
		open(p);
	}

}
