package net.veloclient.velo.client.lobby;

import java.util.stream.IntStream;

/**
 * Baked sun (or moon) shadows: one parallel ray per texel is walked through the captured blocks and the height of its
 * first hit along the light is kept. Slabs, stairs, fences and leaves cast their own shape. Runs once, off the game thread.
 */
final class SceneShadow {

	static final float NOTHING = -10_000f;

	/** Per palette entry: null casts nothing, an empty array is a full block, otherwise boxes of 6 floats. */
	final float[][] shapes;
	final boolean[] leaves;
	private final SceneData data;

	/** Light direction (towards the light) and the two map axes. */
	final float[] s = new float[3], u = new float[3], v = new float[3];
	float centerU, centerV, scale;
	int size;
	float[] map;

	SceneShadow(SceneData data, float[][] shapes, boolean[] leaves) {
		this.data = data;
		this.shapes = shapes;
		this.leaves = leaves;
	}

	private static float dot(float[] a, float x, float y, float z) {
		return a[0] * x + a[1] * y + a[2] * z;
	}

	void bake(float sx, float sy, float sz, int texels) {
		size = texels;
		s[0] = sx;
		s[1] = sy;
		s[2] = sz;
		float flat = (float) Math.sqrt(sx * sx + sz * sz);
		if (flat < 1e-4f) {
			u[0] = 1;
		} else {
			u[0] = sz / flat;
			u[2] = -sx / flat;
		}
		v[0] = s[1] * u[2] - s[2] * u[1];
		v[1] = s[2] * u[0] - s[0] * u[2];
		v[2] = s[0] * u[1] - s[1] * u[0];
		int low = 0, high = top();
		float minU = Float.MAX_VALUE, maxU = -minU, minV = minU, maxV = -minU;
		for (int c = 0; c < 8; c++) {
			float x = (c & 1) * SceneData.SIZE, y = (c & 2) == 0 ? low : high, z = (c >> 2) * SceneData.SIZE;
			float a = dot(u, x, y, z), b = dot(v, x, y, z);
			minU = Math.min(minU, a);
			maxU = Math.max(maxU, a);
			minV = Math.min(minV, b);
			maxV = Math.max(maxV, b);
		}
		centerU = (minU + maxU) / 2;
		centerV = (minV + maxV) / 2;
		float half = Math.max(maxU - minU, maxV - minV) / 2 + 0.5f;
		scale = 0.5f / half;
		float[] out = new float[texels * texels];
		IntStream.range(0, texels).parallel().forEach(row -> {
			float b = centerV + ((row + 0.5f) / texels - 0.5f) * 2 * half;
			for (int col = 0; col < texels; col++) {
				float a = centerU + ((col + 0.5f) / texels - 0.5f) * 2 * half;
				out[row * texels + col] = trace(u[0] * a + v[0] * b, u[1] * a + v[1] * b, u[2] * a + v[2] * b, high);
			}
		});
		map = out;
	}

	private int top() {
		for (int y = SceneData.HEIGHT - 1; y > 0; y--) {
			for (int i = y * SceneData.LAYER, end = i + SceneData.LAYER; i < end; i++) {
				if (shapes[data.blocks[i]] != null) {
					return y + 1;
				}
			}
		}
		return 1;
	}

