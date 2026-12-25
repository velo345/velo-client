package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the studio's editor is drawn with: one stream of textured quads. Letters, icons, round corners and soft shadows
 * are drawn once at the exact pixel size into a sheet, so the whole dense editor is a handful of GUI elements and stays
 * sharp at its own scale, independent of the game's GUI scale. The game side only uploads sheets and submits quads.
 */
abstract class Canvas {

	enum Face { TEXT, BOLD, TITLE, MONO }

	static final int PAGE = 1024;

	/** Window pixels per editor unit. */
	double s = 1.5;
	/** The window in editor units. */
	double w = 1280;
	double h = 720;

	/** One sheet of small pictures. */
	static final class Page {
		final BufferedImage image = new BufferedImage(PAGE, PAGE, BufferedImage.TYPE_INT_ARGB);
		int x = 4;
		int y;
		int row = 4;
		boolean dirty = true;
		/** Whatever the game side keeps for it. */
		Object handle;
	}

	record Spot(Page page, int x, int y, int w, int h, int ox, int oy) {
	}

	private record Letter(char c, Face face, int size, int sub) {
	}

	private final List<Page> pages = new ArrayList<>();
	private final Map<Object, Spot> spots = new HashMap<>();
	private boolean full;

	private float[] xy = new float[8 * 1024];
	private float[] uv = new float[8 * 1024];
	private int[] col = new int[4 * 1024];
	private int n;
	private Page page;
	private float x0;
	private float y0;
	private float x1;
	private float y1;

	private final Deque<double[]> clips = new ArrayDeque<>();
	private double cx0 = -1e6;
	private double cy0 = -1e6;
	private double cx1 = 1e6;
	private double cy1 = 1e6;
	/** Everything drawn is faded by this (disabled parts). */
	double fade = 1;

	// ---- the game side ----

	/** Pixels in window coordinates. */
	abstract void submit(Page page, float[] xy, float[] uv, int[] colors, int quads, float x0, float y0, float x1, float y1);

	/** A picture of its own; {@code picture} is what {@link #upload} gave. */
	abstract void submitPicture(Object picture, float[] xy, float[] uv, int[] colors, float x0, float y0, float x1, float y1);

	/** Puts a picture on the GPU, into {@code old} when it can be used again. */
	abstract Object upload(Object old, BufferedImage image);

	abstract void free(Object picture);

	/** Things drawn from now on are over everything before. */
	abstract void layer();

	// ---- frames ----

	void begin(double width, double height, double scale) {
		s = scale;
		w = width / scale;
		h = height / scale;
		if (full || pages.isEmpty()) {
			for (Page p : pages) {
				if (p.handle != null) {
					free(p.handle);
				}
			}
			pages.clear();
			spots.clear();
			full = false;
			add();
		}
		n = 0;
		page = null;
		clips.clear();
		fade = 1;
		noClip();
	}

	void end() {
		flush();
	}

	private Page add() {
		Page p = new Page();
		for (int y = 0; y < 3; y++) {
			for (int x = 0; x < 3; x++) {
				p.image.setRGB(x, y, -1);
			}
		}
		pages.add(p);
		if (pages.size() > 6) {
			full = true;
		}
		return p;
	}

	void flush() {
		if (n == 0) {
			return;
		}
		if (page == null) {
			page = pages.isEmpty() ? add() : pages.get(pages.size() - 1);
		}
		float[] a = java.util.Arrays.copyOf(xy, n * 8);
		float[] b = java.util.Arrays.copyOf(uv, n * 8);
		int[] c = java.util.Arrays.copyOf(col, n * 4);
		int q = n;
		n = 0;
		submit(page, a, b, c, q, x0, y0, x1, y1);
		page = null;
	}

	/** The next quad is on this sheet (null: any, only the white pixel is needed). */
	private void use(Page p) {
		if (p != null && page != null && p != page) {
			flush();
		}
		if (p != null) {
			page = p;
		}
		if (n == 0) {
			x0 = y0 = Float.MAX_VALUE;
			x1 = y1 = -Float.MAX_VALUE;
		}
		if ((n + 1) * 8 > xy.length) {
			xy = java.util.Arrays.copyOf(xy, xy.length * 2);
			uv = java.util.Arrays.copyOf(uv, uv.length * 2);
			col = java.util.Arrays.copyOf(col, col.length * 2);
		}
	}

