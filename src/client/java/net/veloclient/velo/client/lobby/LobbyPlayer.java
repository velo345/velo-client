package net.veloclient.velo.client.lobby;

/**
 * You in the stored place, and the camera that looks at you: the skin's boxes as plain quads (both renderers draw them),
 * the way they come together and fall apart, and the shot kept out of the blocks. No game types.
 */
final class LobbyPlayer {

	/** Base and overlay of six boxes, six faces each. */
	static final int QUADS = 72;
	/** Per vertex: position, skin u/v (0..1), normal. */
	static final int FLOATS = 8;
	static final float ARRIVE = 0.95f, LEAVE = 0.6f;

	private static final float PIXEL = 0.9375f / 16;

	/** Full blocks of the place, for keeping the camera free. */
	interface Full {
		boolean at(int x, int y, int z);
	}

	private LobbyPlayer() {
	}

	// ---- dragging the camera around you (the launcher's numbers) ----

	/** Height of the figure in blocks. */
	static final float TALL = 32 * PIXEL;

	private static final float MOST = 80f;
	private static float goalTurn, goalUp;
	private static volatile float turn, up, lift, pull = 1;
	private static volatile SceneData eased;

	/** A drag in screen pixels: left and right circles you, up and down raises and lowers the camera. Render thread. */
	static void drag(float dx, float dy) {
		// a drag across half a wide screen turns you about an eighth round; one event never counts for more than a
		// short flick (a jumping pointer must not whirl the camera)
		goalTurn += Math.max(-MOST, Math.min(MOST, dx)) * 0.0012f;
		goalUp = Math.max(-0.7f, Math.min(3.5f, goalUp + Math.max(-MOST, Math.min(MOST, dy)) * 0.0025f));
	}

	/** Back to the first view. Render thread. */
	static void rest() {
		goalTurn = goalUp = turn = up = 0;
		eased = null;
	}

	/** Once per drawn frame: glides towards the dragged view, so a wall behind you moves the camera softly. */
	static void step(SceneData data, Full full, float seconds, float dt) {
		float k = Math.min(1, (1 - (float) Math.exp(-dt * 5)) * 1.4f);
		turn += (goalTurn - turn) * k;
		up += (goalUp - up) * k;
		float[] want = clear(data, full, orbit(data, seconds, new float[3], new float[3]));
		float e = eased == data ? Math.min(1, dt * 7) : 1;
		lift += (want[0] - lift) * e;
		pull += (want[1] - pull) * e;
		eased = data;
	}

	/** The height of the ground under the spot: a place saved mid-jump, or drawn with whole cubes, still has you standing. */
	static float ground(SceneData data, Full solid, boolean cubes) {
		int top = (int) Math.floor(data.y - 0.01f);
		int found = -1;
		for (float[] corner : new float[][] {{0, 0}, {-0.3f, -0.3f}, {0.3f, -0.3f}, {-0.3f, 0.3f}, {0.3f, 0.3f}}) {
			int x = (int) Math.floor(data.x + corner[0]), z = (int) Math.floor(data.z + corner[1]);
			for (int y = top; y >= 0 && y > found; y--) {
				if (SceneData.inside(x, y, z) && solid.at(x, y, z)) {
					found = y;
					break;
				}
			}
		}
		return found >= 0 && (cubes || found < top) ? found + 1 : data.y;
	}

	// ---- the camera ----

	/** {@code eye} and {@code to} for the screen's picture: in front of the player, drifting around them a few degrees. */
	static void shot(SceneData data, Full full, float seconds, float[] eye, float[] to) {
		orbit(data, seconds, eye, to);
		float raise = lift, near = pull;
		if (eased != data) {
			float[] want = clear(data, full, eye);
			raise = want[0];
			near = want[1];
		}
		eye[1] += raise;
		float[] mid = {data.x, data.y + 1f, data.z};
		for (int i = 0; i < 3; i++) {
			eye[i] = mid[i] + (eye[i] - mid[i]) * near;
			to[i] = mid[i] + (to[i] - mid[i]) * near;
		}
		float sweep = Intro.sweep();
		if (sweep > 0) {
			// the intro comes down to the spot from high up and to the side
			float cos = (float) Math.cos(1.3f * sweep), sin = (float) Math.sin(1.3f * sweep), out = 1 + 1.1f * sweep;
			float ex = (eye[0] - mid[0]) * out, ez = (eye[2] - mid[2]) * out;
			eye[0] = mid[0] + ex * cos + ez * sin;
			eye[2] = mid[2] - ex * sin + ez * cos;
			eye[1] += 11 * sweep;
		}
	}

