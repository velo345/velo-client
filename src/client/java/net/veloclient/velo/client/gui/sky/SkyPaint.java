package net.veloclient.velo.client.gui.sky;

/**
 * The Skybox Maker's tools on a {@link SkyDoc}: soft brush, eraser, smudge and blur strokes, bucket fill, linear and
 * radial gradients, similar-colour regions, polygon masks, placing a picture, and the seam / pole helpers. Everything can
 * wrap around the left and right edge - the panorama is a closed ring there. Plain Java.
 */
public final class SkyPaint {

	private SkyPaint() {
	}

	public enum Kind { BRUSH, ERASER, SMUDGE, BLUR }

	/** How strongly a round brush covers a point at {@code d} (0 centre .. 1 rim) for a hardness of 0..1. */
	public static float falloff(float d, float hardness) {
		if (d >= 1f) {
			return 0f;
		}
		if (d <= hardness) {
			return 1f;
		}
		float t = (d - hardness) / (1f - hardness);
		return 1f - t * t * (3f - 2f * t);
	}

	/** One stroke of a round brush: {@link #start}, {@link #lineTo} while the mouse moves, then the doc's commit. */
	public static final class Stroke {
		private final SkyDoc doc;
		private final SkyDoc.Layer layer;
		private final Kind kind;
		private final float radius;
		private final float hardness;
		private final float opacity;
		private final float flow;
		private final int color;
		private final boolean wrap;
		private double lastX;
		private double lastY;
		private double carry;
		// smudge: the paint the brush drags along (premultiplied a, r, g, b per pixel of its square)
		private float[] accum;
		private int accumSize;

		/**
		 * @param opacity the most one stroke covers (brush, eraser) or the strength (smudge, blur), 0..1
		 * @param flow how fast a brush builds up to that within one stroke, 0..1
		 */
		public Stroke(SkyDoc doc, Kind kind, float radius, float hardness, float opacity, float flow, int color, boolean wrap) {
			this.doc = doc;
			this.layer = doc.layer();
			this.kind = kind;
			this.radius = Math.max(0.5f, radius);
			this.hardness = Math.max(0f, Math.min(0.99f, hardness));
			this.opacity = opacity;
			this.flow = flow;
			this.color = color;
			this.wrap = wrap;
		}

		public void start(double x, double y) {
			lastX = x;
			lastY = y;
			carry = 0;
			if (kind == Kind.SMUDGE) {
				pickUp(x, y);
			}
			dab(x, y);
		}

		public void lineTo(double x, double y) {
			double dx = x - lastX;
			double dy = y - lastY;
			double length = Math.sqrt(dx * dx + dy * dy);
			if (length <= 0) {
				return;
			}
			double spacing = switch (kind) {
				case SMUDGE -> Math.max(1.0, radius * 0.1);
				case BLUR -> Math.max(1.0, radius * 0.3);
				default -> Math.max(0.5, radius * (0.08 + 0.12 * hardness));
			};
			double at = spacing - carry;
			while (at <= length) {
				double t = at / length;
				dab(lastX + dx * t, lastY + dy * t);
				at += spacing;
			}
			carry = length - (at - spacing);
			lastX = x;
			lastY = y;
		}

		private void dab(double cx, double cy) {
			int r = (int) Math.ceil(radius) + 1;
			int x0 = (int) Math.floor(cx) - r;
			int x1 = (int) Math.floor(cx) + r;
			int y0 = Math.max(0, (int) Math.floor(cy) - r);
			int y1 = Math.min(doc.height - 1, (int) Math.floor(cy) + r);
			if (y1 < y0) {
				return;
			}
			if (!wrap) {
				x0 = Math.max(0, x0);
				x1 = Math.min(doc.width - 1, x1);
				if (x1 < x0) {
					return;
				}
			}
			doc.touch(x0, y0, x1, y1);
			switch (kind) {
				case BRUSH, ERASER -> paintDab(cx, cy, x0, y0, x1, y1);
				case SMUDGE -> smudgeDab(cx, cy);
				case BLUR -> blurDab(cx, cy, x0, y0, x1, y1);
			}
			doc.changedWrapped(x0, y0, x1, y1);
		}

