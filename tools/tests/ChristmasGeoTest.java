package net.veloclient.velo.dev.christmas;

import org.joml.Matrix4f;

/** Standalone with ChristmasGeo and JOML on the classpath. Run with -ea. */
public class ChristmasGeoTest {
	public static void main(String[] args) {
		ChristmasGeo geo = new ChristmasGeo();
		Matrix4f pose = new Matrix4f().translation(10, 20, 30);
		int faces = 0;
		for (int mask = 0; mask < 64; mask++) {
			int start = geo.size;
			geo.box(pose, 0, 0, 0, 1, 1, 1, mask % 24, 0xF000F0, mask);
			faces += Integer.bitCount(mask);
			assert geo.vertices() == faces * 4;
			assert geo.size == faces * 18;
			int seen = 0;
			for (int f = start; f < geo.size; f += ChristmasGeo.FACE_SIZE) {
				float[] d = geo.data;
				assert d[f] == ChristmasGeo.cellU(mask % 24);
				assert d[f + 1] == ChristmasGeo.cellV(mask % 24);
				assert Float.floatToRawIntBits(d[f + 5]) == 0xF000F0;
				for (int axis = 0; axis < 3; axis++) {
					float normal = d[f + 2 + axis];
					if (normal != 0) {
						assert Math.abs(normal) == 1;
						seen |= 1 << (2 * axis + (normal > 0 ? 1 : 0));
						for (int corner = 0; corner < 4; corner++) {
							assert d[f + 6 + 3 * corner + axis] == 10 * (axis + 1) + (normal > 0 ? 1 : 0);
						}
					}
				}
			}
			assert seen == mask;
		}
		geo.clear();
		geo.billboard(1, 2, 3, 1, 1, 0, 0, 1, ChristmasGeo.WHITE, 0xA000B0);
		assert geo.vertices() == 4;
		assert Float.floatToRawIntBits(geo.data[5]) == 0xA000B0;
		assert java.util.Arrays.equals(java.util.Arrays.copyOfRange(geo.data, 6, 18),
				new float[] {0, 1, 3, 2, 1, 3, 2, 3, 3, 0, 3, 3});
	}
}
