package net.veloclient.velo.client.modules.performance;

//? if >=1.21.11 {
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import org.joml.Matrix4f;
//?}

/**
 * Velo Turbo - hidden sections (Sodium; 1.21.11 and newer): terrain sections that are completely behind nearer terrain are left out
 * of the draw lists. Right after the opaque terrain the depth buffer is reduced to small tiles and read back without
 * waiting; a worker asks {@link OcclusionPicture} about every drawn section. The answers are about a viewpoint, so they
 * are dropped as soon as the eye has moved {@link OcclusionPicture#DRIFT} blocks, when terrain near the player is
 * rebuilt, or after a tenth of a second. Turning the camera cannot make a hidden section visible.
 *
 * <p>The depth picture needs a moment without an open render pass. 26.2 has one right after Sodium's draw; 1.21.11 and 26.1 after
 * vanilla's call around it; on 26.3 terrain and entities share one pass, so on picture frames the terrain is drawn in a
 * pass of its own just before it (TurboTerrainOcclusionPassMixin).
 *
 * <p>Off with -Dvelo.noOcclusion or -Dvelo.turboOff, with shaders, with Distant Horizons, once something draws the
 * terrain from another camera than the player's, and after any error. Dev: -Dvelo.occlusionStats, -Dvelo.occlusionAudit.
 */
public final class TerrainOcclusion {

	public static final boolean ON = !Boolean.getBoolean("velo.noOcclusion") && !Boolean.getBoolean("velo.turboOff");
	/** Flipped by the in-run A/B (-Dvelo.renderProfileAB=occlusion). */
	public static volatile boolean abOff;

	private TerrainOcclusion() {
	}

	//? if >=1.21.11 {
	private static final boolean STATS = Boolean.getBoolean("velo.occlusionStats");
	// dev: count sections that were left out although the next picture shows they could have been seen
	private static final boolean AUDIT = STATS && Boolean.getBoolean("velo.occlusionAudit");
	// one picture at a time, at most 125 a second: at creative sprint flight the eye moves about 0.3 blocks until its answers arrive
	private static final long INTERVAL_NANOS = 8_000_000L;
	private static final long MAX_AGE_NANOS = 100_000_000L;
	private static final double REBUILD_RANGE = 48;
	// block models may stick out of their section
	private static final float GROW = 1f;
	private static final boolean BLOCKED = FabricLoader.getInstance().isModLoaded("distanthorizons")
			|| FabricLoader.getInstance().isModLoaded("vulkanmod") || FabricLoader.getInstance().isModLoaded("nvidium");

	private static final class Job {
		final ArrayList<RenderRegion> regions = new ArrayList<>();
		long[] present = new long[1024];
		long[] hidden = new long[1024];
		long[] left = new long[1024];
		int wrong;
		int strictlyWrong;
		int leftOut;
		final float[] matrix = new float[16];
		double x;
		double y;
		double z;
		long taken;
		int stamp;
		Object level;
		Object owner;
		int tilesX;
		int tilesY;
		int width;
		int height;
		int sections;
		int hiddenSections;
		long testNanos;
		AutoCloseable view;
		ByteBuffer data;
		volatile boolean done;
		volatile boolean failed;
	}

	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Velo occlusion");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});
	private static final OcclusionPicture PICTURE = new OcclusionPicture();

	private static Job spare = new Job();
	private static Job running;
	private static Job latest;
	private static Job applied;
	private static ArrayList<RenderRegion> marked = new ArrayList<>();
	private static ArrayList<RenderRegion> marking = new ArrayList<>();
	private static int epoch;
	private static int stamp;
	private static double eyeX;
	private static double eyeY;
	private static double eyeZ;
	private static long lastCapture;
	private static boolean broken;
	// Sodium's section manager the regions belong to: a new one (world, render distance, reload) starts over
	private static Object owner;
	private static boolean announced;
	// which of the Sodium hooks have been reached: another build may lack the methods they go into
	private static boolean filterSeen;
	private static boolean regionSeen;
	private static boolean rebuildSeen;
	private static int draws;
	private static int rebuilds;