	private void vertex(int k, double x, double y, double u, double v, int c) {
		int i = n * 8 + k * 2;
		xy[i] = (float) x;
		xy[i + 1] = (float) y;
		uv[i] = (float) u;
		uv[i + 1] = (float) v;
		col[n * 4 + k] = fade >= 1 ? c : c & 0xFFFFFF | (int) ((c >>> 24) * fade) << 24;
		x0 = Math.min(x0, (float) x);
		y0 = Math.min(y0, (float) y);
		x1 = Math.max(x1, (float) x);
		y1 = Math.max(y1, (float) y);
	}

	private static final double WHITE = 1.5 / PAGE;

	/** An upright quad in pixels, cut at the clip. Colors: top left, top right, bottom right, bottom left. */
	private void quad(Page p, double ax, double ay, double bx, double by, double u0, double v0, double u1, double v1, int tl, int tr, int br, int bl) {
		if (bx <= cx0 || ax >= cx1 || by <= cy0 || ay >= cy1 || bx <= ax || by <= ay) {
			return;
		}
		double w = bx - ax;
		double h = by - ay;
		if (ax < cx0 || bx > cx1 || ay < cy0 || by > cy1) {
			double l = Math.max(0, cx0 - ax) / w;
			double r = Math.max(0, bx - cx1) / w;
			double t = Math.max(0, cy0 - ay) / h;
			double b = Math.max(0, by - cy1) / h;
			double du = u1 - u0;
			double dv = v1 - v0;
			u0 += du * l;
			u1 -= du * r;
			v0 += dv * t;
			v1 -= dv * b;
			ax += w * l;
			bx -= w * r;
			ay += h * t;
			by -= h * b;
		}
		use(p);
		vertex(0, ax, ay, u0, v0, tl);
		vertex(1, ax, by, u0, v1, bl);
		vertex(2, bx, by, u1, v1, br);
		vertex(3, bx, ay, u1, v0, tr);
		n++;
	}

	private void spot(Spot sp, double ax, double ay, double bx, double by, int fx, int fy, int c) {
		double u0 = (sp.x + (fx < 0 ? sp.w : 0)) / (double) PAGE;
		double u1 = (sp.x + (fx < 0 ? 0 : sp.w)) / (double) PAGE;
		double v0 = (sp.y + (fy < 0 ? sp.h : 0)) / (double) PAGE;
		double v1 = (sp.y + (fy < 0 ? 0 : sp.h)) / (double) PAGE;
		quad(sp.page, ax, ay, bx, by, u0, v0, u1, v1, c, c, c, c);
	}

	private interface Paint {
		void on(Graphics2D g);
	}

	/** Room on a sheet for a picture of this size, painted once. */
	private Spot draw(Object key, int w, int h, int ox, int oy, Paint paint) {
		Spot sp = spots.get(key);
		if (sp != null) {
			return sp;
		}
		w = Math.max(1, Math.min(PAGE - 8, w));
		h = Math.max(1, Math.min(PAGE - 8, h));
		Page p = pages.isEmpty() ? add() : pages.get(pages.size() - 1);
		if (p.x + w + 2 > PAGE) {
			p.x = 1;
			p.y += p.row + 1;
			p.row = 0;
			if (p.y == 0) {
				p.y = 4;
			}
		}
		if (p.y + h + 2 > PAGE) {
			p = add();
		}
		int x = p.x;
		int y = Math.max(p.y, x < 4 && p.y < 4 ? 4 : p.y);
		Graphics2D g = p.image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setComposite(AlphaComposite.SrcOver);
		g.setClip(x, y, w, h);
		g.translate(x, y);
		g.setColor(Color.WHITE);
		paint.on(g);
		g.dispose();
		p.dirty = true;
		p.x += w + 1;
		p.row = Math.max(p.row, h);
		sp = new Spot(p, x, y, w, h, ox, oy);
		spots.put(key, sp);
		return sp;
	}

	// ---- clipping ----

	private void noClip() {
		cx0 = cy0 = -1e6;
		cx1 = cy1 = 1e6;
	}

