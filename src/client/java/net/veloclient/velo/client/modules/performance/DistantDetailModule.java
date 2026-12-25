package net.veloclient.velo.client.modules.performance;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Distant Detail: everything past a distance is drawn in low quality.
 * <ul>
 * <li>Terrain (chunk meshes, Sodium and vanilla): sections further than the start distance are built without small
 * see-through blocks (plants, flowers, torches, rails, redstone dust), with opaque fast leaves (inner leaf faces culled),
 * flat liquids and flat shading (no smooth lighting / ambient occlusion). Between the start and start + fade only the
 * smallest plants go. Each section remembers how it was built; sections that cross a line (with half a chunk of
 * hysteresis) are rebuilt in the background. Hooks: DistantDetailBlockStateMixin, DistantDetailSodiumTaskMixin,
 * DistantDetailSectionMixin, DistantDetailLeavesMixin, DistantDetailSodiumFluidMixin, NoLightSodiumMixin, NoLightBlockMixin.</li>
 * <li>Far Block Resolution: sections past Coarse Blocks From are built from 2x2x2, 4x4x4 or 8x8x8 blocks - every block copies the
 * block at the corner of its cell (DistantDetailCoarseMixin / DistantDetailCoarseSodiumMixin), so the faces inside a cell vanish.</li>
 * <li>Entities: item frames, armor stands, dropped items, mobs (players only when asked) past their distance are not
 * drawn (DistantDetailEntityMixin); far mobs tick at half or a third of the rate (DistantDetailTickMixin).</li>
 * <li>Block entities past their distance are hidden, or drawn simple: signs without writing, banners without
 * patterns (DistantDetailBlockEntityMixin, DistantDetailSignMixin, DistantDetailBannerMixin).</li>
 * <li>No particles past their distance (DistantDetailParticleMixin), fast clouds (DistantDetailCloudsMixin), map art
 * without its markers past its distance (DistantDetailMapMixin).</li>
 * </ul>
 */
public final class DistantDetailModule extends AbstractModule implements Configurable {

	public static final String BALANCED = "Balanced";
	public static final String MAX_FPS = "Max FPS";
	private static final String CUSTOM = "Custom";
	private static final List<String> TICKS = List.of("Full", "Half", "Third");
	private static final List<String> BLOCK_ENTITIES = List.of("Vanilla", "Simple", "Hidden");
	private static final List<String> COARSE = List.of("Off", "2x2", "4x4", "8x8");
	/** Set in a section's BUILT value when it was built as coarse blocks (the low bits are the zone). */
	private static final int COARSE_BIT = 8;

	/** Entity slider value meaning "never cull this kind". */
	private static final int NEVER = 129;
	/** Hysteresis around each terrain line, in blocks. */
	private static final int HYSTERESIS = 8;
	/** Rebuilds asked for per sweep (twice a second) at most - the rest follow in the next sweeps. */
	private static final int REBUILDS_PER_SWEEP = 256;

	public static final int NEAR = 0;
	public static final int BAND = 1;
	public static final int FAR = 2;

	private static volatile boolean on;

	// ---- settings (the preset values are in apply()) ----
	private static int startChunks = 8;
	private static int fadeChunks = 2;
	private static boolean terrain = true;
	private static boolean skipSmall = true;
	private static String coarse = "Off";
	private static int coarseBlocks = 32;
	private static boolean fastLeaves = true;
	private static boolean flatLiquids = true;
	private static boolean flatShading = true;
	private static boolean entities = true;
	private static int frameBlocks = 48;
	private static int standBlocks = 48;
	private static int itemBlocks = 32;
	private static int mobBlocks = 64;
	private static int playerBlocks = NEVER;
	private static String ticks = "Full";
	private static int tickBlocks = 48;
	private static String blockEntities = "Simple";
	private static int blockEntityBlocks = 32;
	private static boolean particles = true;
	private static int particleBlocks = 24;
	private static boolean simpleClouds = true;
	private static boolean simpleMaps = true;
	private static int mapBlocks = 24;