	// The ray p + t*s from high t downwards; returns the t of the first hit (= its height along the light).
	private float trace(float px, float py, float pz, int high) {
		float t0 = -1e9f, t1 = 1e9f;
		float[] p = {px, py, pz};
		float[] max = {SceneData.SIZE, high, SceneData.SIZE};
		for (int axis = 0; axis < 3; axis++) {
			if (Math.abs(s[axis]) < 1e-6f) {
				if (p[axis] < 0 || p[axis] >= max[axis]) {
					return NOTHING;
				}
				continue;
			}
			float a = -p[axis] / s[axis], b = (max[axis] - p[axis]) / s[axis];
			t0 = Math.max(t0, Math.min(a, b));
			t1 = Math.min(t1, Math.max(a, b));
		}
		if (t1 <= t0) {
			return NOTHING;
		}
		float t = t1 - 1e-3f;
		int x = clamp(px + s[0] * t, SceneData.SIZE), y = clamp(py + s[1] * t, high), z = clamp(pz + s[2] * t, SceneData.SIZE);
		int stepX = s[0] > 0 ? -1 : 1, stepY = s[1] > 0 ? -1 : 1, stepZ = s[2] > 0 ? -1 : 1;
		float dx = s[0] == 0 ? 1e9f : Math.abs(1 / s[0]), dy = s[1] == 0 ? 1e9f : Math.abs(1 / s[1]), dz = s[2] == 0 ? 1e9f : Math.abs(1 / s[2]);
		float nextX = s[0] == 0 ? -1e9f : (x + (stepX < 0 ? 0 : 1) - px) / s[0];
		float nextY = s[1] == 0 ? -1e9f : (y + (stepY < 0 ? 0 : 1) - py) / s[1];
		float nextZ = s[2] == 0 ? -1e9f : (z + (stepZ < 0 ? 0 : 1) - pz) / s[2];
		for (int i = 0; i < 400; i++) {
			int block = data.blocks[SceneData.index(x, y, z)];
			float[] shape = shapes[block];
			if (shape != null) {
				if (shape.length == 0) {
					if (!leaves[block] || !hole(px + s[0] * t, py + s[1] * t, pz + s[2] * t)) {
						return t;
					}
				} else {
					float hit = boxes(shape, px - x, py - y, pz - z);
					if (hit > NOTHING) {
						return hit;
					}
				}
			}
			if (nextX >= nextY && nextX >= nextZ) {
				t = nextX;
				nextX -= dx;
				x += stepX;
				if (x < 0 || x >= SceneData.SIZE) {
					return NOTHING;
				}
			} else if (nextY >= nextZ) {
				t = nextY;
				nextY -= dy;
				y += stepY;
				if (y < 0 || y >= high) {
					return NOTHING;
				}
			} else {
				t = nextZ;
				nextZ -= dz;
				z += stepZ;
				if (z < 0 || z >= SceneData.SIZE) {
					return NOTHING;
				}
			}
		}
		return NOTHING;
	}

	private static int clamp(float value, int size) {
		return Math.max(0, Math.min(size - 1, (int) Math.floor(value)));
	}

	// leaves let light through in small patches, on a quarter block grid
	private static boolean hole(float x, float y, float z) {
		int h = (int) Math.floor(x * 4) * 374761393 + (int) Math.floor(y * 4) * 668265263 + (int) Math.floor(z * 4) * 1274126177;
		h = (h ^ h >>> 13) * 1103515245;
		return (h >>> 16 & 255) < 80;
	}

	private float boxes(float[] shape, float px, float py, float pz) {
		float best = NOTHING;
		for (int i = 0; i < shape.length; i += 6) {
			float t0 = -1e9f, t1 = 1e9f;
			for (int axis = 0; axis < 3; axis++) {
				float p = axis == 0 ? px : axis == 1 ? py : pz;
				if (Math.abs(s[axis]) < 1e-6f) {
					if (p < shape[i + axis] || p > shape[i + 3 + axis]) {
						t1 = -1e9f;
					}
					continue;
				}
				float a = (shape[i + axis] - p) / s[axis], b = (shape[i + 3 + axis] - p) / s[axis];
				t0 = Math.max(t0, Math.min(a, b));
				t1 = Math.min(t1, Math.max(a, b));
			}
			if (t1 > t0) {
				best = Math.max(best, t1);
			}
		}
		return best;
	}

	/** 1 in the sun, 0 in shadow, for one point (the players' own light). */
	float lit(float x, float y, float z) {
		if (map == null) {
			return 1;
		}
		int a = (int) (((dot(u, x, y, z) - centerU) * scale + 0.5f) * size), b = (int) (((dot(v, x, y, z) - centerV) * scale + 0.5f) * size);
		return a < 0 || b < 0 || a >= size || b >= size || map[b * size + a] < dot(s, x, y, z) + 0.05f ? 1 : 0;
	}
}
