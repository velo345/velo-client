package net.veloclient.velo.client.gui.sky;

/**
 * The sky as the game will show it, drawn in software (works on every graphics backend): for each pixel of a small
 * picture the view direction is turned into panorama coordinates exactly as the Custom Skybox shader does it
 * (longitude from atan(x, -z): north in the middle of the panorama, east to the right; latitude from asin(y): zenith
 * at the top row) and the panorama is sampled there. Plain Java.
 */
public final class SkyView3d {

	private SkyView3d() {
	}

	/** The module's look settings the preview applies, so it matches the game. */
	public static final class Look {
		/** Rotation as a fraction of a full turn. */
		public double turn;
		public float brightness = 1f;
		public float saturation = 1f;
		public float tintR = 1f;
		public float tintG = 1f;
		public float tintB = 1f;
	}

	/** Something drawn over the panorama (a picture being placed): ARGB at image pixel coordinates, 0 = nothing. */
	public interface Overlay {
		int at(double x, double y);
	}

	/**
	 * @param yaw degrees, 0 = looking north, 90 = east
	 * @param pitch degrees, positive = up
	 * @param fov vertical field of view in degrees
	 * @param guides draws the horizon and the sun's path into the picture
	 */
	public static void render(int[] out, int w, int h, float yaw, float pitch, float fov, SkyDoc doc, Look look, Overlay overlay, boolean guides) {
		double ya = Math.toRadians(yaw);
		double pa = Math.toRadians(pitch);
		double sy = Math.sin(ya);
		double cy = Math.cos(ya);
		double sp = Math.sin(pa);
		double cp = Math.cos(pa);
		double fx = sy * cp;
		double fy = sp;
		double fz = -cy * cp;
		double rx = cy;
		double rz = sy;
		double ux = -sy * sp;
		double uy = cp;
		double uz = cy * sp;
		double tanHalf = Math.tan(Math.toRadians(fov) / 2);
		double aspect = w / (double) h;
		int dw = doc.width;
		int dh = doc.height;
		int[] comp = doc.comp;
		double line = tanHalf * 2 / h * 0.9;
		for (int j = 0; j < h; j++) {
			double ny = (1 - (j + 0.5) / h * 2) * tanHalf;
			for (int i = 0; i < w; i++) {
				double nx = ((i + 0.5) / w * 2 - 1) * tanHalf * aspect;
				double dx = fx + nx * rx + ny * ux;
				double dy = fy + ny * uy;
				double dz = fz + nx * rz + ny * uz;
				double inv = 1 / Math.sqrt(dx * dx + dy * dy + dz * dz);
				dx *= inv;
				dy *= inv;
				dz *= inv;
				double lon = Math.atan2(dx, -dz) / (2 * Math.PI) + 0.5 + look.turn;
				double u = (lon - Math.floor(lon)) * dw;
				double v = (0.5 - Math.asin(Math.max(-1, Math.min(1, dy))) / Math.PI) * dh;
				// bilinear, wrapping left-right, over black
				double px = u - 0.5;
				double py = v - 0.5;
				int x0 = (int) Math.floor(px);
				int y0 = (int) Math.floor(py);
				float tx = (float) (px - x0);
				float ty = (float) (py - y0);
				int xa = Math.floorMod(x0, dw);
				int xb = Math.floorMod(x0 + 1, dw);
				int yaI = y0 < 0 ? 0 : Math.min(y0, dh - 1);
				int ybI = y0 + 1 < 0 ? 0 : Math.min(y0 + 1, dh - 1);
				int c00 = comp[yaI * dw + xa];
				int c10 = comp[yaI * dw + xb];
				int c01 = comp[ybI * dw + xa];
				int c11 = comp[ybI * dw + xb];
				float w00 = (1 - tx) * (1 - ty) * (c00 >>> 24) / 255f;
				float w10 = tx * (1 - ty) * (c10 >>> 24) / 255f;
				float w01 = (1 - tx) * ty * (c01 >>> 24) / 255f;
				float w11 = tx * ty * (c11 >>> 24) / 255f;
				float r = ((c00 >> 16) & 0xFF) * w00 + ((c10 >> 16) & 0xFF) * w10 + ((c01 >> 16) & 0xFF) * w01 + ((c11 >> 16) & 0xFF) * w11;
				float g = ((c00 >> 8) & 0xFF) * w00 + ((c10 >> 8) & 0xFF) * w10 + ((c01 >> 8) & 0xFF) * w01 + ((c11 >> 8) & 0xFF) * w11;
				float b = (c00 & 0xFF) * w00 + (c10 & 0xFF) * w10 + (c01 & 0xFF) * w01 + (c11 & 0xFF) * w11;
				if (overlay != null) {
					int o = overlay.at(u, v);
					int oa = o >>> 24;
					if (oa != 0) {
						float k = oa / 255f;
						r = r * (1 - k) + ((o >> 16) & 0xFF) * k;
						g = g * (1 - k) + ((o >> 8) & 0xFF) * k;
						b = b * (1 - k) + (o & 0xFF) * k;
					}
				}
				float lum = 0.299f * r + 0.587f * g + 0.114f * b;
				r = (lum + (r - lum) * look.saturation) * look.tintR * look.brightness;
				g = (lum + (g - lum) * look.saturation) * look.tintG * look.brightness;
				b = (lum + (b - lum) * look.saturation) * look.tintB * look.brightness;
				if (guides) {
					if (Math.abs(dy) < line) {
						r = r * 0.45f + 140;
						g = g * 0.45f + 140;
						b = b * 0.45f + 140;
					} else if (Math.abs(dz) < line && dy > 0) {
						r = r * 0.5f + 127;
						g = g * 0.5f + 105;
						b = b * 0.5f + 30;
					}
				}
				out[j * w + i] = 0xFF000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
			}
		}
	}

	private static int clamp(float v) {
		return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f);
	}

	/**
	 * Where a world direction lands in a w x h view ({x, y}), or null when it is behind the camera or off the picture.
	 */
	public static float[] project(float yaw, float pitch, float fov, int w, int h, double dx, double dy, double dz) {
		double ya = Math.toRadians(yaw);
		double pa = Math.toRadians(pitch);
		double sy = Math.sin(ya);
		double cy = Math.cos(ya);
		double sp = Math.sin(pa);
		double cp = Math.cos(pa);
		double z = dx * sy * cp + dy * sp - dz * cy * cp;
		if (z <= 0.05) {
			return null;
		}
		double x = dx * cy + dz * sy;
		double y = -dx * sy * sp + dy * cp + dz * cy * sp;
		double tanHalf = Math.tan(Math.toRadians(fov) / 2);
		double aspect = w / (double) h;
		double sx = (x / z / (tanHalf * aspect) + 1) / 2 * w;
		double syy = (1 - y / z / tanHalf) / 2 * h;
		if (sx < 0 || sx > w || syy < 0 || syy > h) {
			return null;
		}
		return new float[] {(float) sx, (float) syy};
	}

	/** The world direction of a panorama position (u, v in 0..1) for a rotation of {@code turn}: {x, y, z}. */
	public static double[] direction(double u, double v, double turn) {
		double lon = (u - 0.5 - turn) * 2 * Math.PI;
		double lat = (0.5 - v) * Math.PI;
		return new double[] {Math.cos(lat) * Math.sin(lon), Math.sin(lat), -Math.cos(lat) * Math.cos(lon)};
	}
}
