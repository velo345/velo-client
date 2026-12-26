package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo static displays: a display entity that hasn't changed for two seconds is no longer extracted and submitted
 * by vanilla every frame - it is drawn from what vanilla's own last frame of it recorded. Server spawns are built from
 * hundreds of displays; at LuckySMP's spawn (2026-12-12) their per-frame extract + submit was the whole gap to an empty
 * world (hiding all displays: 1389 -> 1680 FPS).
 *
 * <p>Vanilla's visibility check still runs for every display (distance, frustum, compiled section). A frozen display that
 * passes it is drawn by Velo and vanilla skips it; anything that changes - position, the render state (any synced
 * display data), the block / text, an interpolation, glowing, riding, a shown name - puts it back on vanilla's path in
 * the same frame, and it needs two still seconds again. Each frozen display is handed back to vanilla for one frame every
 * ~2 s, so its light follows the world.
 *
 * <p>Block displays with a fixed billboard go through {@link GpuBlockDisplays} (their instance: the pose vanilla wrote,
 * camera-relative each frame from the entity's double-precision position). Text displays (any billboard) go through
 * {@link GpuTextMeshes}: vanilla's submits of one frame (lines, background quad, text-local pose) are recorded, their
 * meshes looked up, and the display's pose is rebuilt each frame like vanilla's (camera offset, billboard, the
 * transformation at this frame's interpolation progress) - so holograms that bob or spin by transformation updates
 * stay frozen. Off with
 * {@code -Dvelo.noStaticDisplays=true}, Velo Shaders, Iris, whenever GPU block displays / GPU text are off, and for the
 * session after any exception. 26.2 and 26.3 (26.3: with Improved Transparency off); 1.21.11: text displays only.
 */
public final class StaticDisplays {

	public static final boolean KILL = Boolean.getBoolean("velo.noStaticDisplays");

	/** Per display entity (mixin on Display). */
	public interface Holder {
		Object velo$frozen();

		void velo$setFrozen(Object frozen);

		/** The transformation interpolation has finished (unlike calculateInterpolationProgress, no side effect). */
		boolean velo$settled();

		float velo$viewRange();
	}

	/** A text display's render state: the record of the entity it was extracted from (mixin). */
	public interface Slot {
		Object velo$frozen();

		void velo$setFrozen(Object frozen);
	}

	private StaticDisplays() {
	}

	//? if >=26.2 {
	/*private static final long SETTLE_NANOS = 2_000_000_000L;
	private static final long REFRESH_NANOS = 2_000_000_000L;
	// A label whose text changes now and then (counters, "Online: 123", rotating tips) settles quickly: one GPU text mesh per
	// change is far cheaper than vanilla's text path every frame. Text changing faster than LABEL_GAP keeps the full settle.
	private static final long LABEL_GAP_NANOS = 400_000_000L;
	private static final long LABEL_SETTLE_NANOS = 150_000_000L;
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");

	public static final class Frozen {
		Object renderState;
		Object subState;
		double x;
		double y;
		double z;
		boolean eligible;
		long since;
		long settle = SETTLE_NANOS;
		long labelChangedAt;
		int sinceFrame;
		long refreshAt;
		int recordedFrame = -1;
		// block displays: what vanilla's last frame of it recorded (GpuBlockDisplays.submit) - the mesh, the pose minus its
		// camera offset, the light
		Object mesh;
		final float[] local = new float[12];
		int light;
		// text displays: vanilla's next frame of it is recorded (lines, background, pose), then resolved into GPU text meshes
		boolean label;
		net.minecraft.world.entity.Display.BillboardConstraints billboard;
		boolean record;
		boolean bad;
		int tries;
		java.util.ArrayList<Object> lineList;
		Object[] lines;
		org.joml.Matrix4f textPose;
		final org.joml.Matrix4f inner = new org.joml.Matrix4f();
		// transformation * inner while the render state's transformation is constant (labelFor = that render state)
		final org.joml.Matrix4f labelLocal = new org.joml.Matrix4f();
		Object labelFor;
		// the background: its render type (26.2) or display mode (26.3); null without one
		Object bgType;
		final float[] bg = new float[5];
		int bgColor;
		int bgLight;
		float yRot;
		float xRot;
		// text displays: what is baked into the meshes (the transformation is not - it's taken live every frame)
		Object text;
		int lineWidth;
		byte flags;
		int bgValue;
		int opacityValue;
		int brightness;
		// the pose submitInner started from (camera offset, billboard, transformation): inner = p0^-1 * text pose
		final org.joml.Matrix4f p0 = new org.joml.Matrix4f();
		// block displays: the block-local part of the recorded pose (what follows the display's rotation and transformation),
		// the block, and the render state local[] was last computed for (a new one: transformation changed, computed live)
		final org.joml.Matrix4f blockInner = new org.joml.Matrix4f();
		Group group;
		Object blockState;
		Object localFor;
		Object handle;
		// vanilla's visibility test, kept while frozen: range, culling box, section
		boolean visReady;
		volatile boolean dirty;
		float viewRange;
		boolean culled;
		net.minecraft.world.phys.AABB box;
		// the render state the box was worked out for: without a culling size it depends on the transformation
		Object boxFor;
		volatile boolean boxQueued;
		net.minecraft.core.BlockPos blockPos;
		boolean outsideBuild;
		// off the entity loop (see drawParked): its draw and visibility come from the flat store, not vanilla's per-entity pass
		boolean parked;
		int slot;
		boolean live;
		// the display's tick count when transformation data last arrived: Display.tick applies it one tick later, until then
		// its render state is still the old one (see pending)
		int liveTick = -1;
		Object noPark;
		volatile boolean wakeQueued;
		net.minecraft.world.entity.Display entity;
		int entityId;
		// a refresh frame of a meshed label: vanilla's pass records it (the light) but submits nothing - Velo draws the
		// mesh with vanilla's own pose, so the label never switches path for that one frame (a blink every ~2 s)
		boolean silent;
	}

	private static volatile boolean failed;
	private static boolean on;
	private static boolean labelsOn;
	private static int frame;
	private static long now;
	private static int statFrozen;
	private static int statLabels;
	private static int statSeen;
	private static int statFrames;
	private static long lastLog;
	private static final org.joml.Matrix4f POSE = new org.joml.Matrix4f();
	private static float partialTick;
	private static final org.joml.Matrix4f RECORD = new org.joml.Matrix4f();

	// LevelExtractor.extractVisibleEntities HEAD
	public static void beginFrame() {
		frame++;
		now = System.nanoTime();
		boolean base = !KILL && !failed && PerformanceBoostModule.turbo && !net.veloclient.velo.client.modules.rendering.VeloShadersModule.active();
		on = base && GpuBlockDisplays.active();
		labelsOn = base && GpuTextMeshes.ON && GpuTextMeshes.frozenUsable();
		partialTick = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
		*///?}
		//? if >=26.3 {
		/*sectionFade = net.minecraft.util.Util.toMillis(net.minecraft.client.Minecraft.getInstance().options.chunkSectionFadeInTime().get());
		*///?}
		//? if >=26.2 {
		/*GpuTextMeshes.newFrozenFrame();
		if (PROFILE) {
			statFrames++;
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo static displays: {} block + {} text of {} visible displays frozen per frame, on {} / {}",
						statFrozen / Math.max(1, statFrames), statLabels / Math.max(1, statFrames), statSeen / Math.max(1, statFrames), on, labelsOn);
				StringBuilder ids = new StringBuilder();
				for (int i = 0; i < CHANGES.length; i++) {
					if (CHANGES[i] > 0) {
						ids.append(i).append('=').append(CHANGES[i]).append('/').append(CHANGED_BY_ID[i] == null ? 0 : CHANGED_BY_ID[i].size()).append(' ');
						if (CHANGED_BY_ID[i] != null) {
							CHANGED_BY_ID[i].clear();
						}
					}
				}
				net.veloclient.velo.VeloClient.LOGGER.info("Velo static displays census (10 s): changed {} block displays, {} text displays; synced data id=updates/displays {}",
						CHANGED_BLOCKS.size(), CHANGED_LABELS.size(), ids);
				net.veloclient.velo.VeloClient.LOGGER.info("Velo static displays: text held back by dirty/moved/label/wait/notReady/vanillaDraw/noLines/noMesh/bad/empty {}",
						java.util.Arrays.toString(WHY));
				java.util.Arrays.fill(WHY, 0);
				java.util.Arrays.fill(CHANGES, 0);
				CHANGED_BLOCKS.clear();
				CHANGED_LABELS.clear();
				statFrozen = 0;
				statLabels = 0;
				statSeen = 0;
				statFrames = 0;
			}
		}
	}

	// 26.3: the chunk section fade-in time vanilla's section test takes
	private static long sectionFade;

	public static final int VANILLA = -1;
	public static final int HIDDEN = 0;
	public static final int DRAWN = 1;

	// Before vanilla's visibility check of an entity. VANILLA: vanilla tests and draws it; HIDDEN: a frozen display out of
	// sight; DRAWN: a frozen display Velo drew this frame (vanilla skips both).
	// The refresh slot of a display comes from where it stands: displays stacked at one spot (a background panel behind its
	// text, layered lines) take their vanilla frame together instead of one of them switching path alone (it drew in another
	// order for that frame: the two swapped front and back - a flicker every ~2 s)
	private static int spot(net.minecraft.world.entity.Entity display) {
		long h = Double.doubleToLongBits(display.getX()) * 31 + Double.doubleToLongBits(display.getY());
		h = h * 31 + Double.doubleToLongBits(display.getZ());
		return (int) (h ^ h >>> 32 ^ h >>> 17);
	}

	public static int pre(net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double camX, double camY, double camZ) {
		if (!(entity instanceof net.minecraft.world.entity.Display display) || !(entity instanceof Holder holder)) {
			return VANILLA;
		}
		boolean block = display instanceof net.minecraft.world.entity.Display.BlockDisplay;
		if (block ? !on : !labelsOn || !(display instanceof net.minecraft.world.entity.Display.TextDisplay)) {
			return VANILLA;
		}
		try {
			if (PROFILE) {
				statSeen++;
			}
			Frozen f = (Frozen) holder.velo$frozen();
			if (f == null) {
				f = new Frozen();
				f.entityId = display.getId();
				holder.velo$setFrozen(f);
				restart(f, display);
				return VANILLA;
			}
			if (f.parked) {
				return DRAWN; // the flat store already handled it this frame
			}
			// frozen (visReady): only what can change without synced data - its position, riding; any synced data change
			// marked it dirty (Display.onSyncedDataUpdated). Every refresh frame checks everything again.
			if (f.dirty || display.getX() != f.x || display.getY() != f.y || display.getZ() != f.z
					|| display.getYRot() != f.yRot || display.getXRot() != f.xRot
					// riding / being ridden is checked every 32nd frame per display: isVehicle() reads the passenger list - a cache miss
					// per frozen display per frame; a display starting to ride moves, which the position test above sees at once
					|| f.visReady && ((frame + display.getId() & 31) == 0) && (display.isPassenger() || display.isVehicle())) {
				why(block, f.dirty ? 0 : 1);
				restart(f, display);
				return VANILLA;
			}
			if (!f.visReady) {
				// vanilla rebuilds the render state and the text / block state together (Display.tick): the same render state
				// object means nothing to compare
				var renderState = display.renderState();
				if (renderState != f.renderState) {
					if ((block ? !sameBlock(f, display) : !sameLabel(f, display)) || !f.eligible) {
						why(block, 2);
						restart(f, display);
						return VANILLA;
					}
					f.renderState = renderState;
				}
				// the transformation may animate (drawn live)
				if (!f.eligible || display.xo != f.x || display.yo != f.y || display.zo != f.z
						|| display.isCurrentlyGlowing() || display.isCustomNameVisible()
						|| display.getInterpolation().hasActiveInterpolation()) {
					why(block, 3);
					f.since = now;
					f.sinceFrame = frame;
					return VANILLA;
				}
			}
			if (now - f.since < f.settle) {
				return VANILLA; // vanilla draws it
			}
			if (now >= f.refreshAt) {
				// one vanilla frame now and then: the light is taken again
				f.refreshAt = now + REFRESH_NANOS + (spot(display) & 63) * 16_000_000L;
				f.record = true;
				f.visReady = false;
				f.silent = !block && f.handle != null && f.lines != null;
				return VANILLA;
			}
			if (block ? f.mesh == null || f.recordedFrame < f.sinceFrame : !labelReady(f)) {
				why(block, 4);
				return VANILLA;
			}
			if (!f.visReady) {
				// riding / being ridden is only read here, once the display is about to freeze (isVehicle() reads the passenger
				// list: a cache miss per display per frame while it is still settling)
				if (display.isPassenger() || display.isVehicle()) {
					f.since = now;
					f.sinceFrame = frame;
					return VANILLA;
				}
				keepVisibility(f, display);
			} else if (display.renderState() != f.boxFor) {
				keepVisibility(f, display); // the transformation changed: so did what it covers
			}
			// the pose of a display that stands still is worked out now, so it can leave the entity loop whether or not it is in view
			boolean parkable = false;
			if (OFFLOOP) {
				if (block) {
					// only a display whose transformation stands still can park (an animating one stays on the loop's path)
					if (holder.velo$settled() && !pending(f, display)) {
						if (display.renderState() != f.localFor) {
							liveLocal(f, display);
						}
						parkable = true;
					}
				} else {
					var labelState = display.renderState();
					// a label with an interpolating transformation (a record) never parks: not worked out again for the same state
					if (labelState != null && labelState != f.noPark) {
						prepLabel(f, display, labelState);
						if (f.labelFor == null) {
							f.noPark = labelState;
						} else {
							parkable = !pending(f, display);
						}
					}
				}
			}
			if (!visible(f, frustum, camX, camY, camZ)) {
				if (parkable) {
					park(f, display);
				}
				return HIDDEN;
			}
			if (block) {
				if (display.renderState() != f.localFor || !holder.velo$settled()) {
					liveLocal(f, display);
				}
				if (!GpuBlockDisplays.replay(f.mesh, f.local, f.light, f.x - camX, f.y - camY, f.z - camZ)) {
					return VANILLA;
				}
				if (PROFILE) {
					statFrozen++;
				}
				if (parkable) {
					park(f, display);
				}
				return DRAWN;
			}
			boolean drawn = drawLabel(f, display, camX, camY, camZ);
			if (!drawn) {
				why(block, 5);
			} else if (parkable && f.labelFor != null) {
				park(f, display);
			}
			return drawn ? DRAWN : VANILLA;
		} catch (Throwable t) {
			fail(t);
			return VANILLA;
		}
	}

	// ---------------------------------------------------------------- off the entity loop
	// A frozen display that stands still leaves vanilla's per-entity loop: its visibility (range, section, frustum, Sodium) and its
	// draw come from this flat store, once per frame, without touching the entity. Every 4th frame a slice of the store is checked
	// against the entities (moved, turned, riding, removed); any synced data change wakes it through the queue. A woken display is
	// back in the loop in the same frame (the loop's list is rebuilt after this pass) and takes vanilla's path as before.
	private static final boolean OFFLOOP = !"false".equals(System.getProperty("velo.staticOffLoop"));
	private static final boolean OFFLOOP_CHECK = Boolean.getBoolean("velo.staticOffLoopCheck");
	private static final java.util.concurrent.atomic.AtomicInteger ENTITY_VERSION = new java.util.concurrent.atomic.AtomicInteger();
	private static final java.util.concurrent.ConcurrentLinkedQueue<Frozen> WAKE = new java.util.concurrent.ConcurrentLinkedQueue<>();
	private static final int STRIDE = 10; // x y z, box min x y z, box max x y z, view range
	private static final byte BOX = 1;
	private static final byte CULLED = 2;
	private static final byte BLOCK = 4;
	private static int storeN;
	private static Frozen[] sFz = new Frozen[256];
	private static Group[] sGroup = new Group[256];
	private static long[] sRefresh = new long[256];
	private static long[] sNext = new long[256];
	private static byte[] sSamples = new byte[256];
	private static byte[] sFlag = new byte[256];
	private static double[] sD = new double[256 * STRIDE];
	private static int frozenVersion;
	private static Object storeLevel;
	private static boolean hooked;
	private static int sweptVersion = -1;
	private static final java.util.ArrayList<Frozen> TO_WAKE = new java.util.ArrayList<>();
	private static long checkDrawn;
	private static long checkHidden;
	private static long checkBadVisible;
	private static long checkStale;
	private static long checkFrames;

	// EntityLookup.add / remove (any thread): the loop's list is out of date
	public static void entitySetChanged() {
		ENTITY_VERSION.incrementAndGet();
	}

	// ClientLevel.entitiesForRendering() inside the extraction: the entities vanilla's loop visits - the parked displays left out
	public static Iterable<net.minecraft.world.entity.Entity> loopEntities(Iterable<net.minecraft.world.entity.Entity> all) {
		if (!OFFLOOP || storeN == 0 || failed) {
			return all;
		}
		try {
			int version = ENTITY_VERSION.get();
			if (version != snapEntityVersion || frozenVersion != snapFrozenVersion || storeLevel != snapLevel) {
				SNAP.clear();
				for (net.minecraft.world.entity.Entity entity : all) {
					if (!(entity instanceof Holder holder && holder.velo$frozen() instanceof Frozen f && f.parked)) {
						SNAP.add(entity);
					}
				}
				snapEntityVersion = version;
				snapFrozenVersion = frozenVersion;
				snapLevel = storeLevel;
			}
			return SNAP;
		} catch (Throwable t) {
			fail(t);
			wakeAll();
			return all;
		}
	}

	private static final java.util.ArrayList<net.minecraft.world.entity.Entity> SNAP = new java.util.ArrayList<>();
	private static int snapEntityVersion = -1;
	private static int snapFrozenVersion = -1;
	private static Object snapLevel;

	private static void park(Frozen f, net.minecraft.world.entity.Display display) {
		if (!OFFLOOP || f.parked || failed) {
			return;
		}
		Object level = net.minecraft.client.Minecraft.getInstance().level;
		if (level != storeLevel) {
			clearStore();
			storeLevel = level;
		}
		if (storeN == sFz.length) {
			int size = storeN * 2;
			sFz = java.util.Arrays.copyOf(sFz, size);
			sGroup = java.util.Arrays.copyOf(sGroup, size);
			sRefresh = java.util.Arrays.copyOf(sRefresh, size);
			sNext = java.util.Arrays.copyOf(sNext, size);
			sSamples = java.util.Arrays.copyOf(sSamples, size);
			sFlag = java.util.Arrays.copyOf(sFlag, size);
			sD = java.util.Arrays.copyOf(sD, size * STRIDE);
		}
		int i = storeN++;
		sFz[i] = f;
		sRefresh[i] = f.refreshAt;
		sNext[i] = now + (display.getId() & 31) * 1_500_000L;
		sSamples[i] = 0;
		storeVisibility(f, i);
		f.parked = true;
		f.slot = i;
		f.entity = display;
		f.entityId = display.getId();
		f.live = false;
		frozenVersion++;
	}

	// what the flat store tests a parked display's visibility with
	private static void storeVisibility(Frozen f, int i) {
		sGroup[i] = f.group;
		boolean block = !f.label;
		sFlag[i] = (byte) ((f.box != null ? BOX : 0) | (f.culled ? CULLED : 0) | (block ? BLOCK : 0));
		int o = i * STRIDE;
		sD[o] = f.x;
		sD[o + 1] = f.y;
		sD[o + 2] = f.z;
		if (f.box != null) {
			// the same box, rounded outwards to floats: only ever more visible than the entity's own test
			sD[o + 3] = f.box.minX;
			sD[o + 4] = f.box.minY;
			sD[o + 5] = f.box.minZ;
			sD[o + 6] = f.box.maxX;
			sD[o + 7] = f.box.maxY;
			sD[o + 8] = f.box.maxZ;
		}
		sD[o + 9] = f.viewRange;
	}

	// Parked displays that got transformation data: once Display.tick applied it their box is worked out again - before the
	// visibility test, or a part that moved away from its old box would be left out
	private static final java.util.concurrent.ConcurrentLinkedQueue<Frozen> NEW_BOX = new java.util.concurrent.ConcurrentLinkedQueue<>();

	private static void updateBoxes() {
		if (NEW_BOX.isEmpty()) {
			return;
		}
		for (int n = NEW_BOX.size(); n > 0; n--) {
			Frozen f = NEW_BOX.poll();
			if (f == null) {
				return;
			}
			if (f.parked && pending(f, f.entity)) {
				NEW_BOX.add(f); // not ticked yet
				continue;
			}
			f.boxQueued = false;
			if (f.parked && f.entity.renderState() != f.boxFor) {
				keepVisibility(f, f.entity);
				storeVisibility(f, f.slot);
			}
		}
	}

	// swap-remove: the last entry takes its slot
	private static void unpark(Frozen f) {
		if (!f.parked) {
			return;
		}
		int i = f.slot;
		int last = --storeN;
		if (i != last) {
			sFz[i] = sFz[last];
			sGroup[i] = sGroup[last];
			sRefresh[i] = sRefresh[last];
			sNext[i] = sNext[last];
			sSamples[i] = sSamples[last];
			sFlag[i] = sFlag[last];
			System.arraycopy(sD, last * STRIDE, sD, i * STRIDE, STRIDE);
			sFz[i].slot = i;
		}
		sFz[last] = null;
		sGroup[last] = null;
		f.parked = false;
		f.entity = null;
		f.live = false;
		frozenVersion++;
	}

	// back to the entity loop (any thread; taken at the next frame's pass)
	private static void wake(Frozen f) {
		if (f.parked && !f.wakeQueued) {
			f.wakeQueued = true;
			WAKE.add(f);
		}
	}

	private static void wakeAll() {
		for (int i = storeN - 1; i >= 0; i--) {
			unpark(sFz[i]);
		}
		Frozen f;
		while ((f = WAKE.poll()) != null) {
			f.wakeQueued = false;
		}
	}

	private static void clearStore() {
		for (int i = 0; i < storeN; i++) {
			Frozen f = sFz[i];
			f.parked = false;
			f.entity = null;
			sFz[i] = null;
			sGroup[i] = null;
		}
		storeN = 0;
		Frozen f;
		while ((f = NEW_BOX.poll()) != null) {
			f.boxQueued = false;
		}
		while ((f = WAKE.poll()) != null) {
			f.wakeQueued = false;
		}
		SNAP.clear();
		snapEntityVersion = -1;
		snapLevel = null;
		sweptVersion = -1;
		frozenVersion++;
	}

	// leaving a world: nothing of it stays referenced
	public static void disconnected() {
		clearStore();
		storeLevel = null;
		GROUPS.clear();
		groupsLevel = null;
	}

	// LevelExtractor.extractVisibleEntities, right after beginFrame and before the entity loop
	public static void drawParked(net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ) {
		if (!hooked) {
			hooked = true;
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> disconnected());
		}
		if (storeN == 0 && WAKE.isEmpty()) {
			return;
		}
		try {
			if (net.minecraft.client.Minecraft.getInstance().level != storeLevel) {
				clearStore();
				return;
			}
			Frozen woken;
			while ((woken = WAKE.poll()) != null) {
				woken.wakeQueued = false;
				unpark(woken);
			}
			if (!OFFLOOP || failed || !on && !labelsOn) {
				wakeAll();
				return;
			}
			var level = net.minecraft.client.Minecraft.getInstance().level;
			int version = ENTITY_VERSION.get();
			if (version != sweptVersion) {
				// something joined or left: a parked display whose entity is gone is dropped
				sweptVersion = version;
				for (int i = storeN - 1; i >= 0; i--) {
					Frozen f = sFz[i];
					if (level.getEntity(f.entityId) != f.entity) {
						unpark(f);
					}
				}
			}
			updateBoxes();
			double scale = net.minecraft.world.entity.Entity.getViewScale() * 64.0;
			int n = storeN;
			TO_WAKE.clear();
			if (OFFLOOP_CHECK) {
				checkFrames++;
			}
			for (int i = 0; i < n; i++) {
				byte flag = sFlag[i];
				boolean block = (flag & BLOCK) != 0;
				if (block ? !on : !labelsOn) {
					TO_WAKE.add(sFz[i]);
					continue;
				}
				if (now >= sRefresh[i]) {
					// the periodic vanilla frame (the light is taken again): pre() sees the refresh time has come
					sFz[i].refreshAt = now;
					TO_WAKE.add(sFz[i]);
					continue;
				}
				// an entity changes on a game tick or when a packet is handled: looked at once per tick (staggered); riding (the
				// passenger list is another cache miss) every 8th time - a display that starts riding moves, which is seen at once
				boolean due = now >= sNext[i];
				if (due || OFFLOOP_CHECK) {
					Frozen f = sFz[i];
					var entity = f.entity;
					boolean riding = false;
					if (due) {
						sNext[i] = now + 50_000_000L;
						riding = (++sSamples[i] & 7) == 0;
					}
					boolean changed = entity.isRemoved() || entity.getX() != f.x || entity.getY() != f.y || entity.getZ() != f.z
							|| entity.getYRot() != f.yRot || entity.getXRot() != f.xRot || f.dirty;
					if (changed || riding && (entity.isPassenger() || entity.isVehicle())) {
						if (OFFLOOP_CHECK && !due) {
							checkStale++;
						}
						TO_WAKE.add(f);
						continue;
					}
				}
				int o = i * STRIDE;
				double dx = sD[o] - camX;
				double dy = sD[o + 1] - camY;
				double dz = sD[o + 2] - camZ;
				double range = sD[o + 9] * scale;
				boolean visible = dx * dx + dy * dy + dz * dz < range * range;
				if (visible) {
					Group g = tested(sGroup[i], frustum, sFz[i]);
					visible = g.section;
					if (visible && (flag & BOX) != 0) {
						if (g.frustum >= 0 || !g.sodium) {
							visible = false;
						} else if (g.frustum != FRUSTUM_INSIDE
								&& !inFrustum(sD[o + 3], sD[o + 4], sD[o + 5], sD[o + 6], sD[o + 7], sD[o + 8], frustum)) {
							visible = false;
						} else if ((flag & CULLED) == 0 && DisplayCulling.SODIUM
								&& !SodiumVisibility.boxVisible(sD[o + 3], sD[o + 4], sD[o + 5], sD[o + 6], sD[o + 7], sD[o + 8])) {
							visible = false;
						}
					}
				}
				if (OFFLOOP_CHECK && visible != visible(sFz[i], frustum, camX, camY, camZ)) {
					checkBadVisible++;
				}
				if (!visible) {
					if (OFFLOOP_CHECK) {
						checkHidden++;
					}
					continue;
				}
				Frozen f = sFz[i];
				boolean drawn;
				if (block) {
					if (f.live) {
						var display = f.entity;
						if (display.renderState() != f.localFor || !((Holder) display).velo$settled()) {
							liveLocal(f, display);
						}
						f.live = !((Holder) display).velo$settled() || pending(f, display);
					}
					drawn = GpuBlockDisplays.replay(f.mesh, f.local, f.light, f.x - camX, f.y - camY, f.z - camZ);
					if (drawn && PROFILE) {
						statFrozen++;
					}
				} else if (f.live) {
					drawn = drawLabel(f, f.entity, camX, camY, camZ);
					f.live = f.labelFor == null || f.entity != null && pending(f, f.entity);
				} else {
					drawn = drawLabelParked(f, camX, camY, camZ);
				}
				if (drawn) {
					if (OFFLOOP_CHECK) {
						checkDrawn++;
					}
				} else {
					TO_WAKE.add(f);
				}
			}
			for (int i = 0; i < TO_WAKE.size(); i++) {
				unpark(TO_WAKE.get(i));
			}
			if (PROFILE && OFFLOOP_CHECK && now - lastCheckLog > 10_000_000_000L) {
				lastCheckLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo static offloop check: parked {}, per frame drawn {} hidden {}, visibility mismatches {}, stale-at-skip {}",
						storeN, checkDrawn / Math.max(1, checkFrames), checkHidden / Math.max(1, checkFrames), checkBadVisible, checkStale);
				checkDrawn = 0;
				checkHidden = 0;
				checkFrames = 0;
			}
		} catch (Throwable t) {
			fail(t);
			wakeAll();
		}
	}

	private static long lastCheckLog;

	private static boolean inFrustum(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
			net.minecraft.client.renderer.culling.Frustum frustum) {
		if (frustum != planesOf || planesFrame != frame) {
			var access = (net.veloclient.velo.client.mixin.TurboFrustumAccessor) frustum;
			planes = access.velo$intersection();
			planesX = access.velo$camX();
			planesY = access.velo$camY();
			planesZ = access.velo$camZ();
			planesOf = frustum;
			planesFrame = frame;
		}
		return planes.testAab((float) (minX - planesX), (float) (minY - planesY), (float) (minZ - planesZ),
				(float) (maxX - planesX), (float) (maxY - planesY), (float) (maxZ - planesZ));
	}

	// drawLabel for a display that stands still: the pose state is constant (labelFor), its rotation is the recorded one
	private static boolean drawLabelParked(Frozen f, double camX, double camY, double camZ) {
		var billboard = f.billboard;
		float tx = (float) (f.x - camX), ty = (float) (f.y - camY), tz = (float) (f.z - camZ);
		org.joml.Matrix4f pose;
		if (billboard == net.minecraft.world.entity.Display.BillboardConstraints.FIXED) {
			pose = POSE.set(f.labelLocal);
			pose.setTranslation(pose.m30() + tx, pose.m31() + ty, pose.m32() + tz);
		} else if (billboard == net.minecraft.world.entity.Display.BillboardConstraints.CENTER) {
			if (centerFrame != frame) {
				var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
				CENTER_ROT.rotationYXZ((float) (-Math.PI / 180.0) * (camera.yRot() - 180f), (float) (Math.PI / 180.0) * -camera.xRot(), 0f);
				centerFrame = frame;
			}
			pose = POSE.set(CENTER_ROT).mul(f.labelLocal);
			pose.setTranslation(pose.m30() + tx, pose.m31() + ty, pose.m32() + tz);
		} else {
			var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
			boolean followYaw = billboard == net.minecraft.world.entity.Display.BillboardConstraints.VERTICAL;
			float yRot = followYaw ? camera.yRot() - 180f : f.yRot;
			float xRot = followYaw ? f.xRot : -camera.xRot();
			pose = POSE.translation(tx, ty, tz).rotateYXZ((float) (-Math.PI / 180.0) * yRot, (float) (Math.PI / 180.0) * xRot, 0f)
					.mul(f.labelLocal);
		}
		if (!GpuTextMeshes.drawFrozen(f.handle, pose, f.entityId)) {
			f.handle = null;
			f.record = true;
			return false;
		}
		if (PROFILE) {
			statLabels++;
		}
		return true;
	}

	// renderProfile census: which synced display data changes, on how many displays (animated server decorations)
	private static final int[] CHANGES = new int[32];
	private static final int[] WHY = new int[10];

	private static void why(boolean block, int reason) {
		if (PROFILE && !block) {
			WHY[reason]++;
		}
	}
	private static final java.util.IdentityHashMap<Object, Boolean> CHANGED_BLOCKS = new java.util.IdentityHashMap<>();
	private static final java.util.IdentityHashMap<Object, Boolean> CHANGED_LABELS = new java.util.IdentityHashMap<>();
	// per synced data id: the displays it changed on (how many distinct ones)
	@SuppressWarnings("unchecked")
	private static final java.util.IdentityHashMap<Object, Boolean>[] CHANGED_BY_ID = new java.util.IdentityHashMap[32];

	// Display.onSyncedDataUpdated: something the server sent changed - back to vanilla's path at the next frame.
	public static void changed(Object frozen, Object display, int id, Object value) {
		// a display's transformation and its interpolation (ids 8-14) are taken live every frame - not a change. Nor is
		// a value sent again unchanged: hologram plugins re-send a display's whole data with every animation step
		// (the client calls onSyncedDataUpdated for each received value, equal or not)
		if (frozen instanceof Frozen f) {
			if (id >= TRANSFORM_FIRST_ID && id <= TRANSFORM_LAST_ID) {
				f.live = true; // a parked display's transformation may animate: its pose is taken live until it settles again
				f.liveTick = ((net.minecraft.world.entity.Entity) display).tickCount;
				if (f.parked && !f.boxQueued) {
					f.boxQueued = true;
					NEW_BOX.add(f);
				}
			} else if (!sameValue(f, id, value)) {
				f.dirty = true;
				wake(f);
			}
		}
		if (PROFILE && f(display)) {
			int slot = Math.min(id, CHANGES.length - 1);
			CHANGES[slot]++;
			if (CHANGED_BY_ID[slot] == null) {
				CHANGED_BY_ID[slot] = new java.util.IdentityHashMap<>();
			}
			CHANGED_BY_ID[slot].put(display, Boolean.TRUE);
			(display instanceof net.minecraft.world.entity.Display.TextDisplay ? CHANGED_LABELS : CHANGED_BLOCKS).put(display, Boolean.TRUE);
		}
	}

	// Display's synced data ids 8 (interpolation start) .. 14 (right rotation): Entity defines 0-7
	private static final int TRANSFORM_FIRST_ID = 8;
	private static final int TRANSFORM_LAST_ID = 14;

	// TextDisplay's synced data: 23 text, 24 line width, 25 background, 27 flags
	private static boolean sameValue(Frozen f, int id, Object value) {
		return switch (id) {
			case 23 -> f.label ? value != null && value.equals(f.text) : value == f.blockState;
			case 24 -> f.label && value instanceof Integer i && i == f.lineWidth;
			case 25 -> f.label && value instanceof Integer i && i == f.bgValue;
			case 27 -> f.label && value instanceof Byte b && b == f.flags;
			default -> false;
		};
	}

	private static boolean sameBlock(Frozen f, net.minecraft.world.entity.Display display) {
		var sub = ((net.minecraft.world.entity.Display.BlockDisplay) display).blockRenderState();
		var state = display.renderState();
		return sub != null && state != null && sub.blockState() == f.blockState && state.brightnessOverride() == f.brightness
				&& state.billboardConstraints() == f.billboard;
	}

	// a block display's pose this frame without the camera offset (vanilla's: fixed billboard rotation, the transformation
	// at this frame's interpolation progress, the recorded block-local part)
	private static void liveLocal(Frozen f, net.minecraft.world.entity.Display display) {
		var state = display.renderState();
		float progress = display.calculateInterpolationProgress(partialTick);
		org.joml.Matrix4f m = POSE.rotationYXZ((float) (-Math.PI / 180.0) * display.getYRot(partialTick),
				(float) (Math.PI / 180.0) * display.getXRot(partialTick), 0f)
				.mul(state.transformation().get(progress).getMatrix()).mul(f.blockInner);
		float[] l = f.local;
		l[0] = m.m00();
		l[1] = m.m10();
		l[2] = m.m20();
		l[3] = m.m30();
		l[4] = m.m01();
		l[5] = m.m11();
		l[6] = m.m21();
		l[7] = m.m31();
		l[8] = m.m02();
		l[9] = m.m12();
		l[10] = m.m22();
		l[11] = m.m32();
		// a pose from the middle of an animation is never kept: worked out once more when it has settled (its end pose)
		f.localFor = ((Holder) display).velo$settled() ? state : null;
	}

	// transformation data arrived and the display has not ticked since: several frames can pass before Display.tick applies it
	private static boolean pending(Frozen f, net.minecraft.world.entity.Display display) {
		return f.liveTick == display.tickCount;
	}

	// Display.setPos (packets, interpolation steps): a parked display that moves or turns goes back to the loop at the next
	// frame, so the parts of one build start moving together instead of up to 50 ms apart
	public static void moved(Object frozen, net.minecraft.world.entity.Display display) {
		if (frozen instanceof Frozen f && f.parked && (display.getInterpolation().hasActiveInterpolation()
				|| display.getX() != f.x || display.getY() != f.y || display.getZ() != f.z
				|| display.getYRot() != f.yRot || display.getXRot() != f.xRot)) {
			wake(f);
		}
	}

	private static boolean sameLabel(Frozen f, net.minecraft.world.entity.Display display) {
		var text = ((net.minecraft.world.entity.Display.TextDisplay) display).textRenderState();
		var state = display.renderState();
		if (text == null || state == null) {
			return false;
		}
		var t = text.text();
		if (t != f.text) {
			if (!java.util.Objects.equals(t, f.text)) {
				return false;
			}
			f.text = t; // the same text resent: compare by identity from now on (a deep component compare every frame otherwise)
		}
		return text.lineWidth() == f.lineWidth && text.flags() == f.flags
				&& text.backgroundColor().get(1f) == f.bgValue && text.textOpacity().get(1f) == f.opacityValue
				&& state.brightnessOverride() == f.brightness && state.billboardConstraints() == f.billboard;
	}

	private static boolean f(Object display) {
		return display instanceof net.minecraft.world.entity.Display.TextDisplay || display instanceof net.minecraft.world.entity.Display.BlockDisplay;
	}

	private static Object subState(net.minecraft.world.entity.Display display) {
		return display instanceof net.minecraft.world.entity.Display.BlockDisplay b ? b.blockRenderState()
				: display instanceof net.minecraft.world.entity.Display.TextDisplay t ? t.textRenderState() : null;
	}

	private static void restart(Frozen f, net.minecraft.world.entity.Display display) {
		var state = display.renderState();
		f.renderState = state;
		f.subState = subState(display);
		f.x = display.getX();
		f.y = display.getY();
		f.z = display.getZ();
		f.since = now;
		f.sinceFrame = frame;
		f.settle = SETTLE_NANOS;
		f.labelFor = null;
		f.mesh = null;
		f.lines = null;
		f.handle = null;
		f.tries = 0;
		f.visReady = false;
		f.dirty = false;
		f.label = !(display instanceof net.minecraft.world.entity.Display.BlockDisplay);
		f.localFor = null;
		if (!f.label) {
			var sub = ((net.minecraft.world.entity.Display.BlockDisplay) display).blockRenderState();
			f.blockState = sub == null ? null : sub.blockState();
			f.brightness = state == null ? 0 : state.brightnessOverride();
			if (sub == null) {
				state = null;
			}
		}
		f.yRot = display.getYRot();
		f.xRot = display.getXRot();
		var billboard = state == null ? null : state.billboardConstraints();
		if (f.label && state != null) {
			var text = ((net.minecraft.world.entity.Display.TextDisplay) display).textRenderState();
			if (text == null) {
				state = null;
			} else {
				long settle = SETTLE_NANOS;
				if (f.text != null && !java.util.Objects.equals(text.text(), f.text)) {
					if (now - f.labelChangedAt >= LABEL_GAP_NANOS) {
						settle = LABEL_SETTLE_NANOS;
					}
					f.labelChangedAt = now;
				}
				f.settle = settle;
				f.text = text.text();
				f.lineWidth = text.lineWidth();
				f.flags = text.flags();
				f.bgValue = text.backgroundColor().get(1f);
				f.opacityValue = text.textOpacity().get(1f);
				f.brightness = state.brightnessOverride();
			}
		}
		f.billboard = billboard;
		f.eligible = state != null && state.shadowRadius().get(1f) <= 0f
				&& (billboard == net.minecraft.world.entity.Display.BillboardConstraints.FIXED || f.label && billboard != null);
	}

	// The vanilla visibility test's inputs, while nothing changes (re-taken on every refresh frame).
	private static void keepVisibility(Frozen f, net.minecraft.world.entity.Display display) {
		f.viewRange = ((Holder) display).velo$viewRange();
		f.culled = display.affectedByCulling();
		if (f.culled) {
			*///?}
			//? if >=26.3 {
			/*var box = display.getInterpolatedBoundingBo\u0078(partialTick).inflate(0.5);
			*///?} else if >=26.2 {
			/*var box = display.getBoundingBoxForCulling().inflate(0.5);
			*///?}
			//? if >=26.2 {
			/*			if (box.hasNaN() || box.getSize() == 0.0) {
				box = new net.minecraft.world.phys.AABB(f.x - 2.0, f.y - 2.0, f.z - 2.0, f.x + 2.0, f.y + 2.0, f.z + 2.0);
			}
			f.box = box;
		} else {
			// Velo display culling's generous box for displays without a culling size (null: never skipped)
			f.box = DisplayCulling.ON && PerformanceBoostModule.turbo ? DisplayCulling.sphereBox(display) : null;
		}
		f.blockPos = display.blockPosition();
		f.outsideBuild = display.level().isOutsideBuildHeight(f.blockPos.getY());
		f.group = group(f);
		f.boxFor = display.renderState();
		f.visReady = true;
	}

	// Frozen displays by chunk section: one frustum test of the members' boxes together and one section test per frame
	// (a spawn has hundreds of displays in a few sections). The union only grows - a member that left keeps it large,
	// which only means its members get tested one by one.
	static final class Group {
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		boolean outsideBuild;
		long frame = -1;
		int frustum; // FrustumIntersection: INSIDE -2, INTERSECT -1, else outside
		boolean section;
		boolean sodium; // with Sodium: false when all sections the members' boxes touch are hidden this frame
	}

	private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Group> GROUPS = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
	private static Object groupsLevel;

	private static Group group(Frozen f) {
		var level = net.minecraft.client.Minecraft.getInstance().level;
		if (level != groupsLevel) {
			GROUPS.clear();
			groupsLevel = level;
		}
		long key = net.minecraft.core.SectionPos.asLong(f.blockPos);
		Group g = GROUPS.get(key);
		if (g == null) {
			g = new Group();
			g.outsideBuild = f.outsideBuild;
			GROUPS.put(key, g);
		}
		if (f.box != null) {
			// whole blocks around the box: larger is safe (outside stays outside, inside stays inside)
			g.minX = Math.min(g.minX, net.minecraft.util.Mth.floor(f.box.minX) - 1);
			g.minY = Math.min(g.minY, net.minecraft.util.Mth.floor(f.box.minY) - 1);
			g.minZ = Math.min(g.minZ, net.minecraft.util.Mth.floor(f.box.minZ) - 1);
			g.maxX = Math.max(g.maxX, net.minecraft.util.Mth.floor(f.box.maxX) + 1);
			g.maxY = Math.max(g.maxY, net.minecraft.util.Mth.floor(f.box.maxY) + 1);
			g.maxZ = Math.max(g.maxZ, net.minecraft.util.Mth.floor(f.box.maxZ) + 1);
		}
		return g;
	}

	private static final int FRUSTUM_INSIDE = -2;
	private static final int FRUSTUM_INTERSECT = -1;

	private static Group tested(Group g, net.minecraft.client.renderer.culling.Frustum frustum, Frozen member) {
		if (g.frame != frame) {
			g.frame = frame;
			g.frustum = g.minX > g.maxX ? FRUSTUM_INTERSECT
					: frustum.cubeInFrustum(new net.minecraft.world.level.levelgen.structure.BoundingBox(g.minX, g.minY, g.minZ, g.maxX, g.maxY, g.maxZ));
			*///?}
			//? if >=26.3 {
			/*g.section = g.outsideBuild || net.minecraft.client.Minecraft.getInstance().levelRenderer.isSectionCompiledAndVisible(member.blockPos, sectionFade);
			*///?} else if >=26.2 {
			/*g.section = g.outsideBuild || net.minecraft.client.Minecraft.getInstance().levelRenderer.isSectionCompiledAndVisible(member.blockPos);
			*///?}
			//? if >=26.2 {
			/*			g.sodium = g.frustum >= 0 || g.minX > g.maxX || !DisplayCulling.SODIUM
					|| SodiumVisibility.boxVisible(g.minX, g.minY, g.minZ, g.maxX, g.maxY, g.maxZ);
		}
		return g;
	}

	// Frustum.isVisible as a yes / no: JOML's testAab stops at the first plane the box is behind (vanilla's intersectAab
	// works out inside vs intersecting too). The frustum's planes and camera offset are taken once a frame.
	private static net.minecraft.client.renderer.culling.Frustum planesOf;
	private static long planesFrame = -1;
	private static org.joml.FrustumIntersection planes;
	private static double planesX, planesY, planesZ;

	private static boolean inFrustum(net.minecraft.world.phys.AABB box, net.minecraft.client.renderer.culling.Frustum frustum) {
		if (frustum != planesOf || planesFrame != frame) {
			var access = (net.veloclient.velo.client.mixin.TurboFrustumAccessor) frustum;
			planes = access.velo$intersection();
			planesX = access.velo$camX();
			planesY = access.velo$camY();
			planesZ = access.velo$camZ();
			planesOf = frustum;
			planesFrame = frame;
		}
		return planes.testAab((float) (box.minX - planesX), (float) (box.minY - planesY), (float) (box.minZ - planesZ),
				(float) (box.maxX - planesX), (float) (box.maxY - planesY), (float) (box.maxZ - planesZ));
	}

	// LevelExtractor.isEntityVisible for a frozen display (passengers / vehicles never freeze)
	private static boolean visible(Frozen f, net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ) {
		double dx = f.x - camX;
		double dy = f.y - camY;
		double dz = f.z - camZ;
		double range = f.viewRange * 64.0 * net.minecraft.world.entity.Entity.getViewScale();
		if (dx * dx + dy * dy + dz * dz >= range * range) {
			return false;
		}
		Group g = tested(f.group, frustum, f);
		if (!g.section) {
			return false;
		}
		if (f.box != null) {
			// the members' boxes together: all outside, all inside - or each one on its own
			if (g.frustum >= 0 || !g.sodium) {
				return false;
			}
			if (g.frustum != FRUSTUM_INSIDE && !inFrustum(f.box, frustum)) {
				return false;
			}
			// Velo display culling's box (no culling size): Sodium's hidden sections too
			return f.culled || !DisplayCulling.SODIUM || SodiumVisibility.boxVisible(f.box.minX, f.box.minY, f.box.minZ, f.box.maxX, f.box.maxY, f.box.maxZ);
		}
		return true;
	}

	private static boolean labelReady(Frozen f) {
		if (f.lines == null || f.recordedFrame < f.sinceFrame) {
			f.record = true;
			why(false, 6);
			return false;
		}
		if (f.handle == null) {
			f.handle = GpuTextMeshes.resolve(f.lines, f.bgType, f.bg, f.bgColor, f.bgLight);
			if (f.handle == null) {
				why(false, 7);
				// its lines get their mesh once vanilla drew them two frames in a row. No mesh after 40 tries (the mesh cap,
				// a skin being reloaded): vanilla's for another settle period, then it tries again
				if (++f.tries > 40) {
					f.tries = 0;
					f.since = now;
					f.sinceFrame = frame;
				}
				f.record = true;
				return false;
			}
		}
		return true;
	}

	// vanilla's pose for the display this frame (DisplayRenderer.submit): camera offset, billboard, the transformation at
	// this frame's interpolation progress - then the recorded text-local part
	// the camera-facing rotation of CENTER billboards, the same for every label in a frame
	private static final org.joml.Matrix4f CENTER_ROT = new org.joml.Matrix4f();
	private static long centerFrame = -1;

	private static void prepLabel(Frozen f, net.minecraft.world.entity.Display display, net.minecraft.world.entity.Display.RenderState state) {
		if (state != f.labelFor) {
			boolean fixed = f.billboard == net.minecraft.world.entity.Display.BillboardConstraints.FIXED;
			var interpolator = state.transformation();
			f.labelLocal.set(interpolator.get(display.calculateInterpolationProgress(partialTick)).getMatrix()).mul(f.inner);
			if (fixed) {
				// the display's own rotation: constant while frozen (a new rotation restarts it)
				f.labelLocal.set(POSE.rotationYXZ((float) (-Math.PI / 180.0) * display.getYRot(partialTick),
						(float) (Math.PI / 180.0) * display.getXRot(partialTick), 0f).mul(f.labelLocal));
			}
			// vanilla's interpolating transformation is a record; a constant one a lambda - kept until the state changes
			f.labelFor = interpolator.getClass().isRecord() ? null : state;
		}
	}

	private static boolean drawLabel(Frozen f, net.minecraft.world.entity.Display display, double camX, double camY, double camZ) {
		var state = display.renderState();
		if (state == null) {
			return false;
		}
		var billboard = f.billboard;
		boolean fixed = billboard == net.minecraft.world.entity.Display.BillboardConstraints.FIXED;
		prepLabel(f, display, state);
		float tx = (float) (f.x - camX), ty = (float) (f.y - camY), tz = (float) (f.z - camZ);
		org.joml.Matrix4f pose;
		if (fixed) {
			pose = POSE.set(f.labelLocal);
			pose.setTranslation(pose.m30() + tx, pose.m31() + ty, pose.m32() + tz);
		} else if (billboard == net.minecraft.world.entity.Display.BillboardConstraints.CENTER) {
			// DisplayRenderer.calculateOrientation: yaw - 180 and the negated pitch of the camera
			if (centerFrame != frame) {
				var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
				CENTER_ROT.rotationYXZ((float) (-Math.PI / 180.0) * (camera.yRot() - 180f), (float) (Math.PI / 180.0) * -camera.xRot(), 0f);
				centerFrame = frame;
			}
			pose = POSE.set(CENTER_ROT).mul(f.labelLocal);
			pose.setTranslation(pose.m30() + tx, pose.m31() + ty, pose.m32() + tz);
		} else {
			// VERTICAL / HORIZONTAL: one axis follows the camera, the other is the display's
			var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
			boolean followYaw = billboard == net.minecraft.world.entity.Display.BillboardConstraints.VERTICAL;
			float yRot = followYaw ? camera.yRot() - 180f : display.getYRot(partialTick);
			float xRot = followYaw ? display.getXRot(partialTick) : -camera.xRot();
			pose = POSE.translation(tx, ty, tz).rotateYXZ((float) (-Math.PI / 180.0) * yRot, (float) (Math.PI / 180.0) * xRot, 0f)
					.mul(f.labelLocal);
		}
		if (!GpuTextMeshes.drawFrozen(f.handle, pose, f.entityId)) {
			f.handle = null;
			f.record = true;
			return false;
		}
		if (PROFILE) {
			statLabels++;
		}
		return true;
	}

	// ---------------------------------------------------------------- recording a block display (GpuBlockDisplays.submit)

	// GpuBlockDisplays.submit recorded this display's instance (pose m, written camera-relative with offset dx/dy/dz).
	public static void recorded(Object frozen, Object mesh, org.joml.Matrix4f m, int light, double dx, double dy, double dz,
			net.minecraft.client.renderer.entity.state.DisplayEntityRenderState state) {
		if (!(frozen instanceof Frozen f) || state.renderState == null) {
			return;
		}
		// block-local = (rotation * transformation at the recorded progress)^-1 * the pose without the camera offset
		org.joml.Matrix4f local = f.blockInner.set(m);
		local.m30(m.m30() - (float) dx).m31(m.m31() - (float) dy).m32(m.m32() - (float) dz);
		org.joml.Matrix4f display = RECORD.rotationYXZ((float) (-Math.PI / 180.0) * state.entityYRot, (float) (Math.PI / 180.0) * state.entityXRot, 0f)
				.mul(state.renderState.transformation().get(state.interpolationProgress).getMatrix());
		display.invert().mul(local, f.blockInner);
		if (!f.blockInner.isFinite()) {
			f.eligible = false; // scaled to nothing
			return;
		}
		f.localFor = null; // local[] from the live transformation at the next frame
		f.light = light;
		f.mesh = mesh;
		f.recordedFrame = frame;
	}

	// ---------------------------------------------------------------- recording a text display (TextDisplayRenderer.submitInner)

	private static Frozen current;
	private static final com.mojang.blaze3d.vertex.PoseStack.Pose IDENTITY_POSE = new com.mojang.blaze3d.vertex.PoseStack().last();

	// a silent refresh frame (Frozen.silent) is being recorded: vanilla's text and background submits are skipped
	private static boolean suppress;
	private static Object[] silentLines;
	private static Object silentHandle;
	private static Object silentBgType;
	private static final int[] silentBg = new int[2];

	public static boolean suppressed() {
		return suppress;
	}

	public static void labelBegin(Object frozen, org.joml.Matrix4f pose) {
		current = null;
		suppress = false;
		if (!(frozen instanceof Frozen f) || !f.record || !labelsOn) {
			return;
		}
		if (f.silent) {
			f.silent = false;
			// vanilla's pose here is the one drawLabel works out: camera offset, billboard, transformation
			suppress = f.handle != null && GpuTextMeshes.drawFrozen(f.handle, POSE.set(pose).mul(f.inner), f.entityId);
			silentLines = suppress ? f.lines : null;
			silentHandle = suppress ? f.handle : null;
			silentBgType = f.bgType;
			silentBg[0] = f.bgColor;
			silentBg[1] = f.bgLight;
		}
		f.p0.set(pose);
		if (f.lineList == null) {
			f.lineList = new java.util.ArrayList<>(4);
		}
		f.lineList.clear();
		f.textPose = null;
		f.bgType = null;
		f.bad = false;
		current = f;
	}

	*///?}
	//? if >=26.3 {
	/*// 26.3: the background is a text submit of its own (Font.prepareBackground)
	public static void labelBackground(org.joml.Matrix4f pose, float x0, float y0, float x1, float y1, int color,
			net.minecraft.client.gui.Font.DisplayMode mode, int light) {
		Frozen f = current;
		if (f == null) {
			return;
		}
		samePose(f, pose);
		if (f.bgType != null) {
			f.bad = true;
			return;
		}
		f.bgType = mode;
		f.bg[0] = x0;
		f.bg[1] = y0;
		f.bg[2] = x1;
		f.bg[3] = y1;
		f.bg[4] = 0f;
		f.bgColor = color;
		f.bgLight = light;
	}
	*///?} else if >=26.2 {
	/*	public static void labelBackground(org.joml.Matrix4f pose, net.minecraft.client.renderer.rendertype.RenderType type,
			net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer renderer) {
		Frozen f = current;
		if (f == null) {
			return;
		}
		samePose(f, pose);
		QuadRecorder q = QUAD;
		q.n = 0;
		renderer.render(IDENTITY_POSE, q);
		// vanilla's quad: (x0,y0) (x0,y1) (x1,y1) (x1,y0), one z, one colour and light
		if (q.n != 4 || q.xyz[0] != q.xyz[3] || q.xyz[7] != q.xyz[4] || q.xyz[6] != q.xyz[9] || q.xyz[10] != q.xyz[1]
				|| q.color[0] != q.color[3] || q.light[0] != q.light[3]) {
			f.bad = true;
			return;
		}
		f.bgType = type;
		f.bg[0] = q.xyz[0];
		f.bg[1] = q.xyz[1];
		f.bg[2] = q.xyz[6];
		f.bg[3] = q.xyz[7];
		f.bg[4] = q.xyz[2];
		f.bgColor = q.color[0];
		f.bgLight = q.light[0];
	}

	*///?}
	//? if >=26.2 {
	/*	public static void labelLine(org.joml.Matrix4f pose, float x, float y, net.minecraft.util.FormattedCharSequence string, boolean shadow,
			net.minecraft.client.gui.Font.DisplayMode mode, int light, int color, int background, int outline) {
		Frozen f = current;
		if (f == null) {
			return;
		}
		if (outline != 0) {
			f.bad = true;
		}
		samePose(f, pose);
		f.lineList.add(GpuTextMeshes.line(string, x, y, color, shadow, mode, light, background));
	}

	private static void samePose(Frozen f, org.joml.Matrix4f pose) {
		if (f.textPose == null) {
			f.textPose = new org.joml.Matrix4f(pose);
		} else if (!f.textPose.equals(pose)) {
			f.bad = true;
		}
	}

	public static void labelEnd() {
		Frozen f = current;
		current = null;
		suppress = false;
		Object keep = silentHandle;
		silentHandle = null;
		try {
			labelEnd(f, keep);
		} finally {
			silentLines = null;
		}
	}

	private static void labelEnd(Frozen f, Object silentHandle) {
		if (f == null) {
			return;
		}
		f.record = false;
		if (f.textPose == null) {
			why(false, 9);
			f.lines = null; // nothing drawn this frame (empty text): stays vanilla's
			f.eligible = false;
			return;
		}
		if (f.bad) {
			why(false, 8);
			f.lines = null;
			f.eligible = false;
			return;
		}
		// the text-local part of the pose (rotate, scale, line offsets): what follows the display's own pose
		var inner = f.inner.set(f.p0).invert().mul(f.textPose);
		if (!inner.isFinite()) {
			f.lines = null;
			f.eligible = false; // a transformation that scales to zero: nothing to undo
			return;
		}
		Object[] lines = f.lineList.toArray();
		// a silent refresh that found the same lines (light included): the mesh stays, no vanilla frame to get a new one
		boolean same = silentHandle != null && f.bgType == silentBgType && java.util.Arrays.equals(lines, silentLines)
				&& f.bgColor == silentBg[0] && f.bgLight == silentBg[1];
		f.lines = lines;
		f.labelFor = null;
		f.handle = same ? silentHandle : null;
		f.recordedFrame = frame;
	}

	*///?}
	//? if >=26.2 && <26.3 {
	/*	// what a background quad's renderer writes (identity pose: vanilla's own coordinates)
	private static final class QuadRecorder implements com.mojang.blaze3d.vertex.VertexConsumer {
		final float[] xyz = new float[12];
		final int[] color = new int[4];
		final int[] light = new int[4];
		int n;

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float x, float y, float z) {
			if (n < 4) {
				xyz[n * 3] = x;
				xyz[n * 3 + 1] = y;
				xyz[n * 3 + 2] = z;
			}
			n++;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) {
			return setColor(a << 24 | r << 16 | g << 8 | b);
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setColor(int argb) {
			if (n >= 1 && n <= 4) {
				color[n - 1] = argb;
			}
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setUv(float u, float v) {
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int u, int v) {
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int u, int v) {
			if (n >= 1 && n <= 4) {
				light[n - 1] = u & 0xFFFF | v << 16;
			}
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float x, float y, float z) {
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setLineWidth(float width) {
			return this;
		}
	}

	private static final QuadRecorder QUAD = new QuadRecorder();

	*///?}
	//? if >=26.2 {
	/*	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("static displays", t);
			on = false;
			labelsOn = false;
			current = null;
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] static displays failed - back to the normal path for this session", t);
		}
	}
	*///?}
	//? if >=1.21.11 && <26.1 {
	// 1.21.11 (Yarn): vanilla's own visibility test (WorldRenderer.fillEntityRenderStates: EntityRenderManager.shouldRender
	// and the section check) still decides for every frozen display; one that passes it is drawn by Velo and vanilla skips
	// it. Text displays: GPU text meshes. Block displays (any billboard): an instance of GpuBlockDisplays' mesh of the
	// block, recorded at the level's entity dispatch. The display's pose is vanilla's, step by step (bit for bit).
	private static final long SETTLE_NANOS = 2_000_000_000L;
	private static final long REFRESH_NANOS = 2_000_000_000L;
	private static final long LABEL_GAP_NANOS = 400_000_000L;
	private static final long LABEL_SETTLE_NANOS = 150_000_000L;
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");

	public static final class Frozen {
		Object renderState;
		double x;
		double y;
		double z;
		float yaw;
		float pitch;
		boolean eligible;
		long since;
		long settle = SETTLE_NANOS;
		long labelChangedAt;
		int sinceFrame;
		long refreshAt;
		int recordedFrame = -1;
		int entityId;
		volatile boolean dirty;
		net.minecraft.entity.decoration.DisplayEntity.BillboardMode billboard;
		// block displays: the block and the light vanilla's last frame of it submitted
		boolean block;
		Object blockState;
		int blockLight;
		// vanilla's next frame of it is recorded (lines, background, pose), then resolved into GPU text meshes
		boolean record;
		boolean bad;
		int tries;
		java.util.ArrayList<Object> lineList;
		Object[] lines;
		org.joml.Matrix4f textPose;
		final org.joml.Matrix4f inner = new org.joml.Matrix4f();
		final org.joml.Matrix4f p0 = new org.joml.Matrix4f();
		// vanilla's text-local steps (rotate, scale, translate by the block's size) reproduce the recorded pose: they are
		// replayed on this frame's display pose (bit for bit vanilla's) instead of multiplying by inner
		boolean exact;
		float shiftX;
		float shiftY;
		float recordShiftX;
		float recordShiftY;
		net.minecraft.client.render.RenderLayer bgLayer;
		final float[] bg = new float[5];
		int bgColor;
		int bgLight;
		Object handle;
		// what is baked into the meshes (the transformation is not - it's taken live every frame)
		Object text;
		int lineWidth;
		byte flags;
		int bgValue;
		int opacityValue;
		int brightness;
		// a refresh frame of a meshed label: vanilla's pass records it (the light) but submits nothing - Velo draws the
		// mesh with vanilla's own pose, so the label never switches path for that one frame (a blink every ~2 s)
		boolean silent;
	}

	private static volatile boolean failed;
	private static boolean labelsOn;
	private static boolean blocksOn;
	private static int statBlocks;
	private static int frame;
	private static long now;
	private static float partialTick;
	private static int statLabels;
	private static int statSeen;
	private static int statFrames;
	private static long lastLog;
	private static final org.joml.Matrix4f POSE = new org.joml.Matrix4f();
	private static final org.joml.Quaternionf ROTATION = new org.joml.Quaternionf();
	private static final int[] WHY = new int[10];

	// WorldRenderer.fillEntityRenderStates HEAD
	public static void beginFrame(Object dispatcher) {
		frame++;
		now = System.nanoTime();
		boolean base = !KILL && !failed && PerformanceBoostModule.turbo && !net.veloclient.velo.client.modules.rendering.VeloShadersModule.active();
		labelsOn = base && GpuTextMeshes.ON && GpuTextMeshes.frozenUsable();
		blocksOn = base && GpuBlockDisplays.active();
		frozenDispatcher = dispatcher;
		if (!BLOCKS.isEmpty()) {
			BLOCKS.clear(); // not drawn last frame (no entity dispatch)
		}
		partialTick = net.minecraft.client.MinecraftClient.getInstance().getRenderTickCounter().getTickProgress(true);
		GpuTextMeshes.newFrozenFrame(dispatcher);
		if (PROFILE) {
			statFrames++;
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo static displays: {} block + {} text of {} displays frozen per frame, on {} / {}",
						statBlocks / Math.max(1, statFrames), statLabels / Math.max(1, statFrames), statSeen / Math.max(1, statFrames), blocksOn, labelsOn);
				net.veloclient.velo.VeloClient.LOGGER.info("Velo static displays: text held back by dirty/moved/label/wait/notReady/vanillaDraw/noLines/noMesh/bad/empty {}",
						java.util.Arrays.toString(WHY));
				java.util.Arrays.fill(WHY, 0);
				statLabels = 0;
				statBlocks = 0;
				statSeen = 0;
				statFrames = 0;
			}
		}
	}

	private static void why(int reason) {
		if (PROFILE) {
			WHY[reason]++;
		}
	}

	// Before vanilla's visibility test of an entity: true - a frozen display Velo draws if vanilla finds it visible.
	public static boolean frozen(net.minecraft.entity.Entity entity) {
		if (!(entity instanceof net.minecraft.entity.decoration.DisplayEntity display) || !(entity instanceof Holder holder)) {
			return false;
		}
		boolean block = display instanceof net.minecraft.entity.decoration.DisplayEntity.BlockDisplayEntity;
		if (block ? !blocksOn : !labelsOn || !(display instanceof net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity)) {
			return false;
		}
		try {
			if (PROFILE) {
				statSeen++;
			}
			Frozen f = (Frozen) holder.velo$frozen();
			if (f == null) {
				f = new Frozen();
				f.entityId = display.getId();
				holder.velo$setFrozen(f);
				restart(f, display);
				return false;
			}
			// any synced data change marked it dirty (DisplayEntity.onTrackedDataSet)
			if (f.dirty || display.getX() != f.x || display.getY() != f.y || display.getZ() != f.z
					|| display.getYaw() != f.yaw || display.getPitch() != f.pitch) {
				why(f.dirty ? 0 : 1);
				restart(f, display);
				return false;
			}
			// vanilla rebuilds the render state and the text data together (DisplayEntity.tick): the same render state
			// object means nothing to compare
			var renderState = display.getRenderState();
			if (renderState != f.renderState) {
				if ((block ? !sameBlock(f, display) : !sameLabel(f, (net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity) display)) || !f.eligible) {
					why(2);
					restart(f, display);
					return false;
				}
				f.renderState = renderState;
			}
			// the transformation may animate (drawn live)
			if (!f.eligible || display.lastX != f.x || display.lastY != f.y || display.lastZ != f.z
					|| display.isGlowing() || display.hasVehicle() || display.hasPassengers() || display.isCustomNameVisible()
					|| display.isInterpolating()) {
				why(3);
				f.since = now;
				f.sinceFrame = frame;
				return false;
			}
			if (now - f.since < f.settle) {
				return false; // vanilla draws it
			}
			if (now >= f.refreshAt) {
				// one vanilla frame now and then: the light is taken again
				f.refreshAt = now + REFRESH_NANOS + (spot(display) & 63) * 16_000_000L;
				f.record = true;
				f.silent = !block && f.handle != null && f.lines != null;
				return false;
			}
			if (block ? !blockReady(f) : !labelReady(f)) {
				why(4);
				return false;
			}
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// A frozen display vanilla found visible: drawn by Velo (true; vanilla skips it) or handed back to vanilla (false).
	public static boolean draw(net.minecraft.entity.Entity entity, double camX, double camY, double camZ) {
		try {
			if (!(entity instanceof net.minecraft.entity.decoration.DisplayEntity display) || !(((Holder) entity).velo$frozen() instanceof Frozen f)) {
				return false;
			}
			boolean drawn = drawDisplay(f, display, camX, camY, camZ);
			if (!drawn) {
				why(5);
			} else if (PROFILE) {
				if (f.block) {
					statBlocks++;
				} else {
					statLabels++;
				}
			}
			return drawn;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// DisplayEntity.onTrackedDataSet: something the server sent changed - back to vanilla's path at the next frame.
	public static void changed(Object frozen, Object display, int id, Object value) {
		// a display's transformation and its interpolation (ids 8-14) are taken live every frame - not a change. Nor is
		// a value sent again unchanged (hologram plugins re-send a display's whole data with every animation step)
		if (frozen instanceof Frozen f && !(id >= TRANSFORM_FIRST_ID && id <= TRANSFORM_LAST_ID || sameValue(f, id, value))) {
			f.dirty = true;
		}
	}

	// DisplayEntity's tracked data ids 8 (interpolation start) .. 14 (right rotation): Entity defines 0-7
	private static final int TRANSFORM_FIRST_ID = 8;
	private static final int TRANSFORM_LAST_ID = 14;

	// TextDisplayEntity's tracked data: 23 text, 24 line width, 25 background, 27 flags; BlockDisplayEntity's: 23 block
	private static boolean sameValue(Frozen f, int id, Object value) {
		if (f.block) {
			return id == 23 && value == f.blockState;
		}
		return switch (id) {
			case 23 -> value != null && value.equals(f.text);
			case 24 -> value instanceof Integer i && i == f.lineWidth;
			case 25 -> value instanceof Integer i && i == f.bgValue;
			case 27 -> value instanceof Byte b && b == f.flags;
			default -> false;
		};
	}

	private static boolean sameLabel(Frozen f, net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity display) {
		var text = display.getData();
		var state = display.getRenderState();
		if (text == null || state == null) {
			return false;
		}
		var t = text.text();
		if (t != f.text) {
			if (!java.util.Objects.equals(t, f.text)) {
				return false;
			}
			f.text = t; // the same text resent: compared by identity from now on
		}
		return text.lineWidth() == f.lineWidth && text.flags() == f.flags
				&& text.backgroundColor().lerp(1f) == f.bgValue && text.textOpacity().lerp(1f) == f.opacityValue
				&& state.brightnessOverride() == f.brightness && state.billboardConstraints() == f.billboard;
	}

	private static boolean sameBlock(Frozen f, net.minecraft.entity.decoration.DisplayEntity display) {
		var data = ((net.minecraft.entity.decoration.DisplayEntity.BlockDisplayEntity) display).getData();
		var state = display.getRenderState();
		return data != null && state != null && data.blockState() == f.blockState && state.brightnessOverride() == f.brightness
				&& state.billboardConstraints() == f.billboard;
	}

	private static void restart(Frozen f, net.minecraft.entity.decoration.DisplayEntity display) {
		var state = display.getRenderState();
		f.renderState = state;
		f.x = display.getX();
		f.y = display.getY();
		f.z = display.getZ();
		f.yaw = display.getYaw();
		f.pitch = display.getPitch();
		f.since = now;
		f.sinceFrame = frame;
		f.settle = SETTLE_NANOS;
		f.lines = null;
		f.handle = null;
		f.tries = 0;
		f.dirty = false;
		f.block = display instanceof net.minecraft.entity.decoration.DisplayEntity.BlockDisplayEntity;
		if (f.block) {
			var data = ((net.minecraft.entity.decoration.DisplayEntity.BlockDisplayEntity) display).getData();
			f.blockState = data == null ? null : data.blockState();
			f.brightness = state == null ? 0 : state.brightnessOverride();
			if (data == null) {
				state = null;
			}
			f.billboard = state == null ? null : state.billboardConstraints();
			f.eligible = state != null && state.shadowRadius().lerp(1f) <= 0f && f.billboard != null;
			return;
		}
		var text = ((net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity) display).getData();
		if (state != null && text != null) {
			long settle = SETTLE_NANOS;
			if (f.text != null && !java.util.Objects.equals(text.text(), f.text)) {
				if (now - f.labelChangedAt >= LABEL_GAP_NANOS) {
					settle = LABEL_SETTLE_NANOS;
				}
				f.labelChangedAt = now;
			}
			f.settle = settle;
			f.text = text.text();
			f.lineWidth = text.lineWidth();
			f.flags = text.flags();
			f.bgValue = text.backgroundColor().lerp(1f);
			f.opacityValue = text.textOpacity().lerp(1f);
			f.brightness = state.brightnessOverride();
		} else {
			state = null;
		}
		f.billboard = state == null ? null : state.billboardConstraints();
		f.eligible = state != null && state.shadowRadius().lerp(1f) <= 0f && f.billboard != null;
	}

	private static boolean blockReady(Frozen f) {
		if (f.recordedFrame < f.sinceFrame || f.blockState == null) {
			f.record = true;
			why(6);
			return false;
		}
		if (!GpuBlockDisplays.ready((net.minecraft.block.BlockState) f.blockState)) {
			why(7);
			f.since = now; // drawn by vanilla (a block GPU block displays doesn't take): another settle period
			f.sinceFrame = frame;
			return false;
		}
		return true;
	}

	private static boolean labelReady(Frozen f) {
		if (f.lines == null || f.recordedFrame < f.sinceFrame) {
			f.record = true;
			why(6);
			return false;
		}
		if (f.handle == null) {
			f.handle = GpuTextMeshes.resolve(f.lines, f.bgLayer, f.bg, f.bgColor, f.bgLight);
			if (f.handle == null) {
				why(7);
				// its lines get their mesh once vanilla drew them two frames in a row. No mesh after 40 tries (the mesh cap,
				// a skin being reloaded): vanilla's for another settle period, then it tries again
				if (++f.tries > 40) {
					f.tries = 0;
					f.since = now;
					f.sinceFrame = frame;
				}
				f.record = true;
				return false;
			}
		}
		return true;
	}

	// vanilla's pose for the display this frame (EntityRenderManager.render, DisplayEntityRenderer.render): camera offset,
	// billboard rotation, the transformation at this frame's interpolation progress - then the recorded text-local part
	private static boolean drawDisplay(Frozen f, net.minecraft.entity.decoration.DisplayEntity display, double camX, double camY, double camZ) {
		var state = display.getRenderState();
		if (state == null) {
			return false;
		}
		float yaw;
		float pitch;
		switch (f.billboard) {
			case FIXED -> {
				yaw = display.getLerpedYaw(partialTick);
				pitch = display.getLerpedPitch(partialTick);
			}
			case HORIZONTAL -> {
				yaw = display.getLerpedYaw(partialTick);
				pitch = -camera().getPitch();
			}
			case VERTICAL -> {
				yaw = camera().getYaw() - 180f;
				pitch = display.getLerpedPitch(partialTick);
			}
			default -> {
				yaw = camera().getYaw() - 180f;
				pitch = -camera().getPitch();
			}
		}
		ROTATION.rotationYXZ(-0.017453292f * yaw, 0.017453292f * pitch, 0f);
		var transformation = state.transformation().interpolate(display.getLerpProgress(partialTick));
		org.joml.Matrix4f pose = POSE.translation((float) (f.x - camX), (float) (f.y - camY), (float) (f.z - camZ)).rotate(ROTATION)
				.mul(transformation.getMatrix());
		if (f.block) {
			// BlockDisplayEntityRenderer.render submits the block with exactly this pose
			if (BLOCKS.size() >= MAX_BLOCKS) {
				return false;
			}
			FrozenBlock b = BLOCKS.size() < BLOCK_POOL.size() ? BLOCK_POOL.get(BLOCKS.size()) : null;
			if (b == null) {
				b = new FrozenBlock();
				BLOCK_POOL.add(b);
			}
			b.frozen = f;
			b.pose.set(pose);
			BLOCKS.add(b);
			return true;
		}
		if (f.exact) {
			textLocal(pose, f.shiftX, f.shiftY);
		} else {
			pose.mul(f.inner);
		}
		if (!GpuTextMeshes.drawFrozen(f.handle, pose, f.entityId)) {
			f.handle = null;
			f.record = true;
			return false;
		}
		return true;
	}

	// ---------------------------------------------------------------- frozen block displays: drawn at the level's entity dispatch

	private static final int MAX_BLOCKS = 1 << 14;

	// The refresh slot of a display comes from where it stands: displays stacked at one spot (a background panel behind its
	// text) take their vanilla frame together instead of one switching path alone and swapping front/back with the other
	private static int spot(net.minecraft.entity.Entity display) {
		long h = Double.doubleToLongBits(display.getX()) * 31 + Double.doubleToLongBits(display.getY());
		h = h * 31 + Double.doubleToLongBits(display.getZ());
		return (int) (h ^ h >>> 32 ^ h >>> 17);
	}

	private static final class FrozenBlock {
		Frozen frozen;
		final net.minecraft.client.util.math.MatrixStack matrices = new net.minecraft.client.util.math.MatrixStack();
		final org.joml.Matrix4f pose = matrices.peek().getPositionMatrix();
	}

	private static final java.util.ArrayList<FrozenBlock> BLOCKS = new java.util.ArrayList<>();
	private static final java.util.ArrayList<FrozenBlock> BLOCK_POOL = new java.util.ArrayList<>();
	private static Object frozenDispatcher;

	// RenderDispatcher.render TAIL, before GpuBlockDisplays draws: this frame's frozen block displays become its instances
	public static void flushBlocks(Object dispatcher) {
		if (BLOCKS.isEmpty() || dispatcher != frozenDispatcher || GpuBlockDisplays.offscreen()) {
			return;
		}
		try {
			for (FrozenBlock b : BLOCKS) {
				Frozen f = b.frozen;
				b.frozen = null;
				if (!GpuBlockDisplays.record((net.minecraft.block.BlockState) f.blockState, b.matrices, f.blockLight,
						net.minecraft.client.render.OverlayTexture.DEFAULT_UV)) {
					f.dirty = true; // not taken after all: vanilla's from the next frame on
				}
			}
		} catch (Throwable t) {
			fail(t);
		}
		BLOCKS.clear();
	}

	// BlockDisplayEntityRenderer.render submitted the block: what a frozen frame needs of it
	public static void blockRecorded(Object frozen, Object blockState, int light, int outline) {
		if (!(frozen instanceof Frozen f) || !f.block) {
			return;
		}
		if (outline != 0 || blockState != f.blockState) {
			f.eligible = false;
			return;
		}
		f.blockLight = light;
		f.record = false;
		f.recordedFrame = frame;
	}

	private static net.minecraft.client.render.Camera camera() {
		return net.minecraft.client.MinecraftClient.getInstance().gameRenderer.getCamera();
	}

	// ---------------------------------------------------------------- recording a text display (TextDisplayEntityRenderer.render)

	private static Frozen current;
	// a silent refresh frame (Frozen.silent) is being recorded: vanilla's text and background submits are skipped
	private static boolean suppress;
	private static Object[] silentLines;
	private static Object silentHandle;
	private static Object silentBgLayer;
	private static final int[] silentBg = new int[2];

	public static boolean suppressed() {
		return suppress;
	}

	private static final net.minecraft.client.util.math.MatrixStack.Entry IDENTITY_POSE = new net.minecraft.client.util.math.MatrixStack().peek();

	// TextDisplayEntityRenderer.render: rotate half a turn, scale, then move to the text block's corner (lines of 9 + 1 px)
	private static org.joml.Matrix4f textLocal(org.joml.Matrix4f pose, float shiftX, float shiftY) {
		return pose.rotate(3.1415927f, 0f, 1f, 0f).scale(-0.025f, -0.025f, -0.025f).translate(shiftX, shiftY, 0f);
	}

	public static void labelBegin(Object frozen, org.joml.Matrix4f pose,
			net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity.TextLines lines) {
		current = null;
		suppress = false;
		if (!(frozen instanceof Frozen f) || !f.record || !labelsOn) {
			return;
		}
		if (f.silent) {
			f.silent = false;
			// vanilla's pose here is the one drawDisplay works out: camera offset, billboard, transformation
			org.joml.Matrix4f p = POSE.set(pose);
			if (f.exact) {
				textLocal(p, f.shiftX, f.shiftY);
			} else {
				p.mul(f.inner);
			}
			suppress = f.handle != null && GpuTextMeshes.drawFrozen(f.handle, p, f.entityId);
			silentLines = suppress ? f.lines : null;
			silentHandle = suppress ? f.handle : null;
			silentBgLayer = f.bgLayer;
			silentBg[0] = f.bgColor;
			silentBg[1] = f.bgLight;
		}
		f.p0.set(pose);
		f.recordShiftX = lines == null ? Float.NaN : 1f - lines.width() / 2f;
		f.recordShiftY = lines == null ? Float.NaN : -(lines.lines().size() * (9 + 1) - 1);
		if (f.lineList == null) {
			f.lineList = new java.util.ArrayList<>(4);
		}
		f.lineList.clear();
		f.textPose = null;
		f.bgLayer = null;
		f.bad = false;
		current = f;
	}

	public static void labelBackground(org.joml.Matrix4f pose, net.minecraft.client.render.RenderLayer layer,
			net.minecraft.client.render.command.OrderedRenderCommandQueue.Custom renderer) {
		Frozen f = current;
		if (f == null) {
			return;
		}
		samePose(f, pose);
		QuadRecorder q = QUAD;
		q.n = 0;
		renderer.render(IDENTITY_POSE, q);
		// vanilla's quad: (x0,y0) (x0,y1) (x1,y1) (x1,y0), one z, one colour and light
		if (f.bgLayer != null || q.n != 4 || q.xyz[0] != q.xyz[3] || q.xyz[7] != q.xyz[4] || q.xyz[6] != q.xyz[9] || q.xyz[10] != q.xyz[1]
				|| q.xyz[2] != q.xyz[5] || q.xyz[2] != q.xyz[8] || q.xyz[2] != q.xyz[11]
				|| q.color[0] != q.color[1] || q.color[0] != q.color[2] || q.color[0] != q.color[3]
				|| q.light[0] != q.light[1] || q.light[0] != q.light[2] || q.light[0] != q.light[3]) {
			f.bad = true;
			return;
		}
		f.bgLayer = layer;
		f.bg[0] = q.xyz[0];
		f.bg[1] = q.xyz[1];
		f.bg[2] = q.xyz[6];
		f.bg[3] = q.xyz[7];
		f.bg[4] = q.xyz[2];
		f.bgColor = q.color[0];
		f.bgLight = q.light[0];
	}

	public static void labelLine(org.joml.Matrix4f pose, float x, float y, net.minecraft.text.OrderedText string, boolean shadow,
			net.minecraft.client.font.TextRenderer.TextLayerType mode, int light, int color, int background, int outline) {
		Frozen f = current;
		if (f == null) {
			return;
		}
		if (outline != 0) {
			f.bad = true;
		}
		samePose(f, pose);
		f.lineList.add(GpuTextMeshes.line(string, x, y, color, shadow, mode, light, background));
	}

	private static void samePose(Frozen f, org.joml.Matrix4f pose) {
		if (f.textPose == null) {
			f.textPose = new org.joml.Matrix4f(pose);
		} else if (!f.textPose.equals(pose)) {
			f.bad = true;
		}
	}

	public static void labelEnd() {
		Frozen f = current;
		current = null;
		suppress = false;
		Object keep = silentHandle;
		silentHandle = null;
		try {
			labelEnd(f, keep);
		} finally {
			silentLines = null;
		}
	}

	private static void labelEnd(Frozen f, Object silentHandle) {
		if (f == null) {
			return;
		}
		f.record = false;
		if (f.textPose == null || f.lineList.isEmpty()) {
			why(9);
			f.lines = null; // nothing drawn this frame (empty text): stays vanilla's
			f.eligible = false;
			return;
		}
		if (f.bad) {
			why(8);
			f.lines = null;
			f.eligible = false;
			return;
		}
		// the text-local part of the pose (rotate, scale, line offsets): what follows the display's own pose
		var inner = f.inner.set(f.p0).invert().mul(f.textPose);
		if (!inner.isFinite()) {
			f.lines = null;
			f.eligible = false; // a transformation that scales to zero: nothing to undo
			return;
		}
		f.exact = !Float.isNaN(f.recordShiftX) && textLocal(new org.joml.Matrix4f(f.p0), f.recordShiftX, f.recordShiftY).equals(f.textPose);
		f.shiftX = f.recordShiftX;
		f.shiftY = f.recordShiftY;
		Object[] lines = f.lineList.toArray();
		// a silent refresh that found the same lines (light included): the mesh stays, no vanilla frame to get a new one
		boolean same = silentHandle != null && f.bgLayer == silentBgLayer && java.util.Arrays.equals(lines, silentLines)
				&& f.bgColor == silentBg[0] && f.bgLight == silentBg[1];
		f.lines = lines;
		f.handle = same ? silentHandle : null;
		f.recordedFrame = frame;
	}

	// what a background quad's renderer writes (identity pose: vanilla's own coordinates)
	private static final class QuadRecorder implements net.minecraft.client.render.VertexConsumer {
		final float[] xyz = new float[12];
		final int[] color = new int[4];
		final int[] light = new int[4];
		int n;

		@Override
		public net.minecraft.client.render.VertexConsumer vertex(float x, float y, float z) {
			if (n < 4) {
				xyz[n * 3] = x;
				xyz[n * 3 + 1] = y;
				xyz[n * 3 + 2] = z;
			}
			n++;
			return this;
		}

		@Override
		public net.minecraft.client.render.VertexConsumer color(int r, int g, int b, int a) {
			return color(a << 24 | r << 16 | g << 8 | b);
		}

		@Override
		public net.minecraft.client.render.VertexConsumer color(int argb) {
			if (n >= 1 && n <= 4) {
				color[n - 1] = argb;
			}
			return this;
		}

		@Override
		public net.minecraft.client.render.VertexConsumer texture(float u, float v) {
			return this;
		}

		@Override
		public net.minecraft.client.render.VertexConsumer overlay(int u, int v) {
			return this;
		}

		@Override
		public net.minecraft.client.render.VertexConsumer light(int u, int v) {
			if (n >= 1 && n <= 4) {
				light[n - 1] = u & 0xFFFF | v << 16;
			}
			return this;
		}

		@Override
		public net.minecraft.client.render.VertexConsumer normal(float x, float y, float z) {
			return this;
		}

		@Override
		public net.minecraft.client.render.VertexConsumer lineWidth(float width) {
			return this;
		}
	}

	private static final QuadRecorder QUAD = new QuadRecorder();

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("static displays", t);
			labelsOn = false;
			blocksOn = false;
			current = null;
			BLOCKS.clear();
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] static displays failed - back to the normal path for this session", t);
		}
	}
	//?}
}
