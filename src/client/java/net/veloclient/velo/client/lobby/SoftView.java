package net.veloclient.velo.client.lobby;

import java.util.stream.IntStream;

/**
 * The lobby for every Minecraft before 26.x: a small CPU ray caster over one stored {@link SceneData}. No game types,
 * so it runs on any thread; the caller turns the pixels into a texture. Blocks are flat cubes in their map colour,
 * lit by the stored sky and block light plus the style's sun (with shadows), fogged into the style's sky.
 * The far ring is a height field. Render time is a few tens of milliseconds on a worker pool.
 */
final class SoftView {

	static final int W = 384, H = 216;

	/** What the game says about each palette entry: its colour (0xRRGGBB) and whether rays stop at it. */
	record Palette(int[] color, boolean[] solid, boolean[] fluid) {
	}

	// elevation, azimuth (degrees), sun strength, sun colour, ambient colour, ambient floor, horizon, zenith, haze start / full, lamp colour, lamp strength, stars, shadows
	record Look(float elevation, float azimuth, float sun, float[] sunColor, float[] ambient, float ambientMin, float[] horizon, float[] zenith,
			float hazeStart, float hazeFull, float[] lamp, float lampStrength, float stars, boolean shadows) {
	}

	private static final Look CLEAR = new Look(52, -35, 0.85f, new float[] {1.0f, 0.96f, 0.86f}, new float[] {0.60f, 0.70f, 0.88f}, 0.12f,
			new float[] {0.74f, 0.85f, 0.97f}, new float[] {0.32f, 0.55f, 0.92f}, 70, 190, new float[] {1.0f, 0.82f, 0.55f}, 0.35f, 0, true);
	private static final Look DUSK = new Look(7, 50, 1.1f, new float[] {1.0f, 0.55f, 0.25f}, new float[] {0.42f, 0.40f, 0.66f}, 0.10f,
			new float[] {0.98f, 0.55f, 0.32f}, new float[] {0.12f, 0.16f, 0.38f}, 50, 175, new float[] {1.0f, 0.72f, 0.40f}, 1.0f, 0.4f, true);
	private static final Look MISTY = new Look(60, 0, 0.25f, new float[] {0.9f, 0.92f, 1.0f}, new float[] {0.80f, 0.85f, 0.92f}, 0.20f,
			new float[] {0.70f, 0.76f, 0.80f}, new float[] {0.60f, 0.67f, 0.74f}, 6, 75, new float[] {1.0f, 0.82f, 0.55f}, 0.5f, 0, false);
	private static final Look NETHER = new Look(60, 0, 0, new float[] {1, 1, 1}, new float[] {1.0f, 0.75f, 0.65f}, 0.35f,
			new float[] {0.20f, 0.05f, 0.03f}, new float[] {0.20f, 0.05f, 0.03f}, 10, 110, new float[] {1.0f, 0.8f, 0.5f}, 0.9f, 0, false);
	private static final Look END = new Look(60, 30, 0.3f, new float[] {0.8f, 0.75f, 1.0f}, new float[] {0.70f, 0.65f, 0.85f}, 0.30f,
			new float[] {0.05f, 0.03f, 0.09f}, new float[] {0.04f, 0.03f, 0.07f}, 60, 200, new float[] {1.0f, 0.8f, 0.5f}, 0.8f, 0, false);

	static Look look(int style, int dimension) {
		return dimension == SceneData.NETHER ? NETHER : dimension == SceneData.END ? END : style == 2 ? DUSK : style == 3 ? MISTY : CLEAR;
	}

	private static final int S = SceneData.SIZE, HT = SceneData.HEIGHT;
	private static final int NEAR_STEPS = 420, FAR_STEPS = 330, SHADOW_STEPS = 40;
	private static final float PRECISION = 1e-4f;

	private final SceneData d;
	private final Palette palette;
	private final long born = System.nanoTime();

	SoftView(SceneData data, Palette palette) {
		this.d = data;
		this.palette = palette;
	}

	float age() {
		return (System.nanoTime() - born) / 1e9f;
	}

	String name() {
		return d.name;
	}

