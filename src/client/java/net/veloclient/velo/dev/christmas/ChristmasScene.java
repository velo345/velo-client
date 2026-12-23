package net.veloclient.velo.dev.christmas;

import net.veloclient.velo.client.pvp.PvpCompat;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Christmas Mode draws this frame, as quads of one palette texture: fake snow on the ground, snowfall, wrapped chests
 * (all rebuilt only when you've moved or every second or so) and the armor-stand models (animated at up to 120 Hz).
 */
final class ChristmasScene {

	private ChristmasScene() {
	}

	static final int TREE = 1, SNOWMAN = 2, SANTA = 3, REINDEER = 4, SLEIGH = 5;
	private static final float SNOW_HEIGHT = 0.125f;
	private static final int CHEST_RANGE = 14;

	/** Cached ground geometry, relative to (staticX, 0, staticZ). */
	static final ChristmasGeo ground = new ChristmasGeo();
	static int staticX;
	static int staticZ;
	// Animated models use a fixed origin between pose updates. Flakes follow the camera each frame.
	private static double originX, originY, originZ;
	static float offsetX, offsetY, offsetZ;
	private static long poseTime;
	private static int modelSize;
	static final ChristmasGeo lit = new ChristmasGeo();
	static final ChristmasGeo glow = new ChristmasGeo();

	private static ChristmasWorld.Snapshot snap;
	private static long scanNanos;
	private static long standNanos;
	private static List<ChristmasWorld.Stand> stands = List.of();
	private static volatile Map<Object, Integer> kinds = new IdentityHashMap<>();
	private static boolean lastSnow, lastGifts;
	private static int lastRadius;
	private static long lastFrame;

	/** The model a named armor stand becomes (0 = none); read by the hide mixin on every entity check. */
	static int kindOf(Object entity) {
		Integer k = kinds.get(entity);
		return k == null ? 0 : k;
	}

	static void reset() {
		snap = null;
		stands = List.of();
		kinds = new IdentityHashMap<>();
		ground.clear();
		lit.clear();
		glow.clear();
		modelSize = 0;
		poseTime = standNanos = 0;
	}

	static int kindForName(String name) {
		if (name == null) {
			return SNOWMAN;
		}
		return switch (name.trim().toLowerCase(java.util.Locale.ROOT)) {
			case "christmas", "weihnachtsbaum", "tree" -> TREE;
			case "santa", "weihnachtsmann", "nikolaus", "santa claus" -> SANTA;
			case "reindeer", "rentier", "rudolph", "rudolf" -> REINDEER;
			case "sleigh", "schlitten", "weihnachtsschlitten" -> SLEIGH;
			default -> SNOWMAN;
		};
	}

	/** Rebuilds what changed and this frame's moving parts. Returns false when there is nothing to draw. */
	static boolean update(ChristmasModule m) {
		if (!ChristmasWorld.loaded()) {
			reset();
			return false;
		}
		double[] cam = PvpCompat.cameraPos();
		long now = System.nanoTime();
		int bx = (int) Math.floor(cam[0]);
		int bz = (int) Math.floor(cam[2]);
		boolean wantGround = m.snow || m.gifts;
		if (!wantGround) {
			ground.clear();
			snap = null;
		} else {
			boolean moved = snap == null || Math.abs(bx - snap.cx) > 3 || Math.abs(bz - snap.cz) > 3;
			boolean changed = lastSnow != m.snow || lastGifts != m.gifts || lastRadius != m.radius;
			if (moved || changed || now - scanNanos > 1_500_000_000L) {
				scanNanos = now;
				lastSnow = m.snow;
				lastGifts = m.gifts;
				lastRadius = m.radius;
				snap = ChristmasWorld.scan(bx, bz, m.radius, (int) Math.floor(cam[1]), m.gifts ? CHEST_RANGE : -1);
				buildGround(m, snap);
			}
		}
		if (m.stands && (standNanos == 0 || now - standNanos > 300_000_000L)) {
			poseTime = 0;
			standNanos = now;
			stands = ChristmasWorld.armorStands();
			Map<Object, Integer> next = new IdentityHashMap<>();
			for (ChristmasWorld.Stand s : stands) {
				next.put(s.entity(), kindForName(s.name()));
			}
			kinds = next;
		} else if (!m.stands && !kinds.isEmpty()) {
			kinds = new IdentityHashMap<>();
			stands = List.of();
		}
		float t = (float) ((now / 1_000_000L % 3_600_000L) / 1000.0);
		if (!m.stands || poseTime == 0 || now - poseTime >= 8_333_333L) {
			poseTime = m.stands ? now : 0;
			originX = cam[0];
			originY = cam[1];
			originZ = cam[2];
			lit.clear();
			glow.clear();
			for (ChristmasWorld.Stand s : stands) {
				double[] p = ChristmasWorld.pos(s.entity());
				double dx = p[0] - cam[0], dy = p[1] - cam[1], dz = p[2] - cam[2];
				if (dx * dx + dz * dz > 96 * 96) {
					continue;
				}
				// the fake snow layer lies on the ground: stand on it, sunk in a little (the pot and the feet bed into it)
				float lift = 0;
				if (snap != null && m.snow) {
					int sx = (int) Math.floor(p[0]), sz = (int) Math.floor(p[2]);
					if (snap.inside(sx, sz) && snap.snow[snap.index(sx, sz)]) {
						lift = SNOW_HEIGHT - 0.07f;
					}
				}
				Matrix4f base = new Matrix4f().translate((float) dx, (float) dy + lift, (float) dz)
						.rotateY((float) Math.toRadians(-ChristmasWorld.yaw(s.entity())));
				int light = ChristmasWorld.light(p[0], p[1] + 1, p[2]);
				int seed = s.entity().hashCode();
				switch (kindOf(s.entity())) {
					case TREE -> tree(base, t, light, seed);
					case SANTA -> santa(base, t, light, seed);
					case REINDEER -> reindeer(base, t, light, seed);
					case SLEIGH -> sleigh(base, t, light, seed);
					default -> snowman(base, t, light, seed);
				}
			}
			modelSize = lit.size;
		}
		offsetX = (float) (originX - cam[0]);
		offsetY = (float) (originY - cam[1]);
		offsetZ = (float) (originZ - cam[2]);
		lit.size = modelSize;
		if (m.gifts && snap != null) {
			float dt = Math.min(0.1f, (now - lastFrame) / 1e9f);
			presents(snap, new double[] {originX, originY, originZ}, dt);
		}
		lastFrame = now;
		if (false && m.snowfall && snap != null) {
			flakes(m, snap, cam, t);
		}
		return ground.size > 0 || lit.size > 0 || glow.size > 0;
	}

	// ---------------------------------------------------------------- ground: snow and gifts

	private static void buildGround(ChristmasModule m, ChristmasWorld.Snapshot s) {
		ground.clear();
		staticX = s.cx;
		staticZ = s.cz;
		Matrix4f id = new Matrix4f();
		if (m.snow) {
			for (int z = s.cz - s.radius; z <= s.cz + s.radius; z++) {
				for (int x = s.cx - s.radius; x <= s.cx + s.radius; x++) {
					int i = s.index(x, z);
					if (!s.snow[i]) {
						continue;
					}
					int y = s.top[i] + 1;
					int light = s.light[i];
					float x0 = x - s.cx, z0 = z - s.cz;
					// Palette faces have constant UVs. Merge runs with identical lighting and exposed Z edges.
					int sides = 8 | zEdges(s, x, z, y);
					sides |= side(s, x - 1, z, y) ? 0 : 1;
					while (x < s.cx + s.radius) {
						int next = s.index(x + 1, z);
						if (!s.snow[next] || s.top[next] + 1 != y || s.light[next] != light
								|| zEdges(s, x + 1, z, y) != (sides & 48)) {
							break;
						}
						x++;
					}
					sides |= side(s, x + 1, z, y) ? 0 : 2;
					ground.box(id, x0, y, z0, x - s.cx + 1, y + SNOW_HEIGHT, z0 + 1, ChristmasGeo.SNOW, light, sides);
				}
			}
		}
	}

	private static final java.util.HashMap<Long, float[]> lids = new java.util.HashMap<>();

	/** Present chests, per frame: the body is still, the lid swings open on the chest's own hinge. */
	private static void presents(ChristmasWorld.Snapshot s, double[] cam, float dt) {
		java.util.HashSet<Long> seen = new java.util.HashSet<>();
		for (int[] c : s.chests) {
			long key = ((long) c[0] & 0x3FFFFFF) << 38 | ((long) c[2] & 0x3FFFFFF) << 12 | (c[1] & 0xFFF);
			seen.add(key);
			float[] st = lids.computeIfAbsent(key, k -> new float[] {0f, ChristmasWorld.chestYaw(c[0], c[1], c[2])});
			float target = ChristmasWorld.lid(c[0], c[1], c[2]);
			float d = target - st[0];
			st[0] += Math.abs(d) < 0.001f ? d : Math.signum(d) * Math.min(Math.abs(d), dt * 3.2f);
			float ox = (float) (c[0] + 0.5 - cam[0]), oy = (float) (c[1] - cam[1]), oz = (float) (c[2] + 0.5 - cam[2]);
			// local front is +z (the stand convention), the hinge is on the back edge
			Matrix4f base = new Matrix4f().translate(ox, oy, oz).rotateY((float) Math.toRadians(-st[1]));
			gift(base, st[0], c[3], c[0] * 31 + c[1] * 17 + c[2] * 7);
		}
		lids.keySet().retainAll(seen);
	}

	private static int zEdges(ChristmasWorld.Snapshot s, int x, int z, int y) {
		return (side(s, x, z - 1, y) ? 0 : 16) | (side(s, x, z + 1, y) ? 0 : 32);
	}

	private static boolean side(ChristmasWorld.Snapshot s, int x, int z, int y) {
		if (!s.inside(x, z)) {
			return true;
		}
		int i = s.index(x, z);
		return s.snow[i] && s.top[i] + 1 == y;
	}

	/** A chest wrapped as a present: paper over the whole chest (bigger than it, so it never shows through), ribbon, bow and a lid that opens. */
	private static void gift(Matrix4f base, float open, int light, int seed) {
		ChristmasGeo g = lit;
		int[] papers = {ChristmasGeo.RED, ChristmasGeo.BLUE, ChristmasGeo.GREEN2, ChristmasGeo.PURPLE};
		int[] ribbons = {ChristmasGeo.GOLD, ChristmasGeo.SILVER, ChristmasGeo.WHITE, ChristmasGeo.GOLD};
		int k = Math.floorMod(seed, papers.length);
		int paper = papers[k], ribbon = ribbons[k];
		float m = 0.03f;                    // margin over the real chest (inset 1/16)
		float lo = -0.5f + 0.0625f - m, hi = 0.5f - 0.0625f + m;
		float split = 0.5625f;              // the chest lid hinge height
		// body
		g.box(base, lo, -0.002f, lo, hi, split, hi, paper, light);
		g.box(base, -0.1f, -0.004f, lo - 0.006f, 0.1f, split + 0.002f, hi + 0.006f, ribbon, light);
		g.box(base, lo - 0.006f, -0.004f, -0.1f, hi + 0.006f, split + 0.002f, 0.1f, ribbon, light);
		// when open: a dark inside and a gift glow
		float eased = 1 - (1 - open) * (1 - open) * (1 - open);
		if (eased > 0.02f) {
			g.box(base, lo + 0.05f, split - 0.01f, lo + 0.05f, hi - 0.05f, split + 0.004f, hi - 0.05f, ChristmasGeo.GOLD, 0xF000F0);
		}
		// lid hangs from the back edge and swings up to ~110 degrees
		float hz = lo;
		Matrix4f lid = new Matrix4f(base).translate(0, split, hz).rotateX(-eased * 1.9f).translate(0, -split, -hz);
		float top = 0.875f + m;
		g.box(lid, lo - 0.004f, split - 0.004f, lo - 0.004f, hi + 0.004f, top, hi + 0.004f, paper, light);
		g.box(lid, -0.1f, split - 0.006f, lo - 0.01f, 0.1f, top + 0.004f, hi + 0.01f, ribbon, light);
		g.box(lid, lo - 0.01f, split - 0.006f, -0.1f, hi + 0.01f, top + 0.004f, 0.1f, ribbon, light);
		Matrix4f bow = new Matrix4f(lid).translate(0, top, 0).rotateY((float) Math.toRadians(seed % 4 * 22));
		g.box(bow, -0.2f, 0, -0.04f, -0.03f, 0.16f, 0.04f, ribbon, light);
		g.box(bow, 0.03f, 0, -0.04f, 0.2f, 0.16f, 0.04f, ribbon, light);
		g.box(bow, -0.05f, 0, -0.05f, 0.05f, 0.1f, 0.05f, ribbon, light);
	}

	// ---------------------------------------------------------------- snowfall

	private static void flakes(ChristmasModule m, ChristmasWorld.Snapshot s, double[] cam, float t) {
		float[] rot = PvpCompat.cameraRotation();
		double yaw = Math.toRadians(rot[0]);
		float rx = (float) -Math.cos(yaw), rz = (float) -Math.sin(yaw);
		float nx = (float) Math.sin(yaw), nz = (float) -Math.cos(yaw);   // towards the camera
		// like the snow of a snowy biome: thin streaks falling slanted, all the way out to the snow distance
		float span = Math.max(12, m.radius);
		int count = (int) Math.min(9000, m.density * 4.0 * span * span / 24f);
		float height = 28;
		float slantX = 0.35f, slantZ = 0.12f;
		for (int i = 0; i < count; i++) {
			int h = i * 0x9E3779B1;
			float fx = ((h >>> 3 & 0x3FF) / 1023f * 2 - 1) * span;
			float fz = ((h >>> 13 & 0x3FF) / 1023f * 2 - 1) * span;
			float phase = (h >>> 23 & 0x1FF) / 511f;
			float speed = 3.0f + (h & 7) * 0.22f;
			float fall = (t * speed / height + phase) % 1f;
			float dropped = fall * height;
			float y = (float) cam[1] + 16 - dropped;
			float wx = fx + (float) Math.sin(t * 0.6 + phase * 40) * 0.5f - dropped * slantX * 0.25f;
			float wz = fz + (float) Math.cos(t * 0.45 + phase * 31) * 0.5f - dropped * slantZ * 0.25f;
			int bx = (int) Math.floor(cam[0] + wx), bz = (int) Math.floor(cam[2] + wz);
			if (!s.inside(bx, bz)) {
				continue;
			}
			int idx = s.index(bx, bz);
			if (s.top[idx] == Integer.MIN_VALUE || y < s.top[idx] + 1.1f) {
				continue;
			}
			int light = s.snow[idx] ? s.light[idx] : 0xF000F0;
			float w = 0.028f + (h >>> 5 & 3) * 0.008f;
			lit.billboardTall(wx - offsetX, y - (float) cam[1] - offsetY, wz - offsetZ, w, 0.14f + (h >>> 8 & 3) * 0.03f, rx, rz, nx, nz, ChristmasGeo.WHITE, light);
		}
	}

	// ---------------------------------------------------------------- armor stand models

	private static void tree(Matrix4f base, float t, int light, int seed) {
		ChristmasGeo g = lit;
		final int tiers = 8;
		final float tierH = 0.46f;
		float sway = (float) Math.sin(t * 0.9 + seed) * 0.012f;
		// pot and trunk
		g.box(base, -0.22f, 0, -0.22f, 0.22f, 0.26f, 0.22f, ChristmasGeo.RED, light);
		g.box(base, -0.25f, 0.22f, -0.25f, 0.25f, 0.3f, 0.25f, ChristmasGeo.GOLD, light);
		g.box(base, -0.2f, 0.3f, -0.2f, 0.2f, 0.34f, 0.2f, ChristmasGeo.SNOW, light);
		g.box(base, -0.09f, 0.3f, -0.09f, 0.09f, 0.62f, 0.09f, ChristmasGeo.BROWN, light);
		// presents at its foot, with ribbons; the bows bob
		present(g, base, 0.5f, 0.1f, 0.3f, 0.27f, ChristmasGeo.RED, ChristmasGeo.GOLD, t, 0, light);
		present(g, base, 0.74f, -0.2f, 0.2f, 0.2f, ChristmasGeo.BLUE, ChristmasGeo.SILVER, t, 1, light);
		present(g, base, -0.55f, -0.35f, 0.34f, 0.26f, ChristmasGeo.PURPLE, ChristmasGeo.GOLD, t, 2, light);
		present(g, base, -0.2f, 0.58f, 0.22f, 0.19f, ChristmasGeo.GREEN, ChristmasGeo.RED, t, 3, light);
		present(g, base, -0.78f, 0.15f, 0.2f, 0.18f, ChristmasGeo.ORANGE, ChristmasGeo.WHITE, t, 4, light);
		present(g, base, 1.05f, 0.35f, 0.25f, 0.22f, ChristmasGeo.GREEN, ChristmasGeo.GOLD, t, 5, light);
		present(g, base, 0.2f, -0.82f, 0.3f, 0.24f, ChristmasGeo.RED, ChristmasGeo.SILVER, t, 6, light);
		present(g, base, -1.0f, -0.55f, 0.22f, 0.2f, ChristmasGeo.BLUE, ChristmasGeo.GOLD, t, 7, light);
		present(g, base, 0.85f, 0.75f, 0.2f, 0.17f, ChristmasGeo.PURPLE, ChristmasGeo.WHITE, t, 8, light);
		// a mound of snow round the foot
		g.box(base, -0.55f, -0.02f, -0.55f, 0.55f, 0.1f, 0.55f, ChristmasGeo.SNOW, light);
		float topY = 0;
		for (int i = 0; i < tiers; i++) {
			float k = i / (float) (tiers - 1);
			float w = 1.0f - 0.82f * k;
			float y0 = 0.5f + tierH * i * 0.92f;
			float lean = sway * (1 + i * 0.7f);
			Matrix4f tier = new Matrix4f(base).translate(lean, y0, lean * 0.6f).rotateY((float) Math.sin(t * 0.5 + i * 0.4) * 0.03f + i * 0.4f);
			int c1 = i % 2 == 0 ? ChristmasGeo.GREEN : ChristmasGeo.DARK_GREEN;
			int c2 = i % 2 == 0 ? ChristmasGeo.DARK_GREEN : ChristmasGeo.GREEN;
			// two squares at 45 degrees make an eight-pointed, needly skirt; three slabs stack into a sloped tier
			for (int s2 = 0; s2 < 3; s2++) {
				float hw = w * (1 - 0.26f * s2);
				float y = 0.15f * s2;
				g.box(tier, -hw, y, -hw, hw, y + 0.17f, hw, s2 % 2 == 0 ? c1 : c2, light);
				Matrix4f turned = new Matrix4f(tier).rotateY((float) (Math.PI / 4));
				g.box(turned, -hw * 0.94f, y + 0.03f, -hw * 0.94f, hw * 0.94f, y + 0.14f, hw * 0.94f, s2 % 2 == 0 ? c2 : c1, light);
			}
			// snow on the tips
			for (int c = 0; c < 4; c++) {
				double ang = c * Math.PI / 2 + Math.PI / 4;
				float r = w * 1.2f;
				g.cube(tier, (float) Math.cos(ang) * r * 0.62f, 0.2f, (float) Math.sin(ang) * r * 0.62f, 0.06f * w + 0.025f, 0.02f, 0.06f * w + 0.025f, ChristmasGeo.SNOW, light);
			}
			g.box(tier, -w * 0.3f, 0.31f, -w * 0.3f, w * 0.3f, 0.34f, w * 0.3f, ChristmasGeo.SNOW, light);
			// baubles on strings, swinging
			for (int b = 0; b < 3; b++) {
				double ang = i * 1.7 + b * 2.09 + (seed & 15);
				float r = w * 0.98f;
				int[] cells = {ChristmasGeo.RED, ChristmasGeo.BLUE, ChristmasGeo.GOLD, ChristmasGeo.PURPLE, ChristmasGeo.SILVER, ChristmasGeo.BRIGHT_RED};
				Matrix4f swing = new Matrix4f(tier).translate((float) Math.cos(ang) * r, 0.02f, (float) Math.sin(ang) * r)
						.rotateZ((float) Math.sin(t * 1.7 + i + b) * 0.16f).rotateX((float) Math.cos(t * 1.3 + i * 2 + b) * 0.1f);
				g.box(swing, -0.006f, -0.1f, -0.006f, 0.006f, 0, 0.006f, ChristmasGeo.SILVER, light);
				int cell = cells[(i * 3 + b) % cells.length];
				g.cube(swing, 0, -0.16f, 0, 0.06f, 0.06f, 0.06f, cell, light);
				glow.cube(swing, 0.02f, -0.13f, 0.05f, 0.012f, 0.012f, 0.012f, ChristmasGeo.WHITE, 0xF000F0);
			}
			// candy canes hooked on every other tier
			if (i % 2 == 1 && i < tiers - 1) {
				double ang = i * 2.4 + 0.7;
				Matrix4f cane = new Matrix4f(tier).translate((float) Math.cos(ang) * w * 0.86f, -0.04f, (float) Math.sin(ang) * w * 0.86f).rotateY((float) -ang);
				g.box(cane, -0.02f, -0.34f, -0.02f, 0.02f, 0, 0.02f, ChristmasGeo.WHITE, light);
				g.box(cane, -0.021f, -0.28f, -0.021f, 0.021f, -0.22f, 0.021f, ChristmasGeo.BRIGHT_RED, light);
				g.box(cane, -0.021f, -0.16f, -0.021f, 0.021f, -0.1f, 0.021f, ChristmasGeo.BRIGHT_RED, light);
				g.box(cane, -0.02f, -0.02f, -0.02f, 0.02f, 0.02f, 0.14f, ChristmasGeo.BRIGHT_RED, light);
			}
			topY = y0 + 0.4f;
		}
		// gold garland spiralling up the cone, glittering in turn
		int beads = 54;
		for (int j = 0; j < beads; j++) {
			float level = j / (float) beads;
			double ang = level * 6.28318 * 3.2 + 0.4;
			float r = 0.98f * (1 - 0.8f * level) + 0.05f;
			float y = 0.62f + level * (topY - 0.62f) * 0.92f;
			float tw = (float) Math.max(0, Math.sin(t * 4 + j * 0.9));
			float sz = 0.028f + 0.012f * tw;
			(tw > 0.7f ? glow : g).cube(base, (float) Math.cos(ang) * r, y, (float) Math.sin(ang) * r, sz, sz, sz, tw > 0.7f ? ChristmasGeo.YELLOW : ChristmasGeo.GOLD, tw > 0.7f ? 0xF000F0 : light);
		}
		// fairy lights, a wave of colour running up
		int[] colors = {ChristmasGeo.BRIGHT_RED, ChristmasGeo.YELLOW, ChristmasGeo.CYAN, ChristmasGeo.GREEN2};
		for (int j = 0; j < 36; j++) {
			float level = j / 36f;
			double ang = j * 0.93 - t * 0.2;
			float r = 0.9f * (1 - 0.8f * level) + 0.12f;
			float y = 0.58f + level * (topY - 0.62f) * 0.92f;
			double wave = Math.sin(t * 3.2 - level * 9 + j * 0.3);
			float size = 0.03f + 0.02f * (float) (wave * 0.5 + 0.5);
			glow.cube(base, (float) Math.cos(ang) * r, y, (float) Math.sin(ang) * r, size, size, size, colors[j % colors.length], 0xF000F0);
		}
		// the star: pulses, spins, throws rays
		float pulse = 1 + 0.12f * (float) Math.sin(t * 4);
		Matrix4f star = new Matrix4f(base).translate(sway * 9, topY + 0.2f, sway * 5).rotateY(t * 1.4f).scale(pulse);
		glow.box(star, -0.2f, -0.045f, -0.035f, 0.2f, 0.045f, 0.035f, ChristmasGeo.YELLOW, 0xF000F0);
		glow.box(star, -0.045f, -0.2f, -0.035f, 0.045f, 0.2f, 0.035f, ChristmasGeo.YELLOW, 0xF000F0);
		Matrix4f diag = new Matrix4f(star).rotateZ((float) (Math.PI / 4));
		glow.box(diag, -0.14f, -0.03f, -0.03f, 0.14f, 0.03f, 0.03f, ChristmasGeo.GOLD, 0xF000F0);
		glow.box(diag, -0.03f, -0.14f, -0.03f, 0.03f, 0.14f, 0.03f, ChristmasGeo.GOLD, 0xF000F0);
		glow.cube(star, 0, 0, 0, 0.07f, 0.07f, 0.05f, ChristmasGeo.WHITE, 0xF000F0);
		// sparkles drifting off the star
		for (int j = 0; j < 7; j++) {
			float life = (t * 0.6f + j * 0.143f) % 1f;
			double ang = j * 2.4 + t * 0.5;
			glow.cube(base, (float) Math.cos(ang) * life * 0.5f, topY + 0.2f + (0.5f - life) * 0.3f, (float) Math.sin(ang) * life * 0.5f,
					0.02f * (1 - life), 0.02f * (1 - life), 0.02f * (1 - life), ChristmasGeo.WHITE, 0xF000F0);
		}
	}

	private static void present(ChristmasGeo g, Matrix4f base, float x, float z, float w, float h, int box, int ribbon, float t, int n, int light) {
		Matrix4f m = new Matrix4f(base).translate(x, 0, z).rotateY(n * 0.9f);
		g.box(m, -w, 0, -w, w, h, w, box, light);
		g.box(m, -0.018f, 0, -w - 0.005f, 0.018f, h + 0.005f, w + 0.005f, ribbon, light);
		g.box(m, -w - 0.005f, 0, -0.018f, w + 0.005f, h + 0.005f, 0.018f, ribbon, light);
		float bob = (float) Math.sin(t * 2.2 + n) * 0.012f;
		Matrix4f bow = new Matrix4f(m).translate(0, h + 0.03f + bob, 0);
		g.box(new Matrix4f(bow).rotateZ(0.5f), 0, 0, -0.02f, 0.11f, 0.05f, 0.02f, ribbon, light);
		g.box(new Matrix4f(bow).rotateZ(-0.5f), -0.11f, 0, -0.02f, 0, 0.05f, 0.02f, ribbon, light);
		g.cube(bow, 0, 0.02f, 0, 0.025f, 0.025f, 0.025f, ribbon, light);
	}

	private static void snowman(Matrix4f base, float t, int light, int seed) {
		ChristmasGeo g = lit;
		float bob = (float) Math.sin(t * 2.4 + seed) * 0.012f;
		// body: stacked rounded blocks
		g.box(base, -0.32f, 0, -0.32f, 0.32f, 0.22f, 0.32f, ChristmasGeo.SNOW, light);
		g.box(base, -0.4f, 0.22f, -0.4f, 0.4f, 0.52f, 0.4f, ChristmasGeo.SNOW, light);
		g.box(base, -0.32f, 0.52f, -0.32f, 0.32f, 0.62f, 0.32f, ChristmasGeo.SNOW, light);
		Matrix4f mid = new Matrix4f(base).translate(0, bob, 0);
		g.box(mid, -0.3f, 0.62f, -0.3f, 0.3f, 1.0f, 0.3f, ChristmasGeo.SNOW, light);
		g.box(mid, -0.24f, 1.0f, -0.24f, 0.24f, 1.08f, 0.24f, ChristmasGeo.SNOW, light);
		Matrix4f head = new Matrix4f(base).translate(0, bob * 2, 0).rotateY((float) Math.sin(t * 0.9) * 0.2f);
		g.box(head, -0.22f, 1.08f, -0.22f, 0.22f, 1.44f, 0.22f, ChristmasGeo.SNOW, light);
		g.box(head, -0.18f, 1.44f, -0.18f, 0.18f, 1.5f, 0.18f, ChristmasGeo.SNOW, light);
		// face
		g.cube(head, -0.09f, 1.32f, 0.225f, 0.03f, 0.03f, 0.012f, ChristmasGeo.BLACK, light);
		g.cube(head, 0.09f, 1.32f, 0.225f, 0.03f, 0.03f, 0.012f, ChristmasGeo.BLACK, light);
		g.box(head, -0.03f, 1.23f, 0.22f, 0.03f, 1.29f, 0.5f, ChristmasGeo.ORANGE, light);
		for (int k = -2; k <= 2; k++) {
			g.cube(head, k * 0.05f, 1.16f + 0.012f * (k * k), 0.225f, 0.017f, 0.017f, 0.01f, ChristmasGeo.BLACK, light);
		}
		// buttons
		for (int k = 0; k < 3; k++) {
			g.cube(mid, 0, 0.88f - k * 0.13f, 0.305f, 0.03f, 0.03f, 0.012f, ChristmasGeo.BLACK, light);
		}
		// scarf and its waving tail
		g.box(mid, -0.27f, 1.0f, -0.27f, 0.27f, 1.1f, 0.27f, ChristmasGeo.RED, light);
		g.box(mid, -0.27f, 1.03f, -0.27f, 0.27f, 1.07f, 0.27f, ChristmasGeo.WHITE, light, 0);
		Matrix4f tail = new Matrix4f(mid).translate(0.2f, 1.04f, 0.28f).rotateZ((float) Math.sin(t * 3.2) * 0.18f).rotateX((float) Math.sin(t * 2.2 + 1) * 0.15f);
		g.box(tail, -0.05f, -0.4f, -0.02f, 0.05f, 0.0f, 0.03f, ChristmasGeo.RED, light);
		g.box(tail, -0.05f, -0.4f, -0.02f, 0.05f, -0.36f, 0.03f, ChristmasGeo.WHITE, light);
		// stick arms: the right one waves
		Matrix4f left = new Matrix4f(mid).translate(-0.3f, 0.8f, 0).rotateZ((float) Math.PI - 0.6f + (float) Math.sin(t * 1.6) * 0.1f);
		g.box(left, 0, -0.025f, -0.025f, 0.62f, 0.025f, 0.025f, ChristmasGeo.BROWN, light);
		g.box(new Matrix4f(left).translate(0.4f, 0, 0).rotateZ(0.7f), 0, -0.02f, -0.02f, 0.2f, 0.02f, 0.02f, ChristmasGeo.BROWN, light);
		Matrix4f right = new Matrix4f(mid).translate(0.3f, 0.8f, 0).rotateZ(0.95f + (float) Math.sin(t * 5.0) * 0.35f);
		g.box(right, 0, -0.025f, -0.025f, 0.62f, 0.025f, 0.025f, ChristmasGeo.BROWN, light);
		g.box(new Matrix4f(right).translate(0.42f, 0, 0).rotateZ(-0.7f), 0, -0.02f, -0.02f, 0.2f, 0.02f, 0.02f, ChristmasGeo.BROWN, light);
		// hat
		g.box(head, -0.27f, 1.46f, -0.27f, 0.27f, 1.5f, 0.27f, ChristmasGeo.BLACK, light);
		g.box(head, -0.17f, 1.5f, -0.17f, 0.17f, 1.85f, 0.17f, ChristmasGeo.BLACK, light);
		g.box(head, -0.175f, 1.5f, -0.175f, 0.175f, 1.58f, 0.175f, ChristmasGeo.RED, light);
		g.box(head, -0.04f, 1.85f, -0.04f, 0.04f, 1.89f, 0.04f, ChristmasGeo.SNOW, light);
		// a few twinkling flakes round it
		for (int j = 0; j < 6; j++) {
			double ang = t * 0.9 + j * 1.05;
			float y = 0.3f + ((t * 0.5f + j * 0.37f) % 1.9f);
			glow.cube(base, (float) Math.cos(ang) * 0.7f, y, (float) Math.sin(ang) * 0.7f, 0.025f, 0.025f, 0.025f, ChristmasGeo.WHITE, 0xF000F0);
		}
	}

	// ---------------------------------------------------------------- santa, reindeer, sleigh

	private static void santa(Matrix4f base, float t, int light, int seed) {
		ChristmasGeo g = lit;
		float breathe = (float) Math.sin(t * 2.0 + seed) * 0.008f;
		// boots, legs
		g.box(base, -0.22f, 0, -0.1f, -0.04f, 0.2f, 0.26f, ChristmasGeo.BLACK, light);
		g.box(base, 0.04f, 0, -0.1f, 0.22f, 0.2f, 0.26f, ChristmasGeo.BLACK, light);
		g.box(base, -0.21f, 0.2f, -0.09f, -0.05f, 0.72f, 0.09f, ChristmasGeo.RED, light);
		g.box(base, 0.05f, 0.2f, -0.09f, 0.21f, 0.72f, 0.09f, ChristmasGeo.RED, light);
		g.box(base, -0.23f, 0.2f, -0.12f, -0.03f, 0.27f, 0.12f, ChristmasGeo.FUR, light);
		g.box(base, 0.03f, 0.2f, -0.12f, 0.23f, 0.27f, 0.12f, ChristmasGeo.FUR, light);
		// coat, belt, fur trim
		Matrix4f body = new Matrix4f(base).translate(0, breathe, 0);
		g.box(body, -0.3f, 0.68f, -0.2f, 0.3f, 1.3f, 0.2f, ChristmasGeo.RED, light);
		g.box(body, -0.32f, 0.62f, -0.22f, 0.32f, 0.74f, 0.22f, ChristmasGeo.FUR, light);
		g.box(body, -0.31f, 0.86f, -0.21f, 0.31f, 0.96f, 0.21f, ChristmasGeo.BLACK, light);
		g.box(body, -0.07f, 0.85f, 0.2f, 0.07f, 0.97f, 0.225f, ChristmasGeo.GOLD, light);
		g.box(body, -0.03f, 0.9f, 0.22f, 0.03f, 0.93f, 0.23f, ChristmasGeo.BLACK, light);
		g.box(body, -0.03f, 0.7f, 0.19f, 0.03f, 0.84f, 0.215f, ChristmasGeo.FUR, light);
		// head: face, nose, cheeks, eyes, big beard
		Matrix4f head = new Matrix4f(body).translate(0, 1.36f, 0).rotateY((float) Math.sin(t * 0.8 + seed) * 0.18f).rotateX((float) Math.sin(t * 1.3) * 0.03f);
		g.box(head, -0.19f, 0, -0.17f, 0.19f, 0.36f, 0.17f, ChristmasGeo.SKIN, light);
		g.cube(head, -0.1f, 0.15f, 0.172f, 0.05f, 0.04f, 0.006f, ChristmasGeo.CHEEK, light);
		g.cube(head, 0.1f, 0.15f, 0.172f, 0.05f, 0.04f, 0.006f, ChristmasGeo.CHEEK, light);
		g.cube(head, -0.08f, 0.24f, 0.172f, 0.025f, 0.02f, 0.006f, ChristmasGeo.BLACK, light);
		g.cube(head, 0.08f, 0.24f, 0.172f, 0.025f, 0.02f, 0.006f, ChristmasGeo.BLACK, light);
		g.box(head, -0.1f, 0.3f, 0.17f, -0.03f, 0.33f, 0.19f, ChristmasGeo.WHITE, light);
		g.box(head, 0.03f, 0.3f, 0.17f, 0.1f, 0.33f, 0.19f, ChristmasGeo.WHITE, light);
		g.cube(head, 0, 0.19f, 0.19f, 0.04f, 0.035f, 0.03f, ChristmasGeo.CHEEK, light);
		g.box(head, -0.21f, -0.26f, -0.04f, 0.21f, 0.2f, 0.22f, ChristmasGeo.WHITE, light);
		g.box(head, -0.14f, -0.3f, 0.1f, 0.14f, -0.2f, 0.23f, ChristmasGeo.WHITE, light);
		g.box(head, -0.09f, 0.1f, 0.2f, 0.09f, 0.14f, 0.235f, ChristmasGeo.WHITE, light);
		// hat with a swinging pompom
		g.box(head, -0.23f, 0.36f, -0.2f, 0.23f, 0.46f, 0.2f, ChristmasGeo.FUR, light);
		g.box(head, -0.2f, 0.46f, -0.17f, 0.2f, 0.62f, 0.17f, ChristmasGeo.RED, light);
		Matrix4f tip = new Matrix4f(head).translate(0, 0.62f, 0).rotateZ(-0.7f + (float) Math.sin(t * 2.0 + seed) * 0.12f);
		g.box(tip, -0.14f, 0, -0.14f, 0.14f, 0.2f, 0.14f, ChristmasGeo.RED, light);
		g.box(new Matrix4f(tip).translate(0, 0.2f, 0).rotateZ(-0.8f), -0.09f, 0, -0.09f, 0.09f, 0.18f, 0.09f, ChristmasGeo.RED, light);
		g.cube(new Matrix4f(tip).translate(0, 0.2f, 0).rotateZ(-0.8f), 0, 0.22f, 0, 0.06f, 0.06f, 0.06f, ChristmasGeo.WHITE, light);
		// left arm waves, right arm holds the sack
		Matrix4f wave = new Matrix4f(body).translate(-0.3f, 1.2f, 0).rotateZ(2.3f + (float) Math.sin(t * 4.2) * 0.3f);
		g.box(wave, 0, -0.07f, -0.07f, 0.4f, 0.07f, 0.07f, ChristmasGeo.RED, light);
		g.box(wave, 0.36f, -0.08f, -0.08f, 0.42f, 0.08f, 0.08f, ChristmasGeo.FUR, light);
		g.box(wave, 0.42f, -0.06f, -0.06f, 0.52f, 0.06f, 0.06f, ChristmasGeo.WHITE, light);
		Matrix4f hold = new Matrix4f(body).translate(0.3f, 1.2f, 0).rotateZ(-0.5f);
		g.box(hold, 0, -0.38f, -0.07f, 0.12f, 0, 0.07f, ChristmasGeo.RED, light);
		g.box(hold, 0, -0.44f, -0.08f, 0.14f, -0.36f, 0.08f, ChristmasGeo.WHITE, light);
		// the sack: an open brown sack with a rolled rim and a gold rope, and the presents really stand inside it
		Matrix4f sack = new Matrix4f(body).translate(0.52f, 0.5f, 0).rotateZ((float) Math.sin(t * 1.6) * 0.03f);
		float sw = 0.2f, sd = 0.17f, wt = 0.025f, sh = 0.5f;
		g.box(sack, -sw, 0, -sd, sw, 0.04f, sd, ChristmasGeo.DARK_BROWN, light);
		g.box(sack, -sw, 0, -sd, sw, sh, -sd + wt, ChristmasGeo.BROWN, light);
		g.box(sack, -sw, 0, sd - wt, sw, sh, sd, ChristmasGeo.BROWN, light);
		g.box(sack, -sw, 0, -sd, -sw + wt, sh, sd, ChristmasGeo.BROWN, light);
		g.box(sack, sw - wt, 0, -sd, sw, sh, sd, ChristmasGeo.BROWN, light);
		// rolled rim
		g.box(sack, -sw - 0.015f, sh - 0.05f, -sd - 0.015f, sw + 0.015f, sh + 0.03f, -sd + 0.03f, ChristmasGeo.DARK_BROWN, light);
		g.box(sack, -sw - 0.015f, sh - 0.05f, sd - 0.03f, sw + 0.015f, sh + 0.03f, sd + 0.015f, ChristmasGeo.DARK_BROWN, light);
		g.box(sack, -sw - 0.015f, sh - 0.05f, -sd - 0.015f, -sw + 0.03f, sh + 0.03f, sd + 0.015f, ChristmasGeo.DARK_BROWN, light);
		g.box(sack, sw - 0.03f, sh - 0.05f, -sd - 0.015f, sw + 0.015f, sh + 0.03f, sd + 0.015f, ChristmasGeo.DARK_BROWN, light);
		// gold rope round the belly, with a knot
		g.box(sack, -sw - 0.008f, 0.2f, -sd - 0.008f, sw + 0.008f, 0.235f, -sd + 0.02f, ChristmasGeo.GOLD, light);
		g.box(sack, -sw - 0.008f, 0.2f, sd - 0.02f, sw + 0.008f, 0.235f, sd + 0.008f, ChristmasGeo.GOLD, light);
		g.box(sack, -sw - 0.008f, 0.2f, -sd - 0.008f, -sw + 0.02f, 0.235f, sd + 0.008f, ChristmasGeo.GOLD, light);
		g.box(sack, sw - 0.02f, 0.2f, -sd - 0.008f, sw + 0.008f, 0.235f, sd + 0.008f, ChristmasGeo.GOLD, light);
		g.cube(sack, 0, 0.215f, sd + 0.02f, 0.03f, 0.03f, 0.02f, ChristmasGeo.GOLD, light);
		// presents standing inside it, sticking out over the rim
		present(sack, -0.095f, 0.04f, 0.0f, 0.075f, 0.62f, 0.115f, 0.06f, ChristmasGeo.BLUE, ChristmasGeo.SILVER, light);
		present(sack, 0.095f, 0.04f, 0.0f, 0.075f, 0.56f, 0.11f, -0.08f, ChristmasGeo.GREEN2, ChristmasGeo.GOLD, light);
		g.box(sack, -0.02f, 0.5f, 0.08f, 0.04f, 0.74f, 0.125f, ChristmasGeo.BRIGHT_RED, light);
		g.box(sack, -0.02f, 0.7f, 0.08f, 0.1f, 0.76f, 0.125f, ChristmasGeo.WHITE, light);
		g.cube(sack, 0.0f, 0.57f, -0.1f, 0.05f, 0.05f, 0.05f, ChristmasGeo.YELLOW, light);
		// sparkles round him
		for (int j = 0; j < 8; j++) {
			double ang = t * 0.8 + j * 0.785;
			float y = 0.2f + ((t * 0.45f + j * 0.31f) % 1.9f);
			glow.cube(base, (float) Math.cos(ang) * 0.75f, y, (float) Math.sin(ang) * 0.75f, 0.022f, 0.022f, 0.022f, j % 2 == 0 ? ChristmasGeo.YELLOW : ChristmasGeo.WHITE, 0xF000F0);
		}
	}

	private static void reindeer(Matrix4f base, float t, int light, int seed) {
		ChristmasGeo g = lit;
		float step = t * 2.4f + seed;
		float bob = (float) Math.abs(Math.sin(step)) * 0.025f;
		Matrix4f body = new Matrix4f(base).translate(0, bob, 0);
		// legs: diagonal pairs swing
		for (int l = 0; l < 4; l++) {
			float lx = (l & 1) == 0 ? -0.17f : 0.17f;
			float lz = l < 2 ? 0.42f : -0.42f;
			float swing = (float) Math.sin(step + ((l + (l >> 1)) & 1) * Math.PI) * 0.22f;
			Matrix4f leg = new Matrix4f(base).translate(lx, 0.62f + bob, lz).rotateX(swing);
			g.box(leg, -0.06f, -0.34f, -0.06f, 0.06f, 0, 0.06f, ChristmasGeo.BROWN, light);
			Matrix4f shin = new Matrix4f(leg).translate(0, -0.34f, 0).rotateX(Math.max(0, -swing) * 0.8f);
			g.box(shin, -0.045f, -0.3f, -0.045f, 0.045f, 0, 0.045f, ChristmasGeo.DARK_BROWN, light);
			g.box(shin, -0.055f, -0.34f, -0.06f, 0.055f, -0.28f, 0.07f, ChristmasGeo.BLACK, light);
		}
		// body, chest, tail
		g.box(body, -0.25f, 0.55f, -0.55f, 0.25f, 1.0f, 0.5f, ChristmasGeo.BROWN, light);
		g.box(body, -0.2f, 0.5f, -0.4f, 0.2f, 0.6f, 0.4f, ChristmasGeo.CREAM, light);
		g.box(body, -0.26f, 0.9f, -0.56f, 0.26f, 1.02f, -0.1f, ChristmasGeo.DARK_BROWN, light);
		Matrix4f tail = new Matrix4f(body).translate(0, 0.95f, -0.55f).rotateX(-0.5f + (float) Math.sin(t * 6 + seed) * 0.15f);
		g.box(tail, -0.05f, 0, -0.08f, 0.05f, 0.14f, 0.0f, ChristmasGeo.WHITE, light);
		// neck and head, nodding
		Matrix4f neck = new Matrix4f(body).translate(0, 0.9f, 0.45f).rotateX(0.7f + (float) Math.sin(step * 0.5) * 0.04f);
		g.box(neck, -0.12f, 0, -0.12f, 0.12f, 0.3f, 0.12f, ChristmasGeo.BROWN, light);
		g.box(neck, -0.1f, 0.0f, 0.1f, 0.1f, 0.27f, 0.13f, ChristmasGeo.CREAM, light);
		Matrix4f head = new Matrix4f(neck).translate(0, 0.3f, 0).rotateX(-0.6f + (float) Math.sin(t * 1.1 + seed) * 0.08f);
		g.box(head, -0.14f, 0, -0.15f, 0.14f, 0.26f, 0.2f, ChristmasGeo.BROWN, light);
		g.box(head, -0.09f, 0.02f, 0.2f, 0.09f, 0.18f, 0.4f, ChristmasGeo.DARK_BROWN, light);
		g.cube(head, 0, 0.12f, 0.43f, 0.07f, 0.07f, 0.06f, ChristmasGeo.BRIGHT_RED, light);
		glow.cube(head, 0, 0.12f, 0.43f, 0.055f, 0.055f, 0.05f, ChristmasGeo.BRIGHT_RED, 0xF000F0);
		g.cube(head, -0.145f, 0.17f, 0.1f, 0.012f, 0.03f, 0.03f, ChristmasGeo.BLACK, light);
		g.cube(head, 0.145f, 0.17f, 0.1f, 0.012f, 0.03f, 0.03f, ChristmasGeo.BLACK, light);
		float ear = (float) Math.sin(t * 3.1 + seed) * 0.12f;
		g.box(new Matrix4f(head).translate(-0.14f, 0.2f, -0.1f).rotateZ(1.0f + ear), 0, -0.04f, -0.03f, 0.16f, 0.04f, 0.03f, ChristmasGeo.BROWN, light);
		g.box(new Matrix4f(head).translate(0.14f, 0.2f, -0.1f).rotateZ(-1.0f - ear), -0.16f, -0.04f, -0.03f, 0, 0.04f, 0.03f, ChristmasGeo.BROWN, light);
		// antlers: a stem with three prongs, each side
		for (int side = -1; side <= 1; side += 2) {
			Matrix4f a = new Matrix4f(head).translate(side * 0.09f, 0.26f, -0.08f).rotateZ(-side * 0.35f).rotateX(-0.2f);
			g.box(a, -0.025f, 0, -0.025f, 0.025f, 0.36f, 0.025f, ChristmasGeo.CREAM, light);
			for (int k = 0; k < 3; k++) {
				Matrix4f prong = new Matrix4f(a).translate(0, 0.1f + k * 0.09f, 0).rotateZ(-side * (0.8f - k * 0.1f)).rotateX(0.15f * k);
				g.box(prong, -0.02f, 0, -0.02f, 0.02f, 0.16f - k * 0.02f, 0.02f, ChristmasGeo.CREAM, light);
			}
		}
		// harness with bells that ring
		g.box(body, -0.27f, 0.68f, 0.28f, 0.27f, 0.74f, 0.34f, ChristmasGeo.DARK_RED, light);
		for (int b = 0; b < 3; b++) {
			Matrix4f bell = new Matrix4f(body).translate(-0.12f + b * 0.12f, 0.64f, 0.31f).rotateZ((float) Math.sin(t * 7 + b * 2 + seed) * 0.35f);
			g.cube(bell, 0, -0.04f, 0, 0.035f, 0.04f, 0.035f, ChristmasGeo.GOLD, light);
			glow.cube(bell, 0.01f, -0.03f, 0.03f, 0.01f, 0.01f, 0.01f, ChristmasGeo.WHITE, 0xF000F0);
		}
		// nose glow halo
		float glowPulse = 0.05f + 0.025f * (float) Math.sin(t * 3);
		glow.cube(new Matrix4f(head), 0, 0.12f, 0.46f, glowPulse, glowPulse, glowPulse * 0.5f, ChristmasGeo.BRIGHT_RED, 0xF000F0);
		// breath puffs in the cold
		for (int j = 0; j < 4; j++) {
			float life = (t * 0.7f + j * 0.25f) % 1f;
			Matrix4f puff = new Matrix4f(head);
			glow.cube(puff, 0, 0.1f + life * 0.18f, 0.45f + life * 0.4f, 0.03f * (1 - life), 0.03f * (1 - life), 0.03f * (1 - life), ChristmasGeo.WHITE, 0xF000F0);
		}
	}

	// a bar from (ax, ay, az) to (bx, by, bz), tx wide in x, ty thick across its direction
	private static void beam(ChristmasGeo g, Matrix4f m, float ax, float ay, float az, float bx, float by, float bz, float tx, float ty, int cell, int light) {
		float dx = bx - ax, dy = by - ay, dz = bz - az;
		float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1e-4f) {
			return;
		}
		Matrix4f b = new Matrix4f(m).translate(ax, ay, az).rotate(new org.joml.Quaternionf().rotationTo(0, 0, 1, dx / len, dy / len, dz / len));
		g.box(b, -tx, -ty, -0.008f, tx, ty, len + 0.008f, cell, light);
	}

	// a wrapped present with a ribbon cross and a bow
	private static void present(Matrix4f m, float cx, float y0, float cz, float hx, float h, float hz, float rot, int body, int ribbon, int light) {
		ChristmasGeo g = lit;
		Matrix4f p = new Matrix4f(m).translate(cx, y0, cz).rotateY(rot);
		g.box(p, -hx, 0, -hz, hx, h, hz, body, light);
		g.box(p, -0.014f, -0.002f, -hz - 0.006f, 0.014f, h + 0.006f, hz + 0.006f, ribbon, light);
		g.box(p, -hx - 0.006f, -0.002f, -0.014f, hx + 0.006f, h + 0.006f, 0.014f, ribbon, light);
		float bw = Math.min(hx, hz) * 0.5f;
		g.box(new Matrix4f(p).translate(0, h, 0).rotateY(0.8f).rotateZ(0.5f), 0, 0, -0.012f, bw, 0.03f, 0.012f, ribbon, light);
		g.box(new Matrix4f(p).translate(0, h, 0).rotateY(0.8f).rotateZ(-0.5f), -bw, 0, -0.012f, 0, 0.03f, 0.012f, ribbon, light);
		g.cube(p, 0, h + 0.015f, 0, 0.018f, 0.018f, 0.018f, ribbon, light);
	}

	private static float smooth(float x) {
		x = Math.max(0, Math.min(1, x));
		return x * x * (3 - 2 * x);
	}

	// side panel height and bottom height along the sleigh
	private static float sideTop(float z) {
		return 0.66f + 0.42f * smooth((-0.25f - z) / 0.55f) + 0.3f * smooth((z - 0.25f) / 0.5f);
	}

	private static float sideBottom(float z) {
		return 0.3f + 0.16f * smooth((z - 0.4f) / 0.4f);
	}

	private static void sleigh(Matrix4f base, float t, int light, int seed) {
		ChristmasGeo g = lit;
		float hover = (float) Math.sin(t * 1.6 + seed) * 0.04f + 0.06f;
		Matrix4f s = new Matrix4f(base).translate(0, hover, 0).rotateZ((float) Math.sin(t * 1.1 + seed) * 0.02f);
		// runners: steel blade, rear upturn, big gold scroll at the front, struts and cross bars
		for (int side = -1; side <= 1; side += 2) {
			float x = side * 0.43f;
			g.box(s, x - 0.035f, 0, -0.8f, x + 0.035f, 0.07f, 0.68f, ChristmasGeo.SILVER, light);
			beam(g, s, x, 0.035f, -0.8f, x, 0.15f, -0.98f, 0.035f, 0.035f, ChristmasGeo.SILVER, light);
			float px = 0.68f, py = 0.035f;
			for (int i = 1; i <= 11; i++) {
				float a = i * 0.34f;
				float r = 0.3f - a * 0.058f;
				float nz = 0.68f + r * (float) Math.sin(a);
				float ny = 0.3f - r * (float) Math.cos(a) + 0.035f - 0.0f;
				beam(g, s, x, py, px, x, ny, nz, 0.033f, 0.035f, i > 5 ? ChristmasGeo.GOLD : ChristmasGeo.SILVER, light);
				px = nz;
				py = ny;
			}
			g.cube(s, x, py, px, 0.05f, 0.05f, 0.05f, ChristmasGeo.GOLD, light);
			for (float sz : new float[]{-0.55f, 0.0f, 0.5f}) {
				g.box(s, x - 0.025f, 0.07f, sz - 0.03f, x + 0.025f, 0.32f, sz + 0.03f, ChristmasGeo.GOLD, light);
				g.cube(s, x, 0.2f, sz, 0.04f, 0.015f, 0.045f, ChristmasGeo.GOLD, light);
			}
		}
		g.box(s, -0.43f, 0.03f, -0.58f, 0.43f, 0.07f, -0.52f, ChristmasGeo.GOLD, light);
		g.box(s, -0.43f, 0.03f, 0.47f, 0.43f, 0.07f, 0.53f, ChristmasGeo.GOLD, light);
		// hull: curved red side panels, gold rail on top and a stripe along the bottom
		float lastZ = -0.8f, lastTop = sideTop(-0.8f), lastBot = sideBottom(-0.8f);
		for (int i = 1; i <= 16; i++) {
			float z = -0.8f + i * 0.1f;
			float top = sideTop(z), bot = sideBottom(z);
			float mt = (top + lastTop) * 0.5f, mb = (bot + lastBot) * 0.5f;
			g.box(s, -0.46f, mb, lastZ, -0.38f, mt, z + 0.002f, ChristmasGeo.RED, light);
			g.box(s, 0.38f, mb, lastZ, 0.46f, mt, z + 0.002f, ChristmasGeo.RED, light);
			for (int side = -1; side <= 1; side += 2) {
				float x = side * 0.43f;
				beam(g, s, x, lastTop + 0.01f, lastZ, x, top + 0.01f, z, 0.058f, 0.035f, ChristmasGeo.GOLD, light);
				beam(g, s, x, lastBot + 0.05f, lastZ, x, bot + 0.05f, z, 0.062f, 0.012f, ChristmasGeo.GOLD, light);
				beam(g, s, x, lastBot, lastZ, x, bot, z, 0.05f, 0.02f, ChristmasGeo.DARK_RED, light);
				// string lights along the rail, blinking in turn
				if (i % 2 == 0) {
					int k = (i / 2 + (int) (t * 2.5f)) % 5;
					int cell = switch (k) { case 0 -> ChristmasGeo.BRIGHT_RED; case 1 -> ChristmasGeo.YELLOW; case 2 -> ChristmasGeo.CYAN; case 3 -> ChristmasGeo.GREEN; default -> ChristmasGeo.ORANGE; };
					g.cube(s, side * 0.5f, top + 0.045f, z, 0.022f, 0.025f, 0.022f, cell, light);
					glow.cube(s, side * 0.5f, top + 0.045f, z, 0.03f, 0.033f, 0.03f, cell, 0xF000F0);
				}
			}
			lastZ = z;
			lastTop = top;
			lastBot = bot;
		}
		// gold wire between the lights
		for (int side = -1; side <= 1; side += 2) {
			float px = -0.8f, py = sideTop(-0.8f) + 0.045f;
			for (int i = 1; i <= 16; i++) {
				float z = -0.8f + i * 0.1f, y = sideTop(z) + 0.045f;
				beam(g, s, side * 0.5f, py, px, side * 0.5f, y, z, 0.005f, 0.005f, ChristmasGeo.DARK_GREEN, light);
				px = z;
				py = y;
			}
			// round gold medallions on the flanks
			for (int j = 0; j < 10; j++) {
				double ang = j * Math.PI / 5;
				g.cube(s, side * 0.475f, 0.56f + (float) Math.sin(ang) * 0.1f, -0.1f + (float) Math.cos(ang) * 0.1f, 0.014f, 0.016f, 0.016f, ChristmasGeo.GOLD, light);
			}
			g.cube(s, side * 0.475f, 0.56f, -0.1f, 0.016f, 0.045f, 0.045f, ChristmasGeo.BLUE, light);
			g.cube(s, side * 0.475f, 0.56f, -0.1f, 0.018f, 0.025f, 0.025f, ChristmasGeo.WHITE, light);
			// curled gold scroll at the front end of the rail, a curl behind
			float cy = 1.06f, cz = 1.0f, ppy = sideTop(0.78f), ppz = 0.78f;
			for (int i = 1; i <= 10; i++) {
				float a = 0.7f + i * 0.5f;
				float r = 0.17f - i * 0.013f;
				float ny = cy + r * (float) Math.cos(a - 1.1f) * 0.9f - 0.1f;
				float nz = cz + r * (float) Math.sin(a - 1.1f);
				beam(g, s, side * 0.43f, ppy, ppz, side * 0.43f, ny, nz, 0.045f, 0.03f, ChristmasGeo.GOLD, light);
				ppy = ny;
				ppz = nz;
			}
			float by = sideTop(-0.8f) + 0.01f, bz = -0.8f;
			for (int i = 1; i <= 8; i++) {
				float a = i * 0.55f;
				float r = 0.15f - i * 0.014f;
				float ny = by + 0.0f + r * (float) Math.sin(a) * 0.6f + i * 0.012f;
				float nz = -0.8f - 0.13f + r * (float) Math.cos(a) * 0.0f - r * (float) (1 - Math.cos(a)) * 0.9f;
				beam(g, s, side * 0.43f, by, bz, side * 0.43f, ny, nz, 0.045f, 0.028f, ChristmasGeo.GOLD, light);
				by = ny;
				bz = nz;
			}
		}
		// back wall leaning out, front panel
		for (int i = 0; i < 8; i++) {
			float y0 = 0.34f + i * 0.1f;
			float zb = -0.8f - 0.2f * ((y0 - 0.34f) / 0.8f) * ((y0 - 0.34f) / 0.8f);
			g.box(s, -0.46f, y0, zb - 0.07f, 0.46f, y0 + 0.105f, zb, i % 3 == 1 ? ChristmasGeo.DARK_RED : ChristmasGeo.RED, light);
		}
		g.box(s, -0.5f, 1.05f, -1.0f, 0.5f, 1.12f, -0.82f, ChristmasGeo.GOLD, light);
		g.box(s, -0.46f, 0.36f, 0.62f, 0.46f, 0.98f, 0.68f, ChristmasGeo.RED, light);
		g.box(s, -0.47f, 0.92f, 0.6f, 0.47f, 0.99f, 0.7f, ChristmasGeo.GOLD, light);
		g.box(s, -0.06f, 0.5f, 0.68f, 0.06f, 0.82f, 0.72f, ChristmasGeo.GOLD, light);
		g.cube(s, 0, 0.66f, 0.72f, 0.045f, 0.045f, 0.02f, ChristmasGeo.BRIGHT_RED, light);
		// floor, seat with fur trim and a fluffy blanket
		g.box(s, -0.4f, 0.27f, -0.78f, 0.4f, 0.34f, 0.64f, ChristmasGeo.DARK_RED, light);
		g.box(s, -0.36f, 0.34f, 0.0f, 0.36f, 0.46f, 0.52f, ChristmasGeo.DARK_RED, light);
		g.box(s, -0.38f, 0.44f, -0.02f, 0.38f, 0.5f, 0.54f, ChristmasGeo.FUR, light);
		g.box(s, -0.34f, 0.5f, 0.02f, 0.34f, 0.56f, 0.2f, ChristmasGeo.WHITE, light);
		g.box(s, -0.3f, 0.46f, 0.2f, 0.3f, 0.52f, 0.5f, ChristmasGeo.GREEN, light);
		for (int b = 0; b < 5; b++) {
			g.cube(s, -0.28f + b * 0.14f, 0.53f, 0.35f, 0.025f, 0.025f, 0.025f, ChristmasGeo.WHITE, light);
		}
		// the load: big sack in tiers, spilling toys
		Matrix4f sack = new Matrix4f(s).translate(0, 0, -0.5f).rotateY((float) Math.sin(t * 0.9 + seed) * 0.03f);
		g.box(sack, -0.27f, 0.34f, -0.22f, 0.27f, 0.62f, 0.22f, ChristmasGeo.BROWN, light);
		g.box(sack, -0.24f, 0.6f, -0.2f, 0.24f, 0.86f, 0.2f, ChristmasGeo.BROWN, light);
		g.box(sack, -0.17f, 0.84f, -0.14f, 0.17f, 0.98f, 0.14f, ChristmasGeo.DARK_BROWN, light);
		g.box(sack, -0.19f, 0.94f, -0.16f, 0.19f, 0.99f, 0.16f, ChristmasGeo.GOLD, light);
		Matrix4f flop = new Matrix4f(sack).translate(0, 0.99f, 0).rotateZ(0.5f + (float) Math.sin(t * 1.4 + seed) * 0.06f);
		g.box(flop, -0.1f, 0, -0.1f, 0.1f, 0.2f, 0.1f, ChristmasGeo.BROWN, light);
		g.box(flop, -0.12f, 0.17f, -0.12f, 0.12f, 0.22f, 0.12f, ChristmasGeo.BROWN, light);
		g.box(sack, -0.255f, 0.5f, -0.04f, -0.24f, 0.56f, 0.04f, ChristmasGeo.DARK_BROWN, light);
		g.box(sack, 0.24f, 0.45f, -0.05f, 0.255f, 0.52f, 0.05f, ChristmasGeo.DARK_BROWN, light);
		// toys poking out: teddy, ball, candy cane, toy drum
		g.box(sack, -0.08f, 0.97f, -0.05f, 0.04f, 1.09f, 0.07f, ChristmasGeo.BROWN, light);
		g.cube(sack, -0.075f, 1.1f, -0.03f, 0.02f, 0.02f, 0.015f, ChristmasGeo.BROWN, light);
		g.cube(sack, 0.03f, 1.1f, -0.03f, 0.02f, 0.02f, 0.015f, ChristmasGeo.BROWN, light);
		g.cube(sack, -0.02f, 1.02f, 0.072f, 0.02f, 0.015f, 0.006f, ChristmasGeo.BLACK, light);
		g.cube(sack, 0.12f, 1.0f, 0.04f, 0.055f, 0.055f, 0.055f, ChristmasGeo.CYAN, light);
		g.cube(sack, 0.12f, 1.0f, 0.04f, 0.057f, 0.012f, 0.057f, ChristmasGeo.WHITE, light);
		for (int k = 0; k < 6; k++) {
			g.box(sack, -0.17f, 0.96f + k * 0.07f, 0.03f, -0.14f, 1.03f + k * 0.07f, 0.06f, k % 2 == 0 ? ChristmasGeo.BRIGHT_RED : ChristmasGeo.WHITE, light);
		}
		g.box(sack, -0.17f, 1.38f, 0.03f, -0.07f, 1.41f, 0.06f, ChristmasGeo.BRIGHT_RED, light);
		g.box(sack, -0.1f, 1.33f, 0.03f, -0.07f, 1.41f, 0.06f, ChristmasGeo.WHITE, light);
		// presents round the sack
		present(s, -0.28f, 0.34f, -0.27f, 0.12f, 0.24f, 0.12f, 0.2f, ChristmasGeo.GREEN, ChristmasGeo.GOLD, light);
		present(s, -0.3f, 0.34f, -0.62f, 0.1f, 0.18f, 0.12f, -0.3f, ChristmasGeo.BLUE, ChristmasGeo.SILVER, light);
		present(s, 0.29f, 0.34f, -0.3f, 0.1f, 0.3f, 0.1f, -0.15f, ChristmasGeo.PURPLE, ChristmasGeo.YELLOW, light);
		present(s, 0.3f, 0.34f, -0.65f, 0.11f, 0.2f, 0.11f, 0.45f, ChristmasGeo.BRIGHT_RED, ChristmasGeo.WHITE, light);
		present(s, -0.28f, 0.58f, -0.3f, 0.07f, 0.12f, 0.07f, 0.9f, ChristmasGeo.ORANGE, ChristmasGeo.GREEN, light);
		present(s, 0.0f, 0.34f, -0.82f, 0.09f, 0.14f, 0.05f, 0.0f, ChristmasGeo.CYAN, ChristmasGeo.BRIGHT_RED, light);
		// lanterns on the front scrolls, glowing and swinging
		for (int side = -1; side <= 1; side += 2) {
			Matrix4f lamp = new Matrix4f(s).translate(side * 0.43f, 1.15f, 0.92f).rotateX((float) Math.sin(t * 2.0 + side) * 0.12f);
			g.box(lamp, -0.012f, -0.1f, -0.012f, 0.012f, 0.0f, 0.012f, ChristmasGeo.GOLD, light);
			g.box(lamp, -0.05f, -0.2f, -0.05f, 0.05f, -0.1f, 0.05f, ChristmasGeo.GOLD, light);
			g.box(lamp, -0.065f, -0.108f, -0.065f, 0.065f, -0.098f, 0.065f, ChristmasGeo.GOLD, light);
			g.cube(lamp, 0, -0.15f, 0, 0.042f, 0.045f, 0.042f, ChristmasGeo.YELLOW, light);
			glow.cube(lamp, 0, -0.15f, 0, 0.06f, 0.06f, 0.06f, ChristmasGeo.YELLOW, 0xF000F0);
		}
		// reins to the front, bells that ring on them
		for (int side = -1; side <= 1; side += 2) {
			float rx = side * 0.4f, ry = 1.05f, rz = 1.0f;
			for (int i = 1; i <= 8; i++) {
				float u = i / 8f;
				float nx = side * (0.4f - 0.34f * u);
				float nz = 1.0f + u * 1.1f;
				float ny = 1.05f - 0.3f * u - 0.1f * (float) Math.sin(u * Math.PI);
				beam(g, s, rx, ry, rz, nx, ny, nz, 0.01f, 0.01f, ChristmasGeo.DARK_BROWN, light);
				if (i % 2 == 0) {
					Matrix4f bell = new Matrix4f(s).translate(nx, ny, nz).rotateZ((float) Math.sin(t * 7 + i * 1.7 + side) * 0.4f);
					g.cube(bell, 0, -0.035f, 0, 0.026f, 0.03f, 0.026f, ChristmasGeo.GOLD, light);
					glow.cube(bell, 0, -0.05f, 0, 0.008f, 0.008f, 0.008f, ChristmasGeo.WHITE, 0xF000F0);
				}
				rx = nx;
				ry = ny;
				rz = nz;
			}
		}
		// snow caps on the rail, the sack tip and the back, icicles on the hull
		g.box(s, -0.45f, 1.115f, -1.0f, 0.1f, 1.145f, -0.84f, ChristmasGeo.SNOW, light);
		g.box(s, -0.46f, sideTop(-0.1f) + 0.045f, -0.5f, -0.4f, sideTop(-0.1f) + 0.07f, -0.1f, ChristmasGeo.SNOW, light);
		g.box(s, 0.4f, sideTop(0.1f) + 0.045f, -0.2f, 0.46f, sideTop(0.1f) + 0.07f, 0.3f, ChristmasGeo.SNOW, light);
		g.box(sack, -0.08f, 0.86f, -0.1f, 0.14f, 0.9f, 0.1f, ChristmasGeo.SNOW, light);
		for (int k = 0; k < 7; k++) {
			float z = -0.6f + k * 0.18f;
			float len = 0.05f + 0.04f * ((k * 7 + seed) % 3);
			g.box(s, -0.475f, sideBottom(z) - len, z - 0.01f, -0.455f, sideBottom(z), z + 0.01f, ChristmasGeo.WHITE, light);
		}
		// glittering magic trail from the runners
		for (int j = 0; j < 14; j++) {
			float life = (t * 0.7f + j * 0.071f) % 1f;
			float x = (j % 2 == 0 ? -0.43f : 0.43f) + (float) Math.sin(j * 3 + t) * 0.1f;
			glow.cube(base, x, 0.1f + (float) Math.sin(life * 3.14) * 0.3f, -0.95f - life * 1.4f, 0.032f * (1 - life), 0.032f * (1 - life), 0.032f * (1 - life),
					j % 3 == 0 ? ChristmasGeo.YELLOW : ChristmasGeo.WHITE, 0xF000F0);
		}
	}
}
