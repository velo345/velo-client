package net.veloclient.velo.client.gui.input;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.InputShapes;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.input.InputDevices.MouseKind;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.util.Keys;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The player's mouse seen from above, drawn into a rectangle: a symmetric or right-handed body, a plain office mouse,
 * an MMO mouse with its thumb grid or a trackpad, with the buttons it actually has. Each button shows what's on it
 * and names it beside the mouse where there's room.
 */
public final class MouseDeck {

	public static final String LEFT = "key.mouse.left";
	public static final String RIGHT = "key.mouse.right";
	public static final String MIDDLE = "key.mouse.middle";
	/** The twelve thumb keys of an MMO mouse send these keyboard keys out of the box. */
	private static final String[] GRID = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "minus", "equal"};

	private static final int SHELL_TOP = 0xFF34343D;
	private static final int SHELL_BOTTOM = 0xFF1C1C22;
	private static final int RIM = 0xFF0A0A0D;

	/** Outline control points (x of the body's width, y of its height), clockwise from the nose. */
	private static final float[] SYMMETRIC = {.50f, .000f, .73f, .018f, .87f, .085f, .92f, .20f, .90f, .36f, .875f, .50f, .90f, .66f, .925f, .78f,
			.87f, .91f, .72f, .98f, .50f, 1.0f, .28f, .98f, .13f, .91f, .075f, .78f, .10f, .66f, .125f, .50f, .10f, .36f, .08f, .20f, .13f, .085f, .27f, .018f};
	private static final float[] ERGONOMIC = {.52f, .000f, .74f, .018f, .88f, .09f, .93f, .22f, .93f, .38f, .94f, .54f, .97f, .70f, .93f, .86f,
			.78f, .97f, .52f, 1.0f, .28f, .98f, .11f, .90f, .035f, .76f, .07f, .62f, .13f, .50f, .13f, .34f, .11f, .19f, .17f, .07f, .31f, .012f};

	private record Button(String id, String name, float[] outline) {
	}

	private MouseDeck() {
	}

	/** The button ids this mouse offers; {@code highest} is the highest button the player was seen to press. */
	public static List<String> buttons(MouseKind kind, int highest) {
		List<String> ids = new ArrayList<>(List.of(LEFT, RIGHT, MIDDLE));
		if (kind == MouseKind.SYMMETRIC || kind == MouseKind.ERGONOMIC || kind == MouseKind.MMO) {
			ids.add("key.mouse.4");
			ids.add("key.mouse.5");
			for (int b = 6; b <= Math.min(8, highest + 1); b++) {
				ids.add("key.mouse." + b);
			}
		}
		if (kind == MouseKind.MMO) {
			for (String key : GRID) {
				ids.add("key.keyboard." + key);
			}
		}
		return ids;
	}

	public static void render(DrawContext context, TextRenderer renderer, MouseKind kind, int highest, float x, float y, float w, float h,
			int mouseX, int mouseY, Function<String, KeyLook> look, Consumer<String> click, List<VeloUi.Hit> hits, KeyboardDeck.Placed placed) {
		float px = 1f / Math.max(1, ClientCompat.guiScale());
		boolean pad = kind == MouseKind.TRACKPAD;
		boolean grid = kind == MouseKind.MMO;
		float bodyH = Math.min(h - 6, (w * (pad ? 0.9f : grid ? 0.45f : 0.55f)) / (pad ? 1.3f : 0.58f));
		bodyH = Math.min(bodyH, 190);
		if (bodyH < 40) {
			return;
		}
		float bodyW = pad ? Math.min(w - 4, bodyH * 1.3f) : bodyH * 0.58f;
		float bx = KeyboardDeck.snap(x + (w - bodyW) / 2f, px);
		if (grid) {
			bx = KeyboardDeck.snap(x + w - bodyW - 8, px);
		}
		float by = KeyboardDeck.snap(y + (h - bodyH) / 2f, px);
		if (pad) {
			trackpad(context, renderer, bx, by, bodyW, bodyH, mouseX, mouseY, look, click, hits, placed);
			return;
		}

		float[] shell = spline(kind == MouseKind.SYMMETRIC || kind == MouseKind.PLAIN ? SYMMETRIC : ERGONOMIC, bx, by, bodyW, bodyH);
		// The cord leaves the nose and bends away.
		float lead = by - y;
		if (lead > 5) {
			float thick = Math.max(2f, bodyW * 0.04f);
			float fromX = bx + bodyW * 0.5f;
			float lastX = fromX;
			float lastY = by + 2;
			for (int i = 1; i <= 10; i++) {
				float t = i / 10f;
				float nextX = fromX + bodyW * 0.3f * t * t;
				float nextY = by + 2 - (lead + 2) * t;
				VeloDraw.line(context, lastX, lastY, nextX, nextY, thick, 0xFF2A2A31);
				lastX = nextX;
				lastY = nextY;
			}
			VeloDraw.fillRounded(context, fromX - thick, by - thick * 1.6f, thick * 2, thick * 2.6f, thick * 0.7f, 0xFF1A1A20);
		}
		// Ground shadow and the shell.
		VeloDraw.shadow(context, Math.round(bx + bodyW * 0.14f), Math.round(by + bodyH * 0.1f), Math.round(bodyW * 0.72f),
				Math.round(bodyH * 0.82f), Math.round(bodyW * 0.34f), 14, 6, 0x80000000);
		InputShapes.fill(context, shell, RIM, RIM);
		float[] inner = inset(shell, bx + bodyW / 2, by + bodyH / 2, 1.2f);
		InputShapes.fill(context, inner, SHELL_TOP, SHELL_BOTTOM);
		InputShapes.stroke(context, inner, px * 1.5f, 0x30FFFFFF);

		float cx = bx + bodyW * 0.5f;
		float split = by + bodyH * 0.43f;
		float wheelW = Math.max(7f, bodyW * 0.14f);
		float seam = Math.max(px * 2, bodyW * 0.012f);
		List<Button> drawn = new ArrayList<>();
		float[] face = inset(shell, cx, by + bodyH / 2, 2.4f);
		drawn.add(new Button(LEFT, "M1", clickButton(face, true, cx - wheelW / 2 - seam, by, bodyH)));
		drawn.add(new Button(RIGHT, "M2", clickButton(face, false, cx + wheelW / 2 + seam, by, bodyH)));
		float wheelTop = by + bodyH * 0.1f;
		float wheelH = bodyH * 0.23f;
		drawn.add(new Button(MIDDLE, "M3", pill(cx - wheelW / 2, wheelTop, wheelW, wheelH, wheelW * 0.45f)));
		List<String> ids = buttons(kind, highest);
		if (ids.contains("key.mouse.4") && !grid) {
			drawn.add(new Button("key.mouse.5", "M5", flank(shell, bx, bodyW, by + bodyH * 0.335f, by + bodyH * 0.475f)));
			drawn.add(new Button("key.mouse.4", "M4", flank(shell, bx, bodyW, by + bodyH * 0.495f, by + bodyH * 0.635f)));
		}
		int extra = 0;
		for (String id : ids) {
			if (id.startsWith("key.mouse.") && id.length() == 11 && id.charAt(10) >= (grid ? '4' : '6') && id.charAt(10) <= '8') {
				// further buttons sit behind the wheel, one under the other
				float ew = wheelW * 1.25f;
				float eh = bodyH * 0.055f;
				drawn.add(new Button(id, "M" + id.charAt(10), pill(cx - ew / 2, split + bodyH * 0.03f + extra * (eh + 2), ew, eh, eh * 0.4f)));
				extra++;
			}
		}

		// The well the wheel turns in.
		VeloDraw.fillRounded(context, cx - wheelW / 2 - seam * 1.5f, wheelTop - seam * 2, wheelW + seam * 3, wheelH + seam * 4, wheelW * 0.6f, 0xFF050507);
		for (Button button : drawn) {
			paint(context, button.id(), button.outline(), look.apply(button.id()), mouseX, mouseY, click, hits, placed, px);
		}
		// Wheel: a ridged metal roller, brightest down its middle.
		VeloDraw.fillRounded(context, cx - wheelW * 0.2f, wheelTop + wheelH * 0.08f, wheelW * 0.4f, wheelH * 0.84f, wheelW * 0.2f, 0x24FFFFFF);
		int tread = look.apply(MIDDLE).selected() ? 0x90FFFFFF : 0x60FFFFFF;
		float step = Math.max(px * 5, wheelH * 0.11f);
		for (float ty = wheelTop + wheelH * 0.16f; ty < wheelTop + wheelH * 0.84f; ty += step) {
			VeloDraw.fillRounded(context, cx - wheelW * 0.34f, ty, wheelW * 0.68f, px * 2, px, 0xA0000000);
			VeloDraw.fillRounded(context, cx - wheelW * 0.34f, ty + px * 2, wheelW * 0.68f, px, px / 2, tread);
		}
		// Velo's V on the palm.
		if (kind != MouseKind.PLAIN) {
			float s = bodyW * 0.08f;
			float ly = by + bodyH * 0.8f;
			int accent = VeloUi.withAlpha(MenuKit.accent(), 0xE0);
			VeloDraw.line(context, cx - s, ly, cx, ly + s * 1.6f, Math.max(1.5f, s * 0.35f), accent);
			VeloDraw.line(context, cx, ly + s * 1.6f, cx + s, ly, Math.max(1.5f, s * 0.35f), accent);
		}
		for (Button button : drawn) {
			if (button.id().equals(LEFT) || button.id().equals(RIGHT)) {
				float mid = button.id().equals(LEFT) ? (bx + bodyW * 0.08f + cx - wheelW / 2) / 2 : (bx + bodyW * 0.94f + cx + wheelW / 2) / 2;
				KeyboardDeck.label(context, renderer, MenuKit.uiBold(button.id().equals(LEFT) ? "L" : "R"), mid - 10,
						by + bodyH * 0.2f, 20, 0xFFE4E4EA);
			}
		}

		// Names beside the mouse, each with a short leader to its button.
		float leftRoom = bx - x - 4;
		float rightRoom = x + w - (bx + bodyW) - 4;
		if (!grid) {
			callout(context, renderer, look.apply(LEFT), "M1", bx + bodyW * 0.14f, by + bodyH * 0.14f, bx - 3, by + bodyH * 0.14f, leftRoom, false);
			callout(context, renderer, look.apply(RIGHT), "M2", bx + bodyW * 0.86f, by + bodyH * 0.14f, bx + bodyW + 3, by + bodyH * 0.14f,
					rightRoom, true);
		}
		callout(context, renderer, look.apply(MIDDLE), "M3", cx + wheelW / 2, by + bodyH * 0.27f, bx + bodyW + 3, by + bodyH * 0.36f,
				rightRoom, true);
		if (ids.contains("key.mouse.4") && !grid) {
			callout(context, renderer, look.apply("key.mouse.5"), "M5", bx + bodyW * 0.1f, by + bodyH * 0.405f, bx - 3, by + bodyH * 0.38f,
					leftRoom, false);
			callout(context, renderer, look.apply("key.mouse.4"), "M4", bx + bodyW * 0.11f, by + bodyH * 0.565f, bx - 3, by + bodyH * 0.6f,
					leftRoom, false);
		}
		if (grid) {
			thumbGrid(context, renderer, x, by + bodyH * 0.24f, bx - x - 6, bodyH * 0.55f, mouseX, mouseY, look, click, hits, placed, px);
		}
	}

	private static void paint(DrawContext context, String id, float[] outline, KeyLook state, int mouseX, int mouseY,
			Consumer<String> click, List<VeloUi.Hit> hits, KeyboardDeck.Placed placed, float px) {
		if (outline.length < 6) {
			return;
		}
		float x0 = Float.MAX_VALUE;
		float y0 = Float.MAX_VALUE;
		float x1 = -Float.MAX_VALUE;
		float y1 = -Float.MAX_VALUE;
		for (int i = 0; i < outline.length; i += 2) {
			x0 = Math.min(x0, outline[i]);
			x1 = Math.max(x1, outline[i]);
			y0 = Math.min(y0, outline[i + 1]);
			y1 = Math.max(y1, outline[i + 1]);
		}
		int hx = Math.round(x0);
		int hy = Math.round(y0);
		int hw = Math.max(1, Math.round(x1 - x0));
		int hh = Math.max(1, Math.round(y1 - y0));
		boolean hover = VeloUi.inside(mouseX, mouseY, hx, hy, hw, hh);
		boolean down = held(id);
		int face = KeyboardDeck.face(state, hover, down);
		if (state.tint() != 0 && !state.dim() && !down && !state.selected()) {
			face = VeloAnim.lerpArgb(face, state.conflict() ? 0xFFFF5A5F : state.tint(), 0.14f);
		}
		InputShapes.fill(context, outline, KeyboardDeck.lighten(face, 0.07f), VeloAnim.lerpArgb(face, SHELL_BOTTOM, 0.35f));
		int ring = state.selected() ? 0xFFFFFFFF : state.conflict() ? 0xFFFF5A5F : state.free() ? 0x803DDC97 : 0x2AFFFFFF;
		InputShapes.stroke(context, outline, state.selected() ? 1.2f : px * 2, ring);
		placed.at(id, x0, y0, x1 - x0, y1 - y0);
		hits.add(new VeloUi.Hit(hx, hy, hw, hh, () -> click.accept(id)));
	}

	private static void callout(DrawContext context, TextRenderer renderer, KeyLook state, String name, float fromX, float fromY,
			float toX, float toY, float room, boolean right) {
		if (room < 18 || state.dim()) {
			return;
		}
		int colour = state.selected() ? MenuKit.accent() : state.tint() != 0 ? state.tint() : 0xFFB4B4C0;
		float px = 1f / Math.max(1, ClientCompat.guiScale());
		VeloDraw.line(context, fromX, fromY, toX, toY, px * 1.5f, VeloUi.withAlpha(colour, 0x90));
		VeloDraw.fillCircle(context, fromX, fromY, 1.3f, colour);
		Text key = MenuKit.mono(name);
		Text tag = state.tag() == null ? null : MenuKit.small(state.tag());
		boolean fits = tag != null && MenuKit.width(renderer, tag) <= room - 3;
		float ky = fits ? toY - 8 : toY - 3;
		int kw = MenuKit.width(renderer, key);
		MenuKit.text(context, renderer, key, Math.round(right ? toX + 2 : toX - 2 - kw), Math.round(ky), 0xFFF2F2F5); // the name stays white: the colour is in the leader
		if (fits) {
			int tw = MenuKit.width(renderer, tag);
			MenuKit.text(context, renderer, tag, Math.round(right ? toX + 2 : toX - 2 - tw), Math.round(ky + 8), 0xFFC4C4CE);
		}
	}

	private static void thumbGrid(DrawContext context, TextRenderer renderer, float x, float y, float w, float h, int mouseX, int mouseY,
			Function<String, KeyLook> look, Consumer<String> click, List<VeloUi.Hit> hits, KeyboardDeck.Placed placed, float px) {
		float cw = Math.min(w / 3f, h / 4f * 1.3f);
		float ch = h / 4f;
		if (cw < 9) {
			return;
		}
		float ox = x + w - cw * 3;
		VeloDraw.fillRounded(context, ox - 3, y - 3, cw * 3 + 6, ch * 4 + 6, 7, 0xF0141418);
		for (int i = 0; i < 12; i++) {
			String id = "key.keyboard." + GRID[i];
			// numbered from the front of the mouse: 1 2 3 across, then the next row
			float kx = ox + (i % 3) * cw + 1;
			float ky = y + (i / 3) * ch + 1;
			paint(context, id, pill(kx, ky, cw - 2, ch - 2, 3), look.apply(id), mouseX, mouseY, click, hits, placed, px);
			KeyboardDeck.label(context, renderer, MenuKit.mono(String.valueOf(i + 1)), kx, ky + (ch - 2 - MenuKit.H_MONO) / 2f, cw - 2, 0xFFF2F2F5);
		}
	}

	private static void trackpad(DrawContext context, TextRenderer renderer, float x, float y, float w, float h, int mouseX, int mouseY,
			Function<String, KeyLook> look, Consumer<String> click, List<VeloUi.Hit> hits, KeyboardDeck.Placed placed) {
		float px = 1f / Math.max(1, ClientCompat.guiScale());
		VeloDraw.shadow(context, Math.round(x), Math.round(y), Math.round(w), Math.round(h), 10, 10, 4, 0x70000000);
		VeloDraw.fillRounded(context, x, y, w, h, 10, RIM);
		VeloDraw.fillRounded(context, x + 1, y + 1, w - 2, h - 2, 9, 0xFF25252C);
		float zone = h * 0.3f;
		float third = (w - 10) / 5f;
		String[] ids = {LEFT, MIDDLE, RIGHT};
		float[] widths = {third * 2, third, third * 2};
		float kx = x + 4;
		for (int i = 0; i < 3; i++) {
			paint(context, ids[i], pill(kx, y + h - zone - 4, widths[i] - 1, zone, 5), look.apply(ids[i]), mouseX, mouseY, click, hits, placed, px);
			KeyboardDeck.label(context, renderer, MenuKit.uiBold(i == 0 ? "L" : i == 1 ? "M" : "R"), kx, y + h - zone / 2 - 8, widths[i] - 1,
					0xFFE4E4EA);
			kx += widths[i] + 1;
		}
	}

	private static boolean held(String id) {
		if (id.startsWith("key.keyboard.")) {
			return KeyboardDeck.isDown(id);
		}
		return id.equals(LEFT) && Keys.isMouseDown(Keys.MOUSE_LEFT) || id.equals(RIGHT) && Keys.isMouseDown(Keys.MOUSE_RIGHT)
				|| id.equals(MIDDLE) && Keys.isMouseDown(Keys.MOUSE_MIDDLE);
	}

	// ---- Geometry ----

	/** A smooth closed curve (Catmull-Rom) through the control points, scaled into the box. */
	private static float[] spline(float[] points, float x, float y, float w, float h) {
		int n = points.length / 2;
		int steps = 5;
		float[] out = new float[n * steps * 2];
		int k = 0;
		for (int i = 0; i < n; i++) {
			for (int s = 0; s < steps; s++) {
				float t = s / (float) steps;
				for (int axis = 0; axis < 2; axis++) {
					float a = points[((i + n - 1) % n) * 2 + axis];
					float b = points[i * 2 + axis];
					float c = points[((i + 1) % n) * 2 + axis];
					float d = points[((i + 2) % n) * 2 + axis];
					float v = 0.5f * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t * t * t);
					out[k++] = axis == 0 ? x + v * w : y + v * h;
				}
			}
		}
		return out;
	}

	/** The outline drawn in toward its middle by about {@code by} units. */
	private static float[] inset(float[] p, float cx, float cy, float by) {
		float[] out = new float[p.length];
		for (int i = 0; i < p.length; i += 2) {
			float dx = p[i] - cx;
			float dy = p[i + 1] - cy;
			float length = (float) Math.max(1, Math.hypot(dx, dy));
			out[i] = p[i] - dx / length * by;
			out[i + 1] = p[i + 1] - dy / length * by;
		}
		return out;
	}

	/** Cuts the outline at {@code axis} (0 = x, 1 = y) = {@code at}, keeping the side above or below. */
	private static float[] clip(float[] p, int axis, float at, boolean keepAbove) {
		float[] out = new float[p.length + 8];
		int k = 0;
		int n = p.length / 2;
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			float a = p[i * 2 + axis];
			float b = p[j * 2 + axis];
			boolean inA = keepAbove ? a >= at : a <= at;
			boolean inB = keepAbove ? b >= at : b <= at;
			if (inA) {
				out[k++] = p[i * 2];
				out[k++] = p[i * 2 + 1];
			}
			if (inA != inB) {
				float t = (at - a) / (b - a);
				out[k++] = p[i * 2] + (p[j * 2] - p[i * 2]) * t;
				out[k++] = p[i * 2 + 1] + (p[j * 2 + 1] - p[i * 2 + 1]) * t;
			}
		}
		return java.util.Arrays.copyOf(out, k);
	}

	/** Where the outline's left edge is at height {@code y}. */
	private static float leftEdge(float[] p, float y) {
		float best = Float.MAX_VALUE;
		int n = p.length / 2;
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			float a = p[i * 2 + 1];
			float b = p[j * 2 + 1];
			if (a != b && y >= Math.min(a, b) && y <= Math.max(a, b)) {
				best = Math.min(best, p[i * 2] + (p[j * 2] - p[i * 2]) * (y - a) / (b - a));
			}
		}
		return best;
	}

	/** A thumb button: a sliver set into the body's left flank. */
	private static float[] flank(float[] shell, float x, float w, float top, float bottom) {
		int steps = 8;
		float[] out = new float[(steps + 1) * 4];
		for (int i = 0; i <= steps; i++) {
			float t = i / (float) steps;
			float y = top + (bottom - top) * t;
			float edge = leftEdge(shell, y);
			// pointed ends
			float taper = (float) Math.pow(Math.abs(t * 2 - 1), 3) * w * 0.035f;
			out[i * 2] = edge + w * 0.015f + taper;
			out[i * 2 + 1] = y;
			out[out.length - 2 - i * 2] = edge + w * 0.11f - taper;
			out[out.length - 1 - i * 2] = y;
		}
		return out;
	}

	/** Where the outline's right edge is at height {@code y}. */
	private static float rightEdge(float[] p, float y) {
		float best = -Float.MAX_VALUE;
		int n = p.length / 2;
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			float a = p[i * 2 + 1];
			float b = p[j * 2 + 1];
			if (a != b && y >= Math.min(a, b) && y <= Math.max(a, b)) {
				best = Math.max(best, p[i * 2] + (p[j * 2] - p[i * 2]) * (y - a) / (b - a));
			}
		}
		return best;
	}

	/**
	 * One of the two main buttons: the body's nose and side, the straight seam beside the wheel, and a rear edge that
	 * sweeps down toward the middle.
	 */
	private static float[] clickButton(float[] shell, boolean left, float inner, float by, float bodyH) {
		float top = Float.MAX_VALUE;
		for (int i = 1; i < shell.length; i += 2) {
			top = Math.min(top, shell[i]);
		}
		float outerEnd = by + bodyH * 0.39f;
		float innerEnd = by + bodyH * 0.47f;
		int side = 14;
		int rear = 8;
		float[] out = new float[(side + 1 + rear + 1) * 2];
		int k = 0;
		float edge = inner;
		for (int i = 0; i <= side; i++) {
			// closer together at the nose, where the outline turns fastest
			float t = i / (float) side;
			float y = top + 0.3f + (outerEnd - top - 0.3f) * t * t;
			edge = left ? Math.min(inner, leftEdge(shell, y)) : Math.max(inner, rightEdge(shell, y));
			out[k++] = edge;
			out[k++] = y;
		}
		for (int i = 1; i < rear; i++) {
			float t = i / (float) rear;
			out[k++] = edge + (inner - edge) * t;
			out[k++] = outerEnd + (innerEnd - outerEnd) * (float) Math.sin(t * Math.PI / 2);
		}
		out[k++] = inner;
		out[k++] = innerEnd;
		float topY = out[1];
		out[k++] = inner;
		out[k] = topY;
		return out;
	}

	private static float[] pill(float x, float y, float w, float h, float radius) {
		return InputShapes.rounded(radius * 2, x, y, x + w, y, x + w, y + h, x, y + h);
	}
}