	// the opaque terrain just drawn, waiting for a moment without an open render pass
	private static RenderSectionManager drawnBy;
	private static ChunkRenderMatrices drawnWith;
	private static double drawnX;
	private static double drawnY;
	private static double drawnZ;

	private static long statsAt;
	private static int frames;
	private static int culledFrames;
	private static int pictures;
	private static int refilled;
	private static long sectionSum;
	private static long hiddenSum;
	private static long testSum;
	private static long wrongSum;
	private static long strictSum;
	private static long leftSum;
	private static boolean orientationLogged;

	// leaving sections out with only some of the hooks in place could leave visible ones out
	private static void missingHooks() {
		broken = true;
		VeloClient.LOGGER.info("Velo Turbo: hidden section culling is off, this Sodium build does not take its hooks");
	}

	private static boolean usable() {
		return !broken && !abOff && !BLOCKED && PerformanceBoostModule.turbo && !VeloShadersModule.active() && ShaderPackTerrain.hook == null
				&& !irisPack() && OcclusionGpu.supported();
	}

	private static java.lang.reflect.Method irisInUse;
	private static Object irisApi;
	private static boolean irisChecked;

	private static boolean irisPack() {
		if (!irisChecked) {
			irisChecked = true;
			if (FabricLoader.getInstance().isModLoaded("iris")) {
				try {
					Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
					irisApi = api.getMethod("getInstance").invoke(null);
					irisInUse = api.getMethod("isShaderPackInUse");
				} catch (Throwable t) {
					broken = true;
				}
			}
		}
		try {
			return irisInUse != null && (Boolean) irisInUse.invoke(irisApi);
		} catch (Throwable t) {
			broken = true;
			return true;
		}
	}

