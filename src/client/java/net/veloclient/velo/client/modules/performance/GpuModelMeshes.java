package net.veloclient.velo.client.modules.performance;

/**
 * Velo GPU Entities - entity models (players, armour, mobs) drawn from meshes that live on the graphics card.
 *
 * <p>Vanilla rebuilds every entity every frame: it poses the model, walks its part tree and writes every vertex of every
 * cube through the part's matrix on the CPU (ModelPart.render -> Cube.compile), then uploads all of it. Here a model's
 * cubes are written once (by vanilla's own Cube.compile, in each part's own space, every vertex tagged with its part)
 * into a GPU buffer. Each frame vanilla still poses the model (setupAnim - emotes, hit colours, everything that moves
 * parts runs as before) and the part tree is walked exactly like ModelPart.render walks it, but only the parts'
 * matrices plus light / hurt overlay / tint are written - a few hundred bytes per entity instead of ~10 KB of vertices.
 * Entities that share a mesh and a texture (mobs, armour) are drawn as one instanced draw; translucent ones (player
 * skins) one draw each, quads sorted back to front like vanilla sorts them.
 *
 * <p>Drawn with twins of vanilla's own pipelines (same fragment shader, blend, depth, cull, defines; only the vertex
 * shader is {@code velo-client:core/entity_gpu}), with vanilla's own uniforms and textures for the render type, so it
 * looks the same. The glint and armour-trim layers (EQUAL depth test) go the same way, so their depth matches the base.
 *
 * <p>Falls back to vanilla's path per entity for: sprites other than atlas UVs, breaking cracks, render types whose
 * pipeline isn't a core/entity or glint one, models that override renderToBuffer or use ModelPart subclasses, mirrored
 * parts, models above 128 parts, offscreen passes (GUI previews, shadow maps), more than 64k texels per frame. For the
 * whole session (logged once) when: -Dvelo.noGpuEntities=true, the Performance Boost switch is off, the GPU isn't a
 * known dedicated card, a shader pack / resource pack replaces the entity shaders, a mod that renders entities itself is
 * installed (Iris, EMF/ETF, NEA, Figura, Essential, 3D skin layers, animation libraries), an unknown mixin targets the
 * model classes, a twin pipeline doesn't compile, or anything throws.
 */
public final class GpuModelMeshes {

	/** Kill switch for the whole feature (vanilla path everywhere). */
	public static final boolean KILL = Boolean.getBoolean("velo.noGpuEntities");
	/** Dev: skip the GPU / mod gate (still respects the kill switch). */
	private static final boolean FORCE = Boolean.getBoolean("velo.gpuEntitiesForce");
	/** Bench: cap instances per draw (1 = no instancing, the honest unique-skin case). */
	private static final int MAX_INSTANCES = Integer.getInteger("velo.gpuEntitiesMaxInstances", 1 << 20);

	private GpuModelMeshes() {
	}

	//? if >=26.2 && <26.3 {
	/*private static final int HEADER = 3;               // texels in front of the parts (light/overlay, tint, uv transform)
	private static final int MAX_PARTS = 128;
	// 16 MiB of RGBA32F: far below what every GPU that passes the gate supports, and big enough that a whole spawn (base,
	// trim and glint layers of the same armour) never splits between the GPU and vanilla (EQUAL depth would speckle)
	private static final int MAX_TEXELS = 1 << 20;
	private static final int STRIDE = 36;              // DefaultVertexFormat.ENTITY
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");

	private static volatile boolean failed;
	private static String gateReason;                  // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quadCount;
		int partCount;
		int stride;
		int id;
		float[] centres;
		int[] quadPart;
	}

	// one per vanilla render type we can draw: the twin pipeline and how it's ordered
	private static final class Kind {
		com.mojang.blaze3d.pipeline.RenderPipeline twin;
		boolean blended;
		boolean sorted;
		int id;
	}

	private static final Mesh UNSUPPORTED = new Mesh();
	private static final Kind NO_KIND = new Kind();
	private static int nextMeshId = 1;
	private static int nextKindId = 1;

	// keyed by the model's root part: wrappers like Model.Simple are made new every frame around the same part tree.
	// Bounded - an evicted mesh's buffer is closed, so a part tree that does change every frame can never pile up.
	private static final java.util.LinkedHashMap<IdentityKey, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<IdentityKey, Mesh> eldest) {
			if (size() > 512) {
				Mesh m = eldest.getValue();
				if (m != null && m.vertices != null && !inFrame(m)) {
					m.vertices.close();
					return true;
				}
			}
			return false;
		}
	};

	private static final class IdentityKey {
		Object ref;

		IdentityKey(Object ref) {
			this.ref = ref;
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof IdentityKey k && k.ref == ref;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(ref);
		}
	}

	private static final IdentityKey LOOKUP = new IdentityKey(null);
	private static final java.util.Map<net.minecraft.client.renderer.rendertype.RenderType, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<Class<?>, Boolean> MODEL_OK = new java.util.IdentityHashMap<>();
	private static final com.mojang.blaze3d.vertex.PoseStack IDENTITY = new com.mojang.blaze3d.vertex.PoseStack();

	// ---------------------------------------------------------------- this frame's instances (parallel arrays)

	private static float[] data = new float[1 << 16];  // 4 floats per texel, instances back to back in record order
	private static int texels;
	private static int count;
	private static Mesh[] iMesh = new Mesh[256];
	private static Kind[] iKind = new Kind[256];
	private static net.minecraft.client.renderer.rendertype.RenderType[] iType = new net.minecraft.client.renderer.rendertype.RenderType[256];
	private static int[] iTexel = new int[256];
	private static float[] iDist = new float[256];
	private static boolean mirrored;
	private static int walkLimit;
	// the part walk's matrix stack (depth <= part count <= MAX_PARTS)
	private static final float[] STACK = new float[(MAX_PARTS + 2) * 12]; // PartPose rows per depth
	private static int depth;
	private static boolean prepared;

	// stats (renderProfile)
	private static long lastLog;
	private static int statInstances;
	private static int statDraws;
	private static int statFrames;
	private static int built;
	private static int statRecorded;
	private static final int[] REJECTS = new int[8];
	private static long lastRejectLog;

	// renderProfile: why submits went to vanilla's path (0 off/offscreen, 1 render type, 2 pack shaders, 3 model class,
	// 4 mesh unsupported, 5 texel budget, 6 part tree / mirrored)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: recorded {}, vanilla {} (reasons {})", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS));
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	// Bench: in-run A/B - on in even, off in odd wall-clock periods of this many ms (0 = off).
	private static final long AB_MS = Long.getLong("velo.gpuEntitiesAB", 0L);

	public static boolean active() {
		// Velo Shaders replace the entity shaders the GPU path compiles against (their inputs don't match): the normal path then
		if (KILL || failed || !PerformanceBoostModule.gpuEntities || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()
				|| net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	// Compiles the twins of the common entity pipelines at once (first activation, usually while the world loads) instead of
	// one ~25 ms hitch per new entity type mid-play; a twin that doesn't compile turns the feature off for the session.
	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			for (var vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.ENTITY_SOLID,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT, net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT_CULL,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_TRANSLUCENT, net.minecraft.client.renderer.RenderPipelines.ARMOR_CUTOUT_NO_CULL,
					net.minecraft.client.renderer.RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL, net.minecraft.client.renderer.RenderPipelines.GLINT}) {
				if (!TWINS.containsKey(vanilla)) {
					var twin = twin(vanilla, GLINT_VSH.equals(vanilla.getVertexShader()));
					var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
					if (compiled == null || !compiled.isValid()) {
						gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
						return;
					}
					TWINS.put(vanilla, twin);
				}
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	// Mods that draw or pose entity models themselves (their own part trees, per-vertex animation, extra geometry hooked
	// into the vanilla walk) - with any of them every entity stays on vanilla's path.
	private static final String[] MODS = {"oculus", "entity_model_features", "entity_texture_features",
			"figura", "essential", "skinlayers3d", "player-animator", "playeranimator", "bendy-lib", "emotecraft", "optifabric", "physicsmod",
			"customplayermodels", "cpm", "fabric_animations", "mobends", "first-person-model", "firstperson", "realcamera", "vulkanmod"};
	// Mixins on the model classes that are known to keep vanilla's semantics (same cubes, same walk).
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.",
			// handled below: a part carrying its extra transform sends the model to vanilla's path
			"gg.essential.mixins.transformers.client.model.geom.Mixin_ExtraTransform_ModelPart",
			// only tells Iris which entity is being drawn - for a shader pack, and with one on nothing is recorded here
			"net.irisshaders.iris.mixin.entity_render_context.MixinModelFeatureRenderer",
			// 3D Skin Layers: asked per part, see below
			"dev.tr7zw.skinlayers.mixin.ModelPartMixin",
			// Fabric API: only a lookup of a model's child parts
			"net.fabricmc.fabric.mixin.client.rendering.ModelMixin",
			// BetterBlockEntities (a Velo performance mod): a faster translucent sort and block entity crack overlays
			"betterblockentities.mixin.render.immediate.ModelFeatureRendererMixin"};

	// Mods that change how a single part is drawn - which walk() does itself, so those parts are asked about, and a model
	// with one goes vanilla's way: Essential's extra matrix per part (emotes) and 3D Skin Layers' mesh put in a part's
	// place. Everything else they do poses parts or adds layers and arrives here like any other submit, so neither mod
	// switches GPU entities off any more (2026-12-09). null = not installed, or its method is gone (then the mod stays on
	// the list above and everything is vanilla).
	private static final java.lang.invoke.MethodHandle ESSENTIAL_EXTRA = partHook("essential", "getExtra");
	private static final java.lang.invoke.MethodHandle SKIN_LAYERS_MESH = partHook("skinlayers3d", "getInjectedMesh");

	private static java.lang.invoke.MethodHandle partHook(String mod, String name) {
		if (Boolean.getBoolean("velo.noGpuEntities." + mod) || !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(mod)) {
			return null;
		}
		try {
			var method = net.minecraft.client.model.geom.ModelPart.class.getMethod(name);
			return java.lang.invoke.MethodHandles.publicLookup().unreflect(method)
					.asType(java.lang.invoke.MethodType.methodType(Object.class, net.minecraft.client.model.geom.ModelPart.class));
		} catch (Throwable t) {
			return null;
		}
	}

	private static boolean drawnByAMod(net.minecraft.client.model.geom.ModelPart part) {
		try {
			if (ESSENTIAL_EXTRA != null && (Object) ESSENTIAL_EXTRA.invokeExact(part) != null) {
				return true;
			}
			return SKIN_LAYERS_MESH != null && (Object) SKIN_LAYERS_MESH.invokeExact(part) != null;
		} catch (Throwable t) {
			return true;
		}
	}

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod) && !(mod.equals("essential") && ESSENTIAL_EXTRA != null || mod.equals("skinlayers3d") && SKIN_LAYERS_MESH != null)) {
					return "mod " + mod + " renders entities itself";
				}
			}
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			// measured a clear win on Vulkan and - re-measured on a quieter machine (2026-12-02, 4 crowd runs: avg +9..+24%,
			// 1% low and p99 better in 3 of 4) - on OpenGL too; -Dvelo.noGpuEntitiesGl=true keeps OpenGL on vanilla's path
			if (!info.backendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan") && Boolean.getBoolean("velo.noGpuEntitiesGl")) {
				return "OpenGL backend (-Dvelo.noGpuEntitiesGl=true)";
			}
			boolean discrete = info.type() == com.mojang.blaze3d.systems.DeviceType.DISCRETE || AutoVulkan.goodVulkanGpu(info.name());
			if (!discrete || !AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + info.name() + ", " + info.type() + ")";
			}
			for (String cls : new String[] {"net/minecraft/client/model/geom/ModelPart", "net/minecraft/client/model/geom/ModelPart$Cube",
					"net/minecraft/client/model/Model", "net/minecraft/client/renderer/feature/ModelFeatureRenderer"}) {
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

	// Vanilla's model writer for this submit (ModelFeatureRenderer.prepareModel) is skipped when this returns true.
	@SuppressWarnings({"unchecked", "rawtypes"})
	public static boolean record(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> submit) {
		if (net.veloclient.velo.devbuild.rewind.StudioActors.posed(submit.state())) {
			return false; // Rewind Studio bends and moves the parts of this one
		}
		if (!active() || submit.sheetedDecalPose() != null || offscreen() || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(0);
		}
		try {
			var type = submit.renderType();
			Kind kind = KINDS.get(type);
			if (kind == null) {
				kind = kind(type);
				KINDS.put(type, kind);
			}
			if (kind == NO_KIND || packShaders()) {
				return reject(kind == NO_KIND ? 1 : 2);
			}
			@SuppressWarnings({"unchecked", "rawtypes"})
			net.minecraft.client.model.Model model = submit.model();
			Boolean ok = MODEL_OK.get(model.getClass());
			if (ok == null) {
				ok = model.getClass().getMethod("renderToBuffer", com.mojang.blaze3d.vertex.PoseStack.class, com.mojang.blaze3d.vertex.VertexConsumer.class,
						int.class, int.class, int.class).getDeclaringClass() == net.minecraft.client.model.Model.class;
				MODEL_OK.put(model.getClass(), ok);
			}
			if (!ok) {
				return reject(3);
			}
			LOOKUP.ref = model.root();
			Mesh mesh = MESHES.get(LOOKUP);
			LOOKUP.ref = null;
			if (mesh == null) {
				mesh = build(model);
				MESHES.put(new IdentityKey(model.root()), mesh);
				built++;
			}
			if (mesh == UNSUPPORTED || texels + mesh.stride > MAX_TEXELS) {
				return reject(mesh == UNSUPPORTED ? 4 : 5);
			}
			if (data.length < (texels + mesh.stride) * 4) {
				data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, (texels + mesh.stride) * 4));
			}
			// pose it exactly like vanilla's prepareModel would before writing the vertices
			model.setupAnim(submit.state());
			int at = texels * 4;
			int light = submit.lightCoords();
			int overlay = submit.overlayCoords();
			int c = submit.tintedColor();
			float[] d = data;
			d[at] = light & 0xFFFF;
			d[at + 1] = light >>> 16;
			d[at + 2] = overlay & 0xFFFF;
			d[at + 3] = overlay >>> 16;
			d[at + 4] = (c >> 16 & 0xFF) / 255f;
			d[at + 5] = (c >> 8 & 0xFF) / 255f;
			d[at + 6] = (c & 0xFF) / 255f;
			d[at + 7] = (c >>> 24) / 255f;
			var sprite = submit.sprite();
			if (sprite != null) {
				// TextureAtlasSprite.wrap: u -> u0 + (u1 - u0) * u
				d[at + 8] = sprite.getU1() - sprite.getU0();
				d[at + 9] = sprite.getV1() - sprite.getV0();
				d[at + 10] = sprite.getU0();
				d[at + 11] = sprite.getV0();
			} else {
				d[at + 8] = 1f;
				d[at + 9] = 1f;
				d[at + 10] = 0f;
				d[at + 11] = 0f;
			}
			net.veloclient.velo.client.util.PartPose.root(STACK, 0, submit.pose().pose());
			depth = 0;
			mirrored = false;
			walkLimit = mesh.partCount;
			int parts = walk(model.root(), at + HEADER * 4, 0, true);
			if (parts != mesh.partCount || mirrored) {
				return reject(6); // the part tree changed shape, or a mirrored part: vanilla draws it
			}
			if (count == iMesh.length) {
				int n = count * 2;
				iMesh = java.util.Arrays.copyOf(iMesh, n);
				iKind = java.util.Arrays.copyOf(iKind, n);
				iType = java.util.Arrays.copyOf(iType, n);
				iTexel = java.util.Arrays.copyOf(iTexel, n);
				iDist = java.util.Arrays.copyOf(iDist, n);
			}
			var p = submit.pose().pose();
			iMesh[count] = mesh;
			iKind[count] = kind;
			iType[count] = type;
			iTexel[count] = texels;
			iDist[count] = p.m30() * p.m30() + p.m31() * p.m31() + p.m32() * p.m32();
			count++;
			texels += mesh.stride;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// ModelPart.render's walk: a part is entered when visible and it has cubes or children; skipDraw hides only its own
	// cubes. Parts that aren't drawn get a zero matrix (their vertices collapse to one point). Writes three rows per part
	// at {@code base + index * 12}; returns the next part index - the same depth-first order build() numbered them in.
	private static int walk(net.minecraft.client.model.geom.ModelPart part, int base, int index, boolean parentEntered) {
		var access = (net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part;
		var cubes = access.velo$cubes();
		var children = access.velo$children();
		int my = index++;
		boolean enter = parentEntered && part.visible && (!cubes.isEmpty() || !children.isEmpty());
		if (enter && (ESSENTIAL_EXTRA != null || SKIN_LAYERS_MESH != null) && drawnByAMod(part)) {
			mirrored = true; // only vanilla's walk draws what the mod put on this part: the model goes vanilla's way
			enter = false;
		}
		int o = base + my * 12;
		if (my >= walkLimit) {
			mirrored = true; // more parts than the mesh holds: let vanilla draw it
		} else if (enter) {
			// ModelPart.translateAndRotate on the pose alone (the shader derives normals itself): translate, ZYX rotation,
			// scale - the same operations, without the normal matrix and quaternion PoseStack would also compute
			int to = ++depth * 12;
			net.veloclient.velo.client.util.PartPose.child(STACK, to - 12, to, part.x / 16f, part.y / 16f, part.z / 16f,
					part.xRot, part.yRot, part.zRot, part.xScale, part.yScale, part.zScale);
			// only a scale can turn faces inside out; the root answers for the pose the model got
			if ((depth == 1 || part.xScale != 1f || part.yScale != 1f || part.zScale != 1f)
					&& net.veloclient.velo.client.util.PartPose.mirrored(STACK, to)) {
				mirrored = true;
			}
			if (!part.skipDraw) {
				System.arraycopy(STACK, to, data, o, 12);
			} else {
				java.util.Arrays.fill(data, o, o + 12, 0f);
			}
		} else {
			java.util.Arrays.fill(data, o, o + 12, 0f);
		}
		for (var child : children.values()) {
			index = walk(child, base, index, enter);
		}
		if (enter && my < walkLimit) {
			depth--;
		}
		return index;
	}

	private static void numberParts(net.minecraft.client.model.geom.ModelPart part, java.util.List<net.minecraft.client.model.geom.ModelPart> out) {
		out.add(part);
		for (var child : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$children().values()) {
			numberParts(child, out);
		}
	}

	// Sodium writes a cube's face normals from a cache it keys by the pose's normal matrix, and that cache starts out keyed
	// to the identity matrix with nothing computed: the identity meshes below would get zero normals (lit like ambient
	// only) if the first cubes Sodium ever writes are ours. One cube written with another normal matrix first (into a
	// scratch buffer) makes the identity normals really computed. Without Sodium it's one wasted cube.
	private static void primeNormals(java.util.List<net.minecraft.client.model.geom.ModelPart> parts, com.mojang.blaze3d.vertex.PoseStack.Pose identity) {
		for (var part : parts) {
			var cubes = ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes();
			if (!cubes.isEmpty()) {
				var primer = new com.mojang.blaze3d.vertex.PoseStack();
				primer.last().normal().rotateX(1f);
				var scratch = new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096);
				try {
					var b = new com.mojang.blaze3d.vertex.BufferBuilder(scratch, com.mojang.blaze3d.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
					cubes.get(0).compile(primer.last(), b, 0, 0, -1);
					try (var done = b.build()) {
						// thrown away
					}
				} finally {
					scratch.close();
				}
				return;
			}
		}
	}

	private static Mesh build(net.minecraft.client.model.Model<?> model) {
		java.util.List<net.minecraft.client.model.geom.ModelPart> parts = new java.util.ArrayList<>();
		numberParts(model.root(), parts);
		if (parts.size() > MAX_PARTS || parts.isEmpty()) {
			return UNSUPPORTED;
		}
		int cubes = 0;
		for (var part : parts) {
			if (part.getClass() != net.minecraft.client.model.geom.ModelPart.class) {
				return UNSUPPORTED; // a mod's own part type may draw differently
			}
			cubes += ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes().size();
		}
		if (cubes == 0) {
			return UNSUPPORTED;
		}
		int stride = HEADER + parts.size() * 3;
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(cubes * 6 * 4 * STRIDE + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.PrimitiveTopology.QUADS,
					com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var identity = IDENTITY.last();
			primeNormals(parts, identity);
			for (int i = 0; i < parts.size(); i++) {
				for (var cube : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) parts.get(i)).velo$cubes()) {
					// the overlay slot carries (part, stride); light, overlay and tint come from the instance data
					cube.compile(identity, builder, 0, i | stride << 16, -1);
				}
			}
			try (var built = builder.build()) {
				if (built == null) {
					return UNSUPPORTED;
				}
				java.nio.ByteBuffer vb = built.vertexBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.quadCount = vertices / 4;
				mesh.partCount = parts.size();
				mesh.stride = stride;
				mesh.id = nextMeshId++;
				mesh.centres = new float[mesh.quadCount * 3];
				mesh.quadPart = new int[mesh.quadCount];
				int base = vb.position();
				for (int v = 0; v < vertices; v++) {
					if ((vb.getInt(base + v * STRIDE + 32) & 0xFFFFFF) == 0) {
						return UNSUPPORTED; // no normal written: vanilla draws it (lit like a part facing nowhere otherwise)
					}
				}
				for (int q = 0; q < mesh.quadCount; q++) {
					float cx = 0f, cy = 0f, cz = 0f;
					for (int v = 0; v < 4; v++) {
						int at = base + (q * 4 + v) * STRIDE;
						cx += vb.getFloat(at);
						cy += vb.getFloat(at + 4);
						cz += vb.getFloat(at + 8);
					}
					mesh.centres[q * 3] = cx / 4f;
					mesh.centres[q * 3 + 1] = cy / 4f;
					mesh.centres[q * 3 + 2] = cz / 4f;
					mesh.quadPart[q] = vb.getShort(base + q * 4 * STRIDE + 24) & 0xFFFF;
				}
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU entity mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, vb);
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ENTITY_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/entity");
	private static final net.minecraft.resources.Identifier GLINT_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/glint");
	private static com.mojang.blaze3d.pipeline.BindGroupLayout veloLayout;

	private static Kind kind(net.minecraft.client.renderer.rendertype.RenderType type) {
		var vanilla = type.pipeline();
		if (type.isOutline() || type.primitiveTopology() != com.mojang.blaze3d.PrimitiveTopology.QUADS) {
			return noKind(type, "outline / topology");
		}
		boolean glint = GLINT_VSH.equals(vanilla.getVertexShader());
		if (!glint && !(ENTITY_VSH.equals(vanilla.getVertexShader()) && type.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)) {
			return noKind(type, "shader " + vanilla.getVertexShader() + " / format " + type.format());
		}
		// the binding array has a slot per possible vertex buffer: only binding 0 may be used
		var bindings = vanilla.getVertexFormatBindings();
		for (int i = 1; i < bindings.length; i++) {
			if (bindings[i] != null) {
				return noKind(type, "extra vertex binding " + i);
			}
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla, glint);
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
			if (compiled == null || !compiled.isValid()) {
				if (veloShadersLoaded()) {
					// Velo Shaders' entity shaders are loaded (the module is switching): the normal path until the next reload
					return noKind(type, "Velo Shaders' entity shaders");
				}
				throw new IllegalStateException("Velo GPU entity pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		Kind k = new Kind();
		k.twin = twin;
		k.blended = type.hasBlending();
		k.sorted = type.sortOnUpload();
		k.id = nextKindId++;
		return k;
	}

	// The built-in Velo Shaders pack is part of the loaded resources (its entity shaders replace the ones the twins compile against)
	private static boolean veloShadersLoaded() {
		try {
			return net.veloclient.velo.client.modules.rendering.VeloShaderCompat.postChainLoaded(
					net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders"));
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static Kind noKind(net.minecraft.client.renderer.rendertype.RenderType type, String why) {
		if (PROFILE) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} stays vanilla ({})", type, why);
		}
		return NO_KIND;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v, boolean glint) {
		if (veloLayout == null) {
			veloLayout = com.mojang.blaze3d.pipeline.BindGroupLayout.builder()
					.withUniform("VeloBatch", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloInstances", com.mojang.blaze3d.shaders.UniformType.TEXEL_BUFFER, com.mojang.blaze3d.GpuFormat.RGBA32_FLOAT)
					.build();
		}
		var loc = v.getLocation();
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_entity/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/entity_gpu"))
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
		if (glint) {
			b.withShaderDefine("VELO_GLINT");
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

	// ---------------------------------------------------------------- drawing

	private static final class Draw {
		Kind kind;
		net.minecraft.client.renderer.rendertype.RenderType type;
		Mesh mesh;
		int base;          // first texel
		int instances;
		int firstIndex;    // sorted draws: into the sorted index buffer; -1 = sequential quads
		int slot;          // VeloBatch slot
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	// Render types prepared this frame (-Dvelo.noPrepMemo=true: prepare once per draw like before).
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> PREP_MEMO = new java.util.IdentityHashMap<>();
	private static final boolean PREP_NO_MEMO = Boolean.getBoolean("velo.noPrepMemo");
	private static final java.util.ArrayList<Draw> OPAQUE = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Draw> BLENDED = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.blaze3d.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.blaze3d.buffers.GpuBuffer batchBuffer;
	private static com.mojang.blaze3d.buffers.GpuBuffer sortedIndices;
	// The per-frame buffers rotate over RING sets: a frame never rewrites a buffer the previous frames' draws may still be
	// reading (on OpenGL a buffer update of an in-flight buffer can stall the driver or copy behind the scenes).
	private static final int RING = Boolean.getBoolean("velo.gpuEntitiesNoRing") ? 1 : 4;
	private static final com.mojang.blaze3d.buffers.GpuBuffer[][] RING_BUFFERS = new com.mojang.blaze3d.buffers.GpuBuffer[RING][3];
	private static int ringAt;
	private static long statUploadNs;
	private static long statDrawNs;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer batchBytes;
	private static java.nio.ByteBuffer indexBytes;
	private static float[] ordered = new float[1 << 16];
	private static long[] keys = new long[256];
	private static int[] order = new int[1024];
	private static int[] spare = new int[1024];
	private static int[] bits = new int[1024];
	private static final int[] COUNT = new int[2048];
	private static com.mojang.blaze3d.buffers.GpuBuffer sequential;
	private static com.mojang.blaze3d.IndexType sequentialType;
	private static int align;

	// Draws this frame's opaque (false) or blended (true) instances - after vanilla's model group of that phase.
	public static void flush(boolean translucentPhase) {
		if (count == 0) {
			return;
		}
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (failed) {
			reset();
			return;
		}
		try {
			if (!prepared) {
				prepareFrame();
			}
			drawList(OPAQUE);
			if (translucentPhase) {
				drawList(BLENDED);
			}
		} catch (Throwable t) {
			fail(t);
			reset();
		}
	}

	// End of the feature pass: anything a phase didn't draw, then the next frame starts empty.
	public static void flushAll() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (count > 0 && !failed) {
			try {
				if (!prepared) {
					prepareFrame();
				}
				drawList(OPAQUE);
				drawList(BLENDED);
			} catch (Throwable t) {
				fail(t);
			}
		}
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} instances / {} draws per frame, {} meshes ({} new), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), built, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statUploadNs = 0;
				statDrawNs = 0;
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				built = 0;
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
		for (Draw d : OPAQUE) {
			recycle(d);
		}
		for (Draw d : BLENDED) {
			recycle(d);
		}
		OPAQUE.clear();
		BLENDED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		java.util.Arrays.fill(iKind, 0, count, null);
		java.util.Arrays.fill(iType, 0, count, null);
		count = 0;
		texels = 0;
		prepared = false;
	}

	private static void recycle(Draw d) {
		d.kind = null;
		d.type = null;
		d.mesh = null;
		d.prepared = null;
		if (SPARE.size() < 1024) {
			SPARE.add(d);
		}
	}

	private static Draw draw() {
		Draw d = SPARE.poll();
		return d != null ? d : new Draw();
	}

	// Batches (same mesh + render type, unsorted) become one instanced draw over consecutive instance data; sorted
	// (translucent) instances one draw each, far to near. Uploads the instance data, the batch slots and the sorted
	// indices, and prepares every render type - all before any pass opens.
	private static void prepareFrame() {
		prepared = true;
		long started = PROFILE ? System.nanoTime() : 0L;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (RING > 1) {
			RING_BUFFERS[ringAt][0] = instanceBuffer;
			RING_BUFFERS[ringAt][1] = batchBuffer;
			RING_BUFFERS[ringAt][2] = sortedIndices;
			ringAt = (ringAt + 1) % RING;
			instanceBuffer = RING_BUFFERS[ringAt][0];
			batchBuffer = RING_BUFFERS[ringAt][1];
			sortedIndices = RING_BUFFERS[ringAt][2];
		}
		if (align == 0) {
			align = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		}
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		if (ordered.length < texels * 4) {
			ordered = new float[Math.max(ordered.length * 2, texels * 4)];
		}
		int sortedCount = 0;
		int plain = 0;
		for (int i = 0; i < count; i++) {
			if (iKind[i].sorted) {
				sortedCount++;
			} else {
				// kind ids and mesh ids are small: (kind, mesh, record order) in one long
				keys[plain++] = (long) iKind[i].id << 42 | (long) iMesh[i].id << 21 | i;
			}
		}
		java.util.Arrays.sort(keys, 0, plain);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		long currentKey = -1;
		for (int k = 0; k < plain; k++) {
			int i = (int) (keys[k] & 0x1FFFFF);
			long key = keys[k] >>> 21;
			Mesh mesh = iMesh[i];
			if (current == null || key != currentKey || current.instances >= MAX_INSTANCES) {
				current = draw();
				current.kind = iKind[i];
				current.type = iType[i];
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				current.firstIndex = -1;
				(current.kind.blended ? BLENDED : OPAQUE).add(current);
				currentKey = key;
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
			cursor += mesh.stride;
			current.instances++;
		}
		if (sortedCount > 0) {
			int[] idx = new int[sortedCount];
			int n = 0;
			for (int i = 0; i < count; i++) {
				if (iKind[i].sorted) {
					idx[n++] = i;
				}
			}
			// far to near (insertion sort: a few dozen players)
			for (int a = 1; a < n; a++) {
				int v = idx[a];
				float dv = iDist[v];
				int b = a - 1;
				while (b >= 0 && iDist[idx[b]] < dv) {
					idx[b + 1] = idx[b];
					b--;
				}
				idx[b + 1] = v;
			}
			int totalQuads = 0;
			for (int a = 0; a < n; a++) {
				totalQuads += iMesh[idx[a]].quadCount;
			}
			long bytes = (long) totalQuads * 6 * 4;
			if (indexBytes == null || indexBytes.capacity() < bytes) {
				if (indexBytes != null) {
					org.lwjgl.system.MemoryUtil.memFree(indexBytes);
				}
				indexBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, bytes * 2));
			}
			indexBytes.clear();
			warmBegin();
			int written = 0;
			for (int a = 0; a < n; a++) {
				int i = idx[a];
				Mesh mesh = iMesh[i];
				Draw d = draw();
				d.kind = iKind[i];
				d.type = iType[i];
				d.mesh = mesh;
				d.base = cursor;
				d.instances = 1;
				d.firstIndex = written;
				(d.kind.blended ? BLENDED : OPAQUE).add(d);
				System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
				writeSortedQuads(mesh, iTexel[i] * 4 + HEADER * 4, iDist[i]);
				written += mesh.quadCount * 6;
				cursor += mesh.stride;
			}
			indexBytes.flip();
			if (sortedIndices == null || sortedIndices.size() < bytes) {
				if (sortedIndices != null) {
					sortedIndices.close();
				}
				sortedIndices = device.createBuffer(() -> "Velo GPU entity sorted quads", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_INDEX
						| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, bytes - 1)) << 1));
			}
			device.createCommandEncoder().writeToBuffer(sortedIndices.slice(0, indexBytes.remaining()), indexBytes);
		}
		// instance data (texel buffer, bound whole)
		long instBytes = (long) cursor * 16;
		if (instanceBuffer == null || instanceBuffer.size() < instBytes) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			long size = Math.min((long) MAX_TEXELS * 16, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, instBytes - 1)) << 1));
			instanceBuffer = device.createBuffer(() -> "Velo GPU entity instances", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, size);
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, instBytes));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		// one VeloBatch slot per draw: the draw's first texel
		int draws = OPAQUE.size() + BLENDED.size();
		long slotBytes = (long) draws * align;
		if (batchBuffer == null || batchBuffer.size() < slotBytes) {
			if (batchBuffer != null) {
				batchBuffer.close();
			}
			batchBuffer = device.createBuffer(() -> "Velo GPU entity batches", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM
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
		PREP_MEMO.clear();
		for (var list : java.util.List.of(OPAQUE, BLENDED)) {
			for (Draw d : list) {
				d.slot = slot;
				batchBytes.putInt(slot * align, d.base);
				slot++;
				// prepare() writes uniforms: all of it before a pass opens. One answer per render type and frame:
				// many draws share a type, and every prepare() resolves its textures again.
				var p = PREP_NO_MEMO ? null : PREP_MEMO.get(d.type);
				if (p == null) {
					p = d.type.prepare();
					PREP_MEMO.put(d.type, p);
				}
				d.prepared = p;
			}
		}
		batchBytes.position(0).limit((int) slotBytes);
		device.createCommandEncoder().writeToBuffer(batchBuffer.slice(0, slotBytes), batchBytes);
		if (maxQuads > 0) {
			var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
			sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
			sequentialType = seq.type();
		}
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	// Back-to-front quad order for one instance (each quad's centre through its part's rows, like vanilla sorts the
	// posed vertices), appended to indexBytes.
	// Warm start for the per-quad sort: last frame's quad order of the instance with the same mesh at the closest camera
	// distance. A player turns or walks only a little from one frame to the next, so the insertion sort then moves
	// almost nothing instead of ~n^2/4 quads. It is only the starting order - the sort still runs over this frame's
	// distances - so a wrong match costs time, never correctness. -Dvelo.noWarmSort=true turns it off.
	private static final boolean WARM_SORT = !Boolean.getBoolean("velo.noWarmSort");
	private static final boolean PROFILE_SORT = Boolean.getBoolean("velo.renderProfile");
	private static final boolean WARM_AB = net.veloclient.velo.client.util.PerfAB.listed("warmsort");
	private static Mesh[] warmMesh = new Mesh[64];
	private static Mesh[] warmMeshPrev = new Mesh[64];
	private static float[] warmDist = new float[64];
	private static float[] warmDistPrev = new float[64];
	private static int[] warmAt = new int[64];
	private static int[] warmAtPrev = new int[64];
	private static int[] warmOrders = new int[8192];
	private static int[] warmOrdersPrev = new int[8192];
	private static int warmN;
	private static int warmNPrev;
	private static int warmUsed;
	// Camera-local reuse (same idea as the held meshes' sort reuse): an instance whose part matrices are still within a
	// tolerance of the ones its order was last really sorted for keeps that order - no distances, no sort. The reference
	// snapshot is carried forward unchanged while reused, so drift can never add up. -Dvelo.noSortReuse=true turns it off.
	private static final boolean REUSE_SORT = !Boolean.getBoolean("velo.noSortReuse");
	private static final float REUSE_TRANS = 0.002f;
	private static final float REUSE_TRANS_RATIO = 0.03f;
	private static final float REUSE_ROT = 0.03f;
	private static float[] warmParts = new float[8192];
	private static float[] warmPartsPrev = new float[8192];
	private static int[] warmPAt = new int[64];
	private static int[] warmPAtPrev = new int[64];
	private static int warmPartsUsed;
	public static int statSortReused;
	public static int statSorted;
	public static int statNoBest, statBig, statRot, statTrans;

	// this frame's sorted instances become the next frame's starting orders
	// the sorted instances of every flush of a frame are kept together: a frame can flush several times (one per feature
	// phase), and the next frame's instance is then found whichever phase it was in
	private static int warmFrame = -2;

	private static void warmBegin() {
		int realFrame = net.veloclient.velo.client.util.PosePool.frame();
		if (realFrame >= 0 && realFrame == warmFrame) {
			return;
		}
		warmFrame = realFrame;
		Mesh[] mm = warmMeshPrev;
		warmMeshPrev = warmMesh;
		warmMesh = mm;
		java.util.Arrays.fill(warmMesh, 0, Math.min(warmNPrev, warmMesh.length), null);
		float[] dd = warmDistPrev;
		warmDistPrev = warmDist;
		warmDist = dd;
		int[] aa = warmAtPrev;
		warmAtPrev = warmAt;
		warmAt = aa;
		int[] oo = warmOrdersPrev;
		warmOrdersPrev = warmOrders;
		warmOrders = oo;
		float[] pp = warmPartsPrev;
		warmPartsPrev = warmParts;
		warmParts = pp;
		int[] pa = warmPAtPrev;
		warmPAtPrev = warmPAt;
		warmPAt = pa;
		warmPartsUsed = 0;
		warmNPrev = warmN;
		warmN = 0;
		warmUsed = 0;
	}

	private static void writeSortedQuads(Mesh m, int partsAt, float dist) {
		int q = m.quadCount;
		if (order.length < q) {
			order = new int[q * 2];
			spare = new int[q * 2];
			bits = new int[q * 2];
		}
		// the insertion sort (<= 256 quads) is the one that profits from a good start; the radix sort ignores it
		boolean warm = WARM_SORT && q <= 256 && !(WARM_AB && net.veloclient.velo.client.util.PerfAB.offPhase);
		int from = -1;
		int bestJ = -1;
		if (warm) {
			float best = Float.MAX_VALUE;
			for (int j = 0; j < warmNPrev; j++) {
				if (warmMeshPrev[j] == m) {
					float dd = Math.abs(warmDistPrev[j] - dist);
					if (dd < best) {
						best = dd;
						from = warmAtPrev[j];
						bestJ = j;
					}
				}
			}
		}
		float[] p = data;
		int pc = m.partCount;
		boolean reused = false;
		if (PROFILE_SORT) {
			if (q > 256) {
				statBig++;
			} else if (bestJ < 0) {
				statNoBest++;
			}
		}
		if (bestJ >= 0 && REUSE_SORT && pc > 0) {
			int sa = warmPAtPrev[bestJ];
			float tolT = Math.max(REUSE_TRANS, REUSE_TRANS_RATIO * (float) Math.sqrt(dist));
			float[] ref = warmPartsPrev;
			reused = true;
			scan:
			for (int part = 0; part < pc; part++) {
				int o = partsAt + part * 12;
				int r = sa + part * 12;
				for (int k = 0; k < 12; k++) {
					float lim = (k & 3) == 3 ? tolT : REUSE_ROT;
					float d = p[o + k] - ref[r + k];
					if (!(d <= lim && d >= -lim)) {
						if (PROFILE_SORT) {
							if ((k & 3) == 3) {
								statTrans++;
							} else {
								statRot++;
							}
						}
						reused = false;
						break scan;
					}
				}
			}
		}
		if (reused) {
			System.arraycopy(warmOrdersPrev, from, order, 0, q);
		}
		for (int i = 0; i < q && !reused; i++) {
			int o = partsAt + m.quadPart[i] * 12;
			float x = m.centres[i * 3], y = m.centres[i * 3 + 1], z = m.centres[i * 3 + 2];
			float wx = p[o] * x + p[o + 1] * y + p[o + 2] * z + p[o + 3];
			float wy = p[o + 4] * x + p[o + 5] * y + p[o + 6] * z + p[o + 7];
			float wz = p[o + 8] * x + p[o + 9] * y + p[o + 10] * z + p[o + 11];
			bits[i] = Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz);
			order[i] = i;
		}
		if (!reused) {
			if (from >= 0) {
				System.arraycopy(warmOrdersPrev, from, order, 0, q);
			}
			radixSort(q);
		}
		if (PROFILE_SORT) {
			if (reused) {
				statSortReused++;
			} else {
				statSorted++;
			}
			if (((statSortReused + statSorted) & 0x3FFF) == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo model sort reuse: {} reused, {} sorted (>256 quads {}, no previous {}, moved {} / turned {})", statSortReused, statSorted, statBig, statNoBest, statTrans, statRot);
			}
		}
		if (warm) {
			if (warmN == warmMesh.length) {
				int n = warmN * 2;
				warmMesh = java.util.Arrays.copyOf(warmMesh, n);
				warmDist = java.util.Arrays.copyOf(warmDist, n);
				warmAt = java.util.Arrays.copyOf(warmAt, n);
				warmPAt = java.util.Arrays.copyOf(warmPAt, n);
			}
			if (warmPartsUsed + 12 * pc > warmParts.length) {
				warmParts = java.util.Arrays.copyOf(warmParts, Math.max(warmParts.length * 2, warmPartsUsed + 12 * pc));
			}
			warmPAt[warmN] = warmPartsUsed;
			if (reused) {
				System.arraycopy(warmPartsPrev, warmPAtPrev[bestJ], warmParts, warmPartsUsed, 12 * pc);
			} else {
				System.arraycopy(p, partsAt, warmParts, warmPartsUsed, 12 * pc);
			}
			warmPartsUsed += 12 * pc;
			if (warmUsed + q > warmOrders.length) {
				warmOrders = java.util.Arrays.copyOf(warmOrders, Math.max(warmOrders.length * 2, warmUsed + q));
			}
			warmMesh[warmN] = m;
			warmDist[warmN] = dist;
			warmAt[warmN] = warmUsed;
			System.arraycopy(order, 0, warmOrders, warmUsed, q);
			warmUsed += q;
			warmN++;
		}
		for (int i = q - 1; i >= 0; i--) {
			int v = order[i] * 4;
			indexBytes.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
		}
	}

	private static void drawList(java.util.ArrayList<Draw> list) {
		if (list.isEmpty()) {
			return;
		}
		long started = PROFILE ? System.nanoTime() : 0L;
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		com.mojang.blaze3d.pipeline.RenderPipeline pipe = null;
		com.mojang.blaze3d.buffers.GpuBuffer indices = null;
		try {
			for (Draw d : list) {
				var prepared = d.prepared;
				var target = prepared.outputTarget().getRenderTarget();
				if (pass == null || target != passTarget) {
					if (pass != null) {
						pass.close();
					}
					pass = encoder.createRenderPass(() -> "Velo GPU entities", target.getColorTextureView(), java.util.Optional.empty(),
							target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					pass.setUniform("VeloInstances", instanceBuffer);
					passTarget = target;
					pipe = null;
					indices = null;
				}
				if (pipe != d.kind.twin) {
					pipe = d.kind.twin;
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
				var want = d.firstIndex < 0 ? sequential : sortedIndices;
				if (indices != want) {
					pass.setIndexBuffer(want, d.firstIndex < 0 ? sequentialType : com.mojang.blaze3d.IndexType.INT);
					indices = want;
				}
				pass.drawIndexed(d.mesh.quadCount * 6, d.instances, Math.max(0, d.firstIndex), 0, 0);
				statDraws++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
			for (Draw d : list) {
				recycle(d);
			}
			list.clear();
			if (PROFILE) {
				statDrawNs += System.nanoTime() - started;
			}
		}
	}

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
		if (from != order) {
			System.arraycopy(from, 0, order, 0, n);
		}
	}

	// A resource pack or shader pack with its own entity shaders keeps vanilla's path (the twins copy vanilla's
	// fragment shader but bring their own vertex shader - a pack's vertex shader would be skipped).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/core/glint.vsh", "shaders/core/glint.fsh",
					"shaders/include/light.glsl", "shaders/include/fog.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities: a pack replaces the entity shaders - entities stay on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Resource reload: shaders/packs may have changed, meshes are rebuilt on demand.
	public static void clear() {
		reset();
		for (Mesh mesh : MESHES.values()) {
			if (mesh != null && mesh.vertices != null) {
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
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("entities", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU entities failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.3 && <26.4 {
		/*// 26.3 (renderpearl): the same as 26.2, drawn into the pass vanilla hands to each model group (nothing may be written to
	// a buffer while a pass is open, so all uploads happen when vanilla finished preparing the frame), with twins of the
	// order-independent transparency (OIT) stage pipelines when Improved Transparency is on.
	private static final int HEADER = 3;               // texels in front of the parts (light/overlay, tint, uv transform)
	private static final int MAX_PARTS = 128;
	// 16 MiB of RGBA32F: far below what every GPU that passes the gate supports, and big enough that a whole spawn (base,
	// trim and glint layers of the same armour) never splits between the GPU and vanilla (EQUAL depth would speckle)
	private static final int MAX_TEXELS = 1 << 20;
	private static final int STRIDE = 36;              // DefaultVertexFormat.ENTITY
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");

	private static volatile boolean failed;
	private static String gateReason;                  // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		com.mojang.renderpearl.api.buffers.GpuBuffer vertices;
		int quadCount;
		int partCount;
		int stride;
		int id;
		float[] centres;
		int[] quadPart;
	}

