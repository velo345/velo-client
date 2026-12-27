package net.veloclient.velo.client.cosmetics.wings;

import net.veloclient.velo.client.network.VeloUserRegistry;

/** How far past the hitbox an entity's wings reach, for view culling. Costs one type check for anything but players. */
public final class WingsReach {

	/** Blocks past the hitbox at size 1, spread and mid-flap. */
	private static final double REACH = 2.0;

	// Looked up per player and frame, so remembered for a moment. Render thread only.
	private static final it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap KNOWN = new it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap();
	private static final long KEEP_NANOS = 500_000_000L;
	private static long knownSince;

	private WingsReach() {
	}

	private static double known(int id) {
		long now = System.nanoTime();
		if (now - knownSince > KEEP_NANOS) {
			KNOWN.clear();
			KNOWN.defaultReturnValue(-1);
			knownSince = now;
		}
		return KNOWN.get(id);
	}

	//? if <26.1 {
	public static double of(net.minecraft.entity.Entity entity) {
		if (!(entity instanceof net.minecraft.entity.player.PlayerEntity player)) {
			return 0;
		}
		double reach = known(player.getId());
		if (reach >= 0) {
			return reach;
		}
		reach = player == net.minecraft.client.MinecraftClient.getInstance().player ? of(WingsManager.wornByLocalPlayer())
				: of(WingsManager.parseNetworkValue(VeloUserRegistry.wingsIdFor(player.getUuid(), player.getGameProfile().name())));
		KNOWN.put(player.getId(), reach);
		return reach;
	}
	//?} else {
	/*public static double of(net.minecraft.world.entity.Entity entity) {
		if (!(entity instanceof net.minecraft.world.entity.player.Player player)) {
			return 0;
		}
		double reach = known(player.getId());
		if (reach >= 0) {
			return reach;
		}
		reach = player == net.minecraft.client.Minecraft.getInstance().player ? of(WingsManager.wornByLocalPlayer())
				: of(WingsManager.parseNetworkValue(VeloUserRegistry.wingsIdFor(player.getUUID(), player.getGameProfile().name())));
		KNOWN.put(player.getId(), reach);
		return reach;
	}
	*///?}

	private static double of(WingsManager.Worn worn) {
		return worn == null ? 0 : REACH * Math.max(1f, worn.settings().scale());
	}
}
