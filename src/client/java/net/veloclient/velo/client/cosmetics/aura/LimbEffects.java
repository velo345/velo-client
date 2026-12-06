package net.veloclient.velo.client.cosmetics.aura;

import java.util.List;

/**
 * Hand and foot effects: small voxel effects that ride on an arm or a leg (bodywear items {@code wear_fx_<id>} in the
 * wrist and ankle slots, drawn by code like auras - no mesh). Plain Java, no game classes.
 *
 * <p>Everything is built in the limb's own space, as bodywear meshes are: skin pixels from the limb's middle line
 * (x to the side, y DOWN from the shoulder / hip pivot, so a hand is at y 8-10 and a sole at y 12), and handed to
 * {@link AuraEffects.Out#quad} in blocks (pixels / 16). All of it is little shaded boxes showing the aura atlas' block
 * face, one-sided like the voxel auras' boxes; nothing keeps state, so any number of wearers costs no memory.
 */
public final class LimbEffects {

	public static final String ID_PREFIX = "fx_";
	/** The hand effects (wrist slot), then the foot effects (ankle slot). */
	public static final List<String> HANDS = List.of("shards", "sparks", "runes");
	public static final List<String> FEET = List.of("dust", "anklet", "heelwings");

	private static final float TAU = (float) (Math.PI * 2);

	private LimbEffects() {
	}

	/** The effect id of a bodywear id ("fx_shards" -> "shards"), or null for ordinary bodywear. */
	public static String effect(String wearId) {
		if (wearId == null || !wearId.startsWith(ID_PREFIX)) {
			return null;
		}
		String id = wearId.substring(ID_PREFIX.length());
		return HANDS.contains(id) || FEET.contains(id) ? id : null;
	}

	/** An effect's two own colours. */
	public static int[] defaults(String id) {
		return switch (id) {
			case "shards" -> new int[] {0x7FE3FF, 0xF2FBFF};
			case "sparks" -> new int[] {0xFFE85C, 0xFFFFFF};
			case "runes" -> new int[] {0xB06BFF, 0xFF7AD9};
			case "dust" -> new int[] {0xD8CDB8, 0xA89880};
			case "anklet" -> new int[] {0x5CFF9A, 0xE8FFF1};
			default -> new int[] {0xFFFFFF, 0xBFE3FF};
		};
	}