	// one per vanilla render type we can draw: the twin pipeline and how it's ordered
	private static final class Kind {
		com.mojang.renderpearl.api.pipeline.RenderPipeline twin;
		boolean blended;
		boolean sorted;
		int id;
		// twins of the OIT stage pipelines (DEPTH_BOUNDS, TRANSMITTANCE, ACCUMULATE), null without an OIT set
		com.mojang.renderpearl.api.pipeline.RenderPipeline[] oit;
	}

	private static final Mesh UNSUPPORTED = new Mesh();
	private static final Kind NO_KIND = new Kind();
	private static int nextMeshId = 1;
	private static int nextKindId = 1;

	// keyed by the model's root part: wrappers like Model.Simple are made new every frame around the same part tree.
	// Bounded - an evicted mesh's buffer is closed, so a part tree that does change every frame can never pile up.
	private static final java.util.LinkedHashMap<IdentityKey, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<IdentityKey, Mesh> eldest) {
			if (size() > 512) {
				Mesh m = eldest.getValue();
				if (m != null && m.vertices != null && !inFrame(m)) {
					m.vertices.close();
					return true;
				}
			}
			return false;
		}
	};

	private static final class IdentityKey {
		Object ref;

		IdentityKey(Object ref) {
			this.ref = ref;
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof IdentityKey k && k.ref == ref;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(ref);
		}
	}

	private static final IdentityKey LOOKUP = new IdentityKey(null);
	private static final java.util.Map<net.minecraft.client.renderer.rendertype.RenderType, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<Class<?>, Boolean> MODEL_OK = new java.util.IdentityHashMap<>();
	private static final com.mojang.blaze3d.vertex.PoseStack IDENTITY = new com.mojang.blaze3d.vertex.PoseStack();

	// ---------------------------------------------------------------- this frame's instances (parallel arrays)

	private static float[] data = new float[1 << 16];  // 4 floats per texel, instances back to back in record order
	private static int texels;
	private static int count;
	private static Mesh[] iMesh = new Mesh[256];
	private static Kind[] iKind = new Kind[256];
	private static net.minecraft.client.renderer.rendertype.RenderType[] iType = new net.minecraft.client.renderer.rendertype.RenderType[256];
	private static int[] iTexel = new int[256];
	private static float[] iDist = new float[256];
	private static boolean mirrored;
	private static int walkLimit;
	// the part walk's matrix stack (depth <= part count <= MAX_PARTS)
	private static final float[] STACK = new float[(MAX_PARTS + 2) * 12]; // PartPose rows per depth
	private static int depth;
	private static boolean prepared;

	// stats (renderProfile)
	private static long lastLog;
	private static int statInstances;
	private static int statDraws;
	private static int statFrames;
	private static int built;
	private static int statRecorded;
	private static final int[] REJECTS = new int[8];
	private static long lastRejectLog;

	// renderProfile: why submits went to vanilla's path (0 off/offscreen, 1 render type, 2 pack shaders, 3 model class,
	// 4 mesh unsupported, 5 texel budget, 6 part tree / mirrored)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: recorded {}, vanilla {} (reasons {})", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS));
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	// Bench: in-run A/B - on in even, off in odd wall-clock periods of this many ms (0 = off).
	private static final long AB_MS = Long.getLong("velo.gpuEntitiesAB", 0L);

	public static boolean active() {
		// Velo Shaders replace the entity shaders the GPU path compiles against (their inputs don't match): the normal path then
		if (KILL || failed || !PerformanceBoostModule.gpuEntities || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()
				|| net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	// Compiles the twins of the common entity pipelines at once (first activation, usually while the world loads) instead of
	// one ~25 ms hitch per new entity type mid-play; a twin that doesn't compile turns the feature off for the session.
	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			for (var vanilla : new com.mojang.renderpearl.api.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.ENTITY_SOLID,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT, net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT_CULL,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_TRANSLUCENT, net.minecraft.client.renderer.RenderPipelines.ARMOR_CUTOUT_NO_CULL,
					net.minecraft.client.renderer.RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL, net.minecraft.client.renderer.RenderPipelines.ARMOR_CUTOUT_NO_CULL_GLINT,
				net.minecraft.client.renderer.RenderPipelines.ENTITY_SOLID_GLINT}) {
				if (twinOf(vanilla) == null) {
					gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
					return;
				}
			}
			for (var set : new net.minecraft.client.renderer.oit.OitPipelineSet[] {net.minecraft.client.renderer.RenderPipelines.OIT_ENTITY,
					net.minecraft.client.renderer.RenderPipelines.OIT_ENTITY_CULL}) {
				for (var stage : net.minecraft.client.renderer.oit.OitStage.values()) {
					if (twinOf(set.getPipeline(stage)) == null) {
						gateReason = "OIT pipeline twin for " + set.getPipeline(stage).getLocation() + " doesn't compile";
						return;
					}
				}
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	// Mods that draw or pose entity models themselves (their own part trees, per-vertex animation, extra geometry hooked
	// into the vanilla walk) - with any of them every entity stays on vanilla's path.
	private static final String[] MODS = {"oculus", "entity_model_features", "entity_texture_features",
			"figura", "essential", "skinlayers3d", "player-animator", "playeranimator", "bendy-lib", "emotecraft", "optifabric", "physicsmod",
			"customplayermodels", "cpm", "fabric_animations", "mobends", "first-person-model", "firstperson", "realcamera", "vulkanmod"};
	// Mixins on the model classes that are known to keep vanilla's semantics (same cubes, same walk).
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.",
			// handled below: a part carrying its extra transform sends the model to vanilla's path
			"gg.essential.mixins.transformers.client.model.geom.Mixin_ExtraTransform_ModelPart",
			// only tells Iris which entity is being drawn - for a shader pack, and with one on nothing is recorded here
			"net.irisshaders.iris.mixin.entity_render_context.MixinModelFeatureRenderer",
			// 3D Skin Layers: asked per part, see below
			"dev.tr7zw.skinlayers.mixin.ModelPartMixin",
			// Fabric API: only a lookup of a model's child parts
			"net.fabricmc.fabric.mixin.client.rendering.ModelMixin",
			// BetterBlockEntities (a Velo performance mod): a faster translucent sort and block entity crack overlays
			"betterblockentities.mixin.render.immediate.ModelFeatureRendererMixin"};

	// Mods that change how a single part is drawn - which walk() does itself, so those parts are asked about, and a model
	// with one goes vanilla's way: Essential's extra matrix per part (emotes) and 3D Skin Layers' mesh put in a part's
	// place. Everything else they do poses parts or adds layers and arrives here like any other submit, so neither mod
	// switches GPU entities off any more (2026-12-09). null = not installed, or its method is gone (then the mod stays on
	// the list above and everything is vanilla).
	private static final java.lang.invoke.MethodHandle ESSENTIAL_EXTRA = partHook("essential", "getExtra");
	private static final java.lang.invoke.MethodHandle SKIN_LAYERS_MESH = partHook("skinlayers3d", "getInjectedMesh");

	private static java.lang.invoke.MethodHandle partHook(String mod, String name) {
		if (Boolean.getBoolean("velo.noGpuEntities." + mod) || !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(mod)) {
			return null;
		}
		try {
			var method = net.minecraft.client.model.geom.ModelPart.class.getMethod(name);
			return java.lang.invoke.MethodHandles.publicLookup().unreflect(method)
					.asType(java.lang.invoke.MethodType.methodType(Object.class, net.minecraft.client.model.geom.ModelPart.class));
		} catch (Throwable t) {
			return null;
		}
	}

	private static boolean drawnByAMod(net.minecraft.client.model.geom.ModelPart part) {
		try {
			if (ESSENTIAL_EXTRA != null && (Object) ESSENTIAL_EXTRA.invokeExact(part) != null) {
				return true;
			}
			return SKIN_LAYERS_MESH != null && (Object) SKIN_LAYERS_MESH.invokeExact(part) != null;
		} catch (Throwable t) {
			return true;
		}
	}

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod) && !(mod.equals("essential") && ESSENTIAL_EXTRA != null || mod.equals("skinlayers3d") && SKIN_LAYERS_MESH != null)) {
					return "mod " + mod + " renders entities itself";
				}
			}
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			// measured a clear win (avg and lows) on Vulkan; on OpenGL the crowd result was mixed (2026-12-02) - opt-in there
			if (!info.backendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan") && !Boolean.getBoolean("velo.gpuEntitiesGl")) {
				return "OpenGL backend (opt-in: -Dvelo.gpuEntitiesGl=true)";
			}
			boolean discrete = info.type() == com.mojang.renderpearl.api.device.DeviceType.DISCRETE || AutoVulkan.goodVulkanGpu(info.name());
			if (!discrete || !AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + info.name() + ", " + info.type() + ")";
			}
			for (String cls : new String[] {"net/minecraft/client/model/geom/ModelPart", "net/minecraft/client/model/geom/ModelPart$Cube",
					"net/minecraft/client/model/Model", "net/minecraft/client/renderer/feature/ModelFeatureRenderer"}) {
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

	// Vanilla's model writer for this submit (ModelFeatureRenderer.prepareModel) is skipped when this returns true.
	@SuppressWarnings({"unchecked", "rawtypes"})
	public static boolean record(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> submit) {
		if (net.veloclient.velo.devbuild.rewind.StudioActors.posed(submit.state())) {
			return false; // Rewind Studio bends and moves the parts of this one
		}
		if (!active() || submit.sheetedDecalPose() != null || recording == null || prepDepth != 1 || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(0);
		}
		try {
			var type = submit.renderType();
			Kind kind = KINDS.get(type);
			if (kind == null) {
				kind = kind(type);
				KINDS.put(type, kind);
			}
			if (kind == NO_KIND || packShaders()) {
				return reject(kind == NO_KIND ? 1 : 2);
			}
			@SuppressWarnings({"unchecked", "rawtypes"})
			net.minecraft.client.model.Model model = submit.model();
			Boolean ok = MODEL_OK.get(model.getClass());
			if (ok == null) {
				ok = model.getClass().getMethod("renderToBuffer", com.mojang.blaze3d.vertex.PoseStack.class, com.mojang.blaze3d.vertex.VertexConsumer.class,
						int.class, int.class, int.class).getDeclaringClass() == net.minecraft.client.model.Model.class;
				MODEL_OK.put(model.getClass(), ok);
			}
			if (!ok) {
				return reject(3);
			}
			LOOKUP.ref = model.root();
			Mesh mesh = MESHES.get(LOOKUP);
			LOOKUP.ref = null;
			if (mesh == null) {
				mesh = build(model);
				MESHES.put(new IdentityKey(model.root()), mesh);
				built++;
			}
			if (mesh == UNSUPPORTED || texels + mesh.stride > MAX_TEXELS) {
				return reject(mesh == UNSUPPORTED ? 4 : 5);
			}
			if (data.length < (texels + mesh.stride) * 4) {
				data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, (texels + mesh.stride) * 4));
			}
			// pose it exactly like vanilla's prepareModel would before writing the vertices
			model.setupAnim(submit.state());
			int at = texels * 4;
			int light = submit.lightCoords();
			int overlay = submit.overlayCoords();
			int c = submit.tintedColor();
			float[] d = data;
			d[at] = light & 0xFFFF;
			d[at + 1] = light >>> 16;
			d[at + 2] = overlay & 0xFFFF;
			d[at + 3] = overlay >>> 16;
			d[at + 4] = (c >> 16 & 0xFF) / 255f;
			d[at + 5] = (c >> 8 & 0xFF) / 255f;
			d[at + 6] = (c & 0xFF) / 255f;
			d[at + 7] = (c >>> 24) / 255f;
			var mapping = submit.uvMapping();
			if (mapping instanceof net.minecraft.client.renderer.texture.TextureAtlasSprite sprite) {
				// TextureAtlasSprite.wrap: u -> u0 + (u1 - u0) * u
				d[at + 8] = sprite.getU1() - sprite.getU0();
				d[at + 9] = sprite.getV1() - sprite.getV0();
				d[at + 10] = sprite.getU0();
				d[at + 11] = sprite.getV0();
			} else if (mapping != null) {
				// any other mapping: only when it is the same affine transform (checked at a third point)
				float u0 = mapping.getU(0f), su = mapping.getU(1f) - u0, v0 = mapping.getV(0f), sv = mapping.getV(1f) - v0;
				if (Math.abs(mapping.getU(0.37f) - (u0 + su * 0.37f)) > 1e-5f || Math.abs(mapping.getV(0.37f) - (v0 + sv * 0.37f)) > 1e-5f) {
					return reject(7);
				}
				d[at + 8] = su;
				d[at + 9] = sv;
				d[at + 10] = u0;
				d[at + 11] = v0;
			} else {
				d[at + 8] = 1f;
				d[at + 9] = 1f;
				d[at + 10] = 0f;
				d[at + 11] = 0f;
			}
			net.veloclient.velo.client.util.PartPose.root(STACK, 0, submit.pose().pose());
			depth = 0;
			mirrored = false;
			walkLimit = mesh.partCount;
			int parts = walk(model.root(), at + HEADER * 4, 0, true);
			if (parts != mesh.partCount || mirrored) {
				return reject(6); // the part tree changed shape, or a mirrored part: vanilla draws it
			}
			if (count == iMesh.length) {
				int n = count * 2;
				iMesh = java.util.Arrays.copyOf(iMesh, n);
				iKind = java.util.Arrays.copyOf(iKind, n);
				iType = java.util.Arrays.copyOf(iType, n);
				iTexel = java.util.Arrays.copyOf(iTexel, n);
				iDist = java.util.Arrays.copyOf(iDist, n);
			}
			var p = submit.pose().pose();
			iMesh[count] = mesh;
			iKind[count] = kind;
			iType[count] = type;
			iTexel[count] = texels;
			iDist[count] = p.m30() * p.m30() + p.m31() * p.m31() + p.m32() * p.m32();
			count++;
			texels += mesh.stride;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// ModelPart.render's walk: a part is entered when visible and it has cubes or children; skipDraw hides only its own
	// cubes. Parts that aren't drawn get a zero matrix (their vertices collapse to one point). Writes three rows per part
	// at {@code base + index * 12}; returns the next part index - the same depth-first order build() numbered them in.
	private static int walk(net.minecraft.client.model.geom.ModelPart part, int base, int index, boolean parentEntered) {
		var access = (net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part;
		var cubes = access.velo$cubes();
		var children = access.velo$children();
		int my = index++;
		boolean enter = parentEntered && part.visible && (!cubes.isEmpty() || !children.isEmpty());
		if (enter && (ESSENTIAL_EXTRA != null || SKIN_LAYERS_MESH != null) && drawnByAMod(part)) {
			mirrored = true; // only vanilla's walk draws what the mod put on this part: the model goes vanilla's way
			enter = false;
		}
		int o = base + my * 12;
		if (my >= walkLimit) {
			mirrored = true; // more parts than the mesh holds: let vanilla draw it
		} else if (enter) {
			// ModelPart.translateAndRotate on the pose alone (the shader derives normals itself): translate, ZYX rotation,
			// scale - the same operations, without the normal matrix and quaternion PoseStack would also compute
			int to = ++depth * 12;
			net.veloclient.velo.client.util.PartPose.child(STACK, to - 12, to, part.x / 16f, part.y / 16f, part.z / 16f,
					part.xRot, part.yRot, part.zRot, part.xScale, part.yScale, part.zScale);
			// only a scale can turn faces inside out; the root answers for the pose the model got
			if ((depth == 1 || part.xScale != 1f || part.yScale != 1f || part.zScale != 1f)
					&& net.veloclient.velo.client.util.PartPose.mirrored(STACK, to)) {
				mirrored = true;
			}
			if (!part.skipDraw) {
				System.arraycopy(STACK, to, data, o, 12);
			} else {
				java.util.Arrays.fill(data, o, o + 12, 0f);
			}
		} else {
			java.util.Arrays.fill(data, o, o + 12, 0f);
		}
		for (var child : children.values()) {
			index = walk(child, base, index, enter);
		}
		if (enter && my < walkLimit) {
			depth--;
		}
		return index;
	}

	private static void numberParts(net.minecraft.client.model.geom.ModelPart part, java.util.List<net.minecraft.client.model.geom.ModelPart> out) {
		out.add(part);
		for (var child : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$children().values()) {
			numberParts(child, out);
		}
	}

	// Sodium writes a cube's face normals from a cache it keys by the pose's normal matrix, and that cache starts out keyed
	// to the identity matrix with nothing computed: the identity meshes below would get zero normals (lit like ambient
	// only) if the first cubes Sodium ever writes are ours. One cube written with another normal matrix first (into a
	// scratch buffer) makes the identity normals really computed. Without Sodium it's one wasted cube.
	private static void primeNormals(java.util.List<net.minecraft.client.model.geom.ModelPart> parts, com.mojang.blaze3d.vertex.PoseStack.Pose identity) {
		for (var part : parts) {
			var cubes = ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes();
			if (!cubes.isEmpty()) {
				var primer = new com.mojang.blaze3d.vertex.PoseStack();
				primer.last().normal().rotateX(1f);
				var scratch = new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096);
				try {
					var b = new com.mojang.blaze3d.vertex.BufferBuilder(scratch, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
					cubes.get(0).compile(primer.last(), b, 0, 0, -1);
					try (var done = b.build()) {
						// thrown away
					}
				} finally {
					scratch.close();
				}
				return;
			}
		}
	}

	private static Mesh build(net.minecraft.client.model.Model<?> model) {
		java.util.List<net.minecraft.client.model.geom.ModelPart> parts = new java.util.ArrayList<>();
		numberParts(model.root(), parts);
		if (parts.size() > MAX_PARTS || parts.isEmpty()) {
			return UNSUPPORTED;
		}
		int cubes = 0;
		for (var part : parts) {
			if (part.getClass() != net.minecraft.client.model.geom.ModelPart.class) {
				return UNSUPPORTED; // a mod's own part type may draw differently
			}
			cubes += ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes().size();
		}
		if (cubes == 0) {
			return UNSUPPORTED;
		}
		int stride = HEADER + parts.size() * 3;
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(cubes * 6 * 4 * STRIDE + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
					com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var identity = IDENTITY.last();
			primeNormals(parts, identity);
			for (int i = 0; i < parts.size(); i++) {
				for (var cube : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) parts.get(i)).velo$cubes()) {
					// the overlay slot carries (part, stride); light, overlay and tint come from the instance data
					cube.compile(identity, builder, 0, i | stride << 16, -1);
				}
			}
			try (var built = builder.build()) {
				if (built == null) {
					return UNSUPPORTED;
				}
				java.nio.ByteBuffer vb = built.vertexBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.quadCount = vertices / 4;
				mesh.partCount = parts.size();
				mesh.stride = stride;
				mesh.id = nextMeshId++;
				mesh.centres = new float[mesh.quadCount * 3];
				mesh.quadPart = new int[mesh.quadCount];
				int base = vb.position();
				for (int v = 0; v < vertices; v++) {
					if ((vb.getInt(base + v * STRIDE + 32) & 0xFFFFFF) == 0) {
						return UNSUPPORTED; // no normal written: vanilla draws it (lit like a part facing nowhere otherwise)
					}
				}
				for (int q = 0; q < mesh.quadCount; q++) {
					float cx = 0f, cy = 0f, cz = 0f;
					for (int v = 0; v < 4; v++) {
						int at = base + (q * 4 + v) * STRIDE;
						cx += vb.getFloat(at);
						cy += vb.getFloat(at + 4);
						cz += vb.getFloat(at + 8);
					}
					mesh.centres[q * 3] = cx / 4f;
					mesh.centres[q * 3 + 1] = cy / 4f;
					mesh.centres[q * 3 + 2] = cz / 4f;
					mesh.quadPart[q] = vb.getShort(base + q * 4 * STRIDE + 24) & 0xFFFF;
				}
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU entity mesh",
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, vb);
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ENTITY_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/entity");
	private static final net.minecraft.resources.Identifier GLINT_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/glint");
	private static com.mojang.renderpearl.api.pipeline.BindGroupLayout veloLayout;

	private static Kind kind(net.minecraft.client.renderer.rendertype.RenderType type) {
		var vanilla = type.pipeline();
		if (type.isOutline() || type.primitiveTopology() != com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS) {
			return noKind(type, "outline / topology");
		}
		var vsh = vanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX);
		boolean glint = GLINT_VSH.equals(vsh);
		if (!glint && !(ENTITY_VSH.equals(vsh) && type.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)) {
			return noKind(type, "shader " + vsh + " / format " + type.format());
		}
		// the binding array has a slot per possible vertex buffer: only binding 0 may be used
		var bindings = vanilla.getVertexFormatBindings();
		for (int i = 1; i < bindings.size(); i++) {
			if (bindings.get(i) != null) {
				return noKind(type, "extra vertex binding " + i);
			}
		}
		var twin = twinOf(vanilla);
		if (twin == null) {
			if (veloShadersLoaded()) {
				// Velo Shaders' entity shaders are loaded (the module is switching): the normal path until the next reload
				return noKind(type, "Velo Shaders' entity shaders");
			}
			throw new IllegalStateException("Velo GPU entity pipeline for " + vanilla.getLocation() + " doesn't compile");
		}
		Kind k = new Kind();
		// the OIT stage pipelines of this render type (prepare() only resolves state - no pass is open while recording)
		var oitSet = type.prepare().oitPipelineSet();
		if (oitSet != null) {
			var stages = net.minecraft.client.renderer.oit.OitStage.values();
			k.oit = new com.mojang.renderpearl.api.pipeline.RenderPipeline[stages.length];
			for (var stage : stages) {
				var stageTwin = twinOf(oitSet.getPipeline(stage));
				if (stageTwin == null) {
					throw new IllegalStateException("Velo GPU entity OIT pipeline for " + oitSet.getPipeline(stage).getLocation() + " doesn't compile");
				}
				k.oit[stage.ordinal()] = stageTwin;
			}
		}
		k.twin = twin;
		// blended types vanilla still draws in the solid phase stay with the opaque ones
		k.blended = type.hasBlending() && !type.forceSolidModelPhase();
		k.sorted = type.sortOnUpload();
		k.id = nextKindId++;
		return k;
	}

	// The twin of a vanilla pipeline, compiled (null when it doesn't compile). Only called outside render passes.
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twinOf(com.mojang.renderpearl.api.pipeline.RenderPipeline vanilla) {
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			var vsh = vanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX);
			twin = twin(vanilla, GLINT_VSH.equals(vsh));
			if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
				return null;
			}
			TWINS.put(vanilla, twin);
		}
		return twin;
	}

	// The built-in Velo Shaders pack is part of the loaded resources (its entity shaders replace the ones the twins compile against)
	private static boolean veloShadersLoaded() {
		try {
			return net.veloclient.velo.client.modules.rendering.VeloShaderCompat.postChainLoaded(
					net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders"));
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static Kind noKind(net.minecraft.client.renderer.rendertype.RenderType type, String why) {
		// an EQUAL-depth layer (armour trim decal) that stays on vanilla's path over a GPU-drawn base would speckle: never mix
		var depth = type.pipeline().getDepthStencilState();
		if (depth != null && depth.depthTest() == com.mojang.renderpearl.api.pipeline.CompareOp.EQUAL && gateReason != null && gateReason.isEmpty()) {
			gateReason = "EQUAL-depth layer " + type + " can't be drawn on the GPU (" + why + ")";
			net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
		}
		if (PROFILE) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} stays vanilla ({})", type, why);
		}
		return NO_KIND;
	}

	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v, boolean glint) {
		if (veloLayout == null) {
			veloLayout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
					.withUniform("VeloBatch", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloInstances", com.mojang.renderpearl.api.pipeline.UniformType.TEXEL_BUFFER, com.mojang.renderpearl.api.GpuFormat.RGBA32_FLOAT)
					.build();
		}
		var loc = v.getLocation();
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_entity/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/entity_gpu_rp"))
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
		if (glint) {
			b.withShaderDefine("VELO_GLINT");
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

	// ---------------------------------------------------------------- drawing

	private static final class Draw {
		Kind kind;
		net.minecraft.client.renderer.rendertype.RenderType type;
		Mesh mesh;
		int base;          // first texel
		int instances;
		int firstIndex;    // sorted draws: into the sorted index buffer; -1 = sequential quads
		int slot;          // VeloBatch slot
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	// Render types prepared this frame (-Dvelo.noPrepMemo=true: prepare once per draw like before).
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> PREP_MEMO = new java.util.IdentityHashMap<>();
	private static final boolean PREP_NO_MEMO = Boolean.getBoolean("velo.noPrepMemo");
	private static final java.util.ArrayList<Draw> OPAQUE = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Draw> BLENDED = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.renderpearl.api.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer batchBuffer;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sortedIndices;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer batchBytes;
	private static java.nio.ByteBuffer indexBytes;
	private static float[] ordered = new float[1 << 16];
	private static long[] keys = new long[256];
	private static int[] order = new int[1024];
	private static int[] spare = new int[1024];
	private static int[] bits = new int[1024];
	private static final int[] COUNT = new int[2048];
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static int align;

	// ---- frame ownership: the frame vanilla is preparing (FeatureFrameContext) records; uploads happen when it finished
	// preparing (no pass open yet), its model groups draw into the passes vanilla hands them, finishExecute ends it. A frame
	// prepared while another is still open (nested) stays entirely on vanilla's path.
	private static Object recording;
	private static Object owner;
	private static long ownerSince;
	private static int prepDepth;
	private static boolean opaqueDrawn;
	private static boolean blendedDrawn;
	private static int oitDrawn;

	public static void beginPrepare(Object context) {
		prepDepth++;
		if (owner != null && System.nanoTime() - ownerSince > 2_000_000_000L) {
			// a frame that was never finished (vanilla threw): drop it rather than stay off forever
			reset();
			owner = null;
		}
		if (prepDepth == 1 && owner == null && !failed) {
			reset();
			recording = context;
		}
	}

	public static void endPrepare(Object context) {
		prepDepth = Math.max(0, prepDepth - 1);
		if (context != recording) {
			return;
		}
		recording = null;
		if (count == 0) {
			return;
		}
		try {
			prepareFrame();
			owner = context;
			ownerSince = System.nanoTime();
			opaqueDrawn = false;
			blendedDrawn = false;
			oitDrawn = 0;
		} catch (Throwable t) {
			fail(t);
			reset();
		}
	}

	// After vanilla drew a model group into {@code pass}: the opaque instances once (solid phase), the blended ones once in
	// the classic translucent phase, or once per OIT stage with that stage's twins.
	public static void draw(Object context, net.minecraft.client.renderer.oit.OitStage stage, com.mojang.renderpearl.api.commands.RenderPass pass,
			java.util.List<?> submits, boolean translucentPhase) {
		if (context != owner || owner == null || failed) {
			return;
		}
		// only a group of the main passes: outline and water-mask groups run in passes of their own (other targets)
		if (!submits.isEmpty() && submits.get(0) instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> first
				&& (first.renderType().isOutline() || first.renderType() == net.minecraft.client.renderer.rendertype.RenderTypes.waterMask())) {
			return;
		}
		try {
			if (!opaqueDrawn) {
				opaqueDrawn = true;
				drawList(OPAQUE, pass, null);
			}
			if (stage != null) {
				int bit = 1 << stage.ordinal();
				if ((oitDrawn & bit) == 0) {
					oitDrawn |= bit;
					drawList(BLENDED, pass, stage);
				}
			} else if (translucentPhase && !blendedDrawn) {
				blendedDrawn = true;
				drawList(BLENDED, pass, null);
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	// End of the frame (PreparedFrame.close): the next one starts empty.
	public static void finish(Object context) {
		if (context != owner || owner == null) {
			return;
		}
		owner = null;
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} instances / {} draws per frame, {} meshes ({} new), failed {}",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), built, failed);
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				built = 0;
			}
		}
		reset();
	}

	private static void reset() {
		for (Draw d : OPAQUE) {
			recycle(d);
		}
		for (Draw d : BLENDED) {
			recycle(d);
		}
		OPAQUE.clear();
		BLENDED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		java.util.Arrays.fill(iKind, 0, count, null);
		java.util.Arrays.fill(iType, 0, count, null);
		count = 0;
		texels = 0;
		prepared = false;
	}

	private static void recycle(Draw d) {
		d.kind = null;
		d.type = null;
		d.mesh = null;
		d.prepared = null;
		if (SPARE.size() < 1024) {
			SPARE.add(d);
		}
	}

	private static Draw draw() {
		Draw d = SPARE.poll();
		return d != null ? d : new Draw();
	}

	// Batches (same mesh + render type, unsorted) become one instanced draw over consecutive instance data; sorted
	// (translucent) instances one draw each, far to near. Uploads the instance data, the batch slots and the sorted
	// indices, and prepares every render type - all before any pass opens.
	private static void prepareFrame() {
		prepared = true;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (align == 0) {
			align = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		}
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		if (ordered.length < texels * 4) {
			ordered = new float[Math.max(ordered.length * 2, texels * 4)];
		}
		int sortedCount = 0;
		int plain = 0;
		for (int i = 0; i < count; i++) {
			if (iKind[i].sorted) {
				sortedCount++;
			} else {
				// kind ids and mesh ids are small: (kind, mesh, record order) in one long
				keys[plain++] = (long) iKind[i].id << 42 | (long) iMesh[i].id << 21 | i;
			}
		}
		java.util.Arrays.sort(keys, 0, plain);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		long currentKey = -1;
		for (int k = 0; k < plain; k++) {
			int i = (int) (keys[k] & 0x1FFFFF);
			long key = keys[k] >>> 21;
			Mesh mesh = iMesh[i];
			if (current == null || key != currentKey || current.instances >= MAX_INSTANCES) {
				current = draw();
				current.kind = iKind[i];
				current.type = iType[i];
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				current.firstIndex = -1;
				(current.kind.blended ? BLENDED : OPAQUE).add(current);
				currentKey = key;
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
			cursor += mesh.stride;
			current.instances++;
		}
		if (sortedCount > 0) {
			int[] idx = new int[sortedCount];
			int n = 0;
			for (int i = 0; i < count; i++) {
				if (iKind[i].sorted) {
					idx[n++] = i;
				}
			}
			// far to near (insertion sort: a few dozen players)
			for (int a = 1; a < n; a++) {
				int v = idx[a];
				float dv = iDist[v];
				int b = a - 1;
				while (b >= 0 && iDist[idx[b]] < dv) {
					idx[b + 1] = idx[b];
					b--;
				}
				idx[b + 1] = v;
			}
			int totalQuads = 0;
			for (int a = 0; a < n; a++) {
				totalQuads += iMesh[idx[a]].quadCount;
			}
			long bytes = (long) totalQuads * 6 * 4;
			if (indexBytes == null || indexBytes.capacity() < bytes) {
				if (indexBytes != null) {
					org.lwjgl.system.MemoryUtil.memFree(indexBytes);
				}
				indexBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, bytes * 2));
			}
			indexBytes.clear();
			warmBegin();
			int written = 0;
			for (int a = 0; a < n; a++) {
				int i = idx[a];
				Mesh mesh = iMesh[i];
				Draw d = draw();
				d.kind = iKind[i];
				d.type = iType[i];
				d.mesh = mesh;
				d.base = cursor;
				d.instances = 1;
				d.firstIndex = written;
				(d.kind.blended ? BLENDED : OPAQUE).add(d);
				System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
				writeSortedQuads(mesh, iTexel[i] * 4 + HEADER * 4, iDist[i]);
				written += mesh.quadCount * 6;
				cursor += mesh.stride;
			}
			indexBytes.flip();
			if (sortedIndices == null || sortedIndices.size() < bytes) {
				if (sortedIndices != null) {
					sortedIndices.close();
				}
				sortedIndices = device.createBuffer(() -> "Velo GPU entity sorted quads", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_INDEX
						| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, bytes - 1)) << 1));
			}
			device.createCommandEncoder().writeToBuffer(sortedIndices.slice(0, indexBytes.remaining()), indexBytes);
		}
		// instance data (texel buffer, bound whole)
		long instBytes = (long) cursor * 16;
		if (instanceBuffer == null || instanceBuffer.size() < instBytes) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			long size = Math.min((long) MAX_TEXELS * 16, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, instBytes - 1)) << 1));
			instanceBuffer = device.createBuffer(() -> "Velo GPU entity instances", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
					| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, size);
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, instBytes));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		// one VeloBatch slot per draw: the draw's first texel
		int draws = OPAQUE.size() + BLENDED.size();
		long slotBytes = (long) draws * align;
		if (batchBuffer == null || batchBuffer.size() < slotBytes) {
			if (batchBuffer != null) {
				batchBuffer.close();
			}
			batchBuffer = device.createBuffer(() -> "Velo GPU entity batches", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM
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
		PREP_MEMO.clear();
		for (var list : java.util.List.of(OPAQUE, BLENDED)) {
			for (Draw d : list) {
				d.slot = slot;
				batchBytes.putInt(slot * align, d.base);
				slot++;
				// prepare() writes uniforms: all of it before a pass opens. One answer per render type and frame:
				// many draws share a type, and every prepare() resolves its textures again.
				var p = PREP_NO_MEMO ? null : PREP_MEMO.get(d.type);
				if (p == null) {
					p = d.type.prepare();
					PREP_MEMO.put(d.type, p);
				}
				d.prepared = p;
			}
		}
		batchBytes.position(0).limit((int) slotBytes);
		device.createCommandEncoder().writeToBuffer(batchBuffer.slice(0, slotBytes), batchBytes);
		if (maxQuads > 0) {
			var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
			sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
			sequentialType = seq.type();
		}
	}

	// Back-to-front quad order for one instance (each quad's centre through its part's rows, like vanilla sorts the
	// posed vertices), appended to indexBytes.
	// Warm start for the per-quad sort: last frame's quad order of the instance with the same mesh at the closest camera
	// distance. A player turns or walks only a little from one frame to the next, so the insertion sort then moves
	// almost nothing instead of ~n^2/4 quads. It is only the starting order - the sort still runs over this frame's
	// distances - so a wrong match costs time, never correctness. -Dvelo.noWarmSort=true turns it off.
	private static final boolean WARM_SORT = !Boolean.getBoolean("velo.noWarmSort");
	private static final boolean PROFILE_SORT = Boolean.getBoolean("velo.renderProfile");
	private static final boolean WARM_AB = net.veloclient.velo.client.util.PerfAB.listed("warmsort");
	private static Mesh[] warmMesh = new Mesh[64];
	private static Mesh[] warmMeshPrev = new Mesh[64];
	private static float[] warmDist = new float[64];
	private static float[] warmDistPrev = new float[64];
	private static int[] warmAt = new int[64];
	private static int[] warmAtPrev = new int[64];
	private static int[] warmOrders = new int[8192];
	private static int[] warmOrdersPrev = new int[8192];
	private static int warmN;
	private static int warmNPrev;
	private static int warmUsed;
	// Camera-local reuse (same idea as the held meshes' sort reuse): an instance whose part matrices are still within a
	// tolerance of the ones its order was last really sorted for keeps that order - no distances, no sort. The reference
	// snapshot is carried forward unchanged while reused, so drift can never add up. -Dvelo.noSortReuse=true turns it off.
	private static final boolean REUSE_SORT = !Boolean.getBoolean("velo.noSortReuse");
	private static final float REUSE_TRANS = 0.002f;
	private static final float REUSE_TRANS_RATIO = 0.03f;
	private static final float REUSE_ROT = 0.03f;
	private static float[] warmParts = new float[8192];
	private static float[] warmPartsPrev = new float[8192];
	private static int[] warmPAt = new int[64];
	private static int[] warmPAtPrev = new int[64];
	private static int warmPartsUsed;
	public static int statSortReused;
	public static int statSorted;
	public static int statNoBest, statBig, statRot, statTrans;

	// this frame's sorted instances become the next frame's starting orders
	// the sorted instances of every flush of a frame are kept together: a frame can flush several times (one per feature
	// phase), and the next frame's instance is then found whichever phase it was in
	private static int warmFrame = -2;

	private static void warmBegin() {
		int realFrame = net.veloclient.velo.client.util.PosePool.frame();
		if (realFrame >= 0 && realFrame == warmFrame) {
			return;
		}
		warmFrame = realFrame;
		Mesh[] mm = warmMeshPrev;
		warmMeshPrev = warmMesh;
		warmMesh = mm;
		java.util.Arrays.fill(warmMesh, 0, Math.min(warmNPrev, warmMesh.length), null);
		float[] dd = warmDistPrev;
		warmDistPrev = warmDist;
		warmDist = dd;
		int[] aa = warmAtPrev;
		warmAtPrev = warmAt;
		warmAt = aa;
		int[] oo = warmOrdersPrev;
		warmOrdersPrev = warmOrders;
		warmOrders = oo;
		float[] pp = warmPartsPrev;
		warmPartsPrev = warmParts;
		warmParts = pp;
		int[] pa = warmPAtPrev;
		warmPAtPrev = warmPAt;
		warmPAt = pa;
		warmPartsUsed = 0;
		warmNPrev = warmN;
		warmN = 0;
		warmUsed = 0;
	}

	private static void writeSortedQuads(Mesh m, int partsAt, float dist) {
		int q = m.quadCount;
		if (order.length < q) {
			order = new int[q * 2];
			spare = new int[q * 2];
			bits = new int[q * 2];
		}
		// the insertion sort (<= 256 quads) is the one that profits from a good start; the radix sort ignores it
		boolean warm = WARM_SORT && q <= 256 && !(WARM_AB && net.veloclient.velo.client.util.PerfAB.offPhase);
		int from = -1;
		int bestJ = -1;
		if (warm) {
			float best = Float.MAX_VALUE;
			for (int j = 0; j < warmNPrev; j++) {
				if (warmMeshPrev[j] == m) {
					float dd = Math.abs(warmDistPrev[j] - dist);
					if (dd < best) {
						best = dd;
						from = warmAtPrev[j];
						bestJ = j;
					}
				}
			}
		}
		float[] p = data;
		int pc = m.partCount;
		boolean reused = false;
		if (PROFILE_SORT) {
			if (q > 256) {
				statBig++;
			} else if (bestJ < 0) {
				statNoBest++;
			}
		}
		if (bestJ >= 0 && REUSE_SORT && pc > 0) {
			int sa = warmPAtPrev[bestJ];
			float tolT = Math.max(REUSE_TRANS, REUSE_TRANS_RATIO * (float) Math.sqrt(dist));
			float[] ref = warmPartsPrev;
			reused = true;
			scan:
			for (int part = 0; part < pc; part++) {
				int o = partsAt + part * 12;
				int r = sa + part * 12;
				for (int k = 0; k < 12; k++) {
					float lim = (k & 3) == 3 ? tolT : REUSE_ROT;
					float d = p[o + k] - ref[r + k];
					if (!(d <= lim && d >= -lim)) {
						if (PROFILE_SORT) {
							if ((k & 3) == 3) {
								statTrans++;
							} else {
								statRot++;
							}
						}
						reused = false;
						break scan;
					}
				}
			}
		}
		if (reused) {
			System.arraycopy(warmOrdersPrev, from, order, 0, q);
		}
		for (int i = 0; i < q && !reused; i++) {
			int o = partsAt + m.quadPart[i] * 12;
			float x = m.centres[i * 3], y = m.centres[i * 3 + 1], z = m.centres[i * 3 + 2];
			float wx = p[o] * x + p[o + 1] * y + p[o + 2] * z + p[o + 3];
			float wy = p[o + 4] * x + p[o + 5] * y + p[o + 6] * z + p[o + 7];
			float wz = p[o + 8] * x + p[o + 9] * y + p[o + 10] * z + p[o + 11];
			bits[i] = Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz);
			order[i] = i;
		}
		if (!reused) {
			if (from >= 0) {
				System.arraycopy(warmOrdersPrev, from, order, 0, q);
			}
			radixSort(q);
		}
		if (PROFILE_SORT) {
			if (reused) {
				statSortReused++;
			} else {
				statSorted++;
			}
			if (((statSortReused + statSorted) & 0x3FFF) == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo model sort reuse: {} reused, {} sorted (>256 quads {}, no previous {}, moved {} / turned {})", statSortReused, statSorted, statBig, statNoBest, statTrans, statRot);
			}
		}
		if (warm) {
			if (warmN == warmMesh.length) {
				int n = warmN * 2;
				warmMesh = java.util.Arrays.copyOf(warmMesh, n);
				warmDist = java.util.Arrays.copyOf(warmDist, n);
				warmAt = java.util.Arrays.copyOf(warmAt, n);
				warmPAt = java.util.Arrays.copyOf(warmPAt, n);
			}
			if (warmPartsUsed + 12 * pc > warmParts.length) {
				warmParts = java.util.Arrays.copyOf(warmParts, Math.max(warmParts.length * 2, warmPartsUsed + 12 * pc));
			}
			warmPAt[warmN] = warmPartsUsed;
			if (reused) {
				System.arraycopy(warmPartsPrev, warmPAtPrev[bestJ], warmParts, warmPartsUsed, 12 * pc);
			} else {
				System.arraycopy(p, partsAt, warmParts, warmPartsUsed, 12 * pc);
			}
			warmPartsUsed += 12 * pc;
			if (warmUsed + q > warmOrders.length) {
				warmOrders = java.util.Arrays.copyOf(warmOrders, Math.max(warmOrders.length * 2, warmUsed + q));
			}
			warmMesh[warmN] = m;
			warmDist[warmN] = dist;
			warmAt[warmN] = warmUsed;
			System.arraycopy(order, 0, warmOrders, warmUsed, q);
			warmUsed += q;
			warmN++;
		}
		for (int i = q - 1; i >= 0; i--) {
			int v = order[i] * 4;
			indexBytes.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
		}
	}

	private static void drawList(java.util.ArrayList<Draw> list, com.mojang.renderpearl.api.commands.RenderPass pass,
			net.minecraft.client.renderer.oit.OitStage stage) {
		com.mojang.renderpearl.api.pipeline.RenderPipeline pipe = null;
		com.mojang.renderpearl.api.buffers.GpuBuffer indices = null;
		for (Draw d : list) {
			var prepared = d.prepared;
			var want = stage == null ? d.kind.twin : d.kind.oit == null ? null : d.kind.oit[stage.ordinal()];
			if (want == null) {
				continue;
			}
			if (pipe != want) {
				pipe = want;
				pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipe));
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				pass.setUniform("VeloInstances", instanceBuffer);
				indices = null;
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
			var want2 = d.firstIndex < 0 ? sequential : sortedIndices;
			if (indices != want2) {
				pass.setIndexBuffer(want2, d.firstIndex < 0 ? sequentialType : com.mojang.renderpearl.api.pipeline.IndexType.INT);
				indices = want2;
			}
			pass.drawIndexed(d.mesh.quadCount * 6, d.instances, Math.max(0, d.firstIndex), 0, 0);
			statDraws++;
		}
	}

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
		if (from != order) {
			System.arraycopy(from, 0, order, 0, n);
		}
	}

	// A resource pack or shader pack with its own entity shaders keeps vanilla's path (the twins copy vanilla's
	// fragment shader but bring their own vertex shader - a pack's vertex shader would be skipped).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/core/glint.vsh", "shaders/core/glint.fsh",
					"shaders/include/light.glsl", "shaders/include/fog.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities: a pack replaces the entity shaders - entities stay on the normal path");
			}
		}
		return packShaders;
	}

	// Resource reload: shaders/packs may have changed, meshes are rebuilt on demand.
	public static void clear() {
		reset();
		owner = null;
		recording = null;
		prepDepth = 0;
		for (Mesh mesh : MESHES.values()) {
			if (mesh != null && mesh.vertices != null) {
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
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("entities", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU entities failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.4 {
		/*// 26.3 (renderpearl): the same as 26.2, drawn into the pass vanilla hands to each model group (nothing may be written to
	// a buffer while a pass is open, so all uploads happen when vanilla finished preparing the frame), with twins of the
	// order-independent transparency (OIT) stage pipelines when Improved Transparency is on.
	private static final int HEADER = 3;               // texels in front of the parts (light/overlay, tint, uv transform)
	private static final int MAX_PARTS = 128;
	// 16 MiB of RGBA32F: far below what every GPU that passes the gate supports, and big enough that a whole spawn (base,
	// trim and glint layers of the same armour) never splits between the GPU and vanilla (EQUAL depth would speckle)
	private static final int MAX_TEXELS = 1 << 20;
	private static final int STRIDE = 36;              // DefaultVertexFormat.ENTITY
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");

	private static volatile boolean failed;
	private static String gateReason;                  // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		com.mojang.renderpearl.api.buffers.GpuBuffer vertices;
		int quadCount;
		int partCount;
		int stride;
		int id;
		float[] centres;
		int[] quadPart;
	}

	// one per vanilla render type we can draw: the twin pipeline and how it's ordered
	private static final class Kind {
		com.mojang.renderpearl.api.pipeline.RenderPipeline twin;
		boolean blended;
		boolean sorted;
		int id;
		// twins of the OIT stage pipelines (DEPTH_BOUNDS, TRANSMITTANCE, ACCUMULATE), null without an OIT set
		com.mojang.renderpearl.api.pipeline.RenderPipeline[] oit;
	}

	private static final Mesh UNSUPPORTED = new Mesh();
	private static final Kind NO_KIND = new Kind();
	private static int nextMeshId = 1;
	private static int nextKindId = 1;

	// keyed by the model's root part: wrappers like Model.Simple are made new every frame around the same part tree.
	// Bounded - an evicted mesh's buffer is closed, so a part tree that does change every frame can never pile up.
	private static final java.util.LinkedHashMap<IdentityKey, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<IdentityKey, Mesh> eldest) {
			if (size() > 512) {
				Mesh m = eldest.getValue();
				if (m != null && m.vertices != null && !inFrame(m)) {
					m.vertices.close();
					return true;
				}
			}
			return false;
		}
	};

	private static final class IdentityKey {
		Object ref;

		IdentityKey(Object ref) {
			this.ref = ref;
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof IdentityKey k && k.ref == ref;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(ref);
		}
	}

	private static final IdentityKey LOOKUP = new IdentityKey(null);
	private static final java.util.Map<net.minecraft.client.renderer.rendertype.RenderType, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<Class<?>, Boolean> MODEL_OK = new java.util.IdentityHashMap<>();
	private static final com.mojang.blaze3d.vertex.PoseStack IDENTITY = new com.mojang.blaze3d.vertex.PoseStack();

	// ---------------------------------------------------------------- this frame's instances (parallel arrays)

	private static float[] data = new float[1 << 16];  // 4 floats per texel, instances back to back in record order
	private static int texels;
	private static int count;
	private static Mesh[] iMesh = new Mesh[256];
	private static Kind[] iKind = new Kind[256];
	private static net.minecraft.client.renderer.rendertype.RenderType[] iType = new net.minecraft.client.renderer.rendertype.RenderType[256];
	private static int[] iTexel = new int[256];
	private static float[] iDist = new float[256];
	private static boolean mirrored;
	private static int walkLimit;
	// the part walk's matrix stack (depth <= part count <= MAX_PARTS)
	private static final float[] STACK = new float[(MAX_PARTS + 2) * 12]; // PartPose rows per depth
	private static int depth;
	private static boolean prepared;

	// stats (renderProfile)
	private static long lastLog;
	private static int statInstances;
	private static int statDraws;
	private static int statFrames;
	private static int built;
	private static int statRecorded;
	private static final int[] REJECTS = new int[8];
	private static long lastRejectLog;

	// renderProfile: why submits went to vanilla's path (0 off/offscreen, 1 render type, 2 pack shaders, 3 model class,
	// 4 mesh unsupported, 5 texel budget, 6 part tree / mirrored)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: recorded {}, vanilla {} (reasons {})", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS));
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	// Bench: in-run A/B - on in even, off in odd wall-clock periods of this many ms (0 = off).
	private static final long AB_MS = Long.getLong("velo.gpuEntitiesAB", 0L);

	public static boolean active() {
		// Velo Shaders replace the entity shaders the GPU path compiles against (their inputs don't match): the normal path then
		if (KILL || failed || !PerformanceBoostModule.gpuEntities || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()
				|| net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	// Compiles the twins of the common entity pipelines at once (first activation, usually while the world loads) instead of
	// one ~25 ms hitch per new entity type mid-play; a twin that doesn't compile turns the feature off for the session.
	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			for (var vanilla : new com.mojang.renderpearl.api.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.ENTITY_SOLID,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT, net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT_CULL,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_TRANSLUCENT, net.minecraft.client.renderer.RenderPipelines.ARMOR_CUTOUT_NO_CULL,
					net.minecraft.client.renderer.RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL, net.minecraft.client.renderer.RenderPipelines.ARMOR_CUTOUT_NO_CULL_GLINT,
				net.minecraft.client.renderer.RenderPipelines.ENTITY_SOLID_GLINT}) {
				if (twinOf(vanilla) == null) {
					gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
					return;
				}
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
			net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] warm-up trace: " + java.util.Arrays.toString(java.util.Arrays.copyOf(t.getStackTrace(), 14)));
		}
	}

	// Mods that draw or pose entity models themselves (their own part trees, per-vertex animation, extra geometry hooked
	// into the vanilla walk) - with any of them every entity stays on vanilla's path.
	private static final String[] MODS = {"oculus", "entity_model_features", "entity_texture_features",
			"figura", "essential", "skinlayers3d", "player-animator", "playeranimator", "bendy-lib", "emotecraft", "optifabric", "physicsmod",
			"customplayermodels", "cpm", "fabric_animations", "mobends", "first-person-model", "firstperson", "realcamera", "vulkanmod"};
	// Mixins on the model classes that are known to keep vanilla's semantics (same cubes, same walk).
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.",
			// handled below: a part carrying its extra transform sends the model to vanilla's path
			"gg.essential.mixins.transformers.client.model.geom.Mixin_ExtraTransform_ModelPart",
			// only tells Iris which entity is being drawn - for a shader pack, and with one on nothing is recorded here
			"net.irisshaders.iris.mixin.entity_render_context.MixinModelFeatureRenderer",
			// 3D Skin Layers: asked per part, see below
			"dev.tr7zw.skinlayers.mixin.ModelPartMixin",
			// Fabric API: only a lookup of a model's child parts
			"net.fabricmc.fabric.mixin.client.rendering.ModelMixin",
			// BetterBlockEntities (a Velo performance mod): a faster translucent sort and block entity crack overlays
			"betterblockentities.mixin.render.immediate.ModelFeatureRendererMixin"};

	// Mods that change how a single part is drawn - which walk() does itself, so those parts are asked about, and a model
	// with one goes vanilla's way: Essential's extra matrix per part (emotes) and 3D Skin Layers' mesh put in a part's
	// place. Everything else they do poses parts or adds layers and arrives here like any other submit, so neither mod
	// switches GPU entities off any more (2026-12-09). null = not installed, or its method is gone (then the mod stays on
	// the list above and everything is vanilla).
	private static final java.lang.invoke.MethodHandle ESSENTIAL_EXTRA = partHook("essential", "getExtra");
	private static final java.lang.invoke.MethodHandle SKIN_LAYERS_MESH = partHook("skinlayers3d", "getInjectedMesh");

	private static java.lang.invoke.MethodHandle partHook(String mod, String name) {
		if (Boolean.getBoolean("velo.noGpuEntities." + mod) || !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(mod)) {
			return null;
		}
		try {
			var method = net.minecraft.client.model.geom.ModelPart.class.getMethod(name);
			return java.lang.invoke.MethodHandles.publicLookup().unreflect(method)
					.asType(java.lang.invoke.MethodType.methodType(Object.class, net.minecraft.client.model.geom.ModelPart.class));
		} catch (Throwable t) {
			return null;
		}
	}

	private static boolean drawnByAMod(net.minecraft.client.model.geom.ModelPart part) {
		try {
			if (ESSENTIAL_EXTRA != null && (Object) ESSENTIAL_EXTRA.invokeExact(part) != null) {
				return true;
			}
			return SKIN_LAYERS_MESH != null && (Object) SKIN_LAYERS_MESH.invokeExact(part) != null;
		} catch (Throwable t) {
			return true;
		}
	}

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod) && !(mod.equals("essential") && ESSENTIAL_EXTRA != null || mod.equals("skinlayers3d") && SKIN_LAYERS_MESH != null)) {
					return "mod " + mod + " renders entities itself";
				}
			}
			var info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
			// measured a clear win (avg and lows) on Vulkan; on OpenGL the crowd result was mixed (2026-12-02) - opt-in there
			if (!info.backendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan") && !Boolean.getBoolean("velo.gpuEntitiesGl")) {
				return "OpenGL backend (opt-in: -Dvelo.gpuEntitiesGl=true)";
			}
			boolean discrete = info.type() == com.mojang.renderpearl.api.device.DeviceType.DISCRETE || AutoVulkan.goodVulkanGpu(info.name());
			if (!discrete || !AutoVulkan.goodVulkanGpu(info.name())) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + info.name() + ", " + info.type() + ")";
			}
			for (String cls : new String[] {"net/minecraft/client/model/geom/ModelPart", "net/minecraft/client/model/geom/ModelPart$Cube",
					"net/minecraft/client/model/Model", "net/minecraft/client/renderer/feature/ModelFeatureRenderer"}) {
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

	// Vanilla's model writer for this submit (ModelFeatureRenderer.prepareModel) is skipped when this returns true.
	@SuppressWarnings({"unchecked", "rawtypes"})
	public static boolean record(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> submit) {
		if (net.veloclient.velo.devbuild.rewind.StudioActors.posed(submit.state())) {
			return false; // Rewind Studio bends and moves the parts of this one
		}
		if (!active() || submit.sheetedDecalPose() != null || recording == null || prepDepth != 1 || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(0);
		}
		try {
			var type = submit.renderType();
			Kind kind = KINDS.get(type);
			if (kind == null) {
				kind = kind(type);
				KINDS.put(type, kind);
			}
			if (kind == NO_KIND || packShaders()) {
				return reject(kind == NO_KIND ? 1 : 2);
			}
			@SuppressWarnings({"unchecked", "rawtypes"})
			net.minecraft.client.model.Model model = submit.model();
			Boolean ok = MODEL_OK.get(model.getClass());
			if (ok == null) {
				ok = model.getClass().getMethod("renderToBuffer", com.mojang.blaze3d.vertex.PoseStack.class, com.mojang.blaze3d.vertex.VertexConsumer.class,
						int.class, int.class, int.class).getDeclaringClass() == net.minecraft.client.model.Model.class;
				MODEL_OK.put(model.getClass(), ok);
			}
			if (!ok) {
				return reject(3);
			}
			LOOKUP.ref = model.root();
			Mesh mesh = MESHES.get(LOOKUP);
			LOOKUP.ref = null;
			if (mesh == null) {
				mesh = build(model);
				MESHES.put(new IdentityKey(model.root()), mesh);
				built++;
			}
			if (mesh == UNSUPPORTED || texels + mesh.stride > MAX_TEXELS) {
				return reject(mesh == UNSUPPORTED ? 4 : 5);
			}
			if (data.length < (texels + mesh.stride) * 4) {
				data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, (texels + mesh.stride) * 4));
			}
			// pose it exactly like vanilla's prepareModel would before writing the vertices
			model.setupAnim(submit.state());
			int at = texels * 4;
			int light = submit.lightCoords();
			int overlay = submit.overlayCoords();
			int c = submit.tintedColor();
			float[] d = data;
			d[at] = light & 0xFFFF;
			d[at + 1] = light >>> 16;
			d[at + 2] = overlay & 0xFFFF;
			d[at + 3] = overlay >>> 16;
			d[at + 4] = (c >> 16 & 0xFF) / 255f;
			d[at + 5] = (c >> 8 & 0xFF) / 255f;
			d[at + 6] = (c & 0xFF) / 255f;
			d[at + 7] = (c >>> 24) / 255f;
			var mapping = submit.uvMapping();
			if (mapping instanceof net.minecraft.client.renderer.texture.TextureAtlasSprite sprite) {
				// TextureAtlasSprite.wrap: u -> u0 + (u1 - u0) * u
				d[at + 8] = sprite.getU1() - sprite.getU0();
				d[at + 9] = sprite.getV1() - sprite.getV0();
				d[at + 10] = sprite.getU0();
				d[at + 11] = sprite.getV0();
			} else if (mapping != null) {
				// any other mapping: only when it is the same affine transform (checked at a third point)
				float u0 = mapping.getU(0f), su = mapping.getU(1f) - u0, v0 = mapping.getV(0f), sv = mapping.getV(1f) - v0;
				if (Math.abs(mapping.getU(0.37f) - (u0 + su * 0.37f)) > 1e-5f || Math.abs(mapping.getV(0.37f) - (v0 + sv * 0.37f)) > 1e-5f) {
					return reject(7);
				}
				d[at + 8] = su;
				d[at + 9] = sv;
				d[at + 10] = u0;
				d[at + 11] = v0;
			} else {
				d[at + 8] = 1f;
				d[at + 9] = 1f;
				d[at + 10] = 0f;
				d[at + 11] = 0f;
			}
			net.veloclient.velo.client.util.PartPose.root(STACK, 0, submit.pose().pose());
			depth = 0;
			mirrored = false;
			walkLimit = mesh.partCount;
			int parts = walk(model.root(), at + HEADER * 4, 0, true);
			if (parts != mesh.partCount || mirrored) {
				return reject(6); // the part tree changed shape, or a mirrored part: vanilla draws it
			}
			if (count == iMesh.length) {
				int n = count * 2;
				iMesh = java.util.Arrays.copyOf(iMesh, n);
				iKind = java.util.Arrays.copyOf(iKind, n);
				iType = java.util.Arrays.copyOf(iType, n);
				iTexel = java.util.Arrays.copyOf(iTexel, n);
				iDist = java.util.Arrays.copyOf(iDist, n);
			}
			var p = submit.pose().pose();
			iMesh[count] = mesh;
			iKind[count] = kind;
			iType[count] = type;
			iTexel[count] = texels;
			iDist[count] = p.m30() * p.m30() + p.m31() * p.m31() + p.m32() * p.m32();
			count++;
			texels += mesh.stride;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// ModelPart.render's walk: a part is entered when visible and it has cubes or children; skipDraw hides only its own
	// cubes. Parts that aren't drawn get a zero matrix (their vertices collapse to one point). Writes three rows per part
	// at {@code base + index * 12}; returns the next part index - the same depth-first order build() numbered them in.
	private static int walk(net.minecraft.client.model.geom.ModelPart part, int base, int index, boolean parentEntered) {
		var access = (net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part;
		var cubes = access.velo$cubes();
		var children = access.velo$children();
		int my = index++;
		boolean enter = parentEntered && part.visible && (!cubes.isEmpty() || !children.isEmpty());
		if (enter && (ESSENTIAL_EXTRA != null || SKIN_LAYERS_MESH != null) && drawnByAMod(part)) {
			mirrored = true; // only vanilla's walk draws what the mod put on this part: the model goes vanilla's way
			enter = false;
		}
		int o = base + my * 12;
		if (my >= walkLimit) {
			mirrored = true; // more parts than the mesh holds: let vanilla draw it
		} else if (enter) {
			// ModelPart.translateAndRotate on the pose alone (the shader derives normals itself): translate, ZYX rotation,
			// scale - the same operations, without the normal matrix and quaternion PoseStack would also compute
			int to = ++depth * 12;
			net.veloclient.velo.client.util.PartPose.child(STACK, to - 12, to, part.x / 16f, part.y / 16f, part.z / 16f,
					part.xRot, part.yRot, part.zRot, part.xScale, part.yScale, part.zScale);
			// only a scale can turn faces inside out; the root answers for the pose the model got
			if ((depth == 1 || part.xScale != 1f || part.yScale != 1f || part.zScale != 1f)
					&& net.veloclient.velo.client.util.PartPose.mirrored(STACK, to)) {
				mirrored = true;
			}
			if (!part.skipDraw) {
				System.arraycopy(STACK, to, data, o, 12);
			} else {
				java.util.Arrays.fill(data, o, o + 12, 0f);
			}
		} else {
			java.util.Arrays.fill(data, o, o + 12, 0f);
		}
		for (var child : children.values()) {
			index = walk(child, base, index, enter);
		}
		if (enter && my < walkLimit) {
			depth--;
		}
		return index;
	}

	private static void numberParts(net.minecraft.client.model.geom.ModelPart part, java.util.List<net.minecraft.client.model.geom.ModelPart> out) {
		out.add(part);
		for (var child : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$children().values()) {
			numberParts(child, out);
		}
	}

	// Sodium writes a cube's face normals from a cache it keys by the pose's normal matrix, and that cache starts out keyed
	// to the identity matrix with nothing computed: the identity meshes below would get zero normals (lit like ambient
	// only) if the first cubes Sodium ever writes are ours. One cube written with another normal matrix first (into a
	// scratch buffer) makes the identity normals really computed. Without Sodium it's one wasted cube.
	private static void primeNormals(java.util.List<net.minecraft.client.model.geom.ModelPart> parts, com.mojang.blaze3d.vertex.PoseStack.Pose identity) {
		for (var part : parts) {
			var cubes = ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes();
			if (!cubes.isEmpty()) {
				var primer = new com.mojang.blaze3d.vertex.PoseStack();
				primer.last().normal().rotateX(1f);
				var scratch = new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096);
				try {
					var b = new com.mojang.blaze3d.vertex.BufferBuilder(scratch, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
					cubes.get(0).compile(primer.last(), b, 0, 0, -1);
					try (var done = b.build()) {
						// thrown away
					}
				} finally {
					scratch.close();
				}
				return;
			}
		}
	}

	private static Mesh build(net.minecraft.client.model.Model<?> model) {
		java.util.List<net.minecraft.client.model.geom.ModelPart> parts = new java.util.ArrayList<>();
		numberParts(model.root(), parts);
		if (parts.size() > MAX_PARTS || parts.isEmpty()) {
			return UNSUPPORTED;
		}
		int cubes = 0;
		for (var part : parts) {
			if (part.getClass() != net.minecraft.client.model.geom.ModelPart.class) {
				return UNSUPPORTED; // a mod's own part type may draw differently
			}
			cubes += ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes().size();
		}
		if (cubes == 0) {
			return UNSUPPORTED;
		}
		int stride = HEADER + parts.size() * 3;
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(cubes * 6 * 4 * STRIDE + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
					com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var identity = IDENTITY.last();
			primeNormals(parts, identity);
			for (int i = 0; i < parts.size(); i++) {
				for (var cube : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) parts.get(i)).velo$cubes()) {
					// the overlay slot carries (part, stride); light, overlay and tint come from the instance data
					cube.compile(identity, builder, 0, i | stride << 16, -1);
				}
			}
			try (var built = builder.build()) {
				if (built == null) {
					return UNSUPPORTED;
				}
				java.nio.ByteBuffer vb = built.vertexBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.quadCount = vertices / 4;
				mesh.partCount = parts.size();
				mesh.stride = stride;
				mesh.id = nextMeshId++;
				mesh.centres = new float[mesh.quadCount * 3];
				mesh.quadPart = new int[mesh.quadCount];
				int base = vb.position();
				for (int v = 0; v < vertices; v++) {
					if ((vb.getInt(base + v * STRIDE + 32) & 0xFFFFFF) == 0) {
						return UNSUPPORTED; // no normal written: vanilla draws it (lit like a part facing nowhere otherwise)
					}
				}
				for (int q = 0; q < mesh.quadCount; q++) {
					float cx = 0f, cy = 0f, cz = 0f;
					for (int v = 0; v < 4; v++) {
						int at = base + (q * 4 + v) * STRIDE;
						cx += vb.getFloat(at);
						cy += vb.getFloat(at + 4);
						cz += vb.getFloat(at + 8);
					}
					mesh.centres[q * 3] = cx / 4f;
					mesh.centres[q * 3 + 1] = cy / 4f;
					mesh.centres[q * 3 + 2] = cz / 4f;
					mesh.quadPart[q] = vb.getShort(base + q * 4 * STRIDE + 24) & 0xFFFF;
				}
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU entity mesh",
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, vb);
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ENTITY_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/entity");
	private static final net.minecraft.resources.Identifier GLINT_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/glint");
	private static com.mojang.renderpearl.api.pipeline.BindGroupLayout veloLayout;

	private static Kind kind(net.minecraft.client.renderer.rendertype.RenderType type) {
		var vanilla = type.pipeline();
		if (type.isOutline() || type.primitiveTopology() != com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS) {
			return noKind(type, "outline / topology");
		}
		var vsh = vanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX);
		boolean glint = GLINT_VSH.equals(vsh);
		if (!glint && !(ENTITY_VSH.equals(vsh) && type.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)) {
			return noKind(type, "shader " + vsh + " / format " + type.format());
		}
		// the binding array has a slot per possible vertex buffer: only binding 0 may be used
		var bindings = vanilla.getVertexFormatBindings();
		for (int i = 1; i < bindings.size(); i++) {
			if (bindings.get(i) != null) {
				return noKind(type, "extra vertex binding " + i);
			}
		}
		var twin = twinOf(vanilla);
		if (twin == null) {
			if (veloShadersLoaded()) {
				// Velo Shaders' entity shaders are loaded (the module is switching): the normal path until the next reload
				return noKind(type, "Velo Shaders' entity shaders");
			}
			throw new IllegalStateException("Velo GPU entity pipeline for " + vanilla.getLocation() + " doesn't compile");
		}
		Kind k = new Kind();
		// the OIT stage pipelines of this render type (prepare() only resolves state - no pass is open while recording)
		// 26.4: one pipeline per OIT stage, compiled for that stage's subpass (null where the type has none)
		var provider = type.prepare().pipelineProvider();
		var stages = net.minecraft.client.renderer.oit.OitStage.values();
		var oit = new com.mojang.renderpearl.api.pipeline.RenderPipeline[stages.length];
		boolean anyOit = false;
		for (var stage : stages) {
			com.mojang.renderpearl.api.pipeline.RenderPipeline stageVanilla;
			try {
				stageVanilla = provider.apply(stage);
			} catch (RuntimeException e) {
				stageVanilla = null;
			}
			if (stageVanilla == null) {
				continue;
			}
			var stageTwin = TWINS.get(stageVanilla);
			if (stageTwin == null) {
				stageTwin = twin(stageVanilla, GLINT_VSH.equals(stageVanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX)));
				if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(stageTwin, stage.subpass()) == null) {
					throw new IllegalStateException("Velo GPU entity OIT pipeline for " + stageVanilla.getLocation() + " doesn't compile");
				}
				TWINS.put(stageVanilla, stageTwin);
			}
			oit[stage.ordinal()] = stageTwin;
			anyOit = true;
		}
		if (anyOit) {
			k.oit = oit;
		}
		k.twin = twin;
		// blended types vanilla still draws in the solid phase stay with the opaque ones
		k.blended = type.hasBlending() && !type.forceSolidModelPhase();
		k.sorted = type.sortOnUpload();
		k.id = nextKindId++;
		return k;
	}

	// The twin of a vanilla pipeline, compiled (null when it doesn't compile). Only called outside render passes.
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twinOf(com.mojang.renderpearl.api.pipeline.RenderPipeline vanilla) {
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			var vsh = vanilla.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX);
			twin = twin(vanilla, GLINT_VSH.equals(vsh));
			if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(twin) == null) {
				return null;
			}
			TWINS.put(vanilla, twin);
		}
		return twin;
	}

	// The built-in Velo Shaders pack is part of the loaded resources (its entity shaders replace the ones the twins compile against)
	private static boolean veloShadersLoaded() {
		try {
			return net.veloclient.velo.client.modules.rendering.VeloShaderCompat.postChainLoaded(
					net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders"));
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static Kind noKind(net.minecraft.client.renderer.rendertype.RenderType type, String why) {
		// an EQUAL-depth layer (armour trim decal) that stays on vanilla's path over a GPU-drawn base would speckle: never mix
		var depth = type.pipeline().getDepthStencilState();
		if (depth != null && depth.depthTest() == com.mojang.renderpearl.api.pipeline.CompareOp.EQUAL && gateReason != null && gateReason.isEmpty()) {
			gateReason = "EQUAL-depth layer " + type + " can't be drawn on the GPU (" + why + ")";
			net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
		}
		if (PROFILE) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} stays vanilla ({})", type, why);
		}
		return NO_KIND;
	}

	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v, boolean glint) {
		if (veloLayout == null) {
			veloLayout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
					.withUniform("VeloBatch", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
					.withUniform("VeloInstances", com.mojang.renderpearl.api.pipeline.UniformType.TEXEL_BUFFER, com.mojang.renderpearl.api.GpuFormat.RGBA32_FLOAT)
					.build();
		}
		var loc = v.getLocation();
		var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_entity/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/entity_gpu_rp"))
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
		if (glint) {
			b.withShaderDefine("VELO_GLINT");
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

	// ---------------------------------------------------------------- drawing

	private static final class Draw {
		Kind kind;
		net.minecraft.client.renderer.rendertype.RenderType type;
		Mesh mesh;
		int base;          // first texel
		int instances;
		int firstIndex;    // sorted draws: into the sorted index buffer; -1 = sequential quads
		int slot;          // VeloBatch slot
		net.minecraft.client.renderer.rendertype.PreparedRenderType prepared;
	}

	private static final java.util.ArrayList<Draw> OPAQUE = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Draw> BLENDED = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static com.mojang.renderpearl.api.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer batchBuffer;
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sortedIndices;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer batchBytes;
	private static java.nio.ByteBuffer indexBytes;
	private static float[] ordered = new float[1 << 16];
	private static long[] keys = new long[256];
	private static int[] order = new int[1024];
	private static int[] spare = new int[1024];
	private static int[] bits = new int[1024];
	private static final int[] COUNT = new int[2048];
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static int align;

	// ---- frame ownership: the frame vanilla is preparing (FeatureFrameContext) records; uploads happen when it finished
	// preparing (no pass open yet), its model groups draw into the passes vanilla hands them, finishExecute ends it. A frame
	// prepared while another is still open (nested) stays entirely on vanilla's path.
	private static Object recording;
	private static Object owner;
	private static long ownerSince;
	private static int prepDepth;
	private static boolean opaqueDrawn;
	private static boolean blendedDrawn;
	private static int oitDrawn;

	public static void beginPrepare(Object context) {
		prepDepth++;
		if (owner != null && System.nanoTime() - ownerSince > 2_000_000_000L) {
			// a frame that was never finished (vanilla threw): drop it rather than stay off forever
			reset();
			owner = null;
		}
		if (prepDepth == 1 && owner == null && !failed) {
			reset();
			recording = context;
		}
	}

	public static void endPrepare(Object context) {
		prepDepth = Math.max(0, prepDepth - 1);
		if (context != recording) {
			return;
		}
		recording = null;
		if (count == 0) {
			return;
		}
		try {
			prepareFrame();
			owner = context;
			ownerSince = System.nanoTime();
			opaqueDrawn = false;
			blendedDrawn = false;
			oitDrawn = 0;
		} catch (Throwable t) {
			fail(t);
			reset();
		}
	}

	// After vanilla drew a model group into {@code pass}: the opaque instances once (solid phase), the blended ones once in
	// the classic translucent phase, or once per OIT stage with that stage's twins.
	public static void draw(Object context, net.minecraft.client.renderer.oit.OitStage stage, com.mojang.renderpearl.api.commands.RenderPass pass,
			java.util.List<?> submits, boolean translucentPhase) {
		if (context != owner || owner == null || failed) {
			return;
		}
		// only a group of the main passes: outline and water-mask groups run in passes of their own (other targets)
		if (!submits.isEmpty() && submits.get(0) instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> first
				&& (first.renderType().isOutline() || first.renderType() == net.minecraft.client.renderer.rendertype.RenderTypes.waterMask())) {
			return;
		}
		try {
			if (!opaqueDrawn) {
				opaqueDrawn = true;
				drawList(OPAQUE, pass, null);
			}
			if (stage != null) {
				int bit = 1 << stage.ordinal();
				if ((oitDrawn & bit) == 0) {
					oitDrawn |= bit;
					drawList(BLENDED, pass, stage);
				}
			} else if (translucentPhase && !blendedDrawn) {
				blendedDrawn = true;
				drawList(BLENDED, pass, null);
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	// End of the frame (PreparedFrame.close): the next one starts empty.
	public static void finish(Object context) {
		if (context != owner || owner == null) {
			return;
		}
		owner = null;
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} instances / {} draws per frame, {} meshes ({} new), failed {}",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), built, failed);
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				built = 0;
			}
		}
		reset();
	}

	private static void reset() {
		for (Draw d : OPAQUE) {
			recycle(d);
		}
		for (Draw d : BLENDED) {
			recycle(d);
		}
		OPAQUE.clear();
		BLENDED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		java.util.Arrays.fill(iKind, 0, count, null);
		java.util.Arrays.fill(iType, 0, count, null);
		count = 0;
		texels = 0;
		prepared = false;
	}

	private static void recycle(Draw d) {
		d.kind = null;
		d.type = null;
		d.mesh = null;
		d.prepared = null;
		if (SPARE.size() < 1024) {
			SPARE.add(d);
		}
	}

	private static Draw draw() {
		Draw d = SPARE.poll();
		return d != null ? d : new Draw();
	}

	// Batches (same mesh + render type, unsorted) become one instanced draw over consecutive instance data; sorted
	// (translucent) instances one draw each, far to near. Uploads the instance data, the batch slots and the sorted
	// indices, and prepares every render type - all before any pass opens.
	private static void prepareFrame() {
		prepared = true;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (align == 0) {
			align = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());
		}
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		if (ordered.length < texels * 4) {
			ordered = new float[Math.max(ordered.length * 2, texels * 4)];
		}
		int sortedCount = 0;
		int plain = 0;
		for (int i = 0; i < count; i++) {
			if (iKind[i].sorted) {
				sortedCount++;
			} else {
				// kind ids and mesh ids are small: (kind, mesh, record order) in one long
				keys[plain++] = (long) iKind[i].id << 42 | (long) iMesh[i].id << 21 | i;
			}
		}
		java.util.Arrays.sort(keys, 0, plain);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		long currentKey = -1;
		for (int k = 0; k < plain; k++) {
			int i = (int) (keys[k] & 0x1FFFFF);
			long key = keys[k] >>> 21;
			Mesh mesh = iMesh[i];
			if (current == null || key != currentKey || current.instances >= MAX_INSTANCES) {
				current = draw();
				current.kind = iKind[i];
				current.type = iType[i];
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				current.firstIndex = -1;
				(current.kind.blended ? BLENDED : OPAQUE).add(current);
				currentKey = key;
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
			cursor += mesh.stride;
			current.instances++;
		}
		if (sortedCount > 0) {
			int[] idx = new int[sortedCount];
			int n = 0;
			for (int i = 0; i < count; i++) {
				if (iKind[i].sorted) {
					idx[n++] = i;
				}
			}
			// far to near (insertion sort: a few dozen players)
			for (int a = 1; a < n; a++) {
				int v = idx[a];
				float dv = iDist[v];
				int b = a - 1;
				while (b >= 0 && iDist[idx[b]] < dv) {
					idx[b + 1] = idx[b];
					b--;
				}
				idx[b + 1] = v;
			}
			int totalQuads = 0;
			for (int a = 0; a < n; a++) {
				totalQuads += iMesh[idx[a]].quadCount;
			}
			long bytes = (long) totalQuads * 6 * 4;
			if (indexBytes == null || indexBytes.capacity() < bytes) {
				if (indexBytes != null) {
					org.lwjgl.system.MemoryUtil.memFree(indexBytes);
				}
				indexBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, bytes * 2));
			}
			indexBytes.clear();
			warmBegin();
			int written = 0;
			for (int a = 0; a < n; a++) {
				int i = idx[a];
				Mesh mesh = iMesh[i];
				Draw d = draw();
				d.kind = iKind[i];
				d.type = iType[i];
				d.mesh = mesh;
				d.base = cursor;
				d.instances = 1;
				d.firstIndex = written;
				(d.kind.blended ? BLENDED : OPAQUE).add(d);
				System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
				writeSortedQuads(mesh, iTexel[i] * 4 + HEADER * 4, iDist[i]);
				written += mesh.quadCount * 6;
				cursor += mesh.stride;
			}
			indexBytes.flip();
			if (sortedIndices == null || sortedIndices.size() < bytes) {
				if (sortedIndices != null) {
					sortedIndices.close();
				}
				sortedIndices = device.createBuffer(() -> "Velo GPU entity sorted quads", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_INDEX
						| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, bytes - 1)) << 1));
			}
			device.createCommandEncoder().writeToBuffer(sortedIndices.slice(0, indexBytes.remaining()), indexBytes);
		}
		// instance data (texel buffer, bound whole)
		long instBytes = (long) cursor * 16;
		if (instanceBuffer == null || instanceBuffer.size() < instBytes) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			long size = Math.min((long) MAX_TEXELS * 16, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, instBytes - 1)) << 1));
			instanceBuffer = device.createBuffer(() -> "Velo GPU entity instances", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
					| com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, size);
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, instBytes));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		// one VeloBatch slot per draw: the draw's first texel
		int draws = OPAQUE.size() + BLENDED.size();
		long slotBytes = (long) draws * align;
		if (batchBuffer == null || batchBuffer.size() < slotBytes) {
			if (batchBuffer != null) {
				batchBuffer.close();
			}
			batchBuffer = device.createBuffer(() -> "Velo GPU entity batches", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM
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
		for (var list : java.util.List.of(OPAQUE, BLENDED)) {
			for (Draw d : list) {
				d.slot = slot;
				batchBytes.putInt(slot * align, d.base);
				slot++;
				// prepare() writes uniforms: all of it before a pass opens
				d.prepared = d.type.prepare();
			}
		}
		batchBytes.position(0).limit((int) slotBytes);
		device.createCommandEncoder().writeToBuffer(batchBuffer.slice(0, slotBytes), batchBytes);
		if (maxQuads > 0) {
			var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
			sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
			sequentialType = seq.type();
		}
	}

	// Back-to-front quad order for one instance (each quad's centre through its part's rows, like vanilla sorts the
	// posed vertices), appended to indexBytes.
	// Warm start for the per-quad sort: last frame's quad order of the instance with the same mesh at the closest camera
	// distance. A player turns or walks only a little from one frame to the next, so the insertion sort then moves
	// almost nothing instead of ~n^2/4 quads. It is only the starting order - the sort still runs over this frame's
	// distances - so a wrong match costs time, never correctness. -Dvelo.noWarmSort=true turns it off.
	private static final boolean WARM_SORT = !Boolean.getBoolean("velo.noWarmSort");
	private static final boolean WARM_AB = net.veloclient.velo.client.util.PerfAB.listed("warmsort");
	private static Mesh[] warmMesh = new Mesh[64];
	private static Mesh[] warmMeshPrev = new Mesh[64];
	private static float[] warmDist = new float[64];
	private static float[] warmDistPrev = new float[64];
	private static int[] warmAt = new int[64];
	private static int[] warmAtPrev = new int[64];
	private static int[] warmOrders = new int[8192];
	private static int[] warmOrdersPrev = new int[8192];
	private static int warmN;
	private static int warmNPrev;
	private static int warmUsed;

	// this frame's sorted instances become the next frame's starting orders
	private static void warmBegin() {
		Mesh[] mm = warmMeshPrev;
		warmMeshPrev = warmMesh;
		warmMesh = mm;
		java.util.Arrays.fill(warmMesh, 0, Math.min(warmNPrev, warmMesh.length), null);
		float[] dd = warmDistPrev;
		warmDistPrev = warmDist;
		warmDist = dd;
		int[] aa = warmAtPrev;
		warmAtPrev = warmAt;
		warmAt = aa;
		int[] oo = warmOrdersPrev;
		warmOrdersPrev = warmOrders;
		warmOrders = oo;
		warmNPrev = warmN;
		warmN = 0;
		warmUsed = 0;
	}

	private static void writeSortedQuads(Mesh m, int partsAt, float dist) {
		int q = m.quadCount;
		if (order.length < q) {
			order = new int[q * 2];
			spare = new int[q * 2];
			bits = new int[q * 2];
		}
		// the insertion sort (<= 256 quads) is the one that profits from a good start; the radix sort ignores it
		boolean warm = WARM_SORT && q <= 256 && !(WARM_AB && net.veloclient.velo.client.util.PerfAB.offPhase);
		int from = -1;
		if (warm) {
			float best = Float.MAX_VALUE;
			for (int j = 0; j < warmNPrev; j++) {
				if (warmMeshPrev[j] == m) {
					float dd = Math.abs(warmDistPrev[j] - dist);
					if (dd < best) {
						best = dd;
						from = warmAtPrev[j];
					}
				}
			}
		}
		float[] p = data;
		for (int i = 0; i < q; i++) {
			int o = partsAt + m.quadPart[i] * 12;
			float x = m.centres[i * 3], y = m.centres[i * 3 + 1], z = m.centres[i * 3 + 2];
			float wx = p[o] * x + p[o + 1] * y + p[o + 2] * z + p[o + 3];
			float wy = p[o + 4] * x + p[o + 5] * y + p[o + 6] * z + p[o + 7];
			float wz = p[o + 8] * x + p[o + 9] * y + p[o + 10] * z + p[o + 11];
			bits[i] = Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz);
			order[i] = i;
		}
		if (from >= 0) {
			System.arraycopy(warmOrdersPrev, from, order, 0, q);
		}
		radixSort(q);
		if (warm) {
			if (warmN == warmMesh.length) {
				int n = warmN * 2;
				warmMesh = java.util.Arrays.copyOf(warmMesh, n);
				warmDist = java.util.Arrays.copyOf(warmDist, n);
				warmAt = java.util.Arrays.copyOf(warmAt, n);
			}
			if (warmUsed + q > warmOrders.length) {
				warmOrders = java.util.Arrays.copyOf(warmOrders, Math.max(warmOrders.length * 2, warmUsed + q));
			}
			warmMesh[warmN] = m;
			warmDist[warmN] = dist;
			warmAt[warmN] = warmUsed;
			System.arraycopy(order, 0, warmOrders, warmUsed, q);
			warmUsed += q;
			warmN++;
		}
		for (int i = q - 1; i >= 0; i--) {
			int v = order[i] * 4;
			indexBytes.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
		}
	}

	private static void drawList(java.util.ArrayList<Draw> list, com.mojang.renderpearl.api.commands.RenderPass pass,
			net.minecraft.client.renderer.oit.OitStage stage) {
		com.mojang.renderpearl.api.pipeline.RenderPipeline pipe = null;
		com.mojang.renderpearl.api.buffers.GpuBuffer indices = null;
		for (Draw d : list) {
			var prepared = d.prepared;
			var want = stage == null ? d.kind.twin : d.kind.oit == null ? null : d.kind.oit[stage.ordinal()];
			if (want == null) {
				continue;
			}
			if (pipe != want) {
				pipe = want;
				pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipe));
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				pass.setUniform("VeloInstances", instanceBuffer);
				indices = null;
			}
			// like vanilla's PreparedRenderType.draw: scissor only switched on
			for (var texture : prepared.textures()) {
				pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
			}
			pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
			pass.setUniform("VeloBatch", batchBuffer.slice((long) d.slot * align, 16));
			pass.setVertexBuffer(0, d.mesh.vertices.slice());
			var want2 = d.firstIndex < 0 ? sequential : sortedIndices;
			if (indices != want2) {
				pass.setIndexBuffer(want2, d.firstIndex < 0 ? sequentialType : com.mojang.renderpearl.api.pipeline.IndexType.INT);
				indices = want2;
			}
			pass.drawIndexed(d.mesh.quadCount * 6, d.instances, Math.max(0, d.firstIndex), 0, 0);
			statDraws++;
		}
	}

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
		if (from != order) {
			System.arraycopy(from, 0, order, 0, n);
		}
	}

	// A resource pack or shader pack with its own entity shaders keeps vanilla's path (the twins copy vanilla's
	// fragment shader but bring their own vertex shader - a pack's vertex shader would be skipped).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/core/glint.vsh", "shaders/core/glint.fsh",
					"shaders/include/light.glsl", "shaders/include/fog.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities: a pack replaces the entity shaders - entities stay on the normal path");
			}
		}
		return packShaders;
	}

	// Resource reload: shaders/packs may have changed, meshes are rebuilt on demand.
	public static void clear() {
		reset();
		owner = null;
		recording = null;
		prepDepth = 0;
		for (Mesh mesh : MESHES.values()) {
			if (mesh != null && mesh.vertices != null) {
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
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("entities", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU entities failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=1.21.9 && <26.1 {
	// 1.21.11 (and 1.21.10 - the same command queue, older render layers): the same meshes, part walk and batching as
	// 26.2, on the older render API. It has no float texel buffers, so
	// the instances' data goes to a uniform buffer: every draw reads one 64 KiB window (VeloInstances) that starts at its
	// first instance. Vanilla writes each model into the dispatcher's buffers and draws them after the dispatcher ran;
	// the GPU instances are drawn right when the dispatcher is done (RenderDispatcher.render TAIL), before vanilla draws
	// its buffered layers. Only the model's main vertices are skipped - its outline and breaking-crack copies (written in
	// the same walk) stay vanilla's.
	private static final int HEADER = 3;               // vec4s in front of the parts (light/overlay, tint, uv transform)
	private static final int MAX_PARTS = 128;
	private static final int WINDOW = 4096;            // vec4s in VeloInstances: one 64 KiB uniform block per draw
	private static final int MAX_TEXELS = 1 << 20;     // per frame; big enough that base, trim and glint never split
	private static final int STRIDE = 36;              // VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final int RING = 4;                 // per-frame buffer sets: never rewrite one a recent frame reads

	private static volatile boolean failed;
	private static String gateReason;                  // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quadCount;
		int partCount;
		int stride;
		int id;
		float[] centres;
		int[] quadPart;
	}

	// one per vanilla render layer we can draw: the twin pipeline, its textures / target, and how it's ordered
	private static final class Kind {
		com.mojang.blaze3d.pipeline.RenderPipeline twin;
		net.minecraft.client.render.RenderLayer layer;
		boolean blended;
		boolean sorted;
		boolean equalDepth;     // decals over a base (trims, glint): drawn after every base of the same phase
		int id;
		// this frame's DynamicTransforms / textures (written before any pass opens)
		long frame = -1;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
		//? if >=1.21.11 {
		java.util.Map<String, net.minecraft.client.render.RenderSetup.Texture> textures;
		//?} else {
		/*final com.mojang.blaze3d.textures.GpuTextureView[] textures = new com.mojang.blaze3d.textures.GpuTextureView[12];
		*///?}
		net.minecraft.client.gl.Framebuffer target;
	}

	private static final Mesh UNSUPPORTED = new Mesh();
	private static final Kind NO_KIND = new Kind();
	private static int nextMeshId = 1;
	private static int nextKindId = 1;
	private static long frameNo;

	private static final java.util.LinkedHashMap<IdentityKey, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<IdentityKey, Mesh> eldest) {
			if (size() > 512) {
				Mesh m = eldest.getValue();
				if (m != null && m.vertices != null && !inFrame(m)) {
					m.vertices.close();
					return true;
				}
			}
			return false;
		}
	};

	private static final class IdentityKey {
		Object ref;

		IdentityKey(Object ref) {
			this.ref = ref;
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof IdentityKey k && k.ref == ref;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(ref);
		}
	}

	private static final IdentityKey LOOKUP = new IdentityKey(null);
	private static final java.util.Map<net.minecraft.client.render.RenderLayer, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();

	private static float[] data = new float[1 << 16];
	private static int texels;
	private static int count;
	private static Mesh[] iMesh = new Mesh[256];
	private static Kind[] iKind = new Kind[256];
	private static int[] iTexel = new int[256];
	private static float[] iDist = new float[256];
	private static boolean mirrored;
	private static int walkLimit;
	private static final float[] STACK = new float[(MAX_PARTS + 2) * 12]; // PartPose rows per depth
	private static int depth;

	private static long lastLog;
	private static int statInstances;
	private static int statDraws;
	private static int statFrames;
	private static int built;
	private static int statRecorded;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[8];
	private static long lastRejectLog;

	// renderProfile: why model submits went to vanilla's path (0 off/offscreen, 1 render layer, 2 pack shaders, 4 mesh
	// unsupported, 5 texel budget, 6 part tree / mirrored)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: recorded {}, vanilla {} (reasons {})", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS));
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	private static final long AB_MS = Long.getLong("velo.gpuEntitiesAB", 0L);

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuEntities || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			for (var vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.gl.RenderPipelines.ENTITY_SOLID,
					net.minecraft.client.gl.RenderPipelines.ENTITY_CUTOUT, net.minecraft.client.gl.RenderPipelines.ENTITY_CUTOUT_NO_CULL,
					net.minecraft.client.gl.RenderPipelines.ENTITY_TRANSLUCENT, net.minecraft.client.gl.RenderPipelines.ARMOR_CUTOUT_NO_CULL,
					net.minecraft.client.gl.RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL, net.minecraft.client.gl.RenderPipelines.GLINT}) {
				if (!TWINS.containsKey(vanilla)) {
					var twin = twin(vanilla, GLINT_VSH.equals(vanilla.getVertexShader()));
					var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
					if (compiled == null || !compiled.isValid()) {
						gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
						return;
					}
					TWINS.put(vanilla, twin);
				}
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	private static final String[] MODS = {"oculus", "entity_model_features", "entity_texture_features",
			"figura", "essential", "skinlayers3d", "player-animator", "playeranimator", "bendy-lib", "emotecraft", "optifabric", "physicsmod",
			"customplayermodels", "cpm", "fabric_animations", "mobends", "first-person-model", "firstperson", "realcamera", "vulkanmod"};
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.",
			// handled below: a part carrying its extra transform sends the model to vanilla's path
			"gg.essential.mixins.transformers.client.model.geom.Mixin_ExtraTransform_ModelPart",
			// only tells Iris which entity is being drawn - for a shader pack, and with one on nothing is recorded here
			"net.irisshaders.iris.mixin.entity_render_context.MixinModelFeatureRenderer",
			// 3D Skin Layers: asked per part, see below
			"dev.tr7zw.skinlayers.mixin.ModelPartMixin",
			// Fabric API: only a lookup of a model's child parts
			"net.fabricmc.fabric.mixin.client.rendering.ModelMixin",
			// BetterBlockEntities (a Velo performance mod): a faster translucent sort and block entity crack overlays
			"betterblockentities.mixin.render.immediate.ModelFeatureRendererMixin"};

	// Mods that change how a single part is drawn - which walk() does itself, so those parts are asked about, and a model
	// with one goes vanilla's way: Essential's extra matrix per part (emotes) and 3D Skin Layers' mesh put in a part's
	// place. Everything else they do poses parts or adds layers and arrives here like any other submit, so neither mod
	// switches GPU entities off any more (2026-12-09). null = not installed, or its method is gone (then the mod stays on
	// the list above and everything is vanilla).
	private static final java.lang.invoke.MethodHandle ESSENTIAL_EXTRA = partHook("essential", "getExtra");
	private static final java.lang.invoke.MethodHandle SKIN_LAYERS_MESH = partHook("skinlayers3d", "getInjectedMesh");

	private static java.lang.invoke.MethodHandle partHook(String mod, String name) {
		if (Boolean.getBoolean("velo.noGpuEntities." + mod) || !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(mod)) {
			return null;
		}
		try {
			var method = net.minecraft.client.model.ModelPart.class.getMethod(name);
			return java.lang.invoke.MethodHandles.publicLookup().unreflect(method)
					.asType(java.lang.invoke.MethodType.methodType(Object.class, net.minecraft.client.model.ModelPart.class));
		} catch (Throwable t) {
			return null;
		}
	}

	private static boolean drawnByAMod(net.minecraft.client.model.ModelPart part) {
		try {
			if (ESSENTIAL_EXTRA != null && (Object) ESSENTIAL_EXTRA.invokeExact(part) != null) {
				return true;
			}
			return SKIN_LAYERS_MESH != null && (Object) SKIN_LAYERS_MESH.invokeExact(part) != null;
		} catch (Throwable t) {
			return true;
		}
	}

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod) && !(mod.equals("essential") && ESSENTIAL_EXTRA != null || mod.equals("skinlayers3d") && SKIN_LAYERS_MESH != null)) {
					return "mod " + mod + " renders entities itself";
				}
			}
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			String name = device.getRenderer();
			// Velo's own Vulkan renderer (1.21.11): on since 2026-12-08 (it is the default renderer there now: a crowd gains a
			// lot) - -Dvelo.noGpuEntitiesVk=true keeps vanilla's path
			if (device.getBackendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan") && Boolean.getBoolean("velo.noGpuEntitiesVk")) {
				return "Velo Vulkan renderer (-Dvelo.noGpuEntitiesVk=true)";
			}
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + name + ")";
			}
			// class literals: the runtime (intermediary) names, which is what Mixin keeps its records under
			for (Class<?> c : new Class<?>[] {net.minecraft.client.model.ModelPart.class, net.minecraft.client.model.ModelPart.Cuboid.class,
					net.minecraft.client.model.Model.class, net.minecraft.client.render.command.ModelCommandRenderer.class}) {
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

	// Vanilla's write of this model's vertices (ModelCommandRenderer, the main layer only) is skipped when this returns
	// true. Vanilla has posed the model (setAngles) already.
	public static boolean record(net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.ModelCommand<?> command,
			net.minecraft.client.render.RenderLayer layer) {
		//? if >=1.21.11 {
		if (net.veloclient.velo.devbuild.rewind.StudioActors.posed(command.state())) {
			return false; // Rewind Studio bends and moves the parts of this one
		}
		//?}
		// a block being mined: vanilla draws its crack over the model in the same walk - keep the model there too (no
		// GPU base under a CPU-placed crack)
		if (!active() || command.crumblingOverlay() != null || offscreen() || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(0);
		}
		try {
			Kind kind = KINDS.get(layer);
			if (kind == null) {
				kind = kind(layer);
				KINDS.put(layer, kind);
			}
			if (kind == NO_KIND || packShaders()) {
				return reject(kind == NO_KIND ? 1 : 2);
			}
			var model = command.model();
			var root = model.getRootPart();
			LOOKUP.ref = root;
			Mesh mesh = MESHES.get(LOOKUP);
			LOOKUP.ref = null;
			if (mesh == null) {
				mesh = build(root);
				MESHES.put(new IdentityKey(root), mesh);
				built++;
			}
			if (mesh == UNSUPPORTED || texels + mesh.stride > MAX_TEXELS) {
				return reject(mesh == UNSUPPORTED ? 4 : 5);
			}
			if (data.length < (texels + mesh.stride) * 4) {
				data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, (texels + mesh.stride) * 4));
			}
			int at = texels * 4;
			int light = command.lightCoords();
			int overlay = command.overlayCoords();
			int c = command.tintedColor();
			float[] d = data;
			d[at] = light & 0xFFFF;
			d[at + 1] = light >>> 16;
			d[at + 2] = overlay & 0xFFFF;
			d[at + 3] = overlay >>> 16;
			d[at + 4] = (c >> 16 & 0xFF) / 255f;
			d[at + 5] = (c >> 8 & 0xFF) / 255f;
			d[at + 6] = (c & 0xFF) / 255f;
			d[at + 7] = (c >>> 24) / 255f;
			var sprite = command.sprite();
			if (sprite != null) {
				// SpriteTexturedVertexConsumer: u -> minU + (maxU - minU) * u
				d[at + 8] = sprite.getMaxU() - sprite.getMinU();
				d[at + 9] = sprite.getMaxV() - sprite.getMinV();
				d[at + 10] = sprite.getMinU();
				d[at + 11] = sprite.getMinV();
			} else {
				d[at + 8] = 1f;
				d[at + 9] = 1f;
				d[at + 10] = 0f;
				d[at + 11] = 0f;
			}
			var p = command.matricesEntry().getPositionMatrix();
			net.veloclient.velo.client.util.PartPose.root(STACK, 0, p);
			depth = 0;
			mirrored = false;
			walkLimit = mesh.partCount;
			int parts = walk(root, at + HEADER * 4, 0, true);
			if (parts != mesh.partCount || mirrored) {
				return reject(6);
			}
			if (count == iMesh.length) {
				int n = count * 2;
				iMesh = java.util.Arrays.copyOf(iMesh, n);
				iKind = java.util.Arrays.copyOf(iKind, n);
				iTexel = java.util.Arrays.copyOf(iTexel, n);
				iDist = java.util.Arrays.copyOf(iDist, n);
			}
			iMesh[count] = mesh;
			iKind[count] = kind;
			iTexel[count] = texels;
			iDist[count] = p.m30() * p.m30() + p.m31() * p.m31() + p.m32() * p.m32();
			count++;
			texels += mesh.stride;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// ModelPart.render's walk (see 26.2): three rows per part at {@code base + index * 12}, zero = not drawn.
	private static int walk(net.minecraft.client.model.ModelPart part, int base, int index, boolean parentEntered) {
		var access = (net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part;
		var cubes = access.velo$cubes();
		var children = access.velo$children();
		int my = index++;
		boolean enter = parentEntered && part.visible && (!cubes.isEmpty() || !children.isEmpty());
		if (enter && (ESSENTIAL_EXTRA != null || SKIN_LAYERS_MESH != null) && drawnByAMod(part)) {
			mirrored = true; // only vanilla's walk draws what the mod put on this part: the model goes vanilla's way
			enter = false;
		}
		int o = base + my * 12;
		if (my >= walkLimit) {
			mirrored = true;
		} else if (enter) {
			// ModelPart.applyTransform on the pose alone: translate, ZYX rotation, scale
			int to = ++depth * 12;
			net.veloclient.velo.client.util.PartPose.child(STACK, to - 12, to, part.originX / 16f, part.originY / 16f, part.originZ / 16f,
					part.pitch, part.yaw, part.roll, part.xScale, part.yScale, part.zScale);
			// only a scale can turn faces inside out; the root answers for the pose the model got
			if ((depth == 1 || part.xScale != 1f || part.yScale != 1f || part.zScale != 1f)
					&& net.veloclient.velo.client.util.PartPose.mirrored(STACK, to)) {
				mirrored = true;
			}
			if (!part.hidden) {
				System.arraycopy(STACK, to, data, o, 12);
			} else {
				java.util.Arrays.fill(data, o, o + 12, 0f);
			}
		} else {
			java.util.Arrays.fill(data, o, o + 12, 0f);
		}
		for (var child : children.values()) {
			index = walk(child, base, index, enter);
		}
		if (enter && my < walkLimit) {
			depth--;
		}
		return index;
	}

	private static void numberParts(net.minecraft.client.model.ModelPart part, java.util.List<net.minecraft.client.model.ModelPart> out) {
		out.add(part);
		for (var child : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$children().values()) {
			numberParts(child, out);
		}
	}

	// Sodium writes a cube's face normals from a cache it keys by the pose's normal matrix, and that cache starts out keyed
	// to the identity matrix with nothing computed: the identity meshes below would get zero normals (lit like ambient
	// only) if the first cubes Sodium ever writes are ours. One cube written with another normal matrix first (into a
	// scratch buffer) makes the identity normals really computed. Without Sodium it's one wasted cube.
	private static void primeNormals(java.util.List<net.minecraft.client.model.ModelPart> parts, net.minecraft.client.util.math.MatrixStack.Entry identity) {
		for (var part : parts) {
			var cubes = ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes();
			if (!cubes.isEmpty()) {
				var primer = new net.minecraft.client.util.math.MatrixStack();
				primer.peek().getNormalMatrix().rotateX(1f);
				var scratch = new net.minecraft.client.util.BufferAllocator(4096);
				try {
					var b = new net.minecraft.client.render.BufferBuilder(scratch, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS, net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
					cubes.get(0).renderCuboid(primer.peek(), b, 0, 0, -1);
					try (var done = b.endNullable()) {
						// thrown away
					}
				} finally {
					scratch.close();
				}
				return;
			}
		}
	}

	private static Mesh build(net.minecraft.client.model.ModelPart root) {
		java.util.List<net.minecraft.client.model.ModelPart> parts = new java.util.ArrayList<>();
		numberParts(root, parts);
		if (parts.size() > MAX_PARTS || parts.isEmpty()) {
			return UNSUPPORTED;
		}
		int cubes = 0;
		for (var part : parts) {
			if (part.getClass() != net.minecraft.client.model.ModelPart.class) {
				return UNSUPPORTED; // a mod's own part type may draw differently
			}
			cubes += ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes().size();
		}
		int stride = HEADER + parts.size() * 3;
		if (cubes == 0 || stride > WINDOW) {
			return UNSUPPORTED;
		}
		var bytes = new net.minecraft.client.util.BufferAllocator(cubes * 6 * 4 * STRIDE + 256);
		try {
			var builder = new net.minecraft.client.render.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS,
					net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
			var identity = new net.minecraft.client.util.math.MatrixStack().peek();
			primeNormals(parts, identity);
			for (int i = 0; i < parts.size(); i++) {
				for (var cube : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) parts.get(i)).velo$cubes()) {
					// the overlay slot carries (part, stride); light, overlay and tint come from the instance data
					cube.renderCuboid(identity, builder, 0, i | stride << 16, -1);
				}
			}
			try (var done = builder.endNullable()) {
				if (done == null) {
					return UNSUPPORTED;
				}
				java.nio.ByteBuffer vb = done.getBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.quadCount = vertices / 4;
				mesh.partCount = parts.size();
				mesh.stride = stride;
				mesh.id = nextMeshId++;
				mesh.centres = new float[mesh.quadCount * 3];
				mesh.quadPart = new int[mesh.quadCount];
				int base = vb.position();
				for (int v = 0; v < vertices; v++) {
					if ((vb.getInt(base + v * STRIDE + 32) & 0xFFFFFF) == 0) {
						return UNSUPPORTED; // no normal written: vanilla draws it (lit like a part facing nowhere otherwise)
					}
				}
				for (int q = 0; q < mesh.quadCount; q++) {
					float cx = 0f, cy = 0f, cz = 0f;
					for (int v = 0; v < 4; v++) {
						int at = base + (q * 4 + v) * STRIDE;
						cx += vb.getFloat(at);
						cy += vb.getFloat(at + 4);
						cz += vb.getFloat(at + 8);
					}
					mesh.centres[q * 3] = cx / 4f;
					mesh.centres[q * 3 + 1] = cy / 4f;
					mesh.centres[q * 3 + 2] = cz / 4f;
					mesh.quadPart[q] = vb.getShort(base + q * 4 * STRIDE + 24) & 0xFFFF;
				}
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU entity mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, vb);
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// ---------------------------------------------------------------- render layers -> twin pipelines

	private static final net.minecraft.util.Identifier ENTITY_VSH = net.minecraft.util.Identifier.ofVanilla("core/entity");
	private static final net.minecraft.util.Identifier GLINT_VSH = net.minecraft.util.Identifier.ofVanilla("core/glint");

	private static Kind kind(net.minecraft.client.render.RenderLayer layer) {
		var vanilla = layer.getRenderPipeline();
		if (layer.isOutline() || vanilla.getVertexFormatMode() != com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS) {
			return noKind(layer, "outline / draw mode");
		}
		boolean glint = GLINT_VSH.equals(vanilla.getVertexShader());
		if (!glint && !(ENTITY_VSH.equals(vanilla.getVertexShader())
				&& vanilla.getVertexFormat() == net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL)) {
			return noKind(layer, "shader " + vanilla.getVertexShader() + " / format " + vanilla.getVertexFormat());
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla, glint);
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
			if (compiled == null || !compiled.isValid()) {
				throw new IllegalStateException("Velo GPU entity pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		Kind k = new Kind();
		k.twin = twin;
		k.layer = layer;
		k.blended = vanilla.getBlendFunction().isPresent();
		k.sorted = layer.isTranslucent();
		k.equalDepth = vanilla.getDepthTestFunction() == com.mojang.blaze3d.platform.DepthTestFunction.EQUAL_DEPTH_TEST;
		k.id = nextKindId++;
		return k;
	}

	private static Kind noKind(net.minecraft.client.render.RenderLayer layer, String why) {
		if (PROFILE) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} stays vanilla ({})", layer, why);
		}
		return NO_KIND;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v, boolean glint) {
		var loc = v.getLocation();
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.util.Identifier.of("velo-client", "pipeline/gpu_entity/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.util.Identifier.of("velo-client", "core/entity_gpu_1211"))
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
		if (glint) {
			b.withShaderDefine("VELO_GLINT");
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

	// ---------------------------------------------------------------- drawing

	private static final class Draw {
		Kind kind;
		Mesh mesh;
		int base;          // first vec4 in the instance buffer (aligned)
		int instances;
		int firstIndex;    // sorted draws: into the sorted index buffer; -1 = sequential quads
	}

	private static final java.util.ArrayList<Draw> OPAQUE = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Draw> BLENDED = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final com.mojang.blaze3d.buffers.GpuBuffer[][] RING_BUFFERS = new com.mojang.blaze3d.buffers.GpuBuffer[RING][2];
	private static int ringAt;
	private static com.mojang.blaze3d.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.blaze3d.buffers.GpuBuffer sortedIndices;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer indexBytes;
	private static float[] ordered = new float[1 << 16];
	private static long[] keys = new long[256];
	private static int[] order = new int[1024];
	private static int[] spare = new int[1024];
	private static int[] bits = new int[1024];
	private static int[] sortedIdx = new int[64];
	private static final int[] COUNT = new int[2048];
	private static com.mojang.blaze3d.buffers.GpuBuffer sequential;
	private static com.mojang.blaze3d.vertex.VertexFormat.IndexType sequentialType;
	private static int alignTexels;

	// RenderDispatcher.render is done: draw what this dispatcher run recorded, then start empty.
	public static void flushAll() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (count > 0 && !failed) {
			try {
				prepareFrame();
				long started = PROFILE ? System.nanoTime() : 0L;
				drawList(OPAQUE);
				drawList(BLENDED);
				if (PROFILE) {
					statDrawNs += System.nanoTime() - started;
				}
			} catch (Throwable t) {
				fail(t);
			}
		}
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} instances / {} draws per frame, {} meshes ({} new), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), built, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statUploadNs = 0;
				statDrawNs = 0;
				built = 0;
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
		for (Draw d : OPAQUE) {
			recycle(d);
		}
		for (Draw d : BLENDED) {
			recycle(d);
		}
		OPAQUE.clear();
		BLENDED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		java.util.Arrays.fill(iKind, 0, count, null);
		count = 0;
		texels = 0;
	}

	private static void recycle(Draw d) {
		d.kind = null;
		d.mesh = null;
		if (SPARE.size() < 1024) {
			SPARE.add(d);
		}
	}

	private static Draw draw() {
		Draw d = SPARE.poll();
		return d != null ? d : new Draw();
	}

	// the next free vec4 at the uniform offset alignment
	private static int alignUp(int texel) {
		return (texel + alignTexels - 1) / alignTexels * alignTexels;
	}

	// Batches (same mesh + layer, unsorted; at most one 64 KiB window each) become one instanced draw; sorted (translucent)
	// instances one draw each, far to near. Every upload and every DynamicTransforms write happens here, before any pass.
	private static void prepareFrame() {
		long started = PROFILE ? System.nanoTime() : 0L;
		frameNo++;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (alignTexels == 0) {
			alignTexels = Math.max(1, Math.max(16, device.getUniformOffsetAlignment()) / 16);
		}
		RING_BUFFERS[ringAt][0] = instanceBuffer;
		RING_BUFFERS[ringAt][1] = sortedIndices;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt][0];
		sortedIndices = RING_BUFFERS[ringAt][1];
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		// worst case: every instance its own aligned draw
		int room = texels + (count + 1) * alignTexels;
		if (ordered.length < room * 4) {
			ordered = new float[Math.max(ordered.length * 2, room * 4)];
		}
		int sortedCount = 0;
		int plain = 0;
		for (int i = 0; i < count; i++) {
			Kind k = iKind[i];
			if (k.sorted) {
				sortedCount++;
			} else {
				// decals (EQUAL depth) after every base; then kind, mesh, record order
				keys[plain++] = (k.equalDepth ? 1L : 0L) << 62 | (long) k.id << 42 | (long) iMesh[i].id << 21 | i;
			}
		}
		java.util.Arrays.sort(keys, 0, plain);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		long currentKey = -1;
		for (int k = 0; k < plain; k++) {
			int i = (int) (keys[k] & 0x1FFFFF);
			long key = keys[k] >>> 21;
			Mesh mesh = iMesh[i];
			if (current == null || key != currentKey || current.instances >= MAX_INSTANCES || (current.instances + 1) * mesh.stride > WINDOW) {
				cursor = alignUp(cursor);
				current = draw();
				current.kind = iKind[i];
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				current.firstIndex = -1;
				(current.kind.blended ? BLENDED : OPAQUE).add(current);
				currentKey = key;
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
			cursor += mesh.stride;
			current.instances++;
		}
		if (sortedCount > 0) {
			if (sortedIdx.length < sortedCount) {
				sortedIdx = new int[sortedCount * 2];
			}
			int[] idx = sortedIdx;
			int n = 0;
			for (int i = 0; i < count; i++) {
				if (iKind[i].sorted) {
					idx[n++] = i;
				}
			}
			// far to near (insertion sort, stable: equal distances keep record order)
			for (int a = 1; a < n; a++) {
				int v = idx[a];
				float dv = iDist[v];
				int b = a - 1;
				while (b >= 0 && iDist[idx[b]] < dv) {
					idx[b + 1] = idx[b];
					b--;
				}
				idx[b + 1] = v;
			}
			int totalQuads = 0;
			for (int a = 0; a < n; a++) {
				totalQuads += iMesh[idx[a]].quadCount;
			}
			long bytes = (long) totalQuads * 6 * 4;
			if (indexBytes == null || indexBytes.capacity() < bytes) {
				if (indexBytes != null) {
					org.lwjgl.system.MemoryUtil.memFree(indexBytes);
				}
				indexBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, bytes * 2));
			}
			indexBytes.clear();
			warmBegin();
			int written = 0;
			for (int a = 0; a < n; a++) {
				int i = idx[a];
				Mesh mesh = iMesh[i];
				cursor = alignUp(cursor);
				Draw d = draw();
				d.kind = iKind[i];
				d.mesh = mesh;
				d.base = cursor;
				d.instances = 1;
				d.firstIndex = written;
				(d.kind.blended ? BLENDED : OPAQUE).add(d);
				System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
				writeSortedQuads(mesh, iTexel[i] * 4 + HEADER * 4, iDist[i]);
				written += mesh.quadCount * 6;
				cursor += mesh.stride;
			}
			indexBytes.flip();
			if (sortedIndices == null || sortedIndices.size() < bytes) {
				if (sortedIndices != null) {
					sortedIndices.close();
				}
				sortedIndices = device.createBuffer(() -> "Velo GPU entity sorted quads", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_INDEX
						| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, (int) Math.max(64 * 1024, Long.highestOneBit(Math.max(1, bytes - 1)) << 1));
			}
			device.createCommandEncoder().writeToBuffer(sortedIndices.slice(0, indexBytes.remaining()), indexBytes);
		}
		// instance data: every draw binds a whole 64 KiB window from its base, so the buffer has a window of room at the end
		long instBytes = (long) cursor * 16;
		long need = instBytes + WINDOW * 16L;
		if (instanceBuffer == null || instanceBuffer.size() < need) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU entity instances", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, (int) Math.max(256 * 1024, Long.highestOneBit(Math.max(1, need - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, (int) instBytes), instanceBytes);
		// each layer's DynamicTransforms (its layering and texture matrix, like RenderLayer.draw writes them), textures and target
		for (var list : java.util.List.of(OPAQUE, BLENDED)) {
			for (Draw d : list) {
				Kind k = d.kind;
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
		}
		if (maxQuads > 0) {
			var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
			sequential = seq.getIndexBuffer(maxQuads * 6); // grown here, outside any pass
			sequentialType = seq.getIndexType();
		}
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	// Warm start for the per-quad sort: last frame's quad order of the instance with the same mesh at the closest camera
	// distance. A player turns or walks only a little from one frame to the next, so the insertion sort then moves
	// almost nothing instead of ~n^2/4 quads. It is only the starting order - the sort still runs over this frame's
	// distances - so a wrong match costs time, never correctness. -Dvelo.noWarmSort=true turns it off.
	private static final boolean WARM_SORT = !Boolean.getBoolean("velo.noWarmSort");
	private static final boolean PROFILE_SORT = Boolean.getBoolean("velo.renderProfile");
	private static final boolean WARM_AB = net.veloclient.velo.client.util.PerfAB.listed("warmsort");
	private static Mesh[] warmMesh = new Mesh[64];
	private static Mesh[] warmMeshPrev = new Mesh[64];
	private static float[] warmDist = new float[64];
	private static float[] warmDistPrev = new float[64];
	private static int[] warmAt = new int[64];
	private static int[] warmAtPrev = new int[64];
	private static int[] warmOrders = new int[8192];
	private static int[] warmOrdersPrev = new int[8192];
	private static int warmN;
	private static int warmNPrev;
	private static int warmUsed;
	// Camera-local reuse (same idea as the held meshes' sort reuse): an instance whose part matrices are still within a
	// tolerance of the ones its order was last really sorted for keeps that order - no distances, no sort. The reference
	// snapshot is carried forward unchanged while reused, so drift can never add up. -Dvelo.noSortReuse=true turns it off.
	private static final boolean REUSE_SORT = !Boolean.getBoolean("velo.noSortReuse");
	private static final float REUSE_TRANS = 0.002f;
	private static final float REUSE_TRANS_RATIO = 0.03f;
	private static final float REUSE_ROT = 0.03f;
	private static float[] warmParts = new float[8192];
	private static float[] warmPartsPrev = new float[8192];
	private static int[] warmPAt = new int[64];
	private static int[] warmPAtPrev = new int[64];
	private static int warmPartsUsed;
	public static int statSortReused;
	public static int statSorted;
	public static int statNoBest, statBig, statRot, statTrans;

	// this frame's sorted instances become the next frame's starting orders
	// the sorted instances of every flush of a frame are kept together: a frame can flush several times (one per feature
	// phase), and the next frame's instance is then found whichever phase it was in
	private static int warmFrame = -2;

	private static void warmBegin() {
		int realFrame = net.veloclient.velo.client.util.PosePool.frame();
		if (realFrame >= 0 && realFrame == warmFrame) {
			return;
		}
		warmFrame = realFrame;
		Mesh[] mm = warmMeshPrev;
		warmMeshPrev = warmMesh;
		warmMesh = mm;
		java.util.Arrays.fill(warmMesh, 0, Math.min(warmNPrev, warmMesh.length), null);
		float[] dd = warmDistPrev;
		warmDistPrev = warmDist;
		warmDist = dd;
		int[] aa = warmAtPrev;
		warmAtPrev = warmAt;
		warmAt = aa;
		int[] oo = warmOrdersPrev;
		warmOrdersPrev = warmOrders;
		warmOrders = oo;
		float[] pp = warmPartsPrev;
		warmPartsPrev = warmParts;
		warmParts = pp;
		int[] pa = warmPAtPrev;
		warmPAtPrev = warmPAt;
		warmPAt = pa;
		warmPartsUsed = 0;
		warmNPrev = warmN;
		warmN = 0;
		warmUsed = 0;
	}

	private static void writeSortedQuads(Mesh m, int partsAt, float dist) {
		int q = m.quadCount;
		if (order.length < q) {
			order = new int[q * 2];
			spare = new int[q * 2];
			bits = new int[q * 2];
		}
		// the insertion sort (<= 256 quads) is the one that profits from a good start; the radix sort ignores it
		boolean warm = WARM_SORT && q <= 256 && !(WARM_AB && net.veloclient.velo.client.util.PerfAB.offPhase);
		int from = -1;
		int bestJ = -1;
		if (warm) {
			float best = Float.MAX_VALUE;
			for (int j = 0; j < warmNPrev; j++) {
				if (warmMeshPrev[j] == m) {
					float dd = Math.abs(warmDistPrev[j] - dist);
					if (dd < best) {
						best = dd;
						from = warmAtPrev[j];
						bestJ = j;
					}
				}
			}
		}
		float[] p = data;
		int pc = m.partCount;
		boolean reused = false;
		if (PROFILE_SORT) {
			if (q > 256) {
				statBig++;
			} else if (bestJ < 0) {
				statNoBest++;
			}
		}
		if (bestJ >= 0 && REUSE_SORT && pc > 0) {
			int sa = warmPAtPrev[bestJ];
			float tolT = Math.max(REUSE_TRANS, REUSE_TRANS_RATIO * (float) Math.sqrt(dist));
			float[] ref = warmPartsPrev;
			reused = true;
			scan:
			for (int part = 0; part < pc; part++) {
				int o = partsAt + part * 12;
				int r = sa + part * 12;
				for (int k = 0; k < 12; k++) {
					float lim = (k & 3) == 3 ? tolT : REUSE_ROT;
					float d = p[o + k] - ref[r + k];
					if (!(d <= lim && d >= -lim)) {
						if (PROFILE_SORT) {
							if ((k & 3) == 3) {
								statTrans++;
							} else {
								statRot++;
							}
						}
						reused = false;
						break scan;
					}
				}
			}
		}
		if (reused) {
			System.arraycopy(warmOrdersPrev, from, order, 0, q);
		}
		for (int i = 0; i < q && !reused; i++) {
			int o = partsAt + m.quadPart[i] * 12;
			float x = m.centres[i * 3], y = m.centres[i * 3 + 1], z = m.centres[i * 3 + 2];
			float wx = p[o] * x + p[o + 1] * y + p[o + 2] * z + p[o + 3];
			float wy = p[o + 4] * x + p[o + 5] * y + p[o + 6] * z + p[o + 7];
			float wz = p[o + 8] * x + p[o + 9] * y + p[o + 10] * z + p[o + 11];
			bits[i] = Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz);
			order[i] = i;
		}
		if (!reused) {
			if (from >= 0) {
				System.arraycopy(warmOrdersPrev, from, order, 0, q);
			}
			radixSort(q);
		}
		if (PROFILE_SORT) {
			if (reused) {
				statSortReused++;
			} else {
				statSorted++;
			}
			if (((statSortReused + statSorted) & 0x3FFF) == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo model sort reuse: {} reused, {} sorted (>256 quads {}, no previous {}, moved {} / turned {})", statSortReused, statSorted, statBig, statNoBest, statTrans, statRot);
			}
		}
		if (warm) {
			if (warmN == warmMesh.length) {
				int n = warmN * 2;
				warmMesh = java.util.Arrays.copyOf(warmMesh, n);
				warmDist = java.util.Arrays.copyOf(warmDist, n);
				warmAt = java.util.Arrays.copyOf(warmAt, n);
				warmPAt = java.util.Arrays.copyOf(warmPAt, n);
			}
			if (warmPartsUsed + 12 * pc > warmParts.length) {
				warmParts = java.util.Arrays.copyOf(warmParts, Math.max(warmParts.length * 2, warmPartsUsed + 12 * pc));
			}
			warmPAt[warmN] = warmPartsUsed;
			if (reused) {
				System.arraycopy(warmPartsPrev, warmPAtPrev[bestJ], warmParts, warmPartsUsed, 12 * pc);
			} else {
				System.arraycopy(p, partsAt, warmParts, warmPartsUsed, 12 * pc);
			}
			warmPartsUsed += 12 * pc;
			if (warmUsed + q > warmOrders.length) {
				warmOrders = java.util.Arrays.copyOf(warmOrders, Math.max(warmOrders.length * 2, warmUsed + q));
			}
			warmMesh[warmN] = m;
			warmDist[warmN] = dist;
			warmAt[warmN] = warmUsed;
			System.arraycopy(order, 0, warmOrders, warmUsed, q);
			warmUsed += q;
			warmN++;
		}
		for (int i = q - 1; i >= 0; i--) {
			int v = order[i] * 4;
			indexBytes.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
		}
	}

	private static void drawList(java.util.ArrayList<Draw> list) {
		if (list.isEmpty()) {
			return;
		}
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Kind bound = null;
		com.mojang.blaze3d.buffers.GpuBuffer indices = null;
		try {
			for (Draw d : list) {
				Kind k = d.kind;
				var target = k.target;
				if (pass == null || target != passTarget) {
					if (pass != null) {
						pass.close();
					}
					pass = encoder.createRenderPass(() -> "Velo GPU entities", target.getColorAttachmentView(), java.util.OptionalInt.empty(),
							target.useDepthAttachment ? target.getDepthAttachmentView() : null, java.util.OptionalDouble.empty());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					if (scissor.isEnabled()) {
						pass.enableScissor(scissor.getX(), scissor.getY(), scissor.getWidth(), scissor.getHeight());
					}
					passTarget = target;
					bound = null;
					indices = null;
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
				var want = d.firstIndex < 0 ? sequential : sortedIndices;
				if (indices != want) {
					pass.setIndexBuffer(want, d.firstIndex < 0 ? sequentialType : com.mojang.blaze3d.vertex.VertexFormat.IndexType.INT);
					indices = want;
				}
				pass.drawIndexed(0, Math.max(0, d.firstIndex), d.mesh.quadCount * 6, d.instances);
				statDraws++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	private static void radixSort(int n) {
		if (n <= 256) {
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
		if (from != order) {
			System.arraycopy(from, 0, order, 0, n);
		}
	}

	// A resource pack with its own entity shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/core/glint.vsh", "shaders/core/glint.fsh",
					"shaders/include/light.glsl", "shaders/include/fog.glsl"}) {
				var resource = manager.getResource(net.minecraft.util.Identifier.ofVanilla(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().getPackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities: a pack replaces the entity shaders - entities stay on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Resource reload: shaders/packs may have changed, meshes are rebuilt on demand.
	public static void clear() {
		reset();
		for (Mesh mesh : MESHES.values()) {
			if (mesh != null && mesh.vertices != null) {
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
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("entities", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU entities failed - back to the normal path for this session", t);
		}
	}
	//?} else if >=26.1 && <26.2 {
	/*// 26.1: the 1.21.11 variant in Mojang's names (uniform-buffer windows instead of float texel buffers). Vanilla writes
	// the models into the feature dispatcher's buffers and draws them after its solid and its translucent phase; the GPU
	// instances recorded in a phase are drawn when that phase is done (FeatureRenderDispatcher TAIL), before vanilla's
	// buffers. Only the model's main vertices are skipped - its outline and breaking-crack copies stay vanilla's.
	private static final int HEADER = 3;               // vec4s in front of the parts (light/overlay, tint, uv transform)
	private static final int MAX_PARTS = 128;
	private static final int WINDOW = 4096;            // vec4s in VeloInstances: one 64 KiB uniform block per draw
	private static final int MAX_TEXELS = 1 << 20;     // per frame; big enough that base, trim and glint never split
	private static final int STRIDE = 36;              // DefaultVertexFormat.ENTITY
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final int RING = 4;                 // per-frame buffer sets: never rewrite one a recent frame reads

	private static volatile boolean failed;
	private static String gateReason;                  // null = not checked yet, "" = allowed
	private static Boolean packShaders;

	private static final class Mesh {
		com.mojang.blaze3d.buffers.GpuBuffer vertices;
		int quadCount;
		int partCount;
		int stride;
		int id;
		float[] centres;
		int[] quadPart;
	}

	// one per vanilla render layer we can draw: the twin pipeline, its textures / target, and how it's ordered
	private static final class Kind {
		com.mojang.blaze3d.pipeline.RenderPipeline twin;
		net.minecraft.client.renderer.rendertype.RenderType layer;
		boolean blended;
		boolean sorted;
		boolean equalDepth;     // decals over a base (trims, glint): drawn after every base of the same phase
		int id;
		// this frame's DynamicTransforms / textures (written before any pass opens)
		long frame = -1;
		com.mojang.blaze3d.buffers.GpuBufferSlice transforms;
		java.util.Map<String, net.minecraft.client.renderer.rendertype.RenderSetup.TextureAndSampler> textures;
		com.mojang.blaze3d.pipeline.RenderTarget target;
	}

	private static final Mesh UNSUPPORTED = new Mesh();
	private static final Kind NO_KIND = new Kind();
	private static int nextMeshId = 1;
	private static int nextKindId = 1;
	private static long frameNo;

	private static final java.util.LinkedHashMap<IdentityKey, Mesh> MESHES = new java.util.LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<IdentityKey, Mesh> eldest) {
			if (size() > 512) {
				Mesh m = eldest.getValue();
				if (m != null && m.vertices != null && !inFrame(m)) {
					m.vertices.close();
					return true;
				}
			}
			return false;
		}
	};

	private static final class IdentityKey {
		Object ref;

		IdentityKey(Object ref) {
			this.ref = ref;
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof IdentityKey k && k.ref == ref;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(ref);
		}
	}

	private static final IdentityKey LOOKUP = new IdentityKey(null);
	private static final java.util.Map<net.minecraft.client.renderer.rendertype.RenderType, Kind> KINDS = new java.util.IdentityHashMap<>();
	private static final java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS = new java.util.IdentityHashMap<>();

	private static float[] data = new float[1 << 16];
	private static int texels;
	private static int count;
	private static Mesh[] iMesh = new Mesh[256];
	private static Kind[] iKind = new Kind[256];
	private static int[] iTexel = new int[256];
	private static float[] iDist = new float[256];
	private static boolean mirrored;
	private static int walkLimit;
	private static final float[] STACK = new float[(MAX_PARTS + 2) * 12]; // PartPose rows per depth
	private static int depth;

	private static long lastLog;
	private static int statInstances;
	private static int statDraws;
	private static int statFrames;
	private static int built;
	private static int statRecorded;
	private static long statUploadNs;
	private static long statDrawNs;
	private static final int[] REJECTS = new int[8];
	private static long lastRejectLog;

	// renderProfile: why model submits went to vanilla's path (0 off/offscreen, 1 render layer, 2 pack shaders, 4 mesh
	// unsupported, 5 texel budget, 6 part tree / mirrored)
	private static boolean reject(int reason) {
		if (PROFILE) {
			REJECTS[reason]++;
			long now = System.nanoTime();
			if (now - lastRejectLog > 10_000_000_000L) {
				lastRejectLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: recorded {}, vanilla {} (reasons {})", statRecorded,
						java.util.Arrays.stream(REJECTS).sum(), java.util.Arrays.toString(REJECTS));
				java.util.Arrays.fill(REJECTS, 0);
				statRecorded = 0;
			}
		}
		return false;
	}

	private static boolean inFrame(Mesh m) {
		for (int i = 0; i < count; i++) {
			if (iMesh[i] == m) {
				return true;
			}
		}
		return false;
	}

	private static final long AB_MS = Long.getLong("velo.gpuEntitiesAB", 0L);

	public static boolean active() {
		if (KILL || failed || !PerformanceBoostModule.gpuEntities || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities != null
				|| net.veloclient.velo.client.util.IrisPack.inUse()) {
			return false;
		}
		if (AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 == 1) {
			return false;
		}
		if (gateReason == null) {
			gateReason = FORCE ? "" : gate();
			if (gateReason.isEmpty()) {
				warmUp();
			}
			if (gateReason.isEmpty()) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities on ({})", net.veloclient.velo.client.util.GpuInfo.describe());
			} else {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities off: {}", gateReason);
			}
		}
		return gateReason.isEmpty();
	}

	private static void warmUp() {
		if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			for (var vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.renderer.RenderPipelines.ENTITY_SOLID,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT, net.minecraft.client.renderer.RenderPipelines.ENTITY_CUTOUT_CULL,
					net.minecraft.client.renderer.RenderPipelines.ENTITY_TRANSLUCENT, net.minecraft.client.renderer.RenderPipelines.ARMOR_CUTOUT_NO_CULL,
					net.minecraft.client.renderer.RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL, net.minecraft.client.renderer.RenderPipelines.GLINT}) {
				if (!TWINS.containsKey(vanilla)) {
					var twin = twin(vanilla, GLINT_VSH.equals(vanilla.getVertexShader()));
					var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
					if (compiled == null || !compiled.isValid()) {
						gateReason = "pipeline twin for " + vanilla.getLocation() + " doesn't compile";
						return;
					}
					TWINS.put(vanilla, twin);
				}
			}
		} catch (Throwable t) {
			gateReason = "pipeline warm-up failed: " + t;
		}
	}

	private static final String[] MODS = {"oculus", "entity_model_features", "entity_texture_features",
			"figura", "essential", "skinlayers3d", "player-animator", "playeranimator", "bendy-lib", "emotecraft", "optifabric", "physicsmod",
			"customplayermodels", "cpm", "fabric_animations", "mobends", "first-person-model", "firstperson", "realcamera", "vulkanmod"};
	private static final String[] SAFE_MIXINS = {"net.veloclient.", "net.caffeinemc.mods.sodium.",
			// handled below: a part carrying its extra transform sends the model to vanilla's path
			"gg.essential.mixins.transformers.client.model.geom.Mixin_ExtraTransform_ModelPart",
			// only tells Iris which entity is being drawn - for a shader pack, and with one on nothing is recorded here
			"net.irisshaders.iris.mixin.entity_render_context.MixinModelFeatureRenderer",
			// 3D Skin Layers: asked per part, see below
			"dev.tr7zw.skinlayers.mixin.ModelPartMixin",
			// Fabric API: only a lookup of a model's child parts
			"net.fabricmc.fabric.mixin.client.rendering.ModelMixin",
			// BetterBlockEntities (a Velo performance mod): a faster translucent sort and block entity crack overlays
			"betterblockentities.mixin.render.immediate.ModelFeatureRendererMixin"};

	// Mods that change how a single part is drawn - which walk() does itself, so those parts are asked about, and a model
	// with one goes vanilla's way: Essential's extra matrix per part (emotes) and 3D Skin Layers' mesh put in a part's
	// place. Everything else they do poses parts or adds layers and arrives here like any other submit, so neither mod
	// switches GPU entities off any more (2026-12-09). null = not installed, or its method is gone (then the mod stays on
	// the list above and everything is vanilla).
	private static final java.lang.invoke.MethodHandle ESSENTIAL_EXTRA = partHook("essential", "getExtra");
	private static final java.lang.invoke.MethodHandle SKIN_LAYERS_MESH = partHook("skinlayers3d", "getInjectedMesh");

	private static java.lang.invoke.MethodHandle partHook(String mod, String name) {
		if (Boolean.getBoolean("velo.noGpuEntities." + mod) || !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(mod)) {
			return null;
		}
		try {
			var method = net.minecraft.client.model.geom.ModelPart.class.getMethod(name);
			return java.lang.invoke.MethodHandles.publicLookup().unreflect(method)
					.asType(java.lang.invoke.MethodType.methodType(Object.class, net.minecraft.client.model.geom.ModelPart.class));
		} catch (Throwable t) {
			return null;
		}
	}

	private static boolean drawnByAMod(net.minecraft.client.model.geom.ModelPart part) {
		try {
			if (ESSENTIAL_EXTRA != null && (Object) ESSENTIAL_EXTRA.invokeExact(part) != null) {
				return true;
			}
			return SKIN_LAYERS_MESH != null && (Object) SKIN_LAYERS_MESH.invokeExact(part) != null;
		} catch (Throwable t) {
			return true;
		}
	}

	private static String gate() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : MODS) {
				if (loader.isModLoaded(mod) && !(mod.equals("essential") && ESSENTIAL_EXTRA != null || mod.equals("skinlayers3d") && SKIN_LAYERS_MESH != null)) {
					return "mod " + mod + " renders entities itself";
				}
			}
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			String name = device.getRenderer();
			// Velo's own Vulkan renderer on 26.1: like on 1.21.11, opt-in until measured never worse there
			if (device.getBackendName().toLowerCase(java.util.Locale.ROOT).contains("vulkan") && !Boolean.getBoolean("velo.gpuEntitiesVk")) {
				return "Velo Vulkan renderer (opt-in: -Dvelo.gpuEntitiesVk=true)";
			}
			if (!AutoVulkan.goodVulkanGpu(name)) {
				// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
				return "not a known dedicated GPU (" + name + ")";
			}
			// class literals: the runtime (intermediary) names, which is what Mixin keeps its records under
			for (Class<?> c : new Class<?>[] {net.minecraft.client.model.geom.ModelPart.class, net.minecraft.client.model.geom.ModelPart.Cube.class,
					net.minecraft.client.model.Model.class, net.minecraft.client.renderer.feature.ModelFeatureRenderer.class}) {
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

	// Vanilla's write of this model's vertices (ModelFeatureRenderer.renderModel, the main layer only) is skipped when this returns
	// true. Vanilla has posed the model (setupAnim) already.
	public static boolean record(net.minecraft.client.renderer.SubmitNodeStorage.ModelSubmit<?> command,
			net.minecraft.client.renderer.rendertype.RenderType layer) {
		if (net.veloclient.velo.devbuild.rewind.StudioActors.posed(command.state())) {
			return false; // Rewind Studio bends and moves the parts of this one
		}
		// a block being mined: vanilla draws its crack over the model in the same walk - keep the model there too (no
		// GPU base under a CPU-placed crack)
		if (!active() || command.crumblingOverlay() != null || offscreen() || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return reject(0);
		}
		try {
			Kind kind = KINDS.get(layer);
			if (kind == null) {
				kind = kind(layer);
				KINDS.put(layer, kind);
			}
			if (kind == NO_KIND || packShaders()) {
				return reject(kind == NO_KIND ? 1 : 2);
			}
			var model = command.model();
			var root = model.root();
			LOOKUP.ref = root;
			Mesh mesh = MESHES.get(LOOKUP);
			LOOKUP.ref = null;
			if (mesh == null) {
				mesh = build(root);
				MESHES.put(new IdentityKey(root), mesh);
				built++;
			}
			if (mesh == UNSUPPORTED || texels + mesh.stride > MAX_TEXELS) {
				return reject(mesh == UNSUPPORTED ? 4 : 5);
			}
			if (data.length < (texels + mesh.stride) * 4) {
				data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, (texels + mesh.stride) * 4));
			}
			int at = texels * 4;
			int light = command.lightCoords();
			int overlay = command.overlayCoords();
			int c = command.tintedColor();
			float[] d = data;
			d[at] = light & 0xFFFF;
			d[at + 1] = light >>> 16;
			d[at + 2] = overlay & 0xFFFF;
			d[at + 3] = overlay >>> 16;
			d[at + 4] = (c >> 16 & 0xFF) / 255f;
			d[at + 5] = (c >> 8 & 0xFF) / 255f;
			d[at + 6] = (c & 0xFF) / 255f;
			d[at + 7] = (c >>> 24) / 255f;
			var sprite = command.sprite();
			if (sprite != null) {
				// TextureAtlasSprite.wrap: u -> u0 + (u1 - u0) * u
				d[at + 8] = sprite.getU1() - sprite.getU0();
				d[at + 9] = sprite.getV1() - sprite.getV0();
				d[at + 10] = sprite.getU0();
				d[at + 11] = sprite.getV0();
			} else {
				d[at + 8] = 1f;
				d[at + 9] = 1f;
				d[at + 10] = 0f;
				d[at + 11] = 0f;
			}
			var p = command.pose().pose();
			net.veloclient.velo.client.util.PartPose.root(STACK, 0, p);
			depth = 0;
			mirrored = false;
			walkLimit = mesh.partCount;
			int parts = walk(root, at + HEADER * 4, 0, true);
			if (parts != mesh.partCount || mirrored) {
				return reject(6);
			}
			if (count == iMesh.length) {
				int n = count * 2;
				iMesh = java.util.Arrays.copyOf(iMesh, n);
				iKind = java.util.Arrays.copyOf(iKind, n);
				iTexel = java.util.Arrays.copyOf(iTexel, n);
				iDist = java.util.Arrays.copyOf(iDist, n);
			}
			iMesh[count] = mesh;
			iKind[count] = kind;
			iTexel[count] = texels;
			iDist[count] = p.m30() * p.m30() + p.m31() * p.m31() + p.m32() * p.m32();
			count++;
			texels += mesh.stride;
			statRecorded++;
			return true;
		} catch (Throwable t) {
			fail(t);
			return false;
		}
	}

	// ModelPart.render's walk (see 26.2): three rows per part at {@code base + index * 12}, zero = not drawn.
	private static int walk(net.minecraft.client.model.geom.ModelPart part, int base, int index, boolean parentEntered) {
		var access = (net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part;
		var cubes = access.velo$cubes();
		var children = access.velo$children();
		int my = index++;
		boolean enter = parentEntered && part.visible && (!cubes.isEmpty() || !children.isEmpty());
		if (enter && (ESSENTIAL_EXTRA != null || SKIN_LAYERS_MESH != null) && drawnByAMod(part)) {
			mirrored = true; // only vanilla's walk draws what the mod put on this part: the model goes vanilla's way
			enter = false;
		}
		int o = base + my * 12;
		if (my >= walkLimit) {
			mirrored = true;
		} else if (enter) {
			// ModelPart.translateAndRotate on the pose alone: translate, ZYX rotation, scale
			int to = ++depth * 12;
			net.veloclient.velo.client.util.PartPose.child(STACK, to - 12, to, part.x / 16f, part.y / 16f, part.z / 16f,
					part.xRot, part.yRot, part.zRot, part.xScale, part.yScale, part.zScale);
			// only a scale can turn faces inside out; the root answers for the pose the model got
			if ((depth == 1 || part.xScale != 1f || part.yScale != 1f || part.zScale != 1f)
					&& net.veloclient.velo.client.util.PartPose.mirrored(STACK, to)) {
				mirrored = true;
			}
			if (!part.skipDraw) {
				System.arraycopy(STACK, to, data, o, 12);
			} else {
				java.util.Arrays.fill(data, o, o + 12, 0f);
			}
		} else {
			java.util.Arrays.fill(data, o, o + 12, 0f);
		}
		for (var child : children.values()) {
			index = walk(child, base, index, enter);
		}
		if (enter && my < walkLimit) {
			depth--;
		}
		return index;
	}

	private static void numberParts(net.minecraft.client.model.geom.ModelPart part, java.util.List<net.minecraft.client.model.geom.ModelPart> out) {
		out.add(part);
		for (var child : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$children().values()) {
			numberParts(child, out);
		}
	}

	// Sodium writes a cube's face normals from a cache it keys by the pose's normal matrix, and that cache starts out keyed
	// to the identity matrix with nothing computed: the identity meshes below would get zero normals (lit like ambient
	// only) if the first cubes Sodium ever writes are ours. One cube written with another normal matrix first (into a
	// scratch buffer) makes the identity normals really computed. Without Sodium it's one wasted cube.
	private static void primeNormals(java.util.List<net.minecraft.client.model.geom.ModelPart> parts, com.mojang.blaze3d.vertex.PoseStack.Pose identity) {
		for (var part : parts) {
			var cubes = ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes();
			if (!cubes.isEmpty()) {
				var primer = new com.mojang.blaze3d.vertex.PoseStack();
				primer.last().normal().rotateX(1f);
				var scratch = new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096);
				try {
					var b = new com.mojang.blaze3d.vertex.BufferBuilder(scratch, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
					cubes.get(0).compile(primer.last(), b, 0, 0, -1);
					try (var done = b.build()) {
						// thrown away
					}
				} finally {
					scratch.close();
				}
				return;
			}
		}
	}

	private static Mesh build(net.minecraft.client.model.geom.ModelPart root) {
		java.util.List<net.minecraft.client.model.geom.ModelPart> parts = new java.util.ArrayList<>();
		numberParts(root, parts);
		if (parts.size() > MAX_PARTS || parts.isEmpty()) {
			return UNSUPPORTED;
		}
		int cubes = 0;
		for (var part : parts) {
			if (part.getClass() != net.minecraft.client.model.geom.ModelPart.class) {
				return UNSUPPORTED; // a mod's own part type may draw differently
			}
			cubes += ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) part).velo$cubes().size();
		}
		int stride = HEADER + parts.size() * 3;
		if (cubes == 0 || stride > WINDOW) {
			return UNSUPPORTED;
		}
		var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(cubes * 6 * 4 * STRIDE + 256);
		try {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
					com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var identity = new com.mojang.blaze3d.vertex.PoseStack().last();
			primeNormals(parts, identity);
			for (int i = 0; i < parts.size(); i++) {
				for (var cube : ((net.veloclient.velo.client.mixin.TurboEntityPartAccessor) (Object) parts.get(i)).velo$cubes()) {
					// the overlay slot carries (part, stride); light, overlay and tint come from the instance data
					cube.compile(identity, builder, 0, i | stride << 16, -1);
				}
			}
			try (var done = builder.build()) {
				if (done == null) {
					return UNSUPPORTED;
				}
				java.nio.ByteBuffer vb = done.vertexBuffer();
				int vertices = vb.remaining() / STRIDE;
				if (vertices % 4 != 0 || vertices == 0) {
					return UNSUPPORTED;
				}
				Mesh mesh = new Mesh();
				mesh.quadCount = vertices / 4;
				mesh.partCount = parts.size();
				mesh.stride = stride;
				mesh.id = nextMeshId++;
				mesh.centres = new float[mesh.quadCount * 3];
				mesh.quadPart = new int[mesh.quadCount];
				int base = vb.position();
				for (int v = 0; v < vertices; v++) {
					if ((vb.getInt(base + v * STRIDE + 32) & 0xFFFFFF) == 0) {
						return UNSUPPORTED; // no normal written: vanilla draws it (lit like a part facing nowhere otherwise)
					}
				}
				for (int q = 0; q < mesh.quadCount; q++) {
					float cx = 0f, cy = 0f, cz = 0f;
					for (int v = 0; v < 4; v++) {
						int at = base + (q * 4 + v) * STRIDE;
						cx += vb.getFloat(at);
						cy += vb.getFloat(at + 4);
						cz += vb.getFloat(at + 8);
					}
					mesh.centres[q * 3] = cx / 4f;
					mesh.centres[q * 3 + 1] = cy / 4f;
					mesh.centres[q * 3 + 2] = cz / 4f;
					mesh.quadPart[q] = vb.getShort(base + q * 4 * STRIDE + 24) & 0xFFFF;
				}
				mesh.vertices = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo GPU entity mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, vb);
				return mesh;
			}
		} finally {
			bytes.close();
		}
	}

	// ---------------------------------------------------------------- render types -> twin pipelines

	private static final net.minecraft.resources.Identifier ENTITY_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/entity");
	private static final net.minecraft.resources.Identifier GLINT_VSH = net.minecraft.resources.Identifier.withDefaultNamespace("core/glint");

	private static Kind kind(net.minecraft.client.renderer.rendertype.RenderType layer) {
		var vanilla = layer.pipeline();
		if (layer.isOutline() || layer.mode() != com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS) {
			return noKind(layer, "outline / draw mode");
		}
		boolean glint = GLINT_VSH.equals(vanilla.getVertexShader());
		if (!glint && !(ENTITY_VSH.equals(vanilla.getVertexShader())
				&& layer.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)) {
			return noKind(layer, "shader " + vanilla.getVertexShader() + " / format " + vanilla.getVertexFormat());
		}
		var twin = TWINS.get(vanilla);
		if (twin == null) {
			twin = twin(vanilla, glint);
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
			if (compiled == null || !compiled.isValid()) {
				throw new IllegalStateException("Velo GPU entity pipeline for " + vanilla.getLocation() + " doesn't compile");
			}
			TWINS.put(vanilla, twin);
		}
		Kind k = new Kind();
		k.twin = twin;
		k.layer = layer;
		k.blended = layer.hasBlending();
		k.sorted = layer.sortOnUpload();
		k.equalDepth = vanilla.getDepthStencilState() != null && vanilla.getDepthStencilState().depthTest() == com.mojang.blaze3d.platform.CompareOp.EQUAL;
		k.id = nextKindId++;
		return k;
	}

	private static Kind noKind(net.minecraft.client.renderer.rendertype.RenderType layer, String why) {
		if (PROFILE) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} stays vanilla ({})", layer, why);
		}
		return NO_KIND;
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v, boolean glint) {
		var loc = v.getLocation();
		var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/gpu_entity/" + loc.getNamespace() + "/" + loc.getPath()))
				.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/entity_gpu_261"))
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
		if (glint) {
			b.withShaderDefine("VELO_GLINT");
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

	// ---------------------------------------------------------------- drawing

	private static final class Draw {
		Kind kind;
		Mesh mesh;
		int base;          // first vec4 in the instance buffer (aligned)
		int instances;
		int firstIndex;    // sorted draws: into the sorted index buffer; -1 = sequential quads
	}

	private static final java.util.ArrayList<Draw> OPAQUE = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Draw> BLENDED = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final com.mojang.blaze3d.buffers.GpuBuffer[][] RING_BUFFERS = new com.mojang.blaze3d.buffers.GpuBuffer[RING][2];
	private static int ringAt;
	private static com.mojang.blaze3d.buffers.GpuBuffer instanceBuffer;
	private static com.mojang.blaze3d.buffers.GpuBuffer sortedIndices;
	private static java.nio.ByteBuffer instanceBytes;
	private static java.nio.ByteBuffer indexBytes;
	private static float[] ordered = new float[1 << 16];
	private static long[] keys = new long[256];
	private static int[] order = new int[1024];
	private static int[] spare = new int[1024];
	private static int[] bits = new int[1024];
	private static int[] sortedIdx = new int[64];
	private static final int[] COUNT = new int[2048];
	private static com.mojang.blaze3d.buffers.GpuBuffer sequential;
	private static com.mojang.blaze3d.vertex.VertexFormat.IndexType sequentialType;
	private static int alignTexels;

	// A feature phase is done: draw what it recorded, then start empty.
	public static void flushAll() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (count > 0 && !failed) {
			try {
				prepareFrame();
				long started = PROFILE ? System.nanoTime() : 0L;
				drawList(OPAQUE);
				drawList(BLENDED);
				if (PROFILE) {
					statDrawNs += System.nanoTime() - started;
				}
			} catch (Throwable t) {
				fail(t);
			}
		}
		if (PROFILE && count > 0) {
			statFrames++;
			statInstances += count;
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU entities: {} instances / {} draws per frame, {} meshes ({} new), failed {}, upload {} us, draw {} us per frame",
						statInstances / Math.max(1, statFrames), statDraws / Math.max(1, statFrames), MESHES.size(), built, failed,
						statUploadNs / 1000 / Math.max(1, statFrames), statDrawNs / 1000 / Math.max(1, statFrames));
				statFrames = 0;
				statInstances = 0;
				statDraws = 0;
				statUploadNs = 0;
				statDrawNs = 0;
				built = 0;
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
		for (Draw d : OPAQUE) {
			recycle(d);
		}
		for (Draw d : BLENDED) {
			recycle(d);
		}
		OPAQUE.clear();
		BLENDED.clear();
		java.util.Arrays.fill(iMesh, 0, count, null);
		java.util.Arrays.fill(iKind, 0, count, null);
		count = 0;
		texels = 0;
	}

	private static void recycle(Draw d) {
		d.kind = null;
		d.mesh = null;
		if (SPARE.size() < 1024) {
			SPARE.add(d);
		}
	}

	private static Draw draw() {
		Draw d = SPARE.poll();
		return d != null ? d : new Draw();
	}

	// the next free vec4 at the uniform offset alignment
	private static int alignUp(int texel) {
		return (texel + alignTexels - 1) / alignTexels * alignTexels;
	}

	// Batches (same mesh + layer, unsorted; at most one 64 KiB window each) become one instanced draw; sorted (translucent)
	// instances one draw each, far to near. Every upload and every DynamicTransforms write happens here, before any pass.
	private static void prepareFrame() {
		long started = PROFILE ? System.nanoTime() : 0L;
		frameNo++;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (alignTexels == 0) {
			alignTexels = Math.max(1, Math.max(16, device.getUniformOffsetAlignment()) / 16);
		}
		RING_BUFFERS[ringAt][0] = instanceBuffer;
		RING_BUFFERS[ringAt][1] = sortedIndices;
		ringAt = (ringAt + 1) % RING;
		instanceBuffer = RING_BUFFERS[ringAt][0];
		sortedIndices = RING_BUFFERS[ringAt][1];
		if (keys.length < count) {
			keys = new long[count * 2];
		}
		// worst case: every instance its own aligned draw
		int room = texels + (count + 1) * alignTexels;
		if (ordered.length < room * 4) {
			ordered = new float[Math.max(ordered.length * 2, room * 4)];
		}
		int sortedCount = 0;
		int plain = 0;
		for (int i = 0; i < count; i++) {
			Kind k = iKind[i];
			if (k.sorted) {
				sortedCount++;
			} else {
				// decals (EQUAL depth) after every base; then kind, mesh, record order
				keys[plain++] = (k.equalDepth ? 1L : 0L) << 62 | (long) k.id << 42 | (long) iMesh[i].id << 21 | i;
			}
		}
		java.util.Arrays.sort(keys, 0, plain);
		int cursor = 0;
		int maxQuads = 0;
		Draw current = null;
		long currentKey = -1;
		for (int k = 0; k < plain; k++) {
			int i = (int) (keys[k] & 0x1FFFFF);
			long key = keys[k] >>> 21;
			Mesh mesh = iMesh[i];
			if (current == null || key != currentKey || current.instances >= MAX_INSTANCES || (current.instances + 1) * mesh.stride > WINDOW) {
				cursor = alignUp(cursor);
				current = draw();
				current.kind = iKind[i];
				current.mesh = mesh;
				current.base = cursor;
				current.instances = 0;
				current.firstIndex = -1;
				(current.kind.blended ? BLENDED : OPAQUE).add(current);
				currentKey = key;
				maxQuads = Math.max(maxQuads, mesh.quadCount);
			}
			System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
			cursor += mesh.stride;
			current.instances++;
		}
		if (sortedCount > 0) {
			if (sortedIdx.length < sortedCount) {
				sortedIdx = new int[sortedCount * 2];
			}
			int[] idx = sortedIdx;
			int n = 0;
			for (int i = 0; i < count; i++) {
				if (iKind[i].sorted) {
					idx[n++] = i;
				}
			}
			// far to near (insertion sort, stable: equal distances keep record order)
			for (int a = 1; a < n; a++) {
				int v = idx[a];
				float dv = iDist[v];
				int b = a - 1;
				while (b >= 0 && iDist[idx[b]] < dv) {
					idx[b + 1] = idx[b];
					b--;
				}
				idx[b + 1] = v;
			}
			int totalQuads = 0;
			for (int a = 0; a < n; a++) {
				totalQuads += iMesh[idx[a]].quadCount;
			}
			long bytes = (long) totalQuads * 6 * 4;
			if (indexBytes == null || indexBytes.capacity() < bytes) {
				if (indexBytes != null) {
					org.lwjgl.system.MemoryUtil.memFree(indexBytes);
				}
				indexBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, bytes * 2));
			}
			indexBytes.clear();
			warmBegin();
			int written = 0;
			for (int a = 0; a < n; a++) {
				int i = idx[a];
				Mesh mesh = iMesh[i];
				cursor = alignUp(cursor);
				Draw d = draw();
				d.kind = iKind[i];
				d.mesh = mesh;
				d.base = cursor;
				d.instances = 1;
				d.firstIndex = written;
				(d.kind.blended ? BLENDED : OPAQUE).add(d);
				System.arraycopy(data, iTexel[i] * 4, ordered, cursor * 4, mesh.stride * 4);
				writeSortedQuads(mesh, iTexel[i] * 4 + HEADER * 4, iDist[i]);
				written += mesh.quadCount * 6;
				cursor += mesh.stride;
			}
			indexBytes.flip();
			if (sortedIndices == null || sortedIndices.size() < bytes) {
				if (sortedIndices != null) {
					sortedIndices.close();
				}
				sortedIndices = device.createBuffer(() -> "Velo GPU entity sorted quads", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_INDEX
						| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(64 * 1024, Long.highestOneBit(Math.max(1, bytes - 1)) << 1));
			}
			device.createCommandEncoder().writeToBuffer(sortedIndices.slice(0, indexBytes.remaining()), indexBytes);
		}
		// instance data: every draw binds a whole 64 KiB window from its base, so the buffer has a window of room at the end
		long instBytes = (long) cursor * 16;
		long need = instBytes + WINDOW * 16L;
		if (instanceBuffer == null || instanceBuffer.size() < need) {
			if (instanceBuffer != null) {
				instanceBuffer.close();
			}
			instanceBuffer = device.createBuffer(() -> "Velo GPU entity instances", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM
					| com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, Math.max(256 * 1024, Long.highestOneBit(Math.max(1, need - 1)) << 1));
		}
		if (instanceBytes == null || instanceBytes.capacity() < instBytes) {
			if (instanceBytes != null) {
				org.lwjgl.system.MemoryUtil.memFree(instanceBytes);
			}
			instanceBytes = org.lwjgl.system.MemoryUtil.memAlloc((int) Math.max(64 * 1024, instBytes * 2));
		}
		instanceBytes.clear();
		instanceBytes.asFloatBuffer().put(ordered, 0, cursor * 4);
		instanceBytes.limit((int) instBytes);
		device.createCommandEncoder().writeToBuffer(instanceBuffer.slice(0, instBytes), instanceBytes);
		// each type's DynamicTransforms (its layering and texture matrix, like RenderType.draw writes them), textures and target
		for (var list : java.util.List.of(OPAQUE, BLENDED)) {
			for (Draw d : list) {
				Kind k = d.kind;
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
		}
		if (maxQuads > 0) {
			var seq = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
			sequential = seq.getBuffer(maxQuads * 6); // grown here, outside any pass
			sequentialType = seq.type();
		}
		if (PROFILE) {
			statUploadNs += System.nanoTime() - started;
		}
	}

	// Warm start for the per-quad sort: last frame's quad order of the instance with the same mesh at the closest camera
	// distance. A player turns or walks only a little from one frame to the next, so the insertion sort then moves
	// almost nothing instead of ~n^2/4 quads. It is only the starting order - the sort still runs over this frame's
	// distances - so a wrong match costs time, never correctness. -Dvelo.noWarmSort=true turns it off.
	private static final boolean WARM_SORT = !Boolean.getBoolean("velo.noWarmSort");
	private static final boolean PROFILE_SORT = Boolean.getBoolean("velo.renderProfile");
	private static final boolean WARM_AB = net.veloclient.velo.client.util.PerfAB.listed("warmsort");
	private static Mesh[] warmMesh = new Mesh[64];
	private static Mesh[] warmMeshPrev = new Mesh[64];
	private static float[] warmDist = new float[64];
	private static float[] warmDistPrev = new float[64];
	private static int[] warmAt = new int[64];
	private static int[] warmAtPrev = new int[64];
	private static int[] warmOrders = new int[8192];
	private static int[] warmOrdersPrev = new int[8192];
	private static int warmN;
	private static int warmNPrev;
	private static int warmUsed;
	// Camera-local reuse (same idea as the held meshes' sort reuse): an instance whose part matrices are still within a
	// tolerance of the ones its order was last really sorted for keeps that order - no distances, no sort. The reference
	// snapshot is carried forward unchanged while reused, so drift can never add up. -Dvelo.noSortReuse=true turns it off.
	private static final boolean REUSE_SORT = !Boolean.getBoolean("velo.noSortReuse");
	private static final float REUSE_TRANS = 0.002f;
	private static final float REUSE_TRANS_RATIO = 0.03f;
	private static final float REUSE_ROT = 0.03f;
	private static float[] warmParts = new float[8192];
	private static float[] warmPartsPrev = new float[8192];
	private static int[] warmPAt = new int[64];
	private static int[] warmPAtPrev = new int[64];
	private static int warmPartsUsed;
	public static int statSortReused;
	public static int statSorted;
	public static int statNoBest, statBig, statRot, statTrans;

	// this frame's sorted instances become the next frame's starting orders
	// the sorted instances of every flush of a frame are kept together: a frame can flush several times (one per feature
	// phase), and the next frame's instance is then found whichever phase it was in
	private static int warmFrame = -2;

	private static void warmBegin() {
		int realFrame = net.veloclient.velo.client.util.PosePool.frame();
		if (realFrame >= 0 && realFrame == warmFrame) {
			return;
		}
		warmFrame = realFrame;
		Mesh[] mm = warmMeshPrev;
		warmMeshPrev = warmMesh;
		warmMesh = mm;
		java.util.Arrays.fill(warmMesh, 0, Math.min(warmNPrev, warmMesh.length), null);
		float[] dd = warmDistPrev;
		warmDistPrev = warmDist;
		warmDist = dd;
		int[] aa = warmAtPrev;
		warmAtPrev = warmAt;
		warmAt = aa;
		int[] oo = warmOrdersPrev;
		warmOrdersPrev = warmOrders;
		warmOrders = oo;
		float[] pp = warmPartsPrev;
		warmPartsPrev = warmParts;
		warmParts = pp;
		int[] pa = warmPAtPrev;
		warmPAtPrev = warmPAt;
		warmPAt = pa;
		warmPartsUsed = 0;
		warmNPrev = warmN;
		warmN = 0;
		warmUsed = 0;
	}

	private static void writeSortedQuads(Mesh m, int partsAt, float dist) {
		int q = m.quadCount;
		if (order.length < q) {
			order = new int[q * 2];
			spare = new int[q * 2];
			bits = new int[q * 2];
		}
		// the insertion sort (<= 256 quads) is the one that profits from a good start; the radix sort ignores it
		boolean warm = WARM_SORT && q <= 256 && !(WARM_AB && net.veloclient.velo.client.util.PerfAB.offPhase);
		int from = -1;
		int bestJ = -1;
		if (warm) {
			float best = Float.MAX_VALUE;
			for (int j = 0; j < warmNPrev; j++) {
				if (warmMeshPrev[j] == m) {
					float dd = Math.abs(warmDistPrev[j] - dist);
					if (dd < best) {
						best = dd;
						from = warmAtPrev[j];
						bestJ = j;
					}
				}
			}
		}
		float[] p = data;
		int pc = m.partCount;
		boolean reused = false;
		if (PROFILE_SORT) {
			if (q > 256) {
				statBig++;
			} else if (bestJ < 0) {
				statNoBest++;
			}
		}
		if (bestJ >= 0 && REUSE_SORT && pc > 0) {
			int sa = warmPAtPrev[bestJ];
			float tolT = Math.max(REUSE_TRANS, REUSE_TRANS_RATIO * (float) Math.sqrt(dist));
			float[] ref = warmPartsPrev;
			reused = true;
			scan:
			for (int part = 0; part < pc; part++) {
				int o = partsAt + part * 12;
				int r = sa + part * 12;
				for (int k = 0; k < 12; k++) {
					float lim = (k & 3) == 3 ? tolT : REUSE_ROT;
					float d = p[o + k] - ref[r + k];
					if (!(d <= lim && d >= -lim)) {
						if (PROFILE_SORT) {
							if ((k & 3) == 3) {
								statTrans++;
							} else {
								statRot++;
							}
						}
						reused = false;
						break scan;
					}
				}
			}
		}
		if (reused) {
			System.arraycopy(warmOrdersPrev, from, order, 0, q);
		}
		for (int i = 0; i < q && !reused; i++) {
			int o = partsAt + m.quadPart[i] * 12;
			float x = m.centres[i * 3], y = m.centres[i * 3 + 1], z = m.centres[i * 3 + 2];
			float wx = p[o] * x + p[o + 1] * y + p[o + 2] * z + p[o + 3];
			float wy = p[o + 4] * x + p[o + 5] * y + p[o + 6] * z + p[o + 7];
			float wz = p[o + 8] * x + p[o + 9] * y + p[o + 10] * z + p[o + 11];
			bits[i] = Float.floatToRawIntBits(wx * wx + wy * wy + wz * wz);
			order[i] = i;
		}
		if (!reused) {
			if (from >= 0) {
				System.arraycopy(warmOrdersPrev, from, order, 0, q);
			}
			radixSort(q);
		}
		if (PROFILE_SORT) {
			if (reused) {
				statSortReused++;
			} else {
				statSorted++;
			}
			if (((statSortReused + statSorted) & 0x3FFF) == 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo model sort reuse: {} reused, {} sorted (>256 quads {}, no previous {}, moved {} / turned {})", statSortReused, statSorted, statBig, statNoBest, statTrans, statRot);
			}
		}
		if (warm) {
			if (warmN == warmMesh.length) {
				int n = warmN * 2;
				warmMesh = java.util.Arrays.copyOf(warmMesh, n);
				warmDist = java.util.Arrays.copyOf(warmDist, n);
				warmAt = java.util.Arrays.copyOf(warmAt, n);
				warmPAt = java.util.Arrays.copyOf(warmPAt, n);
			}
			if (warmPartsUsed + 12 * pc > warmParts.length) {
				warmParts = java.util.Arrays.copyOf(warmParts, Math.max(warmParts.length * 2, warmPartsUsed + 12 * pc));
			}
			warmPAt[warmN] = warmPartsUsed;
			if (reused) {
				System.arraycopy(warmPartsPrev, warmPAtPrev[bestJ], warmParts, warmPartsUsed, 12 * pc);
			} else {
				System.arraycopy(p, partsAt, warmParts, warmPartsUsed, 12 * pc);
			}
			warmPartsUsed += 12 * pc;
			if (warmUsed + q > warmOrders.length) {
				warmOrders = java.util.Arrays.copyOf(warmOrders, Math.max(warmOrders.length * 2, warmUsed + q));
			}
			warmMesh[warmN] = m;
			warmDist[warmN] = dist;
			warmAt[warmN] = warmUsed;
			System.arraycopy(order, 0, warmOrders, warmUsed, q);
			warmUsed += q;
			warmN++;
		}
		for (int i = q - 1; i >= 0; i--) {
			int v = order[i] * 4;
			indexBytes.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
		}
	}

	private static void drawList(java.util.ArrayList<Draw> list) {
		if (list.isEmpty()) {
			return;
		}
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Kind bound = null;
		com.mojang.blaze3d.buffers.GpuBuffer indices = null;
		try {
			for (Draw d : list) {
				Kind k = d.kind;
				var target = k.target;
				if (pass == null || target != passTarget) {
					if (pass != null) {
						pass.close();
					}
					pass = encoder.createRenderPass(() -> "Velo GPU entities", target.getColorTextureView(), java.util.OptionalInt.empty(),
							target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
					com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
					if (scissor.enabled()) {
						pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
					}
					passTarget = target;
					bound = null;
					indices = null;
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
				var want = d.firstIndex < 0 ? sequential : sortedIndices;
				if (indices != want) {
					pass.setIndexBuffer(want, d.firstIndex < 0 ? sequentialType : com.mojang.blaze3d.vertex.VertexFormat.IndexType.INT);
					indices = want;
				}
				pass.drawIndexed(0, Math.max(0, d.firstIndex), d.mesh.quadCount * 6, d.instances);
				statDraws++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	private static void radixSort(int n) {
		if (n <= 256) {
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
		if (from != order) {
			System.arraycopy(from, 0, order, 0, n);
		}
	}

	// A resource pack with its own entity shaders keeps vanilla's path (the twins bring their own vertex shader).
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/entity.vsh", "shaders/core/entity.fsh", "shaders/core/glint.vsh", "shaders/core/glint.fsh",
					"shaders/include/light.glsl", "shaders/include/fog.glsl"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] GPU entities: a pack replaces the entity shaders - entities stay on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Resource reload: shaders/packs may have changed, meshes are rebuilt on demand.
	public static void clear() {
		reset();
		for (Mesh mesh : MESHES.values()) {
			if (mesh != null && mesh.vertices != null) {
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
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("entities", t);
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] GPU entities failed - back to the normal path for this session", t);
		}
	}
	*///?} else {
	/*public static boolean active() {
		return false;
	}

	public static void clear() {
	}
	*///?}
}
