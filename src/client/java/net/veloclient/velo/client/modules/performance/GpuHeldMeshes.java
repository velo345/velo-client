package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo - big item models kept on the GPU. Servers give items detailed 3D models through their resource packs; on
 * LuckySMP's spawn (2026-11-21) the off-hand item many players carry has ~800 quads, and 3,000-10,000 item quads were
 * transformed, written and uploaded again every single frame - 15% of the frame for items, plus most of the 13% upload.
 *
 * <p>Now a model with at least {@value #MIN_QUADS} quads is written once (by vanilla's own quad writer, in the model's
 * space) into a GPU buffer, and each frame only gets a matrix, the light and the overlay
 * ({@code velo-client:core/held_mesh}, vanilla's core/item shader with the pose applied on the GPU; the fragment shader is
 * vanilla's). Translucent quads are still sorted back to front every frame - per item, the items far to near (vanilla
 * sorts all items' quads together; this only differs where two items stick into each other - owner's choice 2026-11-21).
 *
 * <p>Stays on vanilla's path: small models, enchantment glint, glowing outlines, quads that emit light, mirrored poses,
 * anything that isn't vanilla's item pipeline, offscreen passes (shadow map, GUI), and everything whenever a resource
 * pack replaces core/item. One failure turns it off for the session. Off with {@code -Dvelo.gpuHeld=false}. 26.2, and
 * 1.21.10 / 1.21.11 for the item layer.
 */
public final class GpuHeldMeshes {

	public static final boolean ON = !"false".equals(System.getProperty("velo.gpuHeld"));
	private static final int MIN_QUADS = 48;

	private GpuHeldMeshes() {
	}

	/**
	 * The first-person hand items stay on vanilla's path: they are submitted and drawn in their own dispatch after the
	 * level, with the hand's projection and a pose that changes every frame, and a skipped or late draw of the item you
	 * are looking at shows (the held sword flickering). Only a handful of quads per frame, nothing to win there.
	 */
	public static boolean firstPerson(Object displayContext) {
		return displayContext instanceof Enum<?> context && context.name().startsWith("FIRST_PERSON");
	}

	// 26.2: first-person items take the GPU path too (record and draw both happen inside the hand's own dispatch, see
	// fpDraw checks below). -Dvelo.fpHeldGpu=false restores "hand items stay on vanilla's path"; a first-person item that
	// was recorded but not drawn exactly once, three times, turns the first-person GPU path off for the session.
	static final boolean FP_GPU = !"false".equals(System.getProperty("velo.fpHeldGpu"));
	static final boolean FP_TRACE = Boolean.getBoolean("velo.fpHeldTrace");
	private static int fpViolations;
	private static boolean fpOff;
	static long fpRecorded;
	static long fpDrawnOnce;

	private static long fpTraceAt;

	private static boolean fpTraceDue() {
		long now = System.nanoTime();
		if (now - fpTraceAt < 5_000_000_000L) {
			return false;
		}
		fpTraceAt = now;
		return true;
	}

	static boolean fpVanilla(Object displayContext) {
		return (!FP_GPU || fpOff) && firstPerson(displayContext);
	}

	// Back-to-front orders of a mesh's quads (1.21.10, 1.21.11, 26.1, 26.3), each with where the camera stood in the
	// model's own space: a held item barely moves against the camera between frames, so most frames reuse one.
	static final class QuadOrder {
		private static final int SLOTS = 8;
		private static final float REUSE = 0.01f;
		private static final org.joml.Matrix4f INVERSE = new org.joml.Matrix4f();
		private static long[] keys = new long[1024];

		final float[] centres;
		private final float[] cameras = new float[SLOTS * 3];
		private final int[][] orders = new int[SLOTS][];
		private int next;

		QuadOrder(int quads) {
			centres = new float[quads * 3];
		}

		// the 6 indices of every quad, farthest quad first (ready to copy into the index buffer)
		private static int[] expand(int n, long[] keys) {
			int[] out = new int[n * 6];
			for (int i = 0, o = 0; i < n; i++, o += 6) {
				int v = (int) keys[n - 1 - i] * 4;
				out[o] = v;
				out[o + 1] = v + 1;
				out[o + 2] = v + 2;
				out[o + 3] = v + 2;
				out[o + 4] = v + 3;
				out[o + 5] = v;
			}
			return out;
		}

		static int[] straight(int n) {
			int[] out = new int[n * 6];
			for (int i = 0, o = 0; i < n; i++, o += 6) {
				int v = i * 4;
				out[o] = v;
				out[o + 1] = v + 1;
				out[o + 2] = v + 2;
				out[o + 3] = v + 2;
				out[o + 4] = v + 3;
				out[o + 5] = v;
			}
			return out;
		}

