package net.veloclient.velo.client.lobby;

/**
 * Where to stand and which way to look when a place is stored: on the ground, with head room, and nothing between the
 * camera of the title screen / launcher and the player. No game types; the capture classes provide the {@link Grid}.
 */
final class SpotFinder {

	/** The blocks as this needs them, in world coordinates. */
	interface Grid {
		/** Height of the block's collision shape inside its cell, 0 = nothing to stand on or bump into. */
		double top(int x, int y, int z);

		boolean fluid(int x, int y, int z);
	}

	/** A spot and the view onto it; {@code distance}: how far back the camera can go there. */
	record Spot(double x, double y, double z, float yaw, double distance) {
	}

	/** How nice the view is, 0 = unusable. */
	interface Rating {
		double rate(double x, double y, double z, float yaw);
	}

	static final double FAR = 6.2;
	private static final double[] DISTANCES = {FAR, 4.0, 2.4};
	private static final int RADIUS = 24, DOWN = 24;

	private SpotFinder() {
	}

	private static int floor(double v) {
		return (int) Math.floor(v);
	}

	private static boolean solid(Grid g, double x, double y, double z) {
		int bx = floor(x), by = floor(y), bz = floor(z);
		return g.fluid(bx, by, bz) || y - by < g.top(bx, by, bz);
	}

	/** A player fits with the feet at {@code y} and has ground right below. */
	static boolean standable(Grid g, double x, double y, double z) {
		int below = floor(y - 0.01);
		if (g.fluid(floor(x), below, floor(z)) || Math.abs(below + g.top(floor(x), below, floor(z)) - y) > 0.02) {
			return false;
		}
		for (double dx = -0.29; dx <= 0.3; dx += 0.29) {
			for (double dz = -0.29; dz <= 0.3; dz += 0.29) {
				for (double h : new double[] {0.02, 0.5, 1.0, 1.5, 1.79}) {
					if (solid(g, x + dx, y + h, z + dz)) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/** Head, body and feet are all seen from a camera {@code distance} blocks back. */
	static boolean visible(Grid g, double x, double y, double z, float yaw, double distance) {
		double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
		double rx = -fz, rz = fx;
		double side = -1.5 * distance / FAR;
		double ex = x - fx * distance + rx * side, ey = y + 1.55, ez = z - fz * distance + rz * side;
		// {right, up} on the player
		double[][] targets = {{0, 1.75}, {0, 1.1}, {0, 0.25}, {-0.45, 1.1}, {0.45, 1.1}};
		for (double[] t : targets) {
			double tx = x + rx * t[0], ty = y + t[1], tz = z + rz * t[0];
			int steps = (int) Math.ceil(distance * 6);
			for (int i = 0; i <= steps; i++) {
				double k = i / (double) steps * 0.96;
				if (solid(g, ex + (tx - ex) * k, ey + (ty - ey) * k, ez + (tz - ez) * k)) {
					return false;
				}
			}
		}
		return true;
	}

	/** The feet height to stand at in this column closest to {@code y}, or NaN. */
	private static double ground(Grid g, double x, double y, double z, int up, int down) {
		int bx = floor(x), bz = floor(z), at = floor(y);
		for (int d = 0; d <= Math.max(up, down); d++) {
			for (int s = 0; s < 2; s++) {
				int cell = s == 0 ? at - d : at + d;
				if (s == 0 ? d > down : d > up || d == 0) {
					continue;
				}
				double top = g.top(bx, cell, bz);
				if (top > 0 && standable(g, x, cell + top, z)) {
					return cell + top;
				}
			}
		}
		return Double.NaN;
	}

	/**
	 * The place nearest to the player (who is at x/y/z and looks along {@code yaw}) that makes a picture: their own if
	 * it is free, else the next free one around. Null when there is none (open water, the void).
	 */
	static Spot find(Grid g, Rating rating, double x, double y, double z, float yaw) {
		// standing, flying or falling: first straight below the player
		double own = standable(g, x, y, z) ? y : ground(g, x, y, z, 0, DOWN);
		for (double distance : DISTANCES) {
			if (!Double.isNaN(own)) {
				Spot spot = look(g, rating, x, own, z, yaw, distance);
				if (spot != null) {
					return spot;
				}
			}
			// then ring by ring, block centres
			for (int ring = 1; ring <= RADIUS; ring++) {
				Spot best = null;
				double bestCost = Double.MAX_VALUE;
				for (int dx = -ring; dx <= ring; dx++) {
					for (int dz = -ring; dz <= ring; dz += Math.abs(dx) == ring ? 1 : 2 * ring) {
						double px = floor(x) + dx + 0.5, pz = floor(z) + dz + 0.5;
						double py = ground(g, px, y, pz, 8, 12);
						if (Double.isNaN(py)) {
							continue;
						}
						double cost = (px - x) * (px - x) + (pz - z) * (pz - z) + (py - y) * (py - y) * 2;
						if (cost < bestCost) {
							Spot spot = look(g, rating, px, py, pz, yaw, distance);
							if (spot != null) {
								best = spot;
								bestCost = cost;
							}
						}
					}
				}
				if (best != null) {
					return best;
				}
			}
		}
		return null;
	}

	// the best free direction at this spot; where the player looks wins unless another is clearly nicer
	private static Spot look(Grid g, Rating rating, double x, double y, double z, float yaw, double distance) {
		Spot best = null;
		double bestScore = -1;
		for (int i = 0; i < 12; i++) {
			float turn = yaw + i * 30;
			if (!visible(g, x, y, z, turn, distance)) {
				continue;
			}
			double score = rating.rate(x, y, z, turn) + (i == 0 ? 30 : i == 1 || i == 11 ? 15 : 0);
			if (score > bestScore) {
				best = new Spot(x, y, z, turn, distance);
				bestScore = score;
			}
		}
		return best;
	}
}