	void clip(double x, double y, double w, double h) {
		clips.push(new double[] {cx0, cy0, cx1, cy1});
		cx0 = Math.max(cx0, px(x));
		cy0 = Math.max(cy0, px(y));
		cx1 = Math.min(cx1, px(x + w));
		cy1 = Math.min(cy1, px(y + h));
	}

	void unclip() {
		double[] c = clips.pop();
		cx0 = c[0];
		cy0 = c[1];
		cx1 = c[2];
		cy1 = c[3];
	}

	/** Draws the next things without the clips around them until {@link #unclip()}. */
	void freeClip() {
		clips.push(new double[] {cx0, cy0, cx1, cy1});
		noClip();
	}

	boolean clipped(double x, double y) {
		double a = x * s;
		double b = y * s;
		return a < cx0 || a >= cx1 || b < cy0 || b >= cy1;
	}

	boolean visible(double x, double y, double w, double h) {
		return (x + w) * s > cx0 && x * s < cx1 && (y + h) * s > cy0 && y * s < cy1;
	}

	/** An editor coordinate on the pixel grid. */
	double px(double v) {
		return Math.round(v * s);
	}

	/** One pixel in editor units. */
	double pixel() {
		return 1 / s;
	}

	// ---- shapes ----

	void rect(double x, double y, double w, double h, int c) {
		if (c >>> 24 == 0) {
			return;
		}
		quad(null, px(x), px(y), px(x + w), px(y + h), WHITE, WHITE, WHITE, WHITE, c, c, c, c);
	}

	/** Not on the pixel grid (waveforms, moving things). */
	void fine(double x, double y, double w, double h, int c) {
		quad(null, x * s, y * s, (x + w) * s, (y + h) * s, WHITE, WHITE, WHITE, WHITE, c, c, c, c);
	}

	void gradient(double x, double y, double w, double h, int tl, int tr, int br, int bl) {
		quad(null, px(x), px(y), px(x + w), px(y + h), WHITE, WHITE, WHITE, WHITE, tl, tr, br, bl);
	}

	void down(double x, double y, double w, double h, int top, int bottom) {
		gradient(x, y, w, h, top, top, bottom, bottom);
	}

	void across(double x, double y, double w, double h, int left, int right) {
		gradient(x, y, w, h, left, right, right, left);
	}

	private record Corner(int r) {
	}

	private record Ring(int r, int t) {
	}

	private record Soft(int r) {
	}

	void round(double x, double y, double w, double h, double r, int c) {
		round4(x, y, w, h, r, r, r, r, c);
	}

	/** Radii: top left, top right, bottom right, bottom left. */
	void round4(double x, double y, double w, double h, double tl, double tr, double br, double bl, int c) {
		if (c >>> 24 == 0) {
			return;
		}
		double ax = px(x);
		double ay = px(y);
		double bx = px(x + w);
		double by = px(y + h);
		double max = Math.floor(Math.min(bx - ax, by - ay) / 2);
		int a = (int) Math.min(max, Math.round(tl * s));
		int b = (int) Math.min(max, Math.round(tr * s));
		int d = (int) Math.min(max, Math.round(br * s));
		int e = (int) Math.min(max, Math.round(bl * s));
		int top = Math.max(a, b);
		int bottom = Math.max(d, e);
		fill(ax + a, ay, bx - b, ay + top, c);
		fill(ax, ay + top, bx, by - bottom, c);
		fill(ax + e, by - bottom, bx - d, by, c);
		if (a < top) {
			fill(ax, ay + a, ax + a, ay + top, c);
		}
		if (b < top) {
			fill(bx - b, ay + b, bx, ay + top, c);
		}
		if (e < bottom) {
			fill(ax, by - bottom, ax + e, by - e, c);
		}
		if (d < bottom) {
			fill(bx - d, by - bottom, bx, by - d, c);
		}
		corner(ax, ay, a, 1, 1, c);
		corner(bx - b, ay, b, -1, 1, c);
		corner(bx - d, by - d, d, -1, -1, c);
		corner(ax, by - e, e, 1, -1, c);
	}

	private void fill(double ax, double ay, double bx, double by, int c) {
		quad(null, ax, ay, bx, by, WHITE, WHITE, WHITE, WHITE, c, c, c, c);
	}