	// the camera before it dodges blocks; returns eye
	private static float[] orbit(SceneData data, float seconds, float[] eye, float[] to) {
		double yaw = Math.toRadians(data.yaw) + 0.09 * Math.sin(seconds * 0.11) + 0.03 * Math.sin(seconds * 0.043 + 2);
		float fx = (float) -Math.sin(yaw), fz = (float) Math.cos(yaw), rx = -fz, rz = fx;
		float ex = -fx * 6.2f - rx * 0.7f, ez = -fz * 6.2f - rz * 0.7f;
		float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
		eye[0] = data.x + ex * cos + ez * sin;
		eye[1] = data.y + 1.6f + up;
		eye[2] = data.z - ex * sin + ez * cos;
		to[0] = data.x;
		to[1] = data.y + 1.25f;
		to[2] = data.z;
		return eye;
	}

	// {how far up, how much of the way out} keeps the view of you free
	private static float[] clear(SceneData data, Full full, float[] eye) {
		float best = -1, raise = 0;
		for (float l : new float[] {0, 0.5f, 1.1f, 1.9f, 2.9f}) {
			float k = free(full, data, eye[0], eye[1] + l, eye[2]);
			if (k >= 0.95f) {
				best = 1;
				raise = l;
				break;
			}
			if (k > best + 0.12f) {
				best = k;
				raise = l;
			}
		}
		return new float[] {raise, Math.max(0.3f, best)};
	}

	// how much of the way from the player's head to the camera is free of full blocks
	private static float free(Full full, SceneData data, float ex, float ey, float ez) {
		float dx = ex - data.x, dy = ey - (data.y + 1.5f), dz = ez - data.z;
		float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		int steps = (int) Math.ceil(length * 8);
		for (int i = 1; i <= steps; i++) {
			float t = i / (float) steps;
			int x = (int) Math.floor(data.x + dx * t), y = (int) Math.floor(data.y + 1.5f + dy * t), z = (int) Math.floor(data.z + dz * t);
			if (SceneData.inside(x, y, z) && full.at(x, y, z)) {
				return Math.max(0, t - 0.4f / Math.max(length, 0.5f));
			}
		}
		return 1;
	}

	// ---- the figure ----

	// box: x0 y0 z0 (model pixels, +x on screen right, +z to the front), size, skin u v of base and overlay, pivot y, roll, inflate
	private static void box(float[] out, int[] at, float x0, float y0, float w, float h, float d, int u, int v, float grow, float pivotX,
			float pivotY, float roll, float turn) {
		float x1 = x0 + w + grow, x = x0 - grow, y = y0 - grow, y1 = y0 + h + grow, z = -d / 2 - grow, z1 = d / 2 + grow;
		int iw = (int) w, ih = (int) h, id = (int) d;
		// corners as seen from outside: top left, top right, bottom right, bottom left
		face(out, at, new float[] {x, y1, z1, x1, y1, z1, x1, y, z1, x, y, z1}, u + id, v + id, iw, ih, 0, 0, 1, pivotX, pivotY, roll, turn);
		face(out, at, new float[] {x1, y1, z, x, y1, z, x, y, z, x1, y, z}, u + 2 * id + iw, v + id, iw, ih, 0, 0, -1, pivotX, pivotY, roll, turn);
		face(out, at, new float[] {x, y1, z, x, y1, z1, x, y, z1, x, y, z}, u, v + id, id, ih, -1, 0, 0, pivotX, pivotY, roll, turn);
		face(out, at, new float[] {x1, y1, z1, x1, y1, z, x1, y, z, x1, y, z1}, u + id + iw, v + id, id, ih, 1, 0, 0, pivotX, pivotY, roll, turn);
		face(out, at, new float[] {x, y1, z, x1, y1, z, x1, y1, z1, x, y1, z1}, u + id, v, iw, id, 0, 1, 0, pivotX, pivotY, roll, turn);
		face(out, at, new float[] {x, y, z1, x1, y, z1, x1, y, z, x, y, z}, u + id + iw, v, iw, id, 0, -1, 0, pivotX, pivotY, roll, turn);
	}

	private static void face(float[] out, int[] at, float[] c, int u, int v, int w, int h, float nx, float ny, float nz, float pivotX,
			float pivotY, float roll, float turn) {
		float[] us = {u, u + w, u + w, u}, vs = {v, v, v + h, v + h};
		float cr = (float) Math.cos(roll), sr = (float) Math.sin(roll), ct = (float) Math.cos(turn), st = (float) Math.sin(turn);
		for (int i = 0; i < 4; i++) {
			float px = c[i * 3] - pivotX, py = c[i * 3 + 1] - pivotY, pz = c[i * 3 + 2];
			float qx = px * cr - py * sr + pivotX, qy = px * sr + py * cr + pivotY;
			float tx = qx * ct + pz * st, tz = -qx * st + pz * ct;
			int o = at[0];
			out[o] = tx * PIXEL;
			out[o + 1] = qy * PIXEL;
			out[o + 2] = tz * PIXEL;
			out[o + 3] = us[i] / 64f;
			out[o + 4] = vs[i] / 64f;
			float mx = nx * cr - ny * sr, my = nx * sr + ny * cr;
			out[o + 5] = mx * ct + nz * st;
			out[o + 6] = my;
			out[o + 7] = -mx * st + nz * ct;
			at[0] += FLOATS;
		}
	}

