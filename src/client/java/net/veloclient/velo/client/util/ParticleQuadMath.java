package net.veloclient.velo.client.util;

/**
 * Corner positions of a camera-facing particle quad, for Velo's particle vertex writers. Vanilla (and Sodium) rotate
 * each of the four corners (+-1, +-1, 0) by the particle's quaternion separately - four full rotations, each with its own
 * normalising division, one new vector each. The corners are +-column0 +-column1 of the same rotation, so the matrix is
 * built once and the corners are a single add each. The float operations are the ones JOML does for these corners
 * (the products by +-1 are exact), so the positions are bit-identical to {@code new Vector3f(cx, cy, 0).rotate(q).mul(size).add(x, y, z)}.
 */
public final class ParticleQuadMath {

	private ParticleQuadMath() {
	}

	/**
	 * Writes the 4 corners (x, y, z each) into {@code out[0..11]} in vanilla's vertex order: (1,-1), (1,1), (-1,1), (-1,-1).
	 */
	public static void corners(float[] out, float qx, float qy, float qz, float qw, float size, float x, float y, float z) {
		float w2 = qw * qw;
		float x2 = qx * qx;
		float y2 = qy * qy;
		float z2 = qz * qz;
		float zw = qz * qw;
		float xy = qx * qy;
		float xz = qx * qz;
		float yw = qy * qw;
		float yz = qy * qz;
		float xw = qx * qw;
		float k = 1.0f / (x2 + y2 + z2 + w2);
		// column 0 (image of +x) and column 1 (image of +y) of the rotation
		float ax = (x2 - y2 - z2 + w2) * k;
		float ay = 2.0f * (xy + zw) * k;
		float az = 2.0f * (xz - yw) * k;
		float bx = 2.0f * (xy - zw) * k;
		float by = (y2 - x2 - z2 + w2) * k;
		float bz = 2.0f * (yz + xw) * k;
		// (1,-1)
		out[0] = (ax - bx) * size + x;
		out[1] = (ay - by) * size + y;
		out[2] = (az - bz) * size + z;
		// (1,1)
		out[3] = (ax + bx) * size + x;
		out[4] = (ay + by) * size + y;
		out[5] = (az + bz) * size + z;
		// (-1,1)
		out[6] = (bx - ax) * size + x;
		out[7] = (by - ay) * size + y;
		out[8] = (bz - az) * size + z;
		// (-1,-1)
		out[9] = (-ax - bx) * size + x;
		out[10] = (-ay - by) * size + y;
		out[11] = (-az - bz) * size + z;
	}
}
