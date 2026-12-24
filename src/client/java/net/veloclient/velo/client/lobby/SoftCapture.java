package net.veloclient.velo.client.lobby;

//? if <26 {
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Remembers where you were last in the world you play in, for the lobby behind the title screen (Minecraft
 * before 26.x; 26.2 has its own {@link SceneCapture}). Same idea: every few seconds it rates the view from where you
 * stand; a usable place is copied over a few seconds, then packed and written off-thread.
 */
final class SoftCapture {

	private SoftCapture() {
	}

	private static final int WARM_UP = 20 * 10;
	private static final int CHECK_EVERY = 20 * 4;
	// between two copies, and how long a player who stays put keeps theirs
	private static final long MIN_GAP = 120_000, STAYING = 600_000;
	private static final int DIRECTIONS = 8;
	private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Velo lobby scene");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private static ClientWorld level;
	private static int ticks;
	private static boolean broken;
	private static volatile boolean writing;
	private static String id;
	private static float baseYaw;
	private static long savedAt;

	private static Vec3d spot;
	private static Vec3d lastSpot;
	private static int direction;
	private static double directionScore;
	private static float directionYaw;

	private static Job job;

	static void tick(MinecraftClient client) {
		if (broken) {
			return;
		}
		try {
			if (client.world == null || client.player == null) {
				if (level != null) {
					forget();
				}
				return;
			}
			if (client.world != level) {
				forget();
				level = client.world;
			}
			if (!Lobby.supported() || net.veloclient.velo.client.util.ClientCompat.currentServerAddress() == null && !net.veloclient.velo.client.util.ClientCompat.isSingleplayer()) {
				return;
			}
			if (job != null) {
				if (job.step()) {
					Job done = job;
					job = null;
					writing = true;
					WRITER.execute(done::finish);
				}
				return;
			}
			if (++ticks < WARM_UP || writing) {
				return;
			}
			if (spot != null) {
				rate();
			} else if (ticks % CHECK_EVERY == 0) {
				begin(client.player);
			}
		} catch (RuntimeException | LinkageError e) {
			broken = true;
			forget();
			net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby scene capture is off for this session", e);
		}
	}

