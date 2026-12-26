package net.veloclient.velo.client.modules.performance;

/**
 * Velo GPU Block Displays - block display entities (what server spawns are decorated with) drawn instanced from meshes
 * that live on the graphics card.
 *
 * <p>Vanilla rebuilds every block display every frame: copies its model (Fabric's mesh, an immutable copy per display per
 * frame), queues a submit, then Sodium decodes every quad and writes every vertex through the display's matrix on the
 * CPU. A spawn of 225 displays is built from ~15 block states. Here each block state's geometry is captured once - by the
 * very renderer that would draw it (Sodium's / Fabric's block model renderer, or vanilla's), into a buffer of our own,
 * with an identity pose and no light - and kept on the GPU. Per frame a display is only its matrix (3 rows) and its light:
 * 64 bytes instead of ~2 KB of vertices; all displays of one block state are one instanced draw.
 *
 * <p>Drawn with a twin of vanilla's own item pipeline (same fragment shader, blend, depth, cull, defines; only the vertex
 * shader is {@code velo-client:core/block_display_gpu}) with vanilla's uniforms and textures for the render type, after
 * vanilla's solid features. The shader does what the CPU did per vertex: the matrix, the normal (quantised like the vertex
 * buffer stores it), and the light as the per-component maximum of the quad's own light (emissive / light emission, as
 * captured) and the display's light.
 *
 * <p>Stays on vanilla's path, per display: glowing (outline), translucent models (sorted with other translucent things),
 * special block models (chests, beds, skulls - GPU entities take those), models that aren't vanilla's plain block models
 * (connected textures, modded models), a block state seen for the first time (its mesh is captured during that frame),
 * other passes (shadow maps, GUI), other threads. For the whole session (logged once): -Dvelo.noGpuBlockDisplays=true, the
 * Performance Boost switch, a GPU that isn't a known dedicated card, mods that render blocks themselves, unknown mixins on
 * the display / block model classes, a pack replacing the item shaders, a twin that doesn't compile, any exception.
 * 26.2 and 26.3 (26.3 draws into the pass vanilla's solid features ran in); 1.21.11 and 26.1 below.
 */
public final class GpuBlockDisplays {

	/** Kill switch for the whole feature (vanilla path everywhere). */
	public static final boolean KILL = Boolean.getBoolean("velo.noGpuBlockDisplays");

	/** The block state a block display's render state was extracted from (mixin on its render state). */
	public interface Keyed {
		Object velo$block();

		void velo$setBlock(Object state);

		/** The display's StaticDisplays record (26.2), null elsewhere. */
		Object velo$frozen();

		void velo$setFrozen(Object frozen);
	}

	/** A block-model feature renderer that can write one submit into the capture buffer (mixin on RenderTypeFeatureRenderer). */
	public interface CaptureHost {
		void velo$capture(Object context, java.util.List<?> submits);
	}

	private GpuBlockDisplays() {
	}

