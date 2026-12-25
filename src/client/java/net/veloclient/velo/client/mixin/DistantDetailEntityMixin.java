package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Distant Detail, entities: item frames / paintings, armor stands, dropped items / XP orbs, mobs and (only when asked)
 * players past their distance are not drawn - the per-entity, per-frame gate vanilla already uses for frustum culling,
 * so a culled entity never gets a render state. Glowing entities, entities carrying a rider and armor stands showing a
 * name (server holograms) are always drawn. Rendering only: the entities still tick and the server sees nothing.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.entity.EntityRenderer.class)
public abstract class DistantDetailEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$distant(boolean visible, net.minecraft.entity.Entity entity, net.minecraft.client.render.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		if (!visible || !DistantDetailModule.entitiesOn()) {
			return visible;
		}
		net.minecraft.entity.EntityType<?> type = entity.getType();
		int kind = type == net.minecraft.entity.EntityType.ITEM_FRAME || type == net.minecraft.entity.EntityType.GLOW_ITEM_FRAME
				|| type == net.minecraft.entity.EntityType.PAINTING ? DistantDetailModule.FRAME
				: type == net.minecraft.entity.EntityType.ARMOR_STAND ? DistantDetailModule.STAND
				: type == net.minecraft.entity.EntityType.ITEM || type == net.minecraft.entity.EntityType.EXPERIENCE_ORB ? DistantDetailModule.ITEM
				: entity instanceof net.minecraft.entity.player.PlayerEntity ? DistantDetailModule.PLAYER
				: entity instanceof net.minecraft.entity.mob.MobEntity ? DistantDetailModule.MOB
				: -1;
		if (kind < 0 || entity.isGlowing() || entity.hasPassengers()
				|| kind == DistantDetailModule.STAND && entity.hasCustomName() && entity.isCustomNameVisible()) {
			return true;
		}
		double dx = entity.getX() - cameraX;
		double dy = entity.getY() - cameraY;
		double dz = entity.getZ() - cameraZ;
		return !DistantDetailModule.cullEntity(kind, dx * dx + dy * dy + dz * dz, entity.getId());
	}
}
//?} else if <26.2 {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class DistantDetailEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$distant(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		return visible && velo$keep(entity, cameraX, cameraY, cameraZ);
	}

	private static boolean velo$keep(net.minecraft.world.entity.Entity entity, double cameraX, double cameraY, double cameraZ) {
		if (!DistantDetailModule.entitiesOn()) {
			return true;
		}
		net.minecraft.world.entity.EntityType<?> type = entity.getType();
		int kind = type == net.minecraft.world.entity.EntityType.ITEM_FRAME || type == net.minecraft.world.entity.EntityType.GLOW_ITEM_FRAME
				|| type == net.minecraft.world.entity.EntityType.PAINTING ? DistantDetailModule.FRAME
				: type == net.minecraft.world.entity.EntityType.ARMOR_STAND ? DistantDetailModule.STAND
				: type == net.minecraft.world.entity.EntityType.ITEM || type == net.minecraft.world.entity.EntityType.EXPERIENCE_ORB ? DistantDetailModule.ITEM
				: entity instanceof net.minecraft.world.entity.player.Player ? DistantDetailModule.PLAYER
				: entity instanceof net.minecraft.world.entity.Mob ? DistantDetailModule.MOB
				: -1;
		if (kind < 0 || entity.isCurrentlyGlowing() || entity.isVehicle()
				|| kind == DistantDetailModule.STAND && entity.hasCustomName() && entity.isCustomNameVisible()) {
			return true;
		}
		double dx = entity.getX() - cameraX;
		double dy = entity.getY() - cameraY;
		double dz = entity.getZ() - cameraZ;
		return !DistantDetailModule.cullEntity(kind, dx * dx + dy * dy + dz * dz, entity.getId());
	}
}
*///?} else if >=26.3 {
/*// 26.3 passes the partial tick as well.
@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class DistantDetailEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$distant(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ, float partialTick) {
		return visible && velo$keep(entity, cameraX, cameraY, cameraZ);
	}

	private static boolean velo$keep(net.minecraft.world.entity.Entity entity, double cameraX, double cameraY, double cameraZ) {
		if (!DistantDetailModule.entitiesOn()) {
			return true;
		}
		net.minecraft.world.entity.EntityType<?> type = entity.getType();
		int kind = type == net.minecraft.world.entity.EntityTypes.ITEM_FRAME || type == net.minecraft.world.entity.EntityTypes.GLOW_ITEM_FRAME
				|| type == net.minecraft.world.entity.EntityTypes.PAINTING ? DistantDetailModule.FRAME
				: type == net.minecraft.world.entity.EntityTypes.ARMOR_STAND ? DistantDetailModule.STAND
				: type == net.minecraft.world.entity.EntityTypes.ITEM || type == net.minecraft.world.entity.EntityTypes.EXPERIENCE_ORB ? DistantDetailModule.ITEM
				: entity instanceof net.minecraft.world.entity.player.Player ? DistantDetailModule.PLAYER
				: entity instanceof net.minecraft.world.entity.Mob ? DistantDetailModule.MOB
				: -1;
		if (kind < 0 || entity.isCurrentlyGlowing() || entity.isVehicle()
				|| kind == DistantDetailModule.STAND && entity.hasCustomName() && entity.isCustomNameVisible()) {
			return true;
		}
		double dx = entity.getX() - cameraX;
		double dy = entity.getY() - cameraY;
		double dz = entity.getZ() - cameraZ;
		return !DistantDetailModule.cullEntity(kind, dx * dx + dy * dy + dz * dz, entity.getId());
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class DistantDetailEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$distant(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		return visible && velo$keep(entity, cameraX, cameraY, cameraZ);
	}

	private static boolean velo$keep(net.minecraft.world.entity.Entity entity, double cameraX, double cameraY, double cameraZ) {
		if (!DistantDetailModule.entitiesOn()) {
			return true;
		}
		net.minecraft.world.entity.EntityType<?> type = entity.getType();
		int kind = type == net.minecraft.world.entity.EntityTypes.ITEM_FRAME || type == net.minecraft.world.entity.EntityTypes.GLOW_ITEM_FRAME
				|| type == net.minecraft.world.entity.EntityTypes.PAINTING ? DistantDetailModule.FRAME
				: type == net.minecraft.world.entity.EntityTypes.ARMOR_STAND ? DistantDetailModule.STAND
				: type == net.minecraft.world.entity.EntityTypes.ITEM || type == net.minecraft.world.entity.EntityTypes.EXPERIENCE_ORB ? DistantDetailModule.ITEM
				: entity instanceof net.minecraft.world.entity.player.Player ? DistantDetailModule.PLAYER
				: entity instanceof net.minecraft.world.entity.Mob ? DistantDetailModule.MOB
				: -1;
		if (kind < 0 || entity.isCurrentlyGlowing() || entity.isVehicle()
				|| kind == DistantDetailModule.STAND && entity.hasCustomName() && entity.isCustomNameVisible()) {
			return true;
		}
		double dx = entity.getX() - cameraX;
		double dy = entity.getY() - cameraY;
		double dz = entity.getZ() - cameraZ;
		return !DistantDetailModule.cullEntity(kind, dx * dx + dy * dy + dz * dz, entity.getId());
	}
}
*///?}
