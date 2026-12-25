package net.veloclient.velo.devbuild.rewind.studio;

/** Color arithmetic for the studio (0xRRGGBB unless an alpha is named). */
public final class Colors {

	private Colors() {
	}

	/** Mixes all four channels, 0 = a, 1 = b. */
	public static int mix(int a, int b, double x) {
		int r = 0;
		for (int s = 0; s < 32; s += 8) {
			int ca = a >>> s & 255;
			int cb = b >>> s & 255;
			r |= (int) Math.round(ca + (cb - ca) * x) << s;
		}
		return r;
	}

	public static int alpha(int rgb, double a) {
		return (int) Math.round(Math.max(0, Math.min(1, a)) * 255) << 24 | rgb & 0xFFFFFF;
	}

	/** Brighter above 1, darker below. */
	public static int scale(int rgb, double f) {
		int r = (int) Math.min(255, (rgb >> 16 & 255) * f);
		int g = (int) Math.min(255, (rgb >> 8 & 255) * f);
		int b = (int) Math.min(255, (rgb & 255) * f);
		return rgb & 0xFF000000 | r << 16 | g << 8 | b;
	}

	/** h, s, v in 0..1. */
	public static int hsv(double h, double s, double v) {
		return java.awt.Color.HSBtoRGB((float) h, (float) s, (float) v) & 0xFFFFFF;
	}

	public static float[] toHsv(int rgb) {
		return java.awt.Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
	}
}