	// ---- values the hooks read (written on the render thread, read anywhere) ----
	private static volatile boolean terrainOn;
	private static volatile boolean skipSmallOn;
	/** Edge length of the coarse blocks far sections are built from (0 = full detail) and where they start. */
	private static volatile int coarseStep;
	private static volatile int coarseFrom;
	private static volatile boolean fastLeavesOn;
	private static volatile boolean flatLiquidsOn;
	private static volatile boolean flatShadingOn;
	private static volatile int bandFrom;
	private static volatile int farFrom;
	private static volatile boolean entitiesOn;
	private static volatile double frameSq;
	private static volatile double standSq;
	private static volatile double itemSq;
	private static volatile double mobSq;
	private static volatile double playerSq;
	private static volatile double entityFade;
	private static volatile int tickEvery = 1;
	private static volatile double tickSq;
	private static volatile int blockEntityMode;
	private static volatile double blockEntitySq;
	private static volatile double particleSq = Double.MAX_VALUE;
	private static volatile boolean cloudsOn;
	private static volatile double mapSq = Double.MAX_VALUE;

	/** Where the camera was at the last client tick (chunk builders and particle hooks read it). */
	private static volatile double camX;
	private static volatile double camY;
	private static volatile double camZ;

	/** How each section was last built: packed section position -> zone. Written on chunk-builder threads. */
	private static final ConcurrentHashMap<Long, Byte> BUILT = new ConcurrentHashMap<>();
	/** The zone of the section the current thread is building (0 outside a build). */
	private static final ThreadLocal<int[]> ZONE = ThreadLocal.withInitial(() -> new int[2]);
	/** The build running on this thread: packed key, zone before (-1: none), zone now (-1: no build). */
	private static final ThreadLocal<long[]> BUILD = ThreadLocal.withInitial(() -> new long[] {0, -1, -1});

	private static int tickCount;
	/** Client ticks so far (the far mob tick rate spreads the mobs over them). */
	private static volatile int clientTicks;
	private static double sweptX = Double.NaN;
	private static double sweptZ;
	/** Ticks left before a settings change rebuilds the chunks (-1: none pending). */
	private static int rebuildIn = -1;

	public DistantDetailModule() {
		super("distant-detail", "Distant Detail",
				"Everything past a distance is drawn in low quality: far terrain without grass, flowers and torches, with fast leaves, flat water and flat shading; far mobs, item frames and dropped items hidden; far signs without writing; no far particles; fast clouds. Presets Balanced and Max FPS.",
				ModuleCategory.PERFORMANCE, SafetyTag.ALWAYS_SAFE, false);
		// -Dvelo.distantPreset=max: starts on Max FPS (dev checks / A/B bench; the saved settings win)
		apply("max".equals(System.getProperty("velo.distantPreset")) ? MAX_FPS : BALANCED);
		recompute();
		ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
	}

	// ------------------------------------------------------------------ hooks: terrain

	/** Called when a chunk section starts building (any thread): picks its zone, with hysteresis, and remembers it. */
	public static void beginSection(int sx, int sy, int sz) {
		int[] zone = ZONE.get();
		if (!terrainOn) {
			zone[0] = NEAR;
			zone[1] = 0;
			return;
		}
		long key = pack(sx, sy, sz);
		Byte before = BUILT.get(key);
		double d = distance(sx, sz);
		int z = zoneFor(d, before == null ? -1 : before & 3);
		boolean c = coarseFor(d, before != null && (before & COARSE_BIT) != 0);
		zone[0] = z;
		zone[1] = c ? coarseStep : 0;
		byte built = (byte) (z | (c ? COARSE_BIT : 0));
		// noted right away so a sweep during the build does not ask for (and so cancel) it again;
		// endSection(false) takes it back if the build is thrown away
		long[] build = BUILD.get();
		build[0] = key;
		build[1] = before == null ? -1 : before;
		build[2] = built;
		if (before == null || before != built) {
			BUILT.put(key, built);
		}
	}

