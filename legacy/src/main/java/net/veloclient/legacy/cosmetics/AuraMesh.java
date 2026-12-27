package net.veloclient.legacy.cosmetics;

import net.veloclient.velo.client.cosmetics.aura.AuraEffects;

/** The modern client's aura geometry builder (AuraFeatureRenderer.Mesh), without its math library. Keep in step. */
final class AuraMesh implements AuraEffects.Out {
	float[] data = new float[6 * 4 * 1024];
	int size;
	/** Unit x/z direction from the player towards the viewer, for {@link AuraEffects#FACING} sprites. */
	float faceX;
	float faceZ = 1;
	/**
	 * Rise per block towards +z for things lying flat (tan of the tilt). 0 in the world; GUI previews look at the
	 * player dead level, which showed a halo or a ground ring only as a line or from below - there they lean
	 * towards the viewer so their top shows.
	 */
	float flatTilt;
	/** Where the viewer is, in the aura's space (blocks from the feet): decides which sides of a box show ({@link AuraEffects#ONE_SIDED}). */
	float camX;
	float camY = 1.6f;
	float camZ = 4;

	/** Empties the mesh for reuse (keeps its buffer, so building a frame allocates nothing). */
	AuraMesh reset() {
		size = 0;
		return this;
	}

	private long[] order = new long[0];
	private float[] sorted = new float[0];

	/** Puts the quads far to near, seen from the viewer: nothing writes depth, so boxes behind others would show through them. */
	void sort() {
		int quads = size / 48;
		if (order.length < quads) {
			order = new long[quads + 256];
			sorted = new float[(quads + 256) * 48];
		}
		for (int q = 0; q < quads; q++) {
			int o = q * 48;
			// (the middle between two opposite corners)
			float dx = (data[o] + data[o + 12]) / 2 - camX, dy = (data[o + 1] + data[o + 13]) / 2 - camY, dz = (data[o + 2] + data[o + 14]) / 2 - camZ;
			order[q] = (long) Float.floatToRawIntBits(dx * dx + dy * dy + dz * dz) << 32 | (quads - q);
		}
		java.util.Arrays.sort(order, 0, quads);
		for (int q = 0; q < quads; q++) {
			int from = quads - (int) (order[quads - 1 - q] & 0xFFFFFFFFL);
			System.arraycopy(data, from * 48, sorted, q * 48, 48);
		}
		System.arraycopy(sorted, 0, data, 0, quads * 48);
	}

	void vertex(float x, float y, float z, float u, float v, int color) {
		if (size + 6 > data.length) {
			data = java.util.Arrays.copyOf(data, data.length * 2);
		}
		data[size++] = x;
		data[size++] = y;
		data[size++] = z;
		data[size++] = u;
		data[size++] = v;
		data[size++] = Float.intBitsToFloat(color);
	}

	/** Full colour, faded by alpha (the eyes render type blends translucently; the atlas is white with soft alpha). */
	private static int color(int rgb, float alpha) {
		int a = Math.round(Math.max(0, Math.min(1, alpha)) * 255);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	/** Half a texel, so linear filtering never reaches into the neighbouring cell. */
	private static final float INSET_U = 0.5f / (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS);
	private static final float INSET_V = 0.5f / (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS);

	/** A quad from 4 corners (x y z each) showing atlas {@code cell} (8 x 4 grid), seen from both sides. */
	private void quad(float[] c, int cell, int color) {
		quad(c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], c[9], c[10], c[11], cell, color);
	}