		private void paintDab(double cx, double cy, int x0, int y0, int x1, int y1) {
			int w = doc.width;
			int[] px = layer.px;
			byte[] cover = doc.coverage();
			float inv = 1f / radius;
			int ca = color >>> 24;
			for (int y = y0; y <= y1; y++) {
				float dy = (float) (y + 0.5 - cy);
				for (int xr = x0; xr <= x1; xr++) {
					float dx = (float) (xr + 0.5 - cx);
					float dist = (float) Math.sqrt(dx * dx + dy * dy);
					// a one-pixel soft rim so hard brushes aren't jagged
					float f = falloff(dist * inv, hardness) * Math.min(1f, radius - dist + 0.5f);
					if (f <= 0f) {
						continue;
					}
					int x = xr < 0 || xr >= w ? Math.floorMod(xr, w) : xr;
					int i = y * w + x;
					if (!doc.selected(i)) {
						continue;
					}
					int old = cover[i] & 0xFF;
					// builds up within the stroke, but never beyond what the brush's shape allows at this spot
					int limit = Math.round(f * 255f);
					if (limit <= old) {
						continue;
					}
					int now = flow >= 0.999f ? limit : old + Math.max(1, Math.round((limit - old) * flow));
					cover[i] = (byte) now;
					int before = doc.before(x, y);
					int a = Math.round(now * opacity);
					if (kind == Kind.BRUSH) {
						px[i] = SkyDoc.over(before, color, a * ca / 255);
					} else {
						int ba = (before >>> 24) * (255 - a) / 255;
						px[i] = ba << 24 | (before & 0xFFFFFF);
					}
				}
			}
		}

		private void pickUp(double cx, double cy) {
			int r = (int) Math.ceil(radius) + 1;
			accumSize = r * 2 + 1;
			accum = new float[accumSize * accumSize * 4];
			int bx = (int) Math.floor(cx) - r;
			int by = (int) Math.floor(cy) - r;
			for (int j = 0; j < accumSize; j++) {
				for (int k = 0; k < accumSize; k++) {
					int c = sample(layer.px, bx + k, by + j);
					float a = (c >>> 24) / 255f;
					int o = (j * accumSize + k) * 4;
					accum[o] = a;
					accum[o + 1] = ((c >> 16) & 0xFF) * a;
					accum[o + 2] = ((c >> 8) & 0xFF) * a;
					accum[o + 3] = (c & 0xFF) * a;
				}
			}
		}

		private int sample(int[] px, int x, int y) {
			int w = doc.width;
			y = y < 0 ? 0 : Math.min(y, doc.height - 1);
			x = wrap ? Math.floorMod(x, w) : x < 0 ? 0 : Math.min(x, w - 1);
			return px[y * w + x];
		}

		private void smudgeDab(double cx, double cy) {
			int w = doc.width;
			int h = doc.height;
			int[] px = layer.px;
			int r = (accumSize - 1) / 2;
			int bx = (int) Math.floor(cx) - r;
			int by = (int) Math.floor(cy) - r;
			float inv = 1f / radius;
			float rate = Math.max(0f, Math.min(0.98f, opacity));
			for (int j = 0; j < accumSize; j++) {
				int y = by + j;
				if (y < 0 || y >= h) {
					continue;
				}
				float dy = (float) (y + 0.5 - cy);
				for (int k = 0; k < accumSize; k++) {
					int xr = bx + k;
					int x = xr;
					if (xr < 0 || xr >= w) {
						if (!wrap) {
							continue;
						}
						x = Math.floorMod(xr, w);
					}
					float dx = (float) (xr + 0.5 - cx);
					float f = falloff((float) Math.sqrt(dx * dx + dy * dy) * inv, hardness);
					int i = y * w + x;
					int c = px[i];
					float a = (c >>> 24) / 255f;
					float cr = ((c >> 16) & 0xFF) * a;
					float cg = ((c >> 8) & 0xFF) * a;
					float cb = (c & 0xFF) * a;
					int o = (j * accumSize + k) * 4;
					if (f > 0f && doc.selected(i)) {
						float na = a + (accum[o] - a) * f;
						float nr = cr + (accum[o + 1] - cr) * f;
						float ng = cg + (accum[o + 2] - cg) * f;
						float nb = cb + (accum[o + 3] - cb) * f;
						px[i] = pack(na, nr, ng, nb);
					}
					// the brush keeps some of what it carried and takes up some of what it passed over
					accum[o] = accum[o] * rate + a * (1 - rate);
					accum[o + 1] = accum[o + 1] * rate + cr * (1 - rate);
					accum[o + 2] = accum[o + 2] * rate + cg * (1 - rate);
					accum[o + 3] = accum[o + 3] * rate + cb * (1 - rate);
				}
			}
		}

