package net.veloclient.velo.client.lobby;

import java.util.stream.IntStream;

/**
 * The lobby for every Minecraft before 26.x: a small CPU ray caster over one stored {@link SceneData}. No game types,
 * so it runs on any thread; the caller turns the pixels into a texture. Blocks are textured cubes (plants: two
 * crossed planes), * lit by the stored sky and block light plus the style's sun (with shadows), fogged into the style's sky.
 * The far ring is a height field. Render time is a few tens of milliseconds on a worker pool.
 */
final class SoftView {

	static final int W = 640, H = 360;

	/** Square textures (ARGB, already tinted). {@code cross}: a plant, two upright planes instead of a cube. */
	record Tex(int[] top, int[] side, int[] bottom, boolean cross) {
	}

	/** What the game says about each palette entry: its colour (0xRRGGBB), whether rays stop at it and its textures. */
	record Palette(int[] color, boolean[] solid, boolean[] fluid, Tex[] tex) {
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
	/** The camera of the last picture: eye, target, shift. */
	float[] lastCamera;
	// the intro: nothing further from your feet than this exists yet
	private float reveal = 1e9f;

	SoftView(SceneData data, Palette palette) {
		this.d = data;
		this.palette = palette;
	}

	float age() {
		return (System.nanoTime() - born) / 1e9f;
	}

	SceneData data() {
		return d;
	}

	String name() {
		return d.name;
	}

	/** The player's skin, 64 x 64 ARGB. */
	record Skin(int[] argb, boolean slim) {
	}

	/** One picture. {@code skin} may be null; {@code presence}: how much of the player is there. {@code shift}: -1..1, moves the subject sideways to make room for the menu. */
	int[] render(int style, float seconds, float shift, Skin skin, float presence) {
		reveal = Intro.radius();
		final Look look = look(style, d.dimension);
		final int[] out = new int[W * H];
		final float[] eye = new float[3], to = new float[3];
		LobbyPlayer.shot(d, this::fullAt, seconds, eye, to);
		lastCamera = new float[] {eye[0], Math.min(eye[1], HT - 1.5f), eye[2], to[0], to[1], to[2], shift};
		final double ox = eye[0], oy = Math.min(eye[1], HT - 1.5), oz = eye[2];
		double ax = to[0] - eye[0], ay = to[1] - eye[1], az = to[2] - eye[2], al = Math.sqrt(ax * ax + ay * ay + az * az), flat = Math.sqrt(ax * ax + az * az);
		final double[] f = {ax / al, ay / al, az / al}, r = {-az / flat, 0, ax / flat};
		final double[] up = {r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
		final double tanY = 0.384, tanX = tanY * W / H;
		final float[] sun = sunDirection(look, d.yaw);
		final float[] depth = new float[W * H];
		IntStream.range(0, H).parallel().forEach(py -> {
			double[] hit = new double[1];
			for (int px = 0; px < W; px++) {
				double u = ((px + 0.5) / W * 2 - 1 - shift) * tanX;
				double v = (1 - (py + 0.5) / H * 2) * tanY;
				double dx = f[0] + r[0] * u + up[0] * v, dy = f[1] + up[1] * v, dz = f[2] + r[2] * u + up[2] * v;
				double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
				hit[0] = Double.MAX_VALUE;
				out[py * W + px] = trace(look, sun, ox, oy, oz, dx / len, dy / len, dz / len, seconds, hit);
				depth[py * W + px] = (float) hit[0];
			}
		});
		// silhouettes (horizon, block edges against the sky): four rays there instead of one, or they upscale as stairs
		final int[] one = out.clone();
		IntStream.range(0, H).parallel().forEach(py -> {
			double[] hit = new double[1];
			for (int px = 0; px < W; px++) {
				int i = py * W + px;
				// texture detail differs everywhere: only where the distance jumps too is it an edge
				if (!(px + 1 < W && edge(one, depth, i, i + 1) || px > 0 && edge(one, depth, i, i - 1)
						|| py + 1 < H && edge(one, depth, i, i + W) || py > 0 && edge(one, depth, i, i - W))) {
					continue;
				}
				int red = 0, green = 0, blue = 0;
				for (int k = 0; k < 4; k++) {
					double u = ((px + 0.25 + 0.5 * (k & 1)) / W * 2 - 1 - shift) * tanX;
					double v = (1 - (py + 0.25 + 0.5 * (k >> 1)) / H * 2) * tanY;
					double dx = f[0] + r[0] * u + up[0] * v, dy = f[1] + up[1] * v, dz = f[2] + r[2] * u + up[2] * v;
					double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
					hit[0] = Double.MAX_VALUE;
					int c = trace(look, sun, ox, oy, oz, dx / len, dy / len, dz / len, seconds, hit);
					red += c >> 16 & 255;
					green += c >> 8 & 255;
					blue += c & 255;
				}
				out[i] = one[i] & 0xFF000000 | red / 4 << 16 | green / 4 << 8 | blue / 4;
			}
		});
		if (skin != null && presence > 0) {
			player(look, sun, out, depth, new double[] {ox, oy, oz}, f, r, up, tanX, tanY, shift, LobbyPlayer.placed(d, skin.slim(), seconds, presence), skin.argb());
		}
		return out;
	}

	private static boolean differs(int a, int b) {
		return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) > 20;
	}