	private void corner(double x, double y, int r, int fx, int fy, int c) {
		if (r <= 0) {
			return;
		}
		Spot sp = draw(new Corner(r), r, r, 0, 0, g -> g.fill(new java.awt.geom.Ellipse2D.Double(0, 0, r * 2, r * 2)));
		spot(sp, x, y, x + r, y + r, fx, fy, c);
	}

	void outline(double x, double y, double w, double h, double r, int c) {
		outline(x, y, w, h, r, 1 / s, c);
	}

	void outline(double x, double y, double w, double h, double r, double thick, int c) {
		if (c >>> 24 == 0) {
			return;
		}
		double ax = px(x);
		double ay = px(y);
		double bx = px(x + w);
		double by = px(y + h);
		int t = (int) Math.max(1, Math.round(thick * s));
		int k = (int) Math.min(Math.floor(Math.min(bx - ax, by - ay) / 2), Math.round(r * s));
		k = Math.max(k, t);
		fill(ax + k, ay, bx - k, ay + t, c);
		fill(ax + k, by - t, bx - k, by, c);
		fill(ax, ay + k, ax + t, by - k, c);
		fill(bx - t, ay + k, bx, by - k, c);
		int q = k;
		Spot sp = draw(new Ring(k, t), k, k, 0, 0, g -> {
			g.setStroke(new BasicStroke(t));
			g.draw(new RoundRectangle2D.Double(t / 2.0, t / 2.0, q * 4, q * 4, q * 2 - t, q * 2 - t));
		});
		spot(sp, ax, ay, ax + k, ay + k, 1, 1, c);
		spot(sp, bx - k, ay, bx, ay + k, -1, 1, c);
		spot(sp, bx - k, by - k, bx, by, -1, -1, c);
		spot(sp, ax, by - k, ax + k, by, 1, -1, c);
	}

	void circle(double x, double y, double r, int c) {
		int k = (int) Math.max(1, Math.round(r * s));
		double ax = Math.round(x * s) - k;
		double ay = Math.round(y * s) - k;
		corner(ax, ay, k, 1, 1, c);
		corner(ax + k, ay, k, -1, 1, c);
		corner(ax + k, ay + k, k, -1, -1, c);
		corner(ax, ay + k, k, 1, -1, c);
	}

	void ring(double x, double y, double r, double thick, int c) {
		outline(x - r, y - r, r * 2, r * 2, r, thick, c);
	}

	/** A soft shadow around a box. */
	void shadow(double x, double y, double w, double h, double spread, int c) {
		int k = (int) Math.max(2, Math.round(spread * s));
		Spot sp = draw(new Soft(k), k, k, 0, 0, g -> {
			g.setComposite(AlphaComposite.Src);
			for (int j = 0; j < k; j++) {
				for (int i = 0; i < k; i++) {
					double d = Math.min(1, Math.hypot(k - i - 0.5, k - j - 0.5) / k);
					double a = (1 - d) * (1 - d) * (1 + 2 * d);
					g.setColor(new Color(255, 255, 255, (int) (a * a * 255)));
					g.fillRect(i, j, 1, 1);
				}
			}
		});
		double ax = px(x);
		double ay = px(y);
		double bx = px(x + w);
		double by = px(y + h);
		spot(sp, ax - k, ay - k, ax, ay, 1, 1, c);
		spot(sp, bx, ay - k, bx + k, ay, -1, 1, c);
		spot(sp, bx, by, bx + k, by + k, -1, -1, c);
		spot(sp, ax - k, by, ax, by + k, 1, -1, c);
		double e = 0.5 / PAGE;
		double u = (sp.x + sp.w) / (double) PAGE - e;
		double v = (sp.y + sp.h) / (double) PAGE - e;
		double u0 = sp.x / (double) PAGE;
		double v0 = sp.y / (double) PAGE;
		quad(sp.page, ax, ay - k, bx, ay, u, v0, u, v, c, c, c, c);
		quad(sp.page, ax, by, bx, by + k, u, v, u, v0, c, c, c, c);
		quad(sp.page, ax - k, ay, ax, by, u0, v, u, v, c, c, c, c);
		quad(sp.page, bx, ay, bx + k, by, u, v, u0, v, c, c, c, c);
	}

