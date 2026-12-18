package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo - mob data once per tick. Every frame the game asks each visible entity again for things that only change
 * with the game's tick, 20 times a second: the light it stands in, whether its name tag shows, its size, who holds its
 * leash, and the models of the items in its hands. Here those answers are kept until the next client tick. Position,
 * rotation and animation are read every frame as before, so movement is as smooth as it was.
 *
 * <p>-Dvelo.mobCache=false turns it off, -Dvelo.mobCacheAB=ms switches it on and off in turns. 1.21.4 and newer (1.21.1 has no
 * render states).
 */
public final class MobTickCache {

	/** The answers kept on an entity; {@code have} says which ones are from tick {@code tick}. */
	public static final class Kept {
		public static final int LIGHT = 1;
		public static final int LABEL = 2;
		public static final int SCALE = 4;
		public static final int LEASH = 8;
		public static final int RIGHT = 16;
		public static final int LEFT = 32;

		public int tick;
		public int have;
		public int light;
		public boolean label;
		public float scale;
		public Object leash;
		public Object rightStack;
		public Object rightModel;
		public Object leftStack;
		public Object leftModel;
	}

	/** On every entity. */
	public interface Owner {
		Kept velo$kept();
	}

	private static final boolean KILL = "false".equals(System.getProperty("velo.mobCache"));
	private static final long AB_MS = Long.getLong("velo.mobCacheAB", 0L);
	private static int tick = 1;

	private MobTickCache() {
	}

	public static void tick() {
		tick++;
	}

	/** The client tick count Velo Turbo's per-tick answers are stamped with. */
	public static int currentTick() {
		return tick;
	}

	/** This tick's answers for an entity, or null while the feature is off. */
	public static Kept of(Object entity) {
		if (KILL || !PerformanceBoostModule.turbo || !PerformanceBoostModule.mobTickCache
				|| (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 != 0) || !(entity instanceof Owner owner)
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return null;
		}
		Kept kept = owner.velo$kept();
		if (kept.tick != tick) {
			kept.tick = tick;
			kept.have = 0;
		}
		return kept;
	}
}