	/** One picture. {@code shift}: -1..1, moves the subject sideways to make room for the menu. */
	int[] render(int style, float seconds, float shift) {
		final Look look = look(style, d.dimension);
		final int[] out = new int[W * H];
		final double yaw = Math.toRadians(d.yaw) + Math.sin(seconds * 0.11) * 0.16;
		final double fx = -Math.sin(yaw), fz = Math.cos(yaw);
		final double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
		final double pitch = -0.07 + Math.sin(seconds * 0.17) * 0.015;
		final double cp = Math.cos(pitch), sp = Math.sin(pitch);
		// the camera stands a few blocks behind the player and a little to the side
		double side = Math.sin(seconds * 0.09) * 1.6;
		double cx = d.x - fx * 4.8 + rx * side, cz = d.z - fz * 4.8 + rz * side, cy = d.y + 1.95;
		cx = Math.max(1.2, Math.min(S - 1.2, cx));
		cz = Math.max(1.2, Math.min(S - 1.2, cz));
		for (int i = 0; i < 8 && solidAt((int) Math.floor(cx), (int) Math.floor(cy), (int) Math.floor(cz)); i++) {
			cy += 1;
		}
		final double ox = cx, oy = Math.min(cy, HT - 1.5), oz = cz;
		final double tanX = Math.tan(Math.toRadians(34)), tanY = tanX * H / W;
		final float[] sun = sunDirection(look, d.yaw);
		IntStream.range(0, H).parallel().forEach(py -> {
			for (int px = 0; px < W; px++) {
				double u = ((px + 0.5) / W * 2 - 1) * tanX + shift * 0.28 * tanX;
				double v = (1 - (py + 0.5) / H * 2) * tanY;
				// forward tilted by the pitch, plus right and up
				double dx = fx * cp + rx * u, dz = fz * cp + rz * u;
				double dy = sp + cp * v;
				dx += -fx * sp * v;
				dz += -fz * sp * v;
				double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
				out[py * W + px] = trace(look, sun, ox, oy, oz, dx / len, dy / len, dz / len, seconds);
			}
		});
		return out;
	}

	static float[] sunDirection(Look look, float yaw) {
		double elevation = Math.toRadians(look.elevation()), turn = Math.toRadians(yaw + look.azimuth());
		float flat = (float) Math.cos(elevation);
		return new float[] {(float) -Math.sin(turn) * flat, (float) Math.sin(elevation), (float) Math.cos(turn) * flat};
	}

	private boolean solidAt(int x, int y, int z) {
		if (!SceneData.inside(x, y, z)) {
			return false;
		}
		int p = d.blocks[SceneData.index(x, y, z)];
		return palette.solid()[p] || palette.fluid()[p];
	}

	// ---- one ray ----

	private int trace(Look look, float[] sun, double ox, double oy, double oz, double dx, double dy, double dz, float seconds) {
		// near area: voxel walk
		int x = (int) Math.floor(ox), y = (int) Math.floor(oy), z = (int) Math.floor(oz);
		int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
		double ix = Math.abs(dx) < PRECISION ? 1e30 : 1 / Math.abs(dx), iy = Math.abs(dy) < PRECISION ? 1e30 : 1 / Math.abs(dy), iz = Math.abs(dz) < PRECISION ? 1e30 : 1 / Math.abs(dz);
		double tx = (dx > 0 ? x + 1 - ox : ox - x) * ix, ty = (dy > 0 ? y + 1 - oy : oy - y) * iy, tz = (dz > 0 ? z + 1 - oz : oz - z) * iz;
		double t = 0;
		int axis = 1;
		boolean outside = false;
		for (int i = 0; i < NEAR_STEPS; i++) {
			if (tx < ty && tx < tz) {
				t = tx;
				tx += ix;
				x += sx;
				axis = 0;
			} else if (ty < tz) {
				t = ty;
				ty += iy;
				y += sy;
				axis = 1;
			} else {
				t = tz;
				tz += iz;
				z += sz;
				axis = 2;
			}
			if (!SceneData.inside(x, y, z)) {
				outside = true;
				break;
			}
			int p = d.blocks[SceneData.index(x, y, z)];
			if (p != 0 && (palette.solid()[p] || palette.fluid()[p])) {
				int nx = x - (axis == 0 ? sx : 0), ny = y - (axis == 1 ? sy : 0), nz = z - (axis == 2 ? sz : 0);
				int light = SceneData.inside(nx, ny, nz) ? d.light[SceneData.index(nx, ny, nz)] & 255 : 0xF;
				float[] n = {axis == 0 ? -sx : 0, axis == 1 ? -sy : 0, axis == 2 ? -sz : 0};
				double hx = ox + dx * t, hy = oy + dy * t, hz = oz + dz * t;
				int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
				h ^= h >>> 15;
				int rgb = palette.color()[p], k = 244 + (h & 7); // a few percent of variation keeps flat colours from looking dead
				rgb = Math.min(255, (rgb >> 16 & 255) * k / 250) << 16 | Math.min(255, (rgb >> 8 & 255) * k / 250) << 8 | Math.min(255, (rgb & 255) * k / 250);
				return shade(look, sun, rgb, palette.fluid()[p], n, light & 15, light >> 4, hx, hy, hz, t, dx, dy, dz, true, seconds);
			}
		}
		if (outside && !(dy > 0 && y >= HT) && !(dy < 0 && y < 0)) {
			int far = far(look, sun, ox, oy, oz, dx, dy, dz, t, seconds);
			if (far != 0) {
				return far;
			}
		}
		return sky(look, sun, dx, dy, dz, seconds);
	}