	/** The standing figure around the origin (feet), facing +z, at this moment of its idle. */
	static float[] model(boolean slim, float seconds) {
		float[] out = new float[QUADS * 4 * FLOATS];
		int[] at = {0};
		float arm = slim ? 3 : 4;
		float sway = 0.035f + 0.025f * (float) Math.sin(seconds * 1.6);
		float look = 0.14f * (float) Math.sin(seconds * 0.37) * (float) Math.sin(seconds * 0.11 + 1);
		for (int layer = 0; layer < 2; layer++) {
			boolean over = layer == 1;
			float g = over ? 0.25f : 0;
			box(out, at, -4, 24, 8, 8, 8, over ? 32 : 0, 0, over ? 0.5f : 0, 0, 24, 0, look);
			box(out, at, -4, 12, 8, 12, 4, 16, over ? 32 : 16, g, 0, 0, 0, 0);
			// the player's right arm is on screen left
			box(out, at, -4 - arm, 12, arm, 12, 4, 40, over ? 32 : 16, g, -4, 22, -sway, 0);
			box(out, at, 4, 12, arm, 12, 4, over ? 48 : 32, 48, g, 4, 22, sway, 0);
			box(out, at, -4, 0, 4, 12, 4, 0, over ? 32 : 16, g, 0, 0, 0, 0);
			box(out, at, 0, 0, 4, 12, 4, over ? 0 : 16, 48, g, 0, 0, 0, 0);
		}
		return out;
	}

	/**
	 * The figure in the place, {@code presence} 0 (not there) to 1 (whole): the feet first, every face flying in on a
	 * small swirl; run backwards it comes apart from the head down.
	 */
	static float[] placed(SceneData data, boolean slim, float seconds, float presence) {
		float[] v = model(slim, seconds);
		// facing the first view's camera
		float fx = (float) -Math.sin(Math.toRadians(data.yaw)), fz = (float) Math.cos(Math.toRadians(data.yaw));
		for (int o = 0; o < v.length; o += FLOATS) {
			float x = v[o], z = v[o + 2], nx = v[o + 5], nz = v[o + 7];
			v[o] = -fz * x - fx * z;
			v[o + 2] = fx * x - fz * z;
			v[o + 5] = -fz * nx - fx * nz;
			v[o + 7] = fx * nx - fz * nz;
		}
		if (presence < 1) {
			assemble(v, Math.max(0, presence));
		}
		for (int o = 0; o < v.length; o += FLOATS) {
			v[o] += data.x;
			v[o + 1] += data.y;
			v[o + 2] += data.z;
		}
		return v;
	}

	private static void assemble(float[] v, float p) {
		int quad = 4 * FLOATS;
		for (int i = 0; i < QUADS; i++) {
			float mx = 0, my = 0, mz = 0;
			for (int c = 0; c < 4; c++) {
				int o = i * quad + c * FLOATS;
				mx += v[o] / 4;
				my += v[o + 1] / 4;
				mz += v[o + 2] / 4;
			}
			float height = Math.max(0, Math.min(1, my / 2));
			float chance = (float) (((i * 0x9E3779B9) & 0xFFFFFFFFL) / (double) 0xFFFFFFFFL);
			float own = Math.max(0, Math.min(1, (p - height * 0.45f - chance * 0.15f) / 0.4f));
			// slows down into place
			float left = (1 - own) * (1 - own) * (1 - own);
			float size = own <= 0 ? 0 : (float) Math.sqrt(own);
			float turn = left * (3 + chance * 3);
			float sin = (float) Math.sin(turn), cos = (float) Math.cos(turn);
			float spread = 1 + left * (2 + chance * 2.5f);
			float x = (mx * cos + mz * sin) * spread, y = my + left * (chance * 1.6f - 0.2f), z = (mz * cos - mx * sin) * spread;
			for (int c = 0; c < 4; c++) {
				int o = i * quad + c * FLOATS;
				v[o] = x + (v[o] - mx) * size;
				v[o + 1] = y + (v[o + 1] - my) * size;
				v[o + 2] = z + (v[o + 2] - mz) * size;
			}
		}
	}
}
