package net.veloclient.velo.client.cosmetics.aura;

import java.util.List;

/**
 * Hand and foot effects: pixel-art flames, ice, lightning, smoke and wind that ride on an arm or a leg (bodywear items
 * {@code wear_fx_<id>} in the wrist and ankle slots, drawn by code like auras - no mesh). Plain Java, no game classes.
 *
 * <p>Everything is built in the limb's own space, as bodywear meshes are: skin pixels from the limb's middle line (x to
 * the side, y DOWN from the shoulder / hip pivot, so a hand is at y 6-10 and a sole at y 12), and handed to
 * {@link AuraEffects.Out#quad} in blocks (pixels / 16). Each effect is a few dozen upright cards textured with the
 * 16 x 16 pixel sprites of the aura atlas (tools/cosmetics/limb_fx_art.py): a card stands on the limb's surface and rises
 * along the world's up (so flames lick upwards whatever the arm does), sways and flickers on its own phase. Flames are
 * four nested sprites (dark rim, body, bright inside, white core) tinted from one palette, so a picked colour gives a
 * whole flame in that hue. Nothing keeps state; every effect is a pure function of the time, so any number of wearers
 * costs no memory, and the launcher's port draws exactly the same cards.
 *
 * <p>Not thread safe (scratch fields): called on the render thread only.
 */
public final class LimbEffects {

	public static final String ID_PREFIX = "fx_";
	/** The hand effects (wrist slot), then the foot effects (ankle slot). */
	public static final List<String> HANDS = List.of("flamegloves", "frostgloves", "voltgloves");
	public static final List<String> FEET = List.of("flameboots", "voidboots", "galeboots");

	private static final float TAU = (float) (Math.PI * 2);
	private static final float PX = 1f / 16f;

	// The sprites (atlas sub-cells 21..52, see limb_fx_art.sprites()).
	private static final int FIRE = AuraEffects.PIXEL_SHAPES + 21; // 4 layers x 4 frames
	private static final int SPIKE = AuraEffects.PIXEL_SHAPES + 37; // 3 shapes
	private static final int SPIKE_HI = AuraEffects.PIXEL_SHAPES + 40;
	private static final int SNOWFLAKE = AuraEffects.PIXEL_SHAPES + 41;
	private static final int BOLT = AuraEffects.PIXEL_SHAPES + 42; // 3 shapes
	private static final int BOLT_CORE = AuraEffects.PIXEL_SHAPES + 45;
	private static final int PUFF = AuraEffects.PIXEL_SHAPES + 48; // 2 shapes
	private static final int LEAF = AuraEffects.PIXEL_SHAPES + 50;
	private static final int SWIRL = AuraEffects.PIXEL_SHAPES + 51;
	private static final int SWOOSH = AuraEffects.PIXEL_SHAPES + 52;

	private static final float[] Q = new float[12];
	/** {@link #across}' result. */
	private static float tx, ty, tz;

	private LimbEffects() {
	}

	/** The effect id of a bodywear id ("fx_flamegloves" -> "flamegloves"), or null for ordinary bodywear. */
	public static String effect(String wearId) {
		if (wearId == null || !wearId.startsWith(ID_PREFIX)) {
			return null;
		}
		String id = wearId.substring(ID_PREFIX.length());
		return HANDS.contains(id) || FEET.contains(id) ? id : null;
	}

	/** Draws effect {@code id} on one limb with a wide limb, world up = the limb's up, full detail. */
	public static void draw(String id, boolean left, float time, float swing, float amount, int rgb, AuraEffects.Out out) {
		draw(id, left, time, swing, amount, rgb, 2f, 0f, -1f, 0f, 1f, out);
	}