	// the far ring as a height field, walked in 2-block cells
	private int far(Look look, float[] sun, double ox, double oy, double oz, double dx, double dy, double dz, double t0, float seconds) {
		int cs = SceneData.CELL;
		double px = ox + dx * t0, pz = oz + dz * t0;
		double ex = (px - SceneData.FAR_START) / cs, ez = (pz - SceneData.FAR_START) / cs;
		int cx = (int) Math.floor(ex), cz = (int) Math.floor(ez);
		int sx = dx > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
		double hx = Math.hypot(dx, dz);
		if (hx < 1e-6) {
			return 0;
		}
		// distance along the ray (3D) per cell edge crossed
		double ix = Math.abs(dx) < PRECISION ? 1e30 : cs / Math.abs(dx), iz = Math.abs(dz) < PRECISION ? 1e30 : cs / Math.abs(dz);
		double tx = t0 + ((dx > 0 ? cx + 1 - ex : ex - cx) * cs) / Math.max(Math.abs(dx), 1e-9);
		double tz = t0 + ((dz > 0 ? cz + 1 - ez : ez - cz) * cs) / Math.max(Math.abs(dz), 1e-9);
		double tIn = t0;
		boolean lastX = true;
		for (int i = 0; i < FAR_STEPS; i++) {
			if (cx < 0 || cz < 0 || cx >= SceneData.FAR || cz >= SceneData.FAR) {
				return 0;
			}
			double tOut = Math.min(tx, tz);
			int cell = cz * SceneData.FAR + cx;
			short h = d.farY[cell];
			if (h != SceneData.NO_HEIGHT) {
				double top = h + 1;
				double yIn = oy + dy * tIn, yOut = oy + dy * tOut;
				if (Math.min(yIn, yOut) <= top) {
					boolean fromTop = yIn > top;
					double th = fromTop ? (top - oy) / dy : tIn;
					int p = d.farBlock[cell];
					float[] n = fromTop ? new float[] {0, 1, 0} : lastX ? new float[] {-sx, 0, 0} : new float[] {0, 0, -sz};
					return shade(look, sun, palette.color()[p], palette.fluid()[p], n, 15, 0, ox + dx * th, oy + dy * th, oz + dz * th, th, dx, dy, dz, false, seconds);
				}
			}
			if (tx < tz) {
				tIn = tx;
				tx += ix;
				cx += sx;
				lastX = true;
			} else {
				tIn = tz;
				tz += iz;
				cz += sz;
				lastX = false;
			}
			if (oy + dy * tIn > HT + 160 && dy > 0) {
				return 0;
			}
		}
		return 0;
	}

