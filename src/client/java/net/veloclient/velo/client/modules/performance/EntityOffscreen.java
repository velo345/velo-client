package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo (1.21.11, 26.1+): an entity that is certainly off screen is answered "not visible" before vanilla's culling chain runs.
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

	//? if >=26.1 {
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
		int kind;
		if (!ON || !PerformanceBoostModule.turbo || (kind = KIND.get(entity.getClass())) == NO) {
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
		if (!inside && kind == PLAIN) {
			double reach = net.veloclient.velo.client.cosmetics.wings.WingsReach.of(entity);
			if (reach > 0) { // wings can be in view while the body isn't: vanilla's test decides, with the wings in its box
				return false;
			}
		}
		// a leashed mob's rope can be in view while the mob isn't: the leash only for the ones the box test turned away
		return !inside && !leashed(entity, kind);
	}

	// Vanilla entity classes whose renderer culls by the entity box (+0.5, or +1 for a dragon head), known per class. The class
	// test comes first: most entities at a hologram spawn are displays, and the leash lookup cost more than it saved (2026-12-15).
	private static final int NO = 0, PLAIN = 1, MOB = 2, LEASHABLE = 3;

	// Per class: not box-culled, box-culled, and if so how to read its leash (a mob through the class - the interface
	// type check and call cost more than the whole box test with many entity classes, profiled 2026-12-15 with 500 mobs)
	private static final ClassValue<Integer> KIND = new ClassValue<>() {
		@Override
		protected Integer computeValue(Class<?> type) {
			if (!classify(type)) {
				return NO;
			}
			if (net.minecraft.world.entity.Mob.class.isAssignableFrom(type)) {
				return MOB;
			}
			return net.minecraft.world.entity.Leashable.class.isAssignableFrom(type) ? LEASHABLE : PLAIN;
		}
	};

	private static boolean leashed(net.minecraft.world.entity.Entity entity, int kind) {
		if (kind == MOB) {
			return ((net.minecraft.world.entity.Mob) entity).getLeashHolder() != null;
		}
		return kind == LEASHABLE && ((net.minecraft.world.entity.Leashable) entity).getLeashHolder() != null;
	}

	private static boolean classify(Class<?> type) {
		String name = type.getName();
		// modded entities may bring their own renderer with any culling
		boolean vanillaClass = name.startsWith("net.minecraft.");
		if (net.minecraft.client.player.AbstractClientPlayer.class.isAssignableFrom(type)) {
			return true;
		}
		if (!vanillaClass) {
			return false;
		}
		if (net.minecraft.world.entity.item.ItemEntity.class.isAssignableFrom(type) || net.minecraft.world.entity.ExperienceOrb.class.isAssignableFrom(type)) {
			return true;
		}
		if (!net.minecraft.world.entity.LivingEntity.class.isAssignableFrom(type)) {
			return false;
		}
		return !(net.minecraft.world.entity.monster.Guardian.class.isAssignableFrom(type)
				|| net.minecraft.world.entity.monster.Shulker.class.isAssignableFrom(type)
				|| net.minecraft.world.entity.animal.happyghast.HappyGhast.class.isAssignableFrom(type)
				|| net.minecraft.world.entity.monster.illager.Illusioner.class.isAssignableFrom(type)
				|| net.minecraft.world.entity.animal.sniffer.Sniffer.class.isAssignableFrom(type)
				|| net.minecraft.world.entity.boss.enderdragon.EnderDragon.class.isAssignableFrom(type)
				|| net.minecraft.world.entity.boss.wither.WitherBoss.class.isAssignableFrom(type));
	}

	/^* The view test for a cube of half size r around (x, y, z) on the frustum's planes: 1 in view, 0 not, -1 unknown
	 * (another frustum type). DisplayCulling, alloc-free. ^/
	public static int cubeInView(Object frustum, double x, double y, double z, float r) {
		if (!(frustum instanceof net.veloclient.velo.client.mixin.TurboFrustumAccessor access)) {
			return -1;
		}
		float cx = (float) (x - access.velo$camX());
		float cy = (float) (y - access.velo$camY());
		float cz = (float) (z - access.velo$camZ());
		return access.velo$intersection().testAab(cx - r, cy - r, cz - r, cx + r, cy + r, cz + r) ? 1 : 0;
	}
	*///?} else if >=1.21.11 {
	// 1.21.11 (Yarn): the same test under Yarn names (WorldRenderer's visibility hook in TurboEntityVisibilityMixin)
	private static Object planesOf;
	private static long planesFrame = -1;
	private static org.joml.FrustumIntersection planes;
	private static double planesX, planesY, planesZ;
	private static long frame;

	public static void beginFrame() {
		frame++;
	}

	public static boolean certainlyOffscreen(net.minecraft.entity.Entity entity, net.minecraft.client.render.Frustum frustum) {
		int kind;
		if (!ON || !PerformanceBoostModule.turbo || (kind = KIND.get(entity.getClass())) == NO) {
			return false;
		}
		net.minecraft.util.math.Box box = entity.getBoundingBox();
		if (box.isNaN() || box.getAverageSideLength() == 0.0) {
			return false;
		}
		double mx = Math.abs(entity.getX() - entity.lastX) + 1.0;
		double my = Math.abs(entity.getY() - entity.lastY) + 1.0;
		double mz = Math.abs(entity.getZ() - entity.lastZ) + 1.0;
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
		if (!inside && kind == PLAIN) {
			double reach = net.veloclient.velo.client.cosmetics.wings.WingsReach.of(entity);
			if (reach > 0) { // wings can be in view while the body isn't: vanilla's test decides, with the wings in its box
				return false;
			}
		}
		// a leashed mob's rope can be in view while the mob isn't: the leash only for the ones the box test turned away
		return !inside && !leashed(entity, kind);
	}

	private static final int NO = 0, PLAIN = 1, MOB = 2, LEASHABLE = 3;

	// Per class: not box-culled, box-culled, and if so how to read its leash (a mob through the class - the interface
	// type check and call cost more than the whole box test with many entity classes, profiled 2026-12-15 with 500 mobs)
	private static final ClassValue<Integer> KIND = new ClassValue<>() {
		@Override
		protected Integer computeValue(Class<?> type) {
			if (!classify(type)) {
				return NO;
			}
			if (net.minecraft.entity.mob.MobEntity.class.isAssignableFrom(type)) {
				return MOB;
			}
			return net.minecraft.entity.Leashable.class.isAssignableFrom(type) ? LEASHABLE : PLAIN;
		}
	};

	private static boolean leashed(net.minecraft.entity.Entity entity, int kind) {
		if (kind == MOB) {
			return ((net.minecraft.entity.mob.MobEntity) entity).getLeashHolder() != null;
		}
		return kind == LEASHABLE && ((net.minecraft.entity.Leashable) entity).getLeashHolder() != null;
	}

	private static boolean classify(Class<?> type) {
		boolean vanillaClass = type.getName().startsWith("net.minecraft.");
		if (net.minecraft.client.network.AbstractClientPlayerEntity.class.isAssignableFrom(type)) {
			return true;
		}
		if (!vanillaClass) {
			return false;
		}
		if (net.minecraft.entity.ItemEntity.class.isAssignableFrom(type) || net.minecraft.entity.ExperienceOrbEntity.class.isAssignableFrom(type)) {
			return true;
		}
		if (!net.minecraft.entity.LivingEntity.class.isAssignableFrom(type)) {
			return false;
		}
		return !(net.minecraft.entity.mob.GuardianEntity.class.isAssignableFrom(type)
				|| net.minecraft.entity.mob.ShulkerEntity.class.isAssignableFrom(type)
				|| net.minecraft.entity.passive.HappyGhastEntity.class.isAssignableFrom(type)
				|| net.minecraft.entity.mob.IllusionerEntity.class.isAssignableFrom(type)
				|| net.minecraft.entity.passive.SnifferEntity.class.isAssignableFrom(type)
				|| net.minecraft.entity.boss.dragon.EnderDragonEntity.class.isAssignableFrom(type)
				|| net.minecraft.entity.boss.WitherEntity.class.isAssignableFrom(type));
	}

	public static int cubeInView(Object frustum, double x, double y, double z, float r) {
		return -1;
	}
	//?} else {
	/*public static int cubeInView(Object frustum, double x, double y, double z, float r) {
		return -1;
	}
	*///?}
}