	/**
	 * Draws effect {@code id} on one limb.
	 *
	 * @param left   the left limb
	 * @param time   seconds, running
	 * @param swing  the walk cycle's position (the renderer's limb angle)
	 * @param amount how much the wearer is walking, 0..1 (the renderer's limb distance)
	 * @param rgb    a picked colour, or -1 for the effect's own
	 * @param half   half the limb's width in pixels (2 a wide arm or a leg, 1.5 a slim arm)
	 * @param ux     the world's up in the limb's space (a unit vector; (0, -1, 0) when the limb hangs straight)
	 * @param detail 1 = everything; below 0.75 no halo and fewer embers; below 0.4 fewer tongues and layers too (far away or Lite)
	 */
	public static void draw(String id, boolean left, float time, float swing, float amount, int rgb, float half, float ux, float uy, float uz, float detail, AuraEffects.Out out) {
		float len = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
		if (len < 1e-3f) {
			ux = 0;
			uy = -1;
			uz = 0;
		} else {
			ux /= len;
			uy /= len;
			uz /= len;
		}
		float move = Math.max(0, Math.min(1, amount));
		switch (id) {
			case "flamegloves" -> fire(out, false, left, time, 0, half, ux, uy, uz, detail, firePalette(rgb), 1.3f, 1.2f, 8, true);
			case "flameboots" -> fire(out, true, left, time, move, half, ux, uy, uz, detail, firePalette(rgb), 1.12f, 1f, 8, true);
			case "frostgloves" -> frost(out, left, time, half, ux, uy, uz, detail, rgb);
			case "voltgloves" -> volt(out, left, time, half, ux, uy, uz, detail, rgb);
			case "voidboots" -> voidFlames(out, left, time, move, half, ux, uy, uz, detail, rgb);
			default -> gale(out, left, time, swing, move, half, ux, uy, uz, detail, rgb);
		}
	}

	/** An effect's own main colour (for catalog accents). */
	public static int accent(String id) {
		return switch (id) {
			case "flamegloves", "flameboots" -> 0xFF7A14;
			case "frostgloves" -> 0x8FDCFF;
			case "voltgloves" -> 0x62B6FF;
			case "voidboots" -> 0x8E4BFF;
			default -> 0x5CE070;
		};
	}

	// ---- flames ----

	/** Dark rim, body, bright inside, white core: a fire's own colours, or one hue shaded for a picked colour. */
	private static int[] firePalette(int rgb) {
		if (rgb < 0) {
			return new int[] {0xD1300F, 0xFF7A14, 0xFFC22E, 0xFFF6C0};
		}
		return new int[] {mix(rgb, 0x000000, 0.42f), rgb, mix(rgb, 0xFFFFFF, 0.5f), mix(rgb, 0xFFFFFF, 0.86f)};
	}