	/** Called when the section build ends without a mesh (error / not started): nothing changed on screen. */
	public static void endSection() {
		endSection(false);
	}

	/**
	 * Called when the section build ends. {@code built} false (Sodium cancelled the task, it returned no mesh): the
	 * section still shows its old mesh, so its old zone is put back - else the sweep thinks it is done and the old
	 * quality stays until something else rebuilds the section (fast leaves stuck under the player).
	 */
	public static void endSection(boolean built) {
		int[] zone = ZONE.get();
		zone[0] = NEAR;
		zone[1] = 0;
		long[] build = BUILD.get();
		if (build[2] < 0) {
			return;
		}
		if (!built && build[1] != build[2]) {
			Long key = build[0];
			if (build[1] < 0) {
				BUILT.remove(key, (byte) build[2]);
			} else {
				BUILT.replace(key, (byte) build[2], (byte) build[1]);
			}
		}
		build[2] = -1;
	}

	/** True while any far section may be built from coarse blocks (one volatile read, for the hot block-state hooks). */
	public static boolean coarseOn() {
		return coarseStep != 0 && terrainOn;
	}

	/** Edge length of the coarse blocks of the section this thread builds (0 = build it normally). */
	public static int coarseCell() {
		return coarseStep != 0 && terrainOn ? ZONE.get()[1] : 0;
	}

	/** The coordinate of the coarse block (cell) a block coordinate belongs to: the block everything in the cell copies. */
	public static int coarseSnap(int coordinate, int cell) {
		return coordinate & -cell;
	}

	private static boolean coarseFor(double d, boolean before) {
		if (coarseStep == 0) {
			return false;
		}
		return before ? d + HYSTERESIS >= coarseFrom : d - HYSTERESIS >= coarseFrom;
	}

	/** Zone of the section being built on this thread (NEAR outside builds or when off). */
	public static int zone() {
		return terrainOn ? ZONE.get()[0] : NEAR;
	}

	/** Whether this thread builds a far section with the given simplification on (cheap when off). */
	public static boolean farLeaves() {
		return fastLeavesOn && terrainOn && ZONE.get()[0] == FAR;
	}

	public static boolean farFlatLiquids() {
		return flatLiquidsOn && terrainOn && ZONE.get()[0] == FAR;
	}

	public static boolean farFlatShading() {
		return flatShadingOn && terrainOn && ZONE.get()[0] == FAR;
	}

	/** Small-block skipping for a block of the given kind (BlockKind constants) in the current section. */
	public static boolean skip(int kind) {
		if (!skipSmallOn || !terrainOn || kind < SMALL_PLANT) {
			return false;
		}
		int z = ZONE.get()[0];
		return z == FAR || z == BAND && kind == SMALL_PLANT;
	}

	public static boolean terrainOn() {
		return terrainOn;
	}

	/** Block kinds, decided once per block state (DistantDetailBlockStateMixin). */
	public static final int KEEP = 1;
	public static final int LEAVES = 2;
	/** Grass, ferns, dead bushes, seagrass - replaceable plants: already gone in the fade band. */
	public static final int SMALL_PLANT = 3;
	/** Flowers, torches, rails, redstone dust, buttons... (no collision): gone past the start + fade. */
	public static final int DECORATION = 4;

	private static double distance(int sx, int sz) {
		double dx = sx * 16 + 8 - camX;
		double dz = sz * 16 + 8 - camZ;
		return Math.sqrt(dx * dx + dz * dz);
	}

	private static int rawZone(double d) {
		return d >= farFrom ? FAR : d >= bandFrom ? BAND : NEAR;
	}

	/** The zone for distance d, staying in {@code before} until d is HYSTERESIS blocks past a line. */
	static int zoneFor(double d, int before) {
		if (before < 0) {
			return rawZone(d);
		}
		int up = rawZone(d - HYSTERESIS);
		if (up > before) {
			return up;
		}
		int down = rawZone(d + HYSTERESIS);
		return down < before ? down : before;
	}

