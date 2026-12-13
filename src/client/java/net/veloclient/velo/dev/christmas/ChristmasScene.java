package net.veloclient.velo.dev.christmas;

import net.veloclient.velo.client.pvp.PvpCompat;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Christmas Mode draws this frame, as quads of one palette texture: fake snow on the ground, snowfall, wrapped chests
 * (all rebuilt only when you've moved or every second or so) and the armor-stand models (every frame, they're animated).
 */
final class ChristmasScene {

	private ChristmasScene() {
	}

	static final int TREE = 1, SNOWMAN = 2;
	private static final float SNOW_HEIGHT = 0.125f;
	private static final int CHEST_RANGE = 14;

	/** Cached ground geometry, relative to (staticX, 0, staticZ). */
	static final ChristmasGeo ground = new ChristmasGeo();
	static int staticX;
	static int staticZ;
	/** Per-frame geometry, relative to the camera. */
	static final ChristmasGeo lit = new ChristmasGeo();
	static final ChristmasGeo glow = new ChristmasGeo();

	private static ChristmasWorld.Snapshot snap;
	private static long scanNanos;
	private static long standNanos;
	private static List<ChristmasWorld.Stand> stands = List.of();
	private static volatile Map<Object, Integer> kinds = new IdentityHashMap<>();
	private static boolean lastSnow, lastGifts;
	private static int lastRadius;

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
	}

	static int kindForName(String name) {
		return name != null && name.trim().equalsIgnoreCase("christmas") ? TREE : SNOWMAN;
	}

	/** Rebuilds what changed and this frame's moving parts. Returns false when there is nothing to draw. */
	static boolean update(ChristmasModule m) {
		lit.clear();
		glow.clear();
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
		if (m.stands && now - standNanos > 300_000_000L) {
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
		if (m.stands) {
			for (ChristmasWorld.Stand s : stands) {
				double[] p = ChristmasWorld.pos(s.entity());
				double dx = p[0] - cam[0], dy = p[1] - cam[1], dz = p[2] - cam[2];
				if (dx * dx + dz * dz > 96 * 96) {
					continue;
				}
				Matrix4f base = new Matrix4f().translate((float) dx, (float) dy, (float) dz)
						.rotateY((float) Math.toRadians(-ChristmasWorld.yaw(s.entity())));
				int light = ChristmasWorld.light(p[0], p[1] + 1, p[2]);
				if (kindForName(s.name()) == TREE) {
					tree(base, t, light, s.entity().hashCode());
				} else {
					snowman(base, t, light, s.entity().hashCode());
				}
			}
		}
		if (m.snowfall && snap != null) {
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
					int sides = 8;   // the top
					// a side only where the neighbour has no snow at this height (or none at all)
					sides |= side(s, x - 1, z, y) ? 0 : 1;
					sides |= side(s, x + 1, z, y) ? 0 : 2;
					sides |= side(s, x, z - 1, y) ? 0 : 16;
					sides |= side(s, x, z + 1, y) ? 0 : 32;
					ground.box(id, x0, y, z0, x0 + 1, y + SNOW_HEIGHT, z0 + 1, ChristmasGeo.SNOW, light, sides);
				}
			}
		}
		if (m.gifts) {
			for (int[] c : s.chests) {
				gift(ground, id, c[0] - s.cx, c[1], c[2] - s.cz, c[3], c[0] * 31 + c[1] * 17 + c[2] * 7);
			}
		}
	}

	private static boolean side(ChristmasWorld.Snapshot s, int x, int z, int y) {
		if (!s.inside(x, z)) {
			return true;
		}
		int i = s.index(x, z);
		return s.snow[i] && s.top[i] + 1 == y;
	}

	/** A chest wrapped as a present: paper, a ribbon over it both ways and a bow. */
	private static void gift(ChristmasGeo g, Matrix4f id, float x, float y, float z, int light, int seed) {
		int[] papers = {ChristmasGeo.RED, ChristmasGeo.BLUE, ChristmasGeo.GREEN2, ChristmasGeo.PURPLE};
		int[] ribbons = {ChristmasGeo.GOLD, ChristmasGeo.SILVER, ChristmasGeo.WHITE, ChristmasGeo.GOLD};
		int k = Math.floorMod(seed, papers.length);
		int paper = papers[k], ribbon = ribbons[k];
		float e = 0.004f;
		g.box(id, x + 0.0625f - e, y - e, z + 0.0625f - e, x + 0.9375f + e, y + 0.875f + e, z + 0.9375f + e, paper, light);
		float a = 0.4f, b = 0.6f;
		g.box(id, x + a, y - 2 * e, z + 0.0625f - 2 * e, x + b, y + 0.875f + 2 * e, z + 0.9375f + 2 * e, ribbon, light);
		g.box(id, x + 0.0625f - 3 * e, y - 3 * e, z + a, x + 0.9375f + 3 * e, y + 0.875f + 3 * e, z + b, ribbon, light);
		// bow: two loops and a knot
		Matrix4f bow = new Matrix4f().translate(x + 0.5f, y + 0.875f, z + 0.5f).rotateY((float) Math.toRadians(seed % 4 * 22));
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
		int count = (int) (m.density * 9);
		float span = Math.min(m.radius, 22);
		float height = 22;
		for (int i = 0; i < count; i++) {
			int h = i * 0x9E3779B1;
			float fx = ((h >>> 3 & 0x3FF) / 1023f * 2 - 1) * span;
			float fz = ((h >>> 13 & 0x3FF) / 1023f * 2 - 1) * span;
			float phase = (h >>> 23 & 0x1FF) / 511f;
			float speed = 1.1f + (h & 7) * 0.12f;
			float fall = (t * speed / height + phase) % 1f;
			float y = (float) cam[1] + 14 - fall * height;
			float wx = fx + (float) Math.sin(t * 0.7 + phase * 40) * 0.6f;
			float wz = fz + (float) Math.cos(t * 0.5 + phase * 31) * 0.6f;
			int bx = (int) Math.floor(cam[0] + wx), bz = (int) Math.floor(cam[2] + wz);
			if (!s.inside(bx, bz)) {
				continue;
			}
			int idx = s.index(bx, bz);
			if (s.top[idx] == Integer.MIN_VALUE || y < s.top[idx] + 1.2f) {
				continue;
			}
			int light = s.snow[idx] ? s.light[idx] : 0xF000F0;
			float size = 0.035f + (h >>> 5 & 3) * 0.012f;
			lit.billboard(wx, y - (float) cam[1], wz, size, rx, rz, nx, nz, ChristmasGeo.WHITE, light);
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
}
