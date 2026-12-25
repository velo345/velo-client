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
		int[] near = {14, 14, 14, 18, 18, 18, 22, 22, 18, 14, 14, 10, 10, 14};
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

	private static int index(String id) {
		for (int i = 0; i < Transition.PARAMS.size(); i++) {
			if (Transition.PARAMS.get(i).id().equals(id)) {
				return i;
			}
		}
		throw new IllegalArgumentException(id);
	}

	private static final int FX = index("split");

	/** A transition at 0..1 between the two samples. */
	public static BufferedImage transition(Transition t, double progress) {
		double[] p = t.sample(progress);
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
				double m = wipe == 0 ? p[1] : clamp((p[1] * (1 + edge) - clamp(shape(wipe, u, v, x, y, p[3], Math.max(1, p[4])))) / edge);
				sum[0] = sum[1] = sum[2] = 0;
				if (m < 0.999) {
					side(pics[0], p, 5, u, v, x, y, mirror, sp, whip, dx, dy, 1 - m, sum);
				}
				if (m > 0.001) {
					side(pics[1], p, 12, u, v, x, y, mirror, sp, whip, dx, dy, m, sum);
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
		double blur = p[at + 4];
		int n = blur > 0.003 || whip > 0.003 ? 8 : 1;
		double jitter = n == 1 ? 0 : hash(px, py) - 0.5;
		double light = p[at + 5] * weight / n;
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
