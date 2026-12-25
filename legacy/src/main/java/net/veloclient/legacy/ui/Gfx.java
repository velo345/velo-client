package net.veloclient.legacy.ui;

import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.opengl.GL11;

/**
 * Velo's shapes on 1.8.9's fixed-function GL: rounded rects, circles and outlines with a soft one-pixel edge (no
 * multisampling on 1.8), all in the caller's units. {@link #dev} = device pixels per unit, set by whoever draws (the
 * menu sets its own scale, the HUD the GUI scale) so the soft edge is always exactly one screen pixel.
 *
 * <p>Each shape is one draw; between {@link #hold} and {@link #release} consecutive shapes share one (in the same order,
 * so blending is unchanged). Anything else that draws or changes matrix, scissor or texture calls {@link #flush} first.
 *
 * <p>The alpha test is switched off while drawing: 1.8 GUIs run with "alpha > 0.1", which would throw away the faint
 * glass fills (hover 8 %, cards 6 %).
 */
public final class Gfx {

	/** Device pixels per current unit. */
	public static float dev = 2f;

	private Gfx() {
	}

	public static int alpha(int color, float a) {
		int al = Math.round(((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, a)));
		return (al << 24) | (color & 0xFFFFFF);
	}

	public static int lerp(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
		int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
		return Math.round(aa + (ba - aa) * t) << 24 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8
				| Math.round(ab + (bb - ab) * t);
	}

	public static float snap(float v) {
		return Math.round(v * dev) / dev;
	}