	private void quad(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3,
			int cell, int color) {
		if (size + 48 > data.length) {
			data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, size + 48));
		}
		// (pixel-art cells are sub-cells with their own size: AuraEffects.cellX / cellY / cellSize)
		float u0 = AuraEffects.cellX(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS) + INSET_U;
		float v0 = AuraEffects.cellY(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS) + INSET_V;
		float u1 = u0 + AuraEffects.cellSize(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS) - 2 * INSET_U;
		float v1 = v0 + AuraEffects.cellSize(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS) - 2 * INSET_V;
		vertex(x0, y0, z0, u0, v0, color);
		vertex(x1, y1, z1, u0, v1, color);
		vertex(x2, y2, z2, u1, v1, color);
		vertex(x3, y3, z3, u1, v0, color);
		vertex(x3, y3, z3, u1, v0, color);
		vertex(x2, y2, z2, u1, v1, color);
		vertex(x1, y1, z1, u0, v1, color);
		vertex(x0, y0, z0, u0, v0, color);
	}

	@Override
	public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape) {
		sprite(x, y, z, size, rgb, alpha, shape, 0);
	}

	@Override
	public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape, float rot) {
		if (alpha <= 0.01f || size <= 0.001f) {
			return;
		}
		int color = color(rgb, alpha);
		int cell = AuraEffects.cell(shape);
		// Corner offsets turned by rot: (-h, +h) top-left, (-h, -h) bottom-left, (+h, -h), (+h, +h).
		float c = (float) Math.cos(rot) * size;
		float s = (float) Math.sin(rot) * size;
		float ax = -c - s;
		float ay = -s + c;
		float bx = -c + s;
		float by = -s - c;
		if (AuraEffects.facing(shape)) {
			// One upright quad square to the viewer; its right edge along the viewer's right (faceZ, -faceX).
			float rx = faceZ;
			float rz = -faceX;
			quad(x + rx * ax, y + ay, z + rz * ax, x + rx * bx, y + by, z + rz * bx, x - rx * ax, y - ay, z - rz * ax, x - rx * bx, y - by, z - rz * bx,
					cell, color);
			return;
		}
		// Upright quads: v = 0 at the top of the cell.
		if (AuraEffects.upright(shape)) {
			quad(x + ax, y + ay, z, x + bx, y + by, z, x - ax, y - ay, z, x - bx, y - by, z, cell, color);
			quad(x, y + ay, z + ax, x, y + by, z + bx, x, y - ay, z - ax, x, y - by, z - bx, cell, color);
		}
		// Ground plane: the cell's top towards -z, turned by rot.
		if (AuraEffects.flat(shape)) {
			float t = flatTilt;
			quad(x + ax, y - ay * t, z - ay, x + bx, y - by * t, z - by, x - ax, y + ay * t, z + ay, x - bx, y + by * t, z + by, cell, color);
		}
	}

	@Override
	public void quad(float[] c, int cell, int rgb, float alpha) {
		if (alpha <= 0.01f) {
			return;
		}
		if ((cell & AuraEffects.ONE_SIDED) != 0) {
			// A side of a box: only when the viewer is in front of it (normal = down the left edge x along the top edge).
			float ex = c[3] - c[0], ey = c[4] - c[1], ez = c[5] - c[2];
			float fx = c[9] - c[0], fy = c[10] - c[1], fz = c[11] - c[2];
			float nx = ey * fz - ez * fy, ny = ez * fx - ex * fz, nz = ex * fy - ey * fx;
			if (nx * (camX - (c[0] + c[6]) / 2) + ny * (camY - (c[1] + c[7]) / 2) + nz * (camZ - (c[2] + c[8]) / 2) <= 0) {
				return;
			}
			cell &= 0xFFFF;
		}
		quad(c, cell, color(rgb, alpha));
	}

	@Override
	public void panel(float x, float y, float z, float w, float h, float nx, float nz, int cell, int rgb, float alpha) {
		if (alpha <= 0.01f) {
			return;
		}
		// Tangent to the ring (left to right seen from outside).
		float tx = -nz * w / 2;
		float tz = nx * w / 2;
		quad(x + tx, y + h / 2, z + tz, x + tx, y - h / 2, z + tz, x - tx, y - h / 2, z - tz, x - tx, y + h / 2, z - tz, cell, color(rgb, alpha));
	}

	@Override
	public void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha) {
		if (alpha <= 0.01f) {
			return;
		}
		float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
		if (dx * dx + dy * dy + dz * dz < 1e-8f) {
			return;
		}
		// n1 = d x up, n2 = d x n1, both width / 2 long (the modern client's JOML, written out)
		float[] n1 = {-dz, 0f, dx};
		if (n1[0] * n1[0] + n1[2] * n1[2] < 1e-6f) {
			n1 = new float[] {1f, 0f, 0f};
		}
		scale(n1, width / 2);
		float[] n2 = {dy * n1[2] - dz * n1[1], dz * n1[0] - dx * n1[2], dx * n1[1] - dy * n1[0]};
		scale(n2, width / 2);
		int color = color(rgb, alpha);
		for (float[] n : new float[][] {n1, n2}) {
			quad(new float[] {x1 - n[0], y1 - n[1], z1 - n[2], x2 - n[0], y2 - n[1], z2 - n[2], x2 + n[0], y2 + n[1], z2 + n[2], x1 + n[0],
					y1 + n[1], z1 + n[2]}, 2, color);
		}
	}

private static void scale(float[] v, float length) {
	float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
	if (l > 1e-12f) {
		v[0] *= length / l;
		v[1] *= length / l;
		v[2] *= length / l;
	}
}
}
