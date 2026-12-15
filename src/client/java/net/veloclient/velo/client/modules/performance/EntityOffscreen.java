package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo (26.2+): an entity that is certainly off screen is answered "not visible" before vanilla's culling chain runs.
 *
 * Vanilla asks every entity each frame through EntityRenderDispatcher.shouldRender: the renderer lookup (for players that is
 * getSkin, which mods hook), the distance check, an allocated culling box, Sodium's section test and other mods' hooks. With
 * the camera turning, the per-entity reuse in TurboEntityVisibilityMixin never hits, so at a busy spawn this chain was about
 * 7% of the render thread, most of it for entities behind the camera.
 *
 * The test here is a superset of vanilla's: the entity's own box, grown by 1 block (vanilla grows the culling box by 0.5,
 * a dragon head adds 0.5) and by the distance moved since the last tick (interpolated drawing, fast players). When the
 * frustum doesn't touch that box, vanilla's own box test would have said "not visible" too. Only entities whose renderer
 * culls by the entity box take this path: vanilla living entities without their own culling (no guardian beams, shulkers,
 * ghast or sniffer sizes, illusioner copies, the dragon), players, items and orbs, and nothing on a leash. Everything
 * else (displays, modded entities, minecarts, ...) still goes the long way.
 */
public final class EntityOffscreen {

	private EntityOffscreen() {
	}

	public static final boolean ON = !Boolean.getBoolean("velo.noEntityOffscreen");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static long rejected;
	private static long asked;

	//? if >=26.2 {
	/*private static Object planesOf;
	private static long planesFrame = -1;
	private static org.joml.FrustumIntersection planes;
	private static double planesX, planesY, planesZ;
	private static long frame;

	/^* Once per frame (the extraction's HEAD), so the frustum's planes are read once. ^/
	public static void beginFrame() {
		frame++;
	}

	/^* True only when the entity certainly can't be in view. Render thread. ^/
	public static boolean certainlyOffscreen(net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum) {
		if (!ON || !PerformanceBoostModule.turbo || !boxCulled(entity)) {
			return false;
		}
		net.minecraft.world.phys.AABB box = entity.getBoundingBox();
		if (box.hasNaN() || box.getSize() == 0.0) {
			return false;
		}
		double mx = Math.abs(entity.getX() - entity.xo) + 1.0;
		double my = Math.abs(entity.getY() - entity.yo) + 1.0;
		double mz = Math.abs(entity.getZ() - entity.zo) + 1.0;
		if (frustum != planesOf || planesFrame != frame) {
			var access = (net.veloclient.velo.client.mixin.TurboFrustumAccessor) frustum;
			planes = access.velo$intersection();
			planesX = access.velo$camX();
			planesY = access.velo$camY();
			planesZ = access.velo$camZ();
			planesOf = frustum;
			planesFrame = frame;
		}
		boolean inside = planes.testAab((float) (box.minX - mx - planesX), (float) (box.minY - my - planesY), (float) (box.minZ - mz - planesZ),
				(float) (box.maxX + mx - planesX), (float) (box.maxY + my - planesY), (float) (box.maxZ + mz - planesZ));
		if (PROFILE) {
			asked++;
			if (!inside) {
				rejected++;
			}
			if ((asked & 0x3FFFF) == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo offscreen entities: {} of the last {} answered early", rejected, 0x40000);
				rejected = 0;
			}
		}
		return !inside;
	}

	// Vanilla entity classes whose renderer culls by the entity box (+0.5, or +1 for a dragon head), known per class.
	private static final java.util.Map<Class<?>, Boolean> BOX_CULLED = new java.util.IdentityHashMap<>();
	private static Class<?> lastClass;
	private static boolean lastAnswer;

	private static boolean boxCulled(net.minecraft.world.entity.Entity entity) {
		if (entity instanceof net.minecraft.world.entity.Leashable leashable && leashable.getLeashHolder() != null) {
			return false;
		}
		Class<?> type = entity.getClass();
		if (type == lastClass) {
			return lastAnswer;
		}
		Boolean known = BOX_CULLED.get(type);
		if (known == null) {
			known = classify(entity);
			BOX_CULLED.put(type, known);
		}
		lastClass = type;
		lastAnswer = known;
		return known;
	}

	private static boolean classify(net.minecraft.world.entity.Entity entity) {
		String name = entity.getClass().getName();
		// modded entities may bring their own renderer with any culling
		boolean vanillaClass = name.startsWith("net.minecraft.");
		if (entity instanceof net.minecraft.client.player.AbstractClientPlayer) {
			return true;
		}
		if (!vanillaClass) {
			return false;
		}
		if (entity instanceof net.minecraft.world.entity.item.ItemEntity || entity instanceof net.minecraft.world.entity.ExperienceOrb) {
			return true;
		}
		if (!(entity instanceof net.minecraft.world.entity.LivingEntity)) {
			return false;
		}
		return !(entity instanceof net.minecraft.world.entity.monster.Guardian
				|| entity instanceof net.minecraft.world.entity.monster.Shulker
				|| entity instanceof net.minecraft.world.entity.animal.happyghast.HappyGhast
				|| entity instanceof net.minecraft.world.entity.monster.illager.Illusioner
				|| entity instanceof net.minecraft.world.entity.animal.sniffer.Sniffer
				|| entity instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
				|| entity instanceof net.minecraft.world.entity.boss.wither.WitherBoss);
	}
	*///?}
}