	// Render thread, before the opaque terrain: take over a finished picture and set which sections stay out.
	public static void beforeOpaque(RenderSectionManager manager, double x, double y, double z) {
		try {
			if (draws < 600 && ++draws == 600 && !(filterSeen && regionSeen && rebuildSeen)) {
				missingHooks();
			}
			if (manager != owner) {
				owner = manager;
				marked.clear();
				latest = null;
				applied = null;
			}
			if (!broken && foreignView(x, y, z)) {
				broken = true;
				VeloClient.LOGGER.info("Velo Turbo: hidden section culling switched off, terrain is drawn from a second camera");
			}
			eyeX = x;
			eyeY = y;
			eyeZ = z;
			collect();
			Job job = latest;
			boolean valid = job != null && usable() && job.level == OcclusionGpu.level() && job.stamp == stamp
					&& System.nanoTime() - job.taken < MAX_AGE_NANOS && squared(job.x - x, job.y - y, job.z - z) <= OcclusionPicture.DRIFT * OcclusionPicture.DRIFT;
			apply(valid ? job : null);
			if (STATS) {
				frames++;
				if (valid) {
					culledFrames++;
				}
				stats();
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	// The depth buffer that is read belongs to the player's view: another camera must never get its answers.
	private static boolean foreignView(double x, double y, double z) {
		return OcclusionGpu.foreignView(x, y, z);
	}

	// Sodium has drawn the opaque terrain; the picture is taken by the next picture() call.
	public static void drawn(RenderSectionManager manager, ChunkRenderMatrices matrices, double x, double y, double z) {
		drawnBy = manager;
		drawnWith = matrices;
		drawnX = x;
		drawnY = y;
		drawnZ = z;
	}

	/** No picture may be taken from terrain drawn before this. */
	public static void forgetDrawn() {
		drawnBy = null;
		drawnWith = null;
	}

	/** Whether this frame is one a picture should be taken in (26.3 then draws the terrain on its own). */
	public static boolean wantsPicture() {
		return running == null && System.nanoTime() - lastCapture >= INTERVAL_NANOS && usable();
	}

	/** Render thread, no render pass open, the depth buffer still holds only the opaque terrain. */
	public static void picture() {
		RenderSectionManager manager = drawnBy;
		if (manager != null) {
			ChunkRenderMatrices matrices = drawnWith;
			forgetDrawn();
			afterOpaque(manager, matrices, drawnX, drawnY, drawnZ);
		}
	}

	// Render thread, after the opaque terrain: the depth buffer holds exactly the occluders.
	private static void afterOpaque(RenderSectionManager manager, ChunkRenderMatrices matrices, double x, double y, double z) {
		try {
			long now = System.nanoTime();
			if (running != null || now - lastCapture < INTERVAL_NANOS || !usable() || manager == null) {
				return;
			}
			int[] size = OcclusionGpu.depthSize();
			if (size == null) {
				return;
			}
			Job job = spare;
			job.regions.clear();
			job.sections = 0;
			var lists = manager.getRenderLists().iterator(false);
			while (lists.hasNext()) {
				ChunkRenderList list = (ChunkRenderList) lists.next();
				ByteIterator sections = list.sectionsWithGeometryIterator(false);
				if (sections == null) {
					continue;
				}
				int at = job.regions.size() * 4;
				if (at + 4 > job.present.length) {
					job.present = java.util.Arrays.copyOf(job.present, job.present.length * 2);
					job.hidden = new long[job.present.length];
					job.left = java.util.Arrays.copyOf(job.left, job.present.length);
				}
				job.present[at] = job.present[at + 1] = job.present[at + 2] = job.present[at + 3] = 0L;
				while (sections.hasNext()) {
					int section = sections.nextByteAsInt();
					job.present[at + (section >>> 6)] |= 1L << section;
					job.sections++;
				}
				if (AUDIT) {
					long[] out = (Object) list.getRegion() instanceof OcclusionRegion occlusion ? occlusion.velo$hidden() : null;
					for (int word = 0; word < 4; word++) {
						job.left[at + word] = out == null ? 0L : out[word];
					}
				}
				job.regions.add(list.getRegion());
			}
			if (job.regions.isEmpty()) {
				return;
			}
			job.x = x;
			job.y = y;
			job.z = z;
			job.taken = now;
			job.stamp = stamp;
			job.level = OcclusionGpu.level();
			job.owner = manager;
			if (!announced) {
				announced = true;
				VeloClient.LOGGER.info("Velo Turbo: hidden section culling on");
			}
			new Matrix4f(matrices.projection()).mul(matrices.modelView()).get(job.matrix);
			OcclusionGpu.toReversedDepth(job.matrix);
			job.width = size[0];
			job.height = size[1];
			job.tilesX = (job.width + OcclusionPicture.TILE - 1) / OcclusionPicture.TILE;
			job.tilesY = (job.height + OcclusionPicture.TILE - 1) / OcclusionPicture.TILE;
			job.done = false;
			job.failed = false;
			running = job;
			spare = null;
			lastCapture = now;
			// the answer comes on the render thread once the GPU has written the tiles
			OcclusionGpu.capture(job.tilesX, job.tilesY, (data, view) -> {
				job.data = data;
				job.view = view;
				if (data == null) {
					job.failed = true;
					job.done = true;
				} else {
					WORKER.execute(() -> test(job));
				}
			});
		} catch (Throwable t) {
			// mid-frame: the draw lists stay as they are, the next beforeOpaque puts every section back
			switchOff(t);
		}
	}

	private static void test(Job job) {
		try {
			long start = System.nanoTime();
			FloatBuffer values = job.data.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer();
			if (STATS && !orientationLogged) {
				logOrientation(values, job);
			}
			PICTURE.load(values, job.tilesX, job.tilesY, job.width, job.height, job.matrix, true);
			int hiddenSections = 0;
			job.wrong = 0;
			job.strictlyWrong = 0;
			job.leftOut = 0;
			for (int i = 0; i < job.regions.size(); i++) {
				RenderRegion region = job.regions.get(i);
				float baseX = (float) (region.getOriginX() - job.x);
				float baseY = (float) (region.getOriginY() - job.y);
				float baseZ = (float) (region.getOriginZ() - job.z);
				for (int word = 0; word < 4; word++) {
					long left = job.present[i * 4 + word];
					long hidden = 0L;
					while (left != 0L) {
						int bit = Long.numberOfTrailingZeros(left);
						left &= left - 1;
						int section = word << 6 | bit;
						float x = baseX + LocalSectionIndex.unpackX(section) * 16;
						float y = baseY + LocalSectionIndex.unpackY(section) * 16;
						float z = baseZ + LocalSectionIndex.unpackZ(section) * 16;
						if (PICTURE.hidden(x - GROW, y - GROW, z - GROW, x + 16 + GROW, y + 16 + GROW, z + 16 + GROW)) {
							hidden |= 1L << bit;
							hiddenSections++;
						}
						if (AUDIT && (job.left[i * 4 + word] >>> bit & 1L) != 0L) {
							job.leftOut++;
							if ((hidden >>> bit & 1L) == 0L && PICTURE.inView(x - GROW, y - GROW, z - GROW, x + 16 + GROW, y + 16 + GROW, z + 16 + GROW)) {
								job.wrong++;
								PICTURE.drift(0f);
								if (!PICTURE.hidden(x, y, z, x + 16, y + 16, z + 16)) {
									job.strictlyWrong++;
								}
								PICTURE.drift(OcclusionPicture.DRIFT);
							}
						}
					}
					job.hidden[i * 4 + word] = hidden;
				}
			}
			job.hiddenSections = hiddenSections;
			job.testNanos = System.nanoTime() - start;
		} catch (Throwable t) {
			job.failed = true;
			VeloClient.LOGGER.warn("Velo Turbo: hidden section test failed", t);
		}
		job.done = true;
	}

	private static void collect() {
		Job job = running;
		if (job == null || !job.done) {
			return;
		}
		running = null;
		if (job.view != null) {
			try {
				job.view.close();
			} catch (Exception e) {
				broken = true;
			}
			job.view = null;
			job.data = null;
		}
		if (job.failed || job.owner != owner) {
			broken |= job.failed;
			spare = job;
			return;
		}
		if (STATS) {
			pictures++;
			sectionSum += job.sections;
			hiddenSum += job.hiddenSections;
			testSum += job.testNanos;
			wrongSum += job.wrong;
			strictSum += job.strictlyWrong;
			leftSum += job.leftOut;
		}
		// the one before is free again; "applied" must not look like it still describes it
		spare = latest != null ? latest : new Job();
		if (applied == spare) {
			applied = null;
		}
		latest = job;
	}

	private static void apply(Job job) {
		if (job == applied && job != null) {
			return;
		}
		if (job == null && marked.isEmpty()) {
			applied = null;
			return;
		}
		epoch++;
		marking.clear();
		if (job != null) {
			for (int i = 0; i < job.regions.size(); i++) {
				int at = i * 4;
				long a = job.hidden[at];
				long b = job.hidden[at + 1];
				long c = job.hidden[at + 2];
				long d = job.hidden[at + 3];
				RenderRegion region = job.regions.get(i);
				if ((Object) region instanceof OcclusionRegion occlusion) {
					if (occlusion.velo$hide(a, b, c, d, epoch)) {
						region.clearAllCachedBatches();
						refilled++;
					}
					if ((a | b | c | d) != 0L) {
						marking.add(region);
					}
				}
			}
		}
		for (RenderRegion region : marked) {
			OcclusionRegion occlusion = (OcclusionRegion) (Object) region;
			if (occlusion.velo$epoch() != epoch && occlusion.velo$hide(0L, 0L, 0L, 0L, epoch)) {
				region.clearAllCachedBatches();
				refilled++;
			}
		}
		ArrayList<RenderRegion> swap = marked;
		marked = marking;
		marking = swap;
		applied = job;
	}

	// Sodium is filling a region's draw batch: leave the hidden sections out.
	public static ByteIterator visible(RenderRegion region, ByteIterator sections) {
		filterSeen = true;
		regionSeen |= (Object) region instanceof OcclusionRegion;
		if (sections == null || !((Object) region instanceof OcclusionRegion occlusion)) {
			return sections;
		}
		long[] hidden = occlusion.velo$hidden();
		if (hidden == null) {
			return sections;
		}
		return new ByteIterator() {
			private int next = -1;

			@Override
			public boolean hasNext() {
				while (next < 0 && sections.hasNext()) {
					int section = sections.nextByteAsInt();
					if ((hidden[section >>> 6] >>> section & 1L) == 0L) {
						next = section;
					}
				}
				return next >= 0;
			}

			@Override
			public int nextByteAsInt() {
				hasNext();
				int section = next;
				next = -1;
				return section;
			}
		};
	}

	// A section got a new mesh. Near the player that can be a wall that just opened: forget what was behind it.
	public static void sectionChanged(int centerX, int centerY, int centerZ) {
		rebuildSeen = true;
		if (draws == 0 && ++rebuilds == 2000) {
			missingHooks();
		}
		if (squared(centerX - eyeX, centerY - eyeY, centerZ - eyeZ) < REBUILD_RANGE * REBUILD_RANGE) {
			stamp++;
		}
	}

	private static double squared(double x, double y, double z) {
		return x * x + y * y + z * z;
	}

	private static void logOrientation(FloatBuffer values, Job job) {
		orientationLogged = true;
		float first = 0;
		float last = 0;
		for (int x = 0; x < job.tilesX; x++) {
			first += values.get(x * 2 + 1);
			last += values.get(((job.tilesY - 1) * job.tilesX + x) * 2 + 1);
		}
		VeloClient.LOGGER.info("Velo occlusion: nearest depth in first tile row " + first / job.tilesX + ", last row " + last / job.tilesX);
	}

	private static void stats() {
		long now = System.nanoTime();
		if (now - statsAt < 2_000_000_000L) {
			return;
		}
		statsAt = now;
		VeloClient.LOGGER.info(String.format(java.util.Locale.ROOT,
				"Velo occlusion [%s]: %d frames, %d culled, %d pictures, %.0f sections tested, %.0f hidden (%.1f%%), test %.2f ms, %d region refills",
				abOff ? "off" : "on", frames, culledFrames, pictures, pictures == 0 ? 0.0 : (double) sectionSum / pictures,
				pictures == 0 ? 0.0 : (double) hiddenSum / pictures, sectionSum == 0 ? 0.0 : 100.0 * hiddenSum / sectionSum,
				pictures == 0 ? 0.0 : testSum / 1e6 / pictures, refilled));
		if (AUDIT) {
			VeloClient.LOGGER.info("Velo occlusion audit: " + wrongSum + " of " + leftSum + " left-out sections failed the next test, " + strictSum + " also without margins");
			wrongSum = strictSum = leftSum = 0;
		}
		frames = culledFrames = pictures = refilled = 0;
		sectionSum = hiddenSum = testSum = 0;
	}

	private static void switchOff(Throwable t) {
		if (!broken) {
			broken = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("terrain occlusion", t);
			VeloClient.LOGGER.warn("Velo Turbo: hidden section culling switched off", t);
		}
	}

	private static void fail(Throwable t) {
		switchOff(t);
		try {
			apply(null);
		} catch (Throwable ignored) {
			marked.clear();
		}
	}
	//?}
}