	private static long pack(int x, int y, int z) {
		return ((long) (x & 0x3FFFFF) << 42) | ((long) (z & 0x3FFFFF) << 20) | (y & 0xFFFFF);
	}

	private static int unpackX(long key) {
		return (int) (key << 0 >> 42);
	}

	private static int unpackZ(long key) {
		return (int) (key << 22 >> 42);
	}

	private static int unpackY(long key) {
		return (int) (key << 44 >> 44);
	}

	// ------------------------------------------------------------------ hooks: entities, block entities, effects

	public static final int FRAME = 0;
	public static final int STAND = 1;
	public static final int ITEM = 2;
	public static final int MOB = 3;
	public static final int PLAYER = 4;

	/** Whether an entity of this kind at this squared distance should not be drawn ({@code id} spreads the fade). */
	public static boolean cullEntity(int kind, double distanceSq, int id) {
		if (!entitiesOn) {
			return false;
		}
		double limit = switch (kind) {
			case FRAME -> frameSq;
			case STAND -> standSq;
			case ITEM -> itemSq;
			case MOB -> mobSq;
			default -> playerSq;
		};
		if (distanceSq <= limit) {
			return false; // also every "Never" kind (limit = MAX_VALUE)
		}
		double fade = entityFade;
		if (fade <= 0) {
			return true;
		}
		// over the fade width the entities thin out one by one instead of all at once at the line
		double at = Math.sqrt(limit) + fade * ((id * 0x9E3779B9 >>> 8) / (double) (1 << 24));
		return distanceSq > at * at;
	}

	public static boolean entitiesOn() {
		return entitiesOn;
	}

	/** Far mobs tick every n-th tick only (1 = every tick). */
	public static boolean skipTick(double distanceSq, int id) {
		int every = tickEvery;
		return every > 1 && distanceSq > tickSq && Math.floorMod(clientTicks + id, every) != 0;
	}

	public static boolean ticksOn() {
		return on && tickEvery > 1;
	}

	/** 0 = vanilla, 1 = simple, 2 = hidden for block entities past the distance. */
	public static int blockEntityMode(double distanceSq) {
		int mode = blockEntityMode;
		return mode != 0 && distanceSq > blockEntitySq ? mode : 0;
	}

	public static boolean blockEntitiesOn() {
		return blockEntityMode != 0;
	}

	/** Squared distance from the camera (as of the last tick) to a block centre. */
	public static double cameraDistanceSq(double x, double y, double z) {
		double dx = x - camX;
		double dy = y - camY;
		double dz = z - camZ;
		return dx * dx + dy * dy + dz * dz;
	}

	public static boolean dropParticle(double x, double y, double z) {
		double limit = particleSq;
		return limit != Double.MAX_VALUE && cameraDistanceSq(x, y, z) > limit;
	}

	public static boolean particlesOn() {
		return particleSq != Double.MAX_VALUE;
	}

	public static boolean simpleClouds() {
		return cloudsOn;
	}

	/** Maps and banners this far away are drawn without markers / patterns. */
	public static boolean simpleMapOrBanner(double distanceSq) {
		double limit = mapSq;
		return limit != Double.MAX_VALUE && distanceSq > limit;
	}

	public static boolean mapsOn() {
		return mapSq != Double.MAX_VALUE;
	}

	// ------------------------------------------------------------------ state

	private static void recompute() {
		boolean t = on && terrain;
		terrainOn = t;
		skipSmallOn = skipSmall;
		coarseStep = COARSE.indexOf(coarse) <= 0 ? 0 : 1 << COARSE.indexOf(coarse);
		coarseFrom = coarseBlocks;
		fastLeavesOn = fastLeaves;
		flatLiquidsOn = flatLiquids;
		flatShadingOn = flatShading;
		bandFrom = startChunks * 16;
		farFrom = (startChunks + fadeChunks) * 16;
		entitiesOn = on && entities;
		frameSq = sq(frameBlocks);
		standSq = sq(standBlocks);
		itemSq = sq(itemBlocks);
		mobSq = sq(mobBlocks);
		playerSq = sq(playerBlocks);
		entityFade = fadeChunks > 0 ? 8 : 0;
		tickEvery = on ? TICKS.indexOf(ticks) + 1 : 1;
		tickSq = (double) tickBlocks * tickBlocks;
		blockEntityMode = on ? Math.max(0, BLOCK_ENTITIES.indexOf(blockEntities)) : 0;
		blockEntitySq = (double) blockEntityBlocks * blockEntityBlocks;
		particleSq = on && particles ? (double) particleBlocks * particleBlocks : Double.MAX_VALUE;
		cloudsOn = on && simpleClouds;
		mapSq = on && simpleMaps ? (double) mapBlocks * mapBlocks : Double.MAX_VALUE;
	}

