package net.veloclient.velo.devbuild.rewind;

/**
 * A limb as it was drawn last, for pulling it in the preview.
 *
 * @param part  the part's path in its model
 * @param m     from the space the limb turns in (model pixels, the limb's own middle at {@code pivot}) to the world: 3 rows of 4
 * @param pivot where it turns, in model pixels
 * @param tip   the end that is pulled, seen from the pivot with no rotation
 * @param rest  its rotation without the studio, degrees: x, y, z
 * @param now   its rotation as drawn, degrees
 * @param bends it has an elbow or knee
 */
record Joint(String part, double[] m, double[] pivot, double[] tip, double[] rest, double[] now, boolean bends) {

	/** From model pixels to the world. */
	double[] world(double x, double y, double z) {
		return new double[] {m[0] * x + m[1] * y + m[2] * z + m[3], m[4] * x + m[5] * y + m[6] * z + m[7], m[8] * x + m[9] * y + m[10] * z + m[11]};
	}

	double[] middle() {
		return world(pivot[0], pivot[1], pivot[2]);
	}

	/** Where the end is with a rotation in degrees. */
	double[] end(double[] turn) {
		double[] t = turn(tip, turn);
		return world(pivot[0] + t[0], pivot[1] + t[1], pivot[2] + t[2]);
	}

	/** Minecraft's order: first x, then y, then z. */
	static double[] turn(double[] v, double[] deg) {
		double a = Math.toRadians(deg[0]);
		double b = Math.toRadians(deg[1]);
		double c = Math.toRadians(deg[2]);
		double x = v[0];
		double y = v[1] * Math.cos(a) - v[2] * Math.sin(a);
		double z = v[1] * Math.sin(a) + v[2] * Math.cos(a);
		double x2 = x * Math.cos(b) + z * Math.sin(b);
		double z2 = -x * Math.sin(b) + z * Math.cos(b);
		return new double[] {x2 * Math.cos(c) - y * Math.sin(c), x2 * Math.sin(c) + y * Math.cos(c), z2};
	}

	/** The rotation nearest to {@code from} that brings the end as close as possible to a place in the world. */
	double[] reach(double[] to, double[] from) {
		double[] v = from.clone();
		double lam = 1e-4;
		double[] goal = to.clone();
		// the end can't leave its circle: aim at the nearest place on it
		double[] mid = middle();
		double[] at = end(v);
		double len = dist(at, mid);
		double far = Math.max(1e-6, dist(goal, mid));
		for (int i = 0; i < 3; i++) {
			goal[i] = mid[i] + (goal[i] - mid[i]) * len / far;
		}
		for (int step = 0; step < 14; step++) {
			double[] e = end(v);
			double[] miss = {goal[0] - e[0], goal[1] - e[1], goal[2] - e[2]};
			if (miss[0] * miss[0] + miss[1] * miss[1] + miss[2] * miss[2] < 1e-8) {
				break;
			}
			double[][] j = new double[3][3];
			for (int k = 0; k < 3; k++) {
				double[] n = v.clone();
				n[k] += 0.5;
				double[] q = end(n);
				for (int i = 0; i < 3; i++) {
					j[i][k] = (q[i] - e[i]) / Math.toRadians(0.5);
				}
			}
			double[][] a = new double[3][4];
			for (int i = 0; i < 3; i++) {
				for (int k = 0; k < 3; k++) {
					for (int q = 0; q < 3; q++) {
						a[i][k] += j[q][i] * j[q][k];
					}
				}
				// turning around itself (y) costs a little more than swinging
				a[i][i] += lam * (i == 1 ? 4 : 1) * len * len + 1e-9;
				for (int q = 0; q < 3; q++) {
					a[i][3] += j[q][i] * miss[q];
				}
			}
			double[] d = solve(a);
			for (int k = 0; k < 3; k++) {
				v[k] += Math.max(-25, Math.min(25, Math.toDegrees(d[k])));
			}
		}
		return v;
	}

	private static double dist(double[] a, double[] b) {
		return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
	}

	private static double[] solve(double[][] a) {
		for (int i = 0; i < 3; i++) {
			int best = i;
			for (int k = i + 1; k < 3; k++) {
				if (Math.abs(a[k][i]) > Math.abs(a[best][i])) {
					best = k;
				}
			}
			double[] t = a[i];
			a[i] = a[best];
			a[best] = t;
			if (Math.abs(a[i][i]) < 1e-15) {
				return new double[3];
			}
			for (int k = 0; k < 3; k++) {
				if (k != i) {
					double f = a[k][i] / a[i][i];
					for (int q = i; q < 4; q++) {
						a[k][q] -= f * a[i][q];
					}
				}
			}
		}
		return new double[] {a[0][3] / a[0][0], a[1][3] / a[1][1], a[2][3] / a[2][2]};
	}
}