	/** A ring of flame tongues wrapped round the limb's end, licking upwards, with sparks rising off them. */
	private static void fire(AuraEffects.Out out, boolean feet, boolean left, float time, float move, float half, float ux, float uy, float uz, float detail, int[] pal, float scale, float tall,
			int count, boolean sparks) {
		int tongues = detail >= 0.75f ? count : detail >= 0.4f ? count - 2 : count - 3;
		int layers = detail >= 0.4f ? 4 : 3;
		float yb = feet ? 11.9f : 10.4f;
		float ring = half + 0.55f;
		float size = (feet ? 6.6f : 5.4f) * scale;
		int salt = left ? 41 : 7;
		if (detail >= 0.75f) {
			// a soft glow behind the flames, breathing
			float glow = size * 3.0f;
			float cx = ux * size * 0.5f;
			float cy = yb + uy * size * 0.5f;
			float cz = uz * size * 0.5f;
			float alpha = 0.6f + 0.1f * sin(time * 9f + salt) + 0.07f * sin(time * 5.3f);
			across(ux, uy, uz, 1, 0, 0);
			card(out, cx - ux * glow / 2, cy - uy * glow / 2, cz - uz * glow / 2, ux, uy, uz, tx, ty, tz, glow, glow, 0, 0, 0, false, 0, pal[1], alpha);
			across(ux, uy, uz, 0, 0, 1);
			card(out, cx - ux * glow / 2, cy - uy * glow / 2, cz - uz * glow / 2, ux, uy, uz, tx, ty, tz, glow, glow, 0, 0, 0, false, 0, pal[1], alpha);
		}
		for (int k = 0; k < tongues; k++) {
			float h0 = hash(k, salt);
			float h1 = hash(k, salt + 1);
			float h2 = hash(k, salt + 2);
			float a = (k + 0.5f + 0.22f * (h0 - 0.5f)) * TAU / tongues + (feet ? 0.3f : 0f);
			float cs = cos(a);
			float sn = sin(a);
			float m = Math.max(Math.abs(cs), Math.abs(sn));
			float ph = h1 * TAU;
			float grow = 0.86f + 0.2f * noise(time * (2.6f + h2 * 1.5f) + k * 3.1f, salt) + 0.06f * sin(time * 11f + ph);
			float h = size * tall * (1.0f + 0.3f * h0) * grow * (feet ? 1f + 0.4f * move : 1f);
			float w = size * (0.95f + 0.3f * h2) / (0.6f + 0.4f * tall);
			float lat = (0.9f + 0.7f * h2) * sin(time * (1.9f + 1.4f * h0) + ph);
			float push = 0.25f + 0.5f * sin(time * 1.6f + ph * 2f);
			across(ux, uy, uz, -sn, 0, cs);
			float back = feet ? move * 1.8f : 0f;
			float sx = tx * lat + cs * push;
			float sy = ty * lat;
			float sz = tz * lat + sn * push + back;
			// the picture changes a few times a second, on its own beat for every tongue
			int step = (int) Math.floor(time * (6.2f + 2.4f * h1) + h0 * 9f);
			int frame = (int) (hash(step * 5 + k, salt + 3) * 4) & 3;
			boolean mirror = hash(step * 7 + k, salt + 4) < 0.5f;
			for (int l = 0; l < layers; l++) {
				card(out, cs * ring / m, yb, sn * ring / m, ux, uy, uz, tx, ty, tz, w, h, sx, sy, sz, mirror, AuraEffects.cell(FIRE + l * 4 + frame), pal[l], l == 0 ? 0.95f : 1f);
			}
		}
		int embers = !sparks ? 0 : detail >= 0.75f ? 8 : detail >= 0.4f ? 3 : 0;
		int block = AuraEffects.cell(AuraEffects.PIXEL);
		for (int e = 0; e < embers; e++) {
			float life = 0.8f + 0.8f * hash(e, salt + 5);
			float cyc = time / life + hash(e, salt + 6) * 7f;
			int n = (int) Math.floor(cyc);
			float tau = cyc - n;
			int seed = n * 13 + e;
			float ang = hash(seed, 1) * TAU;
			float r0 = ring * (0.5f + 0.5f * hash(seed, 2));
			float rise = 1.5f + 10f * (float) Math.pow(tau, 0.85f) * (1f + 0.35f * move);
			float drift = sin(tau * 5f + seed) * 0.9f * tau;
			float px = cos(ang) * r0 + drift;
			float pz = sin(ang) * r0 + (feet ? move * 1.5f * tau : 0f);
			float alpha = tau < 0.06f ? tau / 0.06f : (float) Math.pow(1 - tau, 0.6f);
			dot(out, px + ux * rise, yb + uy * rise, pz + uz * rise, 0.5f * (1 - 0.5f * tau) + 0.2f, block, tau < 0.33f ? pal[3] : tau < 0.66f ? pal[2] : pal[1], alpha);
		}
	}

	// ---- ice ----

