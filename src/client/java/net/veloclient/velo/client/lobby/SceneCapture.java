package net.veloclient.velo.client.lobby;

/**
 * Remembers where you were last in the world you are playing in, for the lobby behind the title screen and the
 * launcher. Every few seconds it looks for a usable view from where you stand (one direction per tick); the place is
 * then copied in small steps and written by a background thread, so leaving at any time keeps your last spot.
 */
public final class SceneCapture {

	private SceneCapture() {
	}

	//? if >=26.1 {
	/*private static final int WARM_UP = 20 * 10;
	private static final int CHECK_EVERY = 20 * 4;
	// between two copies, and how long a player who stays put keeps theirs (leaving the world copies anyway, so rarely)
	private static final long MIN_GAP = 120_000, STAYING = 600_000;
	private static final int DIRECTIONS = 8;
	private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Velo lobby scene");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private static net.minecraft.client.multiplayer.ClientLevel level;
	private static int ticks;
	private static boolean broken;
	private static volatile boolean writing;
	private static String id;
	private static float baseYaw;
	private static long savedAt;

	// the spot being rated
	private static net.minecraft.world.phys.Vec3 spot;
	private static net.minecraft.world.phys.Vec3 lastSpot;
	private static int direction;
	private static double directionScore;
	private static float directionYaw;

	private static Job job;

	public static void tick(net.minecraft.client.Minecraft client) {
		if (broken) {
			return;
		}
		try {
			if (client.level == null || client.player == null) {
				if (level != null) {
					forget();
				}
				return;
			}
			if (client.level != level) {
				forget();
				level = client.level;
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
			} else if (ticks % CHECK_EVERY == 0 && Lobby.style() != 0) {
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
		var client = net.minecraft.client.Minecraft.getInstance();
		var world = client.level;
		var player = client.player;
		if (broken || world == null || player == null || !Lobby.supported() || Lobby.style() == 0
				|| net.veloclient.velo.client.util.ClientCompat.currentServerAddress() == null && !net.veloclient.velo.client.util.ClientCompat.isSingleplayer()) {
			return;
		}
		long begun = System.nanoTime();
		try {
			level = world;
			SpotFinder.Spot found = SpotFinder.find(grid(world), (x, y, z, yaw) -> score(new net.minecraft.world.phys.Vec3(x, y, z), yaw),
					player.getX(), player.getY(), player.getZ(), player.getYRot());
			// open water or the void all around: the last good place stays
			if (found != null) {
				Job last = new Job(world, SceneStore.id(key()), placeName(), new net.minecraft.world.phys.Vec3(found.x(), found.y(), found.z()), found.yaw(), 100);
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

	private static SpotFinder.Grid grid(net.minecraft.client.multiplayer.ClientLevel world) {
		var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		return new SpotFinder.Grid() {
			@Override
			public double top(int x, int y, int z) {
				var shape = world.getBlockState(pos.set(x, y, z)).getCollisionShape(world, pos);
				return shape.isEmpty() ? 0 : shape.max(net.minecraft.core.Direction.Axis.Y);
			}

			@Override
			public boolean fluid(int x, int y, int z) {
				return !world.getBlockState(pos.set(x, y, z)).getFluidState().isEmpty();
			}
		};
	}

	// Dev only (TitleShots): stores the place the player stands at, looking the way they look.
	static void now(String name, float yaw) {
		var client = net.minecraft.client.Minecraft.getInstance();
		job = new Job(client.level, name, "", client.player.position(), yaw, 1);
	}

	static boolean busy() {
		return job != null || writing;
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
		return "server:" + net.veloclient.velo.client.util.ClientCompat.currentServerAddress().toLowerCase(java.util.Locale.ROOT);
	}

	private static String placeName() {
		if (net.veloclient.velo.client.util.ClientCompat.isSingleplayer()) {
			return String.valueOf(net.veloclient.velo.client.util.ClientCompat.singleplayerWorldName());
		}
		String name = net.veloclient.velo.client.util.ClientCompat.currentServerName();
		String saved = net.veloclient.velo.client.gui.title.MenuInfo.savedServerName(net.veloclient.velo.client.util.ClientCompat.currentServerAddress());
		return saved != null && !saved.isBlank() ? saved : name != null && !name.isBlank() ? name : net.veloclient.velo.client.util.ClientCompat.currentServerAddress();
	}

	private static void begin(net.minecraft.client.player.LocalPlayer player) {
		if (!player.onGround() || player.isSpectator() || player.isPassenger() || player.isInWater() || player.isInLava()) {
			return;
		}
		net.minecraft.world.phys.Vec3 at = player.position();
		long now = System.currentTimeMillis();
		if (now - savedAt < MIN_GAP || lastSpot != null && lastSpot.distanceToSqr(at) < 36 && now - savedAt < STAYING) {
			return;
		}
		if (id == null) {
			id = SceneStore.id(key());
		}
		spot = at;
		baseYaw = player.getYRot();
		direction = 0;
		directionScore = 0;
	}

	// one of the eight directions; after the last the best one decides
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
		net.minecraft.world.phys.Vec3 at = spot;
		spot = null;
		// nothing usable around here: the last good place stays
		if (directionScore <= 0) {
			return;
		}
		lastSpot = at;
		savedAt = System.currentTimeMillis();
		job = new Job(level, id, placeName(), at, directionYaw, (int) directionScore);
	}

	private static final net.minecraft.core.BlockPos.MutableBlockPos POS = new net.minecraft.core.BlockPos.MutableBlockPos();

	private static net.minecraft.world.level.block.state.BlockState at(double x, double y, double z) {
		return level.getBlockState(POS.set(x, y, z));
	}

	private static boolean solid(net.minecraft.world.level.block.state.BlockState state) {
		return LobbyGpu.blocksMotion(state) || !state.getFluidState().isEmpty();
	}

	// 0-100: how good the picture would be, looking along yaw with the player in front of the lens
	private static double score(net.minecraft.world.phys.Vec3 spot, float yaw) {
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
		boolean roofed = level.dimensionType().hasCeiling();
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
					var state = at(x + rx * d, y + 1.6 + slope * d, z + rz * d);
					if (state.getLightEmission() > 6) {
						lights++;
					}
					if (state.isSolidRender() || LobbyGpu.blocksMotion(state)) {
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
		if (!roofed && !level.canSeeSky(net.minecraft.core.BlockPos.containing(x, y + 1, z))) {
			score -= 14;
		}
		return Math.max(1, score);
	}

	private static boolean built(net.minecraft.core.BlockPos pos) {
		var state = level.getBlockState(pos);
		if (state.is(net.minecraft.tags.BlockTags.LEAVES) || state.is(net.minecraft.tags.BlockTags.LOGS) || state.is(net.minecraft.tags.BlockTags.DIRT)
				|| state.is(net.minecraft.tags.BlockTags.SAND) || state.is(net.minecraft.tags.BlockTags.ICE) || state.is(net.minecraft.tags.BlockTags.SNOW)
				|| state.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || state.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)) {
			return false;
		}
		String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return !name.endsWith("grass_block") && !name.equals("end_stone") && !name.endsWith("_ore") && !name.equals("gravel") && !name.equals("sandstone")
				&& !name.equals("mud") && !name.equals("clay") && !name.equals("calcite") && !name.endsWith("terracotta");
	}

	// Copying one place. The game thread only copies compact section data; reading it out happens in finish().
	private static final class Job {
		private final net.minecraft.client.multiplayer.ClientLevel world;
		private final String sceneId;
		private final SceneData data = new SceneData();
		private final int x0, y0, z0, sectionsWide;
		@SuppressWarnings("unchecked")
		private final net.minecraft.world.level.chunk.PalettedContainer<net.minecraft.world.level.block.state.BlockState>[] states;
		private final net.minecraft.world.level.chunk.DataLayer[] blockLight, skyLight;
		private final int[] skyFill;
		private final it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<net.minecraft.world.level.block.state.BlockState> ids = new it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<>();
		private final java.util.List<String> names = new java.util.ArrayList<>();
		private final net.minecraft.world.level.block.state.BlockState[] farStates = new net.minecraft.world.level.block.state.BlockState[SceneData.FAR * SceneData.FAR];
		private final net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		private int phase, at;

		@SuppressWarnings("unchecked")
		Job(net.minecraft.client.multiplayer.ClientLevel world, String sceneId, String name, net.minecraft.world.phys.Vec3 spot, float yaw, int score) {
			this.world = world;
			this.sceneId = sceneId;
			double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
			// more of the area lies ahead of the camera, but the view can be turned: enough stays behind you
			x0 = net.minecraft.util.Mth.floor(spot.x + dx * 14) - SceneData.SIZE / 2;
			z0 = net.minecraft.util.Mth.floor(spot.z + dz * 14) - SceneData.SIZE / 2;
			y0 = Math.floorDiv(net.minecraft.util.Mth.floor(spot.y) - 28, 16) * 16;
			sectionsWide = SceneData.SIZE / 16 + 1;
			int sections = sectionsWide * sectionsWide * (SceneData.HEIGHT / 16);
			states = new net.minecraft.world.level.chunk.PalettedContainer[sections];
			blockLight = new net.minecraft.world.level.chunk.DataLayer[sections];
			skyLight = new net.minecraft.world.level.chunk.DataLayer[sections];
			skyFill = new int[sections];
			data.name = name;
			data.server = !net.veloclient.velo.client.util.ClientCompat.isSingleplayer();
			data.savedAt = System.currentTimeMillis();
			data.score = score;
			data.dimension = world.dimension() == net.minecraft.world.level.Level.END ? SceneData.END
					: world.dimensionType().hasCeiling() ? SceneData.NETHER : SceneData.OVERWORLD;
			long time = world.getOverworldClockTime();
			data.time = (int) Math.floorMod(time, 24000L);
			data.moonPhase = (int) Math.floorMod(time / 24000L, 8L);
			data.x = (float) (spot.x - x0);
			data.y = (float) (spot.y - y0);
			data.z = (float) (spot.z - z0);
			data.yaw = yaw;
			ids.defaultReturnValue(-1);
			ids.put(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
			names.add("minecraft:air");
		}

		// a small piece of the copy; true when everything is there
		boolean step() {
			// at most ~1.5 ms of the game thread per tick: the far ring alone used to cost ~5 ms a tick, felt while walking
			long until = System.nanoTime() + 1_500_000;
			switch (phase) {
				case 0 -> {
					for (int i = 0; i < 8 && at < states.length && (i == 0 || System.nanoTime() < until); i++, at++) {
						section(at);
					}
					if (at >= states.length) {
						phase = 1;
						at = 0;
					}
				}
				case 1 -> {
					var top = net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE;
					for (int i = 0; i < 64 && at < SceneData.TINTS * SceneData.TINTS && (i == 0 || System.nanoTime() < until); i++, at++) {
						int x = x0 + at % SceneData.TINTS * 2, z = z0 + at / SceneData.TINTS * 2;
						int y = Math.min(world.getHeight(top, x, z), y0 + SceneData.HEIGHT);
						pos.set(x, y, z);
						data.tints[SceneData.GRASS][at] = world.getBlockTint(pos, net.minecraft.client.renderer.BiomeColors.GRASS_COLOR_RESOLVER);
						data.tints[SceneData.FOLIAGE][at] = world.getBlockTint(pos, net.minecraft.client.renderer.BiomeColors.FOLIAGE_COLOR_RESOLVER);
						data.tints[SceneData.DRY_FOLIAGE][at] = world.getBlockTint(pos, net.minecraft.client.renderer.BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER);
						data.tints[SceneData.WATER][at] = world.getBlockTint(pos, net.minecraft.client.renderer.BiomeColors.WATER_COLOR_RESOLVER);
					}
					if (at >= SceneData.TINTS * SceneData.TINTS) {
						phase = 2;
						at = 0;
					}
				}
				default -> {
					for (int i = 0; i < 500 && at < farStates.length && (i == 0 || System.nanoTime() < until); i++, at++) {
						far(at);
					}
					return at >= farStates.length;
				}
			}
			return false;
		}

		private void section(int i) {
			int sx = (x0 >> 4) + i % sectionsWide, sz = (z0 >> 4) + i / sectionsWide % sectionsWide, sy = (y0 >> 4) + i / (sectionsWide * sectionsWide);
			if (!world.getChunkSource().hasChunk(sx, sz)) {
				skyFill[i] = 15;
				return;
			}
			var chunk = world.getChunk(sx, sz);
			int index = chunk.getSectionIndexFromSectionY(sy);
			if (index >= 0 && index < chunk.getSections().length) {
				var section = chunk.getSection(index);
				if (!section.hasOnlyAir()) {
					states[i] = section.getStates().copy();
				}
			}
			var where = net.minecraft.core.SectionPos.of(sx, sy, sz);
			var engine = world.getLightEngine();
			var block = engine.getLayerListener(net.minecraft.world.level.LightLayer.BLOCK).getDataLayerData(where);
			blockLight[i] = block == null || block.isEmpty() ? null : block.copy();
			if (world.dimensionType().hasSkyLight()) {
				var listener = engine.getLayerListener(net.minecraft.world.level.LightLayer.SKY);
				var sky = listener.getDataLayerData(where);
				skyLight[i] = sky == null ? null : sky.copy();
				skyFill[i] = sky != null ? 0 : listener.getLightValue(pos.set(where.minBlockX() + 8, where.minBlockY() + 8, where.minBlockZ() + 8));
			}
		}

		private void far(int i) {
			int x = x0 + SceneData.FAR_START + i % SceneData.FAR * SceneData.CELL, z = z0 + SceneData.FAR_START + i / SceneData.FAR * SceneData.CELL;
			data.farY[i] = SceneData.NO_HEIGHT;
			data.farTint[i] = -1;
			if (data.dimension == SceneData.NETHER) {
				return;
			}
			if (!world.getChunkSource().hasChunk(x >> 4, z >> 4)) {
				data.unseen.set(i);
				return;
			}
			var chunk = world.getChunk(x >> 4, z >> 4);
			int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
			var state = chunk.getBlockState(pos.set(x, y, z));
			for (int down = 0; down < 3 && !LobbyGpu.blocksMotion(state) && state.getFluidState().isEmpty(); down++) {
				state = chunk.getBlockState(pos.set(x, --y, z)); // plants and snow layers
			}
			if (state.isAir() || y < world.getMinY()) {
				return;
			}
			data.farY[i] = (short) (y - y0);
			farStates[i] = state;
			var tints = net.minecraft.client.Minecraft.getInstance().getBlockColors().getTintSources(state);
			if (!state.getFluidState().isEmpty()) {
				data.farTint[i] = world.getBlockTint(pos, net.minecraft.client.renderer.BiomeColors.WATER_COLOR_RESOLVER);
			} else if (!tints.isEmpty() && tints.getFirst() != null) {
				data.farTint[i] = tints.getFirst().colorInWorld(state, world, pos);
			}
		}

		private short id(net.minecraft.world.level.block.state.BlockState state) {
			int found = ids.getInt(state);
			if (found < 0) {
				found = names.size();
				if (found >= 30000) {
					return 0;
				}
				ids.put(state, found);
				names.add(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(state));
			}
			return (short) found;
		}

		// background thread: reads the copies out, packs and writes them
		void finish() {
			try {
				for (int y = 0; y < SceneData.HEIGHT; y++) {
					for (int z = 0; z < SceneData.SIZE; z++) {
						for (int x = 0; x < SceneData.SIZE; x++) {
							int wx = x0 + x, wy = y0 + y, wz = z0 + z;
							int s = ((wy >> 4) - (y0 >> 4)) * sectionsWide * sectionsWide + ((wz >> 4) - (z0 >> 4)) * sectionsWide + (wx >> 4) - (x0 >> 4);
							int i = SceneData.index(x, y, z);
							if (states[s] != null) {
								data.blocks[i] = id(states[s].get(wx & 15, wy & 15, wz & 15));
							}
							int block = blockLight[s] == null ? 0 : blockLight[s].get(wx & 15, wy & 15, wz & 15);
							int sky = skyLight[s] == null ? skyFill[s] : skyLight[s].get(wx & 15, wy & 15, wz & 15);
							data.light[i] = (byte) (block << 4 | sky);
						}
					}
				}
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
	*///?}
}