		private void blurDab(double cx, double cy, int x0, int y0, int x1, int y1) {
			int w = doc.width;
			int[] px = layer.px;
			int k = Math.max(1, Math.min(16, Math.round(radius * 0.18f)));
			int bw = x1 - x0 + 1 + 2 * k;
			int bh = y1 - y0 + 1 + 2 * k;
			float[] src = new float[bw * bh * 4];
			for (int j = 0; j < bh; j++) {
				for (int i = 0; i < bw; i++) {
					int c = sample(px, x0 - k + i, y0 - k + j);
					float a = (c >>> 24) / 255f;
					int o = (j * bw + i) * 4;
					src[o] = a;
					src[o + 1] = ((c >> 16) & 0xFF) * a;
					src[o + 2] = ((c >> 8) & 0xFF) * a;
					src[o + 3] = (c & 0xFF) * a;
				}
			}
			float[] tmp = new float[src.length];
			boxBlur(src, tmp, bw, bh, k, true);
			boxBlur(tmp, src, bw, bh, k, false);
			float inv = 1f / radius;
			float strength = Math.max(0f, Math.min(1f, opacity));
			for (int y = y0; y <= y1; y++) {
				float dy = (float) (y + 0.5 - cy);
				for (int xr = x0; xr <= x1; xr++) {
					float dx = (float) (xr + 0.5 - cx);
					float f = falloff((float) Math.sqrt(dx * dx + dy * dy) * inv, hardness) * strength;
					if (f <= 0f) {
						continue;
					}
					int x = xr < 0 || xr >= w ? Math.floorMod(xr, w) : xr;
					int i = y * w + x;
					if (!doc.selected(i)) {
						continue;
					}
					int c = px[i];
					float a = (c >>> 24) / 255f;
					int o = ((y - y0 + k) * bw + (xr - x0 + k)) * 4;
					float na = a + (src[o] - a) * f;
					float nr = ((c >> 16) & 0xFF) * a;
					float ng = ((c >> 8) & 0xFF) * a;
					float nb = (c & 0xFF) * a;
					px[i] = pack(na, nr + (src[o + 1] - nr) * f, ng + (src[o + 2] - ng) * f, nb + (src[o + 3] - nb) * f);
				}
			}
		}
	}

	/** Premultiplied a (0..1), r, g, b (0..255 * a) back to straight ARGB. */
	static int pack(float a, float r, float g, float b) {
		if (a <= 0.002f) {
			return 0;
		}
		int ia = Math.min(255, Math.round(a * 255f));
		int ir = Math.max(0, Math.min(255, Math.round(r / a)));
		int ig = Math.max(0, Math.min(255, Math.round(g / a)));
		int ib = Math.max(0, Math.min(255, Math.round(b / a)));
		return ia << 24 | ir << 16 | ig << 8 | ib;
	}

	/** A box blur of radius {@code k} along one axis over 4 floats per pixel. */
	private static void boxBlur(float[] src, float[] dst, int w, int h, int k, boolean horizontal) {
		int lines = horizontal ? h : w;
		int length = horizontal ? w : h;
		int step = horizontal ? 4 : w * 4;
		float norm = 1f / (2 * k + 1);
		for (int line = 0; line < lines; line++) {
			int base = horizontal ? line * w * 4 : line * 4;
			for (int ch = 0; ch < 4; ch++) {
				float sum = 0;
				for (int i = -k; i <= k; i++) {
					sum += src[base + Math.max(0, Math.min(length - 1, i)) * step + ch];
				}
				for (int i = 0; i < length; i++) {
					dst[base + i * step + ch] = sum * norm;
					int out = Math.max(0, i - k);
					int in = Math.min(length - 1, i + k + 1);
					sum += src[base + in * step + ch] - src[base + out * step + ch];
				}
			}
		}
	}

	// ---- regions ----

	/** Colour distance 0..1 (alpha counts: transparent only matches transparent-ish). */
	public static float distance(int c1, int c2) {
		int a1 = c1 >>> 24;
		int a2 = c2 >>> 24;
		if (a1 == 0 && a2 == 0) {
			return 0f;
		}
		int dr = Math.abs(((c1 >> 16) & 0xFF) - ((c2 >> 16) & 0xFF));
		int dg = Math.abs(((c1 >> 8) & 0xFF) - ((c2 >> 8) & 0xFF));
		int db = Math.abs((c1 & 0xFF) - (c2 & 0xFF));
		int da = Math.abs(a1 - a2);
		return Math.max(Math.max(dr, dg), Math.max(db, da)) / 255f;
	}