	private static void frost(AuraEffects.Out out, boolean left, float time, float half, float ux, float uy, float uz, float detail, int rgb) {
		int body = rgb < 0 ? 0xBFE9FF : mix(rgb, 0xFFFFFF, 0.35f);
		int hi = mix(body, 0xFFFFFF, 0.7f);
		int mist = mix(body, 0x70C8FF, 0.35f);
		float ring = half + 0.45f;
		int salt = left ? 53 : 11;
		if (detail >= 0.75f) {
			glow(out, 0, 7.5f, 0, 14f, ux, uy, uz, mix(body, 0x40A8FF, 0.4f), 0.45f + 0.07f * sin(time * 2f + salt));
		}
		// three tiers of crystals: a crown up the wrist, a second row of smaller ones between them lower down, icicles hanging off the fist
		for (int pass = 0; pass < 3; pass++) {
			boolean down = pass == 2;
			int count = pass == 0 ? (detail >= 0.75f ? 8 : detail >= 0.4f ? 6 : 5) : pass == 1 ? (detail >= 0.75f ? 8 : detail >= 0.4f ? 4 : 0) : (detail >= 0.4f ? 5 : 0);
			for (int k = 0; k < count; k++) {
				float h0 = hash(k + pass * 20, salt);
				float h1 = hash(k + pass * 20, salt + 1);
				float a = (k + 0.5f + 0.3f * (h0 - 0.5f) + (pass == 1 ? 0.5f : 0f)) * TAU / count;
				float cs = cos(a);
				float sn = sin(a);
				float tilt = (down ? 0.42f : pass == 1 ? 0.5f : 0.34f) + 0.07f * sin(time * 1.3f + h1 * TAU);
				float size = (down ? 4.0f : pass == 1 ? 3.2f : 5.2f) * (0.8f + 0.5f * h0) * (0.94f + 0.06f * sin(time * 1.4f + h1 * TAU));
				// the spike leans out of the limb: its up is the limb's up (or down) tipped away along the radius
				float su = down ? -1f : 1f;
				float dx = su * ux * cos(tilt) + cs * sin(tilt);
				float dy = su * uy * cos(tilt);
				float dz = su * uz * cos(tilt) + sn * sin(tilt);
				across(dx, dy, dz, -sn, 0, cs);
				float by = down ? 10.2f : pass == 1 ? 8.4f + 0.4f * h1 : 6.2f + 0.8f * h1;
				int glint = (int) (Math.max(0, sin(time * 2.1f + h1 * TAU * 3f) - 0.85f) * 24f);
				int tone = mix(body, 0xFFFFFF, glint / 4f);
				float w = size * 0.8f;
				card(out, cs * ring, by, sn * ring, dx, dy, dz, tx, ty, tz, w, size, 0, 0, 0, h0 < 0.5f, AuraEffects.cell(SPIKE + (k + pass) % 3), tone, 1f);
				if (!down) {
					card(out, cs * ring, by, sn * ring, dx, dy, dz, tx, ty, tz, w, size, 0, 0, 0, h0 < 0.5f, AuraEffects.cell(SPIKE_HI), hi, 0.9f);
				}
			}
		}
		int puffs = detail >= 0.75f ? 6 : detail >= 0.4f ? 3 : 0;
		for (int m = 0; m < puffs; m++) {
			float life = 1.6f + 1.0f * hash(m, salt + 7);
			float cyc = time / life + hash(m, salt + 8) * 5f;
			int n = (int) Math.floor(cyc);
			float tau = cyc - n;
			int seed = n * 11 + m;
			float ang = hash(seed, 3) * TAU;
			float r = ring + 0.3f + 2.6f * tau;
			float sink = 0.5f + 4.5f * tau;
			float alpha = 0.42f * (float) Math.sin(Math.PI * tau);
			dot(out, cos(ang) * r - ux * sink, 9.5f - uy * sink, sin(ang) * r - uz * sink, 1.3f + 2.0f * tau, AuraEffects.cell(PUFF + (seed & 1)), mist, alpha);
		}
		if (detail >= 0.4f) {
			for (int s = 0; s < 3; s++) {
				float tw = 0.5f + 0.5f * sin(time * (2.6f + s * 0.7f) + s * 2.1f + salt);
				float ang = time * 0.5f * (left ? -1 : 1) + s * TAU / 3;
				float r = ring + 1.4f + 0.5f * s;
				dot(out, cos(ang) * r, 6.5f + 1.6f * s + 0.5f * sin(time * 1.3f + s), sin(ang) * r, 0.8f + 0.6f * tw, AuraEffects.cell(SNOWFLAKE), 0xFFFFFF, tw * tw);
			}
		}
	}

	// ---- lightning ----