	/**
	 * Draws effect {@code id} on one limb.
	 *
	 * @param left   the left limb (things that sit on the outside are mirrored)
	 * @param time   seconds, running
	 * @param swing  the walk cycle's position (the renderer's limb angle)
	 * @param amount how much the wearer is walking, 0..1 (the renderer's limb distance)
	 * @param rgb    a picked colour, or -1 for the effect's own
	 */
	public static void draw(String id, boolean left, float time, float swing, float amount, int rgb, AuraEffects.Out out) {
		int[] own = defaults(id);
		int a = rgb < 0 ? own[0] : rgb;
		int b = rgb < 0 ? own[1] : mix(rgb, 0xFFFFFF, 0.55f);
		float side = left ? -1 : 1;
		float move = Math.max(0, Math.min(1, amount));
		switch (id) {
			case "shards" -> {
				// A bracer of crystal shards: two rings round the forearm turning against each other, every shard slowly tumbling.
				for (int i = 0; i < 10; i++) {
					int ring = i % 2;
					float ang = side * (ring == 0 ? 1 : -1) * time * 1.5f + i * TAU / 10;
					float r = 3.3f + 0.25f * sin(time * 2.1f + i * 1.7f);
					float y = (ring == 0 ? 6.3f : 8.1f) + 0.3f * sin(time * 1.7f + i * 2.3f);
					cube(out, r * cos(ang), y, r * sin(ang), 0.42f, 0.95f, 0.42f, -ang, 0.35f * sin(time * 1.3f + i), mix(a, b, hash(i, 1)), 1f);
				}
			}
			case "sparks" -> {
				// Little arcs jumping round the fist: each a row of blocks on a zigzag that is thrown anew several times a second.
				for (int arc = 0; arc < 4; arc++) {
					int frame = (int) Math.floor(time * 9 + arc * 0.37f);
					if (hash(frame, 10 + arc) < 0.3f) {
						continue;
					}
					float ang = hash(frame, 20 + arc) * TAU;
					float y = 7.0f + 3.2f * hash(frame, 30 + arc);
					for (int k = 0; k < 6; k++) {
						ang += 0.3f + 0.25f * hash(frame * 7 + k, 40 + arc);
						y += (hash(frame * 7 + k, 50 + arc) - 0.5f) * 1.5f;
						float r = 2.95f + 0.6f * hash(frame * 7 + k, 60 + arc);
						cube(out, r * cos(ang), Math.max(5.5f, Math.min(10.8f, y)), r * sin(ang), 0.38f, 0.38f, 0.38f, -ang, 0, k % 2 == 0 ? b : a, 1f);
					}
				}
				// and a spark or two thrown clear of it
				for (int i = 0; i < 4; i++) {
					float f = frac(time * 1.9f + i * 0.31f);
					int n = (int) Math.floor(time * 1.9f + i * 0.31f);
					float ang = hash(n, 70 + i) * TAU;
					float r = 2.8f + 3.2f * f;
					cube(out, r * cos(ang), 8.6f + (hash(n, 80 + i) - 0.5f) * 3 + 2.5f * f * f, r * sin(ang), 0.22f * (1 - f), 0.22f * (1 - f), 0.22f * (1 - f), time * 6 + i, time * 5,
							a, 1 - f);
				}
			}
			case "runes" -> {
				// A cuff of rune tiles circling the wrist, lighting up one after another; a smaller ring higher up turns the other way.
				for (int i = 0; i < 6; i++) {
					float ang = side * time * 0.9f + i * TAU / 6;
					float lit = Math.max(0, sin(time * 3f - i * TAU / 6));
					cube(out, 3.25f * cos(ang), 8.2f, 3.25f * sin(ang), 0.14f, 0.72f, 0.72f, -ang, 0, mix(mix(a, 0x000000, 0.45f), b, lit), 1f);
					cube(out, 3.42f * cos(ang), 8.2f, 3.42f * sin(ang), 0.05f, 0.3f, 0.3f, -ang, 0, mix(a, 0xFFFFFF, 0.4f + 0.6f * lit), 1f);
				}
				for (int i = 0; i < 4; i++) {
					float ang = -side * time * 1.4f + i * TAU / 4;
					cube(out, 2.95f * cos(ang), 5.9f + 0.2f * sin(time * 2 + i), 2.95f * sin(ang), 0.1f, 0.4f, 0.4f, -ang, 0, mix(a, b, 0.5f), 1f);
				}
			}
			case "dust" -> {
				// Dust kicked up behind the heel with every step: blocks thrown back and up, shrinking; standing still only a
				// mote or two hangs at the ankle.
				float phase = swing * 0.6662f / TAU + (left ? 0.5f : 0f);
				for (int puff = 0; puff < 2; puff++) {
					float f = frac(phase + puff * 0.5f);
					int n = (int) Math.floor(phase + puff * 0.5f);
					for (int k = 0; k < 6; k++) {
						float ang = (hash(n * 9 + k, 3 + puff) - 0.5f) * 2.4f;
						float out1 = (1.2f + 2.8f * hash(n * 9 + k, 4)) * ease(f);
						float h = (0.4f + 0.6f * hash(n * 9 + k, 5)) * 0.8f * (1 - f) * move;
						float up = (1.5f + 3.5f * hash(n * 9 + k, 6)) * f * (1.6f - f);
						cube(out, sin(ang) * (1.2f + out1), 11.6f - up, 1.6f + cos(ang) * out1, h, h, h, f * 5 + k, f * 4, mix(a, b, hash(k, 7)), move * (1 - f * f));
					}
				}
				for (int i = 0; i < 3; i++) {
					float f = frac(time * 0.45f + i / 3f);
					float ang = i * 2.1f + time * 0.6f;
					float h = 0.26f * sin(f * (float) Math.PI) * (1 - move);
					cube(out, 2.9f * cos(ang), 11.4f - 2.6f * f, 2.9f * sin(ang), h, h, h, time + i, time * 0.7f, mix(a, b, i / 2f), 1 - move);
				}
			}
			case "anklet" -> {
				// An anklet of shards circling just above the foot, rising and falling in a slow wave; it spins up as you walk.
				for (int i = 0; i < 8; i++) {
					float ang = side * (time * 1.3f + swing * 0.35f) + i * TAU / 8;
					float y = 10.1f + 0.45f * sin(time * 2.2f + i * TAU / 4);
					cube(out, 3.2f * cos(ang), y, 3.2f * sin(ang), 0.36f, i % 2 == 0 ? 0.62f : 0.4f, 0.36f, -ang + TAU / 8, 0, mix(a, b, i % 2), 1f);
				}
			}
			default -> {
				// Heel wings: three feathers a side on the outside of the ankle, fanned out behind, beating - faster on the move.
				float beat = 0.35f * sin(time * (3.5f + 5f * move)) + 0.15f;
				for (int k = 0; k < 3; k++) {
					float len = 2.3f - 0.45f * k;
					float lift = 0.45f + 0.42f * k + beat * (0.6f + 0.3f * k);
					// each feather runs back (+z) from the ankle and up by its lift; x is the outside of the leg
					float cz = 1.1f + cos(lift) * len;
					float cy = 10.2f + 0.25f * k - sin(lift) * len;
					cube(out, side * -(2.5f + 0.3f * k), cy, cz, 0.2f, 0.42f - 0.05f * k, len, side * -(0.25f + 0.12f * k), lift, mix(a, b, k / 2f), 1f);
				}
			}
		}
	}

