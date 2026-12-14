package net.veloclient.velo.client.util;

/**
 * Keeps Essential's per-frame root transform of a player ({@link net.veloclient.velo.client.mixin.EssentialMolangCacheMixin})
 * while the inputs that decide it - body yaw and scale - stay the same, for at most {@code REUSE} frames in a row and 25 ms (an
 * emote or animation that moves the root shows up one refresh later). Render thread only.
 */
public final class EssentialRootTransform {

	private static final int SLOTS = 64;
	/** Frames in a row the kept answer may serve; at 300+ fps the time cap below ends it first. */
	private static final int REUSE = Integer.getInteger("velo.essentialReuse", 12);
	/** The kept answer is never older than this (a turn or an emote shows up one refresh later). */
	private static final long MAX_AGE_NS = 25_000_000L;
	/** Degrees: a root that turned less than this keeps its answer (cosmetic attachments are not visibly off). */
	private static final float YAW_TOLERANCE = 2f;
	private static final Entry[] CACHE = new Entry[SLOTS];
	/** -Dvelo.noEssentialCache=true: always ask Essential. */
	private static final boolean OFF = Boolean.getBoolean("velo.noEssentialCache");
	private static long asks;
	private static long hits;

	private EssentialRootTransform() {
	}

	private static final class Entry {
		Object player;
		Object renderer;
		int yawBits;
		int scaleBits;
		boolean crouching;
		int frame;
		int reused;
		long storedAt;
		Object value;
	}

	//? if >=26.2 {
	/*/^* The kept answer, or null (ask Essential). ^/
	public static Object lookup(Object renderer, net.minecraft.client.player.AbstractClientPlayer player, float yaw) {
		int frame = PosePool.frame();
		if (OFF || frame < 0 || !steady(player)) {
			return null;
		}
		if (++asks % 20000 == 1) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo Essential root transform cache: {} asks, {} from the cache", asks, hits);
		}
		Entry e = CACHE[player.getId() & (SLOTS - 1)];
		if (e == null || e.player != player || e.renderer != renderer || e.frame == frame || e.reused >= REUSE
				|| System.nanoTime() - e.storedAt > MAX_AGE_NS
				|| Math.abs(Float.intBitsToFloat(e.yawBits) - yaw) > YAW_TOLERANCE || e.scaleBits != Float.floatToRawIntBits(player.getScale())
				|| e.crouching != (player.getPose() == net.minecraft.world.entity.Pose.CROUCHING)) {
			return null;
		}
		e.reused++;
		hits++;
		return e.value;
	}

	public static void store(Object renderer, net.minecraft.client.player.AbstractClientPlayer player, float yaw, Object value) {
		int frame = PosePool.frame();
		if (OFF || frame < 0 || value == null || !steady(player)) {
			return;
		}
		int slot = player.getId() & (SLOTS - 1);
		Entry e = CACHE[slot];
		if (e == null) {
			e = new Entry();
			CACHE[slot] = e;
		}
		e.player = player;
		e.renderer = renderer;
		e.yawBits = Float.floatToRawIntBits(yaw);
		e.scaleBits = Float.floatToRawIntBits(player.getScale());
		e.crouching = player.getPose() == net.minecraft.world.entity.Pose.CROUCHING;
		e.frame = frame;
		e.reused = 0;
		e.storedAt = System.nanoTime();
		e.value = value;
	}

	// standing or crouching on its own feet: nothing but the body yaw and the scale turns the model root
	private static boolean steady(net.minecraft.client.player.AbstractClientPlayer p) {
		var pose = p.getPose();
		return (pose == net.minecraft.world.entity.Pose.STANDING || pose == net.minecraft.world.entity.Pose.CROUCHING)
				&& !p.isPassenger() && !p.isFallFlying() && !p.isAutoSpinAttack() && !p.isFullyFrozen() && !p.isDeadOrDying()
				&& p.deathTime == 0 && !p.isInWater() && p.getSwimAmount(1f) == 0f;
	}
	*///?}
}