	void line(double ax, double ay, double bx, double by, double thick, int c) {
		line(ax, ay, bx, by, thick, c, c);
	}

	/** A smooth line in any direction. */
	void line(double ax, double ay, double bx, double by, double thick, int ca, int cb) {
		double[] q = {ax * s, ay * s, bx * s, by * s};
		if (!cut(q)) {
			return;
		}
		Spot sp = draw("line", 4, 8, 0, 0, g -> {
			g.setComposite(AlphaComposite.Src);
			g.setColor(new Color(255, 255, 255, 0));
			g.fillRect(0, 0, 4, 8);
			g.setColor(Color.WHITE);
			g.fillRect(0, 2, 4, 4);
		});
		double dx = q[2] - q[0];
		double dy = q[3] - q[1];
		double len = Math.hypot(dx, dy);
		if (len < 1e-6) {
			return;
		}
		double t = Math.max(1, thick * s);
		// the sheet's row edge is a one pixel ramp: half the thickness plus half a pixel on both sides
		double o = t / 2 + 0.5;
		double nx = -dy / len * o;
		double ny = dx / len * o;
		double u = (sp.x + 2) / (double) PAGE;
		double mid = (sp.y + 4) / (double) PAGE;
		double edge = 2.5 / PAGE;
		use(sp.page);
		// three strips: ramp, body, ramp
		double k = (t / 2 - 0.5) / o;
		strip(q, nx, ny, 1, k, u, mid - edge, mid - 1.5 / PAGE, ca, cb);
		if (k > 0) {
			strip(q, nx, ny, k, -k, u, mid - 1.5 / PAGE, mid + 1.5 / PAGE, ca, cb);
		}
		strip(q, nx, ny, -k, -1, u, mid + 1.5 / PAGE, mid + edge, ca, cb);
	}

	private void strip(double[] q, double nx, double ny, double a, double b, double u, double va, double vb, int ca, int cb) {
		use(page);
		vertex(0, q[0] - nx * a, q[1] - ny * a, u, va, ca);
		vertex(1, q[0] - nx * b, q[1] - ny * b, u, vb, ca);
		vertex(2, q[2] - nx * b, q[3] - ny * b, u, vb, cb);
		vertex(3, q[2] - nx * a, q[3] - ny * a, u, va, cb);
		n++;
	}

	/** Cuts a line at the clip. */
	private boolean cut(double[] q) {
		double t0 = 0;
		double t1 = 1;
		double dx = q[2] - q[0];
		double dy = q[3] - q[1];
		double[] p = {-dx, dx, -dy, dy};
		double[] e = {q[0] - cx0, cx1 - q[0], q[1] - cy0, cy1 - q[1]};
		for (int i = 0; i < 4; i++) {
			if (Math.abs(p[i]) < 1e-9) {
				if (e[i] < 0) {
					return false;
				}
				continue;
			}
			double r = e[i] / p[i];
			if (p[i] < 0) {
				t0 = Math.max(t0, r);
			} else {
				t1 = Math.min(t1, r);
			}
		}
		if (t0 >= t1) {
			return false;
		}
		double ax = q[0];
		double ay = q[1];
		q[0] = ax + dx * t0;
		q[1] = ay + dy * t0;
		q[2] = ax + dx * t1;
		q[3] = ay + dy * t1;
		return true;
	}

	/** Any four corners, in order; not cut at the clip but left out when it leaves it. */
	void corners(double[] p, int c) {
		for (int i = 0; i < 4; i++) {
			if (clipped(p[i * 2], p[i * 2 + 1])) {
				return;
			}
		}
		use(null);
		for (int i = 0; i < 4; i++) {
			vertex(i, p[i * 2] * s, p[i * 2 + 1] * s, WHITE, WHITE, c);
		}
		n++;
		use(null);
		for (int i = 0; i < 4; i++) {
			vertex(i, p[(3 - i) * 2] * s, p[(3 - i) * 2 + 1] * s, WHITE, WHITE, c);
		}
		n++;
	}

	// ---- text ----

	private static final Map<Face, Font> FONTS = new HashMap<>();
	private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
	private final Map<Object, Float> widths = new HashMap<>();

