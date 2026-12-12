package net.veloclient.velo.client.modules.performance;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.function.ToIntFunction;

/**
 * Velo Turbo: temporal level of detail for far-away entities (26.1+, with the deferred entity extraction).
 * An entity more than {@link #DISTANCE} blocks away is extracted again only every few frames: in between, the
 * render state of its last extraction is added to the frame as it is. Entity render states hold world positions
 * (the camera offset is applied when drawing), so a state a few milliseconds old draws at the right place for the
 * new camera; only the entity's own motion is that many milliseconds behind, which at this distance is below a pixel.
 * Off unless {@code -Dvelo.temporalLod=true}: on the spawn replica (2 runs each, 2026-12-12) it measured no gain (1535/1526 FPS on vs
 * 1495/1532 off), so it stays an experiment. Reuse is bound to time (default 12 ms) and to three frames in a row, so below ~80 FPS nothing is reused at all.
 */
public final class TemporalLod {

	private static final boolean OFF = !Boolean.getBoolean("velo.temporalLod");
	private static final long MAX_AGE_NS = Long.getLong("velo.temporalLodMs", 12L) * 1_000_000L;
	private static final int MAX_SKIPS = Integer.getInteger("velo.temporalLodFrames", 3);
	private static final double DISTANCE = Double.parseDouble(System.getProperty("velo.temporalLodDistance", "24"));
	private static final double DISTANCE_SQ = DISTANCE * DISTANCE;

	private static final class Slot {
		Object state;
		long at;
		int skips;
	}

	private static final Int2ObjectOpenHashMap<Slot> SLOTS = new Int2ObjectOpenHashMap<>();
	private static ToIntFunction<Object> ids;
	private static int reused;
	private static long lastPrune;
	private static long statReused, statExtracted;

	private TemporalLod() {
	}

	public static boolean active() {
		return !OFF && PerformanceBoostModule.turbo;
	}

	/** Entity id of a deferred entity object (set by the mixin that knows the type). */
	public static void idsBy(ToIntFunction<Object> f) {
		ids = f;
	}

	/** The state to add instead of extracting {@code id} now, or null. {@code distanceSq}: to the camera. */
	public static Object reuse(int id, double distanceSq) {
		if (distanceSq < DISTANCE_SQ || !active()) {
			return null;
		}
		Slot s = SLOTS.get(id);
		if (s == null || s.skips >= MAX_SKIPS || System.nanoTime() - s.at > MAX_AGE_NS) {
			return null;
		}
		s.skips++;
		reused++;
		statReused++;
		return s.state;
	}

	/** An entity was extracted for real: remember the state. */
	public static void store(Object entity, Object state) {
		if (OFF || ids == null || state == null) {
			return;
		}
		int id = ids.applyAsInt(entity);
		Slot s = SLOTS.get(id);
		if (s == null) {
			s = new Slot();
			SLOTS.put(id, s);
		}
		s.state = state;
		s.at = System.nanoTime();
		s.skips = 0;
		statExtracted++;
	}

	/** End of the frame's deferred extraction: how many entities were reused (they count as candidates), and a clean-up. */
	public static int endFrame() {
		int r = reused;
		reused = 0;
		long now = System.nanoTime();
		if (now - lastPrune > 2_000_000_000L) {
			lastPrune = now;
			SLOTS.values().removeIf(s -> now - s.at > 1_000_000_000L);
		}
		return r;
	}

	public static String stats() {
		return statReused + " reused / " + statExtracted + " extracted";
	}
}
