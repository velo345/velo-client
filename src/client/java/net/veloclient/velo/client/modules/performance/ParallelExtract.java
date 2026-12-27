package net.veloclient.velo.client.modules.performance;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Velo Turbo - multi-core entity extraction (26.x).
 *
 * <p>Since 26.1 a frame first <i>extracts</i> a render state for every visible entity (positions, animation values, held
 * item models, name tag, light, shadow) and only then draws. Extraction only reads the world, and each entity gets a fresh
 * state object, so with a crowd on screen the per-entity work can be spread over a few cores. How it stays safe:
 * <ul>
 *   <li>The render thread still walks the entity list itself: visibility, the {@code xOld} fix for new entities and
 *       anything else that writes stays serial. Only the {@code createRenderState} call of an eligible entity is
 *       deferred; the list gets a placeholder at that index, and after the loop every placeholder is replaced by the
 *       real state - the list keeps exactly the order vanilla produces.</li>
 *   <li>The render thread works on the same queue as the helpers (it never just waits), so the frame is never slower
 *       than the slowest single entity plus a wake-up; an adaptive check compares parallel and serial cost every few
 *       hundred frames and stays serial when helping doesn't pay.</li>
 *   <li>Eligible = an exact allow-list of vanilla mob renderers whose class hierarchy only carries audited mixins (checked at
 *       runtime from Mixin's {@code @MixinMerged} markers), and the classes extraction calls into carry no unknown mixins
 *       either. The camera player, item frames (map textures), displays and block-shaped mobs always stay on the render thread.</li>
 *   <li>Any exception on a helper: that frame is extracted again serially on the render thread, the feature switches
 *       itself off for the session and logs once. A helper that doesn't finish within 200 ms (blocked) is abandoned
 *       the same way, so the frame can't hang.</li>
 *   <li>Off with 4 cores or fewer or a small heap / little RAM (no thread is ever started then), with
 *       {@code -Dvelo.noParallelExtract=true}, or in Performance Boost (Multi-Core Entity Prep).</li>
 * </ul>
 */
public final class ParallelExtract {

	/** One extraction call, set once by the mixin; must not capture per-frame state. */
	@FunctionalInterface
	public interface Extractor {
		Object extract(Object entity, float partialTick);
	}

	private static final boolean KILLED = Boolean.getBoolean("velo.noParallelExtract");
	private static final boolean DEBUG = Boolean.getBoolean("velo.parallelExtractDebug");
	/** In-run A/B for benchmarks: {@code -Dvelo.extractAB=5000} = parallel off in every second 5 s window (wall clock). */
	private static final long AB_MS = Long.getLong("velo.extractAB", 0L);
	/** Benchmarks: {@code -Dvelo.parallelExtractForce=true} skips the adaptive check (always multi-core when deferring). */
	private static final boolean FORCE = Boolean.getBoolean("velo.parallelExtractForce");
	/** Below this many deferred entities in the previous frame, nothing is deferred (no overhead in normal scenes). */
	private static final int MIN_ITEMS = Integer.getInteger("velo.parallelExtractMin", 12);
	/**
	 * Below this much serial extraction work per frame (estimated from the measured serial cost per entity), the frame stays
	 * serial: waking the helpers costs a few microseconds each, and at high frame rates their spinning takes cores from
	 * Sodium's chunk builders and the driver (measured: flying away from a crowd at ~1500 FPS was 4-6% slower in parallel).
	 */
	private static final long MIN_WORK_NS = Long.getLong("velo.parallelExtractMinNs", 150_000L);
	private static final int CHUNK = 2;
	private static final long SPIN_NANOS = 30_000L;
	private static final long STUCK_NANOS = 200_000_000L;
	/** Adaptive check: every WINDOW jobs, SAMPLE of them run the other way to keep both costs current. */
	private static final int WINDOW = 240;
	private static final int SAMPLE = 12;

	/** Mixin class names (simple, Velo) whose code on the extraction path was checked for thread safety. */
	private static final Set<String> AUDITED_VELO = Set.of(
			// read-only lookups or render-thread-guarded scratch
			"RenderCullingEntityMixin", "TurboEntityDisplayCullMixin", "TurboEntityNameTagMixin", "TurboEntityNameMemoMixin", "TurboLivingNameAttrMixin", "TurboSkinMemoMixin", "TurboSkinMemoStoreMixin", "EssentialCosmeticsCullMixin",
			"EssentialMolangCacheMixin", "TurboEntityVisFieldsMixin", "TurboEntityVisibilityMixin", "ParallelEntityExtractMixin", "OwnNameTagMixin",
			"NameTagLinesMixin", "PlayerNameTagBadgeMixin", "HitColorOverlayMixin", "EntityDetailLodMixin",
			"EntityDetailItemsMixin", "EntityDetailNameTagMixin",
			// entity classes: read-only answers for the local player, or hooks that never run during extraction (tick, input)
			"FullBrightMixin", "OldAnimationsEntityMixin", "EnemyTotemMixin", "FreeLookInputMixin", "PhantomEntityMixin",
			"ZoomSensitivityMixin", "LivingEntityEffectsAccessor",
			// players: only deferred without a Velo cloak / elytra (see ParallelEntityExtractMixin), then a pure lookup
			"LocalPlayerSkinCapeMixin",
			// Rewind / Bridge / mount opacity: read sets and settings that only change on tick; pet ride + phantom: submit / tick
			"BridgeGlowColorMixin", "RewindNameMixin", "RewindNameStateMixin", "RewindRenderMixin", "RewindTeamColorMixin",
			"RideableAlphaRenderMixin", "PetRideMixin", "PhantomNoClipMixin",
			// shouldRender runs on the render thread before an entity is handed to a worker; the two Turbo caches answer
			// "not cached" (MobTickCache.of) / "fresh state" (RecycledStates.take: PosePool.frame() is -1) off the render thread
			"DistantDetailEntityMixin", "MobTickCacheRendererMixin", "MobTickCacheLivingMixin", "TurboStateRecycleMixin",
			// entity class: the Kept holder is only reached through MobTickCache.of (render thread only)
			"MobTickCacheEntityMixin",
			// dev Christmas: shouldRender (render thread, before the hand-off) reads a set filled on tick
			"ChristmasHideStandMixin",
			// shouldRender only (render thread)
			"LiveStageEntityMixin", "WingsCullingMixin",
			// Rewind Studio: nothing without an open project (begin() stays serial with one); pose and placement on submit
			"StudioEntityMixin", "StudioPoseMixin");
	/** Mixin packages of other mods allowed on the extraction path (fabric api render-state data, Sodium/Lithium internals). */
	private static final String[] AUDITED_PREFIXES = {
			"net.fabricmc.fabric.", "net.caffeinemc.mods.sodium.", "net.caffeinemc.mods.lithium.", "me.jellysquid.mods.lithium.",
			// entity culling: per-entity flags + debug counters in extractEntity; cloak physics: tick + layer swap only
			"dev.tr7zw.entityculling.", "dev.tr7zw.waveycapes.",
			// their shared library: remembers the entity on its own render state; per-entity extension map
			"dev.tr7zw.transition.", "dev.tr7zw.trender.",
			// renderer lookup table filled on resource reload; potion particles on tick
			"me.thosea.badoptimizations.", "me.fzzyhmstrs.particle_core.",
			// malilib: a pure @Accessor getter for the block model resolver (read-only field read)
			"fi.dy.masa.malilib.mixin.render.IMixinEntityRenderDispatcher",
			// Essential (nameplate hooks, javap-checked): crouch height only changes the camera player (kept inline) and reads
			// config state; the high-speed frustum fix is shouldRender (render thread) on the camera player; the nameplate
			// context hooks wrap submitNameDisplay, which is the render-thread submit phase, not extraction
			"gg.essential.mixins.transformers.client.renderer.entity.Mixin_SyncLocalPlayerNameplateCrouchHeight",
			"gg.essential.mixins.transformers.client.renderer.entity.Mixin_WorkaroundIncorrectFrustumCheckAtHighSpeed",
			"gg.essential.mixins.transformers.feature.nameplate_icon.Mixin_NameplateIcon_PassExtraContext",
			// Essential on LivingEntityRenderer: shouldShowName reads config state, the camera and the team (plain reads; its
			// UI3DPlayer / inventory flags are only set while a GUI draws, never during world extraction); setupRotations is submit
			"gg.essential.mixins.transformers.client.renderer.entity.MixinRendererLivingEntity",
			// Essential on LivingEntity: copies two yaw fields at the end of tick, plus read-only getters
			"gg.essential.mixins.transformers.feature.particles.Mixin_PreserveRealYawDuringInventoryRendering",
			// malilib on Entity: NBT-gather methods only (no injections), used by its own tools, never by rendering
			"fi.dy.masa.malilib.mixin.entity.MixinEntity",
	};
	/** Mods that hook entity extraction through shared static state (current-entity contexts, model swaps): parallel stays off. */
	private static final String[] INCOMPATIBLE_MODS = {
			"iris", "entity_model_features", "entity_texture_features", "figura", "physicsmod", "notenoughanimations",
			"emotecraft", "skinlayers3d", "3dskinlayers", "cem", "optifabric", "vulkanmod", "immersive_portals",
	};

	private static final Object NOT_SET = new Object();

	// ---- global state (render thread unless noted) ----
	private static int workerCount = -1;   // -1 = not decided yet, 0 = off
	private static String offReason = "";
	private static volatile boolean broken;
	private static Worker[] workers;
	private static Extractor extractor;
	private static Object placeholder;
	private static List<Object> outList;
	private static boolean frameDefer;
	private static int lastDeferred;

	// ---- the current job (published to helpers by the volatile write of seq / next) ----
	private static Object[] items = new Object[64];
	private static float[] partials = new float[64];
	private static int[] slots = new int[64];
	private static volatile Object[] results = new Object[64];
	private static volatile int count;
	private static volatile int seq;
	private static final AtomicInteger NEXT = new AtomicInteger(Integer.MAX_VALUE / 2);
	private static final AtomicInteger DONE = new AtomicInteger();
	private static volatile Throwable failure;

	// ---- adaptive (ns per entity, exponential average) ----
	private static double parNs = -1, serNs = -1;
	private static int jobNo;
	private static boolean preferSerial;
	private static long stats, statsPar, statsItems;

	private ParallelExtract() {
	}

	/** The Performance Boost setting (saved with the profile). */
	public static boolean enabledSetting() {
		return PerformanceBoostModule.parallelExtract;
	}

	/** Short status for the settings / debug: "4 helpers", "off: 2 cores", ... */
	public static String status() {
		if (broken) {
			return "off (fell back after an error)";
		}
		return workerCount < 0 ? "not started" : workerCount == 0 ? "off: " + offReason : workerCount + " helper threads";
	}

	/** Frame start (HEAD of the entity loop). Decides whether this frame defers at all. */
	public static void begin(List<?> output, Extractor ext, Object placeholderState) {
		frameDefer = false;
		if (KILLED || broken || !enabledSetting() || !PerformanceBoostModule.turbo) {
			return;
		}
		//? if >=1.21.11 {
		if (net.veloclient.velo.devbuild.rewind.Studio.editing()) {
			return; // Rewind Studio places its actors during extraction, on shared objects
		}
		//?}
		if (workerCount < 0) {
			decide();
		}
		if (workerCount == 0 || lastDeferred < MIN_ITEMS && lastDeferred >= 0 && (jobNo & 63) != 0) {
			// few candidates last frame: stay vanilla, but look again every 64th frame
			if (workerCount != 0) {
				jobNo++;
			}
			return;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS & 1L) == 1L) {
			return;
		}
		@SuppressWarnings("unchecked")
		List<Object> list = (List<Object>) output;
		outList = list;
		extractor = ext;
		placeholder = placeholderState;
		count = 0;
		frameDefer = true;
	}

	/** Whether {@link #defer} may be asked this frame (cheap pre-check for the mixin). */
	public static boolean deferring() {
		return frameDefer;
	}

	/**
	 * Defers one entity: returns the placeholder the caller adds to the list right away (the slot index is the list size
	 * now), or {@code null} when it must be extracted inline (not eligible).
	 */
	public static Object defer(Object entity, float partialTick, int listIndex) {
		int n = count;
		if (n == items.length) {
			grow();
		}
		items[n] = entity;
		partials[n] = partialTick;
		slots[n] = listIndex;
		count = n + 1;
		return placeholder;
	}

	/** End of the entity loop: extract every deferred entity (helpers + this thread) and put the states in their slots. */
	public static void finish() {
		if (!frameDefer) {
			return;
		}
		frameDefer = false;
		int n = count;
		// entities that reused a state (TemporalLod) still count as candidates, or the deferral would switch itself off
		lastDeferred = n + TemporalLod.endFrame();
		List<Object> list = outList;
		outList = null;
		if (n == 0) {
			return;
		}
		Object[] res = results;
		if (res.length < n) {
			res = new Object[items.length];
			results = res;
		}
		for (int i = 0; i < n; i++) {
			res[i] = NOT_SET;
		}
		boolean parallel = chooseParallel(n);
		long t0 = System.nanoTime();
		boolean ok = parallel ? runParallel(n) : runSerial(n);
		long dt = System.nanoTime() - t0;
		if (!ok) {
			// something failed on a helper: redo the whole frame serially, latch off
			for (int i = 0; i < n; i++) {
				res[i] = extractor.extract(items[i], partials[i]);
			}
		} else {
			learn(parallel, dt, n);
		}
		for (int i = 0; i < n; i++) {
			Object state = res[i];
			if (state == NOT_SET || state == null) {
				state = extractor.extract(items[i], partials[i]);
			}
			list.set(slots[i], state);
			TemporalLod.store(items[i], state);
			EntityReplay.extracted(items[i], partials[i], state, true);
			items[i] = null;
			res[i] = null;
		}
	}

	private static boolean runSerial(int n) {
		Object[] res = results;
		for (int i = 0; i < n; i++) {
			res[i] = extractor.extract(items[i], partials[i]);
		}
		return true;
	}

	private static boolean runParallel(int n) {
		failure = null;
		DONE.set(0);
		NEXT.set(0);   // publishes items/partials/count to helpers
		int s = seq + 1;
		seq = s;
		for (Worker w : workers) {
			if (w.parked) {
				LockSupport.unpark(w.thread);
			}
		}
		work();
		long start = System.nanoTime();
		int spins = 0;
		while (DONE.get() < n) {
			Thread.onSpinWait();
			if ((++spins & 1023) == 0 && System.nanoTime() - start > STUCK_NANOS) {
				NEXT.set(Integer.MAX_VALUE / 2);
				fail("a helper thread did not finish within 200 ms", null);
				// anything still NOT_SET is extracted by finish() on this thread
				return true;
			}
		}
		NEXT.set(Integer.MAX_VALUE / 2);
		Throwable t = failure;
		if (t != null) {
			fail("an entity failed to extract on a helper thread", t);
			return false;
		}
		return true;
	}

	/**
	 * Takes chunks of the current job until none are left (render thread and helpers alike). The job's size, arrays and
	 * extractor are read after each grab: a helper that wakes late can only grab indices of the job that is open now
	 * (between jobs the counter sits far above any size), never stale ones of an older job.
	 */
	private static void work() {
		while (true) {
			int i = NEXT.getAndAdd(CHUNK);
			int n = count;
			if (i >= n) {
				return;
			}
			Object[] res = results;
			Extractor ext = extractor;
			int end = Math.min(i + CHUNK, n);
			for (int j = i; j < end; j++) {
				try {
					res[j] = ext.extract(items[j], partials[j]);
				} catch (Throwable t) {
					res[j] = NOT_SET;
					failure = t;
				}
			}
			DONE.addAndGet(end - i);
		}
	}

	private static boolean chooseParallel(int n) {
		int phase = jobNo++ % WINDOW;
		if (n < MIN_ITEMS) {
			return false;
		}
		if (!FORCE && serNs > 0 && n * serNs < MIN_WORK_NS && phase >= SAMPLE) {
			return false; // too little work to pay for the hand-off (still sampled now and then to keep serNs current)
		}
		if (FORCE) {
			return true;
		}
		if (phase < SAMPLE) {
			// sample the side we're not on, so a change of scene can flip the decision
			return preferSerial;
		}
		return !preferSerial;
	}

	private static void learn(boolean parallel, long dt, int n) {
		double perItem = (double) dt / n;
		if (parallel) {
			parNs = parNs < 0 ? perItem : parNs * 0.9 + perItem * 0.1;
			statsPar++;
		} else {
			serNs = serNs < 0 ? perItem : serNs * 0.9 + perItem * 0.1;
		}
		stats++;
		statsItems += n;
		if (parNs > 0 && serNs > 0) {
			preferSerial = parNs > serNs * 0.95;
		}
		if (DEBUG && stats % 2000 == 0) {
			net.veloclient.velo.VeloClient.LOGGER.info("[ParallelExtract] jobs {} (parallel {}), avg {} entities, ns/entity parallel {} serial {} -> {}",
					stats, statsPar, statsItems / stats, (int) parNs, (int) serNs, preferSerial ? "serial" : "parallel");
		}
	}

	private static void fail(String what, Throwable t) {
		if (broken) {
			return;
		}
		broken = true;
		net.veloclient.velo.client.report.SessionEvents.gpuFailed("multi-core entity prep", t);
		net.veloclient.velo.VeloClient.LOGGER.warn("Multi-core entity prep turned itself off for this session: {}", what, t);
	}

	private static void grow() {
		int cap = items.length * 2;
		items = java.util.Arrays.copyOf(items, cap);
		partials = java.util.Arrays.copyOf(partials, cap);
		slots = java.util.Arrays.copyOf(slots, cap);
		results = new Object[cap];
	}

	// ---------------------------------------------------------------- gates

	private static void decide() {
		workerCount = 0;
		int cores = Runtime.getRuntime().availableProcessors();
		if (cores <= 4) {
			// 4 threads or fewer: the helpers would compete with the render, server and chunk threads (worse 1% lows measured)
			offReason = cores + " cores";
		} else if (Runtime.getRuntime().maxMemory() < (2L << 30)) {
			offReason = "small heap";
		} else if (physicalRamGb() > 0 && physicalRamGb() < 6) {
			offReason = "little RAM";
		} else {
			String mod = incompatibleMod();
			if (mod != null) {
				offReason = "mod " + mod;
			} else {
				workerCount = Math.min(cores - 2, 4);
			}
		}
		net.veloclient.velo.VeloClient.LOGGER.info("Multi-core entity prep: {}", status());
		if (workerCount > 0) {
			workers = new Worker[workerCount];
			for (int i = 0; i < workerCount; i++) {
				workers[i] = new Worker(i);
			}
		}
	}

	/** Called by the mixin once the owning classes are known: unknown mixins on the shared extraction path = off. */
	public static void checkSharedPath(Class<?>... classes) {
		if (workerCount == 0 || broken) {
			return;
		}
		StringBuilder all = null;
		for (Class<?> c : classes) {
			String foreign = foreignMixin(c);
			if (foreign != null) {
				broken = true;
				// every blocker, not just the first: one look at the log shows what is left to audit
				all = (all == null ? new StringBuilder() : all.append("; ")).append(c.getName()).append(" carries ").append(foreign);
			}
		}
		if (all != null) {
			net.veloclient.velo.VeloClient.LOGGER.info("Multi-core entity prep stays off: {}", all);
		}
	}

	private static final ClassValue<Boolean> RENDERER_SAFE = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			String foreign = foreignMixin(type);
			if (DEBUG || foreign != null) {
				net.veloclient.velo.VeloClient.LOGGER.info("[ParallelExtract] {} -> {}", type.getName(), foreign == null ? "multi-core" : "render thread (" + foreign + ")");
			}
			return foreign == null;
		}
	};

	private static final String[] DENY_RENDERERS = {
			// resolve block models (Velo's block model memo is render-thread state) or carry blocks/flowers
			".MushroomCowRenderer", ".IronGolemRenderer", ".SnowGolemRenderer", ".EndermanRenderer", ".CopperGolemRenderer",
			".SulfurCubeRenderer",
	};

	private static final ClassValue<Boolean> MOB_RENDERER_OK = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			String name = type.getName();
			if (!name.startsWith("net.minecraft.client.renderer.entity.")
					|| name.startsWith("net.minecraft.client.renderer.entity.player.") && !name.equals("net.minecraft.client.renderer.entity.player.AvatarRenderer")) {
				return false;
			}
			boolean living = false;
			for (Class<?> k = type; k != null; k = k.getSuperclass()) {
				for (String deny : DENY_RENDERERS) {
					if (k.getName().endsWith(deny)) {
						return false;
					}
				}
				if (k.getName().equals("net.minecraft.client.renderer.entity.LivingEntityRenderer")) {
					living = true;
				}
			}
			return living && rendererSafe(type);
		}
	};

	/**
	 * Whether an entity may be extracted off the render thread: a vanilla mob or other-player renderer (not block-carrying
	 * mobs; the caller keeps the camera player inline) with only audited mixins on renderer and entity class.
	 */
	public static boolean eligible(Class<?> rendererClass, Class<?> entityClass) {
		return MOB_RENDERER_OK.get(rendererClass) && rendererSafe(entityClass);
	}

	/** Whether a renderer class and all its superclasses carry only audited mixins (cached per class). */
	public static boolean rendererSafe(Class<?> rendererClass) {
		return RENDERER_SAFE.get(rendererClass);
	}

	/** The non-audited mixins merged into {@code c} or its superclasses (all of them, comma-separated), or null. */
	private static String foreignMixin(Class<?> c) {
		java.util.Set<String> found = null;
		for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
			Method[] methods;
			try {
				methods = k.getDeclaredMethods();
			} catch (Throwable t) {
				return "unreadable class " + k.getName();
			}
			for (Method m : methods) {
				org.spongepowered.asm.mixin.transformer.meta.MixinMerged merged =
						m.getAnnotation(org.spongepowered.asm.mixin.transformer.meta.MixinMerged.class);
				if (merged != null && !audited(merged.mixin())) {
					if (found == null) {
						found = new java.util.TreeSet<>();
					}
					found.add(merged.mixin());
				}
			}
		}
		return found == null ? null : String.join(", ", found);
	}

	private static boolean audited(String mixin) {
		if (mixin.startsWith("net.veloclient.")) {
			return AUDITED_VELO.contains(mixin.substring(mixin.lastIndexOf('.') + 1));
		}
		for (String p : AUDITED_PREFIXES) {
			if (mixin.startsWith(p)) {
				return true;
			}
		}
		// any mod's accessor / invoker interface (malilib, ...): adds getters, changes no behaviour
		return net.veloclient.velo.client.util.MixinTargets.onlyAccessors(mixin);
	}

	private static String incompatibleMod() {
		try {
			net.fabricmc.loader.api.FabricLoader loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String id : INCOMPATIBLE_MODS) {
				if (loader.isModLoaded(id)) {
					return id;
				}
			}
		} catch (Throwable ignored) {
			return "loader";
		}
		return null;
	}

	private static int physicalRamGb() {
		try {
			java.lang.management.OperatingSystemMXBean os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
			if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
				return (int) Math.round(sun.getTotalMemorySize() / (double) (1L << 30));
			}
		} catch (Throwable ignored) {
			// unknown: don't gate on it
		}
		return -1;
	}

	// ---------------------------------------------------------------- helpers

	private static final class Worker implements Runnable {
		final Thread thread;
		volatile boolean parked;

		Worker(int index) {
			thread = new Thread(this, "Velo Extract " + (index + 1));
			thread.setDaemon(true);
			thread.start();
		}

		@Override
		public void run() {
			int seen = seq;
			while (!broken) {
				int s = seq;
				if (s != seen) {
					seen = s;
					try {
						work();
					} catch (Throwable t) {
						failure = t;
					}
					continue;
				}
				long until = System.nanoTime() + SPIN_NANOS;
				while (seq == seen && System.nanoTime() < until) {
					Thread.onSpinWait();
				}
				if (seq == seen) {
					parked = true;
					if (seq == seen && !broken) {
						LockSupport.park(this);
					}
					parked = false;
				}
			}
		}
	}
}