	/**
	 * The pixels similar to the one at (x, y): connected to it ({@code contiguous}, around the left / right edge too with
	 * {@code wrap}) or anywhere in the picture.
	 */
	public static boolean[] similar(int[] px, int w, int h, int x, int y, float tolerance, boolean contiguous, boolean wrap) {
		boolean[] out = new boolean[w * h];
		if (x < 0 || y < 0 || x >= w || y >= h) {
			return out;
		}
		int target = px[y * w + x];
		if (!contiguous) {
			for (int i = 0; i < px.length; i++) {
				out[i] = distance(px[i], target) <= tolerance;
			}
			return out;
		}
		int[] stack = new int[4096];
		int size = 0;
		stack[size++] = y * w + x;
		out[y * w + x] = true;
		while (size > 0) {
			int i = stack[--size];
			int cx = i % w;
			int cy = i / w;
			if (size + 4 > stack.length) {
				stack = java.util.Arrays.copyOf(stack, stack.length * 2);
			}
			int left = cx > 0 ? i - 1 : wrap ? i + w - 1 : -1;
			int right = cx < w - 1 ? i + 1 : wrap ? i - w + 1 : -1;
			if (left >= 0 && !out[left] && distance(px[left], target) <= tolerance) {
				out[left] = true;
				stack[size++] = left;
			}
			if (right >= 0 && !out[right] && distance(px[right], target) <= tolerance) {
				out[right] = true;
				stack[size++] = right;
			}
			if (cy > 0 && !out[i - w] && distance(px[i - w], target) <= tolerance) {
				out[i - w] = true;
				stack[size++] = i - w;
			}
			if (cy < h - 1 && !out[i + w] && distance(px[i + w], target) <= tolerance) {
				out[i + w] = true;
				stack[size++] = i + w;
			}
		}
		return out;
	}

	/** The inside of a polygon ({@code points} = x, y pairs in pixels; x may run over the edges and wraps around). */
	public static boolean[] polygon(int w, int h, float[] points) {
		boolean[] out = new boolean[w * h];
		int n = points.length / 2;
		if (n < 3) {
			return out;
		}
		float[] xs = new float[n];
		for (int y = 0; y < h; y++) {
			float py = y + 0.5f;
			int count = 0;
			for (int i = 0, j = n - 1; i < n; j = i++) {
				float yi = points[i * 2 + 1];
				float yj = points[j * 2 + 1];
				if ((yi > py) != (yj > py)) {
					xs[count++] = (points[j * 2] - points[i * 2]) * (py - yi) / (yj - yi) + points[i * 2];
				}
			}
			java.util.Arrays.sort(xs, 0, count);
			for (int k = 0; k + 1 < count; k += 2) {
				int from = (int) Math.ceil(xs[k] - 0.5f);
				int to = (int) Math.floor(xs[k + 1] - 0.5f);
				if (to - from + 1 >= w) {
					from = 0;
					to = w - 1;
				}
				for (int x = from; x <= to; x++) {
					out[y * w + Math.floorMod(x, w)] = true;
				}
			}
		}
		return out;
	}

	/** A rectangle (inclusive; x may run over the edges and wraps around). */
	public static boolean[] rectangle(int w, int h, int x0, int y0, int x1, int y1) {
		boolean[] out = new boolean[w * h];
		int ya = Math.max(0, Math.min(y0, y1));
		int yb = Math.min(h - 1, Math.max(y0, y1));
		int xa = Math.min(x0, x1);
		int xb = Math.max(x0, x1);
		if (xb - xa + 1 >= w) {
			xa = 0;
			xb = w - 1;
		}
		for (int y = ya; y <= yb; y++) {
			for (int x = xa; x <= xb; x++) {
				out[y * w + Math.floorMod(x, w)] = true;
			}
		}
		return out;
	}

