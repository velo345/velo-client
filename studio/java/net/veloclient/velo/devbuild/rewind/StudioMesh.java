package net.veloclient.velo.devbuild.rewind;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.util.Arrays;

/** Four-cornered faces with a picture on them, ready to go into the game's queue. */
final class StudioMesh {

	/** x, y, z, u, v, nx, ny, nz per corner. */
	private static final int SIZE = 8;

	private float[] data = new float[SIZE * 64];
	private int[] colors = new int[64];
	private int corners;

	interface Out {
		void corner(float x, float y, float z, int color, float u, float v, float nx, float ny, float nz);
	}

	boolean empty() {
		return corners == 0;
	}

	void corner(double x, double y, double z, double u, double v, double nx, double ny, double nz, int color) {
		if (corners == colors.length) {
			data = Arrays.copyOf(data, data.length * 2);
			colors = Arrays.copyOf(colors, colors.length * 2);
		}
		int o = corners * SIZE;
		data[o] = (float) x;
		data[o + 1] = (float) y;
		data[o + 2] = (float) z;
		data[o + 3] = (float) u;
		data[o + 4] = (float) v;
		data[o + 5] = (float) nx;
		data[o + 6] = (float) ny;
		data[o + 7] = (float) nz;
		colors[corners++] = color;
	}

	/** The same faces somewhere else. */
	StudioMesh moved(Matrix4fc m) {
		StudioMesh out = new StudioMesh();
		out.add(this, m);
		return out;
	}

	void add(StudioMesh o, Matrix4fc m) {
		Matrix4f normal = new Matrix4f();
		m.normal(normal);
		Vector3f p = new Vector3f();
		Vector3f n = new Vector3f();
		for (int i = 0; i < o.corners; i++) {
			int k = i * SIZE;
			m.transformPosition(p.set(o.data[k], o.data[k + 1], o.data[k + 2]));
			normal.transformDirection(n.set(o.data[k + 5], o.data[k + 6], o.data[k + 7])).normalize();
			corner(p.x, p.y, p.z, o.data[k + 3], o.data[k + 4], n.x, n.y, n.z, o.colors[i]);
		}
	}

	/** The same way up for all of it: decides how the game shades it. */
	void normal(double x, double y, double z) {
		for (int i = 0; i < corners; i++) {
			int k = i * SIZE;
			data[k + 5] = (float) x;
			data[k + 6] = (float) y;
			data[k + 7] = (float) z;
		}
	}

	/** Makes all of it see-through. */
	void fade(double alpha) {
		for (int i = 0; i < corners; i++) {
			colors[i] = (int) Math.round((colors[i] >>> 24) * Math.max(0, Math.min(1, alpha))) << 24 | colors[i] & 0xFFFFFF;
		}
	}

	void each(Out out) {
		for (int i = 0; i < corners; i++) {
			int k = i * SIZE;
			out.corner(data[k], data[k + 1], data[k + 2], colors[i], data[k + 3], data[k + 4], data[k + 5], data[k + 6], data[k + 7]);
		}
	}
}
