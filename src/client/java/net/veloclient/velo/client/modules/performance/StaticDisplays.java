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
 * camera-relative each frame from the entity's double-precision position). Text displays with a fixed or vertical
 * billboard go through {@link GpuTextMeshes}: vanilla's submits of one frame (lines, background quad, pose) are recorded,
 * their meshes looked up, and the pose is rebuilt each frame (camera offset, camera yaw for vertical ones). Off with
 * {@code -Dvelo.noStaticDisplays=true}, Velo Shaders, Iris, whenever GPU block displays / GPU text are off, and for the
 * session after any exception. 26.2.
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

	//? if >=26.2 && <26.3 {
	/*private static final long SETTLE_NANOS = 2_000_000_000L;
	private static final long REFRESH_NANOS = 2_000_000_000L;
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");

	public static final class Frozen {
		Object renderState;
		Object subState;
		double x;
		double y;
		double z;
		boolean eligible;
		long since;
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
		boolean vertical;
		boolean record;
		boolean bad;
		int tries;
		java.util.ArrayList<Object> lineList;
		Object[] lines;
		org.joml.Matrix4f textPose;
		final org.joml.Matrix4f inner = new org.joml.Matrix4f();
		net.minecraft.client.renderer.rendertype.RenderType bgType;
		final float[] bg = new float[5];
		int bgColor;
		int bgLight;
		double recX;
		double recY;
		double recZ;
		float recCamYRot;
		float recXRot;
		Object handle;
		// vanilla's visibility test, kept while frozen: range, culling box, section
		boolean visReady;
		volatile boolean dirty;
		float viewRange;
		boolean culled;
		net.minecraft.world.phys.AABB box;
		net.minecraft.core.BlockPos blockPos;
		boolean outsideBuild;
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
	private static final org.joml.Matrix4f ROT = new org.joml.Matrix4f();

	// LevelExtractor.extractVisibleEntities HEAD
	public static void beginFrame() {
		frame++;
		now = System.nanoTime();
		boolean base = !KILL && !failed && PerformanceBoostModule.turbo && !net.veloclient.velo.client.modules.rendering.VeloShadersModule.active();
		on = base && GpuBlockDisplays.active();
		labelsOn = base && GpuTextMeshes.ON && GpuTextMeshes.frozenUsable();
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

	public static final int VANILLA = -1;
	public static final int HIDDEN = 0;
	public static final int DRAWN = 1;

	// Before vanilla's visibility check of an entity. VANILLA: vanilla tests and draws it; HIDDEN: a frozen display out of
	// sight; DRAWN: a frozen display Velo drew this frame (vanilla skips both).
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
				holder.velo$setFrozen(f);
				restart(f, display);
				return VANILLA;
			}
			// frozen (visReady): only what can change without synced data - its position, riding; any synced data change
			// marked it dirty (Display.onSyncedDataUpdated). Every refresh frame checks everything again.
			if (f.dirty || display.getX() != f.x || display.getY() != f.y || display.getZ() != f.z
					|| f.visReady && (display.isPassenger() || display.isVehicle())) {
				restart(f, display);
				return VANILLA;
			}
			if (!f.visReady) {
				if (display.renderState() != f.renderState || subState(display) != f.subState) {
					restart(f, display);
					return VANILLA;
				}
				if (!f.eligible || display.xo != f.x || display.yo != f.y || display.zo != f.z || !holder.velo$settled()
						|| display.isCurrentlyGlowing() || display.isPassenger() || display.isVehicle() || display.isCustomNameVisible()
						|| display.getInterpolation().hasActiveInterpolation()) {
					f.since = now;
					f.sinceFrame = frame;
					return VANILLA;
				}
			}
			if (now - f.since < SETTLE_NANOS) {
				return VANILLA; // vanilla draws it
			}
			if (now >= f.refreshAt) {
				// one vanilla frame now and then: the light is taken again
				f.refreshAt = now + REFRESH_NANOS + (display.getId() & 63) * 16_000_000L;
				f.record = true;
				f.visReady = false;
				return VANILLA;
			}
			if (block ? f.mesh == null || f.recordedFrame < f.sinceFrame : !labelReady(f)) {
				return VANILLA;
			}
			if (!f.visReady) {
				keepVisibility(f, display);
			}
			if (!visible(f, frustum, camX, camY, camZ)) {
				return HIDDEN;
			}
			if (block) {
				if (!GpuBlockDisplays.replay(f.mesh, f.local, f.light, f.x - camX, f.y - camY, f.z - camZ)) {
					return VANILLA;
				}
				if (PROFILE) {
					statFrozen++;
				}
				return DRAWN;
			}
			return drawLabel(f, camX, camY, camZ) ? DRAWN : VANILLA;
		} catch (Throwable t) {
			fail(t);
			return VANILLA;
		}
	}

	// renderProfile census: which synced display data changes, on how many displays (animated server decorations)
	private static final int[] CHANGES = new int[32];
	private static final java.util.IdentityHashMap<Object, Boolean> CHANGED_BLOCKS = new java.util.IdentityHashMap<>();
	private static final java.util.IdentityHashMap<Object, Boolean> CHANGED_LABELS = new java.util.IdentityHashMap<>();
	// per synced data id: the displays it changed on (how many distinct ones)
	@SuppressWarnings("unchecked")
	private static final java.util.IdentityHashMap<Object, Boolean>[] CHANGED_BY_ID = new java.util.IdentityHashMap[32];

	// Display.onSyncedDataUpdated: something the server sent changed - back to vanilla's path at the next frame.
	public static void changed(Object frozen, Object display, int id) {
		if (frozen instanceof Frozen f) {
			f.dirty = true;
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
		f.mesh = null;
		f.lines = null;
		f.handle = null;
		f.tries = 0;
		f.visReady = false;
		f.dirty = false;
		f.label = !(display instanceof net.minecraft.world.entity.Display.BlockDisplay);
		var billboard = state == null ? null : state.billboardConstraints();
		f.vertical = billboard == net.minecraft.world.entity.Display.BillboardConstraints.VERTICAL;
		f.eligible = state != null && state.shadowRadius().get(1f) <= 0f
				&& (billboard == net.minecraft.world.entity.Display.BillboardConstraints.FIXED || f.label && f.vertical);
	}

	// The vanilla visibility test's inputs, while nothing changes (re-taken on every refresh frame).
	private static void keepVisibility(Frozen f, net.minecraft.world.entity.Display display) {
		f.viewRange = ((Holder) display).velo$viewRange();
		f.culled = display.affectedByCulling();
		if (f.culled) {
			var box = display.getBoundingBoxForCulling().inflate(0.5);
			if (box.hasNaN() || box.getSize() == 0.0) {
				box = new net.minecraft.world.phys.AABB(f.x - 2.0, f.y - 2.0, f.z - 2.0, f.x + 2.0, f.y + 2.0, f.z + 2.0);
			}
			f.box = box;
		} else {
			// Velo display culling's generous box for displays without a culling size (null: never skipped)
			f.box = DisplayCulling.ON && PerformanceBoostModule.turbo ? DisplayCulling.sphereBox(display) : null;
		}
		f.blockPos = display.blockPosition();
		f.outsideBuild = display.level().isOutsideBuildHeight(f.blockPos.getY());
		f.visReady = true;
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
		if (f.box != null && !(f.culled ? frustum.isVisible(f.box) : DisplayCulling.boxVisible(f.box, frustum))) {
			return false;
		}
		return f.outsideBuild || net.minecraft.client.Minecraft.getInstance().levelRenderer.isSectionCompiledAndVisible(f.blockPos);
	}

	private static boolean labelReady(Frozen f) {
		if (f.lines == null || f.recordedFrame < f.sinceFrame) {
			f.record = true;
			return false;
		}
		if (f.handle == null) {
			f.handle = GpuTextMeshes.resolve(f.lines, f.bgType, f.bg, f.bgColor, f.bgLight);
			if (f.handle == null) {
				// its lines get their mesh once vanilla drew them two frames in a row; text that never gets one stays vanilla's
				if (++f.tries > 40) {
					f.eligible = false;
				}
				f.record = true;
				return false;
			}
		}
		return true;
	}

	private static boolean drawLabel(Frozen f, double camX, double camY, double camZ) {
		org.joml.Matrix4f pose = POSE;
		if (f.vertical) {
			float camYRot = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().yRot();
			pose.translation((float) (f.x - camX), (float) (f.y - camY), (float) (f.z - camZ))
					.rotateYXZ((float) (-Math.PI / 180.0) * (camYRot - 180f), (float) (Math.PI / 180.0) * f.recXRot, 0f).mul(f.inner);
		} else {
			pose.set(f.inner);
			pose.m30(pose.m30() + (float) (f.x - camX));
			pose.m31(pose.m31() + (float) (f.y - camY));
			pose.m32(pose.m32() + (float) (f.z - camZ));
		}
		if (!GpuTextMeshes.drawFrozen(f.handle, pose)) {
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
	public static void recorded(Object frozen, Object mesh, org.joml.Matrix4f m, int light, double dx, double dy, double dz) {
		if (!(frozen instanceof Frozen f)) {
			return;
		}
		float[] l = f.local;
		l[0] = m.m00();
		l[1] = m.m10();
		l[2] = m.m20();
		l[3] = m.m30() - (float) dx;
		l[4] = m.m01();
		l[5] = m.m11();
		l[6] = m.m21();
		l[7] = m.m31() - (float) dy;
		l[8] = m.m02();
		l[9] = m.m12();
		l[10] = m.m22();
		l[11] = m.m32() - (float) dz;
		f.light = light;
		f.mesh = mesh;
		f.recordedFrame = frame;
	}

	// ---------------------------------------------------------------- recording a text display (TextDisplayRenderer.submitInner)

	private static Frozen current;
	private static final com.mojang.blaze3d.vertex.PoseStack.Pose IDENTITY_POSE = new com.mojang.blaze3d.vertex.PoseStack().last();

	public static void labelBegin(Object frozen, net.minecraft.client.renderer.entity.state.DisplayEntityRenderState state) {
		current = null;
		if (!(frozen instanceof Frozen f) || !f.record || !labelsOn) {
			return;
		}
		var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().position();
		f.recX = state.x - cam.x;
		f.recY = state.y - cam.y;
		f.recZ = state.z - cam.z;
		f.recCamYRot = state.cameraYRot;
		f.recXRot = state.entityXRot;
		if (f.lineList == null) {
			f.lineList = new java.util.ArrayList<>(4);
		}
		f.lineList.clear();
		f.textPose = null;
		f.bgType = null;
		f.bad = false;
		current = f;
	}

	public static void labelBackground(org.joml.Matrix4f pose, net.minecraft.client.renderer.rendertype.RenderType type,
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

	public static void labelLine(org.joml.Matrix4f pose, float x, float y, net.minecraft.util.FormattedCharSequence string, boolean shadow,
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
		if (f == null) {
			return;
		}
		f.record = false;
		if (f.textPose == null) {
			f.lines = null; // nothing drawn this frame (empty text): stays vanilla's
			f.eligible = false;
			return;
		}
		if (f.bad) {
			f.lines = null;
			f.eligible = false;
			return;
		}
		// the pose without the camera offset (and, for a vertical billboard, without the camera's yaw)
		var inner = f.inner.set(f.textPose);
		inner.m30(inner.m30() - (float) f.recX);
		inner.m31(inner.m31() - (float) f.recY);
		inner.m32(inner.m32() - (float) f.recZ);
		if (f.vertical) {
			ROT.rotationYXZ((float) (-Math.PI / 180.0) * (f.recCamYRot - 180f), (float) (Math.PI / 180.0) * f.recXRot, 0f).invert();
			inner.set(new org.joml.Matrix4f(ROT).mul(inner));
		}
		f.lines = f.lineList.toArray();
		f.handle = null;
		f.recordedFrame = frame;
	}

	// what a background quad's renderer writes (identity pose: vanilla's own coordinates)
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

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			on = false;
			labelsOn = false;
			current = null;
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] static displays failed - back to the normal path for this session", t);
		}
	}
	*///?}
}