	private static boolean edge(int[] color, float[] depth, int a, int b) {
		return Math.abs(depth[a] - depth[b]) > 1.2f && differs(color[a], color[b]);
	}

	boolean fullAt(int x, int y, int z) {
		if (!SceneData.inside(x, y, z)) {
			return false;
		}
		return palette.solid()[d.blocks[SceneData.index(x, y, z)]];
	}

	// the figure's quads, each pixel inside one's outline met by its ray, in front of the blocks
	private void player(Look look, float[] sun, int[] out, float[] depth, double[] o, double[] f, double[] r, double[] up, double tanX, double tanY,
			float shift, float[] v, int[] skin) {
		int hx = Math.max(0, Math.min(S - 1, (int) d.x)), hy = Math.max(0, Math.min(HT - 1, (int) (d.y + 1.5f))), hz = Math.max(0, Math.min(S - 1, (int) d.z));
		int light = d.light[SceneData.index(hx, hy, hz)] & 255;
		float skyF = (light & 15) / 15f, blockF = (light >> 4) / 15f;
		float glow = blockF * blockF * look.lampStrength();
		for (int q = 0; q < LobbyPlayer.QUADS; q++) {
			int a = q * 4 * LobbyPlayer.FLOATS, b = a + LobbyPlayer.FLOATS, c = a + 3 * LobbyPlayer.FLOATS;
			double[] e1 = {v[b] - v[a], v[b + 1] - v[a + 1], v[b + 2] - v[a + 2]}, e2 = {v[c] - v[a], v[c + 1] - v[a + 1], v[c + 2] - v[a + 2]};
			double[] n = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
			if (n[0] * n[0] + n[1] * n[1] + n[2] * n[2] < 1e-10) {
				continue; // not there yet
			}
			double minX = W, maxX = 0, minY = H, maxY = 0;
			for (int k = 0; k < 4; k++) {
				int at = a + k * LobbyPlayer.FLOATS;
				double px = v[at] - o[0], py = v[at + 1] - o[1];
				double pz = v[at + 2] - o[2];
				double zc = Math.max(0.05, px * f[0] + py * f[1] + pz * f[2]);
				double sx = ((px * r[0] + pz * r[2]) / zc / tanX + shift + 1) / 2 * W;
				double sy = (1 - (px * up[0] + py * up[1] + pz * up[2]) / zc / tanY) / 2 * H;
				minX = Math.min(minX, sx);
				maxX = Math.max(maxX, sx);
				minY = Math.min(minY, sy);
				maxY = Math.max(maxY, sy);
			}
			float nx = v[a + 5], ny = v[a + 6], nz = v[a + 7];
			float direct = look.sun() * Math.max(0, nx * sun[0] + ny * sun[1] + nz * sun[2]) * skyF * skyF;
			float ambient = Math.max(look.ambientMin(), skyF) * (0.82f + 0.18f * ny);
			float lr = look.ambient()[0] * ambient + look.sunColor()[0] * direct + look.lamp()[0] * glow;
			float lg = look.ambient()[1] * ambient + look.sunColor()[1] * direct + look.lamp()[1] * glow;
			float lb = look.ambient()[2] * ambient + look.sunColor()[2] * direct + look.lamp()[2] * glow;
			double e11 = e1[0] * e1[0] + e1[1] * e1[1] + e1[2] * e1[2], e22 = e2[0] * e2[0] + e2[1] * e2[1] + e2[2] * e2[2];
			double[] w = {v[a] - o[0], v[a + 1] - o[1], v[a + 2] - o[2]};
			double wn = w[0] * n[0] + w[1] * n[1] + w[2] * n[2];
			for (int py = Math.max(0, (int) minY); py <= Math.min(H - 1, (int) maxY); py++) {
				for (int px = Math.max(0, (int) minX); px <= Math.min(W - 1, (int) maxX); px++) {
					double u = ((px + 0.5) / W * 2 - 1 - shift) * tanX, vv = (1 - (py + 0.5) / H * 2) * tanY;
					double dx = f[0] + r[0] * u + up[0] * vv, dy = f[1] + up[1] * vv, dz = f[2] + r[2] * u + up[2] * vv;
					double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
					dx /= len;
					dy /= len;
					dz /= len;
					double dn = dx * n[0] + dy * n[1] + dz * n[2];
					if (Math.abs(dn) < 1e-9) {
						continue;
					}
					double t = wn / dn;
					int i = py * W + px;
					if (t <= 0 || t >= depth[i]) {
						continue;
					}
					double qx = dx * t - w[0], qy = dy * t - w[1], qz = dz * t - w[2];
					double s1 = (qx * e1[0] + qy * e1[1] + qz * e1[2]) / e11, s2 = (qx * e2[0] + qy * e2[1] + qz * e2[2]) / e22;
					if (s1 < 0 || s1 > 1 || s2 < 0 || s2 > 1) {
						continue;
					}
					int tx = Math.max(0, Math.min(63, (int) ((v[a + 3] + (v[b + 3] - v[a + 3]) * s1) * 64)));
					int ty = Math.max(0, Math.min(63, (int) ((v[a + 4] + (v[c + 4] - v[a + 4]) * s2) * 64)));
					int rgb = skin[ty * 64 + tx];
					if (rgb >>> 24 < 128) {
						continue;
					}
					depth[i] = (float) t;
					out[i] = pack((rgb >> 16 & 255) / 255f * lr, (rgb >> 8 & 255) / 255f * lg, (rgb & 255) / 255f * lb);
				}
			}
		}
	}