	private int shade(Look look, float[] sun, int rgb, boolean water, float[] n, int sky, int block, double hx, double hy, double hz, double t,
			double dx, double dy, double dz, boolean near, float seconds) {
		float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
		float skyF = sky / 15f, blockF = block / 15f;
		float face = n[1] > 0 ? 1.0f : n[1] < 0 ? 0.55f : n[0] != 0 ? 0.82f : 0.70f;
		float lit = (float) Math.max(0, n[0] * sun[0] + n[1] * sun[1] + n[2] * sun[2]);
		float direct = look.sun() * lit;
		if (direct > 0.01f && look.shadows() && near && shadowed(hx + n[0] * 0.02, hy + n[1] * 0.02, hz + n[2] * 0.02, sun)) {
			direct = 0;
		}
		direct *= skyF > 0.9f ? 1 : skyF * skyF;
		float[] amb = look.ambient();
		float ambient = Math.max(look.ambientMin(), skyF) * face;
		float lr = amb[0] * ambient + look.sunColor()[0] * direct, lg = amb[1] * ambient + look.sunColor()[1] * direct, lb = amb[2] * ambient + look.sunColor()[2] * direct;
		float[] lamp = look.lamp();
		float glow = blockF * blockF * look.lampStrength();
		lr += lamp[0] * glow;
		lg += lamp[1] * glow;
		lb += lamp[2] * glow;
		r *= lr;
		g *= lg;
		b *= lb;
		if (water && n[1] > 0) {
			// a sheen of the sky on the surface
			float[] h = look.horizon();
			float mix = 0.35f;
			r = r * (1 - mix) + h[0] * mix;
			g = g * (1 - mix) + h[1] * mix;
			b = b * (1 - mix) + h[2] * mix;
		}
		// haze into the sky
		float haze = smooth((float) t, look.hazeStart(), look.hazeFull());
		int skyColor = sky(look, sun, dx, Math.max(dy, 0.02), dz, seconds);
		r = r * (1 - haze) + (skyColor >> 16 & 255) / 255f * haze;
		g = g * (1 - haze) + (skyColor >> 8 & 255) / 255f * haze;
		b = b * (1 - haze) + (skyColor & 255) / 255f * haze;
		return pack(r, g, b);
	}

	private boolean shadowed(double x, double y, double z, float[] sun) {
		int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
		double dx = sun[0], dy = sun[1], dz = sun[2];
		int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
		double ix = Math.abs(dx) < PRECISION ? 1e30 : 1 / Math.abs(dx), iy = Math.abs(dy) < PRECISION ? 1e30 : 1 / Math.abs(dy), iz = Math.abs(dz) < PRECISION ? 1e30 : 1 / Math.abs(dz);
		double tx = (dx > 0 ? cx + 1 - x : x - cx) * ix, ty = (dy > 0 ? cy + 1 - y : y - cy) * iy, tz = (dz > 0 ? cz + 1 - z : z - cz) * iz;
		for (int i = 0; i < SHADOW_STEPS; i++) {
			if (tx < ty && tx < tz) {
				tx += ix;
				cx += sx;
			} else if (ty < tz) {
				ty += iy;
				cy += sy;
			} else {
				tz += iz;
				cz += sz;
			}
			if (cy >= HT || !SceneData.inside(cx, Math.max(cy, 0), cz)) {
				return false;
			}
			if (solidAt(cx, cy, cz)) {
				return true;
			}
		}
		return false;
	}

	private int sky(Look look, float[] sun, double dx, double dy, double dz, float seconds) {
		float up = (float) Math.max(0, dy);
		float k = (float) Math.pow(up, 0.55);
		float[] h = look.horizon(), z = look.zenith();
		float r = h[0] + (z[0] - h[0]) * k, g = h[1] + (z[1] - h[1]) * k, b = h[2] + (z[2] - h[2]) * k;
		float dot = (float) (dx * sun[0] + dy * sun[1] + dz * sun[2]);
		if (look.sun() > 0) {
			float halo = (float) Math.pow(Math.max(0, dot), 9) * 0.35f;
			float[] c = look.sunColor();
			r += c[0] * halo;
			g += c[1] * halo;
			b += c[2] * halo;
			if (dot > 0.9985f) {
				r = c[0] * 1.5f;
				g = c[1] * 1.5f;
				b = c[2] * 1.5f;
			}
		}
		if (look.stars() > 0 && dy > 0.12) {
			int sxi = (int) Math.floor(dx / Math.max(dy, 0.1) * 160), szi = (int) Math.floor(dz / Math.max(dy, 0.1) * 160);
			int hash = sxi * 73856093 ^ szi * 19349663;
			hash ^= hash >>> 13;
			hash *= 0x5bd1e995;
			if ((hash & 0x7F) == 0) {
				float tw = look.stars() * (0.5f + 0.5f * (float) Math.sin(seconds * 2 + hash));
				r += tw;
				g += tw;
				b += tw;
			}
		}
		return pack(r, g, b);
	}

	private static float smooth(float v, float a, float b) {
		float t = Math.max(0, Math.min(1, (v - a) / (b - a)));
		return t * t * (3 - 2 * t);
	}

	private static int pack(float r, float g, float b) {
		int ri = Math.max(0, Math.min(255, Math.round(r * 255))), gi = Math.max(0, Math.min(255, Math.round(g * 255))), bi = Math.max(0, Math.min(255, Math.round(b * 255)));
		return 0xFF000000 | ri << 16 | gi << 8 | bi;
	}
}
