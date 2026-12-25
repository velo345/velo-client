package net.veloclient.velo.devbuild.rewind;

import java.util.HashMap;
import java.util.Map;

/** Which blocks of the world the studio replaced, and what was there before. */
final class StudioGround {

	private static final class Spot {
		Object was;
		Object ours;
	}

	private static final Map<Long, Spot> SPOTS = new HashMap<>();
	private static Object world;
	/** Whether a block was set since somebody last looked. */
	static boolean changed;

	private StudioGround() {
	}

	static long key(int x, int y, int z) {
		return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
	}

	private static int x(long k) {
		return (int) (k >> 38);
	}

	private static int y(long k) {
		return (int) (k << 52 >> 52);
	}

	private static int z(long k) {
		return (int) (k << 26 >> 38);
	}

	/** Another world has none of our blocks: true if there is one. */
	static boolean fresh() {
		Object now = StudioBlocks.world();
		if (now == world) {
			return false;
		}
		world = now;
		SPOTS.clear();
		return true;
	}

	/** Puts a block there, or makes sure it still is. False where nothing is loaded. */
	static boolean put(int x, int y, int z, Object state) {
		Object now = StudioBlocks.at(x, y, z);
		if (now == null) {
			return false;
		}
		Spot s = SPOTS.get(key(x, y, z));
		if (s != null && s.ours == state && now == state) {
			return true;
		}
		if (s == null) {
			s = new Spot();
			s.was = now;
			SPOTS.put(key(x, y, z), s);
		} else if (now != s.ours) {
			// the recording changed it meanwhile
			s.was = now;
		}
		s.ours = state;
		if (now != state) {
			StudioBlocks.set(x, y, z, state);
			changed = true;
		}
		return true;
	}

	/** What was there comes back, unless somebody else's block is there by now. */
	static void back(int x, int y, int z, Object state) {
		back(key(x, y, z), state);
	}

	private static void back(long k, Object state) {
		Spot s = SPOTS.get(k);
		if (s == null || s.ours != state) {
			return;
		}
		SPOTS.remove(k);
		if (StudioBlocks.at(x(k), y(k), z(k)) == s.ours) {
			StudioBlocks.set(x(k), y(k), z(k), s.was);
			changed = true;
		}
	}

	/** Whether a block there would replace nothing that can be seen. */
	static boolean free(int x, int y, int z, Object ours) {
		Object now = StudioBlocks.at(x, y, z);
		return now != null && (now == ours || StudioBlocks.air(now));
	}
}
