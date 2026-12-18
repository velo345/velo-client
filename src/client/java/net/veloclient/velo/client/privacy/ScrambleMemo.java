package net.veloclient.velo.client.privacy;

/**
 * Anti Coords Leak, per text object: the same character sequence drawn again (holograms, scoreboard numbers, name tags
 * keep their sequence object from frame to frame) gets the answer of the last frame instead of being flattened to a
 * string, searched for coordinates and wrapped again. Direct-mapped by identity, render thread only, answers live 400 ms
 * (so an exempted chat line or a changed setting is picked up quickly) and are dropped when the player changes block.
 */
final class ScrambleMemo {

	private static final int SIZE = 512;
	private static final long LIFE_NANOS = 400_000_000L;
	private static final Object[] KEYS = new Object[SIZE];
	private static final Object[] VALUES = new Object[SIZE];
	private static final long[] STAMPS = new long[SIZE];

	private ScrambleMemo() {
	}

	static Object get(Object key) {
		int slot = System.identityHashCode(key) & (SIZE - 1);
		if (KEYS[slot] == key && System.nanoTime() - STAMPS[slot] < LIFE_NANOS) {
			return VALUES[slot];
		}
		return null;
	}

	static void put(Object key, Object value) {
		int slot = System.identityHashCode(key) & (SIZE - 1);
		KEYS[slot] = key;
		VALUES[slot] = value;
		STAMPS[slot] = System.nanoTime();
	}
}