	private static void volt(AuraEffects.Out out, boolean left, float time, float half, float ux, float uy, float uz, float detail, int rgb) {
		int glowCol = rgb < 0 ? 0x62B6FF : rgb;
		int core = mix(glowCol, 0xFFFFFF, 0.88f);
		int mid = mix(glowCol, 0xFFFFFF, 0.45f);
		float ring = half + 0.45f;
		int salt = left ? 61 : 19;
		float flick = 0.5f + 0.5f * hash((int) Math.floor(time * 24f), salt);
		if (detail >= 0.75f) {
			glow(out, 0, 8f, 0, 15f, ux, uy, uz, glowCol, 0.28f + 0.24f * flick);
		}
		// short arcs crawling over the fist and long ones thrown clear of it, each thrown anew several times a second
		int crawl = detail >= 0.75f ? 8 : detail >= 0.4f ? 5 : 2;
		int far = detail >= 0.75f ? 3 : detail >= 0.4f ? 2 : 1;
		for (int b = 0; b < crawl + far; b++) {
			boolean longer = b >= crawl;
			int frame = (int) Math.floor(time * (longer ? 9.5f : 13f) + b * 0.37f);
			if (hash(frame, salt + 10 + b) < (longer ? 0.25f : 0.15f)) {
				continue;
			}
			float ang = hash(frame, salt + 20 + b) * TAU;
			float elev = longer ? (hash(frame, salt + 30 + b) - 0.35f) * 1.5f : (hash(frame, salt + 30 + b) - 0.5f) * 3.0f;
			float cs = cos(ang);
			float sn = sin(ang);
			// a long arc leaves the limb; a short one runs along its surface, up or down
			float oc = longer ? cos(elev) : 0.18f;
			float dx = cs * oc + ux * sin(elev);
			float dy = uy * sin(elev);
			float dz = sn * oc + uz * sin(elev);
			across(dx, dy, dz, -sn, 0, cs);
			float len = longer ? 4.4f + 4.4f * hash(frame, salt + 40 + b) : 3.2f + 2.8f * hash(frame, salt + 40 + b);
			float by = longer ? 7.2f + 2.8f * hash(frame, salt + 50 + b) : 5.4f + 4.6f * hash(frame, salt + 50 + b);
			int shape = (int) (hash(frame, salt + 60 + b) * 3) % 3;
			boolean mirror = hash(frame, salt + 70 + b) < 0.5f;
			float w = len * 0.9f;
			float ox = cs * ring;
			float oz = sn * ring;
			card(out, ox, by, oz, dx, dy, dz, tx, ty, tz, w, len, 0, 0, 0, mirror, AuraEffects.cell(BOLT + shape), glowCol, 0.85f);
			card(out, ox, by, oz, dx, dy, dz, tx, ty, tz, w, len, 0, 0, 0, mirror, AuraEffects.cell(BOLT_CORE + shape), core, 1f);
			if (longer && detail >= 0.75f) {
				dot(out, ox + dx * len, by + dy * len, oz + dz * len, 1.0f, AuraEffects.cell(AuraEffects.SPARKLE), mid, 0.95f);
			}
		}
		if (detail >= 0.75f) {
			// static: glints popping round the fist
			int step = (int) Math.floor(time * 12f);
			for (int i = 0; i < 5; i++) {
				if (hash(step, salt + 100 + i) < 0.4f) {
					continue;
				}
				float ang = hash(step, salt + 80 + i) * TAU;
				float r = ring + 0.4f + 2.0f * hash(step, salt + 90 + i);
				dot(out, cos(ang) * r, 5.5f + 4.5f * hash(step, salt + 110 + i), sin(ang) * r, 0.55f, AuraEffects.cell(AuraEffects.PSPARK), i % 2 == 0 ? core : mid, 1f);
			}
		}
	}

	// ---- void flames ----

