package net.veloclient.velo.client.util;

/**
 * A model part's matrix from its parent's (parent * translate * rotate Z, Y, X * scale), for GPU entities: it runs for
 * every part of every mob on every frame. A matrix is three rows of four floats, the form the shader reads. Sine and
 * cosine come from a table, like the game's own: the angle is off by less than 0.00005 radians.
 */
public final class PartPose {

	private static final float[] SINE = new float[1 << 16];
	private static final float STEPS = (float) (SINE.length / (Math.PI * 2));

	static {
		for (int i = 0; i < SINE.length; i++) {
			SINE[i] = (float) Math.sin(i / (double) SINE.length * Math.PI * 2);
		}
	}

	private PartPose() {
	}

	/** An affine matrix as rows at {@code into[at]}. */
	public static void root(float[] into, int at, org.joml.Matrix4fc m) {
		into[at] = m.m00();
		into[at + 1] = m.m10();
		into[at + 2] = m.m20();
		into[at + 3] = m.m30();
		into[at + 4] = m.m01();
		into[at + 5] = m.m11();
		into[at + 6] = m.m21();
		into[at + 7] = m.m31();
		into[at + 8] = m.m02();
		into[at + 9] = m.m12();
		into[at + 10] = m.m22();
		into[at + 11] = m.m32();
	}

	/** Writes the matrix at {@code to}; {@code from} is the parent's and must not overlap it. */
	public static void child(float[] stack, int from, int to, float x, float y, float z, float rotX, float rotY, float rotZ,
			float scaleX, float scaleY, float scaleZ) {
		float r00 = 1f, r01 = 0f, r02 = 0f;
		float r10 = 0f, r11 = 1f, r12 = 0f;
		float r20 = 0f, r21 = 0f, r22 = 1f;
		boolean turned = rotX != 0f || rotY != 0f || rotZ != 0f;
		if (turned) {
			int a = step(rotX);
			int b = step(rotY);
			int c = step(rotZ);
			float sx = SINE[a & 0xFFFF], cx = SINE[a + 16384 & 0xFFFF];
			float sy = SINE[b & 0xFFFF], cy = SINE[b + 16384 & 0xFFFF];
			float sz = SINE[c & 0xFFFF], cz = SINE[c + 16384 & 0xFFFF];
			r00 = cz * cy;
			r01 = cz * sy * sx - sz * cx;
			r02 = cz * sy * cx + sz * sx;
			r10 = sz * cy;
			r11 = sz * sy * sx + cz * cx;
			r12 = sz * sy * cx - cz * sx;
			r20 = -sy;
			r21 = cy * sx;
			r22 = cy * cx;
		}
		for (int row = 0; row < 12; row += 4) {
			float m0 = stack[from + row];
			float m1 = stack[from + row + 1];
			float m2 = stack[from + row + 2];
			stack[to + row + 3] = m0 * x + m1 * y + m2 * z + stack[from + row + 3];
			if (turned) {
				stack[to + row] = (m0 * r00 + m1 * r10 + m2 * r20) * scaleX;
				stack[to + row + 1] = (m0 * r01 + m1 * r11 + m2 * r21) * scaleY;
				stack[to + row + 2] = (m0 * r02 + m1 * r12 + m2 * r22) * scaleZ;
			} else {
				stack[to + row] = m0 * scaleX;
				stack[to + row + 1] = m1 * scaleY;
				stack[to + row + 2] = m2 * scaleZ;
			}
		}
	}

	/** Whether the matrix at {@code at} turns faces inside out (negative determinant). */
	public static boolean mirrored(float[] m, int at) {
		return m[at] * (m[at + 5] * m[at + 10] - m[at + 6] * m[at + 9])
				- m[at + 1] * (m[at + 4] * m[at + 10] - m[at + 6] * m[at + 8])
				+ m[at + 2] * (m[at + 4] * m[at + 9] - m[at + 5] * m[at + 8]) < 0f;
	}

	private static int step(float angle) {
		float steps = angle * STEPS;
		return (int) (steps < 0f ? steps - 0.5f : steps + 0.5f);
	}
}
