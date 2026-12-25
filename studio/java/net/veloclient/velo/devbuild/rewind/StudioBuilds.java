package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.BuildPlan;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Builds out of schematics that put themselves together: whoever has landed is a real block of the (client's) world, so
 * light, shadows and shader packs treat it like any other; whoever is on its way is drawn moving.
 */
final class StudioBuilds {

	private static final int MOVING = 2500;
	private static final int CLEAR = 500_000;
	private static final long BUDGET = 6_000_000;
	/** A block that landed stays drawn until the world's own picture of it is surely there. */
	private static final long LANDED = 300_000_000;

	/** A schematic as it is read: blocks from the corner on. */
	private static final class Plan {
		int[] x;
		int[] y;
		int[] z;
		Object[] state;
		/** Air inside its box. */
		int[][] air = new int[0][];
		int w;
		int h;
		int d;
		int unknown;
		BuildPlan order;
	}

	private record Landed(int block, long at) {
	}

	private static final class Site {
		String key = "";
		CompletableFuture<Plan> reading;
		Plan plan;
		String problem;
		int ox;
		int oy;
		int oz;
		/** So many blocks of the order are real, so many of its air is cleared. */
		int placed;
		int cleared;
		int want;
		int wantClear;
		int check;
		int checkAir;
		double progress;
		double overlap;
		double fly;
		double spread;
		double spin;
		double small;
		BuildPlan.Way way;
		final ArrayDeque<Landed> landed = new ArrayDeque<>();
	}

	private static final Map<String, Site> SITES = new HashMap<>();

	private StudioBuilds() {
	}

	private static double v(Scene.Thing t, String id, double at) {
		for (Param p : t.params()) {
			if (p.id().equals(id)) {
				return t.props.get(p, at);
			}
		}
		return 0;
	}

	// ---- every frame ----

	static void update(Scene scene, double t) {
		if (StudioGround.fresh()) {
			for (Site s : SITES.values()) {
				s.placed = 0;
				s.cleared = 0;
				s.landed.clear();
			}
			StudioType.forget();
		}
		for (Iterator<Map.Entry<String, Site>> it = SITES.entrySet().iterator(); it.hasNext(); ) {
			var e = it.next();
			if (!(scene.thing(e.getKey()) instanceof Scene.Build)) {
				undo(e.getValue(), 0, 0);
				it.remove();
			}
		}
		long until = System.nanoTime() + BUDGET;
		for (Scene.Build b : scene.builds) {
			step(b, SITES.computeIfAbsent(b.id, k -> new Site()), t, until);
		}
	}

	private static void step(Scene.Build b, Site s, double t, long until) {
		String key = b.file + "|" + b.turn + "|" + StudioProject.GSON.toJson(b.way);
		if (!key.equals(s.key)) {
			undo(s, 0, 0);
			s.key = key;
			s.plan = null;
			s.problem = null;
			String file = b.file;
			int turn = b.turn;
			BuildPlan.Way way = StudioProject.GSON.fromJson(StudioProject.GSON.toJson(b.way), BuildPlan.Way.class);
			s.way = way;
			s.reading = CompletableFuture.supplyAsync(() -> read(file, turn, way));
		}
		if (s.plan == null) {
			if (s.reading == null || !s.reading.isDone()) {
				return;
			}
			try {
				s.plan = s.reading.join();
			} catch (RuntimeException e) {
				Throwable c = e.getCause() == null ? e : e.getCause();
				s.problem = c instanceof java.nio.file.NoSuchFileException ? "The schematic is gone: " + Path.of(b.file).getFileName()
						: "Can't read it: " + (c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage());
				Studio.LOG.warn("Rewind Studio: can't read the schematic {}", b.file, c);
			}
			s.reading = null;
			if (s.plan == null) {
				return;
			}
		}
		int ox = (int) Math.floor(v(b, "x", t) + 1e-6);
		int oy = (int) Math.floor(v(b, "y", t) + 1e-6);
		int oz = (int) Math.floor(v(b, "z", t) + 1e-6);
		if (ox != s.ox || oy != s.oy || oz != s.oz) {
			undo(s, 0, 0);
			s.ox = ox;
			s.oy = oy;
			s.oz = oz;
		}
		boolean there = b.there(t);
		s.progress = there ? v(b, "progress", t) : 0;
		s.overlap = v(b, "overlap", t);
		s.fly = v(b, "fly", t);
		s.spread = v(b, "spread", t);
		s.spin = v(b, "spin", t);
		s.small = v(b, "start_size", t);
		Plan p = s.plan;
		int[] order = p.order.order();
		int want = s.progress >= 1 ? order.length : s.progress <= 0 ? 0 : first(p, s, 1);
		s.want = want;
		s.wantClear = b.way.clear && s.progress > 0 ? p.air.length : 0;
		if (s.placed > want || s.cleared > s.wantClear) {
			undo(s, want, s.wantClear);
		}
		check(s, 3000);
		boolean jump = want - s.placed > 400 && want - s.placed > order.length / 20;
		int sounds = !b.way.sound || jump || !Studio.playing && !StudioExport.active() ? 0 : 3;
		long now = System.nanoTime();
		for (int n = 0; s.cleared < s.wantClear && ((n & 63) != 0 || System.nanoTime() < until); n++) {
			int[] a = p.air[s.cleared];
			if (!StudioGround.put(s.ox + a[0], s.oy + a[1], s.oz + a[2], AIR.get())) {
				break;
			}
			s.cleared++;
		}
		for (int n = 0; s.placed < want && ((n & 63) != 0 || System.nanoTime() < until); n++) {
			int i = order[s.placed];
			if (!StudioGround.put(s.ox + p.x[i], s.oy + p.y[i], s.oz + p.z[i], p.state[i])) {
				// nothing loaded there: it counts as done and is looked after by check()
				s.placed++;
				continue;
			}
			s.placed++;
			if (!jump) {
				s.landed.add(new Landed(i, now));
			}
			if (sounds > 0) {
				sounds--;
				StudioBlocks.sound(p.state[i], s.ox + p.x[i] + 0.5, s.oy + p.y[i] + 0.5, s.oz + p.z[i] + 0.5);
			}
		}
		while (!s.landed.isEmpty() && (now - s.landed.peek().at > LANDED || s.landed.size() > MOVING)) {
			s.landed.poll();
		}
	}

	private static final class AIR {
		private static Object air;

		static Object get() {
			if (air == null) {
				air = StudioBlocks.parse("minecraft:air", 0);
			}
			return air;
		}
	}

	/** The first block of the order that isn't as far as {@code state} yet. */
	private static int first(Plan p, Site s, double state) {
		int[] order = p.order.order();
		int lo = 0;
		int hi = order.length;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			double k = p.order.state(order[mid], s.progress, s.overlap);
			if (state >= 1 ? k >= 1 : k > 0) {
				lo = mid + 1;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/** Looks after the blocks that are there: the replay loads its chunks again when it jumps. */
	private static void check(Site s, int many) {
		Plan p = s.plan;
		int[] order = p.order.order();
		for (int n = Math.min(many, s.cleared); n > 0; n--) {
			s.checkAir = s.checkAir + 1 >= s.cleared ? 0 : s.checkAir + 1;
			int[] a = p.air[s.checkAir];
			StudioGround.put(s.ox + a[0], s.oy + a[1], s.oz + a[2], AIR.get());
		}
		for (int n = Math.min(many, s.placed); n > 0; n--) {
			s.check = s.check + 1 >= s.placed ? 0 : s.check + 1;
			int i = order[s.check];
			StudioGround.put(s.ox + p.x[i], s.oy + p.y[i], s.oz + p.z[i], p.state[i]);
		}
	}

	private static void undo(Site s, int placed, int cleared) {
		Plan p = s.plan;
		if (p != null) {
			int[] order = p.order.order();
			while (s.placed > placed) {
				int i = order[--s.placed];
				StudioGround.back(s.ox + p.x[i], s.oy + p.y[i], s.oz + p.z[i], p.state[i]);
			}
			while (s.cleared > cleared) {
				int[] a = p.air[--s.cleared];
				StudioGround.back(s.ox + a[0], s.oy + a[1], s.oz + a[2], AIR.get());
			}
		}
		s.placed = Math.min(s.placed, placed);
		s.cleared = Math.min(s.cleared, cleared);
		s.landed.clear();
	}

	static void clear() {
		if (SITES.isEmpty()) {
			return;
		}
		if (!StudioGround.fresh()) {
			for (Site s : SITES.values()) {
				undo(s, 0, 0);
			}
		}
		SITES.clear();
	}

	/** Every block that belongs here is here: a frame can be exported. */
	static boolean ready() {
		for (Site s : SITES.values()) {
			if (s.plan == null) {
				if (s.problem == null) {
					return false;
				}
				continue;
			}
			check(s, Integer.MAX_VALUE);
			if (s.placed != s.want || s.cleared != s.wantClear) {
				return false;
			}
		}
		return true;
	}

	// ---- reading ----

	private static Plan read(String file, int turn, BuildPlan.Way way) {
		List<Schematics.Block> all;
		try {
			Path f = Path.of(file);
			if (!Files.isRegularFile(f)) {
				throw new java.nio.file.NoSuchFileException(file);
			}
			all = Schematics.read(f);
		} catch (java.io.IOException e) {
			throw new java.util.concurrent.CompletionException(e);
		}
		if (all.isEmpty()) {
			throw new IllegalStateException("there are no blocks in it");
		}
		int x0 = Integer.MAX_VALUE;
		int y0 = Integer.MAX_VALUE;
		int z0 = Integer.MAX_VALUE;
		int x1 = Integer.MIN_VALUE;
		int y1 = Integer.MIN_VALUE;
		int z1 = Integer.MIN_VALUE;
		for (Schematics.Block b : all) {
			x0 = Math.min(x0, b.x());
			y0 = Math.min(y0, b.y());
			z0 = Math.min(z0, b.z());
			x1 = Math.max(x1, b.x());
			y1 = Math.max(y1, b.y());
			z1 = Math.max(z1, b.z());
		}
		int w = x1 - x0 + 1;
		int d = z1 - z0 + 1;
		Plan p = new Plan();
		boolean side = (turn & 1) == 1;
		p.w = side ? d : w;
		p.d = side ? w : d;
		p.h = y1 - y0 + 1;
		Map<String, Object> known = new HashMap<>();
		List<int[]> at = new ArrayList<>();
		List<Object> states = new ArrayList<>();
		java.util.HashSet<Long> full = new java.util.HashSet<>();
		for (Schematics.Block b : all) {
			Object state = known.computeIfAbsent(b.state(), k -> {
				Object o = StudioBlocks.parse(k, turn);
				return o == null ? "?" : o;
			});
			if ("?".equals(state)) {
				p.unknown++;
				continue;
			}
			if (StudioBlocks.air(state)) {
				continue;
			}
			int x = b.x() - x0;
			int z = b.z() - z0;
			int[] q = switch (turn & 3) {
				case 1 -> new int[] {d - 1 - z, b.y() - y0, x};
				case 2 -> new int[] {w - 1 - x, b.y() - y0, d - 1 - z};
				case 3 -> new int[] {z, b.y() - y0, w - 1 - x};
				default -> new int[] {x, b.y() - y0, z};
			};
			if (full.add(StudioGround.key(q[0], q[1], q[2]))) {
				at.add(q);
				states.add(state);
			}
		}
		int n = at.size();
		p.x = new int[n];
		p.y = new int[n];
		p.z = new int[n];
		p.state = states.toArray();
		for (int i = 0; i < n; i++) {
			p.x[i] = at.get(i)[0];
			p.y[i] = at.get(i)[1];
			p.z[i] = at.get(i)[2];
		}
		if (way.clear && (long) p.w * p.h * p.d <= CLEAR + (long) n) {
			List<int[]> air = new ArrayList<>();
			for (int y = p.h - 1; y >= 0; y--) {
				for (int x = 0; x < p.w; x++) {
					for (int z = 0; z < p.d; z++) {
						if (!full.contains(StudioGround.key(x, y, z))) {
							air.add(new int[] {x, y, z});
						}
					}
				}
			}
			p.air = air.toArray(new int[0][]);
		}
		p.order = new BuildPlan(p.x, p.y, p.z, way);
		return p;
	}

	/** What the editor says about a build, or null. */
	static String message(Scene.Build b) {
		Site s = SITES.get(b.id);
		if (s == null) {
			return null;
		}
		if (s.problem != null) {
			return s.problem;
		}
		if (s.plan == null) {
			return "Reading the schematic..";
		}
		return s.plan.x.length + " blocks, " + s.plan.w + " x " + s.plan.h + " x " + s.plan.d + (s.plan.unknown > 0 ? ", " + s.plan.unknown + " unknown left out" : "")
				+ (b.way.clear && s.plan.air.length == 0 && (long) s.plan.w * s.plan.h * s.plan.d > CLEAR ? ", too big to clear" : "");
	}

	/** Its size, or null while it is read. */
	static int[] size(Scene.Build b) {
		Site s = SITES.get(b.id);
		return s == null || s.plan == null ? null : new int[] {s.plan.w, s.plan.h, s.plan.d};
	}

	// ---- drawing ----

	static void draw(Object queue, Matrix4fc at, double ax, double ay, double az) {
		for (Site s : SITES.values()) {
			Plan p = s.plan;
			if (p == null || s.progress <= 0) {
				continue;
			}
			int[] order = p.order.order();
			for (Landed l : s.landed) {
				block(queue, at, s, l.block, 1, ax, ay, az);
			}
			int end = Math.min(s.placed + MOVING, order.length);
			for (int k = s.placed; k < end; k++) {
				double on = p.order.state(order[k], s.progress, s.overlap);
				if (on <= 0) {
					break;
				}
				block(queue, at, s, order[k], on, ax, ay, az);
			}
		}
	}

	private static void block(Object queue, Matrix4fc at, Site s, int i, double k, double ax, double ay, double az) {
		Plan p = s.plan;
		BuildPlan.Flight f = k >= 1 ? new BuildPlan.Flight() : BuildPlan.flight(s.way, k, p.x[i] + 0.5 - p.w / 2.0, p.z[i] + 0.5 - p.d / 2.0, i, s.fly, s.spread,
				s.spin, s.small);
		if (f.size < 0.004) {
			return;
		}
		double x = s.ox + p.x[i] + f.x;
		double y = s.oy + p.y[i] + f.y;
		double z = s.oz + p.z[i] + f.z;
		Matrix4f m = new Matrix4f(at).translate((float) (x + 0.5 - ax), (float) (y + 0.5 - ay), (float) (z + 0.5 - az));
		if (f.spin != 0) {
			m.rotateY((float) Math.toRadians(f.spin));
		}
		// (a hair bigger than what it becomes, so the two never fight for the same pixels)
		m.scale((float) (k >= 1 ? 1.0005 : f.size)).translate(-0.5f, -0.5f, -0.5f);
		StudioBlocks.moving(queue, m, p.state[i], (int) Math.floor(x + 0.5), (int) Math.floor(y + 0.5), (int) Math.floor(z + 0.5), i);
	}
}
