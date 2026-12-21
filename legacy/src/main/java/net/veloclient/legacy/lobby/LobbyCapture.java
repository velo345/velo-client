package net.veloclient.legacy.lobby;

import net.minecraft.block.Block;
import net.minecraft.block.material.MapColor;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Remembers the prettiest recent spot of the world you play in, for the title screen. Every few seconds it rates the
 * land around you from a coarse sample; a clearly better spot than the stored one is copied over a few ticks and then
 * written by a background thread. Overworld only, in daylight, outdoors.
 */
public final class LobbyCapture {

	private static final int WARM_UP = 20 * 20;
	private static final int CHECK_EVERY = 20 * 8;
	private static final int ROWS_PER_TICK = 20;
	private static final int HALF = LobbyScene.SIZE / 2;
	private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Velo lobby scene");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private static ClientWorld world;
	private static int ticks;
	private static boolean broken;
	private static int bestScore = -1;
	private static boolean bestKnown;
	private static double lastX = Double.NaN, lastZ;
	private static Job job;

	private LobbyCapture() {
	}

	private static final class Job {
		final ClientWorld world;
		final LobbyScene scene = new LobbyScene();
		final int ox, oz;
		int row;

		Job(ClientWorld world, int ox, int oz) {
			this.world = world;
			this.ox = ox;
			this.oz = oz;
		}
	}

	public static void tick(Minecraft mc) {
		if (broken) {
			return;
		}
		try {
			if (mc.world == null || mc.player == null) {
				world = null;
				job = null;
				ticks = 0;
				return;
			}
			if (mc.world != world) {
				world = mc.world;
				job = null;
				ticks = 0;
				lastX = Double.NaN;
			}
			if (!bestKnown) {
				LobbyScene stored = LobbyScene.read(LobbyScene.file());
				bestScore = stored == null ? -1 : stored.score;
				bestKnown = true;
			}
			if (job != null) {
				step(mc);
				return;
			}
			ticks++;
			if (ticks < WARM_UP || ticks % CHECK_EVERY != 0 || mc.world.dimension.getId() != 0) {
				return;
			}
			consider(mc);
		} catch (Throwable t) {
			// never take the game down for a menu background
			broken = true;
			job = null;
		}
	}

	private static void consider(Minecraft mc) {
		double px = mc.player.x, pz = mc.player.z;
		if (!Double.isNaN(lastX) && Math.abs(px - lastX) < 24 && Math.abs(pz - lastZ) < 24) {
			return;
		}
		lastX = px;
		lastZ = pz;
		ClientWorld w = mc.world;
		int cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
		long time = w.getTimeOfDay() % 24000L;
		if (time > 12000L && time < 23000L) {
			return;
		}
		int[] out = new int[3];
		if (!column(w, cx, cz, out) || mc.player.y < out[0] - 3) {
			return;
		}
		int score = rate(w, cx, cz);
		if (score < 18 || score <= bestScore * 1.15) {
			return;
		}
		Job j = new Job(w, cx - HALF, cz - HALF);
		j.scene.score = score;
		j.scene.savedAt = System.currentTimeMillis();
		j.scene.y = (float) mc.player.y + mc.player.getEyeHeight() + 3f;
		j.scene.x = (float) (px - j.ox);
		j.scene.z = (float) (pz - j.oz);
		j.scene.yaw = bestDirection(w, cx, cz, (float) mc.player.y);
		job = j;
	}

	private static void step(Minecraft mc) {
		Job j = job;
		if (mc.world != j.world) {
			job = null;
			return;
		}
		int[] out = new int[3];
		LobbyScene s = j.scene;
		int size = LobbyScene.SIZE;
		for (int n = 0; n < ROWS_PER_TICK && j.row < size; n++, j.row++) {
			for (int x = 0; x < size; x++) {
				int i = j.row * size + x;
				if (column(j.world, j.ox + x, j.oz + j.row, out)) {
					s.top[i] = (short) out[0];
					s.water[i] = (short) out[1];
					s.rgb[i] = out[2];
				} else {
					// not loaded: a flat dull plain at the camera's feet level
					s.top[i] = (short) Math.max(1, (int) s.y - 6);
					s.water[i] = LobbyScene.NO_WATER;
					s.rgb[i] = 0x6B7F52;
				}
			}
		}
		if (j.row >= size) {
			job = null;
			bestScore = s.score;
			WRITER.execute(() -> {
				try {
					s.write(LobbyScene.file());
				} catch (Exception ignored) {
				}
			});
		}
	}