	/** 0 replace, 1 add, 2 subtract. An empty result is "no selection" (null). */
	public static boolean[] combine(boolean[] current, boolean[] added, int op) {
		boolean[] out = added;
		if (current != null && op == 1) {
			for (int i = 0; i < out.length; i++) {
				out[i] |= current[i];
			}
		} else if (op == 2) {
			if (current == null) {
				for (int i = 0; i < out.length; i++) {
					out[i] = !out[i];
				}
			} else {
				for (int i = 0; i < out.length; i++) {
					out[i] = current[i] && !out[i];
				}
			}
		}
		for (boolean b : out) {
			if (b) {
				return out;
			}
		}
		return null;
	}

	/** {minX, minY, maxX, maxY} of a mask, or null when it is empty. */
	public static int[] bounds(boolean[] mask, int w, int h) {
		int minX = w;
		int minY = h;
		int maxX = -1;
		int maxY = -1;
		for (int y = 0; y < h; y++) {
			int row = y * w;
			for (int x = 0; x < w; x++) {
				if (mask[row + x]) {
					if (x < minX) {
						minX = x;
					}
					if (x > maxX) {
						maxX = x;
					}
					if (y < minY) {
						minY = y;
					}
					maxY = y;
				}
			}
		}
		return maxX < 0 ? null : new int[] {minX, minY, maxX, maxY};
	}

	// ---- whole-area tools (the caller opens the undo step) ----

	/** Paints {@code color} over every pixel of {@code region} that is also selected. */
	public static void fill(SkyDoc doc, boolean[] region, int color, float opacity) {
		int w = doc.width;
		int[] b = bounds(region, w, doc.height);
		if (b == null) {
			return;
		}
		doc.touch(b[0], b[1], b[2], b[3]);
		int[] px = doc.layer().px;
		int a = Math.round((color >>> 24) * opacity);
		for (int y = b[1]; y <= b[3]; y++) {
			for (int i = y * w + b[0], end = y * w + b[2]; i <= end; i++) {
				if (region[i] && doc.selected(i)) {
					px[i] = SkyDoc.over(px[i], color, a);
				}
			}
		}
		doc.changed(b[0], b[1], b[2], b[3]);
	}

	/**
	 * A gradient from {@code c0} at (x0, y0) to {@code c1} at (x1, y1) over the selection (or the whole layer): straight
	 * across ({@code radial} false) or as rings around the first point. Radial ones measure around the left / right edge
	 * with {@code wrap}, so a glow can sit right on the seam. A little noise keeps dark skies from banding.
	 */
	public static void gradient(SkyDoc doc, double x0, double y0, double x1, double y1, int c0, int c1, boolean radial, boolean smooth,
			float opacity, boolean wrap) {
		int w = doc.width;
		int h = doc.height;
		double dx = x1 - x0;
		double dy = y1 - y0;
		double len2 = dx * dx + dy * dy;
		if (len2 < 1) {
			return;
		}
		double len = Math.sqrt(len2);
		int[] b = doc.selection == null ? new int[] {0, 0, w - 1, h - 1} : bounds(doc.selection, w, h);
		if (b == null) {
			return;
		}
		doc.touch(b[0], b[1], b[2], b[3]);
		int[] px = doc.layer().px;
		float a0 = (c0 >>> 24) / 255f;
		float a1 = (c1 >>> 24) / 255f;
		float r0 = ((c0 >> 16) & 0xFF) * a0;
		float g0 = ((c0 >> 8) & 0xFF) * a0;
		float b0 = (c0 & 0xFF) * a0;
		float r1 = ((c1 >> 16) & 0xFF) * a1;
		float g1 = ((c1 >> 8) & 0xFF) * a1;
		float b1 = (c1 & 0xFF) * a1;
		java.util.SplittableRandom random = new java.util.SplittableRandom(91);
		double mid = radial ? x0 : (x0 + x1) / 2;
		for (int y = b[1]; y <= b[3]; y++) {
			double py = y + 0.5 - y0;
			for (int x = b[0]; x <= b[2]; x++) {
				int i = y * w + x;
				if (!doc.selected(i)) {
					continue;
				}
				// measured the short way around from the gradient's middle, so one dragged over the seam sits where it was drawn
				double rel = x + 0.5 - mid;
				if (wrap) {
					rel -= w * Math.floor(rel / w + 0.5);
				}
				double pxx = rel + (mid - x0);
				double t;
				if (radial) {
					t = Math.sqrt(pxx * pxx + py * py) / len;
				} else {
					t = (pxx * dx + py * dy) / len2;
				}
				float f = (float) Math.max(0, Math.min(1, t));
				if (smooth) {
					f = f * f * (3 - 2 * f);
				}
				float a = a0 + (a1 - a0) * f;
				if (a <= 0.002f) {
					continue;
				}
				float n = (float) random.nextDouble() - 0.5f;
				int r = Math.max(0, Math.min(255, Math.round((r0 + (r1 - r0) * f) / a + n)));
				int g = Math.max(0, Math.min(255, Math.round((g0 + (g1 - g0) * f) / a + n)));
				int bb = Math.max(0, Math.min(255, Math.round((b0 + (b1 - b0) * f) / a + n)));
				px[i] = SkyDoc.over(px[i], r << 16 | g << 8 | bb, Math.round(a * opacity * 255f));
			}
		}
		doc.changed(b[0], b[1], b[2], b[3]);
	}