	// Leaving the world (before it goes away): stores the nearest free place around you, all at once.
	static void leaving() {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		var world = client.world;
		var player = client.player;
		if (broken || world == null || player == null || !Lobby.supported() || Lobby.style() == 0
				|| net.veloclient.velo.client.util.ClientCompat.currentServerAddress() == null && !net.veloclient.velo.client.util.ClientCompat.isSingleplayer()) {
			return;
		}
		long begun = System.nanoTime();
		try {
			level = world;
			SpotFinder.Spot found = SpotFinder.find(grid(world), (x, y, z, yaw) -> score(new net.minecraft.util.math.Vec3d(x, y, z), yaw),
					player.getX(), player.getY(), player.getZ(), player.getYaw());
			// open water or the void all around: the last good place stays
			if (found != null) {
				Job last = new Job(world, SceneStore.id(key()), placeName(), new net.minecraft.util.math.Vec3d(found.x(), found.y(), found.z()), found.yaw(), 100);
				while (!last.step()) {
					// the game is leaving anyway
				}
				// on the writer thread so an older copy can't land afterwards, and waited for so quitting can't lose it
				WRITER.submit(last::finish).get(10, java.util.concurrent.TimeUnit.SECONDS);
				int bare = 0;
				for (short height : last.data.farY) {
					bare += height == SceneData.NO_HEIGHT ? 1 : 0;
				}
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] Lobby scene saved on leaving in {} ms ({} of {} far cells not loaded, {} left empty)",
						(System.nanoTime() - begun) / 1_000_000, last.data.unseen.cardinality(), last.data.farY.length, bare);
			}
		} catch (InterruptedException | java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException | RuntimeException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby scene not saved on leaving", e);
		} finally {
			forget();
		}
	}

	private static SpotFinder.Grid grid(ClientWorld world) {
		var pos = new BlockPos.Mutable();
		return new SpotFinder.Grid() {
			@Override
			public double top(int x, int y, int z) {
				var shape = world.getBlockState(pos.set(x, y, z)).getCollisionShape(world, pos);
				return shape.isEmpty() ? 0 : shape.getMax(net.minecraft.util.math.Direction.Axis.Y);
			}

			@Override
			public boolean fluid(int x, int y, int z) {
				return !world.getBlockState(pos.set(x, y, z)).getFluidState().isEmpty();
			}
		};
	}

	private static void forget() {
		level = null;
		job = null;
		spot = null;
		lastSpot = null;
		savedAt = 0;
		id = null;
		ticks = 0;
	}

	private static String key() {
		if (net.veloclient.velo.client.util.ClientCompat.isSingleplayer()) {
			return "world:" + net.veloclient.velo.client.util.ClientCompat.singleplayerWorldName();
		}
		return "server:" + net.veloclient.velo.client.util.ClientCompat.currentServerAddress().toLowerCase(Locale.ROOT);
	}

	private static String placeName() {
		if (net.veloclient.velo.client.util.ClientCompat.isSingleplayer()) {
			return String.valueOf(net.veloclient.velo.client.util.ClientCompat.singleplayerWorldName());
		}
		String name = net.veloclient.velo.client.util.ClientCompat.currentServerName();
		String saved = net.veloclient.velo.client.gui.title.MenuInfo.savedServerName(net.veloclient.velo.client.util.ClientCompat.currentServerAddress());
		return saved != null && !saved.isBlank() ? saved : name != null && !name.isBlank() ? name : net.veloclient.velo.client.util.ClientCompat.currentServerAddress();
	}

	private static void begin(ClientPlayerEntity player) {
		if (!player.isOnGround() || player.isSpectator() || player.hasVehicle() || player.isTouchingWater() || player.isInLava()) {
			return;
		}
		Vec3d at = player.getEntityPos();
		long now = System.currentTimeMillis();
		if (now - savedAt < MIN_GAP || lastSpot != null && lastSpot.squaredDistanceTo(at) < 36 && now - savedAt < STAYING) {
			return;
		}
		if (id == null) {
			id = SceneStore.id(key());
		}
		spot = at;
		baseYaw = player.getYaw();
		direction = 0;
		directionScore = 0;
	}

	// one of the eight directions per tick; after the last the best one decides
	private static void rate() {
		// starting with where you look: that view wins unless another is clearly better
		float yaw = baseYaw + direction * 360f / DIRECTIONS;
		double score = SpotFinder.visible(grid(level), spot.x, spot.y, spot.z, yaw, SpotFinder.FAR) ? score(spot, yaw) : 0;
		if (score > 0) {
			score += direction == 0 ? 30 : direction == 1 || direction == DIRECTIONS - 1 ? 15 : 0;
		}
		if (score > directionScore) {
			directionScore = score;
			directionYaw = yaw;
		}
		if (++direction < DIRECTIONS) {
			return;
		}
		Vec3d at = spot;
		spot = null;
		// nothing usable around here: the last good place stays
		if (directionScore <= 0) {
			return;
		}
		lastSpot = at;
		savedAt = System.currentTimeMillis();
		job = new Job(level, id, placeName(), at, directionYaw, (int) directionScore);
	}

	private static final BlockPos.Mutable POS = new BlockPos.Mutable();

	private static BlockState at(double x, double y, double z) {
		return level.getBlockState(POS.set(x, y, z));
	}

	private static boolean solid(BlockState state) {
		return state.blocksMovement() || !state.getFluidState().isEmpty();
	}

	// 0-100: how good the picture would be, looking along yaw with the player in front of the lens
	private static double score(net.minecraft.util.math.Vec3d spot, float yaw) {
		double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
		double x = spot.x, y = spot.y, z = spot.z;
		// room for the party left and right, on level ground
		int level3 = 0;
		for (int a = -2; a <= 2; a++) {
			for (int b = -1; b <= 1; b++) {
				double px = x - dz * a * 1.2 + dx * b, pz = z + dx * a * 1.2 + dz * b;
				if (solid(at(px, y - 0.5, pz)) && !solid(at(px, y + 0.6, pz)) && !solid(at(px, y + 1.5, pz))) {
					level3++;
				}
			}
		}
		boolean roofed = level.getDimension().hasCeiling();
		double open = 0, built = 0, lights = 0, change = 0;
		int rays = 0, sky = 0, hits = 0;
		double lastDistance = -1;
		for (int fan = -3; fan <= 3; fan++) {
			double angle = Math.toRadians(yaw + fan * 9);
			double rx = -Math.sin(angle), rz = Math.cos(angle);
			for (int up = 0; up < 3; up++) {
				double slope = up == 0 ? -0.08 : up == 1 ? 0.06 : 0.3;
				rays++;
				double d = 2;
				boolean hit = false;
				for (; d < 64; d += d < 16 ? 1 : 2) {
					BlockState state = at(x + rx * d, y + 1.6 + slope * d, z + rz * d);
					if (state.getLuminance() > 6) {
						lights++;
					}
					if (state.isOpaque() || state.blocksMovement()) {
						hit = true;
						break;
					}
				}
				if (hit) {
					hits++;
					built += built(POS) ? 1 : 0;
					if (lastDistance > 0) {
						change += Math.min(12, Math.abs(lastDistance - d)) / 12;
					}
					lastDistance = d;
				} else if (up == 2) {
					sky++;
				}
				open += Math.min(1, d / 48);
			}
		}
		double score = 34 * open / rays;
		score += roofed ? 8 : 20.0 * sky / 7;
		score += 18 * Math.min(1, built / 6);
		score += 12 * Math.min(1, lights / 4);
		score += 8 * Math.min(1, change / 5);
		score += 8 * level3 / 15.0;
		if (hits == 0) {
			score -= 15; // an empty plain
		}
		if (!roofed && !level.isSkyVisible(BlockPos.ofFloored(x, y + 1, z))) {
			score -= 14;
		}
		return Math.max(1, score);
	}

	private static boolean built(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isIn(BlockTags.LEAVES) || state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.DIRT)
				|| state.isIn(BlockTags.SAND) || state.isIn(BlockTags.ICE) || state.isIn(BlockTags.SNOW)
				|| state.isIn(BlockTags.BASE_STONE_OVERWORLD) || state.isIn(BlockTags.BASE_STONE_NETHER)) {
			return false;
		}
		String name = Registries.BLOCK.getId(state.getBlock()).getPath();
		return !name.endsWith("grass_block") && !name.equals("end_stone") && !name.endsWith("_ore") && !name.equals("gravel") && !name.equals("sandstone")
				&& !name.equals("mud") && !name.equals("clay") && !name.equals("calcite") && !name.endsWith("terracotta");
	}

	// Copying one place, a slice per tick on the game thread; packing and writing happen in finish() on another thread.
	private static final class Job {
		private final ClientWorld world;
		private final String sceneId;
		private final SceneData data = new SceneData();
		private final int x0, y0, z0;
		private final IdentityHashMap<BlockState, Integer> ids = new IdentityHashMap<>();
		private final List<String> names = new ArrayList<>();
		private final BlockPos.Mutable pos = new BlockPos.Mutable();
		private final BlockState[] farStates = new BlockState[SceneData.FAR * SceneData.FAR];
		private int phase, at;

		Job(ClientWorld world, String sceneId, String name, Vec3d spot, float yaw, int score) {
			this.world = world;
			this.sceneId = sceneId;
			double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
			// more of the area lies ahead of the camera, but the view can be turned: enough stays behind you
			x0 = (int) Math.floor(spot.x + dx * 14) - SceneData.SIZE / 2;
			z0 = (int) Math.floor(spot.z + dz * 14) - SceneData.SIZE / 2;
			y0 = Math.floorDiv((int) Math.floor(spot.y) - 28, 16) * 16;
			data.name = name;
			data.server = !net.veloclient.velo.client.util.ClientCompat.isSingleplayer();
			data.savedAt = System.currentTimeMillis();
			data.score = score;
			data.dimension = world.getRegistryKey() == net.minecraft.world.World.END ? SceneData.END
					: world.getDimension().hasCeiling() ? SceneData.NETHER : SceneData.OVERWORLD;
			long time = world.getTimeOfDay();
			data.time = (int) Math.floorMod(time, 24000L);
			data.moonPhase = (int) Math.floorMod(time / 24000L, 8L);
			data.x = (float) (spot.x - x0);
			data.y = (float) (spot.y - y0);
			data.z = (float) (spot.z - z0);
			data.yaw = yaw;
			ids.put(Blocks.AIR.getDefaultState(), 0);
			names.add("minecraft:air");
		}

		// a slice of the copy; true when everything is there
		boolean step() {
			boolean sky = world.getDimension().hasSkyLight();
			// at most ~1.5 ms of the game thread per tick, so a copy is not felt while playing
			long until = System.nanoTime() + 1_500_000;
			if (phase == 0) {
				int total = SceneData.LAYER * SceneData.HEIGHT;
				for (int i = 0; i < 16000 && at < total && (i % 64 != 0 || i == 0 || System.nanoTime() < until); i++, at++) {
					int y = at / SceneData.LAYER, z = at / SceneData.SIZE % SceneData.SIZE, x = at % SceneData.SIZE;
					pos.set(x0 + x, y0 + y, z0 + z);
					data.blocks[at] = id(world.getBlockState(pos));
					int block = world.getLightLevel(LightType.BLOCK, pos);
					int skyLevel = sky ? world.getLightLevel(LightType.SKY, pos) : 0;
					data.light[at] = (byte) (block << 4 | skyLevel);
				}
				if (at >= total) {
					phase = 1;
					at = 0;
				}
				return false;
			}
			for (int i = 0; i < 1500 && at < farStates.length && (i == 0 || System.nanoTime() < until); i++, at++) {
				far(at);
			}
			return at >= farStates.length;
		}

		private void far(int i) {
			int x = x0 + SceneData.FAR_START + i % SceneData.FAR * SceneData.CELL, z = z0 + SceneData.FAR_START + i / SceneData.FAR * SceneData.CELL;
			data.farY[i] = SceneData.NO_HEIGHT;
			data.farTint[i] = -1;
			if (data.dimension == SceneData.NETHER) {
				return;
			}
			if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
				data.unseen.set(i);
				return;
			}
			int y = world.getTopY(Heightmap.Type.WORLD_SURFACE, x, z);
			BlockState state = world.getBlockState(pos.set(x, y, z));
			for (int down = 0; down < 3 && !state.blocksMovement() && state.getFluidState().isEmpty(); down++) {
				state = world.getBlockState(pos.set(x, --y, z)); // plants and snow layers
			}
			if (state.isAir() || y < world.getBottomY()) {
				return;
			}
			data.farY[i] = (short) (y - y0);
			farStates[i] = state;
		}

		private short id(BlockState state) {
			Integer found = ids.get(state);
			if (found == null) {
				if (names.size() >= 30000) {
					return 0;
				}
				found = names.size();
				ids.put(state, found);
				names.add(net.minecraft.command.argument.BlockArgumentParser.stringifyBlockState(state));
			}
			return (short) (int) found;
		}

		// background thread: packs and writes
		void finish() {
			try {
				for (int i = 0; i < farStates.length; i++) {
					data.farBlock[i] = farStates[i] == null ? 0 : id(farStates[i]);
				}
				data.continueFar();
				data.palette = names.toArray(new String[0]);
				SceneStore.save(sceneId, data);
			} catch (java.io.IOException | RuntimeException e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby scene not saved", e);
			} finally {
				writing = false;
			}
		}
	}
}
//?}