	private static double sq(int blocks) {
		return blocks >= NEVER ? Double.MAX_VALUE : (double) blocks * blocks;
	}

	/** Terrain settings changed: rebuild all chunks once the clicking stops. */
	private static void terrainChanged() {
		recompute();
		if (on) {
			rebuildIn = 10;
		}
	}

	private static void tick() {
		clientTicks++;
		//? if <26.1 {
		net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		net.minecraft.entity.Entity camera = client.getCameraEntity();
		//?} else {
		/*net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
		net.minecraft.world.entity.Entity camera = client.getCameraEntity();
		*///?}
		if (camera != null) {
			camX = camera.getX();
			camY = camera.getEyeY();
			camZ = camera.getZ();
		}
		if (rebuildIn >= 0 && rebuildIn-- == 0) {
			BUILT.clear();
			PerformanceBoostModule.reloadRendering();
			sweptX = Double.NaN;
			return;
		}
		if (!terrainOn || camera == null || ++tickCount % 10 != 0) {
			return;
		}
		if (!Double.isNaN(sweptX)) {
			double mx = camX - sweptX;
			double mz = camZ - sweptZ;
			// moved less than 4 blocks since the last clean sweep: no section crossed a line by more than that.
			// Sections asked for last time but not rebuilt yet are asked again every 2 s: Sodium drops the ask for a
			// section whose first build is still running, and it would keep the wrong quality while you stand still.
			if (mx * mx + mz * mz < 16 && (!unsettled || tickCount % 40 != 0)) {
				return;
			}
		}
		sweep(viewDistanceChunks(client));
	}

	/** Sections asked to rebuild in the last sweep (their zone did not match): the next sweeps check them again. */
	private static boolean unsettled;

	/** Rebuilds the sections whose zone changed since they were built; forgets sections far outside the view. */
	private static void sweep(int viewChunks) {
		double keep = (viewChunks + 4) * 16.0;
		int asked = 0;
		boolean done = true;
		for (var it = BUILT.entrySet().iterator(); it.hasNext(); ) {
			var entry = it.next();
			long key = entry.getKey();
			int sx = unpackX(key);
			int sz = unpackZ(key);
			double d = distance(sx, sz);
			if (d > keep) {
				it.remove();
				continue;
			}
			int before = entry.getValue();
			if (zoneFor(d, before & 3) != (before & 3) || coarseFor(d, (before & COARSE_BIT) != 0) != ((before & COARSE_BIT) != 0)) {
				if (asked >= REBUILDS_PER_SWEEP) {
					done = false;
					continue;
				}
				asked++;
				markDirty(sx, unpackY(key), sz);
			}
		}
		if (done) {
			sweptX = camX;
			sweptZ = camZ;
		}
		unsettled = asked > 0;
	}

	//? if <26.1 {
	private static int viewDistanceChunks(net.minecraft.client.MinecraftClient client) {
		return client.options.getClampedViewDistance();
	}