	// ---- pictures ----

	/** Half-size copy (each pixel the average of four), for clean downscaling. */
	public static int[] halve(int[] px, int w, int h) {
		int nw = Math.max(1, w / 2);
		int nh = Math.max(1, h / 2);
		int[] out = new int[nw * nh];
		for (int y = 0; y < nh; y++) {
			int ya = Math.min(h - 1, y * 2);
			int yb = Math.min(h - 1, y * 2 + 1);
			for (int x = 0; x < nw; x++) {
				int xa = Math.min(w - 1, x * 2);
				int xb = Math.min(w - 1, x * 2 + 1);
				out[y * nw + x] = average(px[ya * w + xa], px[ya * w + xb], px[yb * w + xa], px[yb * w + xb]);
			}
		}
		return out;
	}

	static int average(int c0, int c1, int c2, int c3) {
		int a0 = c0 >>> 24;
		int a1 = c1 >>> 24;
		int a2 = c2 >>> 24;
		int a3 = c3 >>> 24;
		int a = a0 + a1 + a2 + a3;
		if (a == 0) {
			return 0;
		}
		int r = (((c0 >> 16) & 0xFF) * a0 + ((c1 >> 16) & 0xFF) * a1 + ((c2 >> 16) & 0xFF) * a2 + ((c3 >> 16) & 0xFF) * a3) / a;
		int g = (((c0 >> 8) & 0xFF) * a0 + ((c1 >> 8) & 0xFF) * a1 + ((c2 >> 8) & 0xFF) * a2 + ((c3 >> 8) & 0xFF) * a3) / a;
		int b = ((c0 & 0xFF) * a0 + (c1 & 0xFF) * a1 + (c2 & 0xFF) * a2 + (c3 & 0xFF) * a3) / a;
		return ((a + 2) / 4) << 24 | r << 16 | g << 8 | b;
	}

	/** Bilinear sample of a straight-ARGB picture at pixel-centre coordinates (clamped at its edges). */
	public static int bilinear(int[] px, int w, int h, double u, double v) {
		double fx = u - 0.5;
		double fy = v - 0.5;
		int x0 = (int) Math.floor(fx);
		int y0 = (int) Math.floor(fy);
		float tx = (float) (fx - x0);
		float ty = (float) (fy - y0);
		int xa = x0 < 0 ? 0 : Math.min(x0, w - 1);
		int xb = x0 + 1 < 0 ? 0 : Math.min(x0 + 1, w - 1);
		int ya = y0 < 0 ? 0 : Math.min(y0, h - 1);
		int yb = y0 + 1 < 0 ? 0 : Math.min(y0 + 1, h - 1);
		int c00 = px[ya * w + xa];
		int c10 = px[ya * w + xb];
		int c01 = px[yb * w + xa];
		int c11 = px[yb * w + xb];
		if (c00 == c10 && c00 == c01 && c00 == c11) {
			return c00;
		}
		float w00 = (1 - tx) * (1 - ty);
		float w10 = tx * (1 - ty);
		float w01 = (1 - tx) * ty;
		float w11 = tx * ty;
		float a00 = (c00 >>> 24) * w00;
		float a10 = (c10 >>> 24) * w10;
		float a01 = (c01 >>> 24) * w01;
		float a11 = (c11 >>> 24) * w11;
		float a = a00 + a10 + a01 + a11;
		if (a < 0.5f) {
			return 0;
		}
		float r = ((c00 >> 16) & 0xFF) * a00 + ((c10 >> 16) & 0xFF) * a10 + ((c01 >> 16) & 0xFF) * a01 + ((c11 >> 16) & 0xFF) * a11;
		float g = ((c00 >> 8) & 0xFF) * a00 + ((c10 >> 8) & 0xFF) * a10 + ((c01 >> 8) & 0xFF) * a01 + ((c11 >> 8) & 0xFF) * a11;
		float b = (c00 & 0xFF) * a00 + (c10 & 0xFF) * a10 + (c01 & 0xFF) * a01 + (c11 & 0xFF) * a11;
		return Math.min(255, Math.round(a)) << 24 | Math.min(255, Math.round(r / a)) << 16 | Math.min(255, Math.round(g / a)) << 8
				| Math.min(255, Math.round(b / a));
	}

