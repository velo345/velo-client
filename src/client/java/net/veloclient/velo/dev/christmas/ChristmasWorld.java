package net.veloclient.velo.dev.christmas;

import java.util.ArrayList;
import java.util.List;

/**
 * Every Minecraft call Christmas Mode makes on the world, per version - the rest only deals in ints and floats.
 * {@link #scan} reads the surface round the player once in a while (not per frame).
 */
final class ChristmasWorld {

	private ChristmasWorld() {
	}

	/** The surface round (cx, cz): per column the y of the top block, whether snow fits on it, and the light above it. */
	static final class Snapshot {
		int cx;
		int cz;
		int radius;
		int[] top;        // y of the top block, Integer.MIN_VALUE = nothing loaded
		boolean[] snow;   // a full block with free space above it
		int[] light;      // packed light of the cell above the top block
		final List<int[]> chests = new ArrayList<>();   // x, y, z of every chest (not ender) near the player
		final List<int[]> lamps = new ArrayList<>();

		int index(int x, int z) {
			return (z - (cz - radius)) * (radius * 2 + 1) + (x - (cx - radius));
		}

		boolean inside(int x, int z) {
			return Math.abs(x - cx) <= radius && Math.abs(z - cz) <= radius;
		}
	}

	record Stand(Object entity, String name) {
	}

	//? if <26.1 {
	static boolean loaded() {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		return client.world != null && client.player != null;
	}

