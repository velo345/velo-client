package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.util.ClientCompat;

/**
 * Shared low-level drawing helpers for the custom widget toolkit.
 *
 * Rounded shapes are real geometry, not stair-stepped pixel rows: the outline is sampled as a
 * polygon, filled as a fan, and wrapped in a fringe one <i>screen</i> pixel wide whose outer
 * vertices fade to alpha 0. Vertex-color interpolation turns that fringe into an anti-aliased
 * edge, so corners stay smooth at every GUI scale (the old per-row version could only ever be as
 * fine as one GUI unit - 2-4 screen pixels - which is what made every corner look pixelated).
 * The fringe sits centered on the shape's edge, so straight edges on the pixel grid stay exactly
 * as crisp as before.
 *
 * Every shape is submitted as ONE gui element ({@link VeloShapeElement}) - vanilla's per-element
 * layering test is quadratic, so splitting a panel into many fills is expensive.
 * Render thread only (the builder below is shared, non-reentrant scratch space).
 */
public final class VeloDraw {

	private static float[] xy = new float[2048];
	private static int[] colors = new int[1024];
	private static int quadCount;
	private static float minX;
	private static float minY;
	private static float maxX;
	private static float maxY;

	// Ring scratch: up to 4 corners x (MAX_SEGMENTS + 1) points.
	private static final int MAX_SEGMENTS = 16;
	private static final float[][] RINGS = new float[4][4 * (MAX_SEGMENTS + 1) * 2];
	/** cos/sin of a quarter arc in {@code segments} steps, for every segment count {@link #ring} uses. */
	private static final float[][] ARC_COS = new float[MAX_SEGMENTS + 1][];
	private static final float[][] ARC_SIN = new float[MAX_SEGMENTS + 1][];

	static {
		for (int segments = 1; segments <= MAX_SEGMENTS; segments++) {
			ARC_COS[segments] = new float[segments + 1];
			ARC_SIN[segments] = new float[segments + 1];
			for (int s = 0; s <= segments; s++) {
				double a = (Math.PI / 2) * s / segments;
				ARC_COS[segments][s] = (float) Math.cos(a);
				ARC_SIN[segments][s] = (float) Math.sin(a);
			}
		}
	}

	private VeloDraw() {
	}

	// ---------------------------------------------------------------- builder

	private static boolean batching;

	/**
	 * Starts collecting every shape drawn until {@link #endBatch} into one gui element - for widgets that draw many
	 * small shapes each frame (Keystrokes' keys). The pose must not change in between.
	 */
	public static void beginBatch() {
		begin();
		batching = true;
	}

	public static void endBatch(DrawContext context) {
		batching = false;
		submit(context);
	}

	private static void begin() {
		if (batching) {
			return;
		}
		quadCount = 0;
		minX = minY = Float.MAX_VALUE;
		maxX = maxY = -Float.MAX_VALUE;
	}

	private static void vertex(int index, float x, float y, int color) {
		xy[index * 2] = x;
		xy[index * 2 + 1] = y;
		colors[index] = color;
		if (x < minX) {
			minX = x;
		}
		if (x > maxX) {
			maxX = x;
		}
		if (y < minY) {
			minY = y;
		}
		if (y > maxY) {
			maxY = y;
		}
	}

