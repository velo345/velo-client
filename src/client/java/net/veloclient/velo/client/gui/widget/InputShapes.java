package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.util.ClientCompat;

/**
 * Smooth filled and outlined outlines of any shape that is visible from its own middle (a mouse body, an L-shaped
 * Enter key), for the Controls screen's device drawing. Like {@link VeloDraw}, the edge is a one screen pixel fringe,
 * so curves stay clean at every GUI scale. A shape is a flat array of x, y pairs going round it. Render thread only.
 */
public final class InputShapes {

	private static float[] xy = new float[4096];
	private static int[] colors = new int[2048];
	private static int quads;
	private static float minX;
	private static float minY;
	private static float maxX;
	private static float maxY;

	private InputShapes() {
	}

	/** Fills the outline, shading from {@code top} at its highest point to {@code bottom} at its lowest. */
	public static void fill(DrawContext context, float[] p, int top, int bottom) {
		int n = p.length / 2;
		if (n < 3) {
			return;
		}
		float half = 0.5f / Math.max(1, ClientCompat.guiScale());
		float lowY = p[1];
		float highY = p[1];
		float cx = 0;
		float cy = 0;
		float area = 0;
		float weight = 0;
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			lowY = Math.min(lowY, p[i * 2 + 1]);
			highY = Math.max(highY, p[i * 2 + 1]);
			float cross = p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1];
			area += cross;
			cx += (p[i * 2] + p[j * 2]) * cross;
			cy += (p[i * 2 + 1] + p[j * 2 + 1]) * cross;
			weight += cross;
		}
		if (Math.abs(weight) < 0.001f) {
			return;
		}
		cx /= 3 * weight;
		cy /= 3 * weight;
		float[] in = offset(p, area, -half);
		float[] out = offset(p, area, half);
		begin();
		int centre = shade(cy, lowY, highY, top, bottom);
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			int ci = shade(p[i * 2 + 1], lowY, highY, top, bottom);
			int cj = shade(p[j * 2 + 1], lowY, highY, top, bottom);
			quad(cx, cy, centre, in[i * 2], in[i * 2 + 1], ci, in[j * 2], in[j * 2 + 1], cj, in[j * 2], in[j * 2 + 1], cj);
			quad(in[i * 2], in[i * 2 + 1], ci, out[i * 2], out[i * 2 + 1], ci & 0xFFFFFF,
					out[j * 2], out[j * 2 + 1], cj & 0xFFFFFF, in[j * 2], in[j * 2 + 1], cj);
		}
		submit(context);
	}

	/** An outline {@code thickness} wide, lying just inside the shape. */
	public static void stroke(DrawContext context, float[] p, float thickness, int color) {
		int n = p.length / 2;
		if (n < 3) {
			return;
		}
		float pixel = 1f / Math.max(1, ClientCompat.guiScale());
		float area = 0;
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			area += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1];
		}
		float[] outer = offset(p, area, pixel / 2);
		float[] a = offset(p, area, -pixel / 2);
		float[] b = offset(p, area, -Math.max(pixel / 2, thickness - pixel / 2));
		float[] inner = offset(p, area, -thickness - pixel / 2);
		begin();
		int clear = color & 0xFFFFFF;
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			band(outer, clear, a, color, i, j);
			band(a, color, b, color, i, j);
			band(b, color, inner, clear, i, j);
		}
		submit(context);
	}

	private static void band(float[] a, int ca, float[] b, int cb, int i, int j) {
		quad(a[i * 2], a[i * 2 + 1], ca, b[i * 2], b[i * 2 + 1], cb, b[j * 2], b[j * 2 + 1], cb, a[j * 2], a[j * 2 + 1], ca);
	}

	/** The outline with its corners rounded by {@code radius}. */
	public static float[] rounded(float radius, float... corners) {
		int n = corners.length / 2;
		int steps = 5;
		float[] out = new float[n * (steps + 1) * 2];
		int k = 0;
		for (int i = 0; i < n; i++) {
			int before = (i + n - 1) % n;
			int after = (i + 1) % n;
			float x = corners[i * 2];
			float y = corners[i * 2 + 1];
			float ax = corners[before * 2] - x;
			float ay = corners[before * 2 + 1] - y;
			float bx = corners[after * 2] - x;
			float by = corners[after * 2 + 1] - y;
			float al = (float) Math.hypot(ax, ay);
			float bl = (float) Math.hypot(bx, by);
			float ra = Math.min(radius, al / 2) / al;
			float rb = Math.min(radius, bl / 2) / bl;
			for (int s = 0; s <= steps; s++) {
				float t = s / (float) steps;
				float u = 1 - t;
				out[k++] = x + ax * ra * u * u + bx * rb * t * t;
				out[k++] = y + ay * ra * u * u + by * rb * t * t;
			}
		}
		return out;
	}

	/** Every point moved {@code by} along its outward normal (negative = inward). */
	private static float[] offset(float[] p, float area, float by) {
		int n = p.length / 2;
		float[] out = new float[p.length];
		float turn = area >= 0 ? 1 : -1;
		for (int i = 0; i < n; i++) {
			int before = (i + n - 1) % n;
			int after = (i + 1) % n;
			float ax = p[i * 2] - p[before * 2];
			float ay = p[i * 2 + 1] - p[before * 2 + 1];
			float bx = p[after * 2] - p[i * 2];
			float by2 = p[after * 2 + 1] - p[i * 2 + 1];
			float al = (float) Math.max(1e-4, Math.hypot(ax, ay));
			float bl = (float) Math.max(1e-4, Math.hypot(bx, by2));
			float nx = turn * (ay / al + by2 / bl);
			float ny = -turn * (ax / al + bx / bl);
			float length = nx * nx + ny * ny;
			// miter: 2 / |n1 + n2|^2 gives unit distance from both edges, capped for sharp turns
			float scale = length < 1e-4f ? 0 : Math.min(2f / length, 1.6f / (float) Math.sqrt(length));
			out[i * 2] = p[i * 2] + nx * scale * by;
			out[i * 2 + 1] = p[i * 2 + 1] + ny * scale * by;
		}
		return out;
	}

	private static int shade(float y, float low, float high, int top, int bottom) {
		return top == bottom || high - low < 0.001f ? top : VeloAnim.lerpArgb(top, bottom, (y - low) / (high - low));
	}

	private static void begin() {
		quads = 0;
		minX = minY = Float.MAX_VALUE;
		maxX = maxY = -Float.MAX_VALUE;
	}

	private static void vertex(int index, float x, float y, int color) {
		xy[index * 2] = x;
		xy[index * 2 + 1] = y;
		colors[index] = color;
		minX = Math.min(minX, x);
		maxX = Math.max(maxX, x);
		minY = Math.min(minY, y);
		maxY = Math.max(maxY, y);
	}

	private static void quad(float ax, float ay, int ca, float bx, float by, int cb, float cx, float cy, int cc, float dx, float dy, int cd) {
		int base = quads * 4;
		if ((base + 4) * 2 > xy.length) {
			xy = java.util.Arrays.copyOf(xy, xy.length * 2);
			colors = java.util.Arrays.copyOf(colors, colors.length * 2);
		}
		// same winding rule as VeloDraw: the GUI pipeline culls quads wound the other way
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
		quads++;
	}

	private static void submit(DrawContext context) {
		if (quads > 0) {
			VeloShapeElement.submit(context, xy, colors, quads, (int) Math.floor(minX), (int) Math.floor(minY),
					(int) Math.ceil(maxX), (int) Math.ceil(maxY));
		}
	}
}