	private static Font font(Face f) {
		return FONTS.computeIfAbsent(f, k -> {
			String name = switch (k) {
				case TEXT -> "inter_medium";
				case BOLD -> "inter_semibold";
				case TITLE -> "sora_semibold";
				case MONO -> "geist_mono_medium";
			};
			try (InputStream in = TypeRaster.files.open("velo-client:font/" + name + ".ttf")) {
				return Font.createFont(Font.TRUETYPE_FONT, in);
			} catch (Exception e) {
				return new Font(Font.DIALOG, Font.PLAIN, 12);
			}
		});
	}

	private static Font fontFor(Face f, char c, float size) {
		Font own = font(f);
		return (own.canDisplay(c) ? own : new Font(Font.DIALOG, Font.PLAIN, 12)).deriveFont(size);
	}

	/** Quarter pixels, so every size asked for is one that is kept. */
	private int sizeKey(double size) {
		return (int) Math.round(size * s * 4);
	}

	private float advance(char c, Face f, int size) {
		return widths.computeIfAbsent(new Letter(c, f, size, 0),
				k -> (float) fontFor(f, c, size / 4f).createGlyphVector(FRC, new char[] {c}).getGlyphMetrics(0).getAdvanceX());
	}

	double width(String text, double size, Face f) {
		int k = sizeKey(size);
		double w = 0;
		for (int i = 0; i < text.length(); i++) {
			w += advance(text.charAt(i), f, k);
		}
		return w / s;
	}