	/** Dark flames with a glowing rim, taller and thinner than a fire's, over a vortex turning on the ground, shedding violet sparks. */
	private static void voidFlames(AuraEffects.Out out, boolean left, float time, float move, float half, float ux, float uy, float uz, float detail, int rgb) {
		int rim = rgb < 0 ? 0xB45BFF : mix(rgb, 0xFFFFFF, 0.12f);
		int[] pal = rgb < 0 ? new int[] {rim, 0x5A1FB0, 0x120628, 0x3A1580} : new int[] {rim, mix(rgb, 0x000000, 0.5f), mix(rgb, 0x000000, 0.9f), mix(rgb, 0x000000, 0.7f)};
		float spin = (left ? -1f : 1f) * time;
		if (detail >= 0.4f) {
			flat(out, 0, 11.92f, 0, 11f, spin * 1.6f, AuraEffects.cell(SWIRL), rim, 0.85f);
			flat(out, 0, 11.9f, 0, 7.4f, -spin * 2.3f, AuraEffects.cell(SWIRL), mix(rim, 0xFFFFFF, 0.4f), 0.65f);
		}
		fire(out, true, left, time + 3.7f, move, half, ux, uy, uz, detail, pal, 0.95f, 1.45f, 6, false);
		int sparks = detail >= 0.75f ? 7 : detail >= 0.4f ? 3 : 0;
		int spark = mix(rim, 0xFFFFFF, 0.5f);
		int salt = left ? 71 : 29;
		for (int e = 0; e < sparks; e++) {
			float life = 0.9f + 0.9f * hash(e, salt + 6);
			float cyc = time / life + hash(e, salt + 7) * 7f;
			int n = (int) Math.floor(cyc);
			float tau = cyc - n;
			int seed = n * 13 + e;
			float ang = hash(seed, 8) * TAU + tau * 2f * (left ? -1 : 1);
			float r = half + 0.7f + 0.9f * hash(seed, 9);
			float rise = 1f + 10f * tau;
			float alpha = tau < 0.08f ? tau / 0.08f : (1 - tau);
			dot(out, cos(ang) * r + ux * rise, 11.5f + uy * rise, sin(ang) * r + uz * rise + move * 1.5f * tau, 0.5f, AuraEffects.cell(AuraEffects.PSPARK), spark, alpha);
		}
	}

	// ---- wind and leaves ----

	/** Streaks of wind spiralling up the leg with leaves caught in them, a ring of wind on the ground. */
	private static void gale(AuraEffects.Out out, boolean left, float time, float swing, float move, float half, float ux, float uy, float uz, float detail, int rgb) {
		int leaf = rgb < 0 ? 0x5CE070 : rgb;
		int wind = rgb < 0 ? 0xE8FFF0 : mix(rgb, 0xFFFFFF, 0.75f);
		float ring = half + 0.7f;
		float side = left ? -1f : 1f;
		int salt = left ? 83 : 37;
		float turn = side * (time * 2.4f + swing * 0.5f);
		// streaks of wind spiralling up the leg, a ring of wind on the ground
		flat(out, 0, 11.85f, 0, 11f, turn * 0.8f, AuraEffects.cell(SWIRL), wind, 0.8f);
		int streaks = detail >= 0.75f ? 12 : detail >= 0.4f ? 7 : 3;
		for (int k = 0; k < streaks; k++) {
			float h0 = hash(k, salt);
			float cyc = time / (1.5f + 0.7f * h0) + k / (float) streaks;
			float tau = cyc - (float) Math.floor(cyc);
			float ang = turn * (1f + 0.3f * h0) + k * TAU / streaks + tau * 2.4f * side;
			float cs = cos(ang);
			float sn = sin(ang);
			across(ux, uy, uz, -sn, 0, cs);
			float size = 3.8f + 1.4f * h0;
			float rise = 0.4f + 8.4f * tau;
			card(out, cs * ring - tx * size * 0.5f * side, 11.6f + uy * rise, sn * ring - tz * size * 0.5f * side + uz * rise, ux, uy, uz, tx, ty, tz, size, size * 0.75f, 0, 0, 0, side < 0,
					AuraEffects.cell(SWOOSH), wind, 0.85f * (float) Math.sin(Math.PI * tau));
		}
		int leaves = detail >= 0.75f ? 11 : detail >= 0.4f ? 6 : 2;
		for (int k = 0; k < leaves; k++) {
			float h0 = hash(k, salt + 9);
			float life = 2.2f + 1.2f * h0;
			float cyc = time / life + k / (float) leaves;
			float tau = cyc - (float) Math.floor(cyc);
			float ang = turn * (1.1f + 0.4f * h0) + k * TAU / leaves + tau * 3f * side;
			float r = ring + 0.9f * sin(tau * 7f + k) + 0.5f;
			float rise = 0.8f + 9.5f * tau;
			float fade = (float) Math.sin(Math.PI * Math.min(1f, tau * 1.1f));
			float spinA = time * (2.2f + 1.5f * h0) + k * 2.1f;
			float cs = cos(ang);
			float sn = sin(ang);
			// a card facing along the radius whose up turns round as the leaf tumbles
			float cu = cos(spinA);
			float su = sin(spinA);
			across(ux, uy, uz, -sn, 0, cs);
			float lx = ux * cu + tx * su;
			float ly = uy * cu + ty * su;
			float lz = uz * cu + tz * su;
			float mx = tx * cu - ux * su;
			float my = ty * cu - uy * su;
			float mz = tz * cu - uz * su;
			float size = 2.8f * (0.85f + 0.3f * h0);
			int tone = mix(leaf, 0x000000, 0.25f * hash(k, salt + 4));
			card(out, cs * r - lx * size / 2, 11.6f + uy * rise - ly * size / 2, sn * r + uz * rise - lz * size / 2, lx, ly, lz, mx, my, mz, size, size, 0, 0, 0, false, AuraEffects.cell(LEAF), tone,
					fade);
		}
		if (detail >= 0.75f) {
			for (int d = 0; d < 5; d++) {
				float tau = frac(time * 0.8f + d * 0.2f);
				float ang = -turn * 1.7f + d * TAU / 5;
				dot(out, cos(ang) * (ring + 0.4f), 11.4f + uy * 8f * tau, sin(ang) * (ring + 0.4f) + uz * 8f * tau, 0.4f, AuraEffects.cell(AuraEffects.PSPARK), wind, (1 - tau) * 0.9f);
			}
		}
	}