	//? if >=26.2 && <26.3 {
	/*private static final boolean FORCE = Boolean.getBoolean("velo.gpuBlockDisplaysForce");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	// Bench: in-run A/B - on in even, off in odd wall-clock periods of this many ms (0 = off); PerfAB name "blockdisplays".
	private static final long AB_MS = Long.getLong("velo.gpuBlockDisplaysAB", 0L);
	private static final boolean PERF_AB = net.veloclient.velo.client.util.PerfAB.listed("blockdisplays");
	private static final int TEXELS = 4;              // per instance: three rows of the pose, then the light
	private static final int STRIDE = 36;             // DefaultVertexFormat.ENTITY
	private static final int MAX_INSTANCES = 1 << 16;
	private static final int MAX_MESHES = 1024;
	private static final int PENDING = 0;
	private static final int READY = 1;
	private static final int UNSUPPORTED = 2;

	private static volatile boolean failed;
	private static String gateReason;                 // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		int status;
		int id;
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quadCount;
		int[] tints;
		net.minecraft.client.renderer.rendertype.RenderType type;
		org.joml.Matrix4fc transformation;
		com.mojang.blaze3d.pipeline.RenderPipeline twin;
		// until captured: what vanilla would have submitted for it
		java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts;
		Object fabricMesh;
	}

	private static final java.util.IdentityHashMap<Object, Mesh> MESHES = new java.util.IdentityHashMap<>();
	private static final java.util.ArrayList<Mesh> TO_CAPTURE = new java.util.ArrayList<>();
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static Object modelSet;
	private static int nextMeshId = 1;

	// ---------------------------------------------------------------- this frame's instances

	private static Object storage;                    // the SubmitNodeStorage this frame's displays were taken from
	private static float[] data = new float[TEXELS * 4 * 256];
	private static Mesh[] iMesh = new Mesh[256];
	private static int count;
	private static boolean uploaded;
	private static final org.joml.Matrix4f SCRATCH = new org.joml.Matrix4f();

	// stats (renderProfile)
	private static long lastLog;
	private static int statFrames;
	private static int statInstances;
	private static int statDraws;
	private static int statCaptured;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[9];
	private static int statRecorded;
	private static long lastRejectLog;

	// renderProfile: why a display went to vanilla's path (0 off, 1 other pass / thread, 2 glowing, 3 special / empty,
	// 4 translucent / render type, 5 first sighting (being captured), 6 unsupported model, 7 tint / transform differs,
	// 8 too many)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			logRejects();
		}
		return false;
	}

	private static void logRejects() {
		long now = System.nanoTime();
		if (now - lastRejectLog > 10_000_000_000L) {
			lastRejectLog = now;
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: recorded {}, vanilla {} (reasons {}), meshes {}", statRecorded,
					java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS), MESHES.size());
			java.util.Arrays.fill(REJECTS, 0);
			statRecorded = 0;
		}
	}

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuBlockDisplays || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (PERF_AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	// The item pipeline's twin compiled at first activation (usually while the world loads); one that doesn't compile turns
	// the feature off for the session.
	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			var vanilla = net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT;
			if (!TWINS.containsKey(vanilla)) {
				var twin = twin(vanilla);
				var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
				if (compiled == null || !compiled.isValid()) {
					gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
					return;
				}
				TWINS.put(vanilla, twin);
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	// Mods that render block models / entities themselves, or replace the renderer.
	private static final String[] MODS = {"oculus", "optifabric", "vulkanmod", "immersive_portals", "imm_ptl_core", "flywheel"};
	// Mixins on the hooked classes that are known to keep vanilla's semantics.
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.", "net.fabricmc.fabric."};

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod)) {
					return "mod " + mod + " renders blocks itself";
				}
			}
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			boolean discrete = info.type() == com.mojang.blaze3d.systems.DeviceType.DISCRETE || AutoVulkan.goodVulkanGpu(info.name());
			if (!discrete || !AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (never risk the low end)
				return "not a known dedicated GPU (" + info.name() + ", " + info.type() + ")";
			}
			for (String cls : new String[] {"net/minecraft/client/renderer/entity/DisplayRenderer$BlockDisplayRenderer",
					"net/minecraft/client/renderer/entity/DisplayRenderer", "net/minecraft/client/renderer/block/BlockModelRenderState",
					"net/minecraft/client/renderer/block/model/BlockStateModelWrapper", "net/minecraft/client/renderer/feature/BlockModelFeatureRenderer",
					"net/minecraft/client/renderer/feature/RenderTypeFeatureRenderer"}) {
				var classInfo = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(cls);
				if (classInfo == null) {
					continue;
				}
				for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(classInfo)) {
					String name = mixin.getClassName();
					boolean safe = false;
					for (String prefix : SAFE_MIXINS) {
						safe |= name.startsWith(prefix);
					}
					if (!safe) {
						return "mixin " + name + " on " + cls;
					}
				}
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// ---------------------------------------------------------------- recording (BlockDisplayRenderer.submitInner)

	// Vanilla's submit for this display is skipped when this returns true.
	public static boolean submit(net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state,
			com.mojang.blaze3d.vertex.PoseStack poseStack, Object collector, int lightCoords) {
		if (!active()) {
			return reject(0);
		}
		if (state.outlineColor != 0) {
			return reject(2);
		}
		// Velo Shaders brings its own entity/item shading (not measured with the twin): vanilla's path while it's on
		if (net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return reject(0);
		}
		// only the world's own storage (not Velo Shaders' shadow storage, GUI or another dispatcher), on the render thread
		if (collector == null || collector.getClass() != net.minecraft.client.renderer.SubmitNodeStorage.class || offscreen()
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(1);
		}
		if (storage != null && storage != collector) {
			if (uploaded) {
				return reject(1); // another storage's frame is between prepare and close
			}
			reset(); // a storage that was never prepared (aborted frame, world change): its instances are stale
		}
		Object block = ((Keyed) state).velo$block();
		if (block == null) {
			return reject(3);
		}
		try {
			if (packShaders()) {
				return reject(4);
			}
			var model = state.blockModel;
			var access = (net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor) model;
			if (access.velo$specialRenderer() != null) {
				return reject(3);
			}
			var type = access.velo$renderType();
			if (type == null || type.hasBlending()) {
				return reject(4);
			}
			Object set = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet();
			if (set != modelSet) {
				dropMeshes();
				modelSet = set;
			}
			Mesh mesh = MESHES.get(block);
			if (mesh == null) {
				if (MESHES.size() >= MAX_MESHES) {
					return reject(8);
				}
				mesh = toCapture(model, access, (net.minecraft.world.level.block.state.BlockState) block, type);
				MESHES.put(block, mesh);
				return reject(mesh.status == PENDING ? 5 : 6);
			}
			if (mesh.status != READY) {
				return reject(mesh.status == PENDING ? 5 : 6);
			}
			if (mesh.type != type || mesh.transformation != access.velo$transformation() || !sameTints(mesh.tints, model.tintLayers())) {
				return reject(7);
			}
			if (count >= MAX_INSTANCES) {
				return reject(8);
			}
			if (count == iMesh.length) {
				iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
				data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
			}
			// the pose vanilla would write the vertices with: the display's, times the block model's own transformation
			org.joml.Matrix4f m = SCRATCH.set(poseStack.last().pose());
			if (mesh.transformation != null) {
				m.mul(mesh.transformation);
			}
			int light = net.minecraft.util.LightCoordsUtil.max(lightCoords, model.blockLightCoords);
			float[] d = data;
			int o = count * TEXELS * 4;
			d[o] = m.m00();
			d[o + 1] = m.m10();
			d[o + 2] = m.m20();
			d[o + 3] = m.m30();
			d[o + 4] = m.m01();
			d[o + 5] = m.m11();
			d[o + 6] = m.m21();
			d[o + 7] = m.m31();
			d[o + 8] = m.m02();
			d[o + 9] = m.m12();
			d[o + 10] = m.m22();
			d[o + 11] = m.m32();
			d[o + 12] = light & 0xFFFF;
			d[o + 13] = light >>> 16 & 0xFFFF;
			d[o + 14] = 0f;
			d[o + 15] = 0f;
			iMesh[count++] = mesh;
			storage = collector;
			statRecorded++;
			Object frozen = ((Keyed) state).velo$frozen();
			if (frozen != null) {
				var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().position();
				StaticDisplays.recorded(frozen, mesh, m, light, state.x - cam.x, state.y - cam.y, state.z - cam.z, state);
			}
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// Velo static displays: a frozen display's instance, recorded by an earlier frame (local = its pose rows without the
	// camera offset), into this frame of the level's storage. False: vanilla draws it.
	public static boolean replay(Object meshObject, float[] local, int light, double dx, double dy, double dz) {
		if (!(meshObject instanceof Mesh mesh) || mesh.status != READY || mesh.vertices == null || count >= MAX_INSTANCES) {
			return false;
		}
		Object level = ((net.veloclient.velo.client.mixin.TurboLevelStorageAccessor) net.minecraft.client.Minecraft.getInstance().levelRenderer)
				.velo$submitNodeStorage();
		if (storage != null && storage != level) {
			if (uploaded) {
				return false;
			}
			reset();
		}
		if (count == iMesh.length) {
			iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
			data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
		}
		float[] d = data;
		int o = count * TEXELS * 4;
		System.arraycopy(local, 0, d, o, 12);
		d[o + 3] += (float) dx;
		d[o + 7] += (float) dy;
		d[o + 11] += (float) dz;
		d[o + 12] = light & 0xFFFF;
		d[o + 13] = light >>> 16 & 0xFFFF;
		d[o + 14] = 0f;
		d[o + 15] = 0f;
		iMesh[count++] = mesh;
		storage = level;
		return true;
	}

	private static boolean sameTints(int[] baked, it.unimi.dsi.fastutil.ints.IntList now) {
		int n = now.size();
		if (baked.length != n) {
			return false;
		}
		for (int i = 0; i < n; i++) {
			if (baked[i] != now.getInt(i)) {
				return false;
			}
		}
		return true;
	}

	private static java.lang.reflect.Field fabricMeshField;
	private static boolean fabricMeshLooked;
	private static java.lang.reflect.Field wrappedModelField;
	private static boolean wrappedModelLooked;

	// A block state seen for the first time: vanilla draws it this frame; its geometry is captured at the next prepare.
	private static Mesh toCapture(net.minecraft.client.renderer.block.BlockModelRenderState model,
			net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor access, net.minecraft.world.level.block.state.BlockState block,
			net.minecraft.client.renderer.rendertype.RenderType type) throws ReflectiveOperationException {
		Mesh mesh = new Mesh();
		mesh.status = UNSUPPORTED;
		// only vanilla's plain block models: their geometry depends on the block state alone (connected textures, modded and
		// randomised-per-frame models keep vanilla's path)
		Object blockModel = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet().get(block);
		if (blockModel == null || blockModel.getClass() != net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class) {
			return mesh;
		}
		if (!wrappedModelLooked) {
			wrappedModelLooked = true;
			for (var f : net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class.getDeclaredFields()) {
				if (net.minecraft.client.renderer.block.dispatch.BlockStateModel.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					wrappedModelField = f;
				}
			}
		}
		if (wrappedModelField == null) {
			return mesh;
		}
		Object inner = wrappedModelField.get(blockModel);
		if (inner == null || !inner.getClass().getName().startsWith("net.minecraft.")) {
			return mesh;
		}
		var kind = kind(type);
		if (kind == null) {
			return mesh;
		}
		if (!fabricMeshLooked) {
			fabricMeshLooked = true;
			for (var f : net.minecraft.client.renderer.block.BlockModelRenderState.class.getDeclaredFields()) {
				if (net.fabricmc.fabric.api.client.renderer.v1.mesh.MeshView.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					fabricMeshField = f;
				}
			}
		}
		Object fabric = fabricMeshField == null ? null : fabricMeshField.get(model);
		if (fabric instanceof net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh mutable && mutable.size() > 0) {
			mesh.fabricMesh = mutable.immutableCopy();
		} else if (fabric != null && !(fabric instanceof net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh)) {
			return mesh; // a mesh type we don't know how to copy
		}
		var parts = access.velo$modelParts();
		mesh.parts = parts == null ? java.util.List.of() : java.util.List.copyOf(parts);
		if (mesh.fabricMesh == null && mesh.parts.isEmpty()) {
			return mesh;
		}
		var tintList = model.tintLayers();
		mesh.tints = tintList.toIntArray();
		mesh.type = type;
		mesh.transformation = access.velo$transformation();
		mesh.twin = kind;
		mesh.status = PENDING;
		TO_CAPTURE.add(mesh);
		return mesh;
	}

	// ---------------------------------------------------------------- capture (the real block-model renderer, our buffer)

	private static com.mojang.blaze3d.vertex.BufferBuilder capture;
	private static net.minecraft.client.renderer.rendertype.RenderType captureType;
	private static boolean captureOther;

	public static boolean capturing() {
		return capture != null;
	}

	// RenderTypeFeatureRenderer.getVertexBuilder while capturing: every write goes into the capture buffer.
	public static com.mojang.blaze3d.vertex.VertexConsumer captureBuffer(net.minecraft.client.renderer.rendertype.RenderType type) {
		if (type != captureType) {
			captureOther = true;
		}
		return capture;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void captureAll(Object context, net.minecraft.client.renderer.feature.FeatureRendererMap renderers) {
		for (Mesh mesh : TO_CAPTURE) {
			if (mesh.status != PENDING) {
				continue;
			}
			mesh.status = UNSUPPORTED;
			var pose = new com.mojang.blaze3d.vertex.PoseStack().last();
			var type = mesh.type;
			net.minecraft.client.renderer.feature.submit.SubmitNode submit;
			if (mesh.fabricMesh != null) {
				submit = new net.fabricmc.fabric.api.client.renderer.v1.render.submit.ExtendedBlockModelSubmit(pose, layer -> type, mesh.parts,
						(net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh) mesh.fabricMesh, mesh.tints, 0,
						net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null);
			} else {
				submit = new net.minecraft.client.renderer.feature.BlockModelFeatureRenderer.Submit(pose, type, mesh.parts, mesh.tints, 0,
						net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null);
			}
			mesh.parts = null;
			mesh.fabricMesh = null;
			var renderer = renderers.get((net.minecraft.client.renderer.feature.FeatureRendererType) submit.featureType());
			if (!(renderer instanceof CaptureHost host)) {
				continue;
			}
			var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(16 * 1024);
			try {
				capture = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.PrimitiveTopology.QUADS,
						com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
				captureType = type;
				captureOther = false;
				host.velo$capture(context, java.util.List.of(submit));
				var builder = capture;
				capture = null;
				if (captureOther) {
					continue;
				}
				try (var built = builder.build()) {
					if (built == null) {
						continue;
					}
					java.nio.ByteBuffer vb = built.vertexBuffer();
					int vertices = vb.remaining() / STRIDE;
					if (vertices % 4 != 0 || vertices == 0 || vb.remaining() % STRIDE != 0) {
						continue;
					}
					mesh.quadCount = vertices / 4;
					mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU block display mesh",
							com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, vb);
					mesh.id = nextMeshId++;
					mesh.status = READY;
					statCaptured++;
				}
			} finally {
				capture = null;
				captureType = null;
				bytes.close();
			}
		}
		TO_CAPTURE.clear();
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ITEM_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/item");
	private static com.mojang.blaze3d.pipeline.BindGroupLayout veloLayout;

	// The twin of the type's pipeline, or null when the type isn't vanilla's item pipeline shape.
	private static com.mojang.blaze3d.pipeline.RenderPipeline kind(net.minecraft.client.renderer.rendertype.RenderType type) {
		var vanilla = type.pipeline();
		if (type.isOutline() || type.hasBlending() || type.primitiveTopology() != com.mojang.blaze3d.PrimitiveTopology.QUADS
				|| type.format() != com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY || !ITEM_VSH.equals(vanilla.getVertexShader())) {
			return null;
		}
		var bindings = vanilla.getVertexFormatBindings();
		for (int i = 1; i < bindings.length; i++) {
			if (bindings[i] != null) {
				return null;
			}
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla);
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
			if (compiled == null || !compiled.isValid()) {
				throw new IllegalStateException("Velo GPU block display pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		return twin;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		if (veloLayout == null) {
			veloLayout = com.mojang.blaze3d.pipeline.BindGroupLayout.builder()
					.withUniform("VeloBatch", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloInstances", com.mojang.blaze3d.shaders.UniformType.TEXEL_BUFFER, com.mojang.blaze3d.GpuFormat.RGBA32_FLOAT)
					.build();
		}
		var loc = v.getLocation();
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_block_display/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/block_display_gpu"))
				.withFragmentShader(v.getFragmentShader());
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			String value = e.getValue();
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(value));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(value));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		b.withBindGroupLayout(veloLayout);
		var targets = v.getColorTargetStates();
		for (int i = 0; i < targets.length; i++) {
			if (targets[i] != null) {
				b.withColorTargetState(i, targets[i]);
			} else {
				b.withUnusedColorTargetState(i);
			}
		}
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
		b.withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS);
		return b.build();
	}

	// ---------------------------------------------------------------- prepare (FeatureRenderDispatcher.prepareFrameWithContext RETURN)

	private static final class Draw {
		Mesh mesh;
		int base;          // first texel
		int instances;
		int slot;          // VeloBatch slot
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	private static final java.util.ArrayList<Draw> DRAWS = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> PREPARED = new java.util.IdentityHashMap<>();
	// per-frame buffers rotate over RING sets: a frame never rewrites a buffer an earlier frame's draws may still read
	private static final int RING = 4;
	private static final com.mojang.blaze3d.buffers.GpuBuffer[][] RING_BUFFERS = new com.mojang.blaze3d.buffers.GpuBuffer[RING][2];
	private static int ringAt;
	private static com.mojang.blaze3d.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.blaze3d.buffers.GpuBuffer batchBuffer;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer batchBytes;
	private static float[] ordered = new float[TEXELS * 4 * 256];
	private static long[] keys = new long[256];
	private static com.mojang.blaze3d.buffers.GpuBuffer sequential;
	private static com.mojang.blaze3d.IndexType sequentialType;
	private static int align;

	// Captures the meshes seen for the first time, then - for the frame the displays were taken from - sorts the instances
	// by mesh, uploads them and prepares the render types (no pass is open here).
	public static void prepare(Object context, Object frameStorage, net.minecraft.client.renderer.feature.FeatureRendererMap renderers) {
		if (failed) {
			if (frameStorage == storage) {
				reset();
			}
			return;
		}
		try {
			if (!TO_CAPTURE.isEmpty() && !offscreen()) {
				captureAll(context, renderers);
			}
			if (frameStorage != storage || count == 0 || uploaded) {
				return;
			}
			upload();
		} catch (Throwable t) {
			fail(t);
			reset();
		}
	}

	private static void upload() {
		long started = PROFILE ? System.nanoTime() : 0L;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		RING_BUFFERS[ringAt][0] = instanceBuffer;
		RING_BUFFERS[ringAt][1] = batchBuffer;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt][0];
		batchBuffer = RING_BUFFERS[ringAt][1];
		if (align == 0) {
			align = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		}
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		if (ordered.length < count * TEXELS * 4) {
			ordered = new float[count * 2 * TEXELS * 4];
		}
		for (int i = 0; i < count; i++) {
			keys[i] = (long) iMesh[i].id << 32 | i;
		}
		java.util.Arrays.sort(keys, 0, count);
		Draw current = null;
		int maxQuads = 0;
		for (int k = 0; k < count; k++) {
			int i = (int) keys[k];
			Mesh mesh = iMesh[i];
			if (current == null || current.mesh != mesh) {
				current = SPARE.poll();
				if (current == null) {
					current = new Draw();
				}
				current.mesh = mesh;
				current.base = k * TEXELS;
				current.instances = 0;
				DRAWS.add(current);
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, i * TEXELS * 4, ordered, k * TEXELS * 4, TEXELS * 4);
			current.instances++;
		}
		long instBytes = (long) count * TEXELS * 16;
		if (instanceBuffer == null || instanceBuffer.size() < instBytes) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU block display instances", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(16 * 1024, Long.highestOneBit(Math.max(1, instBytes - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(16 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, count * TEXELS * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		long slotBytes = (long) DRAWS.size() * align;
		if (batchBuffer == null || batchBuffer.size() < slotBytes) {
			if (batchBuffer != null) {
				batchBuffer.close();
			}
			batchBuffer = device.createBuffer(() -> "Velo GPU block display batches", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(align * 64L, Long.highestOneBit(Math.max(1, slotBytes - 1)) << 1));
		}
		if (batchBytes == null || batchBytes.capacity() < slotBytes) {
			if (batchBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(batchBytes);
			}
			batchBytes = org.lwjgl.system.MemoryUtil.memCalloc((int) Math.max(align * 64L, slotBytes * 2));
		}
		batchBytes.clear();
		int slot = 0;
		for (Draw d : DRAWS) {
			d.slot = slot;
			batchBytes.putInt(slot * align, d.base);
			slot++;
			var type = d.mesh.type;
			var prepared = PREPARED.get(type);
			if (prepared == null) {
				prepared = type.prepare(); // writes uniforms: before any pass opens
				PREPARED.put(type, prepared);
			}
			d.prepared = prepared;
		}
		batchBytes.position(0).limit((int) slotBytes);
		device.createCommandEncoder().writeToBuffer(batchBuffer.slice(0, slotBytes), batchBytes);
		var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
		sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
		sequentialType = seq.type();
		uploaded = true;
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	// ---------------------------------------------------------------- drawing (PreparedFrame.executeSolid TAIL)

	// After vanilla's solid features of the frame the displays were taken from (same targets, same depth).
	public static void draw(Object frameStorage) {
		if (frameStorage != storage || !uploaded || DRAWS.isEmpty()) {
			return;
		}
		long started = PROFILE ? System.nanoTime() : 0L;
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		com.mojang.blaze3d.pipeline.RenderPipeline pipe = null;
		try {
			for (Draw d : DRAWS) {
				var prepared = d.prepared;
				var target = prepared.outputTarget().getRenderTarget();
				if (pass == null || target != passTarget) {
					if (pass != null) {
						pass.close();
					}
					// the same attachments PreparedRenderType.drawFromBuffer picks
					var color = com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
							? com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride : target.getColorTextureView();
					var depth = target.useDepth ? (com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null
							? com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride : target.getDepthTextureView()) : null;
					pass = encoder.createRenderPass(() -> "Velo GPU block displays", color, java.util.Optional.empty(), depth, java.util.OptionalDouble.empty());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					pass.setUniform("VeloInstances", instanceBuffer);
					pass.setIndexBuffer(sequential, sequentialType);
					passTarget = target;
					pipe = null;
				}
				if (pipe != d.mesh.twin) {
					pipe = d.mesh.twin;
					pass.setPipeline(pipe);
				}
				var scissor = prepared.scissorState();
				if (scissor.enabled()) {
					pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
				} else {
					pass.disableScissor();
				}
				for (var texture : prepared.textures()) {
					pass.bindTexture(texture.name(), texture.textureView(), texture.sampler());
				}
				pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
				pass.setUniform("VeloBatch", batchBuffer.slice((long) d.slot * align, 16));
				pass.setVertexBuffer(0, d.mesh.vertices.slice());
				pass.drawIndexed(d.mesh.quadCount * 6, d.instances, 0, 0, 0);
				statDraws++;
			}
		} catch (Throwable t) {
			fail(t);
		} finally {
			if (pass != null) {
				pass.close();
			}
			if (PROFILE) {
				statDrawNs += System.nanoTime() - started;
			}
		}
	}

	// PreparedFrame.close: the frame the displays were taken from is done - the next one starts empty.
	public static void endFrame(Object frameStorage) {
		if (frameStorage != storage) {
			return;
		}
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: {} instances / {} draws per frame, {} meshes ({} captured), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), statCaptured, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statUploadNs = 0;
				statDrawNs = 0;
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statCaptured = 0;
			}
		}
		reset();
	}

	private static void reset() {
		for (Draw d : DRAWS) {
			d.mesh = null;
			d.prepared = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		DRAWS.clear();
		PREPARED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		count = 0;
		uploaded = false;
		storage = null;
	}

	// A resource pack or shader pack with its own item / lighting shaders keeps vanilla's path (the twin copies vanilla's
	// fragment shader but brings its own vertex shader - a pack's vertex shader would be skipped).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh", "shaders/include/light.glsl", "shaders/include/fog.glsl",
					"shaders/include/sample_lightmap.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/projection.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays: a pack replaces the item shaders - block displays stay on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	private static void dropMeshes() {
		for (Mesh mesh : MESHES.values()) {
			// a mesh this frame still draws keeps its buffer (a reload between a display's submit and its draw - at most
			// one small buffer left to the GC)
			if (mesh.vertices != null && !inFrame(mesh)) {
				mesh.vertices.close();
				mesh.vertices = null;
				mesh.status = UNSUPPORTED;
			}
		}
		MESHES.clear();
		TO_CAPTURE.clear();
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	// Resource reload: shaders/packs/models may have changed, meshes are captured again on demand.
	public static void clear() {
		reset();
		dropMeshes();
		TWINS.clear();
		packShaders = null;
		modelSet = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("block displays", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU block displays failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.3 && <26.4 {
	/*// 26.3 (renderpearl): the same as 26.2 - captured once per block state through the dispatcher's own block model
	// renderers, uploaded when vanilla finished preparing the frame (nothing may be written to a buffer while a pass is open) -
	// but drawn into the pass vanilla's solid features ran in (PreparedFrame.executeSolid TAIL): 26.3 hands every phase the
	// open pass, and with Improved Transparency the translucent phases run in OIT passes of their own afterwards.
	private static final boolean FORCE = Boolean.getBoolean("velo.gpuBlockDisplaysForce");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	// Bench: in-run A/B - on in even, off in odd wall-clock periods of this many ms (0 = off); PerfAB name "blockdisplays".
	private static final long AB_MS = Long.getLong("velo.gpuBlockDisplaysAB", 0L);
	private static final boolean PERF_AB = net.veloclient.velo.client.util.PerfAB.listed("blockdisplays");
	private static final int TEXELS = 4;              // per instance: three rows of the pose, then the light
	private static final int STRIDE = 36;             // DefaultVertexFormat.ENTITY
	private static final int MAX_INSTANCES = 1 << 16;
	private static final int MAX_MESHES = 1024;
	private static final int PENDING = 0;
	private static final int READY = 1;
	private static final int UNSUPPORTED = 2;