		int[] of(org.joml.Matrix4f m) {
			INVERSE.set(m).invertAffine();
			float cx = INVERSE.m30(), cy = INVERSE.m31(), cz = INVERSE.m32();
			for (int s = 0; s < SLOTS; s++) {
				if (orders[s] != null) {
					float dx = cameras[s * 3] - cx, dy = cameras[s * 3 + 1] - cy, dz = cameras[s * 3 + 2] - cz;
					if (dx * dx + dy * dy + dz * dz < REUSE * REUSE) {
						return orders[s];
					}
				}
			}
			int n = centres.length / 3;
			if (keys.length < n) {
				keys = new long[n * 2];
			}
			for (int i = 0; i < n; i++) {
				float x = centres[i * 3], y = centres[i * 3 + 1], z = centres[i * 3 + 2];
				float wx = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
				float wy = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
				float wz = m.m02() * x + m.m12() * y + m.m22() * z + m.m32();
				// a squared distance is never negative: its float bits sort like the number
				keys[i] = (long) Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz) << 32 | i;
			}
			java.util.Arrays.sort(keys, 0, n);
			int[] sorted = expand(n, keys);
			int slot = next;
			next = (slot + 1) % SLOTS;
			cameras[slot * 3] = cx;
			cameras[slot * 3 + 1] = cy;
			cameras[slot * 3 + 2] = cz;
			orders[slot] = sorted;
			return sorted;
		}
	}

	private static final IndexUpload INDEX_UPLOAD = new IndexUpload();

	// What the index buffer holds: the same parts in the same (cached) orders as last frame need no write and no upload.
	static final class IndexUpload {
		private int[][] current = new int[64][];
		private int count;
		private int[][] last = new int[64][];
		private int lastCount = -1;
		private boolean stale = true;

		void begin() {
			count = 0;
		}

		void add(int[] indices) {
			if (count == current.length) {
				current = java.util.Arrays.copyOf(current, count * 2);
			}
			current[count++] = indices;
		}

		// the GPU buffer was recreated
		void invalidate() {
			stale = true;
		}

		// true when the buffer has to be written: other parts, other orders, or it was recreated
		boolean changed() {
			boolean same = !stale && lastCount == count;
			for (int i = 0; same && i < count; i++) {
				same = last[i] == current[i];
			}
			return !same;
		}

		// copies the orders into bytes (native order) and remembers them as what the buffer now holds
		void fill(java.nio.ByteBuffer bytes, int totalInts) {
			bytes.clear();
			java.nio.IntBuffer ints = bytes.asIntBuffer();
			for (int i = 0; i < count; i++) {
				ints.put(current[i]);
			}
			bytes.limit(totalInts * 4);
			if (last.length < count) {
				last = new int[count * 2][];
			}
			System.arraycopy(current, 0, last, 0, count);
			lastCount = count;
			stale = false;
		}

		void done() {
			java.util.Arrays.fill(current, 0, count, null);
		}
	}

	//? if >=26.2 && <26.3 {
	/*private static volatile boolean failed;
	private static com.mojang.blaze3d.pipeline.RenderPipeline cutoutPipeline;
	private static com.mojang.blaze3d.pipeline.RenderPipeline translucentPipeline;
	// null = not checked since the last reload
	private static Boolean packShaders;

	// A run of quads with one render type inside a mesh; translucent ones keep their quad centres for sorting.
	private record Part(net.minecraft.client.renderer.rendertype.RenderType type, boolean translucent, int firstQuad, int quadCount, float[] centres,
			SortCache sort) {
	}

	// The last few back-to-front orders of a translucent part, each with where the camera stood in the model's own space.
	// The order only depends on that position: a held item barely moves relative to the camera between frames (your own
	// hand, players standing around), so the sort is reused while the camera is within SORT_REUSE of a remembered spot.
	private static final class SortCache {
		final float[] cam = new float[SORT_SLOTS * 3];
		// each remembered order already expanded to its 6 indices per quad (a bulk copy, or nothing at all when unchanged)
		final int[][] orders = new int[SORT_SLOTS][];
		int next;
	}

	private static final int SORT_SLOTS = 8;
	private static final float SORT_REUSE = 0.01f;
	// camera movement (as a share of its distance to the model, in the model's own space) that keeps a sorted order
	private static final float SORT_REUSE_RATIO = 0.04f;
	private static final org.joml.Matrix4f INVERSE = new org.joml.Matrix4f();

	private static final class Mesh {
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		Part[] parts;
	}

	private static final Mesh UNSUPPORTED = new Mesh();

	private static final class Key {
		final Object firstQuad;
		final int size;
		final int[] tints;
		final int hash;

		Key(Object firstQuad, int size, int[] tints) {
			this.firstQuad = firstQuad;
			this.size = size;
			this.tints = tints == null ? new int[0] : tints.clone();
			this.hash = System.identityHashCode(firstQuad) * 31 + size * 17 + java.util.Arrays.hashCode(this.tints);
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof Key k && k.firstQuad == firstQuad && k.size == size && java.util.Arrays.equals(k.tints, tints);
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	// lookup key without copying the tints (asked for every big item every frame); HashMap calls probe.equals(storedKey)
	private static final class Probe {
		Object firstQuad;
		int size;
		int[] tints;
		int hash;

		@Override
		public boolean equals(Object o) {
			return o instanceof Key k && k.firstQuad == firstQuad && k.size == size && java.util.Arrays.equals(k.tints, tints == null ? EMPTY : tints);
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	private static final int[] EMPTY = new int[0];

	private static final java.util.LinkedHashMap<Key, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true);

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void trim() {
		if (!OUTLINES.isEmpty()) {
			return; // the outline phase still draws this frame's glowing items
		}
		var eldest = MESHES.values().iterator();
		while (MESHES.size() > 512 && eldest.hasNext()) {
			close(eldest.next());
			eldest.remove();
		}
	}

	private static final class Draw {
		Mesh mesh;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		int light;
		int overlay;
		float distance;
		boolean solidDone;
		int color;
		boolean fp;
		int partsDrawn;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
	}

	private static final java.util.ArrayList<Draw> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final com.mojang.blaze3d.vertex.PoseStack IDENTITY = new com.mojang.blaze3d.vertex.PoseStack();
	private static final org.joml.Vector4f WHITE = new org.joml.Vector4f(1f, 1f, 1f, 1f);
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static long lastLog;
	public static int drawn;
	public static int built;

	// Vanilla's item writer for this submit (ItemFeatureRenderer.prepareMainSubmit) is skipped when this returns true.
	public static boolean record(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit) {
		if (!ON || failed || !GpuMeshesModule.active) {
			return false;
		}
		var quads = submit.quads();
		int n = quads.size();
		boolean fp = firstPerson(submit.displayContext());
		if (n < MIN_QUADS || submit.outlineColor() != 0 || fpVanilla(submit.displayContext())
				|| submit.foilType() != null && submit.foilType() != net.minecraft.client.renderer.item.ItemStackRenderState.FoilType.NONE
				|| offscreen()) {
			if (FP_TRACE && fp && fpTraceDue()) {
				net.veloclient.velo.VeloClient.LOGGER.info("fpHeld: vanilla path, {} quads, outline {}, foil {}, fpGpu {}", n, submit.outlineColor(), submit.foilType(), FP_GPU && !fpOff);
			}
			return false;
		}
		org.joml.Matrix4f pose = submit.pose().pose();
		if (pose.determinant3x3() <= 0f) {
			return false; // mirrored (or flat): vanilla's writer handles those
		}
		try {
			if (packShaders()) {
				return false;
			}
			Mesh mesh = find(quads.get(0), n, submit.tintLayers());
			if (mesh == null) {
				Key key = new Key(quads.get(0), n, submit.tintLayers());
				mesh = build(quads, submit.tintLayers());
				MESHES.put(key, mesh);
				built++;
			}
			if (mesh == UNSUPPORTED) {
				return false;
			}
			Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
			d.mesh = mesh;
			d.pose.set(pose);
			d.light = submit.lightCoords();
			d.overlay = submit.overlayCoords();
			d.distance = pose.m30() * pose.m30() + pose.m31() * pose.m31() + pose.m32() * pose.m32();
			d.solidDone = false;
			d.transforms = null;
			d.fp = fp;
			d.partsDrawn = 0;
			if (fp) {
				fpRecorded++;
				if (FP_TRACE && fpTraceDue()) {
					net.veloclient.velo.VeloClient.LOGGER.info("fpHeld: GPU path, {} quads, {} parts, context {}; {} recorded, {} drawn exactly once, {} violations",
							n, mesh.parts.length, submit.displayContext(), fpRecorded, fpDrawnOnce, fpViolations);
				}
			}
			PENDING.add(d);
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	private static final Probe PROBE = new Probe();

	private static Mesh find(Object firstQuad, int size, int[] tints) {
		PROBE.firstQuad = firstQuad;
		PROBE.size = size;
		PROBE.tints = tints;
		PROBE.hash = System.identityHashCode(firstQuad) * 31 + size * 17 + java.util.Arrays.hashCode(tints == null ? EMPTY : tints);
		Mesh mesh = MESHES.get(PROBE);
		PROBE.firstQuad = null;
		return mesh;
	}

	private static Mesh build(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads, int[] tints) {
		// group the quads by render type, first appearance first (vanilla draws each render type as its own draw anyway)
		java.util.LinkedHashMap<net.minecraft.client.renderer.rendertype.RenderType, java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad>> byType =
				new java.util.LinkedHashMap<>();
		for (var quad : quads) {
			var info = quad.materialInfo();
			if (info.lightEmission() > 0) {
				return UNSUPPORTED;
			}
			var type = info.itemRenderType();
			if (type.format() != com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY) {
				return UNSUPPORTED;
			}
			var pipeline = type.prepare().pipeline();
			if (pipeline != net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT && pipeline != net.minecraft.client.renderer.RenderPipelines.ITEM_TRANSLUCENT) {
				return UNSUPPORTED;
			}
			byType.computeIfAbsent(type, t -> new java.util.ArrayList<>()).add(quad);
		}
		int n = quads.size();
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(n * 4 * 36 + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.PrimitiveTopology.QUADS,
					com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var instance = new com.mojang.blaze3d.vertex.QuadInstance();
			instance.setLightCoords(net.minecraft.util.LightCoordsUtil.FULL_BRIGHT);
			instance.setOverlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
			var pose = IDENTITY.last();
			java.util.List<Part> parts = new java.util.ArrayList<>();
			int at = 0;
			for (var e : byType.entrySet()) {
				var list = e.getValue();
				boolean translucent = e.getKey().prepare().pipeline() == net.minecraft.client.renderer.RenderPipelines.ITEM_TRANSLUCENT;
				float[] centres = translucent ? new float[list.size() * 3] : null;
				for (int i = 0; i < list.size(); i++) {
					var quad = list.get(i);
					var info = quad.materialInfo();
					int idx = info.isTinted() ? info.tintIndex() : -1;
					instance.setColor(idx < 0 || tints == null || idx >= tints.length ? -1 : tints[idx]);
					builder.putBakedQuad(pose, quad, instance);
					if (centres != null) {
						float cx = 0f, cy = 0f, cz = 0f;
						for (int v = 0; v < 4; v++) {
							var p = quad.position(v);
							cx += p.x();
							cy += p.y();
							cz += p.z();
						}
						centres[i * 3] = cx / 4f;
						centres[i * 3 + 1] = cy / 4f;
						centres[i * 3 + 2] = cz / 4f;
					}
				}
				parts.add(new Part(e.getKey(), translucent, at, list.size(), centres, translucent ? new SortCache() : null));
				at += list.size();
			}
			try (var data = builder.buildOrThrow()) {
				Mesh mesh = new Mesh();
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
				mesh.parts = parts.toArray(new Part[0]);
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// ---------------------------------------------------------------- drawing (render thread, vanilla's item group just executed)

	private static com.mojang.blaze3d.buffers.GpuBuffer sortedIndices;
	private static java.nio.ByteBuffer indexBytes;
	private static int[] order = new int[1024];

	public static void flush(boolean translucentPhase) {
		if (PROFILE) {
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU item meshes: {} draws, {} meshes built, {} kept, failed {}", drawn, built, MESHES.size(), failed);
				drawn = 0;
				built = 0;
			}
		}
		if (PENDING.isEmpty()) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (failed) {
			recycleAll();
			return;
		}
		try {
			if (translucentPhase) {
				draw(false); // solid parts first if their group didn't run yet - cutout never after translucent
				draw(true);
				recycleAll();
			} else {
				draw(false);
			}
		} catch (Throwable t) {
			fail(t);
			recycleAll();
		}
	}

	// End of the feature pass: whatever an item group didn't draw yet (it never ran) still gets drawn - never lost.
	public static void flushAll() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		recycleOutlines(); // the outline phase is over: nothing left to draw them into
		if (PENDING.isEmpty()) {
			return;
		}
		flush(true);
	}

	// ---------------------------------------------------------------- glowing outlines (the same meshes, the outline target)
	// A glowing entity's big item (LuckySMP's NPCs and their custom models, glowing players' off-hand items) went through
	// vanilla's quad writer a second time every frame for the outline - on the spawn more CPU than the items themselves.
	// The outline only needs the quads' shape and texture alpha: the item's own mesh is drawn into the outline target
	// with the outline colour (vanilla's core/rendertype_outline fragment shader, pose applied on the GPU).

	private static final java.util.ArrayList<Draw> OUTLINES = new java.util.ArrayList<>();
	private static com.mojang.blaze3d.pipeline.RenderPipeline outlineCull;
	private static com.mojang.blaze3d.pipeline.RenderPipeline outlineNoCull;
	private static Boolean outlineShaders;

	// Vanilla's outline writer for this submit (ItemFeatureRenderer.prepareOutlineSubmit) is skipped when this returns true.
	public static boolean recordOutline(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit) {
		if (!ON || failed || !GpuMeshesModule.active) {
			return false;
		}
		var quads = submit.quads();
		int n = quads.size();
		if (n < MIN_QUADS || firstPerson(submit.displayContext()) || offscreen()) {
			return false;
		}
		org.joml.Matrix4f pose = submit.pose().pose();
		if (pose.determinant3x3() <= 0f) {
			return false;
		}
		try {
			if (packShaders() || outlineShaders()) {
				return false;
			}
			Mesh mesh = find(quads.get(0), n, submit.tintLayers());
			if (mesh == null) {
				Key key = new Key(quads.get(0), n, submit.tintLayers());
				mesh = build(quads, submit.tintLayers());
				MESHES.put(key, mesh);
				built++;
			}
			if (mesh == UNSUPPORTED) {
				return false;
			}
			Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
			d.mesh = mesh;
			d.pose.set(pose);
			d.color = submit.outlineColor();
			d.transforms = null;
			OUTLINES.add(d);
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// right after vanilla's outline item group (outline phase, outline target)
	public static void flushOutline() {
		if (OUTLINES.isEmpty()) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (failed) {
			recycleOutlines();
			return;
		}
		try {
			drawOutlines();
		} catch (Throwable t) {
			fail(t);
		} finally {
			recycleOutlines();
		}
	}

	private static void drawOutlines() {
		var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
		org.joml.Matrix4f view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
		java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> preparedTypes =
				new java.util.IdentityHashMap<>();
		int maxQuads = 0;
		for (Draw d : OUTLINES) {
			int c = d.color;
			d.transforms = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose),
					new org.joml.Vector4f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, 1f), new org.joml.Vector3f(), d.pose);
			for (Part p : d.mesh.parts) {
				var outline = p.type().outline();
				if (outline.isPresent()) {
					preparedTypes.computeIfAbsent(outline.get(), t -> t.prepare());
					maxQuads = Math.max(maxQuads, p.quadCount());
				}
			}
		}
		if (maxQuads == 0) {
			return;
		}
		var sequential = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
		var indexBuffer = sequential.getBuffer(maxQuads * 6);
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Object boundPipeline = null;
		Object boundType = null;
		try {
			for (Draw d : OUTLINES) {
				for (Part p : d.mesh.parts) {
					var outline = p.type().outline();
					if (outline.isEmpty()) {
						continue;
					}
					var prepared = preparedTypes.get(outline.get());
					var target = prepared.outputTarget().getRenderTarget();
					if (pass == null || target != passTarget) {
						if (pass != null) {
							pass.close();
						}
						pass = encoder.createRenderPass(() -> "Velo held outlines", target.getColorTextureView(), java.util.Optional.empty(),
								target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
						if (prepared.scissorState().enabled()) {
							var s = prepared.scissorState();
							pass.enableScissor(s.x(), s.y(), s.width(), s.height());
						}
						pass.setIndexBuffer(indexBuffer, sequential.type());
						passTarget = target;
						boundPipeline = null;
						boundType = null;
					}
					var pipeline = prepared.pipeline() == net.minecraft.client.renderer.RenderPipelines.OUTLINE_NO_CULL ? outlinePipeline(false) : outlinePipeline(true);
					if (boundPipeline != pipeline) {
						pass.setPipeline(pipeline);
						com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
						boundPipeline = pipeline;
						boundType = null;
					}
					if (boundType != outline.get()) {
						for (var texture : prepared.textures()) {
							pass.bindTexture(texture.name(), texture.textureView(), texture.sampler());
						}
						boundType = outline.get();
					}
					pass.setUniform("DynamicTransforms", d.transforms);
					pass.setVertexBuffer(0, d.mesh.vertices.slice());
					pass.drawIndexed(p.quadCount() * 6, 1, 0, p.firstQuad() * 4, 0);
					drawn++;
				}
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	// vanilla's outline pipelines (bind groups, depth, target) with the item meshes' ENTITY vertices
	private static com.mojang.blaze3d.pipeline.RenderPipeline outlinePipeline(boolean cull) {
		if (cull ? outlineCull == null : outlineNoCull == null) {
			var built = com.mojang.blaze3d.pipeline.RenderPipeline.builder(net.veloclient.velo.client.mixin.GpuCosmeticsPipelinesAccessor.velo$outlineBase())
					.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", cull ? "pipeline/held_outline_cull" : "pipeline/held_outline_no_cull"))
					.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/held_outline"))
					.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)
					.withCull(cull)
					.build();
			if (cull) {
				outlineCull = built;
			} else {
				outlineNoCull = built;
			}
		}
		return cull ? outlineCull : outlineNoCull;
	}

	// a pack replacing the outline shader keeps vanilla's outline writer
	private static boolean outlineShaders() {
		if (outlineShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/rendertype_outline.vsh", "shaders/core/rendertype_outline.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			outlineShaders = replaced;
		}
		return outlineShaders;
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (their pose is an old frame's)
	public static void dropLeftovers() {
		if (!OUTLINES.isEmpty()) {
			recycleOutlines();
		}
		if (!PENDING.isEmpty()) {
			recycleAll(false);
		}
	}

	private static void recycleOutlines() {
		for (Draw d : OUTLINES) {
			d.mesh = null;
			d.transforms = null;
			if (SPARE.size() < 512) {
				SPARE.add(d);
			}
		}
		OUTLINES.clear();
	}

	private static void draw(boolean translucent) {
		var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
		org.joml.Matrix4f view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
		java.util.List<Draw> list = new java.util.ArrayList<>(PENDING.size());
		for (Draw d : PENDING) {
			if (!translucent && d.solidDone) {
				continue;
			}
			list.add(d);
		}
		if (translucent) {
			list.sort((a, b) -> Float.compare(b.distance, a.distance)); // far to near
		}
		// everything that writes GPU memory happens before the pass opens: transforms, sorted indices, the index ring
		int maxQuads = 0;
		int sortedQuadTotal = 0;
		for (Draw d : list) {
			if (d.transforms == null) {
				int o = d.overlay;
				d.transforms = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose), WHITE,
						new org.joml.Vector3f(d.light & 0xFFFF, d.light >>> 16, (o & 0xFFFF) + (o >>> 16) * 16), d.pose);
			}
			for (Part p : d.mesh.parts) {
				if (p.translucent() == translucent) {
					maxQuads = Math.max(maxQuads, p.quadCount());
					sortedQuadTotal += translucent ? p.quadCount() : 0;
				}
			}
		}
		if (maxQuads == 0) {
			markSolid(list, translucent);
			return;
		}
		com.mojang.blaze3d.buffers.GpuBuffer indexBuffer;
		com.mojang.blaze3d.IndexType indexType;
		int[] firstIndex = null;
		if (translucent) {
			firstIndex = writeSortedIndices(list, sortedQuadTotal);
			indexBuffer = sortedIndices;
			indexType = com.mojang.blaze3d.IndexType.INT;
		} else {
			var sequential = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
			indexBuffer = sequential.getBuffer(maxQuads * 6);
			indexType = sequential.type();
		}
		var pipeline = translucent ? translucentPipeline() : cutoutPipeline();
		// prepare() writes uniforms: every render type's prepared state before the pass opens
		java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> preparedTypes =
				new java.util.IdentityHashMap<>();
		for (Draw d : list) {
			for (Part p : d.mesh.parts) {
				if (p.translucent() == translucent) {
					preparedTypes.computeIfAbsent(p.type(), t -> t.prepare());
				}
			}
		}
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Object boundType = null;
		int sortedAt = 0;
		try {
			for (Draw d : list) {
				for (Part p : d.mesh.parts) {
					if (p.translucent() != translucent) {
						continue;
					}
					var prepared = preparedTypes.get(p.type());
					var target = prepared.outputTarget().getRenderTarget();
					if (pass == null || target != passTarget) {
						if (pass != null) {
							pass.close();
						}
						pass = encoder.createRenderPass(() -> "Velo held meshes", target.getColorTextureView(), java.util.Optional.empty(),
								target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
						pass.setPipeline(pipeline);
						com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
						if (prepared.scissorState().enabled()) {
							var s = prepared.scissorState();
							pass.enableScissor(s.x(), s.y(), s.width(), s.height());
						}
						pass.setIndexBuffer(indexBuffer, indexType);
						passTarget = target;
						boundType = null;
					}
					if (boundType != p.type()) {
						for (var texture : prepared.textures()) {
							pass.bindTexture(texture.name(), texture.textureView(), texture.sampler());
						}
						boundType = p.type();
					}
					pass.setUniform("DynamicTransforms", d.transforms);
					pass.setVertexBuffer(0, d.mesh.vertices.slice());
					int first = translucent ? firstIndex[sortedAt++] : 0;
					pass.drawIndexed(p.quadCount() * 6, 1, first, p.firstQuad() * 4, 0);
					drawn++;
					d.partsDrawn++;
				}
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
		markSolid(list, translucent);
	}

	private static void markSolid(java.util.List<Draw> list, boolean translucent) {
		if (!translucent) {
			for (Draw d : list) {
				d.solidDone = true;
			}
		}
	}

	// Back-to-front quad order for every translucent part (in draw order), all in one index buffer: returns each part's
	// first index. Distances are measured after the pose, like vanilla's sorting does.
	private static int[] writeSortedIndices(java.util.List<Draw> list, int totalQuads) {
		long bytes = (long) totalQuads * 6 * 4;
		if (sortedIndices == null || sortedIndices.size() < bytes) {
			if (sortedIndices != null) {
				sortedIndices.close();
			}
			INDEX_UPLOAD.invalidate();
			long size = Math.max(64 * 1024, Long.highestOneBit(Math.max(1, bytes - 1)) << 1);
			sortedIndices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh order",
					com.mojang.blaze3d.buffers.GpuBuffer.USAGE_INDEX | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, size);
		}
		if (indexBytes == null || indexBytes.capacity() < bytes) {
			if (indexBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(indexBytes);
			}
			indexBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, bytes * 2));
		}
		int parts = 0;
		for (Draw d : list) {
			for (Part p : d.mesh.parts) {
				if (p.translucent()) {
					parts++;
				}
			}
		}
		int[] first = new int[parts];
		INDEX_UPLOAD.begin();
		int partIndex = 0;
		int written = 0;
		for (Draw d : list) {
			org.joml.Matrix4f m = d.pose;
			for (Part p : d.mesh.parts) {
				if (!p.translucent()) {
					continue;
				}
				int q = p.quadCount();
				// the camera (the pose's origin space: camera-relative) seen from the model's own space
				INVERSE.set(m).invertAffine();
				float lx = INVERSE.m30(), ly = INVERSE.m31(), lz = INVERSE.m32();
				SortCache cache = p.sort();
				int[] expanded = null;
				// the order only changes when the camera moves a noticeable part of its distance to the model: the tolerance
				// grows with the distance (a sort per frame for every held item in view was ~4% of the render thread)
				float tol = Math.max(SORT_REUSE, SORT_REUSE_RATIO * (float) Math.sqrt(lx * lx + ly * ly + lz * lz));
				float tol2 = tol * tol;
				for (int s = 0; s < SORT_SLOTS && cache != null; s++) {
					int[] o = cache.orders[s];
					if (o != null && o.length == q * 6) {
						float dx = cache.cam[s * 3] - lx, dy = cache.cam[s * 3 + 1] - ly, dz = cache.cam[s * 3 + 2] - lz;
						if (dx * dx + dy * dy + dz * dz < tol2) {
							expanded = o;
							break;
						}
					}
				}
				if (expanded == null) {
					if (order.length < q) {
						order = new int[q * 2];
					}
					if (bits.length < q) {
						bits = new int[q * 2];
						spare = new int[q * 2];
					}
					float[] c = p.centres();
					float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
					float m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
					for (int i = 0; i < q; i++) {
						float x = c[i * 3], y = c[i * 3 + 1], z = c[i * 3 + 2];
						float wx = m00 * x + m10 * y + m20 * z + m30;
						float wy = m01 * x + m11 * y + m21 * z + m31;
						float wz = m02 * x + m12 * y + m22 * z + m32;
						// squared distances are never negative, so their float bits sort like the numbers
						bits[i] = Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz);
						order[i] = i;
					}
					radixSort(q);
					expanded = new int[q * 6];
					for (int i = 0, o = 0; i < q; i++, o += 6) {
						int v = order[q - 1 - i] * 4; // largest distance first
						expanded[o] = v;
						expanded[o + 1] = v + 1;
						expanded[o + 2] = v + 2;
						expanded[o + 3] = v + 2;
						expanded[o + 4] = v + 3;
						expanded[o + 5] = v;
					}
					if (cache != null) {
						int slot = cache.next;
						cache.next = (slot + 1) % SORT_SLOTS;
						cache.cam[slot * 3] = lx;
						cache.cam[slot * 3 + 1] = ly;
						cache.cam[slot * 3 + 2] = lz;
						cache.orders[slot] = expanded;
					}
				}
				INDEX_UPLOAD.add(expanded);
				first[partIndex++] = written;
				written += q * 6;
			}
		}
		if (INDEX_UPLOAD.changed()) {
			INDEX_UPLOAD.fill(indexBytes, written);
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToBuffer(sortedIndices.slice(0, written * 4L), indexBytes);
		}
		INDEX_UPLOAD.done();
		return first;
	}

	private static int[] bits = new int[1024];
	private static int[] spare = new int[1024];
	private static final int[] COUNT = new int[2048];

	// Sorts order[0..n) by bits[order[i]] ascending: LSD radix, 3 passes of 11 bits, stable, no allocation. ~10x faster
	// than a comparison sort on these sizes (the quicksort was 8% of the frame at LuckySMP's spawn).
	private static void radixSort(int n) {
		if (n <= 256) {
			// small sets (a player model is ~70-100 quads): insertion sort beats clearing 3 x 2048 radix counters
			for (int i = 1; i < n; i++) {
				int idx = order[i];
				int key = bits[idx];
				int j = i - 1;
				while (j >= 0 && bits[order[j]] > key) {
					order[j + 1] = order[j];
					j--;
				}
				order[j + 1] = idx;
			}
			return;
		}
		int[] from = order;
		int[] to = spare;
		for (int shift = 0; shift < 33; shift += 11) {
			java.util.Arrays.fill(COUNT, 0);
			for (int i = 0; i < n; i++) {
				COUNT[(bits[from[i]] >>> shift) & 2047]++;
			}
			int sum = 0;
			for (int b = 0; b < 2048; b++) {
				int c = COUNT[b];
				COUNT[b] = sum;
				sum += c;
			}
			for (int i = 0; i < n; i++) {
				int idx = from[i];
				to[COUNT[(bits[idx] >>> shift) & 2047]++] = idx;
			}
			int[] t = from;
			from = to;
			to = t;
		}
		// three passes: the result sits in 'from' (= spare); keep the arrays' roles straight for the caller
		if (from != order) {
			System.arraycopy(from, 0, order, 0, n);
		}
	}

	private static void recycleAll() {
		recycleAll(true);
	}

	// a first-person item must have every one of its parts drawn exactly once by the time the dispatch is done
	private static void recycleAll(boolean check) {
		for (Draw d : PENDING) {
			if (d.fp && check && d.mesh != null) {
				if (d.partsDrawn == d.mesh.parts.length) {
					fpDrawnOnce++;
				} else {
					fpViolations++;
					net.veloclient.velo.VeloClient.LOGGER.warn("fpHeld: first-person item drawn {} of {} parts (violation {}){}", d.partsDrawn, d.mesh.parts.length,
							fpViolations, fpViolations >= 3 ? " - first-person GPU path off for this session" : "");
					if (fpViolations >= 3) {
						fpOff = true;
					}
				}
			}
			d.fp = false;
			d.mesh = null;
			d.transforms = null;
			if (SPARE.size() < 512) {
				SPARE.add(d);
			}
		}
		PENDING.clear();
		trim();
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline cutoutPipeline() {
		if (cutoutPipeline == null) {
			cutoutPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(net.veloclient.velo.client.mixin.GpuCosmeticsPipelinesAccessor.velo$heldBase())
					.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/held_cutout"))
					.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/held_mesh"))
					.withShaderDefine("ALPHA_CUTOUT", 0.1f)
					.build();
		}
		return cutoutPipeline;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline translucentPipeline() {
		if (translucentPipeline == null) {
			translucentPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(net.veloclient.velo.client.mixin.GpuCosmeticsPipelinesAccessor.velo$heldBase())
					.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/held_translucent"))
					.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/held_mesh"))
					.withShaderDefine("ALPHA_CUTOUT", 0.1f)
					.withColorTargetState(new com.mojang.blaze3d.pipeline.ColorTargetState(com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT))
					.build();
		}
		return translucentPipeline;
	}

	// A resource pack with its own core/item shader (special effects) must keep vanilla's path - our vertex shader would
	// skip whatever it does.
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU item meshes: a resource pack replaces core/item - items stay on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	private static void close(Mesh mesh) {
		if (mesh != null && mesh.vertices != null) {
			mesh.vertices.close();
		}
	}

	// Resources reloaded: models were baked again (new quads) and packs may have changed - start over.
	public static void clear() {
		for (Mesh mesh : MESHES.values()) {
			close(mesh);
		}
		MESHES.clear();
		packShaders = null;
		outlineShaders = null;
		recycleOutlines();
		recycleAll(false);
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("item meshes", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU item meshes failed - back to the normal path for this session", t);
		}
	}
	public static boolean supported() {
		return true;
	}
	*///?} else if >=1.21.9 && <26.1 {
	// 1.21.10 / 1.21.11: items come through ItemCommandRenderer, one render layer per item. Only the item layer is taken
	// (flat items, tools, packs' 3D models) - the same idea as above, drawn when the dispatcher is done.
	private static boolean failed;
	private static Boolean allowed;
	private static Boolean packShaders;
	private static com.mojang.blaze3d.pipeline.RenderPipeline pipeline;
	private static final boolean STATS = Boolean.getBoolean("velo.heldStats");
	private static long lastStats;
	private static int drawn;
	private static int built;

	private static final class Mesh {
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quads;
		QuadOrder order;
		// see-through pixels somewhere: only then does the order of the faces show
		boolean sorted;
	}

	private static final Mesh UNSUPPORTED = new Mesh();

	private record Key(Object firstQuad, int size, int tints) {
	}

	private static final java.util.LinkedHashMap<Key, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true);

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void trim() {
		var eldest = MESHES.values().iterator();
		while (MESHES.size() > 512 && eldest.hasNext()) {
			close(eldest.next());
			eldest.remove();
		}
	}

	private static final class Draw {
		Mesh mesh;
		net.minecraft.client.render.RenderLayer layer;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		int light;
		int overlay;
		float distance;
		int firstIndex;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
	}

	private static final java.util.ArrayList<Draw> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.blaze3d.buffers.GpuBuffer indexBuffer;
	private static java.nio.ByteBuffer indexBytes;

	public static boolean supported() {
		return true;
	}

	// Vanilla's writer for this item is skipped when this returns true.
	public static boolean record(net.minecraft.client.util.math.MatrixStack.Entry entry, int light, int overlay, int[] tints,
			java.util.List<net.minecraft.client.render.model.BakedQuad> quads, net.minecraft.client.render.RenderLayer layer,
			net.minecraft.client.render.item.ItemRenderState.Glint glint) {
		int n = quads.size();
		if (!ON || failed || !GpuMeshesModule.active || n < MIN_QUADS || glint != net.minecraft.client.render.item.ItemRenderState.Glint.NONE
				|| layer.getRenderPipeline() != net.minecraft.client.gl.RenderPipelines.RENDERTYPE_ITEM_ENTITY_TRANSLUCENT_CULL
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread() || offscreen()
				|| net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		org.joml.Matrix4f pose = entry.getPositionMatrix();
		if (pose.determinant3x3() <= 0f) {
			return false; // mirrored (or flat): vanilla's writer handles those
		}
		try {
			if (!allowed() || packShaders()) {
				return false;
			}
			Key key = new Key(quads.get(0), n, java.util.Arrays.hashCode(tints));
			Mesh mesh = MESHES.get(key);
			if (mesh == null) {
				mesh = build(quads, tints);
				MESHES.put(key, mesh);
				built++;
			}
			if (mesh == UNSUPPORTED) {
				return false;
			}
			Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
			d.mesh = mesh;
			d.layer = layer;
			d.pose.set(pose);
			d.light = light;
			d.overlay = overlay;
			d.distance = pose.m30() * pose.m30() + pose.m31() * pose.m31() + pose.m32() * pose.m32();
			PENDING.add(d);
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	private static boolean allowed() {
		if (allowed == null) {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			allowed = !loader.isModLoaded("vulkanmod") && !loader.isModLoaded("optifabric") && !loader.isModLoaded("oculus");
		}
		return allowed;
	}

	// A resource pack with its own item shader (special effects) must keep vanilla's path.
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/rendertype_item_entity_translucent_cull.vsh",
					"shaders/core/rendertype_item_entity_translucent_cull.fsh"}) {
				var resource = manager.getResource(net.minecraft.util.Identifier.ofVanilla(file));
				replaced |= resource.isPresent() && !"vanilla".equals(resource.get().getPackId());
			}
			packShaders = replaced;
		}
		return packShaders;
	}

	private static Mesh build(java.util.List<net.minecraft.client.render.model.BakedQuad> quads, int[] tints) {
		int n = quads.size();
		for (var quad : quads) {
			if (quad.lightEmission() > 0) {
				return UNSUPPORTED;
			}
		}
		var bytes = new net.minecraft.client.util.BufferAllocator(n * 4 * 36 + 256);
		try {
			var builder = new net.minecraft.client.render.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS,
					net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
			var identity = new net.minecraft.client.util.math.MatrixStack().peek();
			QuadOrder order = new QuadOrder(n);
			float[] centres = order.centres;
			for (int i = 0; i < n; i++) {
				var quad = quads.get(i);
				int index = quad.hasTint() ? quad.tintIndex() : -1;
				int color = index < 0 || tints == null || index >= tints.length ? -1 : tints[index];
				builder.quad(identity, quad, (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f,
						(color >>> 24) / 255f, 0xF000F0, net.minecraft.client.render.OverlayTexture.DEFAULT_UV);
				for (int v = 0; v < 4; v++) {
					//? if >=1.21.11 {
					var position = quad.getPosition(v);
					float px = position.x(), py = position.y(), pz = position.z();
					//?} else {
					/*// eight ints a vertex, the position first
					int[] data = quad.vertexData();
					float px = Float.intBitsToFloat(data[v * 8]), py = Float.intBitsToFloat(data[v * 8 + 1]),
							pz = Float.intBitsToFloat(data[v * 8 + 2]);
					*///?}
					centres[i * 3] += px / 4f;
					centres[i * 3 + 1] += py / 4f;
					centres[i * 3 + 2] += pz / 4f;
				}
			}
			try (var done = builder.endNullable()) {
				if (done == null) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.quads = n;
				mesh.order = order;
				mesh.sorted = seeThrough(quads, tints);
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, done.getBuffer());
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	public static void flushAll() {
		if (STATS && System.nanoTime() - lastStats > 5_000_000_000L) {
			lastStats = System.nanoTime();
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU item meshes: {} draws, {} meshes built, {} kept", drawn, built, MESHES.size());
			drawn = 0;
		}
		if (PENDING.isEmpty()) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		try {
			if (!failed) {
				draw();
			}
		} catch (Throwable t) {
			fail(t);
		} finally {
			recycle();
		}
	}

	private static void draw() {
		PENDING.sort((a, b) -> Float.compare(b.distance, a.distance)); // far to near
		var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
		var white = new org.joml.Vector4f(1f, 1f, 1f, 1f);
		// everything that writes GPU memory happens before the pass opens: transforms and the indices
		writeIndices();
		int straight = 0;
		for (Draw d : PENDING) {
			straight = d.mesh.sorted ? straight : Math.max(straight, d.mesh.quads);
		}
		var sequential = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
		var plain = straight == 0 ? null : sequential.getIndexBuffer(straight * 6);
		for (Draw d : PENDING) {
			org.joml.Matrix4f view = new org.joml.Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).mul(d.pose);
			var offset = new org.joml.Vector3f(d.light & 0xFFFF, d.light >>> 16, (d.overlay & 0xFFFF) + (d.overlay >>> 16) * 16);
			//? if >=1.21.11 {
			d.transforms = uniforms.write(view, white, offset, new org.joml.Matrix4f(d.pose));
			//?} else {
			/*d.transforms = uniforms.write(view, white, offset, new org.joml.Matrix4f(d.pose),
					com.mojang.blaze3d.systems.RenderSystem.getShaderLineWidth());
			*///?}
		}
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		net.minecraft.client.render.RenderLayer layer = null;
		com.mojang.blaze3d.buffers.GpuBuffer bound = null;
		try {
			for (Draw d : PENDING) {
				if (d.layer != layer) {
					layer = d.layer;
					if (pass != null) {
						pass.close();
						pass = null;
					}
					//? if >=1.21.11 {
					var setup = ((net.veloclient.velo.client.mixin.GpuCosmeticsLayerAccessor) (Object) layer).velo$setup();
					var textures = setup.resolveTextures();
					var target = ((net.veloclient.velo.client.mixin.GpuCosmeticsSetupAccessor) (Object) setup).velo$outputTarget().getFramebuffer();
					//?} else {
					/*var textures = new com.mojang.blaze3d.textures.GpuTextureView[12];
					layer.startDrawing();
					try {
						for (int t = 0; t < textures.length; t++) {
							textures[t] = com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(t);
						}
					} finally {
						layer.endDrawing();
					}
					var phases = ((net.veloclient.velo.client.mixin.TurboEntityPhasesAccessor) (Object) layer).velo$phases();
					var target = ((net.veloclient.velo.client.mixin.TurboEntityTargetAccessor) (Object) phases).velo$target().get();
					*///?}
					pass = encoder.createRenderPass(() -> "Velo held meshes", target.getColorAttachmentView(), java.util.OptionalInt.empty(),
							target.useDepthAttachment ? target.getDepthAttachmentView() : null, java.util.OptionalDouble.empty());
					pass.setPipeline(pipeline());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					if (scissor.isEnabled()) {
						pass.enableScissor(scissor.getX(), scissor.getY(), scissor.getWidth(), scissor.getHeight());
					}
					//? if >=1.21.11 {
					for (var texture : textures.entrySet()) {
						pass.bindTexture(texture.getKey(), texture.getValue().textureView(), texture.getValue().sampler());
					}
					//?} else {
					/*for (int t = 0; t < textures.length; t++) {
						if (textures[t] != null) {
							pass.bindSampler("Sampler" + t, textures[t]);
						}
					}
					*///?}
					bound = null;
				}
				var indices = d.mesh.sorted ? indexBuffer : plain;
				if (bound != indices) {
					bound = indices;
					pass.setIndexBuffer(indices, d.mesh.sorted ? com.mojang.blaze3d.vertex.VertexFormat.IndexType.INT : sequential.getIndexType());
				}
				pass.setUniform("DynamicTransforms", d.transforms);
				pass.setVertexBuffer(0, d.mesh.vertices);
				pass.drawIndexed(0, d.firstIndex, d.mesh.quads * 6, 1);
				drawn++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	// Faces only need their order where one shows through another: pixels that are neither solid nor empty.
	private static boolean seeThrough(java.util.List<net.minecraft.client.render.model.BakedQuad> quads, int[] tints) {
		if (tints != null) {
			for (int tint : tints) {
				if (tint >>> 24 != 255 && tint != -1) {
					return true;
				}
			}
		}
		java.util.Set<Object> looked = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (var quad : quads) {
			var contents = quad.sprite().getContents();
			if (looked.add(contents)) {
				var image = ((net.veloclient.velo.client.mixin.TurboSpriteImageAccessor) (Object) contents).velo$image();
				for (int y = 0; y < image.getHeight(); y++) {
					for (int x = 0; x < image.getWidth(); x++) {
						int alpha = image.getColorArgb(x, y) >>> 24;
						if (alpha != 0 && alpha != 255) {
							return true;
						}
					}
				}
			}
		}
		return false;
	}

	// The quads of the see-through items back to front (as vanilla sorts this layer), all in one index buffer.
	private static void writeIndices() {
		int total = 0;
		for (Draw d : PENDING) {
			total += d.mesh.sorted ? d.mesh.quads : 0;
		}
		if (total == 0) {
			return;
		}
		long bytes = (long) total * 6 * 4;
		if (indexBuffer == null || indexBuffer.size() < bytes) {
			if (indexBuffer != null) {
				indexBuffer.close();
				org.lwjgl.system.MemoryUtil.memFree(indexBytes);
			}
			INDEX_UPLOAD.invalidate();
			int size = (int) Math.max(64 * 1024, Long.highestOneBit(bytes) << 1);
			indexBuffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh order",
					com.mojang.blaze3d.buffers.GpuBuffer.USAGE_INDEX | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, size);
			indexBytes = org.lwjgl.system.MemoryUtil.memAlloc(size);
		}
		INDEX_UPLOAD.begin();
		int written = 0;
		for (Draw d : PENDING) {
			if (!d.mesh.sorted) {
				d.firstIndex = 0;
				continue;
			}
			d.firstIndex = written;
			INDEX_UPLOAD.add(d.mesh.order.of(d.pose));
			written += d.mesh.quads * 6;
		}
		if (INDEX_UPLOAD.changed()) {
			INDEX_UPLOAD.fill(indexBytes, written);
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToBuffer(indexBuffer.slice(0, (int) (written * 4L)), indexBytes);
		}
		INDEX_UPLOAD.done();
	}

	// vanilla's item pipeline with the one change: the pose is applied by the vertex shader
	private static com.mojang.blaze3d.pipeline.RenderPipeline pipeline() {
		if (pipeline != null) {
			return pipeline;
		}
		var v = net.minecraft.client.gl.RenderPipelines.RENDERTYPE_ITEM_ENTITY_TRANSLUCENT_CULL;
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.util.Identifier.of("velo-client", "pipeline/held_item"))
				.withVertexShader(net.minecraft.util.Identifier.of("velo-client", "core/held_item_1211"))
				.withFragmentShader(v.getFragmentShader());
		for (var define : v.getShaderDefines().values().entrySet()) {
			b.withShaderDefine(define.getKey(), Float.parseFloat(define.getValue()));
		}
		for (String flag : v.getShaderDefines().flags()) {
			b.withShaderDefine(flag);
		}
		for (String sampler : v.getSamplers()) {
			b.withSampler(sampler);
		}
		for (var uniform : v.getUniforms()) {
			if (uniform.textureFormat() != null) {
				b.withUniform(uniform.name(), uniform.type(), uniform.textureFormat());
			} else {
				b.withUniform(uniform.name(), uniform.type());
			}
		}
		v.getBlendFunction().ifPresent(b::withBlend);
		b.withDepthTestFunction(v.getDepthTestFunction());
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withColorWrite(v.isWriteColor(), v.isWriteAlpha());
		b.withDepthWrite(v.isWriteDepth());
		b.withColorLogic(v.getColorLogic());
		b.withDepthBias(v.getDepthBiasScaleFactor(), v.getDepthBiasConstant());
		b.withVertexFormat(net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL,
				com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
		var made = b.build();
		var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(made);
		if (compiled == null || !compiled.isValid()) {
			throw new IllegalStateException("the held item pipeline doesn't compile");
		}
		pipeline = made;
		return made;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (their pose is an old frame's)
	public static void dropLeftovers() {
		if (!PENDING.isEmpty()) {
			recycle();
		}
	}

	private static void recycle() {
		for (Draw d : PENDING) {
			d.mesh = null;
			d.layer = null;
			d.transforms = null;
			if (SPARE.size() < 512) {
				SPARE.add(d);
			}
		}
		PENDING.clear();
		trim();
	}

	private static void close(Mesh mesh) {
		if (mesh != null && mesh.vertices != null) {
			mesh.vertices.close();
		}
	}

	// Resources reloaded: models were baked again and packs may have changed - start over.
	public static void clear() {
		for (Mesh mesh : MESHES.values()) {
			close(mesh);
		}
		MESHES.clear();
		packShaders = null;
		recycle();
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("item meshes", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU item meshes failed - back to the normal path for this session", t);
		}
	}
	//?} else if >=26.1 && <26.2 {
	/*// 26.1: items come through ItemFeatureRenderer with a render type per quad; a model whose quads all share one of the
	// two item types is taken, and drawn when its feature phase is done.
	private static boolean failed;
	private static Boolean packShaders;
	private static com.mojang.blaze3d.pipeline.RenderPipeline cutoutPipeline;
	private static com.mojang.blaze3d.pipeline.RenderPipeline translucentPipeline;
	private static final boolean STATS = Boolean.getBoolean("velo.heldStats");
	private static long lastStats;
	private static int drawn;
	private static int built;

	private static final class Mesh {
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		net.minecraft.client.renderer.rendertype.RenderType type;
		boolean translucent;
		int quads;
		QuadOrder order;
		int[] straight;
	}

	private static final Mesh UNSUPPORTED = new Mesh();

	private record Key(Object firstQuad, int size, int tints) {
	}

	private static final java.util.LinkedHashMap<Key, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true);

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void trim() {
		var eldest = MESHES.values().iterator();
		while (MESHES.size() > 512 && eldest.hasNext()) {
			close(eldest.next());
			eldest.remove();
		}
	}

	private static final class Draw {
		Mesh mesh;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		int light;
		float distance;
		int firstIndex;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
	}

	private static final java.util.ArrayList<Draw> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.blaze3d.buffers.GpuBuffer indexBuffer;
	private static java.nio.ByteBuffer indexBytes;

	public static boolean supported() {
		return true;
	}

	// Vanilla's writer for this item is skipped when this returns true.
	public static boolean record(net.minecraft.client.renderer.SubmitNodeStorage.ItemSubmit submit) {
		var quads = submit.quads();
		int n = quads.size();
		if (!ON || failed || !GpuMeshesModule.active || n < MIN_QUADS || submit.outlineColor() != 0
				|| firstPerson(submit.displayContext())
				|| submit.foilType() != net.minecraft.client.renderer.item.ItemStackRenderState.FoilType.NONE
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread() || offscreen()
				|| net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		org.joml.Matrix4f pose = submit.pose().pose();
		if (pose.determinant3x3() <= 0f) {
			return false; // mirrored (or flat): vanilla's writer handles those
		}
		try {
			if (packShaders()) {
				return false;
			}
			int[] tints = submit.tintLayers();
			Key key = new Key(quads.get(0), n, java.util.Arrays.hashCode(tints));
			Mesh mesh = MESHES.get(key);
			if (mesh == null) {
				mesh = build(quads, tints);
				MESHES.put(key, mesh);
				built++;
			}
			if (mesh == UNSUPPORTED) {
				return false;
			}
			Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
			d.mesh = mesh;
			d.pose.set(pose);
			d.light = submit.lightCoords();
			d.distance = pose.m30() * pose.m30() + pose.m31() * pose.m31() + pose.m32() * pose.m32();
			PENDING.add(d);
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				replaced |= resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId());
			}
			packShaders = replaced;
		}
		return packShaders;
	}

	private static Mesh build(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads, int[] tints) {
		var type = quads.get(0).materialInfo().itemRenderType();
		var pipeline = type.pipeline();
		if (pipeline != net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT
				&& pipeline != net.minecraft.client.renderer.RenderPipelines.ITEM_TRANSLUCENT) {
			return UNSUPPORTED;
		}
		for (var quad : quads) {
			var info = quad.materialInfo();
			if (info.lightEmission() > 0 || info.itemRenderType() != type) {
				return UNSUPPORTED;
			}
		}
		int n = quads.size();
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(n * 4 * 36 + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, type.format());
			var instance = new com.mojang.blaze3d.vertex.QuadInstance();
			instance.setLightCoords(0xF000F0);
			instance.setOverlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
			var identity = new com.mojang.blaze3d.vertex.PoseStack().last();
			QuadOrder order = new QuadOrder(n);
			for (int i = 0; i < n; i++) {
				var quad = quads.get(i);
				var info = quad.materialInfo();
				int index = info.isTinted() ? info.tintIndex() : -1;
				instance.setColor(index < 0 || tints == null || index >= tints.length ? -1 : tints[index]);
				builder.putBakedQuad(identity, quad, instance);
				for (int v = 0; v < 4; v++) {
					var position = quad.position(v);
					order.centres[i * 3] += position.x() / 4f;
					order.centres[i * 3 + 1] += position.y() / 4f;
					order.centres[i * 3 + 2] += position.z() / 4f;
				}
			}
			try (var done = builder.build()) {
				if (done == null) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.type = type;
				mesh.translucent = pipeline == net.minecraft.client.renderer.RenderPipelines.ITEM_TRANSLUCENT;
				mesh.quads = n;
				mesh.order = order;
				mesh.straight = QuadOrder.straight(n);
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, done.vertexBuffer());
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	public static void flushAll() {
		if (STATS && System.nanoTime() - lastStats > 5_000_000_000L) {
			lastStats = System.nanoTime();
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU item meshes: {} draws, {} meshes built, {} kept", drawn, built, MESHES.size());
			drawn = 0;
		}
		if (PENDING.isEmpty()) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		try {
			if (!failed) {
				draw();
			}
		} catch (Throwable t) {
			fail(t);
		} finally {
			recycle();
		}
	}

	private static void draw() {
		PENDING.sort((a, b) -> Float.compare(b.distance, a.distance)); // far to near
		var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
		var white = new org.joml.Vector4f(1f, 1f, 1f, 1f);
		// everything that writes GPU memory happens before the pass opens: transforms and the indices
		writeIndices();
		for (Draw d : PENDING) {
			var view = new org.joml.Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).mul(d.pose);
			d.transforms = uniforms.writeTransform(view, white, new org.joml.Vector3f(d.light & 0xFFFF, d.light >>> 16, 0f),
					new org.joml.Matrix4f(d.pose));
		}
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		net.minecraft.client.renderer.rendertype.RenderType type = null;
		try {
			for (Draw d : PENDING) {
				if (d.mesh.type != type) {
					type = d.mesh.type;
					if (pass != null) {
						pass.close();
						pass = null;
					}
					var setup = ((net.veloclient.velo.client.mixin.TurboEntityTypeAccessor) (Object) type).velo$state();
					var textures = setup.getTextures();
					var target = type.outputTarget().getRenderTarget();
					var pipeline = pipeline(d.mesh.translucent);
					pass = encoder.createRenderPass(() -> "Velo held meshes", target.getColorTextureView(), java.util.OptionalInt.empty(),
							target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
					pass.setPipeline(pipeline);
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					if (scissor.enabled()) {
						pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
					}
					for (var texture : textures.entrySet()) {
						pass.bindTexture(texture.getKey(), texture.getValue().textureView(), texture.getValue().sampler());
					}
					pass.setIndexBuffer(indexBuffer, com.mojang.blaze3d.vertex.VertexFormat.IndexType.INT);
				}
				pass.setUniform("DynamicTransforms", d.transforms);
				pass.setVertexBuffer(0, d.mesh.vertices);
				pass.drawIndexed(0, d.firstIndex, d.mesh.quads * 6, 1);
				drawn++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	private static void writeIndices() {
		int total = 0;
		for (Draw d : PENDING) {
			total += d.mesh.quads;
		}
		long bytes = (long) total * 6 * 4;
		if (indexBuffer == null || indexBuffer.size() < bytes) {
			if (indexBuffer != null) {
				indexBuffer.close();
				org.lwjgl.system.MemoryUtil.memFree(indexBytes);
			}
			INDEX_UPLOAD.invalidate();
			int size = (int) Math.max(64 * 1024, Long.highestOneBit(bytes) << 1);
			indexBuffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh order",
					com.mojang.blaze3d.buffers.GpuBuffer.USAGE_INDEX | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, size);
			indexBytes = org.lwjgl.system.MemoryUtil.memAlloc(size);
		}
		INDEX_UPLOAD.begin();
		int written = 0;
		for (Draw d : PENDING) {
			d.firstIndex = written;
			INDEX_UPLOAD.add(d.mesh.translucent ? d.mesh.order.of(d.pose) : d.mesh.straight);
			written += d.mesh.quads * 6;
		}
		if (INDEX_UPLOAD.changed()) {
			INDEX_UPLOAD.fill(indexBytes, written);
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToBuffer(indexBuffer.slice(0, written * 4L), indexBytes);
		}
		INDEX_UPLOAD.done();
	}

	// vanilla's item pipeline with the one change: the pose is applied by the vertex shader
	private static com.mojang.blaze3d.pipeline.RenderPipeline pipeline(boolean translucent) {
		var made = translucent ? translucentPipeline : cutoutPipeline;
		if (made != null) {
			return made;
		}
		var v = translucent ? net.minecraft.client.renderer.RenderPipelines.ITEM_TRANSLUCENT
				: net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT;
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client",
						translucent ? "pipeline/held_translucent" : "pipeline/held_cutout"))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/held_item_261"))
				.withFragmentShader(v.getFragmentShader());
		for (var define : v.getShaderDefines().values().entrySet()) {
			b.withShaderDefine(define.getKey(), Float.parseFloat(define.getValue()));
		}
		for (String flag : v.getShaderDefines().flags()) {
			b.withShaderDefine(flag);
		}
		for (String sampler : v.getSamplers()) {
			b.withSampler(sampler);
		}
		for (var uniform : v.getUniforms()) {
			if (uniform.textureFormat() != null) {
				b.withUniform(uniform.name(), uniform.type(), uniform.textureFormat());
			} else {
				b.withUniform(uniform.name(), uniform.type());
			}
		}
		b.withColorTargetState(v.getColorTargetState());
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withVertexFormat(v.getVertexFormat(), v.getVertexFormatMode());
		made = b.build();
		var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(made);
		if (compiled == null || !compiled.isValid()) {
			throw new IllegalStateException("the held item pipeline doesn't compile");
		}
		if (translucent) {
			translucentPipeline = made;
		} else {
			cutoutPipeline = made;
		}
		return made;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (their pose is an old frame's)
	public static void dropLeftovers() {
		if (!PENDING.isEmpty()) {
			recycle();
		}
	}

	private static void recycle() {
		for (Draw d : PENDING) {
			d.mesh = null;
			d.transforms = null;
			if (SPARE.size() < 512) {
				SPARE.add(d);
			}
		}
		PENDING.clear();
		trim();
	}

	private static void close(Mesh mesh) {
		if (mesh != null && mesh.vertices != null) {
			mesh.vertices.close();
		}
	}

	public static void clear() {
		for (Mesh mesh : MESHES.values()) {
			close(mesh);
		}
		MESHES.clear();
		packShaders = null;
		recycle();
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("item meshes", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU item meshes failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.3 && <26.4 {
	/*// 26.3 (renderpearl): items are recorded while vanilla prepares a frame, their uniforms written when it is done (no
	// pass may be open for that), and drawn into the pass vanilla hands the first solid item group. Cut-out items only:
	// that is what mobs hold; see-through ones stay on vanilla's path (they would need the OIT stages).
	private static boolean failed;
	private static Boolean packShaders;
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin;
	private static final boolean STATS = Boolean.getBoolean("velo.heldStats");
	private static long lastStats;
	private static int drawn;
	private static int built;

	private static final class Mesh {
		com.mojang.renderpearl.api.buffers.GpuBuffer vertices;
		net.minecraft.client.renderer.rendertype.RenderType type;
		int quads;
	}

	private static final Mesh UNSUPPORTED = new Mesh();

	private record Key(Object firstQuad, int size, int tints) {
	}

	private static final java.util.LinkedHashMap<Key, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true);

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void trim() {
		var eldest = MESHES.values().iterator();
		while (MESHES.size() > 512 && eldest.hasNext()) {
			close(eldest.next());
			eldest.remove();
		}
	}

	private static final class Draw {
		Mesh mesh;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		int light;
		int overlay;
		com.mojang.renderpearl.api.buffers.GpuBufferSlice transforms;
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	private static final java.util.ArrayList<Draw> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static Object recording;
	private static Object owner;
	private static long ownerSince;
	private static int prepDepth;
	private static boolean done;

	public static boolean supported() {
		return true;
	}

	public static void beginPrepare(Object context) {
		prepDepth++;
		if (owner != null && System.nanoTime() - ownerSince > 2_000_000_000L) {
			// a frame that was never finished (vanilla threw): drop it rather than stay off forever
			recycle();
			owner = null;
		}
		if (prepDepth == 1 && owner == null && !failed) {
			recycle();
			recording = context;
		}
	}

	public static void endPrepare(Object context) {
		prepDepth = Math.max(0, prepDepth - 1);
		if (context != recording) {
			return;
		}
		recording = null;
		if (PENDING.isEmpty()) {
			return;
		}
		try {
			var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
			var white = new org.joml.Vector4f(1f, 1f, 1f, 1f);
			var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
			int maxQuads = 0;
			net.minecraft.client.renderer.rendertype.RenderType type = null;
			net.minecraft.client.renderer.rendertype.PreparedRenderType prepared = null;
			for (Draw d : PENDING) {
				if (d.mesh.type != type) {
					type = d.mesh.type;
					prepared = type.prepare(); // writes uniforms: before any pass opens
				}
				d.prepared = prepared;
				d.transforms = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose), white,
						new org.joml.Vector3f(d.light & 0xFFFF, d.light >>> 16, d.overlay), new org.joml.Matrix4f(d.pose));
				maxQuads = Math.max(maxQuads, d.mesh.quads);
			}
			var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
			sequential = indices.getBuffer(maxQuads * 6);
			sequentialType = indices.type();
			twin(PENDING.get(0).mesh.type); // compiled outside the pass too
			owner = context;
			ownerSince = System.nanoTime();
			done = false;
		} catch (Throwable t) {
			fail(t);
			recycle();
		}
	}

	// Vanilla's writer for this item is skipped when this returns true.
	public static boolean record(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit) {
		var quads = submit.quads();
		int n = quads.size();
		if (!ON || failed || !GpuMeshesModule.active || n < MIN_QUADS || recording == null || prepDepth != 1 || submit.outlineColor() != 0
				|| submit.foilType() != net.minecraft.client.renderer.item.ItemStackRenderState.FoilType.NONE
				|| submit.displayContext() == net.minecraft.world.item.ItemDisplayContext.GUI || firstPerson(submit.displayContext())
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()
				|| net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()
				|| net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return false;
		}
		org.joml.Matrix4f pose = submit.pose().pose();
		if (pose.determinant3x3() <= 0f) {
			return false; // mirrored (or flat): vanilla's writer handles those
		}
		try {
			if (packShaders()) {
				return false;
			}
			int[] tints = submit.tintLayers();
			Key key = new Key(quads.get(0), n, java.util.Arrays.hashCode(tints));
			Mesh mesh = MESHES.get(key);
			if (mesh == null) {
				mesh = build(quads, tints);
				MESHES.put(key, mesh);
				built++;
			}
			if (mesh == UNSUPPORTED) {
				return false;
			}
			Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
			d.mesh = mesh;
			d.pose.set(pose);
			d.light = submit.lightCoords();
			d.overlay = submit.overlayCoords();
			PENDING.add(d);
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				replaced |= resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId());
			}
			packShaders = replaced;
		}
		return packShaders;
	}

	private static Mesh build(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads, int[] tints) {
		var type = quads.get(0).materialInfo().itemRenderType();
		if (type.pipeline() != net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT) {
			return UNSUPPORTED;
		}
		for (var quad : quads) {
			var info = quad.materialInfo();
			if (info.lightEmission() > 0 || info.itemRenderType() != type) {
				return UNSUPPORTED;
			}
		}
		int n = quads.size();
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(n * 4 * 48 + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, type.format());
			var instance = new com.mojang.blaze3d.vertex.QuadInstance();
			instance.setLightCoords(0xF000F0);
			instance.setOverlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
			var identity = new com.mojang.blaze3d.vertex.PoseStack().last();
			for (var quad : quads) {
				var info = quad.materialInfo();
				int index = info.isTinted() ? info.tintIndex() : -1;
				instance.setColor(index < 0 || tints == null || index >= tints.length ? -1 : tints[index]);
				builder.putBakedQuad(identity, quad, instance);
			}
			try (var made = builder.build()) {
				if (made == null) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.type = type;
				mesh.quads = n;
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh",
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, made.vertexBuffer());
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// After vanilla's item group: the outline groups run in passes of their own, and an OIT stage is no place for these.
	public static void draw(Object context, net.minecraft.client.renderer.oit.OitStage stage, com.mojang.renderpearl.api.commands.RenderPass pass,
			java.util.List<?> submits) {
		if (context != owner || owner == null || failed || done || stage != null) {
			return;
		}
		if (!submits.isEmpty() && submits.get(0) instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit first
				&& first.outlineColor() != 0) {
			return;
		}
		done = true;
		try {
			pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(twin));
			com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
			pass.setIndexBuffer(sequential, sequentialType);
			net.minecraft.client.renderer.rendertype.PreparedRenderType prepared = null;
			for (Draw d : PENDING) {
				if (d.prepared != prepared) {
					prepared = d.prepared;
					var scissor = prepared.scissorState();
					if (scissor.enabled()) {
						pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
					}
					for (var texture : prepared.textures()) {
						pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
					}
				}
				pass.setUniform("DynamicTransforms", d.transforms);
				pass.setVertexBuffer(0, d.mesh.vertices.slice());
				pass.drawIndexed(d.mesh.quads * 6, 1, 0, 0, 0);
				drawn++;
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	public static void finish(Object context) {
		if (context != owner || owner == null) {
			return;
		}
		owner = null;
		recycle();
		if (STATS && System.nanoTime() - lastStats > 5_000_000_000L) {
			lastStats = System.nanoTime();
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU item meshes: {} draws, {} meshes built, {} kept", drawn, built, MESHES.size());
			drawn = 0;
		}
	}

	// vanilla's cut-out item pipeline with the one change: the pose is applied by the vertex shader
	private static void twin(net.minecraft.client.renderer.rendertype.RenderType type) {
		if (twin != null) {
			return;
		}
		var v = net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT;
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/held_cutout"))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/held_item_rp"))
				.withFragmentShader(v.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT));
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		var targets = v.getColorTargetStates();
		for (int i = 0; i < targets.size(); i++) {
			if (targets.get(i) != null) {
				b.withColorTargetState(i, targets.get(i));
			} else {
				b.withUnusedColorTargetState(i);
			}
		}
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		if (v.pushConstantSize() > 0) {
			b.withPushConstantSize(v.pushConstantSize());
		}
		b.withVertexBinding(0, type.format());
		b.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		var made = b.build();
		if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(made) == null) {
			throw new IllegalStateException("the held item pipeline doesn't compile");
		}
		twin = made;
	}

	private static void recycle() {
		for (Draw d : PENDING) {
			d.mesh = null;
			d.transforms = null;
			d.prepared = null;
			if (SPARE.size() < 512) {
				SPARE.add(d);
			}
		}
		PENDING.clear();
		trim();
	}

	private static void close(Mesh mesh) {
		if (mesh != null && mesh.vertices != null) {
			mesh.vertices.close();
		}
	}

	public static void clear() {
		recycle();
		owner = null;
		recording = null;
		prepDepth = 0;
		for (Mesh mesh : MESHES.values()) {
			close(mesh);
		}
		MESHES.clear();
		packShaders = null;
		twin = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("item meshes", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU item meshes failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.4 {
	/*// 26.3 (renderpearl): items are recorded while vanilla prepares a frame, their uniforms written when it is done (no
	// pass may be open for that), and drawn into the pass vanilla hands the first solid item group. Cut-out items only:
	// that is what mobs hold; see-through ones stay on vanilla's path (they would need the OIT stages).
	private static boolean failed;
	private static Boolean packShaders;
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin;
	private static final boolean STATS = Boolean.getBoolean("velo.heldStats");
	private static long lastStats;
	private static int drawn;
	private static int built;

	private static final class Mesh {
		com.mojang.renderpearl.api.buffers.GpuBuffer vertices;
		net.minecraft.client.renderer.rendertype.RenderType type;
		int quads;
	}

	private static final Mesh UNSUPPORTED = new Mesh();

	private record Key(Object firstQuad, int size, int tints) {
	}

	private static final java.util.LinkedHashMap<Key, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true);

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void trim() {
		var eldest = MESHES.values().iterator();
		while (MESHES.size() > 512 && eldest.hasNext()) {
			close(eldest.next());
			eldest.remove();
		}
	}

	private static final class Draw {
		Mesh mesh;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		int light;
		int overlay;
		com.mojang.renderpearl.api.buffers.GpuBufferSlice transforms;
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	private static final java.util.ArrayList<Draw> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static Object recording;
	private static Object owner;
	private static long ownerSince;
	private static int prepDepth;
	private static boolean done;

	public static boolean supported() {
		return true;
	}

	public static void beginPrepare(Object context) {
		prepDepth++;
		if (owner != null && System.nanoTime() - ownerSince > 2_000_000_000L) {
			// a frame that was never finished (vanilla threw): drop it rather than stay off forever
			recycle();
			owner = null;
		}
		if (prepDepth == 1 && owner == null && !failed) {
			recycle();
			recording = context;
		}
	}

	public static void endPrepare(Object context) {
		prepDepth = Math.max(0, prepDepth - 1);
		if (context != recording) {
			return;
		}
		recording = null;
		if (PENDING.isEmpty()) {
			return;
		}
		try {
			var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
			var white = new org.joml.Vector4f(1f, 1f, 1f, 1f);
			var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
			int maxQuads = 0;
			net.minecraft.client.renderer.rendertype.RenderType type = null;
			net.minecraft.client.renderer.rendertype.PreparedRenderType prepared = null;
			for (Draw d : PENDING) {
				if (d.mesh.type != type) {
					type = d.mesh.type;
					prepared = type.prepare(); // writes uniforms: before any pass opens
				}
				d.prepared = prepared;
				d.transforms = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose), white,
						new org.joml.Vector3f(d.light & 0xFFFF, d.light >>> 16, d.overlay), new org.joml.Matrix4f(d.pose));
				maxQuads = Math.max(maxQuads, d.mesh.quads);
			}
			var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
			sequential = indices.getBuffer(maxQuads * 6);
			sequentialType = indices.type();
			twin(PENDING.get(0).mesh.type); // compiled outside the pass too
			owner = context;
			ownerSince = System.nanoTime();
			done = false;
		} catch (Throwable t) {
			fail(t);
			recycle();
		}
	}

	// Vanilla's writer for this item is skipped when this returns true.
	public static boolean record(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit) {
		var quads = submit.quads();
		int n = quads.size();
		if (!ON || failed || !GpuMeshesModule.active || n < MIN_QUADS || recording == null || prepDepth != 1 || submit.outlineColor() != 0
				|| submit.foilType() != net.minecraft.client.renderer.item.ItemStackRenderState.FoilType.NONE
				|| submit.displayContext() == net.minecraft.world.item.ItemDisplayContext.GUI || firstPerson(submit.displayContext())
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()
				|| net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()
				|| net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return false;
		}
		org.joml.Matrix4f pose = submit.pose().pose();
		if (pose.determinant3x3() <= 0f) {
			return false; // mirrored (or flat): vanilla's writer handles those
		}
		try {
			if (packShaders()) {
				return false;
			}
			int[] tints = submit.tintLayers();
			Key key = new Key(quads.get(0), n, java.util.Arrays.hashCode(tints));
			Mesh mesh = MESHES.get(key);
			if (mesh == null) {
				mesh = build(quads, tints);
				MESHES.put(key, mesh);
				built++;
			}
			if (mesh == UNSUPPORTED) {
				return false;
			}
			Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
			d.mesh = mesh;
			d.pose.set(pose);
			d.light = submit.lightCoords();
			d.overlay = submit.overlayCoords();
			PENDING.add(d);
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				replaced |= resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId());
			}
			packShaders = replaced;
		}
		return packShaders;
	}

	private static Mesh build(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads, int[] tints) {
		var type = quads.get(0).materialInfo().itemRenderType();
		if (type.pipeline() != net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT) {
			return UNSUPPORTED;
		}
		for (var quad : quads) {
			var info = quad.materialInfo();
			if (info.lightEmission() > 0 || info.itemRenderType() != type) {
				return UNSUPPORTED;
			}
		}
		int n = quads.size();
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(n * 4 * 48 + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, type.format());
			var instance = new com.mojang.blaze3d.vertex.QuadInstance();
			instance.setLightCoords(0xF000F0);
			instance.setOverlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
			var identity = new com.mojang.blaze3d.vertex.PoseStack().last();
			for (var quad : quads) {
				var info = quad.materialInfo();
				int index = info.isTinted() ? info.tintIndex() : -1;
				instance.setColor(index < 0 || tints == null || index >= tints.length ? -1 : tints[index]);
				builder.putBakedQuad(identity, quad, instance);
			}
			try (var made = builder.build()) {
				if (made == null) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.type = type;
				mesh.quads = n;
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo held mesh",
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, made.vertexBuffer());
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// After vanilla's item group: the outline groups run in passes of their own, and an OIT stage is no place for these.
	public static void draw(Object context, net.minecraft.client.renderer.oit.OitStage stage, com.mojang.renderpearl.api.commands.RenderPass pass,
			java.util.List<?> submits) {
		if (context != owner || owner == null || failed || done || stage != null) {
			return;
		}
		if (!submits.isEmpty() && submits.get(0) instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit first
				&& first.outlineColor() != 0) {
			return;
		}
		done = true;
		try {
			pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(twin));
			com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
			pass.setIndexBuffer(sequential, sequentialType);
			net.minecraft.client.renderer.rendertype.PreparedRenderType prepared = null;
			for (Draw d : PENDING) {
				if (d.prepared != prepared) {
					prepared = d.prepared;
					for (var texture : prepared.textures()) {
						pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
					}
				}
				pass.setUniform("DynamicTransforms", d.transforms);
				pass.setVertexBuffer(0, d.mesh.vertices.slice());
				pass.drawIndexed(d.mesh.quads * 6, 1, 0, 0, 0);
				drawn++;
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	public static void finish(Object context) {
		if (context != owner || owner == null) {
			return;
		}
		owner = null;
		recycle();
		if (STATS && System.nanoTime() - lastStats > 5_000_000_000L) {
			lastStats = System.nanoTime();
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU item meshes: {} draws, {} meshes built, {} kept", drawn, built, MESHES.size());
			drawn = 0;
		}
	}

	// vanilla's cut-out item pipeline with the one change: the pose is applied by the vertex shader
	private static void twin(net.minecraft.client.renderer.rendertype.RenderType type) {
		if (twin != null) {
			return;
		}
		var v = net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT;
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/held_cutout"))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/held_item_rp"))
				.withFragmentShader(v.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT));
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		var targets = v.getColorTargetStates();
		for (int i = 0; i < targets.size(); i++) {
			if (targets.get(i) != null) {
				b.withColorTargetState(i, targets.get(i));
			} else {
				b.withUnusedColorTargetState(i);
			}
		}
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		if (v.pushConstantSize() > 0) {
			b.withPushConstantSize(v.pushConstantSize());
		}
		b.withVertexBinding(0, type.format());
		b.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		var made = b.build();
		if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(made) == null) {
			throw new IllegalStateException("the held item pipeline doesn't compile");
		}
		twin = made;
	}

	private static void recycle() {
		for (Draw d : PENDING) {
			d.mesh = null;
			d.transforms = null;
			d.prepared = null;
			if (SPARE.size() < 512) {
				SPARE.add(d);
			}
		}
		PENDING.clear();
		trim();
	}

	private static void close(Mesh mesh) {
		if (mesh != null && mesh.vertices != null) {
			mesh.vertices.close();
		}
	}

	public static void clear() {
		recycle();
		owner = null;
		recording = null;
		prepDepth = 0;
		for (Mesh mesh : MESHES.values()) {
			close(mesh);
		}
		MESHES.clear();
		packShaders = null;
		twin = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("item meshes", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU item meshes failed - back to the normal path for this session", t);
		}
	}
	*///?} else {
	/*public static void clear() {
	}

	public static boolean supported() {
		return false;
	}
	*///?}
}
