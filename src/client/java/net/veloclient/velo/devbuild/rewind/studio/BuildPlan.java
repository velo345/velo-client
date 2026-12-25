package net.veloclient.velo.devbuild.rewind.studio;

import java.util.List;

/**
 * In which order a build's blocks come and how each one travels. Worked out from the blocks' positions alone; the
 * progress (0..1) then says for every block whether it is still away, on its way (0..1) or there.
 */
public final class BuildPlan {

	public static final List<String> ORDERS = List.of("Bottom up", "Layer by layer", "Row by row", "From the middle", "Outside in", "Spiral",
			"Random", "Left to right", "Front to back", "Top down", "Along the walls", "Wave");
	public static final List<String> MOVES = List.of("Drop", "Rise", "Pop", "Fly in", "Slide", "Swirl", "Explode back", "Place");

	/** The user's choice. */
	public static final class Way {
		public String order = "Bottom up";
		public String move = "Drop";
		public String ease = "Ease out";
		public boolean reverse;
		public int seed = 1;
		public boolean sound = true;
		/** Air of the schematic clears what is there. */
		public boolean clear;
	}

	/** rank[i] in 0..1: when block i starts. */
	public final float[] rank;
	private final int[] order;

	public BuildPlan(int[] x, int[] y, int[] z, Way way) {
		int n = x.length;
		double[] v = new double[n];
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		for (int i = 0; i < n; i++) {
			minX = Math.min(minX, x[i]);
			minY = Math.min(minY, y[i]);
			minZ = Math.min(minZ, z[i]);
			maxX = Math.max(maxX, x[i]);
			maxY = Math.max(maxY, y[i]);
			maxZ = Math.max(maxZ, z[i]);
		}
		double cx = (minX + maxX) / 2.0;
		double cy = (minY + maxY) / 2.0;
		double cz = (minZ + maxZ) / 2.0;
		double w = maxX - minX + 1;
		double d = maxZ - minZ + 1;
		java.util.Random r = new java.util.Random(way.seed * 7919L);
		boolean layers = "Layer by layer".equals(way.order);
		for (int i = 0; i < n; i++) {
			double dx = x[i] - cx;
			double dy = y[i] - cy;
			double dz = z[i] - cz;
			double ring = Math.max(Math.abs(dx) / w, Math.abs(dz) / d);
			double angle = (Math.atan2(dz, dx) / (Math.PI * 2) + 1) % 1;
			double jitter = r.nextDouble();
			v[i] = switch (way.order) {
				case "Layer by layer" -> y[i] - minY;
				case "Row by row" -> (y[i] - minY) * w * d + (z[i] - minZ) * w + ((z[i] - minZ) % 2 == 0 ? x[i] - minX : maxX - x[i]);
				case "From the middle" -> Math.sqrt(dx * dx + dy * dy + dz * dz) + jitter * 0.4;
				case "Outside in" -> -Math.sqrt(dx * dx + dy * dy + dz * dz) + jitter * 0.4;
				case "Spiral" -> (y[i] - minY) + angle;
				case "Random" -> jitter;
				case "Left to right" -> x[i] + jitter * 0.8;
				case "Front to back" -> z[i] + jitter * 0.8;
				case "Top down" -> -y[i] * 1000.0 + jitter * 999;
				case "Along the walls" -> (ring > 0.4 ? 0 : 1e6) + (y[i] - minY) + angle;
				case "Wave" -> x[i] + z[i] + (y[i] - minY) * 0.5;
				default -> (y[i] - minY) * 1000.0 + jitter * 999;
			};
		}
		Integer[] idx = new Integer[n];
		for (int i = 0; i < n; i++) {
			idx[i] = i;
		}
		java.util.Arrays.sort(idx, (a, b) -> Double.compare(v[a], v[b]));
		rank = new float[n];
		order = new int[n];
		double lo = n == 0 ? 0 : v[idx[0]];
		double hi = n == 0 ? 1 : v[idx[n - 1]];
		for (int k = 0; k < n; k++) {
			int i = idx[k];
			order[way.reverse ? n - 1 - k : k] = i;
			// whole layers come together; everything else has its own moment
			double p = layers ? (hi - lo < 1e-9 ? 0 : (v[i] - lo) / (hi - lo + 1) * ((hi - lo + 1) / (hi - lo))) : n == 1 ? 0 : k / (double) (n - 1);
			rank[i] = (float) (way.reverse ? 1 - p : p);
		}
	}

	/** Block indices in the order they come. */
	public int[] order() {
		return order;
	}

	/** 0 = not there yet, 1 = placed, between = on its way. {@code overlap}: the share of the time one block travels. */
	public double state(int block, double progress, double overlap) {
		double span = Math.max(0.001, Math.min(1, overlap));
		double from = rank[block] * (1 - span);
		return progress >= 1 ? 1 : Math.max(0, Math.min(1, (progress - from) / span));
	}

	/** One block on its way: offset, size and turn. */
	public static final class Flight {
		public double x;
		public double y;
		public double z;
		public double size = 1;
		public double spin;
	}

	/** Where a block is at {@code k} (0..1) of its way; dx, dz = its place seen from the build's middle. */
	public static Flight flight(Way way, double k, double dx, double dz, int block, double height, double spread, double spin, double startSize) {
		Flight f = new Flight();
		double e = Ease.apply(way.ease, k);
		double away = 1 - e;
		double len = Math.max(0.001, Math.hypot(dx, dz));
		double a = hash(block, 1) * Math.PI * 2;
		switch (way.move) {
			case "Rise" -> f.y = -height * away;
			case "Pop" -> f.size = startSize + (1 - startSize) * e;
			case "Fly in" -> {
				double r = Math.max(spread, 8) * away;
				f.x = Math.cos(a) * r;
				f.z = Math.sin(a) * r;
				f.y = height * away * (0.4 + hash(block, 2));
			}
			case "Slide" -> {
				f.x = dx / len * Math.max(spread, 6) * away;
				f.z = dz / len * Math.max(spread, 6) * away;
			}
			case "Swirl" -> {
				double r = Math.max(spread, 5) * away;
				double t = a + away * Math.PI * 3;
				f.x = Math.cos(t) * r;
				f.z = Math.sin(t) * r;
				f.y = height * away;
			}
			case "Explode back" -> {
				f.x = dx * away * Math.max(1, spread / 6);
				f.z = dz * away * Math.max(1, spread / 6);
				f.y = height * away * (0.3 + hash(block, 3)) + Math.sin(k * Math.PI) * height * 0.4;
			}
			case "Place" -> f.size = k > 0 ? 1 : 0;
			default -> f.y = height * away;
		}
		if (!"Pop".equals(way.move) && !"Place".equals(way.move)) {
			f.size = Math.min(1, startSize + (1 - startSize) * Math.min(1, Math.max(0, e) * 1.5));
			if (spread > 0 && ("Drop".equals(way.move) || "Rise".equals(way.move))) {
				f.x = Math.cos(a) * spread * away * hash(block, 4);
				f.z = Math.sin(a) * spread * away * hash(block, 4);
			}
		}
		f.spin = spin * 360 * away;
		return f;
	}

	private static double hash(int a, int b) {
		int h = a * 0x9E3779B1 + b * 0x85EBCA77;
		h ^= h >>> 15;
		h *= 0x2C1B3C6D;
		h ^= h >>> 13;
		return (h & 0xFFFF) / 65535.0;
	}
}
