package net.veloclient.velo.client.util;

import java.util.function.Supplier;

/**
 * Keeps Essential's per-frame root transform of a player ({@link net.veloclient.velo.client.mixin.EssentialMolangCacheMixin})
 * while the inputs that decide it - body yaw and scale - stay the same. Render thread only.
 */
public final class EssentialRootTransform {

	private static final int SLOTS = 4;
	private static final Entry[] CACHE = new Entry[SLOTS];
	/** -Dvelo.noEssentialCache=true: always ask Essential. */
	private static final boolean OFF = Boolean.getBoolean("velo.noEssentialCache");

	private EssentialRootTransform() {
	}

	private static final class Entry {
		Object player;
		Object renderer;
		int yawBits;
		int scaleBits;
		boolean crouching;
		Object value;
	}

	//? if >=26.2 {
	/*private static long calls;
	private static long hits;

	public static Object get(Object renderer, net.minecraft.client.player.AbstractClientPlayer player, float yaw, Supplier<Object> compute) {
		if (++calls % 20000 == 1) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo Essential root transform cache: {} asks, {} from the cache", calls, hits);
		}
		if (OFF || !steady(player)) {
			return compute.get();
		}
		int yawBits = Float.floatToRawIntBits(yaw);
		int scaleBits = Float.floatToRawIntBits(player.getScale());
		boolean crouching = player.getPose() == net.minecraft.world.entity.Pose.CROUCHING;
		int slot = player.getId() & (SLOTS - 1);
		Entry e = CACHE[slot];
		if (e != null && e.player == player && e.renderer == renderer && e.yawBits == yawBits && e.scaleBits == scaleBits
				&& e.crouching == crouching) {
			hits++;
			return e.value;
		}
		Object value = compute.get();
		if (e == null) {
			e = new Entry();
			CACHE[slot] = e;
		}
		e.player = player;
		e.renderer = renderer;
		e.yawBits = yawBits;
		e.scaleBits = scaleBits;
		e.crouching = crouching;
		e.value = value;
		return value;
	}

	// standing or crouching on its own feet: nothing but the body yaw and the scale turns the model root
	private static boolean steady(net.minecraft.client.player.AbstractClientPlayer p) {
		var pose = p.getPose();
		return (pose == net.minecraft.world.entity.Pose.STANDING || pose == net.minecraft.world.entity.Pose.CROUCHING)
				&& !p.isPassenger() && !p.isFallFlying() && !p.isAutoSpinAttack() && !p.isFullyFrozen() && !p.isDeadOrDying()
				&& p.deathTime == 0 && !p.hasCustomName() && !p.isInWater() && p.getSwimAmount(1f) == 0f;
	}
	*///?} else {
	public static Object get(Object renderer, Object player, float yaw, Supplier<Object> compute) {
		return compute.get();
	}
	//?}
}