	// ---- building blocks (pixels, y down) ----

	/** The unit vector across a card that stands on {@code (ux, uy, uz)}: {@code (ax, ay, az)} made square to it. Result in {@link #tx}. */
	private static void across(float ux, float uy, float uz, float ax, float ay, float az) {
		float d = ax * ux + ay * uy + az * uz;
		float x = ax - d * ux;
		float y = ay - d * uy;
		float z = az - d * uz;
		float l = (float) Math.sqrt(x * x + y * y + z * z);
		if (l < 1e-4f) {
			tx = 1;
			ty = 0;
			tz = 0;
			return;
		}
		tx = x / l;
		ty = y / l;
		tz = z / l;
	}

	/**
	 * A card of {@code w} x {@code h} pixels standing on {@code (bx, by, bz)}, rising along the unit vector u and spreading along the unit
	 * vector a, its top moved by {@code (sx, sy, sz)} (sway), showing {@code cell}, optionally mirrored.
	 */
	private static void card(AuraEffects.Out out, float bx, float by, float bz, float ux, float uy, float uz, float ax, float ay, float az, float w, float h, float sx, float sy, float sz,
			boolean mirror, int cell, int rgb, float alpha) {
		if (alpha <= 0.02f || w <= 0.01f || h <= 0.01f) {
			return;
		}
		float hw = (mirror ? -w : w) / 2;
		float[] c = Q;
		// top-left, bottom-left, bottom-right, top-right
		c[0] = (bx + ux * h - ax * hw + sx) * PX;
		c[1] = (by + uy * h - ay * hw + sy) * PX;
		c[2] = (bz + uz * h - az * hw + sz) * PX;
		c[3] = (bx - ax * hw) * PX;
		c[4] = (by - ay * hw) * PX;
		c[5] = (bz - az * hw) * PX;
		c[6] = (bx + ax * hw) * PX;
		c[7] = (by + ay * hw) * PX;
		c[8] = (bz + az * hw) * PX;
		c[9] = (bx + ux * h + ax * hw + sx) * PX;
		c[10] = (by + uy * h + ay * hw + sy) * PX;
		c[11] = (bz + uz * h + az * hw + sz) * PX;
		out.quad(c, cell, rgb, alpha);
	}