	static void begin() {
		GlStateManager.enableBlend();
		GlStateManager.disableTexture();
		GlStateManager.disableAlphaTest();
		GlStateManager.disableCull();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.shadeModel(GL11.GL_SMOOTH);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	static void end() {
		GlStateManager.shadeModel(GL11.GL_FLAT);
		GlStateManager.enableTexture();
		GlStateManager.enableAlphaTest();
		GlStateManager.enableCull();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	/** Shape triangles not yet drawn. */
	private static final Verts PENDING = new Verts(4);
	private static int held;

	/** Starts collecting shapes; pair with {@link #release} in a finally block. */
	public static void hold() {
		held++;
	}

	public static void release() {
		if (--held <= 0) {
			held = 0;
			flush();
		}
	}

	/** Draws the collected shapes now. */
	public static void flush() {
		if (PENDING.isEmpty()) {
			return;
		}
		begin();
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
		PENDING.into(b);
		t.end();
		end();
	}

	private static void done() {
		if (held == 0) {
			flush();
		}
	}

	/** Adds a single-coloured triangle if shapes are being collected; false if the caller has to draw it itself. */
	public static boolean heldTriangle(float ax, float ay, float bx, float by, float cx, float cy, int color) {
		if (held == 0) {
			return false;
		}
		vtx(ax, ay, color);
		vtx(bx, by, color);
		vtx(cx, cy, color);
		return true;
	}

	/** A plain rectangle (no soft edge: axis aligned, snapped to pixels). */
	public static void rect(float x, float y, float w, float h, int color) {
		if (w <= 0 || h <= 0 || (color >>> 24) == 0) {
			return;
		}
		float x0 = snap(x), y0 = snap(y), x1 = snap(x + w), y1 = snap(y + h);
		vtx(x0, y1, color);
		vtx(x1, y1, color);
		vtx(x1, y0, color);
		vtx(x0, y1, color);
		vtx(x1, y0, color);
		vtx(x0, y0, color);
		done();
	}

	private static void vtx(float x, float y, int c) {
		PENDING.color(x, y, 0f, c);
	}

	private static void vtx(BufferBuilder b, float x, float y, int c) {
		b.vertex(x, y, 0).color((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, c >>> 24).nextVertex();
	}

	/** cos/sin of the n points of a quarter circle, per corner (start angles -90, 0, 90, 180 degrees). */
	private static final float[][] CORNER_TABLES = new float[32][];

	private static float[] table(int n) {
		float[] t = CORNER_TABLES[n];
		if (t == null) {
			t = new float[4 * n * 2];
			double[] start = {-Math.PI / 2, 0, Math.PI / 2, Math.PI};
			int k = 0;
			for (int c = 0; c < 4; c++) {
				for (int i = 0; i < n; i++) {
					double ang = start[c] + (Math.PI / 2) * i / (n - 1);
					t[k++] = (float) Math.cos(ang);
					t[k++] = (float) Math.sin(ang);
				}
			}
			CORNER_TABLES[n] = t;
		}
		return t;
	}

	/** Scratch outlines (24 points per corner at most), reused: shapes are drawn every frame. */
	private static final float[] P0 = new float[4 * 24 * 2], P1 = new float[4 * 24 * 2], P2 = new float[4 * 24 * 2], P3 = new float[4 * 24 * 2];

	/** The outline of a rounded rect at inset {@code d} (positive = inwards), {@code n} points per corner. */
	private static float[] outline(float[] pts, float x, float y, float w, float h, float r, float d, int n) {
		return outline(pts, x, y, w, h, r, r, d, n);
	}

	/** Like above with separate radii for the two top and the two bottom corners. */
	private static float[] outline(float[] pts, float x, float y, float w, float h, float rt, float rb, float d, int n) {
		float[] unit = table(n);
		int k = 0;
		for (int c = 0; c < 4; c++) {
			float r = c == 0 || c == 3 ? rt : rb;
			float cx = c < 2 ? x + w - r : x + r;
			float cy = c == 0 || c == 3 ? y + r : y + h - r;
			float rr = Math.max(0f, r - d);
			for (int i = 0; i < n; i++) {
				float ox = unit[k], oy = unit[k + 1];
				if (r <= 0f) {
					// a square corner moves all its points inwards by d on both axes, or the soft edge crosses the fill
					pts[k] = cx - (c < 2 ? d : -d);
					pts[k + 1] = cy - (c == 1 || c == 2 ? d : -d);
				} else {
					pts[k] = cx + ox * rr;
					pts[k + 1] = cy + oy * rr;
				}
				k += 2;
			}
		}
		return pts;
	}

	private static int segments(float r) {
		return Math.max(2, Math.min(24, Math.round(r * dev / 3f) + 2));
	}

	/** A filled rounded rect with a one-pixel soft edge. */
	public static void round(float x, float y, float w, float h, float r, int color) {
		round(x, y, w, h, r, r, color);
	}

	/** The same with separate radii for the top and the bottom corners. */
	public static void round(float x, float y, float w, float h, float rt, float rb, int color) {
		if (w <= 0 || h <= 0 || (color >>> 24) == 0) {
			return;
		}
		rt = Math.max(0f, Math.min(rt, Math.min(w, h) / 2f));
		rb = Math.max(0f, Math.min(rb, Math.min(w, h) / 2f));
		float px = 1f / dev;
		int n = segments(Math.max(rt, rb));
		float[] inner = outline(P0, x, y, w, h, rt, rb, px * 0.5f, n);
		float[] outer = outline(P1, x, y, w, h, rt, rb, -px * 0.5f, n);
		int len = 8 * n;
		float mx = x + w / 2f, my = y + h / 2f;
		for (int i = 0; i < len; i += 2) {
			int j = (i + 2) % len;
			vtx(mx, my, color);
			vtx(inner[i], inner[i + 1], color);
			vtx(inner[j], inner[j + 1], color);
		}
		strip(inner, outer, len, color, color & 0xFFFFFF);
		done();
	}

	/** The band between two outlines. */
	private static void strip(float[] a, float[] b, int len, int ca, int cb) {
		for (int i = 0; i < len; i += 2) {
			int j = (i + 2) % len;
			vtx(a[i], a[i + 1], ca);
			vtx(b[i], b[i + 1], cb);
			vtx(a[j], a[j + 1], ca);
			vtx(b[i], b[i + 1], cb);
			vtx(a[j], a[j + 1], ca);
			vtx(b[j], b[j + 1], cb);
		}
	}

	/** A rounded outline {@code width} units wide, inside the rect. */
	public static void stroke(float x, float y, float w, float h, float r, float width, int color) {
		if (w <= 0 || h <= 0 || (color >>> 24) == 0) {
			return;
		}
		r = Math.max(0f, Math.min(r, Math.min(w, h) / 2f));
		float px = 1f / dev;
		int n = segments(r);
		int clear = color & 0xFFFFFF;
		float[] o0 = outline(P0, x, y, w, h, r, -px * 0.5f, n);
		float[] o1 = outline(P1, x, y, w, h, r, px * 0.5f, n);
		float[] i1 = outline(P2, x, y, w, h, r, Math.max(px * 0.5f, width - px * 0.5f), n);
		float[] i0 = outline(P3, x, y, w, h, r, width + px * 0.5f, n);
		int len = 8 * n;
		strip(o0, o1, len, clear, color);
		if (width > px) {
			strip(o1, i1, len, color, color);
		}
		strip(i1, i0, len, color, clear);
		done();
	}

	public static void circle(float cx, float cy, float radius, int color) {
		round(cx - radius, cy - radius, radius * 2f, radius * 2f, radius, color);
	}

	/** A soft vertical gradient. */
	public static void gradient(float x, float y, float w, float h, int top, int bottom) {
		flush();
		begin();
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_COLOR);
		vtx(b, x, y + h, bottom);
		vtx(b, x + w, y + h, bottom);
		vtx(b, x + w, y, top);
		vtx(b, x, y, top);
		t.end();
		end();
	}

	/** A soft horizontal gradient. */
	public static void hgradient(float x, float y, float w, float h, int left, int right) {
		flush();
		begin();
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_COLOR);
		vtx(b, x, y + h, left);
		vtx(b, x + w, y + h, right);
		vtx(b, x + w, y, right);
		vtx(b, x, y, left);
		t.end();
		end();
	}

	/** A texture (already bound by id) over a rect, tinted. */
	public static void texture(int glId, float x, float y, float w, float h, int color) {
		flush();
		GlStateManager.enableBlend();
		GlStateManager.enableTexture();
		GlStateManager.disableAlphaTest();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.bindTexture(glId);
		GlStateManager.color4f(((color >> 16) & 0xFF) / 255f, ((color >> 8) & 0xFF) / 255f, (color & 0xFF) / 255f, ((color >>> 24) & 0xFF) / 255f);
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX);
		b.vertex(x, y + h, 0).texture(0, 1).nextVertex();
		b.vertex(x + w, y + h, 0).texture(1, 1).nextVertex();
		b.vertex(x + w, y, 0).texture(1, 0).nextVertex();
		b.vertex(x, y, 0).texture(0, 0).nextVertex();
		t.end();
		GlStateManager.enableAlphaTest();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	// ---------------------------------------------------------------- scissor (in GUI units of the current screen)

	/** Clips to a rect given in device pixels (top-left origin). */
	public static void scissorPx(int x, int y, int w, int h) {
		flush();
		int fbH = net.minecraft.client.Minecraft.getInstance().height;
		GL11.glEnable(GL11.GL_SCISSOR_TEST);
		GL11.glScissor(Math.max(0, x), Math.max(0, fbH - (y + h)), Math.max(0, w), Math.max(0, h));
	}

	public static void noScissor() {
		flush();
		GL11.glDisable(GL11.GL_SCISSOR_TEST);
	}
}