	/** One line, its capitals centred on {@code cy}. Returns its width. */
	double text(String text, double x, double cy, double size, Face f, int c) {
		if (text == null || text.isEmpty()) {
			return 0;
		}
		int k = sizeKey(size);
		double cap = size * s * (f == Face.TITLE ? 0.70 : 0.727);
		double base = Math.round(cy * s + cap / 2);
		double at = x * s;
		double from = at;
		if (base < cy0 - 4 || base - size * s > cy1 + 4) {
			return width(text, size, f);
		}
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			float adv = advance(ch, f, k);
			if (ch != ' ' && at + adv > cx0 && at < cx1) {
				double whole = Math.floor(at);
				int sub = (int) Math.floor((at - whole) * 4);
				Spot sp = spots.get(new Letter(ch, f, k, sub));
				if (sp == null) {
					GlyphVector gv = fontFor(f, ch, k / 4f).createGlyphVector(FRC, new char[] {ch});
					Rectangle2D r = gv.getVisualBounds();
					int ox = (int) Math.floor(r.getX() + sub / 4.0) - 1;
					int oy = (int) Math.floor(r.getY()) - 1;
					int gw = (int) Math.ceil(r.getMaxX() + sub / 4.0) + 1 - ox;
					int gh = (int) Math.ceil(r.getMaxY()) + 1 - oy;
					sp = draw(new Letter(ch, f, k, sub), gw, gh, ox, oy, g -> g.fill(gv.getOutline(-ox + sub / 4f, -oy)));
				}
				double gx = whole + sp.ox;
				double gy = base + sp.oy;
				spot(sp, gx, gy, gx + sp.w, gy + sp.h, 1, 1, c);
			}
			at += adv;
		}
		return (at - from) / s;
	}

	double text(String text, double x, double cy, double size, int c) {
		return text(text, x, cy, size, Face.TEXT, c);
	}

	void middle(String text, double x, double cy, double size, Face f, int c) {
		text(text, x - width(text, size, f) / 2, cy, size, f, c);
	}

	void right(String text, double x, double cy, double size, Face f, int c) {
		text(text, x - width(text, size, f), cy, size, f, c);
	}

	/** The text, shortened with dots when it is wider than {@code max}. */
	String fit(String text, double max, double size, Face f) {
		if (width(text, size, f) <= max) {
			return text;
		}
		int k = sizeKey(size);
		double left = max * s - advance('.', f, k) * 2;
		for (int i = 0; i < text.length(); i++) {
			left -= advance(text.charAt(i), f, k);
			if (left < 0) {
				return text.substring(0, i).stripTrailing() + "..";
			}
		}
		return text;
	}

	/** Lines of at most {@code max} width. */
	List<String> wrap(String text, double max, double size, Face f) {
		List<String> out = new ArrayList<>();
		for (String part : text.split("\n")) {
			StringBuilder line = new StringBuilder();
			for (String word : part.split(" ")) {
				String next = line.isEmpty() ? word : line + " " + word;
				if (!line.isEmpty() && width(next, size, f) > max) {
					out.add(line.toString());
					line = new StringBuilder(word);
				} else {
					line = new StringBuilder(next);
				}
			}
			out.add(line.toString());
		}
		return out;
	}

	// ---- icons ----

	private record Icon(String name, int size) {
	}

	/** An icon centred on a point. */
	void icon(String name, double cx, double cy, double size, int c) {
		int k = (int) Math.max(4, Math.round(size * s));
		Spot sp = draw(new Icon(name, k), k + 2, k + 2, 0, 0, g -> {
			g.translate(1, 1);
			g.scale(k / 24.0, k / 24.0);
			g.setStroke(new BasicStroke((float) Math.max(1.7, 1.25 * 24 / k), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			Icons.paint(g, name);
		});
		double x = Math.round(cx * s - sp.w / 2.0);
		double y = Math.round(cy * s - sp.h / 2.0);
		spot(sp, x, y, x + sp.w, y + sp.h, 1, 1, c);
	}

	/** Any shape, drawn once under a key and tinted. */
	void shape(String key, double x, double y, double w, double h, java.util.function.Supplier<Path2D> shape, int c) {
		int kw = (int) Math.max(1, Math.round(w * s));
		int kh = (int) Math.max(1, Math.round(h * s));
		Spot sp = draw(key + kw + "x" + kh, kw + 2, kh + 2, 0, 0, g -> {
			g.translate(1, 1);
			g.fill(AffineTransform.getScaleInstance(kw, kh).createTransformedShape(shape.get()));
		});
		double ax = Math.round(x * s) - 1;
		double ay = Math.round(y * s) - 1;
		spot(sp, ax, ay, ax + sp.w, ay + sp.h, 1, 1, c);
	}

	/** A small picture kept on the sheets (thumbnails that never change). */
	void small(String key, double x, double y, double w, double h, java.util.function.Supplier<BufferedImage> image, int tint) {
		int kw = (int) Math.max(1, Math.round(w * s));
		int kh = (int) Math.max(1, Math.round(h * s));
		Spot sp = draw(key + kw + "x" + kh, kw, kh, 0, 0, g -> {
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(image.get(), 0, 0, kw, kh, null);
		});
		double ax = Math.round(x * s);
		double ay = Math.round(y * s);
		spot(sp, ax, ay, ax + sp.w, ay + sp.h, 1, 1, tint);
	}

	/** A picture of its own on the GPU, u/v as parts of it. */
	void picture(Object picture, double x, double y, double w, double h, double u0, double v0, double u1, double v1, int tint) {
		double ax = x * s;
		double ay = y * s;
		double bx = (x + w) * s;
		double by = (y + h) * s;
		if (picture == null || bx <= cx0 || ax >= cx1 || by <= cy0 || ay >= cy1) {
			return;
		}
		flush();
		double l = Math.max(0, cx0 - ax) / (bx - ax);
		double r = Math.max(0, bx - cx1) / (bx - ax);
		double t = Math.max(0, cy0 - ay) / (by - ay);
		double b = Math.max(0, by - cy1) / (by - ay);
		double du = u1 - u0;
		double dv = v1 - v0;
		double pw = bx - ax;
		double ph = by - ay;
		float qx0 = (float) (ax + pw * l);
		float qx1 = (float) (bx - pw * r);
		float qy0 = (float) (ay + ph * t);
		float qy1 = (float) (by - ph * b);
		float a0 = (float) (u0 + du * l);
		float a1 = (float) (u1 - du * r);
		float b0 = (float) (v0 + dv * t);
		float b1 = (float) (v1 - dv * b);
		submitPicture(picture, new float[] {qx0, qy0, qx0, qy1, qx1, qy1, qx1, qy0}, new float[] {a0, b0, a0, b1, a1, b1, a1, b0},
				new int[] {tint, tint, tint, tint}, qx0, qy0, qx1, qy1);
	}

	/** Gives all sheets back (the screen closed). */
	void dispose() {
		for (Page p : pages) {
			if (p.handle != null) {
				free(p.handle);
				p.handle = null;
			}
		}
		pages.clear();
		spots.clear();
	}
}