	static float[] sunDirection(Look look, float yaw) {
		double elevation = Math.toRadians(look.elevation()), turn = Math.toRadians(yaw + look.azimuth());
		float flat = (float) Math.cos(elevation);
		return new float[] {(float) -Math.sin(turn) * flat, (float) Math.sin(elevation), (float) Math.cos(turn) * flat};
	}

	boolean solidAt(int x, int y, int z) {
		if (!SceneData.inside(x, y, z)) {
			return false;
		}
		int p = d.blocks[SceneData.index(x, y, z)];
		return palette.solid()[p] || palette.fluid()[p];
	}

	// ---- one ray ----

	private int trace(Look look, float[] sun, double ox, double oy, double oz, double dx, double dy, double dz, float seconds, double[] hit) {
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
			double from = 0;
			if (reveal < 1e8f) {
				double ax = x + 0.5 - d.x, ay = y + 0.5 - d.y, az = z + 0.5 - d.z;
				// block by block: each one has its own moment
				int k = x * 73856093 ^ y * 19349663 ^ z * 83492791;
				from = Math.sqrt(ax * ax + ay * ay + az * az) + 7 * ((k >>> 8 & 255) / 255.0);
			}
			Tex tex = palette.tex()[p];
			if (p != 0 && from <= reveal && tex != null && tex.cross()) {
				int light = d.light[SceneData.index(x, y, z)] & 255;
				int found = plant(tex.side(), x, y, z, ox, oy, oz, dx, dy, dz, hit);
				if (found != 0) {
					double at = hit[0];
					float[] flat = {0, 1, 0};
					return front(shade(look, sun, found, false, flat, light & 15, light >> 4, ox + dx * at, oy + dy * at, oz + dz * at, at, dx, dy, dz, false, seconds), from);
				}
				continue;
			}
			if (p != 0 && from <= reveal && (palette.solid()[p] || palette.fluid()[p])) {
				int nx = x - (axis == 0 ? sx : 0), ny = y - (axis == 1 ? sy : 0), nz = z - (axis == 2 ? sz : 0);
				int light = SceneData.inside(nx, ny, nz) ? d.light[SceneData.index(nx, ny, nz)] & 255 : 0xF;
				float[] n = {axis == 0 ? -sx : 0, axis == 1 ? -sy : 0, axis == 2 ? -sz : 0};
				double hx = ox + dx * t, hy = oy + dy * t, hz = oz + dz * t;
				int rgb = palette.color()[p];
				if (tex != null) {
					int[] face = axis != 1 ? tex.side() : sy < 0 ? tex.top() : tex.bottom();
					// far away one texel would be picked at random per pixel: the mean is steadier
					if (t < 30 || palette.fluid()[p]) {
						double u = axis == 0 ? hz : hx, v = axis == 1 ? hz : 1 - (hy - Math.floor(hy));
						int texel = sample(face, u - Math.floor(u), v - Math.floor(v));
						if (texel >>> 24 < 128 && !palette.fluid()[p]) {
							continue; // a hole in leaves or glass: the ray goes on
						}
						rgb = texel & 0xFFFFFF;
					} else {
						rgb = average(face);
					}
				}
				hit[0] = t;
				return front(shade(look, sun, rgb, palette.fluid()[p], n, light & 15, light >> 4, hx, hy, hz, t, dx, dy, dz, true, seconds), from);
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

	private static int sample(int[] texture, double u, double v) {
		int n = (int) Math.sqrt(texture.length);
		return texture[Math.min(n - 1, (int) (v * n)) * n + Math.min(n - 1, (int) (u * n))];
	}

	// the nearer of a plant's two crossed planes inside its block, 0 when the ray passes between the leaves
	private int plant(int[] texture, int x, int y, int z, double ox, double oy, double oz, double dx, double dy, double dz, double[] hit) {
		double lx = ox - x, lz = oz - z;
		double first = Math.abs(dx - dz) < PRECISION ? -1 : (lz - lx) / (dx - dz);
		double second = Math.abs(dx + dz) < PRECISION ? -1 : (1 - lx - lz) / (dx + dz);
		int out = 0;
		double nearest = Double.MAX_VALUE;
		for (double t : new double[] {first, second}) {
			// none right in front of the lens
			if (t < 3.5 || t >= nearest) {
				continue;
			}
			double u = lx + dx * t, w = lz + dz * t, v = oy + dy * t - y;
			if (u < 0 || u >= 1 || w < 0 || w >= 1 || v < 0 || v >= 1) {
				continue;
			}
			int texel = sample(texture, u, Math.min(0.999, 1 - v));
			if (texel >>> 24 >= 128) {
				nearest = t;
				out = 0xFF000000 | texel;
			}
		}
		if (out != 0) {
			hit[0] = nearest;
		}
		return out;
	}

	// the edge of the world while it builds itself: the newest blocks are still bright
	private int front(int argb, double from) {
		float k = reveal < 1e8f ? (float) Math.max(0, 1 - (reveal - from) / 5) * 0.75f : 0;
		if (k <= 0) {
			return argb;
		}
		int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
		return argb & 0xFF000000 | r + (int) ((255 - r) * k) << 16 | g + (int) ((255 - g) * k) << 8 | b + (int) ((255 - b) * k);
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
			double from = reveal < 1e8f ? Math.hypot(SceneData.FAR_START + (cx + 0.5) * cs - d.x, SceneData.FAR_START + (cz + 0.5) * cs - d.z) : 0;
			if (h != SceneData.NO_HEIGHT && from <= reveal) {
				double top = h + 1;
				double yIn = oy + dy * tIn, yOut = oy + dy * tOut;
				if (Math.min(yIn, yOut) <= top) {
					boolean fromTop = yIn > top;
					double th = fromTop ? (top - oy) / dy : tIn;
					int p = d.farBlock[cell];
					float[] n = fromTop ? new float[] {0, 1, 0} : lastX ? new float[] {-sx, 0, 0} : new float[] {0, 0, -sz};
					return front(shade(look, sun, palette.color()[p], palette.fluid()[p], n, 15, 0, ox + dx * th, oy + dy * th, oz + dz * th, th, dx, dy, dz, false, seconds), from);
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

	/** The mean of the opaque texels, 0xRRGGBB: what the texture looks like from far away. */
	static int average(int[] argb) {
		long r = 0, g = 0, b = 0;
		int count = 0;
		for (int c : argb) {
			if (c >>> 24 >= 128) {
				r += c >> 16 & 255;
				g += c >> 8 & 255;
				b += c & 255;
				count++;
			}
		}
		return count == 0 ? 0 : (int) (r / count) << 16 | (int) (g / count) << 8 | (int) (b / count);
	}
}