	private static void markDirty(int x, int y, int z) {
		net.minecraft.client.render.WorldRenderer renderer = net.minecraft.client.MinecraftClient.getInstance().worldRenderer;
		if (renderer == null) {
			return;
		}
		//? if >=1.21.4 {
		renderer.scheduleChunkRender(x, y, z);
		//?} else {
		/*renderer.scheduleBlockRender(x, y, z);
		*///?}
	}
	//?} else if <26.2 {
	/*private static int viewDistanceChunks(net.minecraft.client.Minecraft client) {
		return client.options.getEffectiveRenderDistance();
	}

	private static void markDirty(int x, int y, int z) {
		var renderer = net.minecraft.client.Minecraft.getInstance().levelRenderer;
		if (renderer != null) {
			renderer.setSectionDirty(x, y, z);
		}
	}
	*///?} else {
	/*private static int viewDistanceChunks(net.minecraft.client.Minecraft client) {
		return client.options.getEffectiveRenderDistance();
	}

	private static void markDirty(int x, int y, int z) {
		var extractor = net.minecraft.client.Minecraft.getInstance().levelExtractor;
		if (extractor != null) {
			extractor.setSectionDirty(x, y, z);
		}
	}
	*///?}

	@Override
	public void onEnable() {
		on = true;
		recompute();
		if (terrain) {
			rebuildIn = 0;
		}
	}

	@Override
	public void onDisable() {
		on = false;
		recompute();
		if (terrain) {
			rebuildIn = 0;
		}
	}

	// ------------------------------------------------------------------ settings

	private static void apply(String preset) {
		boolean max = MAX_FPS.equals(preset);
		if (!max && !BALANCED.equals(preset)) {
			return; // "Custom": nothing to apply
		}
		startChunks = max ? 4 : 8;
		fadeChunks = max ? 1 : 2;
		terrain = true;
		skipSmall = true;
		fastLeaves = true;
		flatLiquids = true;
		flatShading = true;
		entities = true;
		frameBlocks = max ? 24 : 48;
		standBlocks = max ? 24 : 48;
		itemBlocks = max ? 16 : 32;
		mobBlocks = max ? 40 : 64;
		playerBlocks = NEVER;
		ticks = max ? "Half" : "Full";
		tickBlocks = max ? 32 : 48;
		blockEntities = max ? "Hidden" : "Simple";
		blockEntityBlocks = max ? 24 : 32;
		particles = true;
		particleBlocks = max ? 16 : 24;
		simpleClouds = true;
		simpleMaps = true;
		mapBlocks = max ? 16 : 24;
		terrainChanged();
	}

	private static String preset() {
		for (String p : List.of(BALANCED, MAX_FPS)) {
			boolean max = MAX_FPS.equals(p);
			if (startChunks == (max ? 4 : 8) && fadeChunks == (max ? 1 : 2) && terrain && skipSmall && fastLeaves && flatLiquids
					&& flatShading && entities && frameBlocks == (max ? 24 : 48) && standBlocks == (max ? 24 : 48)
					&& itemBlocks == (max ? 16 : 32) && mobBlocks == (max ? 40 : 64) && playerBlocks == NEVER
					&& ticks.equals(max ? "Half" : "Full") && tickBlocks == (max ? 32 : 48)
					&& blockEntities.equals(max ? "Hidden" : "Simple") && blockEntityBlocks == (max ? 24 : 32) && particles
					&& particleBlocks == (max ? 16 : 24) && simpleClouds && simpleMaps && mapBlocks == (max ? 16 : 24)) {
				return p;
			}
		}
		return CUSTOM;
	}