	/** Relief, water and colour variety over a coarse grid around the spot; 0 when too little of it is loaded. */
	private static int rate(ClientWorld w, int cx, int cz) {
		int[] out = new int[3];
		int loaded = 0, total = 0, waterCols = 0;
		double sum = 0;
		int[] heights = new int[32 * 32];
		java.util.BitSet colors = new java.util.BitSet();
		for (int dz = -HALF; dz < HALF; dz += 5) {
			for (int dx = -HALF; dx < HALF; dx += 5) {
				total++;
				if (!column(w, cx + dx, cz + dz, out)) {
					continue;
				}
				heights[loaded % heights.length] = out[0];
				loaded++;
				sum += out[0];
				if (out[1] != LobbyScene.NO_WATER) {
					waterCols++;
				}
				colors.set(((out[2] >> 21 & 7) << 6) | ((out[2] >> 13 & 7) << 3) | (out[2] >> 5 & 7));
			}
		}
		if (loaded < total * 0.9) {
			return 0;
		}
		double mean = sum / loaded, relief = 0;
		for (int i = 0; i < Math.min(loaded, heights.length); i++) {
			relief += Math.abs(heights[i] - mean);
		}
		relief /= Math.min(loaded, heights.length);
		double waterShare = waterCols / (double) loaded;
		double variety = Math.min(colors.cardinality(), 14);
		return (int) (Math.min(relief, 12) * 3 + Math.min(waterShare, 0.3) * 60 + variety * 2);
	}

	/** One of eight directions: the one with the most to look at (hills and water) and no wall right in front. */
	private static float bestDirection(ClientWorld w, int cx, int cz, float eyeY) {
		int[] out = new int[3];
		float best = 0;
		double bestScore = -1;
		for (int d = 0; d < 8; d++) {
			float yaw = d * 45f;
			double score = 0;
			for (int da = -1; da <= 1; da++) {
				double a = Math.toRadians(yaw + da * 25);
				for (int dist = 12; dist <= 64; dist += 12) {
					int x = cx + (int) Math.round(-Math.sin(a) * dist), z = cz + (int) Math.round(Math.cos(a) * dist);
					if (!column(w, x, z, out)) {
						continue;
					}
					double rise = out[0] - eyeY;
					if (dist <= 24 && rise > 12) {
						score -= 20;
					}
					score += Math.min(Math.abs(rise), 14) * 0.5 + (out[1] != LobbyScene.NO_WATER ? 2 : 0);
				}
			}
			if (score > bestScore) {
				bestScore = score;
				best = yaw;
			}
		}
		return best;
	}

	/**
	 * The column at a block position: out[0] = height of the top face of the ground, out[1] = water level or NO_WATER,
	 * out[2] = colour. False when its chunk is not loaded.
	 */
	static boolean column(ClientWorld w, int x, int z, int[] out) {
		WorldChunk chunk = w.getChunk(new BlockPos(x, 64, z));
		if (chunk == null || chunk.isEmpty()) {
			return false;
		}
		int y = chunk.getHeight(x & 15, z & 15);
		int waterTop = LobbyScene.NO_WATER;
		BlockState state = null;
		MapColor color = null;
		for (int steps = 0; y > 0 && steps < 48; y--, steps++) {
			state = chunk.getBlockState(new BlockPos(x, y, z));
			Block block = state.getBlock();
			Material material = block.getMaterial();
			if (material == Material.AIR) {
				continue;
			}
			if (material == Material.WATER) {
				if (waterTop == LobbyScene.NO_WATER) {
					waterTop = y + 1;
				}
				continue;
			}
			MapColor mc = block.getMapColor(state);
			if (mc == null || mc == MapColor.AIR) {
				continue;
			}
			color = mc;
			break;
		}
		if (color == null) {
			out[0] = Math.max(y, 1);
			out[1] = waterTop;
			out[2] = waterTop != LobbyScene.NO_WATER ? 0x3F76E4 : 0x707070;
			return true;
		}
		int rgb = color.color;
		BlockPos pos = new BlockPos(x, y, z);
		if (color == MapColor.GRASS) {
			rgb = w.getBiome(pos).getGrassColor(pos);
		} else if (color == MapColor.FOLIAGE) {
			rgb = w.getBiome(pos).getFoliageColor(pos);
		}
		out[0] = y + 1;
		out[1] = waterTop;
		out[2] = rgb & 0xFFFFFF;
		return true;
	}
}
