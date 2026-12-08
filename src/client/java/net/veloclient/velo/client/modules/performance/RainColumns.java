package net.veloclient.velo.client.modules.performance;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Rain and snow ask for the biome and the light of every column around the camera in every frame (13% and 1.5% of the
 * render thread at 1000 FPS in the rain). Neither changes faster than the game ticks, so an answer is kept for one tick
 * (50 ms); the drops themselves still move every frame. Render thread only. {@code -Dvelo.noRainCache=true} turns it off.
 */
public final class RainColumns {

	public static final boolean ON = !Boolean.getBoolean("velo.noRainCache");
	public static final int MISSING = Integer.MIN_VALUE;
	private static final long KEEP_NANOS = 50_000_000L;
	private static final Long2ObjectOpenHashMap<Object> KINDS = new Long2ObjectOpenHashMap<>();
	private static final Long2IntOpenHashMap LIGHT = new Long2IntOpenHashMap();
	private static Object world;
	private static long since;

	static {
		LIGHT.defaultReturnValue(MISSING);
	}

	private RainColumns() {
	}

	/** Once before a frame's columns. */
	public static void frame() {
		long now = System.nanoTime();
		if (now - since > KEEP_NANOS) {
			since = now;
			forget();
		}
	}

	public static Object kind(Object level, long pos) {
		sameWorld(level);
		return ON ? KINDS.get(pos) : null;
	}

	public static void keepKind(long pos, Object kind) {
		KINDS.put(pos, kind);
	}

	public static int light(Object level, long pos) {
		sameWorld(level);
		return ON ? LIGHT.get(pos) : MISSING;
	}

	public static void keepLight(long pos, int light) {
		LIGHT.put(pos, light);
	}

	private static void sameWorld(Object level) {
		if (level != world) {
			world = level;
			forget();
		}
	}

	private static void forget() {
		KINDS.clear();
		LIGHT.clear();
	}
}