	@Override
	public boolean persistField(String label) {
		// derived from the other settings (restoring it would overwrite tweaks made after picking it)
		return !"Preset".equals(label);
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ChoiceField("Preset", List.of(BALANCED, MAX_FPS), DistantDetailModule::preset, DistantDetailModule::apply),
				new ConfigField.HeaderField("Terrain"),
				new ConfigField.SliderField("Start Distance", 2, 32, () -> startChunks, v -> { startChunks = (int) Math.round(v); terrainChanged(); },
						v -> Math.round(v) + " chunks"),
				new ConfigField.SliderField("Fade Band", 0, 8, () -> fadeChunks, v -> { fadeChunks = (int) Math.round(v); terrainChanged(); },
						v -> Math.round(v) == 0 ? "None" : Math.round(v) + (Math.round(v) == 1 ? " chunk" : " chunks")),
				new ConfigField.ToggleField("Simplified Terrain", () -> terrain, v -> { terrain = v; terrainChanged(); }),
				new ConfigField.ToggleField("Skip Plants, Torches & Rails", () -> skipSmall, v -> { skipSmall = v; terrainChanged(); }),
				new ConfigField.ChoiceField("Far Block Resolution", COARSE, () -> coarse,
						v -> { coarse = COARSE.contains(v) ? v : "Off"; terrainChanged(); }),
				new ConfigField.SliderField("Coarse Blocks From", 16, 128, () -> coarseBlocks, v -> { coarseBlocks = (int) Math.round(v); terrainChanged(); },
						v -> Math.round(v) + " blocks"),
				new ConfigField.ToggleField("Fast Leaves", () -> fastLeaves, v -> { fastLeaves = v; terrainChanged(); }),
				new ConfigField.ToggleField("Flat Liquids", () -> flatLiquids, v -> { flatLiquids = v; terrainChanged(); }),
				new ConfigField.ToggleField("Flat Shading", () -> flatShading, v -> { flatShading = v; terrainChanged(); }),
				new ConfigField.HeaderField("Entities"),
				new ConfigField.ToggleField("Entity Culling", () -> entities, v -> { entities = v; recompute(); }),
				entitySlider("Item Frames & Paintings", () -> frameBlocks, v -> frameBlocks = v),
				entitySlider("Armor Stands", () -> standBlocks, v -> standBlocks = v),
				entitySlider("Dropped Items & XP", () -> itemBlocks, v -> itemBlocks = v),
				entitySlider("Mobs", () -> mobBlocks, v -> mobBlocks = v),
				entitySlider("Players", () -> playerBlocks, v -> playerBlocks = v),
				new ConfigField.ChoiceField("Far Mob Tick Rate", TICKS, () -> ticks, v -> { ticks = TICKS.contains(v) ? v : "Full"; recompute(); }),
				new ConfigField.SliderField("Far Ticks From", 16, 128, () -> tickBlocks, v -> { tickBlocks = (int) Math.round(v); recompute(); },
						v -> Math.round(v) + " blocks"),
				new ConfigField.HeaderField("Block Entities"),
				new ConfigField.ChoiceField("Far Block Entities", BLOCK_ENTITIES, () -> blockEntities,
						v -> { blockEntities = BLOCK_ENTITIES.contains(v) ? v : "Vanilla"; recompute(); }),
				new ConfigField.SliderField("Block Entity Distance", 8, 128, () -> blockEntityBlocks,
						v -> { blockEntityBlocks = (int) Math.round(v); recompute(); }, v -> Math.round(v) + " blocks"),
				new ConfigField.HeaderField("Effects"),
				new ConfigField.ToggleField("No Far Particles", () -> particles, v -> { particles = v; recompute(); }),
				new ConfigField.SliderField("Particle Distance", 8, 64, () -> particleBlocks, v -> { particleBlocks = (int) Math.round(v); recompute(); },
						v -> Math.round(v) + " blocks"),
				new ConfigField.ToggleField("Fast Clouds", () -> simpleClouds, v -> { simpleClouds = v; recompute(); }),
				new ConfigField.ToggleField("Simple Maps & Banners", () -> simpleMaps, v -> { simpleMaps = v; recompute(); }),
				new ConfigField.SliderField("Maps & Banners Distance", 8, 64, () -> mapBlocks, v -> { mapBlocks = (int) Math.round(v); recompute(); },
						v -> Math.round(v) + " blocks"));
	}

	private static ConfigField entitySlider(String label, java.util.function.IntSupplier get, java.util.function.IntConsumer set) {
		return new ConfigField.SliderField(label, 8, NEVER, get::getAsInt, v -> {
			set.accept((int) Math.round(v));
			recompute();
		}, v -> (int) Math.round(v) >= NEVER ? "Never" : Math.round(v) + " blocks");
	}
}
