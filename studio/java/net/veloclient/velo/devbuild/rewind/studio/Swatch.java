package net.veloclient.velo.devbuild.rewind.studio;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;

/** Small sample pictures for the library: what a transition or a look does, worked out like the shaders do it. */
public final class Swatch {

	public static final int W = 112;
	public static final int H = 63;
	private static final double ASPECT = (double) W / H;
	private static float[][] scenes;

	private Swatch() {
	}

	/** Somebody blocky with a cut-out's outline, glow and shadow. */
	public static BufferedImage outline(java.util.Map<String, Double> style, int w, int h) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setPaint(new GradientPaint(0, 0, new Color(0x3B4656), 0, h, new Color(0x262D38)));
		g.fillRect(0, 0, w, h);
		double u = h / 40.0;
		double x = w / 2.0 - 5 * u;
		double y = 7 * u;
		double[][] parts = {{1, 0, 8, 8, 0xC08A66}, {1, 0, 8, 2.5, 0x4A3020}, {1, 8, 8, 11, 0x2FA7A0}, {-3, 8, 4, 10, 0xC08A66}, {9, 8, 4, 10, 0xC08A66}, {1, 19, 4, 11, 0x3E4A9E}, {5, 19, 4, 11, 0x37428E}};
		java.awt.geom.Area who = new java.awt.geom.Area();
		for (double[] p : parts) {
			who.add(new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(x + p[0] * u, y + p[1] * u, p[2] * u, p[3] * u)));
		}
		double k = h / 270.0;
		java.util.function.ToDoubleFunction<String> v = id -> style.getOrDefault(id, Cut.param(id).def());
		double line = v.applyAsDouble("line") * k * 1.25;
		double ring = v.applyAsDouble("ring") * k;
		if (v.applyAsDouble("shadow") > 0) {
			var at = java.awt.geom.AffineTransform.getTranslateInstance(v.applyAsDouble("shadow_x") * k * 0.6, v.applyAsDouble("shadow_y") * k * 0.6);
			halo(g, at.createTransformedShape(who), (int) v.applyAsDouble("shadow_color"), v.applyAsDouble("shadow"), line + ring, v.applyAsDouble("shadow_blur") * k * 0.7);
		}
		if (v.applyAsDouble("glow") > 0) {
			halo(g, who, (int) v.applyAsDouble("glow_color"), Math.min(1, v.applyAsDouble("glow")), line + ring, v.applyAsDouble("glow_size") * k * 0.5);
		}
		if (ring > 0) {
			g.setColor(new Color((int) v.applyAsDouble("ring_color")));
			g.setStroke(round((line + ring) * 2));
			g.draw(who);
		}
		if (line > 0) {
			double a = Math.toRadians(v.applyAsDouble("line_angle"));
			float dx = (float) (Math.cos(a) * h / 2);
			float dy = (float) (Math.sin(a) * h / 2);
			g.setPaint(new GradientPaint(w / 2f - dx, h / 2f - dy, new Color((int) v.applyAsDouble("line_color")), w / 2f + dx, h / 2f + dy, new Color((int) v.applyAsDouble("line_color2"))));
			g.setStroke(round(line * 2));
			g.draw(who);
		}
		for (double[] p : parts) {
			g.setColor(new Color((int) p[4]));
			g.fill(new java.awt.geom.Rectangle2D.Double(x + p[0] * u, y + p[1] * u, p[2] * u, p[3] * u));
		}
		g.setColor(new Color(0xF4F4FF));
		g.fill(new java.awt.geom.Rectangle2D.Double(x + 2 * u, y + 4 * u, 2 * u, u));
		g.fill(new java.awt.geom.Rectangle2D.Double(x + 6 * u, y + 4 * u, 2 * u, u));
		g.dispose();
		return img;
	}

	private static java.awt.BasicStroke round(double w) {
		return new java.awt.BasicStroke((float) w, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND);
	}

	private static void halo(Graphics2D g, java.awt.Shape s, int rgb, double strength, double from, double size) {
		int steps = 10;
		for (int i = 0; i < steps; i++) {
			g.setColor(new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, (int) (255 * Math.min(1, strength) * (size < 1 ? 1 : 0.22))));
			g.setStroke(round((from + size * (steps - i) / steps) * 2 + 0.1));
			g.draw(s);
		}
		g.fill(s);
	}

	private static synchronized float[] scene(int i) {
		if (scenes == null) {
			scenes = new float[][] {paint(true), paint(false)};
		}
		return scenes[i];
	}

	/** A blocky landscape, by day or in the evening. */
	private static float[] paint(boolean day) {
		BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
		g.setPaint(new GradientPaint(0, 0, new Color(day ? 0x5B97EA : 0x2B2350), 0, H * 0.7f, new Color(day ? 0xBFE0FF : 0xF58E57)));
		g.fillRect(0, 0, W, H);
		g.setColor(new Color(day ? 0xFFF6C8 : 0xFFD27A));
		g.fillRect(day ? 82 : 22, day ? 8 : 24, 12, 12);
		g.setColor(new Color(day ? 0xF4FAFF : 0x8E5A7C));
		g.fillRect(10, 11, 26, 4);
		g.fillRect(16, 8, 14, 3);
		g.fillRect(58, 17, 20, 3);
		int[] far = {24, 24, 27, 30, 30, 26, 23, 23, 27, 31, 33, 33, 28, 25};
		g.setColor(new Color(day ? 0x7FA7A0 : 0x5A3A63));
		for (int i = 0; i < far.length; i++) {
			g.fillRect(i * 8, H - far[i], 8, far[i]);
		}
		int[] near = ground();
		for (int i = 0; i < near.length; i++) {
			int y = H - near[i];
			g.setColor(new Color(day ? 0x6DB545 : 0x4C6B3A));
			g.fillRect(i * 8, y, 8, 3);
			for (int k = y + 3; k < H; k += 4) {
				g.setColor(new Color(day ? ((i + k) % 3 == 0 ? 0x8A5F3F : 0x7A5236) : ((i + k) % 3 == 0 ? 0x4F3530 : 0x43302D)));
				g.fillRect(i * 8, k, 8, 4);
			}
		}
		// a tree and a small house
		g.setColor(new Color(day ? 0x5A4326 : 0x33261E));
		g.fillRect(19, H - 28, 3, 14);
		g.setColor(new Color(day ? 0x3F8A33 : 0x2C4A2D));
		g.fillRect(12, H - 38, 17, 10);
		g.fillRect(16, H - 43, 9, 5);
		g.setColor(new Color(day ? 0xB98D57 : 0x6B4B3A));
		g.fillRect(78, H - 26, 20, 14);
		g.setColor(new Color(day ? 0x93402F : 0x5C2B2E));
		g.fillRect(75, H - 31, 26, 5);
		g.fillRect(80, H - 35, 16, 4);
		g.setColor(new Color(day ? 0x9FD4F0 : 0xFFD76A));
		g.fillRect(82, H - 22, 5, 5);
		g.setColor(new Color(0x4A2F1D));
		g.fillRect(90, H - 21, 5, 9);
		g.dispose();
		float[] out = new float[W * H * 3];
		for (int i = 0; i < W * H; i++) {
			int c = img.getRGB(i % W, i / W);
			out[i * 3] = (c >> 16 & 255) / 255f;
			out[i * 3 + 1] = (c >> 8 & 255) / 255f;
			out[i * 3 + 2] = (c & 255) / 255f;
		}
		return out;
	}

	private static int[] ground() {
		return new int[] {14, 14, 14, 18, 18, 18, 22, 22, 18, 14, 14, 10, 10, 14};
	}

	/** How far away everything in the sample is, in blocks along the view. */
	private static final float[] AWAY = away();

	private static float[] away() {
		float[] out = new float[W * H];
		int[] far = {24, 24, 27, 30, 30, 26, 23, 23, 27, 31, 33, 33, 28, 25};
		int[] near = ground();
		for (int i = 0; i < W * H; i++) {
			int x = i % W;
			int up = H - 1 - i / W;
			int top = near[x / 8];
			double z = 600;
			if (up < far[x / 8]) {
				z = 48;
			}
			if (up < top) {
				z = 4 + 16.0 * up / top;
			}
			if (x >= 12 && x < 29 && up >= 13 && up < 43 && (up >= 28 || x >= 19 && x < 22) && (up < 38 || x >= 16 && x < 25)) {
				z = 13;
			}
			if (x >= 75 && x < 101 && up >= 12 && up < 35 && (up >= 26 || x >= 78 && x < 98) && (up < 31 || x >= 80 && x < 96)) {
				z = 12;
			}
			out[i] = (float) z;
		}
		return out;
	}

	private static final double TAN = 0.7;
	private static final double[] CAM = {200.5, 70.3, 200.5};
	private static final double[] SUBJECT = {0, -1, 12.5};

	private static double z(double u, double v) {
		return AWAY[Math.min(H - 1, Math.max(0, (int) (v * H))) * W + Math.min(W - 1, Math.max(0, (int) (u * W)))];
	}

	/** Where the thing seen there is, from the camera. */
	private static double[] seen(double u, double v) {
		double z = z(u, v);
		return new double[] {(u * 2 - 1) * TAN * ASPECT * z, (1 - v * 2) * TAN * z, z};
	}

	private static double[] place(double[] rel) {
		double d = Math.sqrt(rel[0] * rel[0] + rel[1] * rel[1] + rel[2] * rel[2]);
		double k = 1 + (0.02 + d * d * 2e-6) / d;
		return new double[] {CAM[0] + rel[0] * k, CAM[1] + rel[1] * k, CAM[2] + rel[2] * k};
	}

	private static double hash3(double x, double y, double z) {
		x -= 289 * Math.floor(x / 289);
		y -= 289 * Math.floor(y / 289);
		z -= 289 * Math.floor(z / 289);
		return hash(x + y * 3.71 + 0.5, z + y * 1.93 + 0.5);
	}

	private static double mix(double a, double b, double k) {
		return a + (b - a) * k;
	}

	private static double noise3(double x, double y, double z) {
		double ix = Math.floor(x);
		double iy = Math.floor(y);
		double iz = Math.floor(z);
		double fx = smooth(0, 1, x - ix);
		double fy = smooth(0, 1, y - iy);
		double[] r = new double[2];
		for (int k = 0; k < 2; k++) {
			r[k] = mix(mix(hash3(ix, iy, iz + k), hash3(ix + 1, iy, iz + k), fx), mix(hash3(ix, iy + 1, iz + k), hash3(ix + 1, iy + 1, iz + k), fx), fy);
		}
		return mix(r[0], r[1], smooth(0, 1, z - iz));
	}

	private static double len(double x, double y, double z) {
		return Math.sqrt(x * x + y * y + z * z);
	}

	private static double piece(double cell, double[] rel) {
		return cell * Math.pow(2, Math.floor(Math.log(Math.max(1, len(rel[0], rel[1], rel[2]) / 40 / cell)) / Math.log(2)));
	}

	private static double worldShape(int wipe, double u, double v, double angle, double reach, double cell) {
		double[] rel = seen(u, v);
		double[] at = place(rel);
		cell = wipe == 24 ? cell : piece(cell, rel);
		double[] block = {Math.floor(at[0] / cell), Math.floor(at[1] / cell), Math.floor(at[2] / cell)};
		double full = Math.log(1 + reach);
		double d = len(rel[0], rel[1], rel[2]);
		double near = Math.log(1 + Math.min(d, reach)) / full;
		double high = 0.5 + Math.atan(rel[1] / (reach * 0.15)) / Math.PI;
		double ox = rel[0] - SUBJECT[0];
		double oy = rel[1] - SUBJECT[1];
		double oz = rel[2] - SUBJECT[2];
		switch (wipe) {
			case 12:
				return near;
			case 13:
				return 1 - near;
			case 14:
				return high;
			case 15:
				return 1 - high;
			case 16:
				return Math.log(1 + Math.min(len(ox, oy, oz), reach)) / full;
			case 17:
				return hash3(block[0], block[1], block[2]) * 0.75 + near * 0.25;
			case 18: {
				double m = 0;
				for (int i = 0; i < 3; i++) {
					m = Math.max(m, Math.abs((block[i] + 0.5) * cell - CAM[i] - SUBJECT[i]));
				}
				return Math.log(1 + Math.min(m, reach)) / full * 0.96 + hash3(block[0], block[1], block[2]) * 0.04;
			}
			case 19: {
				double k = 0.35 / cell;
				return clamp(noise3(at[0] * k, at[1] * k, at[2] * k) * 1.5 - 0.25) * 0.65 + near * 0.35;
			}
			case 20:
				return (d < 500 && z(u, v) > z(u, v + 1.5 / H) + 0.2 ? 0 : 0.55) + near * 0.45;
			case 21:
				return hash3(block[0], 0, block[2]) * 0.7 + high * 0.3;
			case 22:
				return 0.6 * fract(Math.atan2(oz, ox) / (2 * Math.PI) + near * 1.5) + 0.4 * near;
			case 23:
				return 0.5 + Math.atan((rel[0] * Math.cos(Math.toRadians(angle)) + rel[2] * Math.sin(Math.toRadians(angle))) / (reach * 0.2)) / Math.PI;
			default: {
				double layer = block[1] - Math.floor(CAM[1] / cell);
				return clamp(0.5 + Math.atan(layer * cell / (reach * 0.15)) / Math.PI + (hash3(block[0], block[1], block[2]) - 0.5) * 0.05);
			}
		}
	}

	/** The edges of the blocks; coarser than in the game, there are only a few pixels. */
	private static double outlines(double u, double v, double cell) {
		double[] a = seen(u, v);
		if (a[2] > 300) {
			return 0;
		}
		double c = Math.max(cell, a[2] > 30 ? 8 : 2);
		double[] b = seen(u - 1.0 / W, v);
		double[] e = seen(u, v - 1.0 / H);
		boolean line = Math.floor((CAM[0] + a[0]) / c) != Math.floor((CAM[0] + b[0]) / c) || Math.floor((CAM[1] + a[1]) / c) != Math.floor((CAM[1] + e[1]) / c);
		return line ? Math.exp(-a[2] * 0.012) : 0;
	}

	// ---- the two pictures as things in space, as in velo_studio_mix.fsh

	private static final double EYE = 1.6;

	private static final class Hit {
		double t = 1e6;
		int pic = -1;
		double u;
		double v;
		double light = 1;

		void face(double dx, double dy, double mx, double my, double mz, double phi, double w, double h, int which, double u0, double v0, double u1, double v1,
				boolean both) {
			double nx = Math.sin(phi);
			double nz = -Math.cos(phi);
			double dn = dx * nx + EYE * nz;
			if (Math.abs(dn) < 1e-5 || !both && dn > 0) {
				return;
			}
			double k = (mx * nx + (mz + EYE) * nz) / dn;
			if (k < 0.05 || k >= t) {
				return;
			}
			double px = dx * k - mx;
			double pz = EYE * k - EYE - mz;
			double a = (px * Math.cos(phi) + pz * Math.sin(phi)) / w + 0.5;
			double b = (dy * k - my) / h + 0.5;
			if (a < 0 || a > 1 || b < 0 || b > 1) {
				return;
			}
			t = k;
			pic = which;
			u = mix(u0, u1, a);
			v = mix(v0, v1, b);
			light = 0.4 + 0.6 * Math.abs(Math.cos(phi));
		}

		void face(double dx, double dy, double mx, double mz, double phi, double w, double h, int which, boolean both) {
			face(dx, dy, mx, 0, mz, phi, w, h, which, 0, 0, 1, 1, both);
		}
	}

	private static double shardX(double i, double j) {
		return (i + 0.5 + (hash(i + 2.3, j + 2.3) - 0.5) * 0.8) / 9 * ASPECT - ASPECT / 2;
	}

	private static double shardY(double i, double j) {
		return (j + 0.5 + (hash(i + 7.9, j + 7.9) - 0.5) * 0.8) / 5 - 0.5;
	}

	private static double[] spin(double x, double y, double z, double[] k, double a) {
		double c = Math.cos(a);
		double s = Math.sin(a);
		double d = (k[0] * x + k[1] * y + k[2] * z) * (1 - c);
		return new double[] {x * c + (k[1] * z - k[2] * y) * s + k[0] * d, y * c + (k[2] * x - k[0] * z) * s + k[1] * d, z * c + (k[0] * y - k[1] * x) * s + k[2] * d};
	}

	private static Hit inSpace(int kind, double u, double v, double p, double angle, double count) {
		Hit h = new Hit();
		h.u = u;
		h.v = v;
		double fw = ASPECT;
		double fh = 1;
		double cx = (u - 0.5) * fw;
		double cy = v - 0.5;
		if (p <= 0 || p >= 1) {
			h.pic = p <= 0 ? 0 : 1;
			return h;
		}
		switch (kind) {
			case 9:
				h.pic = 1;
				h.t = 1.0005;
				for (int n = 0; n < 45; n++) {
					double i = n % 9;
					double j = n / 9;
					double mx = shardX(i, j);
					double my = shardY(i, j);
					double t = clamp((p - 0.3 * Math.hypot(mx, my) / (Math.hypot(fw, 1) * 0.5)) / 0.7);
					double r = hash(i + 13.1, j + 13.1);
					double[] k = {hash(i + 4.4, j + 4.4) - 0.499, hash(i + 5.5, j + 5.5) - 0.499, r - 0.499};
					double l = len(k[0], k[1], k[2]);
					k[0] /= l;
					k[1] /= l;
					k[2] /= l;
					double a = -t * (2 + 4 * r);
					double[] from = spin(-mx - mx * 1.2 * t, -my - my * 1.2 * t - 3.5 * t * t, -EYE + (0.3 + r) * t, k, a);
					double[] to = spin(cx, cy, EYE, k, a);
					double s = -from[2] / to[2];
					if (s < 0.05 || s >= h.t) {
						continue;
					}
					double lx = from[0] + to[0] * s;
					double ly = from[1] + to[1] * s;
					double own = lx * lx + ly * ly;
					lx += mx;
					ly += my;
					if (own > 0.12 || Math.abs(lx) > fw * 0.5 || Math.abs(ly) > 0.5) {
						continue;
					}
					double hi = Math.floor((lx / fw + 0.5) * 9);
					double hj = Math.floor((ly + 0.5) * 5);
					boolean mine = true;
					for (int o = 0; o < 9 && mine; o++) {
						double oi = hi + o % 3 - 1;
						double oj = hj + o / 3 - 1;
						if ((oi != i || oj != j) && oi >= 0 && oj >= 0 && oi < 9 && oj < 5) {
							double ex = lx - shardX(oi, oj);
							double ey = ly - shardY(oi, oj);
							mine = ex * ex + ey * ey >= own;
						}
					}
					if (mine) {
						h.t = s;
						h.pic = 0;
						h.u = lx / fw + 0.5;
						h.v = ly + 0.5;
						h.light = 0.45 + 0.55 * Math.abs(Math.cos(a)) + smooth(0, 0.1, t) * 0.25 * r;
					}
				}
				return h;
			case 11: {
				double dx = Math.cos(Math.toRadians(angle));
				double dy = Math.sin(Math.toRadians(angle));
				double half = (Math.abs(dx) * fw + Math.abs(dy)) * 0.5;
				double rho = 0.12;
				double line = mix(half, -half - rho, p);
				double x = cx * dx + cy * dy;
				double d = x - line;
				double s = d > rho ? -1 : d >= 0 ? rho * (Math.PI - Math.asin(d / rho)) : Math.PI * rho - d;
				for (int k = 0; k < 2 && s >= 0; k++) {
					double lx = cx + dx * (line + s - x);
					double ly = cy + dy * (line + s - x);
					if (Math.abs(lx) <= fw * 0.5 && Math.abs(ly) <= 0.5) {
						h.pic = k == 0 ? 2 : 0;
						h.u = lx / fw + 0.5;
						h.v = ly + 0.5;
						h.light = d >= 0 ? 0.55 + 0.45 * Math.sqrt(Math.max(0, 1 - d * d / rho / rho)) : 1;
						return h;
					}
					s = d >= 0 ? rho * Math.asin(d / rho) : d;
				}
				h.pic = 1;
				h.light = 1 - 0.55 * Math.exp(-Math.max(0, d) / 0.12);
				return h;
			}
			case 12: {
				double far = 9 * (1 - p) * (1 - p);
				double e = Math.min(1, p * 1.5);
				for (int k = 0; k < 4 && e < 1; k++) {
					double sx = k % 2;
					double sy = k / 2;
					double m = 0.5 + e * 1.3;
					h.face(cx, cy, (sx - 0.5) * fw * m, (sy - 0.5) * m, -0.7 * e, 0, fw * 0.5, 0.5, 0, sx * 0.5, sy * 0.5, sx * 0.5 + 0.5, sy * 0.5 + 0.5, true);
				}
				if (h.pic >= 0) {
					return h;
				}
				double tx = fw * 0.5 / Math.max(1e-5, Math.abs(cx));
				double ty = 0.5 / Math.max(1e-5, Math.abs(cy));
				double t = Math.min(tx, ty);
				double z = t * EYE - EYE;
				if (z < far) {
					h.pic = 0;
					if (tx < ty) {
						h.u = 1 - Math.abs(1 - (z / fw - 2 * Math.floor(z / fw / 2)));
						h.v = cy * t + 0.5;
					} else {
						h.u = cx * t / fw + 0.5;
						h.v = 1 - Math.abs(1 - (z - 2 * Math.floor(z / 2)));
					}
					h.light = 0.7 * Math.exp(-z * 0.22);
				} else {
					t = (far + EYE) / EYE;
					h.pic = 1;
					h.u = cx * t / fw + 0.5;
					h.v = cy * t + 0.5;
					h.light = Math.exp(-far * 0.12);
				}
				return h;
			}
			case 13: {
				double k = smooth(0, 0.3, p) * (1 - smooth(0.7, 1, p));
				double size = mix(Math.hypot(fw, 1) * 0.62, 0.4, k);
				double bx = cx / size;
				double by = cy / size;
				double l = bx * bx + by * by;
				if (l >= 1) {
					return h;
				}
				double lat = Math.asin(by);
				double lon = Math.asin(Math.max(-1, Math.min(1, bx / Math.max(1e-4, Math.cos(lat)))));
				double q = mix(u, lon / Math.PI + 0.5, k) + 4 * smooth(0, 1, p);
				double cell = Math.floor(q);
				h.pic = cell < 2 ? 0 : 1;
				q -= cell;
				h.u = cell % 2 != 0 ? 1 - q : q;
				h.v = mix(v, lat / Math.PI + 0.5, k);
				h.light = mix(1, 0.25 + 0.85 * Math.sqrt(1 - l), k);
				return h;
			}
			default:
				break;
		}
		double a = Math.toRadians(angle);
		boolean lying = Math.abs(Math.sin(a)) > 0.7;
		boolean back = (lying ? Math.sin(a) : Math.cos(a)) < 0;
		if (lying) {
			double k = cx;
			cx = cy;
			cy = k;
			fw = 1;
			fh = ASPECT;
		}
		if (back) {
			cx = -cx;
		}
		double w = fw;
		double quarter = p * Math.PI / 2;
		switch (kind) {
			case 1: {
				double sin = Math.sin(quarter);
				double cos = Math.cos(quarter);
				double z = w * 0.5 * (cos + sin);
				h.face(cx, cy, -sin * w * 0.5, z - cos * w * 0.5, -quarter, w, fh, 0, false);
				h.face(cx, cy, cos * w * 0.5, z - sin * w * 0.5, Math.PI / 2 - quarter, w, fh, 1, false);
				break;
			}
			case 2: {
				double sin = Math.sin(quarter);
				double cos = Math.cos(quarter);
				h.face(cx, cy, -sin * w * 0.5, (cos - 1) * w * 0.5, quarter, w, fh, 0, false);
				h.face(cx, cy, cos * w * 0.5, (sin - 1) * w * 0.5, quarter - Math.PI / 2, w, fh, 1, false);
				break;
			}
			case 3: {
				double z = Math.sin(p * Math.PI) * w * 0.4;
				h.face(cx, cy, 0, z, -p * Math.PI, w, fh, 0, false);
				h.face(cx, cy, 0, z, Math.PI - p * Math.PI, w, fh, 1, false);
				break;
			}
			case 4:
			case 5: {
				double r = p * (kind == 4 ? 2.1 : 1.95);
				double part = kind == 4 ? 0.5 : 1;
				double ax = Math.cos(r) * w * part * 0.5;
				double az = -Math.sin(r) * w * part * 0.5;
				h.face(cx, cy, -w * 0.5 + ax, 0, az, -r, w * part, fh, 0, 0, 0, part, 1, true);
				if (kind == 4) {
					h.face(cx, cy, w * 0.5 - ax, 0, az, r, w * part, fh, 0, 0.5, 0, 1, 1, true);
				}
				double hold = h.t;
				h.face(cx, cy, 0, (1 - p) * 0.8 + 0.0005, 0, w, fh, 1, true);
				if (h.t < hold) {
					h.light = 0.35 + 0.65 * p;
				}
				break;
			}
			case 6:
			case 7:
			case 8: {
				double n = Math.max(1, kind == 6 ? count : Math.floor(count * w / fh + 0.5));
				double m = kind == 6 ? 1 : Math.max(1, count);
				double sx = w / n;
				double sy = fh / m;
				double hx = Math.floor((cx + w * 0.5) / sx);
				double hy = Math.floor((cy + fh * 0.5) / sy);
				for (int k = 0; k < 9; k++) {
					double i = hx + k % 3 - 1;
					double j = hy + k / 3 - 1;
					if (i < 0 || j < 0 || i >= n || j >= m) {
						continue;
					}
					double late = kind == 6 ? i / Math.max(1, n - 1) : (i + j) / Math.max(1, n + m - 2);
					double own = clamp(p * 1.7 - 0.7 * late);
					double mx = (i + 0.5) * sx - w * 0.5;
					double my = (j + 0.5) * sy - fh * 0.5;
					double u0 = i / n;
					double v0 = j / m;
					double u1 = (i + 1) / n;
					double v1 = (j + 1) / m;
					if (kind < 8) {
						h.face(cx, cy, mx, my, 0, -own * Math.PI, sx, sy, 0, u0, v0, u1, v1, false);
						h.face(cx, cy, mx, my, 0, Math.PI - own * Math.PI, sx, sy, 1, u0, v0, u1, v1, false);
					} else {
						double r = own * Math.PI / 2;
						double sin = Math.sin(r) * sx * 0.5;
						double cos = Math.cos(r) * sx * 0.5;
						h.face(cx, cy, mx - sin, my, sin, -r, sx, sy, 0, u0, v0, u1, v1, false);
						h.face(cx, cy, mx + cos, my, cos, Math.PI / 2 - r, sx, sy, 1, u0, v0, u1, v1, false);
					}
				}
				break;
			}
			case 10: {
				double s = Math.sin(Math.PI * p);
				h.face(cx, cy, -w * 0.62 * s, s * (0.7 + p) + 0.002 * p, 0.85 * s, w, fh, 0, true);
				h.face(cx, cy, w * 0.62 * s, s * (1.7 - p) + 0.002 * (1 - p), -0.85 * s, w, fh, 1, true);
				break;
			}
			default: {
				double qx = cx / fw + 0.5;
				double qy = cy / fh;
				boolean first = qx < 1 - p;
				double squeeze = first ? p : 1 - p;
				qx = first ? qx / (1 - p) : (qx - 1 + p) / p;
				double strip = qx * count;
				qy = 0.5 + qy * (1 + Math.abs(fract(strip * 0.5) * 2 - 1) * squeeze * 0.35);
				if (qy >= 0 && qy <= 1) {
					h.pic = first ? 0 : 1;
					h.light = 1 - squeeze * (Math.floor(strip) % 2 != 0 ? 0.6 : 0.15);
				}
				h.u = qx;
				h.v = qy;
			}
		}
		if (back) {
			h.u = 1 - h.u;
		}
		if (lying) {
			double k = h.u;
			h.u = h.v;
			h.v = k;
		}
		return h;
	}

	private static double fract(double v) {
		return v - Math.floor(v);
	}

	private static double hash(double x, double y) {
		return fract(Math.sin(x * 127.1 + y * 311.7) * 43758.5453);
	}

	private static double noise(double x, double y) {
		double ix = Math.floor(x);
		double iy = Math.floor(y);
		double fx = x - ix;
		double fy = y - iy;
		fx = fx * fx * (3 - 2 * fx);
		fy = fy * fy * (3 - 2 * fy);
		double a = hash(ix, iy) + (hash(ix + 1, iy) - hash(ix, iy)) * fx;
		double b = hash(ix, iy + 1) + (hash(ix + 1, iy + 1) - hash(ix, iy + 1)) * fx;
		return a + (b - a) * fy;
	}

	private static double clamp(double v) {
		return v < 0 ? 0 : v > 1 ? 1 : v;
	}

	private static double smooth(double a, double b, double v) {
		double k = clamp((v - a) / (b - a));
		return k * k * (3 - 2 * k);
	}

	private static float at(float[] pic, double u, double v, int ch, boolean mirror) {
		if (mirror) {
			u = 1 - Math.abs(1 - (u - 2 * Math.floor(u / 2)));
			v = 1 - Math.abs(1 - (v - 2 * Math.floor(v / 2)));
		} else if (u < 0 || v < 0 || u > 1 || v > 1) {
			return 0;
		}
		int x = Math.min(W - 1, Math.max(0, (int) (u * W)));
		int y = Math.min(H - 1, Math.max(0, (int) (v * H)));
		return pic[(y * W + x) * 3 + ch];
	}

	private static final int FX = Transition.index("split");

	/** A transition at 0..1 between the two samples. */
	public static BufferedImage transition(Transition t, double progress) {
		double[] p = t.sample(progress);
		Transition.flat(p, false);
		Transition.flat(p, true);
		float[][] pics = {scene(0), scene(1)};
		BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
		double seed = fract(progress * 7.31);
		double split = p[FX] * 0.03;
		double glitch = p[FX + 1];
		double shake = p[FX + 2];
		double pixel = p[FX + 3];
		double flash = clamp(p[FX + 4]);
		int flashColor = (int) p[FX + 5];
		double whip = p[FX + 6];
		boolean mirror = p[FX + 7] > 0.5;
		int wipe = (int) (p[0] + 0.5);
		double dx = Math.cos(Math.toRadians(p[3]));
		double dy = Math.sin(Math.toRadians(p[3]));
		double edge = Math.max(p[2], 0.0015);
		double[] sum = new double[3];
		int space = (int) (p[27] + 0.5);
		double turn = clamp(p[28]);
		double cells = Math.max(1, p[32]);
		int glow = (int) p[34];
		double during = smooth(0, 0.05, p[1]) * (1 - smooth(0.95, 1, p[1]));
		for (int y = 0; y < H; y++) {
			for (int x = 0; x < W; x++) {
				double u = (x + 0.5) / W;
				double v = (y + 0.5) / H;
				if (pixel > 0.001) {
					double n = 400 + (9 - 400) * Math.pow(pixel, 0.35);
					u = (Math.floor(u * n * ASPECT) + 0.5) / (n * ASPECT);
					v = (Math.floor(v * n) + 0.5) / n;
				}
				u += Math.sin(seed * 71) * shake * 0.03;
				v += Math.cos(seed * 53) * shake * 0.03;
				double sp = split;
				if (glitch > 0.001) {
					double row = Math.floor(v * 26 + Math.floor(seed * 20) * 7);
					double h = hash(row, Math.floor(seed * 20));
					if (h >= 1 - glitch * 0.6) {
						u += (hash(row, 9) - 0.5) * glitch * 0.35;
					}
					if (h >= 0.7) {
						sp += glitch * 0.02;
					}
				}
				sum[0] = sum[1] = sum[2] = 0;
				if (space > 0) {
					Hit h = inSpace(space, u, v, turn, p[3], Math.max(1, p[4]));
					if (h.pic >= 0) {
						side(pics[h.pic == 1 ? 1 : 0], p, h.pic == 1 ? 12 : 5, h.u, h.v, x, y, mirror, sp, whip, dx, dy, 1, sum);
						for (int c = 0; c < 3; c++) {
							sum[c] = (h.pic == 2 ? mix(sum[c], 0.93, 0.72) : sum[c]) * h.light;
						}
					} else {
						for (int c = 0; c < 3; c++) {
							sum[c] = ((int) p[29] >> 16 - 8 * c & 255) / 255.0;
						}
					}
				} else {
					double s = wipe == 0 ? 0 : clamp(wipe < Transition.WORLD ? shape(wipe, u, v, x, y, p[3], Math.max(1, p[4]))
							: worldShape(wipe, u, v, p[3], p[31], cells));
					double behind = wipe == 0 ? 0 : p[1] * (1 + edge) - s - edge * 0.5;
					double m = wipe == 0 ? p[1] : clamp((p[1] * (1 + edge) - s) / edge);
					if (m < 0.999) {
						side(pics[0], p, 5, u, v, x, y, mirror, sp, whip, dx, dy, 1 - m, sum);
					}
					if (m > 0.001) {
						side(pics[1], p, 12, u, v, x, y, mirror, sp, whip, dx, dy, m, sum);
					}
					double lines = p[38] < 0.001 ? 0 : clamp(outlines(u, v, cells) * p[38] * (wipe == 0 ? 1 : during * Math.exp(-Math.abs(behind) * 7)));
					double k = behind / 0.022;
					double shine = wipe == 0 || p[33] < 0.001 ? 0 : p[33] * during * (Math.exp(-k * k) + 0.25 * Math.exp(-Math.abs(k) * 0.35));
					for (int c = 0; c < 3; c++) {
						double f = (glow >> 16 - 8 * c & 255) / 255.0;
						sum[c] = mix(sum[c], f * 1.3, lines);
						sum[c] = mix(sum[c], f, clamp(shine)) + f * shine * 0.5;
					}
				}
				int rgb = 0;
				for (int c = 0; c < 3; c++) {
					double f = (flashColor >> 16 - 8 * c & 255) / 255.0;
					rgb = rgb << 8 | (int) (clamp(sum[c] + (f - sum[c]) * flash) * 255 + 0.5);
				}
				img.setRGB(x, y, rgb);
			}
		}
		return img;
	}

	private static void side(float[] pic, double[] p, int at, double u, double v, int px, int py, boolean mirror, double split, double whip,
			double dx, double dy, double weight, double[] sum) {
		double cx = (u - 0.5 - p[at]) * ASPECT;
		double cy = v - 0.5 - p[at + 1];
		double a = Math.toRadians(-p[at + 3]);
		double s = Math.max(0.01, p[at + 2]);
		double tx = (Math.cos(a) * cx - Math.sin(a) * cy) / s;
		double ty = (Math.sin(a) * cx + Math.cos(a) * cy) / s;
		if (p[at + 6] != 0) {
			double k = p[at + 6] * Math.exp(-(tx * tx + ty * ty) * 3);
			double nx = Math.cos(k) * tx - Math.sin(k) * ty;
			ty = Math.sin(k) * tx + Math.cos(k) * ty;
			tx = nx;
		}
		double qx = tx / ASPECT + 0.5;
		double qy = ty + 0.5;
		int own = at == 5 ? 0 : 1;
		double burst = p[39 + own];
		if (burst > 0.001) {
			double[] rel = seen(qx, qy);
			double[] b = place(rel);
			double cell = piece(Math.max(1, p[32]), rel);
			for (int i = 0; i < 3; i++) {
				b[i] = Math.floor(b[i] / cell);
			}
			qx += (hash3(b[0], b[1], b[2]) - 0.5) * burst * 0.6;
			qy += (hash3(b[0] + 31, b[1] + 31, b[2] + 31) - 0.5) * burst * 0.6;
		}
		double fog = p[35 + own];
		double hidden = 0;
		if (fog > 0.001) {
			double[] b = seen(qx, qy);
			hidden = Math.max(1 - Math.exp(-len(b[0], b[1], b[2]) * fog * fog * 0.6), smooth(0.8, 1, fog));
			for (int c = 0; c < 3; c++) {
				sum[c] += ((int) p[37] >> 16 - 8 * c & 255) / 255.0 * hidden * weight;
			}
		}
		double blur = p[at + 4];
		int n = blur > 0.003 || whip > 0.003 ? 8 : 1;
		double jitter = n == 1 ? 0 : hash(px, py) - 0.5;
		double light = p[at + 5] * weight / n * (1 - hidden);
		for (int i = 0; i < n; i++) {
			double f = (i + 0.5 + jitter) / n;
			double r = i * 2.39996 + jitter;
			double ox = n == 1 ? 0 : Math.cos(r) * Math.sqrt(Math.max(0, f)) * blur * 0.05 / ASPECT + dx * (f - 0.5) * whip * 0.5;
			double oy = n == 1 ? 0 : Math.sin(r) * Math.sqrt(Math.max(0, f)) * blur * 0.05 + dy * (f - 0.5) * whip * 0.5;
			sum[0] += at(pic, qx + ox + split, qy + oy, 0, mirror) * light;
			sum[1] += at(pic, qx + ox, qy + oy, 1, mirror) * light;
			sum[2] += at(pic, qx + ox - split, qy + oy, 2, mirror) * light;
		}
	}

	private static double shape(int wipe, double u, double v, int px, int py, double angle, double count) {
		double cx = (u - 0.5) * ASPECT;
		double cy = v - 0.5;
		double len = Math.hypot(cx, cy);
		double corner = Math.hypot(ASPECT, 1) * 0.5;
		double dx = Math.cos(Math.toRadians(angle));
		double dy = Math.sin(Math.toRadians(angle));
		double grid = Math.floor(count * ASPECT);
		switch (wipe) {
			case 1:
				return ((u - 0.5) * dx + (v - 0.5) * dy) / (Math.abs(dx) + Math.abs(dy)) + 0.5;
			case 2:
				return len / corner;
			case 3:
				return fract(Math.atan2(cx, -cy) / (2 * Math.PI) + 1 - angle / 360);
			case 4:
				return fract((u * dx + v * dy) * count);
			case 5: {
				double cell = Math.floor(u * grid) + Math.floor(v * count);
				return (cell - 2 * Math.floor(cell / 2)) * 0.5 + fract(u * grid) * 0.5;
			}
			case 6:
				return hash(px, py);
			case 7:
				return (Math.abs(cx) + Math.abs(cy)) / (0.5 * ASPECT + 0.5);
			case 8:
				return hash(Math.floor(u * grid) + 3.7, Math.floor(v * count) + 3.7);
			case 9: {
				double k = Math.abs(fract(Math.atan2(cx, -cy) * 5 / (2 * Math.PI) + 0.5) - 0.5) * 2;
				return len * (0.42 + 0.58 * k) / corner;
			}
			case 10: {
				double hx = Math.abs(cx) * 1.1;
				double hy = (-cy + 0.12) * 1.1;
				double a = Math.atan2(hx, hy) / Math.PI;
				double r = (13 * a - 22 * a * a + 10 * a * a * a) / (6 - 5 * a);
				return Math.hypot(hx, hy) / Math.max(0.12, r) * 0.22 / corner;
			}
			case 11: {
				double n = noise(cx * count, cy * count) * 0.6 + noise(cx * count * 2.7, cy * count * 2.7) * 0.3 + noise(cx * count * 7, cy * count * 7) * 0.1;
				return clamp(len / corner * 0.55 + n * 0.5);
			}
			default:
				return 0.5;
		}
	}

	private static double luma(double[] c) {
		return c[0] * 0.2126 + c[1] * 0.7152 + c[2] * 0.0722;
	}

	/** The sample with a look on it; {@code day} picks the picture. */
	public static BufferedImage look(Anim a, double time, boolean day) {
		List<Param> params = Look.PARAMS;
		double[] p = new double[params.size() + 8];
		for (int i = 0; i < params.size(); i++) {
			p[i + 8] = a.get(params.get(i), time);
		}
		float[] pic = scene(day ? 0 : 1);
		BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
		double[] c = new double[3];
		double[] plain = new double[3];
		double pxx = 1920.0 / W;
		double turn = Math.toRadians(-p[64]);
		for (int y = 0; y < H; y++) {
			for (int x = 0; x < W; x++) {
				double su = (x + 0.5) / W;
				double sv = (y + 0.5) / H;
				double cx = (su - 0.5) * ASPECT;
				double cy = sv - 0.5;
				double rx = (Math.cos(turn) * cx - Math.sin(turn) * cy) / Math.max(0.05, p[61]);
				double ry = (Math.sin(turn) * cx + Math.cos(turn) * cy) / Math.max(0.05, p[61]);
				double bulge = 1 + p[42] * (rx * rx + ry * ry - 0.35);
				double u = rx * bulge / ASPECT + 0.5 - p[62];
				double v = ry * bulge + 0.5 - p[63];
				if (p[60] > 0.5) {
					u = 1 - u;
				}
				double split = p[41] * 0.03 + p[49] * 0.01;
				if (p[49] > 0) {
					u += (hash(y, 3) - 0.5) * p[49] * 0.015;
				}
				if (p[50] > 0) {
					double h = hash(Math.floor(v * 14), 5);
					if (h > 1 - p[50] * 0.45) {
						u += (hash(Math.floor(v * 14), 8) - 0.5) * 0.22 * p[50];
						split += 0.03 * p[50];
					}
				}
				if (p[51] > 1.01) {
					double cell = Math.max(1, p[51] / pxx) / W;
					u = (Math.floor(u / cell) + 0.5) * cell;
					v = (Math.floor(v / (cell * ASPECT)) + 0.5) * cell * ASPECT;
				}
				boolean outside = u < 0 || v < 0 || u > 1 || v > 1;
				double o = (u - 0.5) * split;
				double edge = smooth(0.25, 0.75, Math.hypot(cx, cy) / (0.5 * ASPECT));
				double blur = Math.max(p[43], p[44] * edge);
				int n = blur > 0.02 ? 9 : 1;
				c[0] = c[1] = c[2] = 0;
				for (int i = 0; i < n; i++) {
					double r = n == 1 ? 0 : Math.sqrt((i + 0.5) / n) * blur * 34 / 1080;
					double bx = Math.cos(i * 2.39996) * r / ASPECT;
					double by = Math.sin(i * 2.39996) * r;
					c[0] += at(pic, hold(u + bx + o), hold(v + by), 0, false) / n;
					c[1] += at(pic, hold(u + bx), hold(v + by), 1, false) / n;
					c[2] += at(pic, hold(u + bx - o), hold(v + by), 2, false) / n;
				}
				double mid = luma(c);
				if (p[28] > 0) {
					double lower = 0.0;
					for (int k = 0; k < 3; k++) {
						lower += at(pic, hold(u), hold(v + 1.6 / H), k, false) * (k == 0 ? 0.2126 : k == 1 ? 0.7152 : 0.0722);
					}
					double shade = (1 + p[28] * Math.max(-0.35, Math.min(0.35, (mid - lower) * 1.5))) * (1 - p[28] * 0.28 * (1 - smooth(0, 0.5, mid)));
					for (int k = 0; k < 3; k++) {
						c[k] *= shade;
					}
				}
				if (p[32] > 0) {
					for (int k = 0; k < 3; k++) {
						double glow = 0;
						for (int i = 0; i < 6; i++) {
							double r = Math.sqrt((i + 0.5) / 6) * p[34] / 1080 * 0.7;
							double s = at(pic, hold(u + Math.cos(i * 2.4) * r / ASPECT), hold(v + Math.sin(i * 2.4) * r), k, false);
							glow += s * smooth(p[33] - 0.12, p[33] + 0.2, s) / 6;
						}
						c[k] = 1 - (1 - clamp(c[k])) * (1 - clamp(glow * p[32] * 0.9));
					}
				}
				System.arraycopy(c, 0, plain, 0, 3);
				grade(c, p);
				double l;
				if (p[56] > 0) {
					for (int k = 0; k < 3; k++) {
						c[k] += (1 - clamp(c[k]) - c[k]) * p[56];
					}
				}
				if (p[52] > 1) {
					for (int k = 0; k < 3; k++) {
						c[k] = Math.min(1, Math.floor(clamp(c[k]) * (p[52] - 0.01)) / Math.max(1, p[52] - 1));
					}
				}
				l = clamp(luma(c));
				for (int k = 0; k < 3; k++) {
					double d = channel(p[58], k);
					c[k] += (d + (channel(p[59], k) - d) * l - c[k]) * p[57];
				}
				if (p[54] > 0) {
					double e = 0;
					for (int k = 0; k < 3; k++) {
						double gx = at(pic, hold(u + 1.0 / W), hold(v), k, false) - at(pic, hold(u - 1.0 / W), hold(v), k, false);
						double gy = at(pic, hold(u), hold(v + 1.0 / H), k, false) - at(pic, hold(u), hold(v - 1.0 / H), k, false);
						e += gx * gx + gy * gy;
					}
					e = smooth(0.12, 0.4, Math.sqrt(e)) * p[54];
					for (int k = 0; k < 3; k++) {
						c[k] += (channel(p[55], k) - c[k]) * e;
					}
				}
				if (p[53] > 0) {
					double gx = fract((x + y) * 0.7071 / 3.4) - 0.5;
					double gy = fract((y - x) * 0.7071 / 3.4) - 0.5;
					double want = Math.sqrt(1 - clamp(luma(c))) * 0.62;
					double k = 1 - p[53] * 0.55 * (1 - smooth(want - 0.12, want, Math.hypot(gx, gy)));
					for (int i = 0; i < 3; i++) {
						c[i] *= k;
					}
				}
				double over = 1;
				if (p[48] > 0 && y % 2 == 0) {
					over -= p[48] * 0.4;
				}
				double grain = p[46] > 0 ? (hash(x + time * 31, y) - 0.5) * p[46] * 0.42 : 0;
				double vig = p[38] > 0 ? p[38] * smooth(p[39] * 0.75, p[39] * 0.75 + 0.6, Math.hypot((su - 0.5) * (0.5 + ASPECT * 0.5), sv - 0.5) * 1.25) : 0;
				boolean black = outside || sv < p[45] * 0.5 || sv > 1 - p[45] * 0.5;
				int rgb = 0;
				for (int k = 0; k < 3; k++) {
					double q = plain[k] + (c[k] - plain[k]) * p[8];
					q = q * over + grain;
					q += (channel(p[40], k) - q) * vig;
					rgb = rgb << 8 | (black ? 0 : (int) (clamp(q) * 255 + 0.5));
				}
				img.setRGB(x, y, rgb);
			}
		}
		return img;
	}

	private static double hold(double v) {
		return v < 0.0005 ? 0.0005 : v > 0.9995 ? 0.9995 : v;
	}

	private static double channel(double rgb, int k) {
		return ((int) rgb >> 16 - 8 * k & 255) / 255.0;
	}

	private static void grade(double[] c, double[] p) {
		double e = Math.pow(2, p[9]);
		c[0] *= e * (1 + p[13] * 0.22);
		c[1] *= e * (1 - p[14] * 0.16);
		c[2] *= e * (1 - p[13] * 0.26);
		for (int k = 0; k < 3; k++) {
			c[k] = Math.max(0, c[k] * (1 + p[19] * 0.35) + p[18] * 0.12 * (1 - c[k]));
		}
		double l = luma(c);
		double f = 1 + p[16] * 0.7 * (1 - smooth(0, 0.55, l)) + p[17] * 0.45 * smooth(0.45, 1, l);
		for (int k = 0; k < 3; k++) {
			double v = Math.max(0, c[k] * f);
			double s = clamp(v);
			if (p[10] >= 0) {
				v += (s * s * (3 - 2 * s) - v) * Math.min(p[10] * 1.2, 1);
				v = (v - 0.45) * (1 + p[10] * 0.35) + 0.45;
			} else {
				v += (0.45 - v) * -p[10] * 0.7;
			}
			c[k] = Math.pow(Math.max(0, v), 1 / Math.max(p[20], 0.05));
		}
		l = luma(c);
		double top = Math.max(c[0], Math.max(c[1], c[2]));
		double low = Math.min(c[0], Math.min(c[1], c[2]));
		double sat = Math.max(0, 1 + p[11] + p[12] * (1 - (top <= 0 ? 0 : (top - low) / top)));
		for (int k = 0; k < 3; k++) {
			c[k] = l + (c[k] - l) * sat;
		}
		if (p[15] != 0) {
			double a = Math.toRadians(p[15]);
			double q = 0.57735;
			double dot = q * (c[0] + c[1] + c[2]) * (1 - Math.cos(a));
			double r = c[0] * Math.cos(a) + q * (c[2] - c[1]) * Math.sin(a) + q * dot;
			double g = c[1] * Math.cos(a) + q * (c[0] - c[2]) * Math.sin(a) + q * dot;
			double b = c[2] * Math.cos(a) + q * (c[1] - c[0]) * Math.sin(a) + q * dot;
			c[0] = r;
			c[1] = g;
			c[2] = b;
		}
		l = clamp(luma(c));
		for (int k = 0; k < 3; k++) {
			double v = Math.max(0, c[k]);
			v += (v * 0.45 + channel(p[22], k) * 0.55 - v) * (1 - l) * (1 - l) * p[23];
			v += (v * (channel(p[24], k) * 1.6 + 0.2) - v) * 4 * l * (1 - l) * p[25];
			v += (v * (channel(p[26], k) * 0.8 + 0.35) - v) * l * l * p[27];
			c[k] = v + (v * 0.78 + 0.13 - v) * p[21];
		}
	}
}