	/**
	 * Draws a picture into the active layer: its centre at (cx, cy), scaled by (sx, sy) (negative sx mirrors it). Parts
	 * beyond the left / right edge come back in on the other side with {@code wrap}. The selection is ignored - this is
	 * how imported pictures and moved pieces land.
	 */
	public static void place(SkyDoc doc, int[] src, int sw, int sh, double cx, double cy, double sx, double sy, float opacity, boolean wrap) {
		double ax = Math.abs(sx);
		double ay = Math.abs(sy);
		// shrink in clean halves first, the bilinear step then never skips pixels
		while (ax < 0.5 && ay < 0.5 && sw > 1 && sh > 1) {
			src = halve(src, sw, sh);
			double nw = Math.max(1, sw / 2);
			double nh = Math.max(1, sh / 2);
			ax *= sw / nw;
			ay *= sh / nh;
			sw = (int) nw;
			sh = (int) nh;
		}
		double halfW = sw * ax / 2;
		double halfH = sh * ay / 2;
		int x0 = (int) Math.floor(cx - halfW);
		int x1 = (int) Math.ceil(cx + halfW) - 1;
		int y0 = Math.max(0, (int) Math.floor(cy - halfH));
		int y1 = Math.min(doc.height - 1, (int) Math.ceil(cy + halfH) - 1);
		int w = doc.width;
		if (!wrap) {
			x0 = Math.max(0, x0);
			x1 = Math.min(w - 1, x1);
		} else if (x1 - x0 + 1 > w) {
			x0 = (int) Math.floor(cx - w / 2.0);
			x1 = x0 + w - 1;
		}
		if (x1 < x0 || y1 < y0) {
			return;
		}
		doc.touch(x0, y0, x1, y1);
		int[] px = doc.layer().px;
		boolean mirror = sx < 0;
		for (int y = y0; y <= y1; y++) {
			double v = (y + 0.5 - cy) / ay + sh / 2.0;
			if (v < 0 || v > sh) {
				continue;
			}
			for (int xr = x0; xr <= x1; xr++) {
				double u = (xr + 0.5 - cx) / ax + sw / 2.0;
				if (u < 0 || u > sw) {
					continue;
				}
				int c = bilinear(src, sw, sh, mirror ? sw - u : u, v);
				int a = Math.round((c >>> 24) * opacity);
				if (a == 0) {
					continue;
				}
				int i = y * w + Math.floorMod(xr, w);
				px[i] = SkyDoc.over(px[i], c, a);
			}
		}
		doc.changedWrapped(x0, y0, x1, y1);
	}

