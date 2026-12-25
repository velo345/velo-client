package net.veloclient.velo.devbuild.rewind.studio;

import java.util.List;

/** Easing between two keyframes. Names are stored in projects; "bez:x1,y1,x2,y2" is a curve drawn by the user. */
public final class Ease {

	public static final List<String> NAMES = List.of("Smooth", "Linear", "Ease in", "Ease out", "Ease in-out", "Sharp in-out", "Back in", "Back out",
			"Elastic", "Bounce", "Hold");

	private Ease() {
	}

	public static double apply(String name, double x) {
		if (x <= 0) {
			return 0;
		}
		if (x >= 1) {
			return 1;
		}
		if (name == null) {
			return smooth(x);
		}
		if (name.startsWith("bez:")) {
			double[] b = bezier(name);
			return b == null ? x : bezier(b[0], b[1], b[2], b[3], x);
		}
		return switch (name) {
			case "Linear" -> x;
			case "Ease in" -> x * x * x;
			case "Ease out" -> 1 - Math.pow(1 - x, 3);
			case "Ease in-out" -> x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2;
			case "Sharp in-out" -> x < 0.5 ? Math.pow(2, 20 * x - 10) / 2 : (2 - Math.pow(2, -20 * x + 10)) / 2;
			case "Back in" -> 2.70158 * x * x * x - 1.70158 * x * x;
			case "Back out" -> 1 + 2.70158 * Math.pow(x - 1, 3) + 1.70158 * Math.pow(x - 1, 2);
			case "Elastic" -> Math.pow(2, -10 * x) * Math.sin((x * 10 - 0.75) * (2 * Math.PI / 3)) + 1;
			case "Bounce" -> bounce(x);
			case "Hold" -> 0;
			default -> smooth(x);
		};
	}

	/** The four numbers of a "bez:" name, or null if it isn't one. x values are kept inside 0..1. */
	public static double[] bezier(String name) {
		if (name == null || !name.startsWith("bez:")) {
			return null;
		}
		try {
			String[] p = name.substring(4).split(",");
			double[] r = {Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])};
			r[0] = Math.max(0, Math.min(1, r[0]));
			r[2] = Math.max(0, Math.min(1, r[2]));
			return r;
		} catch (RuntimeException e) {
			return null;
		}
	}

	public static String bezierName(double x1, double y1, double x2, double y2) {
		return String.format(java.util.Locale.ROOT, "bez:%.3f,%.3f,%.3f,%.3f", x1, y1, x2, y2);
	}

	private static double smooth(double x) {
		return x * x * (3 - 2 * x);
	}

	private static double bounce(double x) {
		double n = 7.5625;
		double d = 2.75;
		if (x < 1 / d) {
			return n * x * x;
		}
		if (x < 2 / d) {
			x -= 1.5 / d;
			return n * x * x + 0.75;
		}
		if (x < 2.5 / d) {
			x -= 2.25 / d;
			return n * x * x + 0.9375;
		}
		x -= 2.625 / d;
		return n * x * x + 0.984375;
	}

	private static double bezier(double x1, double y1, double x2, double y2, double x) {
		double lo = 0;
		double hi = 1;
		double t = x;
		for (int i = 0; i < 24; i++) {
			double v = cubic(x1, x2, t);
			if (Math.abs(v - x) < 1e-5) {
				break;
			}
			if (v < x) {
				lo = t;
			} else {
				hi = t;
			}
			t = (lo + hi) / 2;
		}
		return cubic(y1, y2, t);
	}

	private static double cubic(double a, double b, double t) {
		double u = 1 - t;
		return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t;
	}
}