	private static volatile boolean failed;
	private static String gateReason;                 // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		int status;
		int id;
		com.mojang.renderpearl.api.buffers.GpuBuffer vertices;
		int quadCount;
		int[] tints;
		net.minecraft.client.renderer.rendertype.RenderType type;
		org.joml.Matrix4fc transformation;
		com.mojang.renderpearl.api.pipeline.RenderPipeline twin;
		// until captured: what vanilla would have submitted for it
		java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts;
		Object fabricMesh;
	}

	private static final java.util.IdentityHashMap<Object, Mesh> MESHES = new java.util.IdentityHashMap<>();
	private static final java.util.ArrayList<Mesh> TO_CAPTURE = new java.util.ArrayList<>();
	private static final java.util.Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static Object modelSet;
	private static int nextMeshId = 1;

	// ---------------------------------------------------------------- this frame's instances

	private static Object storage;                    // the SubmitNodeStorage this frame's displays were taken from
	private static float[] data = new float[TEXELS * 4 * 256];
	private static Mesh[] iMesh = new Mesh[256];
	private static int count;
	private static boolean uploaded;
	private static final org.joml.Matrix4f SCRATCH = new org.joml.Matrix4f();

	// stats (renderProfile)
	private static long lastLog;
	private static int statFrames;
	private static int statInstances;
	private static int statDraws;
	private static int statCaptured;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[9];
	private static int statRecorded;
	private static long lastRejectLog;

	// renderProfile: why a display went to vanilla's path (0 off, 1 other pass / thread, 2 glowing, 3 special / empty,
	// 4 translucent / render type, 5 first sighting (being captured), 6 unsupported model, 7 tint / transform differs,
	// 8 too many)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			logRejects();
		}
		return false;
	}

	private static void logRejects() {
		long now = System.nanoTime();
		if (now - lastRejectLog > 10_000_000_000L) {
			lastRejectLog = now;
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: recorded {}, vanilla {} (reasons {}), meshes {}", statRecorded,
					java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS), MESHES.size());
			java.util.Arrays.fill(REJECTS, 0);
			statRecorded = 0;
		}
	}

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuBlockDisplays || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (PERF_AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	// The item pipeline's twin compiled at first activation (usually while the world loads); one that doesn't compile turns
	// the feature off for the session.
	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			var vanilla = net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT;
			if (!TWINS.containsKey(vanilla)) {
				var twin = twin(vanilla);
				if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
					gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
					return;
				}
				TWINS.put(vanilla, twin);
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	// Mods that render block models / entities themselves, or replace the renderer.
	private static final String[] MODS = {"oculus", "optifabric", "vulkanmod", "immersive_portals", "imm_ptl_core", "flywheel"};
	// Mixins on the hooked classes that are known to keep vanilla's semantics.
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.", "net.fabricmc.fabric."};

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod)) {
					return "mod " + mod + " renders blocks itself";
				}
			}
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			boolean discrete = info.type() == com.mojang.renderpearl.api.device.DeviceType.DISCRETE || AutoVulkan.goodVulkanGpu(info.name());
			if (!discrete || !AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (never risk the low end)
				return "not a known dedicated GPU (" + info.name() + ", " + info.type() + ")";
			}
			for (String cls : new String[] {"net/minecraft/client/renderer/entity/DisplayRenderer$BlockDisplayRenderer",
					"net/minecraft/client/renderer/entity/DisplayRenderer", "net/minecraft/client/renderer/block/BlockModelRenderState",
					"net/minecraft/client/renderer/block/model/BlockStateModelWrapper", "net/minecraft/client/renderer/feature/BlockModelFeatureRenderer",
					"net/minecraft/client/renderer/feature/RenderTypeFeatureRenderer"}) {
				var classInfo = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(cls);
				if (classInfo == null) {
					continue;
				}
				for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(classInfo)) {
					String name = mixin.getClassName();
					boolean safe = false;
					for (String prefix : SAFE_MIXINS) {
						safe |= name.startsWith(prefix);
					}
					if (!safe) {
						return "mixin " + name + " on " + cls;
					}
				}
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// ---------------------------------------------------------------- recording (BlockDisplayRenderer.submitInner)

	// Vanilla's submit for this display is skipped when this returns true.
	public static boolean submit(net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state,
			com.mojang.blaze3d.vertex.PoseStack poseStack, Object collector, int lightCoords) {
		if (!active()) {
			return reject(0);
		}
		if (state.outlineColor != 0) {
			return reject(2);
		}
		// Velo Shaders brings its own entity/item shading (not measured with the twin): vanilla's path while it's on
		if (net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return reject(0);
		}
		// only the world's own storage (not Velo Shaders' shadow storage, GUI or another dispatcher), on the render thread
		if (collector == null || collector.getClass() != net.minecraft.client.renderer.SubmitNodeStorage.class || offscreen()
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(1);
		}
		if (storage != null && storage != collector) {
			if (uploaded) {
				return reject(1); // another storage's frame is between prepare and close
			}
			reset(); // a storage that was never prepared (aborted frame, world change): its instances are stale
		}
		Object block = ((Keyed) state).velo$block();
		if (block == null) {
			return reject(3);
		}
		try {
			if (packShaders()) {
				return reject(4);
			}
			var model = state.blockModel;
			var access = (net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor) model;
			if (access.velo$specialRenderer() != null) {
				return reject(3);
			}
			var type = access.velo$renderType();
			if (type == null || type.hasBlending()) {
				return reject(4);
			}
			Object set = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet();
			if (set != modelSet) {
				dropMeshes();
				modelSet = set;
			}
			Mesh mesh = MESHES.get(block);
			if (mesh == null) {
				if (MESHES.size() >= MAX_MESHES) {
					return reject(8);
				}
				mesh = toCapture(model, access, (net.minecraft.world.level.block.state.BlockState) block, type);
				MESHES.put(block, mesh);
				return reject(mesh.status == PENDING ? 5 : 6);
			}
			if (mesh.status != READY) {
				return reject(mesh.status == PENDING ? 5 : 6);
			}
			if (mesh.type != type || mesh.transformation != access.velo$transformation() || !sameTints(mesh.tints, model.tintLayers())) {
				return reject(7);
			}
			if (count >= MAX_INSTANCES) {
				return reject(8);
			}
			if (count == iMesh.length) {
				iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
				data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
			}
			// the pose vanilla would write the vertices with: the display's, times the block model's own transformation
			org.joml.Matrix4f m = SCRATCH.set(poseStack.last().pose());
			if (mesh.transformation != null) {
				m.mul(mesh.transformation);
			}
			int light = net.minecraft.util.LightCoordsUtil.max(lightCoords, model.blockLightCoords);
			float[] d = data;
			int o = count * TEXELS * 4;
			d[o] = m.m00();
			d[o + 1] = m.m10();
			d[o + 2] = m.m20();
			d[o + 3] = m.m30();
			d[o + 4] = m.m01();
			d[o + 5] = m.m11();
			d[o + 6] = m.m21();
			d[o + 7] = m.m31();
			d[o + 8] = m.m02();
			d[o + 9] = m.m12();
			d[o + 10] = m.m22();
			d[o + 11] = m.m32();
			d[o + 12] = light & 0xFFFF;
			d[o + 13] = light >>> 16 & 0xFFFF;
			d[o + 14] = 0f;
			d[o + 15] = 0f;
			iMesh[count++] = mesh;
			storage = collector;
			statRecorded++;
			Object frozen = ((Keyed) state).velo$frozen();
			if (frozen != null) {
				var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().position();
				StaticDisplays.recorded(frozen, mesh, m, light, state.x - cam.x, state.y - cam.y, state.z - cam.z, state);
			}
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// Velo static displays: a frozen display's instance, recorded by an earlier frame (local = its pose rows without the
	// camera offset), into this frame of the level's storage. False: vanilla draws it.
	public static boolean replay(Object meshObject, float[] local, int light, double dx, double dy, double dz) {
		if (!(meshObject instanceof Mesh mesh) || mesh.status != READY || mesh.vertices == null || count >= MAX_INSTANCES) {
			return false;
		}
		Object level = ((net.veloclient.velo.client.mixin.TurboLevelStorageAccessor) net.minecraft.client.Minecraft.getInstance().levelRenderer)
				.velo$submitNodeStorage();
		if (storage != null && storage != level) {
			if (uploaded) {
				return false;
			}
			reset();
		}
		if (count == iMesh.length) {
			iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
			data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
		}
		float[] d = data;
		int o = count * TEXELS * 4;
		System.arraycopy(local, 0, d, o, 12);
		d[o + 3] += (float) dx;
		d[o + 7] += (float) dy;
		d[o + 11] += (float) dz;
		d[o + 12] = light & 0xFFFF;
		d[o + 13] = light >>> 16 & 0xFFFF;
		d[o + 14] = 0f;
		d[o + 15] = 0f;
		iMesh[count++] = mesh;
		storage = level;
		return true;
	}

	private static boolean sameTints(int[] baked, it.unimi.dsi.fastutil.ints.IntList now) {
		int n = now.size();
		if (baked.length != n) {
			return false;
		}
		for (int i = 0; i < n; i++) {
			if (baked[i] != now.getInt(i)) {
				return false;
			}
		}
		return true;
	}

	private static java.lang.reflect.Field fabricMeshField;
	private static boolean fabricMeshLooked;
	private static java.lang.reflect.Field wrappedModelField;
	private static boolean wrappedModelLooked;

	// A block state seen for the first time: vanilla draws it this frame; its geometry is captured at the next prepare.
	private static Mesh toCapture(net.minecraft.client.renderer.block.BlockModelRenderState model,
			net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor access, net.minecraft.world.level.block.state.BlockState block,
			net.minecraft.client.renderer.rendertype.RenderType type) throws ReflectiveOperationException {
		Mesh mesh = new Mesh();
		mesh.status = UNSUPPORTED;
		// only vanilla's plain block models: their geometry depends on the block state alone (connected textures, modded and
		// randomised-per-frame models keep vanilla's path)
		Object blockModel = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet().get(block);
		if (blockModel == null || blockModel.getClass() != net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class) {
			return mesh;
		}
		if (!wrappedModelLooked) {
			wrappedModelLooked = true;
			for (var f : net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class.getDeclaredFields()) {
				if (net.minecraft.client.renderer.block.dispatch.BlockStateModel.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					wrappedModelField = f;
				}
			}
		}
		if (wrappedModelField == null) {
			return mesh;
		}
		Object inner = wrappedModelField.get(blockModel);
		if (inner == null || !inner.getClass().getName().startsWith("net.minecraft.")) {
			return mesh;
		}
		var kind = kind(type);
		if (kind == null) {
			return mesh;
		}
		if (!fabricMeshLooked) {
			fabricMeshLooked = true;
			for (var f : net.minecraft.client.renderer.block.BlockModelRenderState.class.getDeclaredFields()) {
				if (net.fabricmc.fabric.api.client.renderer.v1.mesh.MeshView.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					fabricMeshField = f;
				}
			}
		}
		Object fabric = fabricMeshField == null ? null : fabricMeshField.get(model);
		if (fabric instanceof net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh mutable && mutable.size() > 0) {
			mesh.fabricMesh = mutable.immutableCopy();
		} else if (fabric != null && !(fabric instanceof net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh)) {
			return mesh; // a mesh type we don't know how to copy
		}
		var parts = access.velo$modelParts();
		mesh.parts = parts == null ? java.util.List.of() : java.util.List.copyOf(parts);
		if (mesh.fabricMesh == null && mesh.parts.isEmpty()) {
			return mesh;
		}
		var tintList = model.tintLayers();
		mesh.tints = tintList.toIntArray();
		mesh.type = type;
		mesh.transformation = access.velo$transformation();
		mesh.twin = kind;
		mesh.status = PENDING;
		TO_CAPTURE.add(mesh);
		return mesh;
	}

	// ---------------------------------------------------------------- capture (the real block-model renderer, our buffer)

	private static com.mojang.blaze3d.vertex.BufferBuilder capture;
	private static net.minecraft.client.renderer.rendertype.RenderType captureType;
	private static boolean captureOther;

	public static boolean capturing() {
		return capture != null;
	}

	// RenderTypeFeatureRenderer.getVertexBuilder while capturing: every write goes into the capture buffer.
	public static com.mojang.blaze3d.vertex.VertexConsumer captureBuffer(net.minecraft.client.renderer.rendertype.RenderType type) {
		if (type != captureType) {
			captureOther = true;
		}
		return capture;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void captureAll(Object context, net.minecraft.client.renderer.feature.FeatureRendererMap renderers) {
		for (Mesh mesh : TO_CAPTURE) {
			if (mesh.status != PENDING) {
				continue;
			}
			mesh.status = UNSUPPORTED;
			var pose = new com.mojang.blaze3d.vertex.PoseStack().last();
			var type = mesh.type;
			net.minecraft.client.renderer.feature.submit.SubmitNode submit;
			if (mesh.fabricMesh != null) {
				submit = new net.fabricmc.fabric.api.client.renderer.v1.render.submit.ExtendedBlockModelSubmit(pose, layer -> type, mesh.parts,
						(net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh) mesh.fabricMesh, mesh.tints, 0,
						net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null);
			} else {
				submit = new net.minecraft.client.renderer.feature.BlockModelFeatureRenderer.Submit(pose, type, mesh.parts, mesh.tints, 0,
						net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null);
			}
			mesh.parts = null;
			mesh.fabricMesh = null;
			var renderer = renderers.get((net.minecraft.client.renderer.feature.FeatureRendererType) submit.featureType());
			if (!(renderer instanceof CaptureHost host)) {
				continue;
			}
			var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(16 * 1024);
			try {
				capture = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
						com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
				captureType = type;
				captureOther = false;
				host.velo$capture(context, java.util.List.of(submit));
				var builder = capture;
				capture = null;
				if (captureOther) {
					continue;
				}
				try (var built = builder.build()) {
					if (built == null) {
						continue;
					}
					java.nio.ByteBuffer vb = built.vertexBuffer();
					int vertices = vb.remaining() / STRIDE;
					if (vertices % 4 != 0 || vertices == 0 || vb.remaining() % STRIDE != 0) {
						continue;
					}
					mesh.quadCount = vertices / 4;
					mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU block display mesh",
							com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, vb);
					mesh.id = nextMeshId++;
					mesh.status = READY;
					statCaptured++;
				}
			} finally {
				capture = null;
				captureType = null;
				bytes.close();
			}
		}
		TO_CAPTURE.clear();
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ITEM_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/item");
	private static com.mojang.renderpearl.api.pipeline.BindGroupLayout veloLayout;

	// The twin of the type's pipeline, or null when the type isn't vanilla's item pipeline shape.
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline kind(net.minecraft.client.renderer.rendertype.RenderType type) {
		var vanilla = type.pipeline();
		if (type.isOutline() || type.hasBlending() || type.primitiveTopology() != com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS
				|| type.format() != com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY || !ITEM_VSH.equals(vanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX))) {
			return null;
		}
		var bindings = vanilla.getVertexFormatBindings();
		for (int i = 1; i < bindings.size(); i++) {
			if (bindings.get(i) != null) {
				return null;
			}
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla);
			if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
				throw new IllegalStateException("Velo GPU block display pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		return twin;
	}

	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v) {
		if (veloLayout == null) {
			veloLayout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
					.withUniform("VeloBatch", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloInstances", com.mojang.renderpearl.api.pipeline.UniformType.TEXEL_BUFFER, com.mojang.renderpearl.api.GpuFormat.RGBA32_FLOAT)
					.build();
		}
		var loc = v.getLocation();
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_block_display/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/block_display_gpu_rp"))
				.withFragmentShader(v.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT));
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			String value = e.getValue();
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(value));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(value));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		b.withBindGroupLayout(veloLayout);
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
		b.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
		b.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		return b.build();
	}

	// ---------------------------------------------------------------- prepare (FeatureRenderDispatcher.prepareFrameWithContext RETURN)

	private static final class Draw {
		Mesh mesh;
		int base;          // first texel
		int instances;
		int slot;          // VeloBatch slot
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	private static final java.util.ArrayList<Draw> DRAWS = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> PREPARED = new java.util.IdentityHashMap<>();
	// per-frame buffers rotate over RING sets: a frame never rewrites a buffer an earlier frame's draws may still read
	private static final int RING = 4;
	private static final com.mojang.renderpearl.api.buffers.GpuBuffer[][] RING_BUFFERS = new com.mojang.renderpearl.api.buffers.GpuBuffer[RING][2];
	private static int ringAt;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer batchBuffer;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer batchBytes;
	private static float[] ordered = new float[TEXELS * 4 * 256];
	private static long[] keys = new long[256];
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static int align;

	// Captures the meshes seen for the first time, then - for the frame the displays were taken from - sorts the instances
	// by mesh, uploads them and prepares the render types (no pass is open here).
	public static void prepare(Object context, Object frameStorage, net.minecraft.client.renderer.feature.FeatureRendererMap renderers) {
		if (failed) {
			if (frameStorage == storage) {
				reset();
			}
			return;
		}
		try {
			if (!TO_CAPTURE.isEmpty() && !offscreen()) {
				captureAll(context, renderers);
			}
			if (frameStorage != storage || count == 0 || uploaded) {
				return;
			}
			upload();
		} catch (Throwable t) {
			fail(t);
			reset();
		}
	}

	private static void upload() {
		long started = PROFILE ? System.nanoTime() : 0L;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		RING_BUFFERS[ringAt][0] = instanceBuffer;
		RING_BUFFERS[ringAt][1] = batchBuffer;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt][0];
		batchBuffer = RING_BUFFERS[ringAt][1];
		if (align == 0) {
			align = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		}
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		if (ordered.length < count * TEXELS * 4) {
			ordered = new float[count * 2 * TEXELS * 4];
		}
		for (int i = 0; i < count; i++) {
			keys[i] = (long) iMesh[i].id << 32 | i;
		}
		java.util.Arrays.sort(keys, 0, count);
		Draw current = null;
		int maxQuads = 0;
		for (int k = 0; k < count; k++) {
			int i = (int) keys[k];
			Mesh mesh = iMesh[i];
			if (current == null || current.mesh != mesh) {
				current = SPARE.poll();
				if (current == null) {
					current = new Draw();
				}
				current.mesh = mesh;
				current.base = k * TEXELS;
				current.instances = 0;
				DRAWS.add(current);
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, i * TEXELS * 4, ordered, k * TEXELS * 4, TEXELS * 4);
			current.instances++;
		}
		long instBytes = (long) count * TEXELS * 16;
		if (instanceBuffer == null || instanceBuffer.size() < instBytes) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU block display instances", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
					| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(16 * 1024, Long.highestOneBit(Math.max(1, instBytes - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(16 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, count * TEXELS * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		long slotBytes = (long) DRAWS.size() * align;
		if (batchBuffer == null || batchBuffer.size() < slotBytes) {
			if (batchBuffer != null) {
				batchBuffer.close();
			}
			batchBuffer = device.createBuffer(() -> "Velo GPU block display batches", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(align * 64L, Long.highestOneBit(Math.max(1, slotBytes - 1)) << 1));
		}
		if (batchBytes == null || batchBytes.capacity() < slotBytes) {
			if (batchBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(batchBytes);
			}
			batchBytes = org.lwjgl.system.MemoryUtil.memCalloc((int) Math.max(align * 64L, slotBytes * 2));
		}
		batchBytes.clear();
		int slot = 0;
		for (Draw d : DRAWS) {
			d.slot = slot;
			batchBytes.putInt(slot * align, d.base);
			slot++;
			var type = d.mesh.type;
			var prepared = PREPARED.get(type);
			if (prepared == null) {
				prepared = type.prepare(); // writes uniforms: before any pass opens
				PREPARED.put(type, prepared);
			}
			d.prepared = prepared;
		}
		batchBytes.position(0).limit((int) slotBytes);
		device.createCommandEncoder().writeToBuffer(batchBuffer.slice(0, slotBytes), batchBytes);
		var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
		sequentialType = seq.type();
		uploaded = true;
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	// ---------------------------------------------------------------- drawing (PreparedFrame.executeSolid TAIL)

	// After vanilla's solid features of the frame the displays were taken from, into the same pass (same targets, depth).
	public static void draw(Object frameStorage, com.mojang.renderpearl.api.commands.RenderPass pass) {
		if (frameStorage != storage || !uploaded || DRAWS.isEmpty() || failed) {
			return;
		}
		long started = PROFILE ? System.nanoTime() : 0L;
		com.mojang.renderpearl.api.pipeline.RenderPipeline pipe = null;
		try {
			pass.setIndexBuffer(sequential, sequentialType);
			for (Draw d : DRAWS) {
				var prepared = d.prepared;
				if (pipe != d.mesh.twin) {
					pipe = d.mesh.twin;
					pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipe));
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					pass.setUniform("VeloInstances", instanceBuffer);
				}
				// like vanilla's PreparedRenderType.draw: scissor only switched on
				var scissor = prepared.scissorState();
				if (scissor.enabled()) {
					pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
				}
				for (var texture : prepared.textures()) {
					pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
				}
				pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
				pass.setUniform("VeloBatch", batchBuffer.slice((long) d.slot * align, 16));
				pass.setVertexBuffer(0, d.mesh.vertices.slice());
				pass.drawIndexed(d.mesh.quadCount * 6, d.instances, 0, 0, 0);
				statDraws++;
			}
		} catch (Throwable t) {
			fail(t);
		} finally {
			if (PROFILE) {
				statDrawNs += System.nanoTime() - started;
			}
		}
	}

	// PreparedFrame.close: the frame the displays were taken from is done - the next one starts empty.
	public static void endFrame(Object frameStorage) {
		if (frameStorage != storage) {
			return;
		}
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: {} instances / {} draws per frame, {} meshes ({} captured), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), statCaptured, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statUploadNs = 0;
				statDrawNs = 0;
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statCaptured = 0;
			}
		}
		reset();
	}

	private static void reset() {
		for (Draw d : DRAWS) {
			d.mesh = null;
			d.prepared = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		DRAWS.clear();
		PREPARED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		count = 0;
		uploaded = false;
		storage = null;
	}

	// A resource pack or shader pack with its own item / lighting shaders keeps vanilla's path (the twin copies vanilla's
	// fragment shader but brings its own vertex shader - a pack's vertex shader would be skipped).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh", "shaders/include/light.glsl", "shaders/include/fog.glsl", "shaders/include/oit.glsl",
					"shaders/include/sample_lightmap.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/projection.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays: a pack replaces the item shaders - block displays stay on the normal path");
			}
		}
		return packShaders;
	}

	// 26.3 has no output texture overrides: the draw goes into the pass vanilla's solid features of the same frame used
	private static boolean offscreen() {
		return false;
	}

	private static void dropMeshes() {
		for (Mesh mesh : MESHES.values()) {
			// a mesh this frame still draws keeps its buffer (a reload between a display's submit and its draw - at most
			// one small buffer left to the GC)
			if (mesh.vertices != null && !inFrame(mesh)) {
				mesh.vertices.close();
				mesh.vertices = null;
				mesh.status = UNSUPPORTED;
			}
		}
		MESHES.clear();
		TO_CAPTURE.clear();
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	// Resource reload: shaders/packs/models may have changed, meshes are captured again on demand.
	public static void clear() {
		reset();
		dropMeshes();
		TWINS.clear();
		packShaders = null;
		modelSet = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("block displays", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU block displays failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.4 {
	/*// 26.3 (renderpearl): the same as 26.2 - captured once per block state through the dispatcher's own block model
	// renderers, uploaded when vanilla finished preparing the frame (nothing may be written to a buffer while a pass is open) -
	// but drawn into the pass vanilla's solid features ran in (PreparedFrame.executeSolid TAIL): 26.3 hands every phase the
	// open pass, and with Improved Transparency the translucent phases run in OIT passes of their own afterwards.
	private static final boolean FORCE = Boolean.getBoolean("velo.gpuBlockDisplaysForce");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	// Bench: in-run A/B - on in even, off in odd wall-clock periods of this many ms (0 = off); PerfAB name "blockdisplays".
	private static final long AB_MS = Long.getLong("velo.gpuBlockDisplaysAB", 0L);
	private static final boolean PERF_AB = net.veloclient.velo.client.util.PerfAB.listed("blockdisplays");
	private static final int TEXELS = 4;              // per instance: three rows of the pose, then the light
	private static final int STRIDE = 36;             // DefaultVertexFormat.ENTITY
	private static final int MAX_INSTANCES = 1 << 16;
	private static final int MAX_MESHES = 1024;
	private static final int PENDING = 0;
	private static final int READY = 1;
	private static final int UNSUPPORTED = 2;

	private static volatile boolean failed;
	private static String gateReason;                 // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		int status;
		int id;
		com.mojang.renderpearl.api.buffers.GpuBuffer vertices;
		int quadCount;
		int[] tints;
		net.minecraft.client.renderer.rendertype.RenderType type;
		org.joml.Matrix4fc transformation;
		com.mojang.renderpearl.api.pipeline.RenderPipeline twin;
		// until captured: what vanilla would have submitted for it
		java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts;
		Object fabricMesh;
	}

	private static final java.util.IdentityHashMap<Object, Mesh> MESHES = new java.util.IdentityHashMap<>();
	private static final java.util.ArrayList<Mesh> TO_CAPTURE = new java.util.ArrayList<>();
	private static final java.util.Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static Object modelSet;
	private static int nextMeshId = 1;

	// ---------------------------------------------------------------- this frame's instances

	private static Object storage;                    // the SubmitNodeStorage this frame's displays were taken from
	private static float[] data = new float[TEXELS * 4 * 256];
	private static Mesh[] iMesh = new Mesh[256];
	private static int count;
	private static boolean uploaded;
	private static final org.joml.Matrix4f SCRATCH = new org.joml.Matrix4f();

	// stats (renderProfile)
	private static long lastLog;
	private static int statFrames;
	private static int statInstances;
	private static int statDraws;
	private static int statCaptured;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[9];
	private static int statRecorded;
	private static long lastRejectLog;

	// renderProfile: why a display went to vanilla's path (0 off, 1 other pass / thread, 2 glowing, 3 special / empty,
	// 4 translucent / render type, 5 first sighting (being captured), 6 unsupported model, 7 tint / transform differs,
	// 8 too many)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			logRejects();
		}
		return false;
	}

	private static void logRejects() {
		long now = System.nanoTime();
		if (now - lastRejectLog > 10_000_000_000L) {
			lastRejectLog = now;
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: recorded {}, vanilla {} (reasons {}), meshes {}", statRecorded,
					java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS), MESHES.size());
			java.util.Arrays.fill(REJECTS, 0);
			statRecorded = 0;
		}
	}

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuBlockDisplays || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (PERF_AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	// The item pipeline's twin compiled at first activation (usually while the world loads); one that doesn't compile turns
	// the feature off for the session.
	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			var vanilla = net.minecraft.client.renderer.RenderPipelines.ITEM_CUTOUT;
			if (!TWINS.containsKey(vanilla)) {
				var twin = twin(vanilla);
				if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
					gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
					return;
				}
				TWINS.put(vanilla, twin);
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	// Mods that render block models / entities themselves, or replace the renderer.
	private static final String[] MODS = {"oculus", "optifabric", "vulkanmod", "immersive_portals", "imm_ptl_core", "flywheel"};
	// Mixins on the hooked classes that are known to keep vanilla's semantics.
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.", "net.fabricmc.fabric."};

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod)) {
					return "mod " + mod + " renders blocks itself";
				}
			}
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			boolean discrete = info.type() == com.mojang.renderpearl.api.device.DeviceType.DISCRETE || AutoVulkan.goodVulkanGpu(info.name());
			if (!discrete || !AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (never risk the low end)
				return "not a known dedicated GPU (" + info.name() + ", " + info.type() + ")";
			}
			for (String cls : new String[] {"net/minecraft/client/renderer/entity/DisplayRenderer$BlockDisplayRenderer",
					"net/minecraft/client/renderer/entity/DisplayRenderer", "net/minecraft/client/renderer/block/BlockModelRenderState",
					"net/minecraft/client/renderer/block/model/BlockStateModelWrapper", "net/minecraft/client/renderer/feature/BlockModelFeatureRenderer",
					"net/minecraft/client/renderer/feature/RenderTypeFeatureRenderer"}) {
				var classInfo = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(cls);
				if (classInfo == null) {
					continue;
				}
				for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(classInfo)) {
					String name = mixin.getClassName();
					boolean safe = false;
					for (String prefix : SAFE_MIXINS) {
						safe |= name.startsWith(prefix);
					}
					if (!safe) {
						return "mixin " + name + " on " + cls;
					}
				}
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// ---------------------------------------------------------------- recording (BlockDisplayRenderer.submitInner)

	// Vanilla's submit for this display is skipped when this returns true.
	public static boolean submit(net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state,
			com.mojang.blaze3d.vertex.PoseStack poseStack, Object collector, int lightCoords) {
		if (!active()) {
			return reject(0);
		}
		if (state.outlineColor != 0) {
			return reject(2);
		}
		// Velo Shaders brings its own entity/item shading (not measured with the twin): vanilla's path while it's on
		if (net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return reject(0);
		}
		// only the world's own storage (not Velo Shaders' shadow storage, GUI or another dispatcher), on the render thread
		if (collector == null || collector.getClass() != net.minecraft.client.renderer.SubmitNodeStorage.class || offscreen()
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(1);
		}
		if (storage != null && storage != collector) {
			if (uploaded) {
				return reject(1); // another storage's frame is between prepare and close
			}
			reset(); // a storage that was never prepared (aborted frame, world change): its instances are stale
		}
		Object block = ((Keyed) state).velo$block();
		if (block == null) {
			return reject(3);
		}
		try {
			if (packShaders()) {
				return reject(4);
			}
			var model = state.blockModel;
			var access = (net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor) model;
			if (access.velo$specialRenderer() != null) {
				return reject(3);
			}
			var type = access.velo$renderType();
			if (type == null || type.hasBlending()) {
				return reject(4);
			}
			Object set = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet();
			if (set != modelSet) {
				dropMeshes();
				modelSet = set;
			}
			Mesh mesh = MESHES.get(block);
			if (mesh == null) {
				if (MESHES.size() >= MAX_MESHES) {
					return reject(8);
				}
				mesh = toCapture(model, access, (net.minecraft.world.level.block.state.BlockState) block, type);
				MESHES.put(block, mesh);
				return reject(mesh.status == PENDING ? 5 : 6);
			}
			if (mesh.status != READY) {
				return reject(mesh.status == PENDING ? 5 : 6);
			}
			if (mesh.type != type || mesh.transformation != access.velo$transformation() || !sameTints(mesh.tints, model.tintLayers())) {
				return reject(7);
			}
			if (count >= MAX_INSTANCES) {
				return reject(8);
			}
			if (count == iMesh.length) {
				iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
				data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
			}
			// the pose vanilla would write the vertices with: the display's, times the block model's own transformation
			org.joml.Matrix4f m = SCRATCH.set(poseStack.last().pose());
			if (mesh.transformation != null) {
				m.mul(mesh.transformation);
			}
			int light = net.minecraft.util.LightCoordsUtil.max(lightCoords, model.blockLightCoords);
			float[] d = data;
			int o = count * TEXELS * 4;
			d[o] = m.m00();
			d[o + 1] = m.m10();
			d[o + 2] = m.m20();
			d[o + 3] = m.m30();
			d[o + 4] = m.m01();
			d[o + 5] = m.m11();
			d[o + 6] = m.m21();
			d[o + 7] = m.m31();
			d[o + 8] = m.m02();
			d[o + 9] = m.m12();
			d[o + 10] = m.m22();
			d[o + 11] = m.m32();
			d[o + 12] = light & 0xFFFF;
			d[o + 13] = light >>> 16 & 0xFFFF;
			d[o + 14] = 0f;
			d[o + 15] = 0f;
			iMesh[count++] = mesh;
			storage = collector;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// Velo static displays: a frozen display's instance, recorded by an earlier frame (local = its pose rows without the
	// camera offset), into this frame of the level's storage. False: vanilla draws it.
	public static boolean replay(Object meshObject, float[] local, int light, double dx, double dy, double dz) {
		if (!(meshObject instanceof Mesh mesh) || mesh.status != READY || mesh.vertices == null || count >= MAX_INSTANCES) {
			return false;
		}
		Object level = ((net.veloclient.velo.client.mixin.TurboLevelStorageAccessor) net.minecraft.client.Minecraft.getInstance().levelRenderer)
				.velo$submitNodeStorage();
		if (storage != null && storage != level) {
			if (uploaded) {
				return false;
			}
			reset();
		}
		if (count == iMesh.length) {
			iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
			data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
		}
		float[] d = data;
		int o = count * TEXELS * 4;
		System.arraycopy(local, 0, d, o, 12);
		d[o + 3] += (float) dx;
		d[o + 7] += (float) dy;
		d[o + 11] += (float) dz;
		d[o + 12] = light & 0xFFFF;
		d[o + 13] = light >>> 16 & 0xFFFF;
		d[o + 14] = 0f;
		d[o + 15] = 0f;
		iMesh[count++] = mesh;
		storage = level;
		return true;
	}

	private static boolean sameTints(int[] baked, it.unimi.dsi.fastutil.ints.IntList now) {
		int n = now.size();
		if (baked.length != n) {
			return false;
		}
		for (int i = 0; i < n; i++) {
			if (baked[i] != now.getInt(i)) {
				return false;
			}
		}
		return true;
	}

	private static java.lang.reflect.Field fabricMeshField;
	private static boolean fabricMeshLooked;
	private static java.lang.reflect.Field wrappedModelField;
	private static boolean wrappedModelLooked;

	// A block state seen for the first time: vanilla draws it this frame; its geometry is captured at the next prepare.
	private static Mesh toCapture(net.minecraft.client.renderer.block.BlockModelRenderState model,
			net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor access, net.minecraft.world.level.block.state.BlockState block,
			net.minecraft.client.renderer.rendertype.RenderType type) throws ReflectiveOperationException {
		Mesh mesh = new Mesh();
		mesh.status = UNSUPPORTED;
		// only vanilla's plain block models: their geometry depends on the block state alone (connected textures, modded and
		// randomised-per-frame models keep vanilla's path)
		Object blockModel = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet().get(block);
		if (blockModel == null || blockModel.getClass() != net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class) {
			return mesh;
		}
		if (!wrappedModelLooked) {
			wrappedModelLooked = true;
			for (var f : net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class.getDeclaredFields()) {
				if (net.minecraft.client.renderer.block.dispatch.BlockStateModel.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					wrappedModelField = f;
				}
			}
		}
		if (wrappedModelField == null) {
			return mesh;
		}
		Object inner = wrappedModelField.get(blockModel);
		if (inner == null || !inner.getClass().getName().startsWith("net.minecraft.")) {
			return mesh;
		}
		var kind = kind(type);
		if (kind == null) {
			return mesh;
		}
		if (!fabricMeshLooked) {
			fabricMeshLooked = true;
			for (var f : net.minecraft.client.renderer.block.BlockModelRenderState.class.getDeclaredFields()) {
				if (net.fabricmc.fabric.api.client.renderer.v1.mesh.MeshView.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					fabricMeshField = f;
				}
			}
		}
		Object fabric = fabricMeshField == null ? null : fabricMeshField.get(model);
		if (fabric instanceof net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh mutable && mutable.size() > 0) {
			mesh.fabricMesh = mutable.immutableCopy();
		} else if (fabric != null && !(fabric instanceof net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh)) {
			return mesh; // a mesh type we don't know how to copy
		}
		var parts = access.velo$modelParts();
		mesh.parts = parts == null ? java.util.List.of() : java.util.List.copyOf(parts);
		if (mesh.fabricMesh == null && mesh.parts.isEmpty()) {
			return mesh;
		}
		var tintList = model.tintLayers();
		mesh.tints = tintList.toIntArray();
		mesh.type = type;
		mesh.transformation = access.velo$transformation();
		mesh.twin = kind;
		mesh.status = PENDING;
		TO_CAPTURE.add(mesh);
		return mesh;
	}

	// ---------------------------------------------------------------- capture (the real block-model renderer, our buffer)

	private static com.mojang.blaze3d.vertex.BufferBuilder capture;
	private static net.minecraft.client.renderer.rendertype.RenderType captureType;
	private static boolean captureOther;

	public static boolean capturing() {
		return capture != null;
	}

	// RenderTypeFeatureRenderer.getVertexBuilder while capturing: every write goes into the capture buffer.
	public static com.mojang.blaze3d.vertex.VertexConsumer captureBuffer(net.minecraft.client.renderer.rendertype.RenderType type) {
		if (type != captureType) {
			captureOther = true;
		}
		return capture;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void captureAll(Object context, net.minecraft.client.renderer.feature.FeatureRendererMap renderers) {
		for (Mesh mesh : TO_CAPTURE) {
			if (mesh.status != PENDING) {
				continue;
			}
			mesh.status = UNSUPPORTED;
			var pose = new com.mojang.blaze3d.vertex.PoseStack().last();
			var type = mesh.type;
			net.minecraft.client.renderer.feature.submit.SubmitNode submit;
			if (mesh.fabricMesh != null) {
				submit = new net.fabricmc.fabric.api.client.renderer.v1.render.submit.ExtendedBlockModelSubmit(pose, layer -> type, mesh.parts,
						(net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh) mesh.fabricMesh, mesh.tints, 0,
						net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null);
			} else {
				submit = new net.minecraft.client.renderer.feature.BlockModelFeatureRenderer.Submit(pose, type, mesh.parts, mesh.tints, 0,
						net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null);
			}
			mesh.parts = null;
			mesh.fabricMesh = null;
			var renderer = renderers.get((net.minecraft.client.renderer.feature.FeatureRendererType) submit.featureType());
			if (!(renderer instanceof CaptureHost host)) {
				continue;
			}
			var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(16 * 1024);
			try {
				capture = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
						com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
				captureType = type;
				captureOther = false;
				host.velo$capture(context, java.util.List.of(submit));
				var builder = capture;
				capture = null;
				if (captureOther) {
					continue;
				}
				try (var built = builder.build()) {
					if (built == null) {
						continue;
					}
					java.nio.ByteBuffer vb = built.vertexBuffer();
					int vertices = vb.remaining() / STRIDE;
					if (vertices % 4 != 0 || vertices == 0 || vb.remaining() % STRIDE != 0) {
						continue;
					}
					mesh.quadCount = vertices / 4;
					mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU block display mesh",
							com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, vb);
					mesh.id = nextMeshId++;
					mesh.status = READY;
					statCaptured++;
				}
			} finally {
				capture = null;
				captureType = null;
				bytes.close();
			}
		}
		TO_CAPTURE.clear();
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ITEM_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/item");
	private static com.mojang.renderpearl.api.pipeline.BindGroupLayout veloLayout;

	// The twin of the type's pipeline, or null when the type isn't vanilla's item pipeline shape.
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline kind(net.minecraft.client.renderer.rendertype.RenderType type) {
		var vanilla = type.pipeline();
		if (type.isOutline() || type.hasBlending() || type.primitiveTopology() != com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS
				|| type.format() != com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY || !ITEM_VSH.equals(vanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX))) {
			return null;
		}
		var bindings = vanilla.getVertexFormatBindings();
		for (int i = 1; i < bindings.size(); i++) {
			if (bindings.get(i) != null) {
				return null;
			}
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla);
			if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
				throw new IllegalStateException("Velo GPU block display pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		return twin;
	}

	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v) {
		if (veloLayout == null) {
			veloLayout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
					.withUniform("VeloBatch", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloInstances", com.mojang.renderpearl.api.pipeline.UniformType.TEXEL_BUFFER, com.mojang.renderpearl.api.GpuFormat.RGBA32_FLOAT)
					.build();
		}
		var loc = v.getLocation();
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_block_display/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/block_display_gpu_rp"))
				.withFragmentShader(v.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT));
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			String value = e.getValue();
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(value));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(value));
			}
		}
		for (String flag : defines.flags()) {
			b.withShaderDefine(flag);
		}
		for (var layout : v.getBindGroupLayouts()) {
			b.withBindGroupLayout(layout);
		}
		b.withBindGroupLayout(veloLayout);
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
		b.withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
		b.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		return b.build();
	}

	// ---------------------------------------------------------------- prepare (FeatureRenderDispatcher.prepareFrameWithContext RETURN)

	private static final class Draw {
		Mesh mesh;
		int base;          // first texel
		int instances;
		int slot;          // VeloBatch slot
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	private static final java.util.ArrayList<Draw> DRAWS = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> PREPARED = new java.util.IdentityHashMap<>();
	// per-frame buffers rotate over RING sets: a frame never rewrites a buffer an earlier frame's draws may still read
	private static final int RING = 4;
	private static final com.mojang.renderpearl.api.buffers.GpuBuffer[][] RING_BUFFERS = new com.mojang.renderpearl.api.buffers.GpuBuffer[RING][2];
	private static int ringAt;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer batchBuffer;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer batchBytes;
	private static float[] ordered = new float[TEXELS * 4 * 256];
	private static long[] keys = new long[256];
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static int align;

	// Captures the meshes seen for the first time, then - for the frame the displays were taken from - sorts the instances
	// by mesh, uploads them and prepares the render types (no pass is open here).
	public static void prepare(Object context, Object frameStorage, net.minecraft.client.renderer.feature.FeatureRendererMap renderers) {
		if (failed) {
			if (frameStorage == storage) {
				reset();
			}
			return;
		}
		try {
			if (!TO_CAPTURE.isEmpty() && !offscreen()) {
				captureAll(context, renderers);
			}
			if (frameStorage != storage || count == 0 || uploaded) {
				return;
			}
			upload();
		} catch (Throwable t) {
			fail(t);
			reset();
		}
	}

	private static void upload() {
		long started = PROFILE ? System.nanoTime() : 0L;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		RING_BUFFERS[ringAt][0] = instanceBuffer;
		RING_BUFFERS[ringAt][1] = batchBuffer;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt][0];
		batchBuffer = RING_BUFFERS[ringAt][1];
		if (align == 0) {
			align = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		}
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		if (ordered.length < count * TEXELS * 4) {
			ordered = new float[count * 2 * TEXELS * 4];
		}
		for (int i = 0; i < count; i++) {
			keys[i] = (long) iMesh[i].id << 32 | i;
		}
		java.util.Arrays.sort(keys, 0, count);
		Draw current = null;
		int maxQuads = 0;
		for (int k = 0; k < count; k++) {
			int i = (int) keys[k];
			Mesh mesh = iMesh[i];
			if (current == null || current.mesh != mesh) {
				current = SPARE.poll();
				if (current == null) {
					current = new Draw();
				}
				current.mesh = mesh;
				current.base = k * TEXELS;
				current.instances = 0;
				DRAWS.add(current);
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, i * TEXELS * 4, ordered, k * TEXELS * 4, TEXELS * 4);
			current.instances++;
		}
		long instBytes = (long) count * TEXELS * 16;
		if (instanceBuffer == null || instanceBuffer.size() < instBytes) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU block display instances", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
					| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(16 * 1024, Long.highestOneBit(Math.max(1, instBytes - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(16 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, count * TEXELS * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		long slotBytes = (long) DRAWS.size() * align;
		if (batchBuffer == null || batchBuffer.size() < slotBytes) {
			if (batchBuffer != null) {
				batchBuffer.close();
			}
			batchBuffer = device.createBuffer(() -> "Velo GPU block display batches", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(align * 64L, Long.highestOneBit(Math.max(1, slotBytes - 1)) << 1));
		}
		if (batchBytes == null || batchBytes.capacity() < slotBytes) {
			if (batchBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(batchBytes);
			}
			batchBytes = org.lwjgl.system.MemoryUtil.memCalloc((int) Math.max(align * 64L, slotBytes * 2));
		}
		batchBytes.clear();
		int slot = 0;
		for (Draw d : DRAWS) {
			d.slot = slot;
			batchBytes.putInt(slot * align, d.base);
			slot++;
			var type = d.mesh.type;
			var prepared = PREPARED.get(type);
			if (prepared == null) {
				prepared = type.prepare(); // writes uniforms: before any pass opens
				PREPARED.put(type, prepared);
			}
			d.prepared = prepared;
		}
		batchBytes.position(0).limit((int) slotBytes);
		device.createCommandEncoder().writeToBuffer(batchBuffer.slice(0, slotBytes), batchBytes);
		var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
		sequentialType = seq.type();
		uploaded = true;
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	// ---------------------------------------------------------------- drawing (PreparedFrame.executeSolid TAIL)

	// After vanilla's solid features of the frame the displays were taken from, into the same pass (same targets, depth).
	public static void draw(Object frameStorage, com.mojang.renderpearl.api.commands.RenderPass pass) {
		if (frameStorage != storage || !uploaded || DRAWS.isEmpty() || failed) {
			return;
		}
		long started = PROFILE ? System.nanoTime() : 0L;
		com.mojang.renderpearl.api.pipeline.RenderPipeline pipe = null;
		try {
			pass.setIndexBuffer(sequential, sequentialType);
			for (Draw d : DRAWS) {
				var prepared = d.prepared;
				if (pipe != d.mesh.twin) {
					pipe = d.mesh.twin;
					pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipe));
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					pass.setUniform("VeloInstances", instanceBuffer);
				}
				// like vanilla's PreparedRenderType.draw: scissor only switched on
				for (var texture : prepared.textures()) {
					pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
				}
				pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
				pass.setUniform("VeloBatch", batchBuffer.slice((long) d.slot * align, 16));
				pass.setVertexBuffer(0, d.mesh.vertices.slice());
				pass.drawIndexed(d.mesh.quadCount * 6, d.instances, 0, 0, 0);
				statDraws++;
			}
		} catch (Throwable t) {
			fail(t);
		} finally {
			if (PROFILE) {
				statDrawNs += System.nanoTime() - started;
			}
		}
	}

	// PreparedFrame.close: the frame the displays were taken from is done - the next one starts empty.
	public static void endFrame(Object frameStorage) {
		if (frameStorage != storage) {
			return;
		}
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: {} instances / {} draws per frame, {} meshes ({} captured), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), statCaptured, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statUploadNs = 0;
				statDrawNs = 0;
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statCaptured = 0;
			}
		}
		reset();
	}

	private static void reset() {
		for (Draw d : DRAWS) {
			d.mesh = null;
			d.prepared = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		DRAWS.clear();
		PREPARED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		count = 0;
		uploaded = false;
		storage = null;
	}

	// A resource pack or shader pack with its own item / lighting shaders keeps vanilla's path (the twin copies vanilla's
	// fragment shader but brings its own vertex shader - a pack's vertex shader would be skipped).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/item.vsh", "shaders/core/item.fsh", "shaders/include/light.glsl", "shaders/include/fog.glsl", "shaders/include/oit.glsl",
					"shaders/include/sample_lightmap.glsl", "shaders/include/dynamictransforms.glsl", "shaders/include/projection.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays: a pack replaces the item shaders - block displays stay on the normal path");
			}
		}
		return packShaders;
	}

	// 26.3 has no output texture overrides: the draw goes into the pass vanilla's solid features of the same frame used
	private static boolean offscreen() {
		return false;
	}

	private static void dropMeshes() {
		for (Mesh mesh : MESHES.values()) {
			// a mesh this frame still draws keeps its buffer (a reload between a display's submit and its draw - at most
			// one small buffer left to the GC)
			if (mesh.vertices != null && !inFrame(mesh)) {
				mesh.vertices.close();
				mesh.vertices = null;
				mesh.status = UNSUPPORTED;
			}
		}
		MESHES.clear();
		TO_CAPTURE.clear();
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	// Resource reload: shaders/packs/models may have changed, meshes are captured again on demand.
	public static void clear() {
		reset();
		dropMeshes();
		TWINS.clear();
		packShaders = null;
		modelSet = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("block displays", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU block displays failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=1.21.9 && <26.1 {
	// 1.21.11 and 1.21.10: block displays (and every other "block as entity" command - TNT, minecart contents, carried blocks) are
	// written by FallingBlockCommandRenderer through BlockRenderManager.renderBlockAsEntity while the RenderDispatcher runs.
	// The same idea as 26.2: each block state's vertices are captured once through renderBlockAsEntity itself (identity
	// matrix, light 0) and kept on the GPU; per command only its matrix and light are recorded, and the instances are drawn
	// when the dispatcher is done (RenderDispatcher.render TAIL, with GPU entities), before vanilla draws its buffered layers.
	// No float texel buffers here: the instances go to a uniform buffer and every draw reads one 64 KiB window of it.
	// The outline copy of a glowing display stays vanilla's (only the first renderBlockAsEntity call is taken).
	private static final boolean FORCE = Boolean.getBoolean("velo.gpuBlockDisplaysForce");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final long AB_MS = Long.getLong("velo.gpuBlockDisplaysAB", 0L);
	private static final boolean PERF_AB = net.veloclient.velo.client.util.PerfAB.listed("blockdisplays");
	private static final int TEXELS = 4;              // vec4s per instance: three rows of the pose, then the light
	private static final int WINDOW = 4096;           // vec4s in VeloInstances (64 KiB): 1024 instances per draw
	private static final int STRIDE = 36;             // POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL
	private static final int MAX_INSTANCES = 1 << 16;
	private static final int MAX_MESHES = 1024;
	private static final int RING = 4;

	private static volatile boolean failed;
	private static String gateReason;
	private static Boolean packShaders;

	private static final class Mesh {
		boolean ok;
		int id;
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quadCount;
		Object model;                                  // the block state's model when captured (a reload replaces it)
		net.minecraft.client.render.RenderLayer layer;
		Kind kind;
	}

	private static final class Kind {
		com.mojang.blaze3d.pipeline.RenderPipeline twin;
		net.minecraft.client.render.RenderLayer layer;
		long frame = -1;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
		//? if >=1.21.11 {
		java.util.Map<String, net.minecraft.client.render.RenderSetup.Texture> textures;
		//?} else {
		/*final com.mojang.blaze3d.textures.GpuTextureView[] textures = new com.mojang.blaze3d.textures.GpuTextureView[12];
		*///?}
		net.minecraft.client.gl.Framebuffer target;
	}

	private static final java.util.IdentityHashMap<Object, Mesh> MESHES = new java.util.IdentityHashMap<>();
	private static final java.util.Map<net.minecraft.client.render.RenderLayer, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static int nextMeshId = 1;
	private static long frameNo;

	private static float[] data = new float[TEXELS * 4 * 256];
	private static Mesh[] iMesh = new Mesh[256];
	private static int count;

	private static long lastLog;
	private static int statFrames;
	private static int statInstances;
	private static int statDraws;
	private static int statCaptured;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[8];
	private static int statRecorded;
	private static long lastRejectLog;

	// renderProfile: why a block command went to vanilla's path (0 off, 1 offscreen / thread, 2 overlay (flashing TNT),
	// 3 translucent / render layer, 4 unsupported model, 5 reload, 6 too many)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: recorded {}, vanilla {} (reasons {}), meshes {}", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS), MESHES.size());
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuBlockDisplays || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (PERF_AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	private static final String[] MODS = {"oculus", "optifabric", "vulkanmod", "immersive_portals", "imm_ptl_core", "flywheel"};
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.", "net.fabricmc.fabric."};

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod)) {
					return "mod " + mod + " renders blocks itself";
				}
			}
			//? if <1.21.11 {
			/*// 1.21.10: in-run A/B +1..6% avg but a worse median p99 in all three runs (2026-12-03) - opt-in there
			if (!Boolean.getBoolean("velo.gpuBlockDisplays12110")) {
				return "1.21.10 (opt-in: -Dvelo.gpuBlockDisplays12110=true)";
			}
			*///?}
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			String name = device.getRenderer();
			// Velo's own Vulkan renderer (1.21.11): not measured with this yet
			if (device.getBackendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan") && !Boolean.getBoolean("velo.gpuBlockDisplaysVk")) {
				return "Velo Vulkan renderer (opt-in: -Dvelo.gpuBlockDisplaysVk=true)";
			}
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (never risk the low end)
				return "not a known dedicated GPU (" + name + ")";
			}
			// class literals: the runtime (intermediary) names, which is what Mixin keeps its records under
			for (Class<?> c : new Class<?>[] {net.minecraft.client.render.command.FallingBlockCommandRenderer.class,
					net.minecraft.client.render.entity.DisplayEntityRenderer.BlockDisplayEntityRenderer.class,
					net.minecraft.client.render.block.BlockRenderManager.class}) {
				String cls = c.getName().replace('.', '/');
				var classInfo = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(cls);
				if (classInfo == null) {
					continue;
				}
				for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(classInfo)) {
					String mixinName = mixin.getClassName();
					boolean safe = false;
					for (String prefix : SAFE_MIXINS) {
						safe |= mixinName.startsWith(prefix);
					}
					if (!safe) {
						return "mixin " + mixinName + " on " + cls;
					}
				}
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// Velo static displays (1.21.11): a frozen display of this block can be handed to record() at the level's dispatch -
	// its mesh is captured and current (vanilla's frames of the display captured it)
	public static boolean ready(net.minecraft.block.BlockState state) {
		if (!active() || offscreen() || packShaders()) {
			return false;
		}
		Mesh mesh = MESHES.get(state);
		return mesh != null && mesh.ok && mesh.model == net.minecraft.client.MinecraftClient.getInstance().getBlockRenderManager().getModel(state)
				&& entityBlockLayer(state) == mesh.layer;
	}

	// FallingBlockCommandRenderer's write of a block command (its main layer, not the outline copy) is skipped when this
	// returns true.
	public static boolean record(net.minecraft.block.BlockState state, net.minecraft.client.util.math.MatrixStack matrices, int light, int overlay) {
		if (!active()) {
			return reject(0);
		}
		if (offscreen() || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(1);
		}
		if (overlay != net.minecraft.client.render.OverlayTexture.DEFAULT_UV) {
			return reject(2);
		}
		try {
			if (packShaders()) {
				return reject(3);
			}
			var manager = net.minecraft.client.MinecraftClient.getInstance().getBlockRenderManager();
			Object model = manager.getModel(state);
			Mesh mesh = MESHES.get(state);
			if (mesh != null && mesh.model != model) {
				return reject(5); // resource reload in between: clear() drops the meshes
			}
			if (mesh == null) {
				if (MESHES.size() >= MAX_MESHES) {
					return reject(6);
				}
				mesh = capture(state, model, manager);
				MESHES.put(state, mesh);
			}
			if (!mesh.ok) {
				return reject(4);
			}
			if (entityBlockLayer(state) != mesh.layer) {
				return reject(3); // leaves' layer follows a video setting
			}
			if (count >= MAX_INSTANCES) {
				return reject(6);
			}
			if (count == iMesh.length) {
				iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
				data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
			}
			var m = matrices.peek().getPositionMatrix();
			float[] d = data;
			int o = count * TEXELS * 4;
			d[o] = m.m00();
			d[o + 1] = m.m10();
			d[o + 2] = m.m20();
			d[o + 3] = m.m30();
			d[o + 4] = m.m01();
			d[o + 5] = m.m11();
			d[o + 6] = m.m21();
			d[o + 7] = m.m31();
			d[o + 8] = m.m02();
			d[o + 9] = m.m12();
			d[o + 10] = m.m22();
			d[o + 11] = m.m32();
			d[o + 12] = light & 0xFFFF;
			d[o + 13] = light >>> 16 & 0xFFFF;
			d[o + 14] = 0f;
			d[o + 15] = 0f;
			iMesh[count++] = mesh;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// The block state's vertices as renderBlockAsEntity writes them (whatever renders it - vanilla, Fabric's or Sodium's
	// renderer), with an identity matrix, light 0 (each vertex keeps only its own light: emission) and no overlay.
	private static Mesh capture(net.minecraft.block.BlockState state, Object model, net.minecraft.client.render.block.BlockRenderManager manager) {
		Mesh mesh = new Mesh();
		mesh.model = model;
		// only vanilla's plain block models: their geometry depends on the block state alone
		if (model == null || !model.getClass().getName().startsWith("net.minecraft.")) {
			return mesh;
		}
		var layer = entityBlockLayer(state);
		Kind kind = kind(layer);
		if (kind == null) {
			return mesh;
		}
		var bytes = new net.minecraft.client.util.BufferAllocator(16 * 1024);
		try {
			var builder = new net.minecraft.client.render.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS,
					net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
			boolean[] other = {false};
			manager.renderBlockAsEntity(state, new net.minecraft.client.util.math.MatrixStack(), l -> {
				if (l != layer) {
					other[0] = true;
				}
				return builder;
			}, 0, net.minecraft.client.render.OverlayTexture.DEFAULT_UV);
			try (var done = builder.endNullable()) {
				if (done == null || other[0]) {
					return mesh;
				}
				java.nio.ByteBuffer vb = done.getBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0 || vb.remaining() % STRIDE != 0) {
					return mesh;
				}
				mesh.quadCount = vertices / 4;
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU block display mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, vb);
				mesh.layer = layer;
				mesh.kind = kind;
				mesh.id = nextMeshId++;
				mesh.ok = true;
				statCaptured++;
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	private static net.minecraft.client.render.RenderLayer entityBlockLayer(net.minecraft.block.BlockState state) {
		//? if >=1.21.11 {
		return net.minecraft.client.render.BlockRenderLayers.getEntityBlockLayer(state);
		//?} else {
		/*return net.minecraft.client.render.RenderLayers.getEntityBlockLayer(state);
		*///?}
	}

	private static final net.minecraft.util.Identifier ENTITY_VSH = net.minecraft.util.Identifier.ofVanilla("core/entity");

	private static Kind kind(net.minecraft.client.render.RenderLayer layer) {
		Kind k = KINDS.get(layer);
		if (k != null || KINDS.containsKey(layer)) {
			return k;
		}
		var vanilla = layer.getRenderPipeline();
		if (layer.isOutline() || vanilla.getVertexFormatMode() != com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS
				|| vanilla.getBlendFunction().isPresent() || !ENTITY_VSH.equals(vanilla.getVertexShader())
				|| vanilla.getVertexFormat() != net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL) {
			KINDS.put(layer, null);
			return null;
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla);
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
			if (compiled == null || !compiled.isValid()) {
				throw new IllegalStateException("Velo GPU block display pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		k = new Kind();
		k.twin = twin;
		k.layer = layer;
		KINDS.put(layer, k);
		return k;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		var loc = v.getLocation();
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.util.Identifier.of("velo-client", "pipeline/gpu_block_display/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.util.Identifier.of("velo-client", "core/block_display_gpu_1211"))
				.withFragmentShader(v.getFragmentShader());
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			String value = e.getValue();
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(value));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(value));
			}
		}
		for (String flag : defines.flags()) {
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
		b.withUniform("VeloInstances", net.minecraft.client.gl.UniformType.UNIFORM_BUFFER);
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
		return b.build();
	}

	// ---------------------------------------------------------------- drawing (RenderDispatcher.render TAIL)

	private static final class Draw {
		Mesh mesh;
		int base;          // first vec4 (aligned)
		int instances;
	}

	private static final java.util.ArrayList<Draw> DRAWS = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final com.mojang.blaze3d.buffers.GpuBuffer[] RING_BUFFERS = new com.mojang.blaze3d.buffers.GpuBuffer[RING];
	private static int ringAt;
	private static com.mojang.blaze3d.buffers.GpuBuffer instanceBuffer;
	private static java.nio.ByteBuffer instanceBytes;
	private static float[] ordered = new float[TEXELS * 4 * 256];
	private static long[] keys = new long[256];
	private static com.mojang.blaze3d.buffers.GpuBuffer sequential;
	private static com.mojang.blaze3d.vertex.VertexFormat.IndexType sequentialType;
	private static int alignTexels;

	// The dispatcher is done: draw what it recorded (before vanilla draws its buffered layers), then start empty.
	public static void flush() {
		if (count == 0) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (!failed) {
			try {
				upload();
				long started = PROFILE ? System.nanoTime() : 0L;
				drawAll();
				if (PROFILE) {
					statDrawNs += System.nanoTime() - started;
				}
			} catch (Throwable t) {
				fail(t);
			}
		}
		if (PROFILE) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: {} instances / {} draws per frame, {} meshes ({} captured), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), statCaptured, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statCaptured = 0;
				statUploadNs = 0;
				statDrawNs = 0;
			}
		}
		reset();
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (their pose is an old frame's)
	public static void dropLeftovers() {
		if (count > 0) {
			reset();
		}
	}

	private static void reset() {
		for (Draw d : DRAWS) {
			d.mesh = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		DRAWS.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		count = 0;
	}

	private static int alignUp(int texel) {
		return (texel + alignTexels - 1) / alignTexels * alignTexels;
	}

	private static void upload() {
		long started = PROFILE ? System.nanoTime() : 0L;
		frameNo++;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (alignTexels == 0) {
			alignTexels = Math.max(1, Math.max(16, device.getUniformOffsetAlignment()) / 16);
		}
		RING_BUFFERS[ringAt] = instanceBuffer;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt];
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		int room = count * TEXELS + (count + 1) * alignTexels;
		if (ordered.length < room * 4) {
			ordered = new float[Math.max(ordered.length * 2, room * 4)];
		}
		for (int i = 0; i < count; i++) {
			keys[i] = (long) iMesh[i].id << 32 | i;
		}
		java.util.Arrays.sort(keys, 0, count);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		for (int k = 0; k < count; k++) {
			int i = (int) keys[k];
			Mesh mesh = iMesh[i];
			if (current == null || current.mesh != mesh || (current.instances + 1) * TEXELS > WINDOW) {
				cursor = alignUp(cursor);
				current = SPARE.poll();
				if (current == null) {
					current = new Draw();
				}
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				DRAWS.add(current);
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, i * TEXELS * 4, ordered, cursor * 4, TEXELS * 4);
			cursor += TEXELS;
			current.instances++;
		}
		// every draw binds a whole 64 KiB window from its base, so the buffer has a window of room at the end
		long instBytes = (long) cursor * 16;
		long need = instBytes + WINDOW * 16L;
		if (instanceBuffer == null || instanceBuffer.size() < need) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU block display instances", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, (int) Math.max(128 * 1024, Long.highestOneBit(Math.max(1, need - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(16 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, (int) instBytes), instanceBytes);
		// each layer's DynamicTransforms (its layering and texture matrix, like RenderLayer.draw writes them), textures and target
		for (Draw d : DRAWS) {
			Kind k = d.mesh.kind;
			if (k.frame != frameNo) {
				k.frame = frameNo;
				//? if >=1.21.11 {
				var setup = ((net.veloclient.velo.client.mixin.GpuCosmeticsLayerAccessor) (Object) k.layer).velo$setup();
				var access = (net.veloclient.velo.client.mixin.GpuCosmeticsSetupAccessor) (Object) setup;
				var stack = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
				var layering = access.velo$layering().getTransform();
				if (layering != null) {
					stack.pushMatrix();
					layering.accept(stack);
				}
				try {
					k.transforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms().write(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix(),
							new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), access.velo$texturing().getTransformSupplier());
				} finally {
					if (layering != null) {
						stack.popMatrix();
					}
				}
				k.textures = setup.resolveTextures();
				k.target = access.velo$outputTarget().getFramebuffer();
				//?} else {
				/*// 1.21.10: the layer's phases set the textures, texture matrix and layering globally, like MultiPhase.draw
				k.layer.startDrawing();
				try {
					k.transforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms().write(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix(),
							new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), com.mojang.blaze3d.systems.RenderSystem.getTextureMatrix(),
							com.mojang.blaze3d.systems.RenderSystem.getShaderLineWidth());
					for (int t = 0; t < k.textures.length; t++) {
						k.textures[t] = com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(t);
					}
				} finally {
					k.layer.endDrawing();
				}
				var phases = ((net.veloclient.velo.client.mixin.TurboEntityPhasesAccessor) (Object) k.layer).velo$phases();
				k.target = ((net.veloclient.velo.client.mixin.TurboEntityTargetAccessor) (Object) phases).velo$target().get();
				*///?}
			}
		}
		var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
		sequential = seq.getIndexBuffer(maxQuads * 6); // grown here, outside any pass
		sequentialType = seq.getIndexType();
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	private static void drawAll() {
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Kind bound = null;
		try {
			for (Draw d : DRAWS) {
				Kind k = d.mesh.kind;
				var target = k.target;
				if (pass == null || target != passTarget) {
					if (pass != null) {
						pass.close();
					}
					pass = encoder.createRenderPass(() -> "Velo GPU block displays", target.getColorAttachmentView(), java.util.OptionalInt.empty(),
							target.useDepthAttachment ? target.getDepthAttachmentView() : null, java.util.OptionalDouble.empty());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					if (scissor.isEnabled()) {
						pass.enableScissor(scissor.getX(), scissor.getY(), scissor.getWidth(), scissor.getHeight());
					}
					pass.setIndexBuffer(sequential, sequentialType);
					passTarget = target;
					bound = null;
				}
				if (bound != k) {
					bound = k;
					pass.setPipeline(k.twin);
					pass.setUniform("DynamicTransforms", k.transforms);
					//? if >=1.21.11 {
					for (var texture : k.textures.entrySet()) {
						pass.bindTexture(texture.getKey(), texture.getValue().textureView(), texture.getValue().sampler());
					}
					//?} else {
					/*for (int t = 0; t < k.textures.length; t++) {
						if (k.textures[t] != null) {
							pass.bindSampler("Sampler" + t, k.textures[t]);
						}
					}
					*///?}
				}
				pass.setUniform("VeloInstances", instanceBuffer.slice(d.base * 16, WINDOW * 16));
				pass.setVertexBuffer(0, d.mesh.vertices);
				pass.drawIndexed(0, 0, d.mesh.quadCount * 6, d.instances);
				statDraws++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/include/light.glsl", "shaders/include/fog.glsl",
					"shaders/include/dynamictransforms.glsl", "shaders/include/projection.glsl"}) {
				var resource = manager.getResource(net.minecraft.util.Identifier.ofVanilla(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().getPackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays: a pack replaces the entity shaders - block displays stay on the normal path");
			}
		}
		return packShaders;
	}

	static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Resource reload: shaders/packs/models may have changed, meshes are captured again on demand.
	public static void clear() {
		reset();
		for (Mesh mesh : MESHES.values()) {
			if (mesh.vertices != null) {
				mesh.vertices.close();
			}
		}
		MESHES.clear();
		KINDS.clear();
		TWINS.clear();
		packShaders = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("block displays", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU block displays failed - back to the normal path for this session", t);
		}
	}
	//?} else if >=26.1 && <26.2 {
	/*// 26.1: like 26.2, a block display that GpuBlockDisplays takes is not submitted at all (BlockDisplayRenderer.submitInner
	// HEAD). Each block state's geometry is captured once, at its first sighting, through the block feature renderer itself:
	// the display's model is submitted with an identity pose and light 0 into a storage of our own and BlockFeatureRenderer's
	// solid block-model pass (vanilla's loop plus Fabric's mesh submits - the path every display takes with Fabric's
	// renderer) writes it into our buffer. Per display only its pose and light are recorded; the instances are drawn when
	// the world dispatcher's solid phase is done (renderSolidFeatures TAIL, with GPU entities), before vanilla draws its
	// buffered layers. No float texel buffers here: instances go to a uniform buffer, each draw reads a 64 KiB window.
	// Glowing, translucent, special and non-vanilla models stay on vanilla's path.
	private static final boolean FORCE = Boolean.getBoolean("velo.gpuBlockDisplaysForce");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final long AB_MS = Long.getLong("velo.gpuBlockDisplaysAB", 0L);
	private static final boolean PERF_AB = net.veloclient.velo.client.util.PerfAB.listed("blockdisplays");
	private static final int TEXELS = 4;              // vec4s per instance: three rows of the pose, then the light
	private static final int WINDOW = 4096;           // vec4s in VeloInstances (64 KiB): 1024 instances per draw
	private static final int STRIDE = 36;             // DefaultVertexFormat.ENTITY
	private static final int MAX_INSTANCES = 1 << 16;
	private static final int MAX_MESHES = 1024;
	private static final int RING = 4;

	private static volatile boolean failed;
	private static String gateReason;
	private static Boolean packShaders;

	// BlockFeatureRenderer's solid block-model pass over one submit collection into a buffer source (mixin on it).
	public interface BlockCapture {
		void velo$captureSolid(Object collection, Object bufferSource, Object outlineBufferSource);
	}

	private static final class Mesh {
		boolean ok;
		int id;
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quadCount;
		Kind kind;
		net.minecraft.client.renderer.rendertype.RenderType type;
		org.joml.Matrix4fc transformation;
		int[] tints;
	}

	private static final class Kind {
		com.mojang.blaze3d.pipeline.RenderPipeline twin;
		net.minecraft.client.renderer.rendertype.RenderType layer;
		long frame = -1;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
		java.util.Map<String, net.minecraft.client.renderer.rendertype.RenderSetup.TextureAndSampler> textures;
		com.mojang.blaze3d.pipeline.RenderTarget target;
	}

	private static final java.util.IdentityHashMap<Object, Mesh> MESHES = new java.util.IdentityHashMap<>();
	private static final java.util.Map<net.minecraft.client.renderer.rendertype.RenderType, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static Object modelSet;
	private static Object storage;                    // the SubmitNodeStorage this frame's displays were taken from
	private static int nextMeshId = 1;
	private static long frameNo;
	private static final org.joml.Matrix4f SCRATCH = new org.joml.Matrix4f();

	private static float[] data = new float[TEXELS * 4 * 256];
	private static Mesh[] iMesh = new Mesh[256];
	private static int count;

	private static long lastLog;
	private static int statFrames;
	private static int statInstances;
	private static int statDraws;
	private static int statCaptured;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[8];
	private static int statRecorded;
	private static long lastRejectLog;

	// renderProfile: why a display went to vanilla's path (0 off, 1 other storage / offscreen / thread, 2 glowing,
	// 3 translucent / render type / pack shaders, 4 special / unsupported model, 5 too many, 6 tint / transform differs)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: recorded {}, vanilla {} (reasons {}), meshes {}", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS), MESHES.size());
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuBlockDisplays || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (PERF_AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	private static final String[] MODS = {"oculus", "optifabric", "vulkanmod", "immersive_portals", "imm_ptl_core", "flywheel"};
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.", "net.fabricmc.fabric."};

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod)) {
					return "mod " + mod + " renders blocks itself";
				}
			}
			// in-run A/B (2026-12-03): +4..8% avg and a better p99 without a crowd, but with 60 players around the spawn the
			// 1% lows and median p99 were worse in 3 of 4 runs - opt-in on 26.1
			if (!Boolean.getBoolean("velo.gpuBlockDisplays261")) {
				return "26.1 (opt-in: -Dvelo.gpuBlockDisplays261=true)";
			}
			if (com.mojang.blaze3d.systems.RenderSystem.getDevice().getBackendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan")
					&& !Boolean.getBoolean("velo.gpuBlockDisplaysVk")) {
				return "Velo Vulkan renderer (opt-in: -Dvelo.gpuBlockDisplaysVk=true)";
			}
			String name = com.mojang.blaze3d.systems.RenderSystem.getDevice().getRenderer();
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (never risk the low end)
				return "not a known dedicated GPU (" + name + ")";
			}
			for (Class<?> c : new Class<?>[] {net.minecraft.client.renderer.feature.BlockFeatureRenderer.class,
					net.minecraft.client.renderer.block.BlockModelRenderState.class, net.minecraft.client.renderer.entity.DisplayRenderer.BlockDisplayRenderer.class}) {
				String cls = c.getName().replace('.', '/');
				var classInfo = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(cls);
				if (classInfo == null) {
					continue;
				}
				for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(classInfo)) {
					String mixinName = mixin.getClassName();
					boolean safe = false;
					for (String prefix : SAFE_MIXINS) {
						safe |= mixinName.startsWith(prefix);
					}
					if (!safe) {
						return "mixin " + mixinName + " on " + cls;
					}
				}
			}
			return "";
		} catch (Throwable t) {
			return "gate check failed: " + t;
		}
	}

	// Vanilla's submit for this display is skipped when this returns true.
	public static boolean submit(net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState state,
			com.mojang.blaze3d.vertex.PoseStack poseStack, Object collector, int lightCoords) {
		if (!active()) {
			return reject(0);
		}
		if (state.outlineColor != 0) {
			return reject(2);
		}
		// only the world's own storage (not GUI or another dispatcher), on the render thread
		if (collector == null || collector.getClass() != net.minecraft.client.renderer.SubmitNodeStorage.class || offscreen()
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(1);
		}
		if (storage != null && storage != collector) {
			return reject(1); // another storage's displays wait for their solid phase
		}
		Object block = ((Keyed) state).velo$block();
		if (block == null) {
			return reject(4);
		}
		try {
			if (packShaders()) {
				return reject(3);
			}
			var model = state.blockModel;
			var access = (net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor) model;
			if (access.velo$specialRenderer() != null) {
				return reject(4);
			}
			var type = access.velo$renderType();
			if (type == null || type.hasBlending()) {
				return reject(3);
			}
			Object set = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet();
			if (set != modelSet) {
				dropMeshes();
				modelSet = set;
			}
			Mesh mesh = MESHES.get(block);
			if (mesh == null) {
				if (MESHES.size() >= MAX_MESHES) {
					return reject(5);
				}
				mesh = capture(model, access, (net.minecraft.world.level.block.state.BlockState) block, type);
				MESHES.put(block, mesh);
			}
			if (!mesh.ok) {
				return reject(4);
			}
			if (mesh.type != type || mesh.transformation != access.velo$transformation() || !sameTints(mesh.tints, model.tintLayers())) {
				return reject(6);
			}
			if (count >= MAX_INSTANCES) {
				return reject(5);
			}
			if (count == iMesh.length) {
				iMesh = java.util.Arrays.copyOf(iMesh, count * 2);
				data = java.util.Arrays.copyOf(data, count * 2 * TEXELS * 4);
			}
			// the pose vanilla would write the vertices with: the display's, times the block model's own transformation
			org.joml.Matrix4f m = SCRATCH.set(poseStack.last().pose());
			if (mesh.transformation != null) {
				m.mul(mesh.transformation);
			}
			int light = lightCoords;
			float[] d = data;
			int o = count * TEXELS * 4;
			d[o] = m.m00();
			d[o + 1] = m.m10();
			d[o + 2] = m.m20();
			d[o + 3] = m.m30();
			d[o + 4] = m.m01();
			d[o + 5] = m.m11();
			d[o + 6] = m.m21();
			d[o + 7] = m.m31();
			d[o + 8] = m.m02();
			d[o + 9] = m.m12();
			d[o + 10] = m.m22();
			d[o + 11] = m.m32();
			d[o + 12] = light & 0xFFFF;
			d[o + 13] = light >>> 16 & 0xFFFF;
			d[o + 14] = 0f;
			d[o + 15] = 0f;
			iMesh[count++] = mesh;
			storage = collector;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	private static boolean sameTints(int[] baked, it.unimi.dsi.fastutil.ints.IntList now) {
		int n = now.size();
		if (baked.length != n) {
			return false;
		}
		for (int i = 0; i < n; i++) {
			if (baked[i] != now.getInt(i)) {
				return false;
			}
		}
		return true;
	}

	private static java.lang.reflect.Field wrappedModelField;
	private static boolean wrappedModelLooked;
	private static net.minecraft.client.renderer.feature.BlockFeatureRenderer captureRenderer;

	// The display's model as BlockFeatureRenderer writes it (vanilla's loop and Fabric's mesh submits, with whatever Sodium
	// does to them), submitted with an identity pose, no model transformation, light 0 and no overlay into a storage of
	// our own - so each vertex keeps only its own light (emission) and the transformation goes into the instance matrix.
	private static Mesh capture(net.minecraft.client.renderer.block.BlockModelRenderState model,
			net.veloclient.velo.client.mixin.TurboBlockModelStateAccessor access, net.minecraft.world.level.block.state.BlockState block,
			net.minecraft.client.renderer.rendertype.RenderType type) throws ReflectiveOperationException {
		Mesh mesh = new Mesh();
		// only vanilla's plain block models: their geometry depends on the block state alone (connected textures, modded and
		// randomised models keep vanilla's path)
		Object blockModel = net.minecraft.client.Minecraft.getInstance().getModelManager().getBlockModelSet().get(block);
		if (blockModel == null || blockModel.getClass() != net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class) {
			return mesh;
		}
		if (!wrappedModelLooked) {
			wrappedModelLooked = true;
			for (var f : net.minecraft.client.renderer.block.model.BlockStateModelWrapper.class.getDeclaredFields()) {
				if (net.minecraft.client.renderer.block.dispatch.BlockStateModel.class.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					wrappedModelField = f;
				}
			}
		}
		if (wrappedModelField == null) {
			return mesh;
		}
		Object inner = wrappedModelField.get(blockModel);
		if (inner == null || !inner.getClass().getName().startsWith("net.minecraft.")) {
			return mesh;
		}
		Kind kind = kind(type);
		if (kind == null) {
			return mesh;
		}
		if (captureRenderer == null) {
			captureRenderer = new net.minecraft.client.renderer.feature.BlockFeatureRenderer();
		}
		if (!(captureRenderer instanceof BlockCapture host)) {
			return mesh;
		}
		var transformation = access.velo$transformation();
		var tints = model.tintLayers().toIntArray();
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(16 * 1024);
		var shared = new com.mojang.blaze3d.vertex.ByteBufferBuilder(256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
					com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			boolean[] other = {false};
			var source = new net.minecraft.client.renderer.MultiBufferSource.BufferSource(shared, new java.util.LinkedHashMap<>()) {
				@Override
				public com.mojang.blaze3d.vertex.VertexConsumer getBuffer(net.minecraft.client.renderer.rendertype.RenderType wanted) {
					if (wanted != type) {
						other[0] = true;
					}
					return builder;
				}
			};
			var own = new net.minecraft.client.renderer.SubmitNodeStorage();
			access.velo$setTransformation(null);
			try {
				model.submit(new com.mojang.blaze3d.vertex.PoseStack(), own, 0, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 0);
			} finally {
				access.velo$setTransformation(transformation);
			}
			var outline = net.minecraft.client.Minecraft.getInstance().renderBuffers().outlineBufferSource();
			for (var collection : own.getSubmitsPerOrder().values()) {
				host.velo$captureSolid(collection, source, outline);
			}
			own.clear();
			try (var done = builder.build()) {
				if (done == null || other[0]) {
					return mesh;
				}
				java.nio.ByteBuffer vb = done.vertexBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0 || vb.remaining() % STRIDE != 0) {
					return mesh;
				}
				mesh.quadCount = vertices / 4;
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU block display mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, vb);
				mesh.kind = kind;
				mesh.type = type;
				mesh.transformation = transformation;
				mesh.tints = tints;
				mesh.id = nextMeshId++;
				mesh.ok = true;
				statCaptured++;
				return mesh;
			}
		} finally {
			bytes.close();
			shared.close();
		}
	}

	private static void dropMeshes() {
		for (Mesh mesh : MESHES.values()) {
			// a mesh this frame still draws keeps its buffer (left to the GC)
			if (mesh.vertices != null && !inFrame(mesh)) {
				mesh.vertices.close();
				mesh.vertices = null;
				mesh.ok = false;
			}
		}
		MESHES.clear();
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	private static final net.minecraft.resources.Identifier ENTITY_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/entity");

	private static Kind kind(net.minecraft.client.renderer.rendertype.RenderType layer) {
		Kind k = KINDS.get(layer);
		if (k != null || KINDS.containsKey(layer)) {
			return k;
		}
		var vanilla = layer.pipeline();
		if (layer.isOutline() || layer.mode() != com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS || layer.hasBlending()
				|| !ENTITY_VSH.equals(vanilla.getVertexShader()) || layer.format() != com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY) {
			KINDS.put(layer, null);
			return null;
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla);
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
			if (compiled == null || !compiled.isValid()) {
				throw new IllegalStateException("Velo GPU block display pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		k = new Kind();
		k.twin = twin;
		k.layer = layer;
		KINDS.put(layer, k);
		return k;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		var loc = v.getLocation();
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_block_display/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/block_display_gpu_261"))
				.withFragmentShader(v.getFragmentShader());
		var defines = v.getShaderDefines();
		for (var e : defines.values().entrySet()) {
			String value = e.getValue();
			try {
				b.withShaderDefine(e.getKey(), Integer.parseInt(value));
			} catch (NumberFormatException notInt) {
				b.withShaderDefine(e.getKey(), Float.parseFloat(value));
			}
		}
		for (String flag : defines.flags()) {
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
		b.withUniform("VeloInstances", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER);
		b.withColorTargetState(v.getColorTargetState());
		b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
		b.withPolygonMode(v.getPolygonMode());
		b.withCull(v.isCull());
		b.withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
		return b.build();
	}

	// ---------------------------------------------------------------- drawing (FeatureRenderDispatcher.renderSolidFeatures TAIL)

	private static final class Draw {
		Mesh mesh;
		int base;          // first vec4 (aligned)
		int instances;
	}

	private static final java.util.ArrayList<Draw> DRAWS = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final com.mojang.blaze3d.buffers.GpuBuffer[] RING_BUFFERS = new com.mojang.blaze3d.buffers.GpuBuffer[RING];
	private static int ringAt;
	private static com.mojang.blaze3d.buffers.GpuBuffer instanceBuffer;
	private static java.nio.ByteBuffer instanceBytes;
	private static float[] ordered = new float[TEXELS * 4 * 256];
	private static long[] keys = new long[256];
	private static com.mojang.blaze3d.buffers.GpuBuffer sequential;
	private static com.mojang.blaze3d.vertex.VertexFormat.IndexType sequentialType;
	private static int alignTexels;

	// The world dispatcher's solid phase is done: draw what was taken from its storage (before vanilla draws its buffered
	// layers), then start empty. Another dispatcher's solid phase leaves them alone.
	public static void flush(Object phaseStorage) {
		if (phaseStorage != storage) {
			return;
		}
		flush();
	}

	// The solid phase is done: draw what it recorded (before vanilla draws its buffered layers), then start empty.
	public static void flush() {
		if (count == 0) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (!failed) {
			try {
				upload();
				long started = PROFILE ? System.nanoTime() : 0L;
				drawAll();
				if (PROFILE) {
					statDrawNs += System.nanoTime() - started;
				}
			} catch (Throwable t) {
				fail(t);
			}
		}
		if (PROFILE) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU block displays: {} instances / {} draws per frame, {} meshes ({} captured), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), statCaptured, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statCaptured = 0;
				statUploadNs = 0;
				statDrawNs = 0;
			}
		}
		reset();
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (their pose is an old frame's)
	public static void dropLeftovers() {
		if (count > 0) {
			reset();
		}
	}

	private static void reset() {
		for (Draw d : DRAWS) {
			d.mesh = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		DRAWS.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		count = 0;
		storage = null;
	}

	private static int alignUp(int texel) {
		return (texel + alignTexels - 1) / alignTexels * alignTexels;
	}

	private static void upload() {
		long started = PROFILE ? System.nanoTime() : 0L;
		frameNo++;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (alignTexels == 0) {
			alignTexels = Math.max(1, Math.max(16, device.getUniformOffsetAlignment()) / 16);
		}
		RING_BUFFERS[ringAt] = instanceBuffer;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt];
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		int room = count * TEXELS + (count + 1) * alignTexels;
		if (ordered.length < room * 4) {
			ordered = new float[Math.max(ordered.length * 2, room * 4)];
		}
		for (int i = 0; i < count; i++) {
			keys[i] = (long) iMesh[i].id << 32 | i;
		}
		java.util.Arrays.sort(keys, 0, count);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		for (int k = 0; k < count; k++) {
			int i = (int) keys[k];
			Mesh mesh = iMesh[i];
			if (current == null || current.mesh != mesh || (current.instances + 1) * TEXELS > WINDOW) {
				cursor = alignUp(cursor);
				current = SPARE.poll();
				if (current == null) {
					current = new Draw();
				}
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				DRAWS.add(current);
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, i * TEXELS * 4, ordered, cursor * 4, TEXELS * 4);
			cursor += TEXELS;
			current.instances++;
		}
		// every draw binds a whole 64 KiB window from its base, so the buffer has a window of room at the end
		long instBytes = (long) cursor * 16;
		long need = instBytes + WINDOW * 16L;
		if (instanceBuffer == null || instanceBuffer.size() < need) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU block display instances", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(128 * 1024, Long.highestOneBit(Math.max(1, need - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(16 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		// each render type's DynamicTransforms (its layering and texture matrix, like RenderType.draw writes them), textures, target
		for (Draw d : DRAWS) {
			Kind k = d.mesh.kind;
			if (k.frame != frameNo) {
				k.frame = frameNo;
				var setup = ((net.veloclient.velo.client.mixin.TurboEntityTypeAccessor) (Object) k.layer).velo$state();
				var access = (net.veloclient.velo.client.mixin.TurboEntitySetupAccessor) (Object) setup;
				var stack = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
				var layering = access.velo$layering().getModifier();
				if (layering != null) {
					stack.pushMatrix();
					layering.accept(stack);
				}
				try {
					k.transforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms().writeTransform(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix(),
							new org.joml.Vector4f(1f, 1f, 1f, 1f), new org.joml.Vector3f(), access.velo$texturing().getMatrix());
				} finally {
					if (layering != null) {
						stack.popMatrix();
					}
				}
				k.textures = setup.getTextures();
				k.target = k.layer.outputTarget().getRenderTarget();
			}
		}
		var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
		sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
		sequentialType = seq.type();
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	private static void drawAll() {
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Kind bound = null;
		try {
			for (Draw d : DRAWS) {
				Kind k = d.mesh.kind;
				var target = k.target;
				if (pass == null || target != passTarget) {
					if (pass != null) {
						pass.close();
					}
					pass = encoder.createRenderPass(() -> "Velo GPU block displays", target.getColorTextureView(), java.util.OptionalInt.empty(),
							target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					if (scissor.enabled()) {
						pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
					}
					pass.setIndexBuffer(sequential, sequentialType);
					passTarget = target;
					bound = null;
				}
				if (bound != k) {
					bound = k;
					pass.setPipeline(k.twin);
					pass.setUniform("DynamicTransforms", k.transforms);
					for (var texture : k.textures.entrySet()) {
						pass.bindTexture(texture.getKey(), texture.getValue().textureView(), texture.getValue().sampler());
					}
				}
				pass.setUniform("VeloInstances", instanceBuffer.slice((long) d.base * 16, WINDOW * 16L));
				pass.setVertexBuffer(0, d.mesh.vertices);
				pass.drawIndexed(0, 0, d.mesh.quadCount * 6, d.instances);
				statDraws++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/include/light.glsl", "shaders/include/fog.glsl",
					"shaders/include/dynamictransforms.glsl", "shaders/include/projection.glsl", "shaders/include/sample_lightmap.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU block displays: a pack replaces the entity shaders - block displays stay on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Resource reload: shaders/packs/models may have changed, meshes are captured again on demand.
	public static void clear() {
		reset();
		for (Mesh mesh : MESHES.values()) {
			if (mesh.vertices != null) {
				mesh.vertices.close();
			}
		}
		MESHES.clear();
		KINDS.clear();
		TWINS.clear();
		modelSet = null;
		packShaders = null;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("block displays", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU block displays failed - back to the normal path for this session", t);
		}
	}
	*///?} else {
	/*public static void clear() {
	}

	public static void flush() {
	}
	*///?}
}
