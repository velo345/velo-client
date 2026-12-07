package net.veloclient.velo.client.modules.performance;

//? if >=26.2 && <26.3 {
/*import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import org.joml.Matrix4f;
*///?}

/**
 * Velo Turbo - hidden sections (Sodium, 26.2): terrain sections that are completely behind nearer terrain are left out
 * of the draw lists. Right after the opaque terrain the depth buffer is reduced to small tiles and read back without
 * waiting; a worker asks {@link OcclusionPicture} about every drawn section. The answers are about a viewpoint, so they
 * are dropped as soon as the eye has moved {@link OcclusionPicture#DRIFT} blocks, when terrain near the player is
 * rebuilt, or after a tenth of a second. Turning the camera cannot make a hidden section visible.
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

	//? if >=26.2 && <26.3 {
	/*private static final boolean STATS = Boolean.getBoolean("velo.occlusionStats");
	// dev: count sections that were left out although the next picture shows they could have been seen
	private static final boolean AUDIT = STATS && Boolean.getBoolean("velo.occlusionAudit");
	// one picture at a time, at most 125 a second: at creative sprint flight the eye moves about 0.3 blocks until its answers arrive
	private static final long INTERVAL_NANOS = 8_000_000L;
	private static final long MAX_AGE_NANOS = 100_000_000L;
	private static final double REBUILD_RANGE = 48;
	// block models may stick out of their section
	private static final float GROW = 1f;
	private static final boolean BLOCKED = FabricLoader.getInstance().isModLoaded("distanthorizons")
			|| FabricLoader.getInstance().isModLoaded("vulkanmod");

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
		GpuBufferSlice.MappedView view;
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

	private static RenderPipeline pipeline;
	private static GpuTexture tiles;
	private static GpuTextureView tilesView;
	private static GpuBuffer readback;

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
				&& !irisPack() && RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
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
			boolean valid = job != null && usable() && job.level == Minecraft.getInstance().level && job.stamp == stamp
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
		var eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
		return squared(eye.x - x, eye.y - y, eye.z - z) > 1.0e-4;
	}

	// Render thread, after the opaque terrain: the depth buffer holds exactly the occluders.
	public static void afterOpaque(RenderSectionManager manager, ChunkRenderMatrices matrices, double x, double y, double z) {
		try {
			long now = System.nanoTime();
			if (running != null || now - lastCapture < INTERVAL_NANOS || !usable() || manager == null) {
				return;
			}
			var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
			GpuTextureView depth = target.getDepthTextureView();
			if (depth == null) {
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
			job.level = Minecraft.getInstance().level;
			job.owner = manager;
			if (!announced) {
				announced = true;
				VeloClient.LOGGER.info("Velo Turbo: hidden section culling on");
			}
			new Matrix4f(matrices.projection()).mul(matrices.modelView()).get(job.matrix);
			job.width = depth.getWidth(0);
			job.height = depth.getHeight(0);
			job.tilesX = (job.width + OcclusionPicture.TILE - 1) / OcclusionPicture.TILE;
			job.tilesY = (job.height + OcclusionPicture.TILE - 1) / OcclusionPicture.TILE;
			job.done = false;
			job.failed = false;
			resize(job.tilesX, job.tilesY);
			var encoder = RenderSystem.getDevice().createCommandEncoder();
			try (var pass = encoder.createRenderPass(() -> "Velo occlusion tiles", tilesView, java.util.Optional.empty())) {
				pass.setPipeline(pipeline);
				pass.bindTexture("DepthSampler", depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
				pass.draw(3, 1, 0, 0);
			}
			running = job;
			spare = null;
			lastCapture = now;
			GpuBuffer buffer = readback;
			encoder.copyTextureToBuffer(tiles, buffer, 0L, () -> read(job, buffer), 0);
		} catch (Throwable t) {
			fail(t);
		}
	}

	// Render thread, once the GPU has written the tiles: map them and let the worker answer.
	private static void read(Job job, GpuBuffer buffer) {
		try {
			job.view = buffer.map(true, false);
			WORKER.execute(() -> test(job));
		} catch (Throwable t) {
			job.failed = true;
			job.done = true;
		}
	}

	private static void test(Job job) {
		try {
			long start = System.nanoTime();
			FloatBuffer values = job.view.data().duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer();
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
			job.view.close();
			job.view = null;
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

	private static void resize(int width, int height) {
		if (pipeline == null) {
			pipeline = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
					.withLocation(Identifier.fromNamespaceAndPath("velo-client", "occlusion_tiles"))
					.withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
					.withFragmentShader(Identifier.fromNamespaceAndPath("velo-client", "post/velo_occlusion_tiles"))
					.withBindGroupLayout(BindGroupLayout.builder().withSampler("DepthSampler").build())
					.withColorTargetState(new ColorTargetState(java.util.Optional.empty(), GpuFormat.RG32_FLOAT, ColorTargetState.WRITE_ALL))
					.build();
		}
		if (tiles != null && tiles.getWidth(0) == width && tiles.getHeight(0) == height) {
			return;
		}
		if (tiles != null) {
			tilesView.close();
			tiles.close();
			readback.close();
		}
		var device = RenderSystem.getDevice();
		tiles = device.createTexture("Velo occlusion tiles", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
				GpuFormat.RG32_FLOAT, width, height, 1, 1);
		tilesView = device.createTextureView(tiles);
		readback = device.createBuffer(() -> "Velo occlusion readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
				width * height * 8L);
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

	private static void fail(Throwable t) {
		if (!broken) {
			broken = true;
			VeloClient.LOGGER.warn("Velo Turbo: hidden section culling switched off", t);
		}
		try {
			apply(null);
		} catch (Throwable ignored) {
			marked.clear();
		}
	}
	*///?}
}
