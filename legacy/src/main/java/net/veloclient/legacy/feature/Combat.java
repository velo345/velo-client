package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * What happens in your fights on 1.8.9, for Combo Counter, Target HUD and Hit Sounds: a hit "lands" when the entity
 * you attacked shows the hurt flash within half a second (the server confirmed it), and your combo ends when you get hit.
 * Only what the client already sees - nothing is sent.
 */
public final class Combat {

	/** Entity id -> when you attacked it. */
	private static final Map<Integer, Long> PENDING = new HashMap<>();
	private static final Map<Integer, Integer> LAST_HURT = new HashMap<>();
	private static int ownHurtBefore;
	public static int combo;
	public static long lastLanded;
	/** The player you last hit or were hit by (entity id), and when. */
	public static int targetId = Integer.MIN_VALUE;
	public static long targetAt;
	/** Hits landed / taken in the current fight with the target. */
	public static int hitsLanded;
	public static int hitsTaken;

	private Combat() {
	}

	/** You attacked {@code target} (ClientPlayerInteractionManager.attackEntity). */
	public static void onAttack(Entity target) {
		if (target instanceof LivingEntity) {
			PENDING.put(target.getNetworkId(), System.currentTimeMillis());
			if (target instanceof PlayerEntity) {
				setTarget(target.getNetworkId());
			}
		}
	}

	private static void setTarget(int id) {
		if (id != targetId) {
			hitsLanded = 0;
			hitsTaken = 0;
		}
		targetId = id;
		targetAt = System.currentTimeMillis();
	}

	static void tick(Minecraft mc) {
		if (mc.player == null || mc.world == null) {
			PENDING.clear();
			combo = 0;
			return;
		}
		long now = System.currentTimeMillis();
		// you got hit: the combo is over
		int own = mc.player.damagedTimer;
		if (own > ownHurtBefore) {
			combo = 0;
			hitsTaken++;
			Entity attacker = mc.player.getLastAttacker();
			if (attacker instanceof PlayerEntity) {
				setTarget(attacker.getNetworkId());
			}
		}
		ownHurtBefore = own;
		if (combo > 0 && now - lastLanded > 3000) {
			combo = 0;
		}
		Iterator<Map.Entry<Integer, Long>> it = PENDING.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Integer, Long> e = it.next();
			Entity ent = mc.world.getEntity(e.getKey());
			if (!(ent instanceof LivingEntity living) || now - e.getValue() > 600) {
				it.remove();
				LAST_HURT.remove(e.getKey());
				continue;
			}
			int hurt = living.damagedTimer;
			int before = LAST_HURT.getOrDefault(e.getKey(), hurt == 10 ? 0 : hurt);
			LAST_HURT.put(e.getKey(), hurt);
			if (hurt > before) {
				it.remove();
				LAST_HURT.remove(e.getKey());
				landed(mc, living);
			}
		}
	}

	private static void landed(Minecraft mc, LivingEntity target) {
		combo++;
		lastLanded = System.currentTimeMillis();
		if (target instanceof PlayerEntity && target.getNetworkId() == targetId) {
			hitsLanded++;
			targetAt = lastLanded;
		}
		boolean crit = mc.player.fallDistance > 0f && !mc.player.onGround && !mc.player.isClimbing() && !mc.player.isInWater();
		PvpModules.HitSounds.play(mc, target, crit);
	}

	/** The player shown by Target HUD (hit or hit by within {@code holdMs}), or null. */
	public static PlayerEntity target(Minecraft mc, long holdMs) {
		if (targetId == Integer.MIN_VALUE || mc.world == null || System.currentTimeMillis() - targetAt > holdMs) {
			return null;
		}
		Entity e = mc.world.getEntity(targetId);
		return e instanceof PlayerEntity p && p.isAlive() ? p : null;
	}
}
