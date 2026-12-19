package net.veloclient.velo.dev.christmas;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Quads of one palette texture: x, y, z, u, v, nx, ny, nz, packed light (as float bits) per corner. */
final class ChristmasGeo {

	static final int STRIDE = 9;
	static final int SNOW = 0, RED = 1, GOLD = 2, DARK_GREEN = 3, GREEN = 4, BROWN = 5, SILVER = 6, BLUE = 7, BLACK = 8, ORANGE = 9,
			PURPLE = 10, WHITE = 11, GREEN2 = 12, YELLOW = 13, BRIGHT_RED = 14, CYAN = 15,
			SKIN = 16, CHEEK = 17, DARK_RED = 18, GREY = 19, FUR = 20, DARK_BROWN = 21, CHARCOAL = 22, CREAM = 23;

	float[] data = new float[2048];
	int size;

	void clear() {
		size = 0;
	}

	int vertices() {
		return size / STRIDE;
	}

	private void put(float x, float y, float z, float u, float v, float nx, float ny, float nz, int light) {
		if (size + STRIDE > data.length) {
			data = java.util.Arrays.copyOf(data, data.length * 2);
		}
		data[size++] = x;
		data[size++] = y;
		data[size++] = z;
		data[size++] = u;
		data[size++] = v;
		data[size++] = nx;
		data[size++] = ny;
		data[size++] = nz;
		data[size++] = Float.intBitsToFloat(light);
	}

	static float cellU(int cell) {
		return ((cell & 3) * 4 + 2) / 16f;
	}

	static float cellV(int cell) {
		return ((cell >> 2) * 4 + 2) / 32f;
	}

	private final Vector3f t = new Vector3f();
	private final Vector3f n = new Vector3f();

	private void corner(Matrix4f m, float x, float y, float z, float nx, float ny, float nz, int cell, int light) {
		m.transformPosition(x, y, z, t);
		m.transformDirection(nx, ny, nz, n);
		put(t.x, t.y, t.z, cellU(cell), cellV(cell), n.x, n.y, n.z, light);
	}

	/** One quad, corners counter-clockwise seen from outside, through {@code m}. */
	void quad(Matrix4f m, float[] c, float nx, float ny, float nz, int cell, int light) {
		for (int i = 0; i < 4; i++) {
			corner(m, c[i * 3], c[i * 3 + 1], c[i * 3 + 2], nx, ny, nz, cell, light);
		}
	}

	private final float[] q = new float[12];

	private void face(Matrix4f m, int cell, int light, float nx, float ny, float nz, float... c) {
		System.arraycopy(c, 0, q, 0, 12);
		quad(m, q, nx, ny, nz, cell, light);
	}

	/** An axis-aligned box in the frame of {@code m}; {@code sides} = bit mask of -x, +x, -y, +y, -z, +z faces to draw. */
	void box(Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int cell, int light, int sides) {
		if ((sides & 8) != 0) {
			face(m, cell, light, 0, 1, 0, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
		}
		if ((sides & 4) != 0) {
			face(m, cell, light, 0, -1, 0, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
		}
		if ((sides & 32) != 0) {
			face(m, cell, light, 0, 0, 1, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
		}
		if ((sides & 16) != 0) {
			face(m, cell, light, 0, 0, -1, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);
		}
		if ((sides & 2) != 0) {
			face(m, cell, light, 1, 0, 0, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);
		}
		if ((sides & 1) != 0) {
			face(m, cell, light, -1, 0, 0, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
		}
	}

	void box(Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int cell, int light) {
		box(m, x0, y0, z0, x1, y1, z1, cell, light, 63);
	}

	/** A box centred on (cx, cy, cz) with half sizes h. */
	void cube(Matrix4f m, float cx, float cy, float cz, float hx, float hy, float hz, int cell, int light) {
		box(m, cx - hx, cy - hy, cz - hz, cx + hx, cy + hy, cz + hz, cell, light, 63);
	}

	/** A square facing the camera (right / up are unit vectors), centred at (x, y, z). */
	void billboard(float x, float y, float z, float half, float rx, float rz, float nx, float nz, int cell, int light) {
		float ax = rx * half, az = rz * half;
		float u = cellU(cell), v = cellV(cell);
		put(x - ax, y - half, z - az, u, v, nx, 0, nz, light);
		put(x + ax, y - half, z + az, u, v, nx, 0, nz, light);
		put(x + ax, y + half, z + az, u, v, nx, 0, nz, light);
		put(x - ax, y + half, z - az, u, v, nx, 0, nz, light);
	}

	void billboardTall(float x, float y, float z, float halfW, float halfH, float rx, float rz, float nx, float nz, int cell, int light) {
		float ax = rx * halfW, az = rz * halfW;
		float u = cellU(cell), v = cellV(cell);
		put(x - ax, y - halfH, z - az, u, v, nx, 0, nz, light);
		put(x + ax, y - halfH, z + az, u, v, nx, 0, nz, light);
		put(x + ax, y + halfH, z + az, u, v, nx, 0, nz, light);
		put(x - ax, y + halfH, z - az, u, v, nx, 0, nz, light);
	}
}