	/** A square sprite of half size r centred on a point, as two crossed upright quads (it reads from every side). */
	private static void dot(AuraEffects.Out out, float x, float y, float z, float r, int cell, int rgb, float alpha) {
		if (alpha <= 0.02f || r <= 0.01f) {
			return;
		}
		float[] c = Q;
		c[0] = (x - r) * PX;
		c[1] = (y - r) * PX;
		c[2] = z * PX;
		c[3] = (x - r) * PX;
		c[4] = (y + r) * PX;
		c[5] = z * PX;
		c[6] = (x + r) * PX;
		c[7] = (y + r) * PX;
		c[8] = z * PX;
		c[9] = (x + r) * PX;
		c[10] = (y - r) * PX;
		c[11] = z * PX;
		out.quad(c, cell, rgb, alpha);
		c[0] = x * PX;
		c[1] = (y - r) * PX;
		c[2] = (z - r) * PX;
		c[3] = x * PX;
		c[4] = (y + r) * PX;
		c[5] = (z - r) * PX;
		c[6] = x * PX;
		c[7] = (y + r) * PX;
		c[8] = (z + r) * PX;
		c[9] = x * PX;
		c[10] = (y - r) * PX;
		c[11] = (z + r) * PX;
		out.quad(c, cell, rgb, alpha);
	}

	/** A soft glow as two crossed cards, {@code size} pixels, centred on a point. */
	private static void glow(AuraEffects.Out out, float x, float y, float z, float size, float ux, float uy, float uz, int rgb, float alpha) {
		float bx = x - ux * size / 2;
		float by = y - uy * size / 2;
		float bz = z - uz * size / 2;
		across(ux, uy, uz, 1, 0, 0);
		card(out, bx, by, bz, ux, uy, uz, tx, ty, tz, size, size, 0, 0, 0, false, 0, rgb, alpha);
		across(ux, uy, uz, 0, 0, 1);
		card(out, bx, by, bz, ux, uy, uz, tx, ty, tz, size, size, 0, 0, 0, false, 0, rgb, alpha);
	}

	/** A sprite lying flat (square to y) turned by {@code rot}, {@code size} pixels across. */
	private static void flat(AuraEffects.Out out, float x, float y, float z, float size, float rot, int cell, int rgb, float alpha) {
		if (alpha <= 0.02f) {
			return;
		}
		float h = size / 2;
		float cr = cos(rot) * h;
		float sr = sin(rot) * h;
		float[] c = Q;
		// the sprite's top towards -z, turned by rot
		c[0] = (x - cr - sr) * PX;
		c[1] = y * PX;
		c[2] = (z + sr - cr) * PX;
		c[3] = (x - cr + sr) * PX;
		c[4] = y * PX;
		c[5] = (z - sr - cr) * PX;
		c[6] = (x + cr + sr) * PX;
		c[7] = y * PX;
		c[8] = (z - sr + cr) * PX;
		c[9] = (x + cr - sr) * PX;
		c[10] = y * PX;
		c[11] = (z + sr + cr) * PX;
		out.quad(c, cell, rgb, alpha);
	}

	// ---- maths ----

	private static float sin(float v) {
		return (float) Math.sin(v);
	}

	private static float cos(float v) {
		return (float) Math.cos(v);
	}

	private static float frac(float v) {
		return v - (float) Math.floor(v);
	}

	private static float hash(int i, int salt) {
		int h = i * 0x27d4eb2d + salt * 0x165667b1;
		h ^= h >>> 15;
		h *= 0x85ebca6b;
		h ^= h >>> 13;
		return (h & 0xFFFFFF) / (float) 0x1000000;
	}

	/** Smooth value noise in 0..1: the hash at whole numbers, eased between them. */
	private static float noise(float x, int salt) {
		int i = (int) Math.floor(x);
		float f = x - i;
		f = f * f * (3 - 2 * f);
		return hash(i, salt) * (1 - f) + hash(i + 1, salt) * f;
	}

	private static int mix(int a, int b, float t) {
		t = Math.max(0, Math.min(1, t));
		int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
		int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return r << 16 | g << 8 | bl;
	}
}
