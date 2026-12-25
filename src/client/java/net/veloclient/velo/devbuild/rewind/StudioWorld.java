package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** What Rewind Studio asks the replayed world: who is there, where, and what is in the way. The names per version live here. */
final class StudioWorld {

	private StudioWorld() {
	}

	static boolean here() {
		return MinecraftClient.getInstance().player != null && net.veloclient.velo.client.util.ClientCompat.inWorld();
	}

	/** Everybody and everything in the replay except the viewer. */
	static List<Entity> entities() {
		List<Entity> out = new ArrayList<>();
		MinecraftClient client = MinecraftClient.getInstance();
		if (!here()) {
			return out;
		}
		var world = client.world;
		for (Entity e : world.getEntities()) {
			if (e != client.player) {
				out.add(e);
			}
		}
		return out;
	}

	static Entity find(UUID id) {
		if (id != null) {
			for (Entity e : entities()) {
				if (id.equals(e.getUuid())) {
					return e;
				}
			}
		}
		return null;
	}

	/** The feet, between two ticks. */
	static double[] pos(Entity e, float partial) {
		//? if <26.1 {
		var p = e.getLerpedPos(partial);
		//?} else {
		/*var p = e.getPosition(partial);
		*///?}
		return new double[] {p.x, p.y, p.z};
	}

	static double[] velocity(Entity e) {
		//? if <26.1 {
		var v = e.getVelocity();
		//?} else {
		/*var v = e.getDeltaMovement();
		*///?}
		return new double[] {v.x, v.y, v.z};
	}

	static double height(Entity e) {
		//? if <26.1 {
		return e.getHeight();
		//?} else {
		/*return e.getBbHeight();
		*///?}
	}

	static double width(Entity e) {
		//? if <26.1 {
		return e.getWidth();
		//?} else {
		/*return e.getBbWidth();
		*///?}
	}

	static double eye(Entity e) {
		//? if <26.1 {
		return e.getStandingEyeHeight();
		//?} else {
		/*return e.getEyeHeight();
		*///?}
	}

	/** Where it looks: yaw, pitch. */
	static double[] look(Entity e, float partial) {
		//? if <26.1 {
		return new double[] {e.getYaw(partial), e.getPitch(partial)};
		//?} else {
		/*return new double[] {e.getViewYRot(partial), e.getViewXRot(partial)};
		*///?}
	}

	/** The body's own direction. */
	static double bodyYaw(Entity e, float partial) {
		if (e instanceof LivingEntity l) {
			//? if <26.1 {
			double a = l.lastBodyYaw;
			double b = l.bodyYaw;
			//?} else {
			/*double a = l.yBodyRotO;
			double b = l.yBodyRot;
			*///?}
			return a + (((b - a) % 360 + 540) % 360 - 180) * partial;
		}
		return look(e, partial)[0];
	}

	static String name(Entity e) {
		return e.getName().getString();
	}

	/** Like {@code minecraft:villager}. */
	static String type(Entity e) {
		//? if <26.1 {
		return String.valueOf(net.minecraft.registry.Registries.ENTITY_TYPE.getId(e.getType()));
		//?} else {
		/*return String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()));
		*///?}
	}

	static boolean living(Entity e) {
		return e instanceof LivingEntity;
	}

	/** Where a line from a to b first meets a block: x, y, z and the face's direction; null when it's free. */
	static double[] hit(double ax, double ay, double az, double bx, double by, double bz) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (!here()) {
			return null;
		}
		//? if <26.1 {
		var r = client.world.raycast(new net.minecraft.world.RaycastContext(new net.minecraft.util.math.Vec3d(ax, ay, az), new net.minecraft.util.math.Vec3d(bx, by, bz),
				net.minecraft.world.RaycastContext.ShapeType.VISUAL, net.minecraft.world.RaycastContext.FluidHandling.NONE, client.player));
		if (r.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) {
			return null;
		}
		var at = r.getPos();
		var side = r.getSide();
		return new double[] {at.x, at.y, at.z, side.getOffsetX(), side.getOffsetY(), side.getOffsetZ()};
		//?} else {
		/*var r = client.level.clip(new net.minecraft.world.level.ClipContext(new net.minecraft.world.phys.Vec3(ax, ay, az), new net.minecraft.world.phys.Vec3(bx, by, bz),
				net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE, client.player));
		if (r.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
			return null;
		}
		var at = r.getLocation();
		var side = r.getDirection();
		return new double[] {at.x, at.y, at.z, side.getStepX(), side.getStepY(), side.getStepZ()};
		*///?}
	}

	/** The viewer: x, y, z of the eye, yaw, pitch. */
	static double[] viewer(float partial) {
		MinecraftClient client = MinecraftClient.getInstance();
		double[] p = pos(client.player, partial);
		double[] l = look(client.player, partial);
		return new double[] {p[0], p[1] + eye(client.player), p[2], l[0], l[1]};
	}

	/** Puts the viewer's eye somewhere, standing still. */
	static void moveViewer(double x, double y, double z, double yaw, double pitch) {
		var me = MinecraftClient.getInstance().player;
		if (me == null) {
			return;
		}
		double feet = y - eye(me);
		//? if <26.1 {
		me.setVelocity(0, 0, 0);
		me.refreshPositionAndAngles(x, feet, z, (float) yaw, (float) pitch);
		me.setHeadYaw((float) yaw);
		//?} else {
		/*me.setDeltaMovement(0, 0, 0);
		me.snapTo(x, feet, z, (float) yaw, (float) pitch);
		me.setYHeadRot((float) yaw);
		*///?}
	}
}
//?}