	// ---- boxes (as the voxel auras', in limb pixels with y down) ----

	private static void face(AuraEffects.Out out, float x, float y, float z, float nx, float ny, float nz, float ux, float uy, float uz, float vx, float vy, float vz, int rgb,
			float alpha) {
		float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (len < 1e-5f) {
			return;
		}
		// y runs down here: a side facing -y faces up
		float light = Math.max(0.45f, Math.min(1f, 0.72f - 0.28f * ny / len + 0.12f * nx / len));
		float cx = x + nx;
		float cy = y + ny;
		float cz = z + nz;
		float s = 1f / 16f;
		out.quad(new float[] {(cx - ux + vx) * s, (cy - uy + vy) * s, (cz - uz + vz) * s, (cx - ux - vx) * s, (cy - uy - vy) * s, (cz - uz - vz) * s, (cx + ux - vx) * s,
				(cy + uy - vy) * s, (cz + uz - vz) * s, (cx + ux + vx) * s, (cy + uy + vy) * s, (cz + uz + vz) * s}, AuraEffects.cell(AuraEffects.BLOCK) | AuraEffects.ONE_SIDED,
				mix(0x000000, rgb, light), alpha);
	}

	/** A box of half sizes hx, hy, hz turned by {@code yaw} about the limb's length and tipped by {@code tilt}. */
	private static void cube(AuraEffects.Out out, float x, float y, float z, float hx, float hy, float hz, float yaw, float tilt, int rgb, float alpha) {
		if (alpha <= 0.02f || hx <= 0.01f || hy <= 0.01f || hz <= 0.01f) {
			return;
		}
		float cy = cos(yaw);
		float sy = sin(yaw);
		float ct = cos(tilt);
		float st = sin(tilt);
		float ax = cy * hx;
		float az = -sy * hx;
		float bx = sy * st * hy;
		float by = ct * hy;
		float bz = cy * st * hy;
		float cx = sy * ct * hz;
		float cyy = -st * hz;
		float cz = cy * ct * hz;
		face(out, x, y, z, cx, cyy, cz, ax, 0, az, bx, by, bz, rgb, alpha);
		face(out, x, y, z, ax, 0, az, -cx, -cyy, -cz, bx, by, bz, rgb, alpha);
		face(out, x, y, z, -cx, -cyy, -cz, -ax, 0, -az, bx, by, bz, rgb, alpha);
		face(out, x, y, z, -ax, 0, -az, cx, cyy, cz, bx, by, bz, rgb, alpha);
		face(out, x, y, z, bx, by, bz, ax, 0, az, -cx, -cyy, -cz, rgb, alpha);
		face(out, x, y, z, -bx, -by, -bz, ax, 0, az, cx, cyy, cz, rgb, alpha);
	}

	private static float sin(float v) {
		return (float) Math.sin(v);
	}

	private static float cos(float v) {
		return (float) Math.cos(v);
	}

	private static float frac(float v) {
		return v - (float) Math.floor(v);
	}

	private static float ease(float x) {
		return 1 - (1 - x) * (1 - x);
	}

	private static float hash(int i, int salt) {
		int h = i * 0x27d4eb2d + salt * 0x165667b1;
		h ^= h >>> 15;
		h *= 0x85ebca6b;
		h ^= h >>> 13;
		return (h & 0xFFFFFF) / (float) 0x1000000;
	}

	private static int mix(int a, int b, float t) {
		t = Math.max(0, Math.min(1, t));
		int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
		int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return r << 16 | g << 8 | bl;
	}
}
