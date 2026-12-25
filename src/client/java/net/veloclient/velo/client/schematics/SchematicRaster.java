package net.veloclient.velo.client.schematics;

import java.util.Arrays;

/**
 * Draws {@link SchematicVoxels} into an ARGB array: orthographic, turned by yaw and pitch, flat-lit faces with a soft
 * block edge, depth buffered, see-through blocks blended on top. Software only, so any thread can do it.
 */
public final class SchematicRaster {

	public static final float HOME_YAW = -38f;
	public static final float HOME_PITCH = 30f;

	/** Face normals: top, bottom, +x, -x, +z, -z - with their light and two edge vectors from a corner. */
	private static final int[][] NORMAL = {{0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
	private static final float[] SHADE = {1.12f, 0.5f, 0.68f, 0.62f, 0.86f, 0.74f};
	private static final int[][] CORNER = {{0, 1, 0}, {0, 0, 0}, {1, 0, 0}, {0, 0, 0}, {0, 0, 1}, {0, 0, 0}};
	private static final int[][] EDGE_A = {{1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 1, 0}, {1, 0, 0}, {1, 0, 0}};
	private static final int[][] EDGE_B = {{0, 0, 1}, {0, 0, 1}, {0, 0, 1}, {0, 0, 1}, {0, 1, 0}, {0, 1, 0}};

	private SchematicRaster() {
	}

	/**
	 * @param fit  true fits the box as seen from this angle (thumbnails); false fits the bounding sphere, so the build
	 *             keeps its size while it is turned
	 * @param zoom 1 = fitted
	 * @param ss   samples per pixel a side (2 = smooth edges)
	 */
	public static int[] render(SchematicVoxels v, int width, int height, float yaw, float pitch, float zoom, boolean fit, int ss) {
		int w = width * ss;
		int h = height * ss;
		double cy = Math.cos(Math.toRadians(yaw));
		double sn = Math.sin(Math.toRadians(yaw));
		double cp = Math.cos(Math.toRadians(pitch));
		double sp = Math.sin(Math.toRadians(pitch));
		// rows of the view matrix: screen right, screen up, towards the viewer
		double[] right = {cy, 0, -sn};
		double[] up = {-sn * sp, cp, -cy * sp};
		double[] near = {sn * cp, sp, cy * cp};

		double spanX;
		double spanY;
		if (fit) {
			spanX = Math.abs(right[0]) * v.sx + Math.abs(right[2]) * v.sz;
			spanY = Math.abs(up[0]) * v.sx + Math.abs(up[1]) * v.sy + Math.abs(up[2]) * v.sz;
		} else {
			spanX = spanY = Math.sqrt((double) v.sx * v.sx + (double) v.sy * v.sy + (double) v.sz * v.sz);
		}
		double s = Math.min(w * 0.9 / spanX, h * 0.9 / spanY) * zoom;
		double ox = w / 2.0;
		double oy = h / 2.0;

		int[] out = new int[w * h];
		float[] depth = new float[w * h];
		Arrays.fill(depth, -Float.MAX_VALUE);
		boolean edges = s >= 5 * ss;
		for (int pass = 0; pass < 2; pass++) {
			for (int face = 0; face < 6; face++) {
				int[] n = NORMAL[face];
				if (near[0] * n[0] + near[1] * n[1] + near[2] * n[2] <= 1e-6) {
					continue;
				}
				double ax = dot(right, EDGE_A[face]) * s;
				double ay = -dot(up, EDGE_A[face]) * s;
				double bx = dot(right, EDGE_B[face]) * s;
				double by = -dot(up, EDGE_B[face]) * s;
				double det = ax * by - ay * bx;
				if (Math.abs(det) < 1e-6) {
					continue;
				}
				float da = (float) dot(near, EDGE_A[face]);
				float db = (float) dot(near, EDGE_B[face]);
				int[] c = CORNER[face];
				for (int y = 0; y < v.sy; y++) {
					for (int z = 0; z < v.sz; z++) {
						for (int x = 0; x < v.sx; x++) {
							int color = v.cells[(y * v.sz + z) * v.sx + x];
							if (color == 0 || (color >>> 24 == 255) != (pass == 0)) {
								continue;
							}
							int next = at(v, x + n[0], y + n[1], z + n[2]);
							if (next != 0 && (next >>> 24 == 255 || next == color)) {
								continue;
							}
							double px = x + c[0] - v.sx / 2.0;
							double py = y + c[1] - v.sy / 2.0;
							double pz = z + c[2] - v.sz / 2.0;
							double x0 = ox + (right[0] * px + right[2] * pz) * s;
							double y0 = oy - (up[0] * px + up[1] * py + up[2] * pz) * s;
							float d0 = (float) (near[0] * px + near[1] * py + near[2] * pz);
							quad(out, depth, w, h, x0, y0, ax, ay, bx, by, det, d0, da, db, shade(color, SHADE[face]), pass == 0, edges ? ss : 0);
						}
					}
				}
			}
		}
		return ss == 1 ? out : shrink(out, width, height, ss);
	}

	private static double dot(double[] a, int[] b) {
		return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
	}

	private static int at(SchematicVoxels v, int x, int y, int z) {
		if (x < 0 || y < 0 || z < 0 || x >= v.sx || y >= v.sy || z >= v.sz) {
			return 0;
		}
		return v.cells[(y * v.sz + z) * v.sx + x];
	}

	private static int shade(int color, float light) {
		int r = Math.min(255, (int) ((color >> 16 & 255) * light));
		int g = Math.min(255, (int) ((color >> 8 & 255) * light));
		int b = Math.min(255, (int) ((color & 255) * light));
		return color & 0xFF000000 | r << 16 | g << 8 | b;
	}

	/** The parallelogram x0 + u*a + v*b for u, v in 0..1. */
	private static void quad(int[] out, float[] depth, int w, int h, double x0, double y0, double ax, double ay, double bx, double by,
			double det, float d0, float da, float db, int color, boolean opaque, int edge) {
		int left = (int) Math.max(0, Math.floor(x0 + Math.min(0, ax) + Math.min(0, bx)));
		int rightEnd = (int) Math.min(w, Math.ceil(x0 + Math.max(0, ax) + Math.max(0, bx)));
		int top = (int) Math.max(0, Math.floor(y0 + Math.min(0, ay) + Math.min(0, by)));
		int bottom = (int) Math.min(h, Math.ceil(y0 + Math.max(0, ay) + Math.max(0, by)));
		double slack = opaque ? 0.002 : 0;
		// how much of u / v one edge line covers
		double eu = edge * Math.hypot(bx, by) / Math.abs(det);
		double ev = edge * Math.hypot(ax, ay) / Math.abs(det);
		int dark = edge > 0 ? shade(color, 0.84f) : color;
		for (int row = top; row < bottom; row++) {
			double dy = row + 0.5 - y0;
			for (int col = left; col < rightEnd; col++) {
				double dx = col + 0.5 - x0;
				double u = (dx * by - dy * bx) / det;
				double t = (ax * dy - ay * dx) / det;
				if (u < -slack || t < -slack || u > 1 + slack || t > 1 + slack) {
					continue;
				}
				int i = row * w + col;
				float d = (float) (d0 + u * da + t * db);
				if (d <= depth[i]) {
					continue;
				}
				int paint = edge > 0 && (u < eu || t < ev) ? dark : color;
				if (opaque) {
					depth[i] = d;
					out[i] = paint;
				} else {
					out[i] = over(paint, out[i]);
				}
			}
		}
	}

	private static int over(int src, int dst) {
		float a = (src >>> 24) / 255f;
		float below = (dst >>> 24) / 255f * (1 - a);
		float total = a + below;
		if (total <= 0) {
			return 0;
		}
		int r = (int) (((src >> 16 & 255) * a + (dst >> 16 & 255) * below) / total);
		int g = (int) (((src >> 8 & 255) * a + (dst >> 8 & 255) * below) / total);
		int b = (int) (((src & 255) * a + (dst & 255) * below) / total);
		return (int) (total * 255) << 24 | r << 16 | g << 8 | b;
	}

	/** Averages ss*ss samples per pixel (colours weighted by coverage, so edges don't darken). */
	private static int[] shrink(int[] in, int width, int height, int ss) {
		int[] out = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int a = 0;
				int r = 0;
				int g = 0;
				int b = 0;
				for (int j = 0; j < ss; j++) {
					for (int i = 0; i < ss; i++) {
						int p = in[(y * ss + j) * width * ss + x * ss + i];
						int pa = p >>> 24;
						a += pa;
						r += (p >> 16 & 255) * pa;
						g += (p >> 8 & 255) * pa;
						b += (p & 255) * pa;
					}
				}
				if (a > 0) {
					out[y * width + x] = a / (ss * ss) << 24 | r / a << 16 | g / a << 8 | b / a;
				}
			}
		}
		return out;
	}
}
