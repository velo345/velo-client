package net.veloclient.legacy.map;

import net.minecraft.block.Block;
import net.minecraft.block.material.MapColor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WorldChunkSection;
import net.ornithemc.osl.lifecycle.api.client.MinecraftClientEvents;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.VeloPaths;
import net.veloclient.legacy.waypoint.Waypoints;

import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Reads explored chunks into the map. The client thread only picks chunks; reading their blocks, shading and the disk
 * work happen on one low-priority map thread, which alone touches {@link MapData}. It reads the chunks' block arrays
 * while the game may change them - at worst a column is a tick old and is read again on the next round.
 */
final class MapEngine {

	private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
			new LinkedBlockingQueue<>(), r -> {
				Thread t = new Thread(r, "Velo map");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY + 1);
				return t;
			});
	private static final int PER_TICK = 4;
	/** Map colour per block state (id << 4 | meta), -1 = not looked up yet. Map thread only. */
	private static final int[] COLORS = new int[1 << 16];
	private static final String[] BIOME_NAMES = new String[256];
	static {
		Arrays.fill(COLORS, -1);
	}

	private static MapData data;
	private static String world;
	private static String dimension;
	private static String layer = "surface";
	private static int surfaceStep;
	private static int caveStep;
	private static int ticks;
	private static boolean installed;

	private MapEngine() {
	}

	static void install() {
		if (installed) {
			return;
		}
		installed = true;
		MinecraftClientEvents.TICK_END.register(MapEngine::tick);
		MinecraftClientEvents.STOP.register(mc -> {
			save();
			WORKER.shutdown();
			try {
				WORKER.awaitTermination(3, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
	}

	static void run(Runnable job) {
		if (!WORKER.isShutdown()) {
			WORKER.execute(() -> {
				try {
					job.run();
				} catch (RuntimeException e) {
					VeloLegacy.LOGGER.warn("Velo: a map job failed", e);
				}
			});
		}
	}

	private static void save() {
		MapData d = data;
		if (d != null) {
			run(d::save);
		}
	}

	/** The map of where we are (null outside a world). */
	static MapData data() {
		String w = Waypoints.worldKey();
		String dim = Waypoints.dimension();
		if (w == null) {
			if (data != null) {
				save();
				data = null;
				world = null;
			}
			return null;
		}
		if (data == null || !w.equals(world) || !dim.equals(dimension)) {
			save();
			world = w;
			dimension = dim;
			layer = "surface";
			data = new MapData(VeloPaths.root().resolve("worldmap"), w, dim);
		}
		return data;
	}

	/** The layer around the player: the surface, or the cave level he is in. */
	static String layer() {
		return layer;
	}

	private static void tick(Minecraft mc) {
		MapData d = data();
		if (d == null || mc.player == null || !WorldMapModule.recording()) {
			return;
		}
		ticks++;
		if (ticks % 600 == 0) {
			save();
		}
		boolean nether = mc.world.dimension.getId() == -1;
		int px = (int) Math.floor(mc.player.x), py = (int) Math.floor(mc.player.y), pz = (int) Math.floor(mc.player.z);
		if (ticks % 10 == 0 || layer.equals("surface")) {
			boolean under = false;
			if (WorldMapModule.recordsCaves()) {
				WorldChunk here = mc.world.getChunkAt(px >> 4, pz >> 4);
				under = nether || !here.isEmpty() && py < here.getHeight(px & 15, pz & 15) - 6;
			}
			layer = under ? "cave" + Math.floorDiv(py, 16) : "surface";
		}
		if (WORKER.getQueue().size() > 32) {
			return;   // still busy
		}
		int radius = Math.max(2, Math.min(12, mc.options.viewDistance));
		if (!layer.startsWith("cave") || !nether) {
			int side = radius * 2 + 1;
			for (int i = 0; i < PER_TICK; i++) {
				int at = surfaceStep++ % (side * side);
				scan(mc, d, "surface", (px >> 4) + at % side - radius, (pz >> 4) + at / side - radius, nether, 100, 0);
			}
		}
		if (layer.startsWith("cave")) {
			int band = Math.floorDiv(py, 16);
			for (int i = 0; i < PER_TICK; i++) {
				int at = caveStep++ % 81;
				scan(mc, d, layer, (px >> 4) + at % 9 - 4, (pz >> 4) + at / 9 - 4, true, Math.min(255, band * 16 + 18),
						Math.max(0, band * 16 - 24));
			}
		}
	}

	private static void scan(Minecraft mc, MapData d, String into, int cx, int cz, boolean roofed, int from, int floor) {
		WorldChunk chunk = mc.world.getChunkAt(cx, cz);
		if (chunk != null && !chunk.isEmpty()) {
			run(() -> read(d, into, chunk, roofed, from, floor));
		}
	}

	private static int color(int state) {
		int c = COLORS[state];
		if (c < 0) {
			c = 0;
			try {
				Block block = Block.byId(state >> 4);
				if (block != null) {
					MapColor map = block.getMapColor(block.getStateFromMetadata(state & 15));
					c = map == null ? 0 : map.color;
				}
			} catch (RuntimeException ignored) {
				// a meta the block doesn't know: drawn as nothing
			}
			COLORS[state] = c;
		}
		return c;
	}

	private static boolean isWater(int state) {
		int id = state >> 4;
		return id == 8 || id == 9;
	}

	/**
	 * One chunk into the map. {@code roofed} (nether, caves): from {@code from} down, the first floor under air;
	 * otherwise the topmost block.
	 */
	private static void read(MapData d, String into, WorldChunk chunk, boolean roofed, int from, int floor) {
		WorldChunkSection[] sections = chunk.getSections();
		char[][] states = new char[16][];
		int top = -1;
		for (int i = 0; i < 16; i++) {
			WorldChunkSection s = sections[i];
			if (s != null) {
				states[i] = s.getBlockStates();
				top = i * 16 + 15;
			}
		}
		if (top < 0) {
			return;
		}
		byte[] biomes = chunk.getBiomes();
		MapData.Region region = d.region(into, chunk.chunkX >> 4, chunk.chunkZ >> 4, true);
		int baseX = (chunk.chunkX & 15) * 16, baseZ = (chunk.chunkZ & 15) * 16;
		boolean changed = false;
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				int column = z << 4 | x;
				int y = roofed ? from : top;
				if (roofed) {
					while (y >= floor && state(states, column, y) >> 4 != 0) {
						y--;
					}
				}
				int rgb = 0;
				int found = 0;
				for (; y >= floor; y--) {
					found = state(states, column, y);
					if (found != 0 && (rgb = color(found)) != 0) {
						break;
					}
				}
				if (rgb == 0) {
					continue;
				}
				if (isWater(found)) {
					int depth = 1;
					while (depth < 10 && y - depth >= 0 && isWater(state(states, column, y - depth))) {
						depth++;
					}
					rgb = MapShading.scale(rgb, 1f - depth * 0.045f);
				}
				int i = (baseZ + z) * MapData.SIZE + baseX + x;
				int argb = 0xFF000000 | rgb;
				int biome = biomes[column] & 0xFF;
				short index = region.biome[i];
				if (biome != 255) {
					String name = BIOME_NAMES[biome];
					if (name == null) {
						name = BIOME_NAMES[biome] = MapShading.biomeName(biome);
					}
					index = d.biomeIndex(name);
				}
				if (region.rgb[i] != argb || region.height[i] != y || region.biome[i] != index) {
					region.rgb[i] = argb;
					region.height[i] = (short) y;
					region.biome[i] = index;
					changed = true;
				}
			}
		}
		if (changed) {
			region.dirty = true;
			region.version++;
		}
	}

	private static int state(char[][] states, int column, int y) {
		char[] s = states[y >> 4];
		return s == null ? 0 : s[(y & 15) << 8 | column];
	}
}