	private static void quad(float ax, float ay, int ca, float bx, float by, int cb,
			float cx, float cy, int cc, float dx, float dy, int cd) {
		int base = quadCount * 4;
		if ((base + 4) * 2 > xy.length) {
			xy = java.util.Arrays.copyOf(xy, xy.length * 2);
			colors = java.util.Arrays.copyOf(colors, colors.length * 2);
		}
		// The GUI pipeline culls back faces: vanilla's own quads run counter-clockwise on screen, so
		// flip any quad wound the other way (ring strips come out in either orientation).
		float area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax) + (cx - ax) * (dy - ay) - (cy - ay) * (dx - ax);
		vertex(base, ax, ay, ca);
		vertex(base + 2, cx, cy, cc);
		if (area > 0) {
			vertex(base + 1, dx, dy, cd);
			vertex(base + 3, bx, by, cb);
		} else {
			vertex(base + 1, bx, by, cb);
			vertex(base + 3, dx, dy, cd);
		}
		quadCount++;
	}

	private static void rect(float x0, float y0, float x1, float y1, int color) {
		if (x0 == x1 || y0 == y1) {
			return;
		}
		quad(x0, y0, color, x0, y1, color, x1, y1, color, x1, y0, color);
	}

	/**
	 * Receives the shapes instead of the GUI while set (World Notes draw the same card as real geometry in the world):
	 * {@code count} quads, 4 corners each, {@code xy} interleaved, one ARGB colour per corner.
	 */
	public interface ShapeSink {
		void quads(float[] xy, int[] colors, int count);
	}

	private static ShapeSink capture;
	private static float capturePixel = 0.5f;
	private static float capturePixelsPerUnit = 4f;

	/** Sends every shape to {@code sink} (null = back to the GUI); {@code pixel} is the anti-aliasing fringe in its units. */
	public static void capture(ShapeSink sink, float pixel) {
		capture(sink, pixel, 4f);
	}

	/**
	 * Like {@link #capture(ShapeSink, float)}, with how many screen pixels one captured unit covers - corners get as many
	 * segments as that size needs (World Notes: a card across the room needs 2 per corner, not 15).
	 */
	public static void capture(ShapeSink sink, float pixel, float pixelsPerUnit) {
		capture = sink;
		capturePixel = pixel;
		capturePixelsPerUnit = pixelsPerUnit;
	}

	private static void submit(DrawContext context) {
		if (batching || quadCount == 0) {
			return;
		}
		if (capture != null) {
			capture.quads(xy, colors, quadCount);
			return;
		}
		VeloShapeElement.submit(context, xy, colors, quadCount,
				(int) Math.floor(minX), (int) Math.floor(minY), (int) Math.ceil(maxX), (int) Math.ceil(maxY));
	}

	/** One screen pixel in GUI units - the width of the anti-aliasing fringe. */
	private static float pixel() {
		return capture != null ? capturePixel : 1f / Math.max(1, ClientCompat.guiScale());
	}

	private static int transparent(int argb) {
		return argb & 0x00FFFFFF;
	}

	private static int scaleAlpha(int argb, float factor) {
		int alpha = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, factor)));
		return (alpha << 24) | (argb & 0x00FFFFFF);
	}

	private static int segmentsFor(float radius) {
		float px = radius * (capture != null ? capturePixelsPerUnit : Math.max(1, ClientCompat.guiScale()));
		// 2026-11-25: one segment per ~4.5 px of arc (still under 0.2 px deviation) - half the vertices of before,
		// rounded panels were the biggest part of the drawer's GUI geometry
		return Math.max(1, Math.min(MAX_SEGMENTS, (int) Math.ceil(px / 4.5f) + 1));
	}

	/**
	 * Samples the outline of a rounded rectangle moved {@code inset} units inward (negative =
	 * outward) into {@code out}; returns the point count. Every call with the same segment count
	 * yields corresponding points, so two rings can be stitched into a strip.
	 */
	private static int ring(float[] out, float x, float y, float w, float h, float radius, boolean roundBottom,
			float inset, int segments) {
		int n = 0;
		for (int corner = 0; corner < 4; corner++) {
			float r = corner >= 2 && !roundBottom ? 0f : radius;
			float reach = Math.max(r, inset);
			float rad = reach - inset;
			float cx = corner == 0 || corner == 3 ? x + reach : x + w - reach;
			float cy = corner <= 1 ? y + reach : y + h - reach;
			// The corner's quarter arc runs from PI + corner * PI/2: cos/sin of that are the quarter arc's own values
			// swapped and negated - from a table instead of two trig calls per point of every shape every frame.
			float[] arcCos = ARC_COS[segments];
			float[] arcSin = ARC_SIN[segments];
			for (int s = 0; s <= segments; s++) {
				float c = arcCos[s];
				float sn = arcSin[s];
				float dx;
				float dy;
				switch (corner) {
					case 0 -> {
						dx = -c;
						dy = -sn;
					}
					case 1 -> {
						dx = sn;
						dy = -c;
					}
					case 2 -> {
						dx = c;
						dy = sn;
					}
					default -> {
						dx = -sn;
						dy = c;
					}
				}
				out[n * 2] = cx + dx * rad;
				out[n * 2 + 1] = cy + dy * rad;
				n++;
			}
		}
		return n;
	}

	/** Gradient color for a point at height {@code py}. */
	private static int shade(float py, float y, float h, int top, int bottom) {
		if (top == bottom || h <= 0) {
			return top;
		}
		return VeloAnim.lerpArgb(top, bottom, (py - y) / h);
	}

	private static void fan(float[] ring, int n, float y, float h, int top, int bottom) {
		float ox = ring[0];
		float oy = ring[1];
		int oc = shade(oy, y, h, top, bottom);
		for (int i = 1; i + 1 < n; i += 2) {
			int j = Math.min(i + 2, n - 1);
			quad(ox, oy, oc,
					ring[i * 2], ring[i * 2 + 1], shade(ring[i * 2 + 1], y, h, top, bottom),
					ring[(i + 1) * 2], ring[(i + 1) * 2 + 1], shade(ring[(i + 1) * 2 + 1], y, h, top, bottom),
					ring[j * 2], ring[j * 2 + 1], shade(ring[j * 2 + 1], y, h, top, bottom));
		}
	}

	/** Stitches two corresponding rings into a strip, inner points tinted {@code inner*}, outer {@code outer*}. */
	private static void strip(float[] a, float[] b, int n, float y, float h,
			int aTop, int aBottom, int bTop, int bBottom) {
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			quad(a[i * 2], a[i * 2 + 1], shade(a[i * 2 + 1], y, h, aTop, aBottom),
					b[i * 2], b[i * 2 + 1], shade(b[i * 2 + 1], y, h, bTop, bBottom),
					b[j * 2], b[j * 2 + 1], shade(b[j * 2 + 1], y, h, bTop, bBottom),
					a[j * 2], a[j * 2 + 1], shade(a[j * 2 + 1], y, h, aTop, aBottom));
		}
	}

	private static void addRoundedFill(float x, float y, float w, float h, float radius, boolean roundBottom,
			int top, int bottom) {
		if (w <= 0 || h <= 0) {
			return;
		}
		radius = Math.max(0, Math.min(radius, Math.min(w, h) / 2f));
		float half = Math.min(pixel() / 2f, Math.min(w, h) / 2f);
		int segments = segmentsFor(radius);
		int n = ring(RINGS[0], x, y, w, h, radius, roundBottom, half, segments);
		ring(RINGS[1], x, y, w, h, radius, roundBottom, -half, segments);
		fan(RINGS[0], n, y, h, top, bottom);
		strip(RINGS[0], RINGS[1], n, y, h, top, bottom, transparent(top), transparent(bottom));
	}

	// ---------------------------------------------------------------- public API

	public static void strokeRect(DrawContext context, int x, int y, int width, int height, int color) {
		begin();
		rect(x, y, x + width, y + 1, color);
		rect(x, y + height - 1, x + width, y + height, color);
		rect(x, y + 1, x + 1, y + height - 1, color);
		rect(x + width - 1, y + 1, x + width, y + height - 1, color);
		submit(context);
	}

	/** Fills a rectangle with smooth, anti-aliased circular corners. */
	public static void fillRounded(DrawContext context, int x, int y, int width, int height, int radius, int color) {
		fillRounded(context, (float) x, y, width, height, radius, color);
	}

	/** Float variant, for things that animate (sliding knobs, growing bars) without snapping to whole GUI units. */
	public static void fillRounded(DrawContext context, float x, float y, float width, float height, float radius, int color) {
		begin();
		addRoundedFill(x, y, width, height, radius, true, color, color);
		submit(context);
	}

	/** Rounded fill with a vertical gradient from {@code top} to {@code bottom}. */
	public static void fillRoundedGradient(DrawContext context, int x, int y, int width, int height, int radius,
			int top, int bottom) {
		begin();
		addRoundedFill(x, y, width, height, radius, true, top, bottom);
		submit(context);
	}

	/**
	 * Rounded fill with its own colour at each corner (top-left, top-right, bottom-left, bottom-right), blended across
	 * the shape from the centre - a soft wash of several colours (the Media Player's cover palette) in one shape.
	 */
	public static void fillRounded4(DrawContext context, int x, int y, int width, int height, int radius,
			int topLeft, int topRight, int bottomLeft, int bottomRight) {
		if (width <= 0 || height <= 0) {
			return;
		}
		begin();
		float r = Math.max(0, Math.min(radius, Math.min(width, height) / 2f));
		float half = Math.min(pixel() / 2f, Math.min(width, height) / 2f);
		int segments = segmentsFor(r);
		int n = ring(RINGS[0], x, y, width, height, r, true, half, segments);
		ring(RINGS[1], x, y, width, height, r, true, -half, segments);
		float[] in = RINGS[0];
		float[] out = RINGS[1];
		float cx = x + width / 2f;
		float cy = y + height / 2f;
		int center = corners(cx, cy, x, y, width, height, topLeft, topRight, bottomLeft, bottomRight);
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			int ci = corners(in[i * 2], in[i * 2 + 1], x, y, width, height, topLeft, topRight, bottomLeft, bottomRight);
			int cj = corners(in[j * 2], in[j * 2 + 1], x, y, width, height, topLeft, topRight, bottomLeft, bottomRight);
			quad(cx, cy, center, in[i * 2], in[i * 2 + 1], ci, in[j * 2], in[j * 2 + 1], cj, in[j * 2], in[j * 2 + 1], cj);
			quad(in[i * 2], in[i * 2 + 1], ci, out[i * 2], out[i * 2 + 1], transparent(ci),
					out[j * 2], out[j * 2 + 1], transparent(cj), in[j * 2], in[j * 2 + 1], cj);
		}
		submit(context);
	}

	/** The bilinear mix of four corner colours at (px, py) inside the box. */
	private static int corners(float px, float py, float x, float y, float w, float h, int tl, int tr, int bl, int br) {
		float u = Math.max(0f, Math.min(1f, (px - x) / w));
		float v = Math.max(0f, Math.min(1f, (py - y) / h));
		return VeloAnim.lerpArgb(VeloAnim.lerpArgb(tl, tr, u), VeloAnim.lerpArgb(bl, br, u), v);
	}

	public static void fillRoundedBounds(DrawContext context, int x1, int y1, int x2, int y2, int radius, int color) {
		fillRounded(context, x1, y1, x2 - x1, y2 - y1, radius, color);
	}

	/**
	 * Like {@link #fillRounded} but only the top two corners are rounded - for a header band sitting
	 * flush against a rounded panel's top edge.
	 */
	public static void fillRoundedTop(DrawContext context, int x, int y, int width, int height, int radius, int color) {
		begin();
		addRoundedFill(x, y, width, height, radius, false, color, color);
		submit(context);
	}

	/** The four bits between a box and the rounded shape inside it: dims the corners around a rounded cut-out. */
	public static void fillOutsideCorners(DrawContext context, float x, float y, float width, float height, float radius, int color) {
		float r = Math.max(0f, Math.min(radius, Math.min(width, height) / 2f));
		if (r <= 0f) {
			return;
		}
		begin();
		int steps = segmentsFor(r) * 2;
		for (int corner = 0; corner < 4; corner++) {
			float sx = (corner & 1) == 0 ? -1f : 1f;
			float sy = corner < 2 ? -1f : 1f;
			float tipX = sx < 0 ? x : x + width;
			float tipY = sy < 0 ? y : y + height;
			float cx = tipX - sx * r;
			float cy = tipY - sy * r;
			float px = cx + sx * r;
			float py = cy;
			for (int i = 1; i <= steps; i++) {
				double angle = Math.PI / 2 * i / steps;
				float nx = cx + sx * r * (float) Math.cos(angle);
				float ny = cy + sy * r * (float) Math.sin(angle);
				quad(tipX, tipY, color, px, py, color, nx, ny, color, nx, ny, color);
				px = nx;
				py = ny;
			}
		}
		submit(context);
	}

	/** One-unit rounded outline matching {@link #fillRounded}'s curve exactly. */
	public static void strokeRounded(DrawContext context, int x, int y, int width, int height, int radius, int color) {
		strokeRounded(context, (float) x, y, width, height, radius, 1f, color);
	}

	/** The menus have no faint white/grey outlines: surfaces are told apart by their fill (like the launcher's). */
	private static boolean hairline(int color) {
		int r = color >> 16 & 0xFF, g = color >> 8 & 0xFF, b = color & 0xFF;
		return color >>> 24 < 0x60 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 28;
	}

	public static void strokeRounded(DrawContext context, float x, float y, float width, float height, float radius,
			float thickness, int color) {
		if (width <= 0 || height <= 0 || hairline(color)) {
			return;
		}
		radius = Math.max(0, Math.min(radius, Math.min(width, height) / 2f));
		thickness = Math.min(thickness, Math.min(width, height) / 2f);
		float half = pixel() / 2f;
		int segments = segmentsFor(radius);
		begin();
		int n = ring(RINGS[0], x, y, width, height, radius, true, -half, segments);
		ring(RINGS[1], x, y, width, height, radius, true, Math.min(half, thickness / 2f), segments);
		ring(RINGS[2], x, y, width, height, radius, true, Math.max(thickness / 2f, thickness - half), segments);
		ring(RINGS[3], x, y, width, height, radius, true, thickness + half, segments);
		int clear = transparent(color);
		strip(RINGS[1], RINGS[0], n, y, height, color, color, clear, clear);
		strip(RINGS[1], RINGS[2], n, y, height, color, color, color, color);
		strip(RINGS[2], RINGS[3], n, y, height, color, color, clear, clear);
		submit(context);
	}

	// Glow rays: directions around the centre (precomputed, no trig per frame) and the falloff sampled at these radii.
	private static final int GLOW_RAYS = 40;
	private static final float[] GLOW_COS = new float[GLOW_RAYS];
	private static final float[] GLOW_SIN = new float[GLOW_RAYS];
	private static final float[] GLOW_STEPS = {0.2f, 0.42f, 0.66f, 1f};
	private static final float[] GLOW_PTS = new float[GLOW_RAYS * 2 * 4];
	private static final int[] GLOW_COL = new int[GLOW_RAYS * 4];

	static {
		for (int i = 0; i < GLOW_RAYS; i++) {
			double angle = Math.PI * 2 * i / GLOW_RAYS;
			GLOW_COS[i] = (float) Math.cos(angle);
			GLOW_SIN[i] = (float) Math.sin(angle);
		}
	}

	/**
	 * A soft radial glow of {@code color} (its alpha at the centre, fading to nothing at {@code reach}) around
	 * ({@code cx}, {@code cy}), clipped to the rounded rectangle - the light under the cursor on a hovered button. Rays
	 * from the centre stop at the shape's edge, so nothing spills past the corners; one shape element, no texture.
	 */
	public static void radialGlow(DrawContext context, float x, float y, float w, float h, float radius,
			float cx, float cy, float reach, int color) {
		if (w <= 1 || h <= 1 || reach <= 0 || (color >>> 24) == 0) {
			return;
		}
		float r = Math.max(0, Math.min(radius, Math.min(w, h) / 2f));
		// the centre has to lie inside the shape (the cursor may be in a cut-off corner or just left it)
		cx = Math.max(x + 0.01f, Math.min(x + w - 0.01f, cx));
		cy = Math.max(y + 0.01f, Math.min(y + h - 0.01f, cy));
		float ccx = cx < x + r ? x + r : cx > x + w - r ? x + w - r : cx;
		float ccy = cy < y + r ? y + r : cy > y + h - r ? y + h - r : cy;
		float ox = cx - ccx;
		float oy = cy - ccy;
		float od = (float) Math.sqrt(ox * ox + oy * oy);
		if (od > r - 0.05f && od > 0) {
			float s = Math.max(0, r - 0.05f) / od;
			cx = ccx + ox * s;
			cy = ccy + oy * s;
		}
		int steps = GLOW_STEPS.length;
		for (int i = 0; i < GLOW_RAYS; i++) {
			float dx = GLOW_COS[i];
			float dy = GLOW_SIN[i];
			float edge = edgeDistance(x, y, w, h, r, cx, cy, dx, dy);
			for (int k = 0; k < steps; k++) {
				float d = Math.min(GLOW_STEPS[k] * reach, edge);
				int p = (i * steps + k);
				GLOW_PTS[p * 2] = cx + dx * d;
				GLOW_PTS[p * 2 + 1] = cy + dy * d;
				GLOW_COL[p] = scaleAlpha(color, falloff(d / reach));
			}
		}
		begin();
		for (int i = 0; i < GLOW_RAYS; i++) {
			int j = (i + 1) % GLOW_RAYS;
			int a0 = i * steps;
			int b0 = j * steps;
			// centre fan (a triangle as a quad with a doubled corner)
			quad(cx, cy, color, GLOW_PTS[a0 * 2], GLOW_PTS[a0 * 2 + 1], GLOW_COL[a0],
					GLOW_PTS[b0 * 2], GLOW_PTS[b0 * 2 + 1], GLOW_COL[b0], GLOW_PTS[b0 * 2], GLOW_PTS[b0 * 2 + 1], GLOW_COL[b0]);
			for (int k = 1; k < steps; k++) {
				int a = a0 + k;
				int b = b0 + k;
				quad(GLOW_PTS[(a - 1) * 2], GLOW_PTS[(a - 1) * 2 + 1], GLOW_COL[a - 1], GLOW_PTS[a * 2], GLOW_PTS[a * 2 + 1], GLOW_COL[a],
						GLOW_PTS[b * 2], GLOW_PTS[b * 2 + 1], GLOW_COL[b], GLOW_PTS[(b - 1) * 2], GLOW_PTS[(b - 1) * 2 + 1], GLOW_COL[b - 1]);
			}
		}
		submit(context);
	}

	/**
	 * The mouse's own light on a tile: what lies within {@code reach} of the pointer brightens - a whisper on the face,
	 * a little more on the rim - also while the pointer is on a neighbour. Nothing is lit anywhere else.
	 */
	public static void spotlight(DrawContext context, float x, float y, float w, float h, float radius,
			float mx, float my, float reach, int face, int rim) {
		float nx = Math.max(x, Math.min(x + w, mx)) - mx;
		float ny = Math.max(y, Math.min(y + h, my)) - my;
		if (w <= 2 || h <= 2 || reach <= 0 || nx * nx + ny * ny >= reach * reach) {
			return;
		}
		float r = Math.max(0, Math.min(radius, Math.min(w, h) / 2f));
		begin();
		if ((face >>> 24) != 0) {
			// rows that follow the corners, so the light keeps the tile's shape
			int mid = Math.max(1, (int) Math.ceil((h - 2 * r) / 8f));
			int rows = 8 + mid;
			int cols = Math.max(1, (int) Math.ceil(w / 8f));
			float py = y;
			float inset = r;
			for (int i = 1; i <= rows; i++) {
				float qy = i <= 4 ? y + r * i / 4f : i <= 4 + mid ? y + r + (h - 2 * r) * (i - 4) / mid : y + h - r + r * (i - 4 - mid) / 4f;
				float d = i < 4 ? r - (qy - y) : i > 4 + mid ? qy - (y + h - r) : 0f;
				float next = r - (float) Math.sqrt(Math.max(0f, r * r - d * d));
				for (int c = 0; c < cols; c++) {
					float u = c / (float) cols;
					float v = (c + 1) / (float) cols;
					float ax = x + inset + (w - 2 * inset) * u;
					float bx = x + inset + (w - 2 * inset) * v;
					float cx = x + next + (w - 2 * next) * v;
					float dx = x + next + (w - 2 * next) * u;
					quad(ax, py, lit(face, ax - mx, py - my, reach), bx, py, lit(face, bx - mx, py - my, reach),
							cx, qy, lit(face, cx - mx, qy - my, reach), dx, qy, lit(face, dx - mx, qy - my, reach));
				}
				py = qy;
				inset = next;
			}
		}
		// the rim: walked in short pieces, clockwise from the top-left corner
		float t = 1f;
		float[][] corners = {{x + r, y + r, (float) Math.PI}, {x + w - r, y + r, (float) Math.PI * 1.5f},
				{x + w - r, y + h - r, 0f}, {x + r, y + h - r, (float) Math.PI * 0.5f}};
		float inner = Math.max(0f, r - t);
		float lx = 0, ly = 0, lix = 0, liy = 0;
		boolean started = false;
		for (int side = 0; side <= 4; side++) {
			float[] k = corners[side % 4];
			for (int i = 0; i <= (side == 4 ? 0 : 6); i++) {
				double angle = k[2] + Math.PI / 2 * i / 6;
				float cos = (float) Math.cos(angle);
				float sin = (float) Math.sin(angle);
				float ox = k[0] + cos * r;
				float oy = k[1] + sin * r;
				float ix = k[0] + cos * inner;
				float iy = k[1] + sin * inner;
				if (started) {
					int parts = Math.max(1, (int) Math.ceil(Math.hypot(ox - lx, oy - ly) / 6f));
					for (int p = 0; p < parts; p++) {
						float u = p / (float) parts;
						float v = (p + 1) / (float) parts;
						float ax = lx + (ox - lx) * u, ay = ly + (oy - ly) * u;
						float bx = lx + (ox - lx) * v, by = ly + (oy - ly) * v;
						float cx = lix + (ix - lix) * v, cy = liy + (iy - liy) * v;
						float dx = lix + (ix - lix) * u, dy = liy + (iy - liy) * u;
						int ca = lit(rim, ax - mx, ay - my, reach);
						int cb = lit(rim, bx - mx, by - my, reach);
						quad(ax, ay, ca, bx, by, cb, cx, cy, cb, dx, dy, ca);
					}
				}
				lx = ox;
				ly = oy;
				lix = ix;
				liy = iy;
				started = true;
			}
		}
		submit(context);
	}

	private static int lit(int color, float dx, float dy, float reach) {
		return scaleAlpha(color, falloff((float) Math.sqrt(dx * dx + dy * dy) / reach));
	}

	/** Smooth falloff, 1 at the centre to 0 at {@code u} = 1. */
	private static float falloff(float u) {
		if (u >= 1f) {
			return 0f;
		}
		float v = 1f - u * u;
		return v * v;
	}

	/** How far a ray from (px, py) - inside the shape - runs before it leaves the rounded rectangle. */
	private static float edgeDistance(float x, float y, float w, float h, float r, float px, float py, float dx, float dy) {
		float tx = dx > 1e-6f ? (x + w - px) / dx : dx < -1e-6f ? (x - px) / dx : Float.MAX_VALUE;
		float ty = dy > 1e-6f ? (y + h - py) / dy : dy < -1e-6f ? (y - py) / dy : Float.MAX_VALUE;
		float t = Math.min(tx, ty);
		if (r <= 0) {
			return t;
		}
		float hx = px + dx * t;
		float hy = py + dy * t;
		float ccx;
		float ccy;
		if (hx < x + r) {
			ccx = x + r;
		} else if (hx > x + w - r) {
			ccx = x + w - r;
		} else {
			return t;
		}
		if (hy < y + r) {
			ccy = y + r;
		} else if (hy > y + h - r) {
			ccy = y + h - r;
		} else {
			return t;
		}
		// leaves through a rounded corner: where the ray exits that corner's circle
		float ox = px - ccx;
		float oy = py - ccy;
		float b = ox * dx + oy * dy;
		float c = ox * ox + oy * oy - r * r;
		float disc = b * b - c;
		if (disc < 0) {
			return t;
		}
		return Math.max(0, Math.min(t, -b + (float) Math.sqrt(disc)));
	}

	/** Fills an anti-aliased circle. */
	public static void fillCircle(DrawContext context, int centerX, int centerY, int radius, int color) {
		fillCircle(context, (float) centerX, centerY, radius, color);
	}

	public static void fillCircle(DrawContext context, float centerX, float centerY, float radius, int color) {
		fillRounded(context, centerX - radius, centerY - radius, radius * 2, radius * 2, radius, color);
	}

	/**
	 * Draws nothing: the owner wants no soft shadows around any panel, popup or pill. Kept so the call sites stay
	 * readable and one place decides.
	 */
	public static void shadow(DrawContext context, int x, int y, int width, int height, int radius, int spread,
			int offsetY, int color) {
	}

	/**
	 * An anti-aliased ring arc: {@code sweep} degrees starting at {@code startDegrees} (0 = 12
	 * o'clock, clockwise), drawn {@code thickness} units wide centered on {@code radius}. Used for
	 * circular progress (cooldowns). A full 360 sweep draws a closed ring.
	 */
	public static void strokeArc(DrawContext context, float cx, float cy, float radius, float thickness,
			float startDegrees, float sweep, int color) {
		if (sweep <= 0f || radius <= 0f) {
			return;
		}
		sweep = Math.min(360f, sweep);
		float half = pixel() / 2f;
		float inner = Math.max(0f, radius - thickness / 2f);
		float outer = radius + thickness / 2f;
		int segments = Math.max(6, (int) Math.ceil(sweep / 360f * Math.max(24, radius * 4)));
		int clear = transparent(color);
		begin();
		double a0 = Math.toRadians(startDegrees - 90);
		double step = Math.toRadians(sweep) / segments;
		for (int i = 0; i < segments; i++) {
			double a = a0 + step * i;
			double b = a + step;
			float ca = (float) Math.cos(a);
			float sa = (float) Math.sin(a);
			float cb = (float) Math.cos(b);
			float sb = (float) Math.sin(b);
			float ic = inner + half;
			float oc = Math.max(ic, outer - half);
			quad(cx + ca * ic, cy + sa * ic, color, cx + cb * ic, cy + sb * ic, color,
					cx + cb * oc, cy + sb * oc, color, cx + ca * oc, cy + sa * oc, color);
			quad(cx + ca * oc, cy + sa * oc, color, cx + cb * oc, cy + sb * oc, color,
					cx + cb * (outer + half), cy + sb * (outer + half), clear, cx + ca * (outer + half), cy + sa * (outer + half), clear);
			if (inner > 0f) {
				float ii = Math.max(0f, inner - half);
				quad(cx + ca * ii, cy + sa * ii, clear, cx + cb * ii, cy + sb * ii, clear,
						cx + cb * ic, cy + sb * ic, color, cx + ca * ic, cy + sa * ic, color);
			}
		}
		submit(context);
	}

	/** A filled quadrilateral (any winding) - used for the little 3D-looking emote figures. */
	public static void fillQuad(DrawContext context, float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int color) {
		begin();
		quad(ax, ay, color, bx, by, color, cx, cy, color, dx, dy, color);
		submit(context);
	}

	/** A filled pie slice (clock-sweep): {@code sweep} degrees from {@code startDegrees}, 0 = 12 o'clock, clockwise. */
	public static void fillPie(DrawContext context, float cx, float cy, float radius, float startDegrees, float sweep, int color) {
		if (sweep <= 0f || radius <= 0f) {
			return;
		}
		sweep = Math.min(360f, sweep);
		float half = pixel() / 2f;
		int segments = Math.max(6, (int) Math.ceil(sweep / 360f * Math.max(24, radius * 4)));
		int clear = transparent(color);
		begin();
		double a0 = Math.toRadians(startDegrees - 90);
		double step = Math.toRadians(sweep) / segments;
		float core = Math.max(0f, radius - half);
		for (int i = 0; i < segments; i++) {
			double a = a0 + step * i;
			double b = a + step;
			float ca = (float) Math.cos(a);
			float sa = (float) Math.sin(a);
			float cb = (float) Math.cos(b);
			float sb = (float) Math.sin(b);
			quad(cx, cy, color, cx + ca * core, cy + sa * core, color, cx + cb * core, cy + sb * core, color, cx, cy, color);
			quad(cx + ca * core, cy + sa * core, color, cx + cb * core, cy + sb * core, color,
					cx + cb * (radius + half), cy + sb * (radius + half), clear, cx + ca * (radius + half), cy + sa * (radius + half), clear);
		}
		submit(context);
	}

	/** An anti-aliased line segment with round-ish ends - used for the close X, checkmarks and chevrons. */
	public static void line(DrawContext context, float x1, float y1, float x2, float y2, float thickness, int color) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float length = (float) Math.sqrt(dx * dx + dy * dy);
		if (length <= 0f) {
			return;
		}
		float half = pixel() / 2f;
		float ux = dx / length;
		float uy = dy / length;
		// Extend the ends by half the thickness so joined segments (chevrons, checks) meet cleanly.
		float ext = thickness / 2f;
		float sx = x1 - ux * ext;
		float sy = y1 - uy * ext;
		float ex = x2 + ux * ext;
		float ey = y2 + uy * ext;
		float nx = -uy;
		float ny = ux;
		float core = Math.max(0f, thickness / 2f - half);
		float outer = thickness / 2f + half;
		int clear = transparent(color);
		begin();
		quad(sx + nx * core, sy + ny * core, color, ex + nx * core, ey + ny * core, color,
				ex - nx * core, ey - ny * core, color, sx - nx * core, sy - ny * core, color);
		quad(sx + nx * core, sy + ny * core, color, ex + nx * core, ey + ny * core, color,
				ex + nx * outer, ey + ny * outer, clear, sx + nx * outer, sy + ny * outer, clear);
		quad(sx - nx * core, sy - ny * core, color, ex - nx * core, ey - ny * core, color,
				ex - nx * outer, ey - ny * outer, clear, sx - nx * outer, sy - ny * outer, clear);
		submit(context);
	}

	/** A small "X" glyph centered on (cx, cy). */
	public static void cross(DrawContext context, float cx, float cy, float size, float thickness, int color) {
		float h = size / 2f;
		line(context, cx - h, cy - h, cx + h, cy + h, thickness, color);
		line(context, cx - h, cy + h, cx + h, cy - h, thickness, color);
	}

	/** A chevron pointing right ({@code direction} 0), down (1), left (2) or up (3). */
	public static void chevron(DrawContext context, float cx, float cy, float size, float thickness, int direction, int color) {
		float h = size / 2f;
		float q = size / 4f;
		switch (direction & 3) {
			case 0 -> {
				line(context, cx - q, cy - h, cx + q, cy, thickness, color);
				line(context, cx + q, cy, cx - q, cy + h, thickness, color);
			}
			case 1 -> {
				line(context, cx - h, cy - q, cx, cy + q, thickness, color);
				line(context, cx, cy + q, cx + h, cy - q, thickness, color);
			}
			case 2 -> {
				line(context, cx + q, cy - h, cx - q, cy, thickness, color);
				line(context, cx - q, cy, cx + q, cy + h, thickness, color);
			}
			default -> {
				line(context, cx - h, cy + q, cx, cy - q, thickness, color);
				line(context, cx, cy - q, cx + h, cy + q, thickness, color);
			}
		}
	}

	/** A small magnifying-glass glyph (search fields). */
	public static void searchGlyph(DrawContext context, float cx, float cy, float size, int color) {
		float r = size * 0.32f;
		float ox = cx - size * 0.1f;
		float oy = cy - size * 0.1f;
		strokeRounded(context, ox - r, oy - r, r * 2, r * 2, r, Math.max(1f, size * 0.12f), color);
		float d = r * 0.72f;
		line(context, ox + d, oy + d, cx + size * 0.42f, cy + size * 0.42f, Math.max(1f, size * 0.13f), color);
	}

	/** A plain gradient rectangle (no rounding), e.g. for fades at the edge of a scroll list. */
	public static void fillGradient(DrawContext context, int x, int y, int width, int height, int top, int bottom) {
		begin();
		quad(x, y, top, x, y + height, bottom, x + width, y + height, bottom, x + width, y, top);
		submit(context);
	}
}