	static Snapshot scan(int cx, int cz, int radius, int cy, int chestRange) {
		var world = net.minecraft.client.MinecraftClient.getInstance().world;
		Snapshot s = new Snapshot();
		s.cx = cx;
		s.cz = cz;
		s.radius = radius;
		int side = radius * 2 + 1;
		s.top = new int[side * side];
		s.snow = new boolean[side * side];
		s.light = new int[side * side];
		var pos = new net.minecraft.util.math.BlockPos.Mutable();
		var above = new net.minecraft.util.math.BlockPos.Mutable();
		for (int z = cz - radius; z <= cz + radius; z++) {
			for (int x = cx - radius; x <= cx + radius; x++) {
				int i = s.index(x, z);
				s.top[i] = Integer.MIN_VALUE;
				if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
					continue;
				}
				int y = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, x, z) - 1;
				pos.set(x, y, z);
				var state = world.getBlockState(pos);
				s.top[i] = y;
				if (state.isFullCube(world, pos) && state.getFluidState().isEmpty()) {
					above.set(x, y + 1, z);
					var up = world.getBlockState(above);
					if (up.getCollisionShape(world, above).isEmpty() && up.getFluidState().isEmpty()) {
						s.snow[i] = true;
						s.light[i] = net.minecraft.client.render.WorldRenderer.getLightmapCoordinates(world, above);
					}
				}
			}
		}
		for (int z = cz - chestRange; z <= cz + chestRange; z++) {
			for (int x = cx - chestRange; x <= cx + chestRange; x++) {
				if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
					continue;
				}
				for (int y = cy - chestRange; y <= cy + chestRange; y++) {
					pos.set(x, y, z);
					var state = world.getBlockState(pos);
					if (state.isOf(net.minecraft.block.Blocks.CHEST) || state.isOf(net.minecraft.block.Blocks.TRAPPED_CHEST)) {
						s.chests.add(new int[] {x, y, z, net.minecraft.client.render.WorldRenderer.getLightmapCoordinates(world, pos.up())});
					}
				}
			}
		}
		return s;
	}

	static List<Stand> armorStands() {
		List<Stand> out = new ArrayList<>();
		var world = net.minecraft.client.MinecraftClient.getInstance().world;
		if (world == null) {
			return out;
		}
		for (net.minecraft.entity.Entity e : world.getEntities()) {
			if (e.getType() == net.minecraft.entity.EntityType.ARMOR_STAND && e.hasCustomName()) {
				out.add(new Stand(e, e.getCustomName().getString()));
			}
		}
		return out;
	}

	static double[] pos(Object entity) {
		return net.veloclient.velo.client.pvp.PvpCompat.renderPos((net.minecraft.entity.Entity) entity);
	}

	static float yaw(Object entity) {
		return ((net.minecraft.entity.Entity) entity).getYaw();
	}

	static boolean isStand(Object entity) {
		return entity instanceof net.minecraft.entity.Entity e && e.getType() == net.minecraft.entity.EntityType.ARMOR_STAND;
	}

	/** Lid openness 0..1 of the chest at the position (the game's own animation). */
	static float lid(int x, int yy, int z) {
		var world = net.minecraft.client.MinecraftClient.getInstance().world;
		if (world != null && world.getBlockEntity(new net.minecraft.util.math.BlockPos(x, yy, z)) instanceof net.minecraft.block.entity.ChestBlockEntity c) {
			return c.getAnimationProgress(1f);
		}
		return 0f;
	}

	/** Facing of the chest as a yaw (south = 0). */
	static float chestYaw(int x, int yy, int z) {
		var world = net.minecraft.client.MinecraftClient.getInstance().world;
		if (world != null) {
			var st = world.getBlockState(new net.minecraft.util.math.BlockPos(x, yy, z));
			if (st.contains(net.minecraft.block.ChestBlock.FACING)) {
				var d = st.get(net.minecraft.block.ChestBlock.FACING);
				return (float) Math.toDegrees(Math.atan2(-d.getOffsetX(), d.getOffsetZ()));
			}
		}
		return 180f;
	}

	static String customName(Object entity) {
		var name = ((net.minecraft.entity.Entity) entity).getCustomName();
		return name == null ? null : name.getString();
	}

	static int light(double x, double y, double z) {
		var world = net.minecraft.client.MinecraftClient.getInstance().world;
		return world == null ? 0xF000F0
				: net.minecraft.client.render.WorldRenderer.getLightmapCoordinates(world, net.minecraft.util.math.BlockPos.ofFloored(x, y, z));
	}
	//?} else {
	/*static boolean loaded() {
		var client = net.minecraft.client.Minecraft.getInstance();
		return client.level != null && client.player != null;
	}

	static Snapshot scan(int cx, int cz, int radius, int cy, int chestRange) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		Snapshot s = new Snapshot();
		s.cx = cx;
		s.cz = cz;
		s.radius = radius;
		int side = radius * 2 + 1;
		s.top = new int[side * side];
		s.snow = new boolean[side * side];
		s.light = new int[side * side];
		var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		var above = new net.minecraft.core.BlockPos.MutableBlockPos();
		for (int z = cz - radius; z <= cz + radius; z++) {
			for (int x = cx - radius; x <= cx + radius; x++) {
				int i = s.index(x, z);
				s.top[i] = Integer.MIN_VALUE;
				if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
					continue;
				}
				int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
				pos.set(x, y, z);
				var state = level.getBlockState(pos);
				s.top[i] = y;
				if (state.isCollisionShapeFullBlock(level, pos) && state.getFluidState().isEmpty()) {
					above.set(x, y + 1, z);
					var up = level.getBlockState(above);
					if (up.getCollisionShape(level, above).isEmpty() && up.getFluidState().isEmpty()) {
						s.snow[i] = true;
						s.light[i] = light(x, y + 1, z);
					}
				}
			}
		}
		for (int z = cz - chestRange; z <= cz + chestRange; z++) {
			for (int x = cx - chestRange; x <= cx + chestRange; x++) {
				if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
					continue;
				}
				for (int y = cy - chestRange; y <= cy + chestRange; y++) {
					pos.set(x, y, z);
					var state = level.getBlockState(pos);
					if (state.is(net.minecraft.world.level.block.Blocks.CHEST) || state.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)) {
						s.chests.add(new int[] {x, y, z, light(x, y + 1, z)});
					}
				}
			}
		}
		return s;
	}

	static List<Stand> armorStands() {
		List<Stand> out = new ArrayList<>();
		var level = net.minecraft.client.Minecraft.getInstance().level;
		if (level == null) {
			return out;
		}
		for (net.minecraft.world.entity.Entity e : level.entitiesForRendering()) {
			if (isStand(e) && e.hasCustomName()) {
				out.add(new Stand(e, e.getCustomName().getString()));
			}
		}
		return out;
	}

	static double[] pos(Object entity) {
		return net.veloclient.velo.client.pvp.PvpCompat.renderPos((net.minecraft.world.entity.Entity) entity);
	}

	static float yaw(Object entity) {
		return ((net.minecraft.world.entity.Entity) entity).getYRot();
	}

	//? if >=26.2 {
	/^static boolean isStand(Object entity) {
		return entity instanceof net.minecraft.world.entity.Entity e && e.getType() == net.minecraft.world.entity.EntityTypes.ARMOR_STAND;
	}
	^///?} else {
	static boolean isStand(Object entity) {
		return entity instanceof net.minecraft.world.entity.Entity e && e.getType() == net.minecraft.world.entity.EntityType.ARMOR_STAND;
	}
	//?}

	static String customName(Object entity) {
		var name = ((net.minecraft.world.entity.Entity) entity).getCustomName();
		return name == null ? null : name.getString();
	}

	// lid openness 0..1 of the chest at the position (the game's own animation)
	static float lid(int x, int yy, int z) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		if (level != null && level.getBlockEntity(new net.minecraft.core.BlockPos(x, yy, z)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity c) {
			return c.getOpenNess(1f);
		}
		return 0f;
	}

	// facing of the chest as a yaw (south = 0)
	static float chestYaw(int x, int yy, int z) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		if (level != null) {
			var st = level.getBlockState(new net.minecraft.core.BlockPos(x, yy, z));
			if (st.hasProperty(net.minecraft.world.level.block.ChestBlock.FACING)) {
				return st.getValue(net.minecraft.world.level.block.ChestBlock.FACING).toYRot();
			}
		}
		return 180f;
	}

	//? if <26.2 {
	static int light(double x, double y, double z) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		return level == null ? 0xF000F0
				: net.minecraft.client.renderer.LevelRenderer.getLightCoords(level, net.minecraft.core.BlockPos.containing(x, y, z));
	}
	//?} else {
	/^static int light(double x, double y, double z) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		return level == null ? 0xF000F0
				: net.minecraft.util.LightCoordsUtil.getLightCoords(level, net.minecraft.core.BlockPos.containing(x, y, z));
	}
	^///?}
	*///?}
}
