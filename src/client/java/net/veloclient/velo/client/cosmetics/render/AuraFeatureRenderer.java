package net.veloclient.velo.client.cosmetics.render;

import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.aura.AuraManager;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Draws equipped auras ({@link AuraEffects}) around players: your own, and other Velo Client
 * players' (their choice comes with the online list). Everything is glowing quads with the
 * {@code eyes} render type (full-bright, translucent, no depth writes) using one small atlas: a
 * soft glow, a four-pointed star and a beam profile. Glows are three crossed quads, so they look
 * round from any angle - no camera needed, which also makes them work in the GUI's 3D previews.
 *
 * <p>The feature renderer's space is the body's (turned with the body, upside down, 1.501 blocks
 * up); {@link #toWorld} undoes that so the aura is drawn in world directions around the feet and
 * doesn't spin when you turn.
 */
//? if <26.1 {
public final class AuraFeatureRenderer extends net.minecraft.client.render.entity.feature.FeatureRenderer<
		net.minecraft.client.render.entity.state.PlayerEntityRenderState, net.minecraft.client.render.entity.model.PlayerEntityModel> {
//?} else {
/*public final class AuraFeatureRenderer extends net.minecraft.client.renderer.entity.layers.RenderLayer<
		net.minecraft.client.renderer.entity.state.AvatarRenderState, net.minecraft.client.model.player.PlayerModel> {
*///?}

	/** Full brightness (block and sky light 15). */
	private static final int LIGHT = 0xF000F0;

	/** Geometry for one player: x y z u v color per vertex, 4 vertices per quad - every quad both ways round (the render type culls). */
	static final class Mesh implements AuraEffects.Out {
		float[] data = new float[6 * 4 * 1024];
		int size;
		/** Unit x/z direction from the player towards the viewer, for {@link AuraEffects#FACING} sprites. */
		float faceX;
		float faceZ = 1;
		/**
		 * Rise per block towards +z for things lying flat (tan of the tilt). 0 in the world; GUI previews look at the
		 * player dead level, which showed a halo or a ground ring only as a line or from below - there they lean
		 * towards the viewer so their top shows.
		 */
		float flatTilt;
		/** Where the viewer is, in the aura's space (blocks from the feet): decides which sides of a box show ({@link AuraEffects#ONE_SIDED}). */
		float camX;
		float camY = 1.6f;
		float camZ = 4;

		/** Empties the mesh for reuse (keeps its buffer, so building a frame allocates nothing). */
		Mesh reset() {
			size = 0;
			return this;
		}

		void vertex(float x, float y, float z, float u, float v, int color) {
			if (size + 6 > data.length) {
				data = java.util.Arrays.copyOf(data, data.length * 2);
			}
			data[size++] = x;
			data[size++] = y;
			data[size++] = z;
			data[size++] = u;
			data[size++] = v;
			data[size++] = Float.intBitsToFloat(color);
		}

		/** Full colour, faded by alpha (the eyes render type blends translucently; the atlas is white with soft alpha). */
		private static int color(int rgb, float alpha) {
			int a = Math.round(Math.max(0, Math.min(1, alpha)) * 255);
			return (a << 24) | (rgb & 0xFFFFFF);
		}

		/** Half a texel, so linear filtering never reaches into the neighbouring cell. */
		private static final float INSET_U = 0.5f / (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS);
		private static final float INSET_V = 0.5f / (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS);

		/** A quad from 4 corners (x y z each) showing atlas {@code cell} (8 x 4 grid), seen from both sides. */
		private void quad(float[] c, int cell, int color) {
			quad(c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], c[9], c[10], c[11], cell, color);
		}

		private void quad(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3,
				int cell, int color) {
			if (size + 48 > data.length) {
				data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, size + 48));
			}
			// (pixel-art cells are sub-cells with their own size: AuraEffects.cellX / cellY / cellSize)
			float u0 = AuraEffects.cellX(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS) + INSET_U;
			float v0 = AuraEffects.cellY(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS) + INSET_V;
			float u1 = u0 + AuraEffects.cellSize(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_COLUMNS) - 2 * INSET_U;
			float v1 = v0 + AuraEffects.cellSize(cell) / (float) (AuraEffects.ATLAS_CELL * AuraEffects.ATLAS_ROWS) - 2 * INSET_V;
			vertex(x0, y0, z0, u0, v0, color);
			vertex(x1, y1, z1, u0, v1, color);
			vertex(x2, y2, z2, u1, v1, color);
			vertex(x3, y3, z3, u1, v0, color);
			vertex(x3, y3, z3, u1, v0, color);
			vertex(x2, y2, z2, u1, v1, color);
			vertex(x1, y1, z1, u0, v1, color);
			vertex(x0, y0, z0, u0, v0, color);
		}

		@Override
		public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape) {
			sprite(x, y, z, size, rgb, alpha, shape, 0);
		}

		@Override
		public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape, float rot) {
			if (alpha <= 0.01f || size <= 0.001f) {
				return;
			}
			int color = color(rgb, alpha);
			int cell = AuraEffects.cell(shape);
			// Corner offsets turned by rot: (-h, +h) top-left, (-h, -h) bottom-left, (+h, -h), (+h, +h).
			float c = (float) Math.cos(rot) * size;
			float s = (float) Math.sin(rot) * size;
			float ax = -c - s;
			float ay = -s + c;
			float bx = -c + s;
			float by = -s - c;
			if (AuraEffects.facing(shape)) {
				// One upright quad square to the viewer; its right edge along the viewer's right (faceZ, -faceX).
				float rx = faceZ;
				float rz = -faceX;
				quad(x + rx * ax, y + ay, z + rz * ax, x + rx * bx, y + by, z + rz * bx, x - rx * ax, y - ay, z - rz * ax, x - rx * bx, y - by, z - rz * bx,
						cell, color);
				return;
			}
			// Upright quads: v = 0 at the top of the cell.
			if (AuraEffects.upright(shape)) {
				quad(x + ax, y + ay, z, x + bx, y + by, z, x - ax, y - ay, z, x - bx, y - by, z, cell, color);
				quad(x, y + ay, z + ax, x, y + by, z + bx, x, y - ay, z - ax, x, y - by, z - bx, cell, color);
			}
			// Ground plane: the cell's top towards -z, turned by rot.
			if (AuraEffects.flat(shape)) {
				float t = flatTilt;
				quad(x + ax, y - ay * t, z - ay, x + bx, y - by * t, z - by, x - ax, y + ay * t, z + ay, x - bx, y + by * t, z + by, cell, color);
			}
		}

		@Override
		public void quad(float[] c, int cell, int rgb, float alpha) {
			if (alpha <= 0.01f) {
				return;
			}
			if ((cell & AuraEffects.ONE_SIDED) != 0) {
				// A side of a box: only when the viewer is in front of it (normal = down the left edge x along the top edge).
				float ex = c[3] - c[0], ey = c[4] - c[1], ez = c[5] - c[2];
				float fx = c[9] - c[0], fy = c[10] - c[1], fz = c[11] - c[2];
				float nx = ey * fz - ez * fy, ny = ez * fx - ex * fz, nz = ex * fy - ey * fx;
				if (nx * (camX - (c[0] + c[6]) / 2) + ny * (camY - (c[1] + c[7]) / 2) + nz * (camZ - (c[2] + c[8]) / 2) <= 0) {
					return;
				}
				cell &= 0xFFFF;
			}
			quad(c, cell, color(rgb, alpha));
		}

		@Override
		public void panel(float x, float y, float z, float w, float h, float nx, float nz, int cell, int rgb, float alpha) {
			if (alpha <= 0.01f) {
				return;
			}
			// Tangent to the ring (left to right seen from outside).
			float tx = -nz * w / 2;
			float tz = nx * w / 2;
			quad(x + tx, y + h / 2, z + tz, x + tx, y - h / 2, z + tz, x - tx, y - h / 2, z - tz, x - tx, y + h / 2, z - tz, cell, color(rgb, alpha));
		}

		@Override
		public void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha) {
			if (alpha <= 0.01f) {
				return;
			}
			Vector3f d = new Vector3f(x2 - x1, y2 - y1, z2 - z1);
			if (d.lengthSquared() < 1e-8f) {
				return;
			}
			Vector3f n1 = new Vector3f(d).cross(0, 1, 0);
			if (n1.lengthSquared() < 1e-6f) {
				n1.set(1, 0, 0);
			}
			n1.normalize(width / 2);
			Vector3f n2 = new Vector3f(d).cross(n1).normalize(width / 2);
			int color = color(rgb, alpha);
			for (Vector3f n : new Vector3f[] {n1, n2}) {
				// The beam cell's soft profile runs across u.
				quad(new float[] {x1 - n.x, y1 - n.y, z1 - n.z, x2 - n.x, y2 - n.y, z2 - n.z, x2 + n.x, y2 + n.y, z2 + n.z, x1 + n.x, y1 + n.y, z1 + n.z},
						2, color);
			}
		}
	}

	/** Scratch mesh for {@link #geometry} (render thread only): its buffer is reused instead of 96 KB per player per frame. */
	private static final Mesh SCRATCH = new Mesh();

	/**
	 * Points {@link AuraEffects#FACING} sprites at the viewer, from the pose after {@link #toWorld} (whose space is world
	 * directions at the feet). In the world that pose holds no camera turn, only the feet's offset from the camera; a GUI
	 * preview's pose is scaled up to pixels, and there the player is turned with bodyYaw 180 = facing the screen, so the
	 * viewer is always on the -z side.
	 */
	private static void aim(Matrix4f pose) {
		float scale = (float) Math.sqrt(pose.m00() * pose.m00() + pose.m01() * pose.m01() + pose.m02() * pose.m02());
		if (scale > 4) {
			SCRATCH.faceX = 0;
			SCRATCH.faceZ = -1;
			// The viewer is at -z, so the far side (+z) goes up: about 20 degrees, like looking on from a little above.
			SCRATCH.flatTilt = 0.36f;
			SCRATCH.camX = 0;
			SCRATCH.camY = 1 + 0.36f * 40;
			SCRATCH.camZ = -40;
			return;
		}
		SCRATCH.flatTilt = 0;
		// The viewer in the aura's space: the point the pose sends to the origin (its axes are at right angles, maybe scaled).
		float sx = pose.m00() * pose.m00() + pose.m01() * pose.m01() + pose.m02() * pose.m02();
		float sy = pose.m10() * pose.m10() + pose.m11() * pose.m11() + pose.m12() * pose.m12();
		float sz = pose.m20() * pose.m20() + pose.m21() * pose.m21() + pose.m22() * pose.m22();
		if (sx > 1e-6f && sy > 1e-6f && sz > 1e-6f) {
			SCRATCH.camX = -(pose.m00() * pose.m30() + pose.m01() * pose.m31() + pose.m02() * pose.m32()) / sx;
			SCRATCH.camY = -(pose.m10() * pose.m30() + pose.m11() * pose.m31() + pose.m12() * pose.m32()) / sy;
			SCRATCH.camZ = -(pose.m20() * pose.m30() + pose.m21() * pose.m31() + pose.m22() * pose.m32()) / sz;
		}
		float dx = -pose.m30();
		float dz = -pose.m32();
		float len = (float) Math.sqrt(dx * dx + dz * dz);
		if (len > 1e-3f) {
			SCRATCH.faceX = dx / len;
			SCRATCH.faceZ = dz / len;
		}
	}

	private record CachedAura(long nanos, float[] geometry, String id) {
	}

	private static final java.util.Map<Object, CachedAura> AURA_CACHE = new java.util.HashMap<>();

	/**
	 * Cosmetics Quality: the particles are simulated and rebuilt at most at the pose rate (High 75 Hz; Medium others 40 Hz;
	 * Low 40 / 25 Hz) - in between the last geometry is drawn again (it's relative to the wearer, so it moves with them).
	 */
	private static float[] geometry(Object key, AuraManager.Worn worn, double x, double y, double z, boolean self) {
		long now = System.nanoTime();
		CachedAura cached = AURA_CACHE.get(key);
		if (worn != null && cached != null && cached.id().equals(worn.id())
				&& now - cached.nanos() < net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.poseNanos(self)) {
			return cached.geometry();
		}
		float[] built = geometry(key, worn, x, y, z);
		if (worn != null && built != null) {
			if (AURA_CACHE.size() > 256) {
				AURA_CACHE.clear();
			}
			AURA_CACHE.put(key, new CachedAura(now, built, worn.id()));
		}
		return built;
	}

	/** Builds this frame's geometry for a player (or null when they wear no aura). */
	private static float[] geometry(Object key, AuraManager.Worn worn, double x, double y, double z) {
		AuraEffects.Kind kind = worn == null ? null : AuraEffects.kind(worn.id());
		if (kind == null) {
			return null;
		}
		AuraEffects.Emitter emitter = AuraManager.emitter(key, kind);
		// The ground under them (blocks only - never another player below), for things that lie on it.
		// (No world - the title screen's avatar: its feet are the ground.)
		double ground = net.veloclient.velo.client.pvp.PvpCompat.localPlayer() == null ? y
				: net.veloclient.velo.client.pvp.PvpCompat.groundBelow(x, y + 0.01, z, 24);
		emitter.ground(Double.isNaN(ground) ? Float.NaN : (float) Math.min(0, ground - y));
		float dt = emitter.tick(System.nanoTime());
		emitter.update(dt, worn.settings(), x, y, z);
		Mesh mesh = SCRATCH.reset();
		emitter.draw(worn.settings(), x, y, z, mesh);
		return java.util.Arrays.copyOf(mesh.data, mesh.size);
	}

	interface Sink {
		void accept(float x, float y, float z, int color, float u, float v);
	}

	private static final long LIMB_EPOCH = System.nanoTime();

	/**
	 * One limb's hand / foot effect ({@link net.veloclient.velo.client.cosmetics.aura.LimbEffects}) in the limb's own space,
	 * {@code pose} being the pose with the limb's transform applied. The viewer, for the boxes' one-sided faces, is the
	 * point that pose sends to the eye: the origin in the world, far out towards the screen in a GUI preview (scaled to pixels).
	 */
	private static float[] limbGeometry(String fx, boolean left, float swing, float amount, int rgb, Matrix4f pose) {
		Mesh mesh = SCRATCH.reset();
		float scale = (float) Math.sqrt(pose.m00() * pose.m00() + pose.m01() * pose.m01() + pose.m02() * pose.m02());
		Vector3f eye = new Matrix4f(pose).invert().transformPosition(new Vector3f(0, 0, scale > 4 ? 10000f : 0f));
		mesh.camX = eye.x;
		mesh.camY = eye.y;
		mesh.camZ = eye.z;
		net.veloclient.velo.client.cosmetics.aura.LimbEffects.draw(fx, left, (System.nanoTime() - LIMB_EPOCH) / 1e9f, swing, amount, rgb, mesh);
		return java.util.Arrays.copyOf(mesh.data, mesh.size);
	}

	static void emit(float[] g, Matrix4f pose, Sink sink) {
		Vector3f p = new Vector3f();
		for (int i = 0; i < g.length; i += 6) {
			pose.transformPosition(g[i], g[i + 1], g[i + 2], p);
			sink.accept(p.x, p.y, p.z, Float.floatToRawIntBits(g[i + 5]), g[i + 3], g[i + 4]);
		}
	}

	static final String TEXTURE_PATH = "textures/cosmetics/aura/atlas.png";

	//? if >=1.21.11 && <26.1 {
	private static final java.util.Map<float[], int[]> GPU_COLORS = new java.util.WeakHashMap<>();
	private static final java.util.Map<Integer, int[]> IN_ORDER = new java.util.HashMap<>();

	/** The particles ({x, y, z, u, v, colour} per corner, four corners a quad) through {@link GpuCosmetics}. */
	private static boolean gpu(float[] g, net.minecraft.client.render.RenderLayer layer, Matrix4f pose, int wearer) {
		int vertices = g.length / 6;
		int[] colors = GPU_COLORS.computeIfAbsent(g, key -> {
			int[] out = new int[vertices];
			for (int v = 0; v < vertices; v++) {
				out[v] = Float.floatToRawIntBits(key[v * 6 + 5]);
			}
			return out;
		});
		if (IN_ORDER.size() > 256) {
			IN_ORDER.clear();
		}
		int[] quads = IN_ORDER.computeIfAbsent(vertices, n -> java.util.stream.IntStream.range(0, n).toArray());
		// no normals: the glow shader doesn't light these
		return GpuCosmetics.recordDynamic(java.util.List.of(wearer, "aura"), g, quads, vertices, g, 6, 0, 0, g, 6, 3, colors, 0xFFFFFFFF, layer,
				pose, LIGHT, net.minecraft.client.render.OverlayTexture.DEFAULT_UV);
	}
	//?}

	//? if <26.1 {
	public AuraFeatureRenderer(net.minecraft.client.render.entity.feature.FeatureRendererContext<
			net.minecraft.client.render.entity.state.PlayerEntityRenderState, net.minecraft.client.render.entity.model.PlayerEntityModel> context) {
		super(context);
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback.EVENT.register((entityType, entityRenderer, helper, context) -> {
			if (entityType != net.minecraft.entity.EntityType.PLAYER || !(entityRenderer instanceof net.minecraft.client.render.entity.feature.FeatureRendererContext)) {
				return;
			}
			helper.register(new AuraFeatureRenderer((net.minecraft.client.render.entity.feature.FeatureRendererContext<
					net.minecraft.client.render.entity.state.PlayerEntityRenderState, net.minecraft.client.render.entity.model.PlayerEntityModel>) entityRenderer));
		});
	}

	@Override
	public void render(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue, int light,
			net.minecraft.client.render.entity.state.PlayerEntityRenderState state, float limbAngle, float limbDistance) {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		if (state.invisible) {
			return;
		}
		// The title screen's menu avatar has no entity: it's you.
		boolean menu = net.veloclient.velo.client.gui.widget.MenuAvatar.is(state.id);
		net.minecraft.entity.player.PlayerEntity player = menu || client.world == null ? null : client.world.getEntityById(state.id) instanceof net.minecraft.entity.player.PlayerEntity p ? p : null;
		if (player == null && !menu) {
			return;
		}
		boolean self = menu || player == client.player;
		velo$limbs(matrices, queue, self ? net.veloclient.velo.client.cosmetics.wear.WearManager.wornByLocalPlayer()
				: net.veloclient.velo.client.cosmetics.wear.WearManager.parseNetworkValue(
						net.veloclient.velo.client.network.VeloUserRegistry.wearFor(player.getUuid(), player.getGameProfile().name())), limbAngle, limbDistance);
		AuraManager.Worn worn = self ? AuraManager.wornByLocalPlayer()
				: AuraManager.parseNetworkValue(net.veloclient.velo.client.network.VeloUserRegistry.auraIdFor(player.getUuid(), player.getGameProfile().name()));
		// Auras module: hidden for you or for others (previews always show); calmer particles on others if asked.
		if (!menu && !net.veloclient.velo.client.modules.cosmetics.AuraCosmeticsModule.shows(self)) {
			return;
		}
		// Fewer / Lite only thin out the loose particles (AuraEffects.particleScale): scaling the density itself clamped every
		// setting to the same minimum, so the Density slider did nothing in game (Celestial Orbit stayed at 1 star a ring).
		float particles = 1f;
		if (worn != null && !self && net.veloclient.velo.client.modules.cosmetics.AuraCosmeticsModule.fewerForOthers()) {
			particles *= 0.5f;
		}
		// Cosmetics Quality: the Lite version (fewer particles) where it decides so.
		if (net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.hideFar(self, self || player == null || client.player == null ? 0 : player.squaredDistanceTo(client.player))) {
			return; // Low: someone else's aura far away
		}
		if (worn != null && net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.lite(state.id, self,
				self || player == null || client.player == null ? 0 : player.squaredDistanceTo(client.player))) {
			particles *= net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.low() ? 0.2f : 0.4f;
		}
		matrices.push();
		toWorld(matrices, state.bodyYaw);
		aim(matrices.peek().getPositionMatrix());
		AuraEffects.particleScale = particles;
		float[] geometry;
		try {
			geometry = geometry(state.id, worn, state.x, state.y, state.z, self);
		} finally {
			AuraEffects.particleScale = 1f;
		}
		if (geometry == null || geometry.length == 0) {
			matrices.pop();
			return;
		}
		var texture = net.minecraft.util.Identifier.of("velo-client", TEXTURE_PATH);
		var layer = net.minecraft.client.render.RenderLayers.eyes(texture);
		int wearer = state.id;
		queue.submitCustom(matrices, layer, (entry, consumer) -> {
			//? if >=1.21.11 {
			if (gpu(geometry, layer, entry.getPositionMatrix(), wearer)) {
				return; // uploaded when the particles are rebuilt, each frame only the matrix
			}
			//?}
			emit(geometry, entry.getPositionMatrix(), (x, y, z, color, u, v) -> consumer.vertex(x, y, z, color, u, v,
					net.minecraft.client.render.OverlayTexture.DEFAULT_UV, LIGHT, 0, 1, 0));
		});
		matrices.pop();
	}

	/** Hand and foot effects (bodywear items drawn by code): on both arms or both legs, in each limb's own space. */
	private void velo$limbs(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			java.util.List<net.veloclient.velo.client.cosmetics.wear.WearManager.Worn> worn, float limbAngle, float limbDistance) {
		for (net.veloclient.velo.client.cosmetics.wear.WearManager.Worn item : worn) {
			String fx = net.veloclient.velo.client.cosmetics.aura.LimbEffects.effect(item.id());
			if (fx == null || net.veloclient.velo.client.devtools.CosmeticsBench.hideWear) {
				continue;
			}
			boolean feet = net.veloclient.velo.client.cosmetics.aura.LimbEffects.FEET.contains(fx);
			var model = this.getContextModel();
			var layer = net.minecraft.client.render.RenderLayers.eyes(net.minecraft.util.Identifier.of("velo-client", TEXTURE_PATH));
			for (int side = 0; side < 2; side++) {
				net.minecraft.client.model.ModelPart bone = feet ? (side == 0 ? model.rightLeg : model.leftLeg) : (side == 0 ? model.rightArm : model.leftArm);
				matrices.push();
				bone.applyTransform(matrices);
				if (!feet) {
					// an arm's box sits a pixel off its pivot, to the outside
					matrices.translate(side == 0 ? -1f / 16f : 1f / 16f, 0, 0);
				}
				float[] geometry = limbGeometry(fx, side == 1, limbAngle, limbDistance, net.veloclient.velo.client.cosmetics.wear.WearTint.rgb(item.color()),
						matrices.peek().getPositionMatrix());
				if (geometry.length > 0) {
					queue.submitCustom(matrices, layer, (entry, consumer) -> emit(geometry, entry.getPositionMatrix(), (x, y, z, color, u, v) -> consumer.vertex(x, y, z, color, u, v,
							net.minecraft.client.render.OverlayTexture.DEFAULT_UV, LIGHT, 0, 1, 0)));
				}
				matrices.pop();
			}
		}
	}

	/** Body space -> world directions at the feet: undoes the renderer's 1.501 offset, body turn and flip. */
	private static void toWorld(net.minecraft.client.util.math.MatrixStack matrices, float bodyYaw) {
		matrices.translate(0, 1.501f, 0);
		matrices.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Y.rotationDegrees(180f - bodyYaw));
		matrices.scale(-1, -1, 1);
	}
	//?} else {
	/*public AuraFeatureRenderer(net.minecraft.client.renderer.entity.RenderLayerParent<
			net.minecraft.client.renderer.entity.state.AvatarRenderState, net.minecraft.client.model.player.PlayerModel> context) {
		super(context);
	}

	public static void register() {
		net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback.EVENT.register((entityType, entityRenderer, registrationHelper, context) -> {
			if (!(entityRenderer instanceof net.minecraft.client.renderer.entity.player.AvatarRenderer<?> avatarRenderer)) {
				return;
			}
			registrationHelper.register(new AuraFeatureRenderer(avatarRenderer));
		});
	}

	@Override
	public void submit(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue, int light,
			net.minecraft.client.renderer.entity.state.AvatarRenderState state, float limbAngle, float limbDistance) {
		var client = net.minecraft.client.Minecraft.getInstance();
		if (state.isInvisible) {
			return;
		}
		// The title screen's menu avatar has no entity: it's you.
		boolean menu = net.veloclient.velo.client.gui.widget.MenuAvatar.is(state.id);
		net.minecraft.world.entity.player.Player player = menu || client.level == null ? null : client.level.getEntity(state.id) instanceof net.minecraft.world.entity.player.Player p ? p : null;
		if (player == null && !menu) {
			return;
		}
		boolean self = menu || player == client.player;
		velo$limbs(matrices, queue, self ? net.veloclient.velo.client.cosmetics.wear.WearManager.wornByLocalPlayer()
				: net.veloclient.velo.client.cosmetics.wear.WearManager.parseNetworkValue(
						net.veloclient.velo.client.network.VeloUserRegistry.wearFor(player.getUUID(), player.getGameProfile().name())), limbAngle, limbDistance);
		AuraManager.Worn worn = self ? AuraManager.wornByLocalPlayer()
				: AuraManager.parseNetworkValue(net.veloclient.velo.client.network.VeloUserRegistry.auraIdFor(player.getUUID(), player.getGameProfile().name()));
		// Auras module: hidden for you or for others (previews always show); calmer particles on others if asked.
		if (!menu && !net.veloclient.velo.client.modules.cosmetics.AuraCosmeticsModule.shows(self)) {
			return;
		}
		// Fewer / Lite only thin out the loose particles (AuraEffects.particleScale): scaling the density itself clamped every
		// setting to the same minimum, so the Density slider did nothing in game (Celestial Orbit stayed at 1 star a ring).
		float particles = 1f;
		if (worn != null && !self && net.veloclient.velo.client.modules.cosmetics.AuraCosmeticsModule.fewerForOthers()) {
			particles *= 0.5f;
		}
		// Cosmetics Quality: the Lite version (fewer particles) where it decides so.
		if (net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.hideFar(self, self || player == null || client.player == null ? 0 : player.distanceToSqr(client.player))) {
			return; // Low: someone else's aura far away
		}
		if (worn != null && net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.lite(state.id, self,
				self || player == null || client.player == null ? 0 : player.distanceToSqr(client.player))) {
			particles *= net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.low() ? 0.2f : 0.4f;
		}
		matrices.pushPose();
		toWorld(matrices, state.bodyRot);
		aim(matrices.last().pose());
		AuraEffects.particleScale = particles;
		float[] geometry;
		try {
			geometry = geometry(state.id, worn, state.x, state.y, state.z, self);
		} finally {
			AuraEffects.particleScale = 1f;
		}
		if (geometry == null || geometry.length == 0) {
			matrices.popPose();
			return;
		}
		var texture = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", TEXTURE_PATH);
		var layer = net.minecraft.client.renderer.rendertype.RenderTypes.eyes(texture);
		int wearer = state.id;
		queue.submitCustomGeometry(matrices, layer, (pose2, consumer) -> {
			//? if >=26.2 && <26.3 {
			if (gpu(geometry, layer, pose2.pose(), wearer)) {
				return; // uploaded when the particles are rebuilt, each frame only the matrix
			}
			//?}
			emit(geometry, new Matrix4f(pose2.pose()), (x, y, z, color, u, v) -> consumer.addVertex(x, y, z, color, u, v,
					net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LIGHT, 0, 1, 0));
		});
		matrices.popPose();
	}

	// Hand and foot effects (bodywear items drawn by code): on both arms or both legs, in each limb's own space.
	private void velo$limbs(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue,
			java.util.List<net.veloclient.velo.client.cosmetics.wear.WearManager.Worn> worn, float limbAngle, float limbDistance) {
		for (net.veloclient.velo.client.cosmetics.wear.WearManager.Worn item : worn) {
			String fx = net.veloclient.velo.client.cosmetics.aura.LimbEffects.effect(item.id());
			if (fx == null || net.veloclient.velo.client.devtools.CosmeticsBench.hideWear) {
				continue;
			}
			boolean feet = net.veloclient.velo.client.cosmetics.aura.LimbEffects.FEET.contains(fx);
			var model = this.getParentModel();
			var layer = net.minecraft.client.renderer.rendertype.RenderTypes.eyes(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", TEXTURE_PATH));
			for (int side = 0; side < 2; side++) {
				net.minecraft.client.model.geom.ModelPart bone = feet ? (side == 0 ? model.rightLeg : model.leftLeg) : (side == 0 ? model.rightArm : model.leftArm);
				matrices.pushPose();
				bone.translateAndRotate(matrices);
				if (!feet) {
					// an arm's box sits a pixel off its pivot, to the outside
					matrices.translate(side == 0 ? -1f / 16f : 1f / 16f, 0, 0);
				}
				float[] geometry = limbGeometry(fx, side == 1, limbAngle, limbDistance, net.veloclient.velo.client.cosmetics.wear.WearTint.rgb(item.color()),
						new Matrix4f(matrices.last().pose()));
				if (geometry.length > 0) {
					queue.submitCustomGeometry(matrices, layer, (pose2, consumer) -> emit(geometry, new Matrix4f(pose2.pose()), (x, y, z, color, u, v) -> consumer.addVertex(x, y, z,
							color, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LIGHT, 0, 1, 0)));
				}
				matrices.popPose();
			}
		}
	}

	//? if >=26.2 && <26.3 {
	private static final java.util.Map<float[], int[]> GPU_COLORS = new java.util.WeakHashMap<>();
	private static final java.util.Map<Integer, int[]> IN_ORDER = new java.util.HashMap<>();

	// The particles ({x, y, z, u, v, colour} per corner, four corners a quad) through GpuCosmetics.
	private static boolean gpu(float[] g, net.minecraft.client.renderer.rendertype.RenderType layer, org.joml.Matrix4f pose, int wearer) {
		int vertices = g.length / 6;
		int[] colors = GPU_COLORS.computeIfAbsent(g, key -> {
			int[] out = new int[vertices];
			for (int v = 0; v < vertices; v++) {
				out[v] = Float.floatToRawIntBits(key[v * 6 + 5]);
			}
			return out;
		});
		if (IN_ORDER.size() > 256) {
			IN_ORDER.clear();
		}
		int[] quads = IN_ORDER.computeIfAbsent(vertices, n -> java.util.stream.IntStream.range(0, n).toArray());
		return GpuCosmetics.recordDynamic(java.util.List.of(wearer, "aura"), g, quads, vertices, g, 6, 0, 0, g, 6, 3, colors, 0xFFFFFFFF, layer,
				pose, LIGHT, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
	}
	//?}

	private static void toWorld(com.mojang.blaze3d.vertex.PoseStack matrices, float bodyRot) {
		matrices.translate(0, 1.501f, 0);
		// Straight on the pose matrix: PoseStack's rotate method is named differently on 26.3.
		matrices.last().pose().rotateY((float) Math.toRadians(180f - bodyRot));
		matrices.scale(-1, -1, 1);
	}
	*///?}
}