	/** Fits any picture to exactly w x h (halving steps, then bilinear). */
	public static int[] fit(int[] src, int sw, int sh, int w, int h) {
		if (sw == w && sh == h) {
			return src;
		}
		while (sw >= w * 2 && sh >= h * 2) {
			src = halve(src, sw, sh);
			sw = Math.max(1, sw / 2);
			sh = Math.max(1, sh / 2);
		}
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			double v = (y + 0.5) * sh / h;
			for (int x = 0; x < w; x++) {
				out[y * w + x] = bilinear(src, sw, sh, (x + 0.5) * sw / w, v);
			}
		}
		return out;
	}

	// ---- panorama helpers ----

	/**
	 * Hides the line where the left and right edge meet: within {@code band} pixels of each edge the picture fades into
	 * its mirror image from the other edge, so both sides end in the same colours.
	 */
	public static void blendSeam(SkyDoc doc, int band) {
		int w = doc.width;
		int h = doc.height;
		band = Math.max(2, Math.min(w / 4, band));
		doc.touch(0, 0, band - 1, h - 1);
		doc.touch(w - band, 0, w - 1, h - 1);
		int[] px = doc.layer().px;
		for (int y = 0; y < h; y++) {
			int row = y * w;
			for (int x = 0; x < band; x++) {
				float t = 0.5f * (1f - (x + 0.5f) / band);
				t = t * t * 2f;   // 0.5 at the edge, easing out to 0
				int left = px[row + x];
				int right = px[row + w - 1 - x];
				px[row + x] = mix(left, right, t);
				px[row + w - 1 - x] = mix(right, left, t);
			}
		}
		doc.changed(0, 0, band - 1, h - 1);
		doc.changed(w - band, 0, w - 1, h - 1);
	}

	/**
	 * The top and bottom rows of a panorama all meet in one point of the sky (straight up / down); anything that changes
	 * along those rows shows as a pinched star there. This evens the rows out towards their average, fully at the very
	 * edge and fading out over {@code band} rows.
	 */
	public static void smoothPoles(SkyDoc doc, int band) {
		int w = doc.width;
		int h = doc.height;
		band = Math.max(2, Math.min(h / 3, band));
		doc.touch(0, 0, w - 1, band - 1);
		doc.touch(0, h - band, w - 1, h - 1);
		int[] px = doc.layer().px;
		for (int k = 0; k < band; k++) {
			float t = 1f - (k + 0.5f) / band;
			t *= t;
			for (int side = 0; side < 2; side++) {
				int y = side == 0 ? k : h - 1 - k;
				long a = 0;
				long r = 0;
				long g = 0;
				long b = 0;
				for (int x = 0; x < w; x++) {
					int c = px[y * w + x];
					int ca = c >>> 24;
					a += ca;
					r += ((c >> 16) & 0xFF) * ca;
					g += ((c >> 8) & 0xFF) * ca;
					b += (c & 0xFF) * ca;
				}
				if (a == 0) {
					continue;
				}
				int mean = (int) (a / w) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
				for (int x = 0; x < w; x++) {
					int i = y * w + x;
					if (doc.selected(i)) {
						px[i] = mix(px[i], mean, t);
					}
				}
			}
		}
		doc.changed(0, 0, w - 1, band - 1);
		doc.changed(0, h - band, w - 1, h - 1);
	}

	/** {@code a} towards {@code b} by t (premultiplied, so transparent pixels don't bleed their colour). */
	public static int mix(int a, int b, float t) {
		float aa = (a >>> 24) / 255f;
		float ba = (b >>> 24) / 255f;
		float oa = aa + (ba - aa) * t;
		if (oa <= 0.002f) {
			return 0;
		}
		float r = ((a >> 16) & 0xFF) * aa * (1 - t) + ((b >> 16) & 0xFF) * ba * t;
		float g = ((a >> 8) & 0xFF) * aa * (1 - t) + ((b >> 8) & 0xFF) * ba * t;
		float bl = (a & 0xFF) * aa * (1 - t) + (b & 0xFF) * ba * t;
		return pack(oa, r, g, bl);
	}

	/** Mirrors the active layer left-right. */
	public static void flip(SkyDoc doc) {
		int w = doc.width;
		int h = doc.height;
		doc.touch(0, 0, w - 1, h - 1);
		int[] px = doc.layer().px;
		for (int y = 0; y < h; y++) {
			for (int x = 0, row = y * w; x < w / 2; x++) {
				int t = px[row + x];
				px[row + x] = px[row + w - 1 - x];
				px[row + w - 1 - x] = t;
			}
		}
		doc.changedAll();
	}

	/** A per-pixel colour change on the active layer, inside the selection. */
	public static void adjust(SkyDoc doc, java.util.function.IntUnaryOperator f) {
		int w = doc.width;
		int h = doc.height;
		int[] b = doc.selection == null ? new int[] {0, 0, w - 1, h - 1} : bounds(doc.selection, w, h);
		if (b == null) {
			return;
		}
		doc.touch(b[0], b[1], b[2], b[3]);
		int[] px = doc.layer().px;
		for (int y = b[1]; y <= b[3]; y++) {
			for (int i = y * w + b[0], end = y * w + b[2]; i <= end; i++) {
				if (doc.selected(i) && (px[i] >>> 24) != 0) {
					px[i] = (px[i] & 0xFF000000) | (f.applyAsInt(px[i]) & 0xFFFFFF);
				}
			}
		}
		doc.changed(b[0], b[1], b[2], b[3]);
	}
}
