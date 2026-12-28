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
	public static final class Mesh implements AuraEffects.Out {
		public float[] data = new float[6 * 4 * 1024];
		public int size;
		/** Unit x/z direction from the player towards the viewer, for {@link AuraEffects#FACING} sprites. */
		public float faceX;
		public float faceZ = 1;
		/**
		 * Rise per block towards +z for things lying flat (tan of the tilt). 0 in the world; GUI previews look at the
		 * player dead level, which showed a halo or a ground ring only as a line or from below - there they lean
		 * towards the viewer so their top shows.
		 */
		public float flatTilt;
		/** Where the viewer is, in the aura's space (blocks from the feet): decides which sides of a box show ({@link AuraEffects#ONE_SIDED}). */
		public float camX;
		public float camY = 1.6f;
		public float camZ = 4;

		/** Empties the mesh for reuse (keeps its buffer, so building a frame allocates nothing). */
		public Mesh reset() {
			size = 0;
			return this;
		}

		private long[] order = new long[0];
		private float[] sorted = new float[0];

		/** Puts the quads far to near, seen from the viewer: nothing writes depth, so boxes behind others would show through them. */
		public void sort() {
			int quads = size / 48;
			if (order.length < quads) {
				order = new long[quads + 256];
				sorted = new float[(quads + 256) * 48];
			}
			for (int q = 0; q < quads; q++) {
				int o = q * 48;
				// (the middle between two opposite corners)
				float dx = (data[o] + data[o + 12]) / 2 - camX, dy = (data[o + 1] + data[o + 13]) / 2 - camY, dz = (data[o + 2] + data[o + 14]) / 2 - camZ;
				order[q] = (long) Float.floatToRawIntBits(dx * dx + dy * dy + dz * dz) << 32 | (quads - q);
			}
			java.util.Arrays.sort(order, 0, quads);
			for (int q = 0; q < quads; q++) {
				int from = quads - (int) (order[quads - 1 - q] & 0xFFFFFFFFL);
				System.arraycopy(data, from * 48, sorted, q * 48, 48);
			}
			System.arraycopy(sorted, 0, data, 0, quads * 48);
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
		long now = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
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

	/** Tells the wearer's aura how they are doing (hearts and breath bubbles show it). */
	private static void vitals(Object key, AuraManager.Worn worn, float health, float most, int hurt, int air, int airMost) {
		AuraEffects.Kind kind = worn == null ? null : AuraEffects.kind(worn.id());
		if (kind == AuraEffects.Kind.HEARTS || kind == AuraEffects.Kind.BUBBLES) {
			AuraManager.emitter(key, kind).vitals(health, most, hurt, air, airMost);
		}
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
		float dt = emitter.tick(net.veloclient.velo.devbuild.rewind.RewindExport.nanos());
		emitter.update(dt, worn.settings(), x, y, z);
		Mesh mesh = SCRATCH.reset();
		emitter.draw(worn.settings(), x, y, z, mesh);
		if (AuraEffects.voxel(kind)) {
			mesh.sort();
		}
		return java.util.Arrays.copyOf(mesh.data, mesh.size);
	}

	interface Sink {
		void accept(float x, float y, float z, int color, float u, float v);
	}

	private static final long LIMB_EPOCH = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();

	/** One limb's effect geometry (x y z u v colour per vertex) waiting for the render queue to draw it. */
	private static final class LimbGeo {
		float[] data = new float[6 * 8 * 24];
		int size;
		long stamp;
	}

	/**
	 * A ring of limb geometries reused frame after frame: the queue draws one a little after it was built (and may draw it more
	 * than once, e.g. for a shadow pass), so a slot is only handed out again once it is older than a frame or two.
	 */
	private static final LimbGeo[] LIMB_RING = new LimbGeo[1024];
	private static int limbNext;
	private static long limbLastCall, limbFrameStart, limbFrameNs = 16_000_000L;
	private static final Vector3f LIMB_POINT = new Vector3f();

	/** What a hand / foot effect shows at this distance: 1 full, less for far away wearers and for Cosmetics Quality's Medium and Low. */
	private static float limbDetail(int wearer, boolean self, double distSq) {
		float detail = self ? 1f : distSq > 28 * 28 ? 0f : distSq > 16 * 16 ? 0.3f : distSq > 8 * 8 ? 0.6f : 1f;
		if (net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.low()) {
			detail = Math.min(detail, self ? 0.6f : 0.3f);
		} else if (!self && net.veloclient.velo.client.modules.performance.CosmeticsQualityModule.lite(wearer, false, distSq)) {
			detail = Math.min(detail, 0.6f);
		}
		return detail;
	}

	/**
	 * One limb's hand / foot effect ({@link net.veloclient.velo.client.cosmetics.aura.LimbEffects}) in the limb's own space,
	 * {@code pose} being the pose with the limb's transform applied, or null if there is nothing to draw. The effect rises along the
	 * world's up: the pose's rotation turned back (a GUI preview, scaled up to pixels, keeps the limb's own up).
	 */
	private static LimbGeo limbGeometry(String fx, boolean left, float swing, float amount, int rgb, Matrix4f pose, float half, float detail) {
		Mesh mesh = SCRATCH.reset();
		float scale = (float) Math.sqrt(pose.m00() * pose.m00() + pose.m01() * pose.m01() + pose.m02() * pose.m02());
		float ux = 0;
		float uy = -1;
		float uz = 0;
		if (scale <= 4) {
			ux = pose.m01();
			uy = pose.m11();
			uz = pose.m21();
		}
		net.veloclient.velo.client.cosmetics.aura.LimbEffects.draw(fx, left, (net.veloclient.velo.devbuild.rewind.RewindExport.nanos() - LIMB_EPOCH) / 1e9f, swing, amount, rgb, half, ux, uy, uz, detail, mesh);
		if (mesh.size == 0) {
			return null;
		}
		long now = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
		// How long a slot must rest before it is handed out again: about three frames (the queue draws a slot's geometry in the frame
		// that built it), measured from the gaps between the frames' limb calls - a flat 60 ms was 36 frames at 600 FPS, far more than
		// the ring holds, so every limb of every frame got a fresh 18 KB array (64% of the render thread's allocation with a crowd).
		if (now - limbLastCall > 150_000L) {
			long frame = now - limbFrameStart;
			if (frame < 200_000_000L) {
				limbFrameNs += (frame - limbFrameNs) / 8;
			}
			limbFrameStart = now;
		}
		limbLastCall = now;
		long rest = Math.max(3_000_000L, Math.min(60_000_000L, 3 * limbFrameNs));
		LimbGeo g = LIMB_RING[limbNext];
		if (g == null || now - g.stamp < rest) {
			g = new LimbGeo();
			LIMB_RING[limbNext] = g;
		}
		limbNext = (limbNext + 1) % LIMB_RING.length;
		g.stamp = now;
		if (g.data.length < mesh.size) {
			g.data = new float[mesh.size + 1024];
		}
		System.arraycopy(mesh.data, 0, g.data, 0, mesh.size);
		g.size = mesh.size;
		return g;
	}

	private static void emitLimb(LimbGeo g, Matrix4f pose, Sink sink) {
		float[] d = g.data;
		Vector3f p = LIMB_POINT;
		for (int i = 0; i < g.size; i += 6) {
			pose.transformPosition(d[i], d[i + 1], d[i + 2], p);
			sink.accept(p.x, p.y, p.z, Float.floatToRawIntBits(d[i + 5]), d[i + 3], d[i + 4]);
		}
	}

	static void emit(float[] g, Matrix4f pose, Sink sink) {
		Vector3f p = new Vector3f();
		for (int i = 0; i < g.length; i += 6) {
			pose.transformPosition(g[i], g[i + 1], g[i + 2], p);
			sink.accept(p.x, p.y, p.z, Float.floatToRawIntBits(g[i + 5]), g[i + 3], g[i + 4]);
		}
	}

	static final String TEXTURE_PATH = "textures/cosmetics/aura/atlas.png";

	//? if >=1.21.10 && <26.1 {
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
						net.veloclient.velo.client.network.VeloUserRegistry.wearFor(player.getUuid(), player.getGameProfile().name())), limbAngle, limbDistance,
				state.skinTextures != null && ((Enum<?>) state.skinTextures.model()).name().equals("SLIM"), state.id, self,
				self || player == null || client.player == null ? 0 : player.squaredDistanceTo(client.player));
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
		if (player != null) {
			vitals(state.id, worn, player.getHealth(), player.getMaxHealth(), player.hurtTime, player.getAir(), player.getMaxAir());
		}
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
			if (CosmeticVertexWriter.writeParticles(consumer, geometry, geometry.length, entry.getPositionMatrix(),
					net.minecraft.client.render.OverlayTexture.DEFAULT_UV, LIGHT)) {
				return;
			}
			emit(geometry, entry.getPositionMatrix(), (x, y, z, color, u, v) -> consumer.vertex(x, y, z, color, u, v,
					net.minecraft.client.render.OverlayTexture.DEFAULT_UV, LIGHT, 0, 1, 0));
		});
		matrices.pop();
	}

	/** Hand and foot effects (bodywear items drawn by code): on both arms or both legs, in each limb's own space. */
	private void velo$limbs(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			java.util.List<net.veloclient.velo.client.cosmetics.wear.WearManager.Worn> worn, float limbAngle, float limbDistance, boolean slim, int wearer, boolean self, double distSq) {
		float detail = limbDetail(wearer, self, distSq);
		if (detail <= 0f || worn.isEmpty()) {
			return;
		}
		for (net.veloclient.velo.client.cosmetics.wear.WearManager.Worn item : worn) {
			String fx = net.veloclient.velo.client.cosmetics.aura.LimbEffects.effect(item.id());
			if (fx == null || net.veloclient.velo.client.devtools.CosmeticsBench.hideWear) {
				continue;
			}
			boolean feet = net.veloclient.velo.client.cosmetics.aura.LimbEffects.FEET.contains(fx);
			var model = this.getContextModel();
			var layer = net.minecraft.client.render.RenderLayers.eyes(net.minecraft.util.Identifier.of("velo-client", TEXTURE_PATH));
			int rgb = net.veloclient.velo.client.cosmetics.wear.WearTint.rgb(item.color());
			for (int side = 0; side < 2; side++) {
				net.minecraft.client.model.ModelPart bone = feet ? (side == 0 ? model.rightLeg : model.leftLeg) : (side == 0 ? model.rightArm : model.leftArm);
				matrices.push();
				bone.applyTransform(matrices);
				if (!feet) {
					// an arm's box sits a pixel (a slim one half a pixel) off its pivot, to the outside
					float off = slim ? 0.5f / 16f : 1f / 16f;
					matrices.translate(side == 0 ? -off : off, 0, 0);
				}
				LimbGeo geometry = limbGeometry(fx, side == 1, limbAngle, limbDistance, rgb, matrices.peek().getPositionMatrix(), !feet && slim ? 1.5f : 2f, detail);
				if (geometry != null) {
					queue.submitCustom(matrices, layer, (entry, consumer) -> emitLimbTo(consumer, geometry, entry.getPositionMatrix()));
				}
				matrices.pop();
			}
		}
	}

	/**
	 * Your own hand effect in first person: called after vanilla drew the bare arm ({@code PlayerEntityRenderer.renderRightArm / renderLeftArm}),
	 * with the matrices still where the arm was drawn. Only hand effects, a little calmer (no halo), rising along the screen's up.
	 */
	public static void firstPersonHand(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			net.minecraft.client.model.ModelPart arm, boolean left) {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		if (client.player == null) {
			return;
		}
		var worn = net.veloclient.velo.client.cosmetics.wear.WearManager.wornByLocalPlayer();
		if (worn.isEmpty() || net.veloclient.velo.client.devtools.CosmeticsBench.hideWear) {
			return;
		}
		//? if >=1.21.10 {
		boolean slim = ((Enum<?>) client.player.getSkin().model()).name().equals("SLIM");
		//?} else {
		/*boolean slim = ((Enum<?>) client.player.getSkinTextures().model()).name().equals("SLIM");
		*///?}
		for (net.veloclient.velo.client.cosmetics.wear.WearManager.Worn item : worn) {
			String fx = net.veloclient.velo.client.cosmetics.aura.LimbEffects.effect(item.id());
			if (fx == null || net.veloclient.velo.client.cosmetics.aura.LimbEffects.FEET.contains(fx)) {
				continue;
			}
			var layer = net.minecraft.client.render.RenderLayers.eyes(net.minecraft.util.Identifier.of("velo-client", TEXTURE_PATH));
			matrices.push();
			arm.applyTransform(matrices);
			float off = slim ? 0.5f / 16f : 1f / 16f;
			matrices.translate(left ? off : -off, 0, 0);
			LimbGeo geometry = limbGeometry(fx, left, 0f, 0f, net.veloclient.velo.client.cosmetics.wear.WearTint.rgb(item.color()), matrices.peek().getPositionMatrix(), slim ? 1.5f : 2f, 0.6f);
			if (geometry != null) {
				queue.submitCustom(matrices, layer, (entry, consumer) -> emitLimbTo(consumer, geometry, entry.getPositionMatrix()));
			}
			matrices.pop();
		}
	}

	/** One limb effect into the builder: in one go where it takes it (Sodium), else vertex by vertex. */
	private static void emitLimbTo(net.minecraft.client.render.VertexConsumer consumer, LimbGeo geometry, Matrix4f pose) {
		if (CosmeticVertexWriter.writeParticles(consumer, geometry.data, geometry.size, pose, net.minecraft.client.render.OverlayTexture.DEFAULT_UV, LIGHT)) {
			return;
		}
		emitLimb(geometry, pose, (x, y, z, color, u, v) -> consumer.vertex(x, y, z, color, u, v,
				net.minecraft.client.render.OverlayTexture.DEFAULT_UV, LIGHT, 0, 1, 0));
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
						net.veloclient.velo.client.network.VeloUserRegistry.wearFor(player.getUUID(), player.getGameProfile().name())), limbAngle, limbDistance,
				state.skin != null && ((Enum<?>) state.skin.model()).name().equals("SLIM"), state.id, self,
				self || player == null || client.player == null ? 0 : player.distanceToSqr(client.player));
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
		if (player != null) {
			vitals(state.id, worn, player.getHealth(), player.getMaxHealth(), player.hurtTime, player.getAirSupply(), player.getMaxAirSupply());
		}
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
			Matrix4f posed = new Matrix4f(pose2.pose());
			if (CosmeticVertexWriter.writeParticles(consumer, geometry, geometry.length, posed, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LIGHT)) {
				return;
			}
			emit(geometry, posed, (x, y, z, color, u, v) -> consumer.addVertex(x, y, z, color, u, v,
					net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LIGHT, 0, 1, 0));
		});
		matrices.popPose();
	}

	// One limb effect into the builder: the bulk write where the builder takes it, else vertex by vertex.
	private static void emitLimbTo(com.mojang.blaze3d.vertex.VertexConsumer consumer, LimbGeo geometry, Matrix4f pose) {
		if (CosmeticVertexWriter.writeParticles(consumer, geometry.data, geometry.size, pose, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LIGHT)) {
			return;
		}
		emitLimb(geometry, pose, (x, y, z, color, u, v) -> consumer.addVertex(x, y, z, color, u, v,
				net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LIGHT, 0, 1, 0));
	}

	// Hand and foot effects (bodywear items drawn by code): on both arms or both legs, in each limb's own space.
	private void velo$limbs(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue,
			java.util.List<net.veloclient.velo.client.cosmetics.wear.WearManager.Worn> worn, float limbAngle, float limbDistance, boolean slim, int wearer, boolean self, double distSq) {
		float detail = limbDetail(wearer, self, distSq);
		if (detail <= 0f || worn.isEmpty()) {
			return;
		}
		for (net.veloclient.velo.client.cosmetics.wear.WearManager.Worn item : worn) {
			String fx = net.veloclient.velo.client.cosmetics.aura.LimbEffects.effect(item.id());
			if (fx == null || net.veloclient.velo.client.devtools.CosmeticsBench.hideWear) {
				continue;
			}
			boolean feet = net.veloclient.velo.client.cosmetics.aura.LimbEffects.FEET.contains(fx);
			var model = this.getParentModel();
			var layer = net.minecraft.client.renderer.rendertype.RenderTypes.eyes(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", TEXTURE_PATH));
			int rgb = net.veloclient.velo.client.cosmetics.wear.WearTint.rgb(item.color());
			for (int side = 0; side < 2; side++) {
				net.minecraft.client.model.geom.ModelPart bone = feet ? (side == 0 ? model.rightLeg : model.leftLeg) : (side == 0 ? model.rightArm : model.leftArm);
				matrices.pushPose();
				bone.translateAndRotate(matrices);
				if (!feet) {
					// an arm's box sits a pixel (a slim one half a pixel) off its pivot, to the outside
					float off = slim ? 0.5f / 16f : 1f / 16f;
					matrices.translate(side == 0 ? -off : off, 0, 0);
				}
				LimbGeo geometry = limbGeometry(fx, side == 1, limbAngle, limbDistance, rgb, new Matrix4f(matrices.last().pose()), !feet && slim ? 1.5f : 2f, detail);
				if (geometry != null) {
					queue.submitCustomGeometry(matrices, layer, (pose2, consumer) -> emitLimbTo(consumer, geometry, new Matrix4f(pose2.pose())));
				}
				matrices.popPose();
			}
		}
	}

	// Your own hand effect in first person: called after vanilla drew the bare arm (AvatarRenderer.renderRightHand / renderLeftHand), with the
	// matrices still where the arm was drawn. Only hand effects, a little calmer (no halo), rising along the screen's up.
	public static void firstPersonHand(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue,
			net.minecraft.client.model.geom.ModelPart arm, boolean left) {
		var client = net.minecraft.client.Minecraft.getInstance();
		if (client.player == null) {
			return;
		}
		var worn = net.veloclient.velo.client.cosmetics.wear.WearManager.wornByLocalPlayer();
		if (worn.isEmpty() || net.veloclient.velo.client.devtools.CosmeticsBench.hideWear) {
			return;
		}
		boolean slim = ((Enum<?>) client.player.getSkin().model()).name().equals("SLIM");
		for (net.veloclient.velo.client.cosmetics.wear.WearManager.Worn item : worn) {
			String fx = net.veloclient.velo.client.cosmetics.aura.LimbEffects.effect(item.id());
			if (fx == null || net.veloclient.velo.client.cosmetics.aura.LimbEffects.FEET.contains(fx)) {
				continue;
			}
			var layer = net.minecraft.client.renderer.rendertype.RenderTypes.eyes(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", TEXTURE_PATH));
			matrices.pushPose();
			arm.translateAndRotate(matrices);
			float off = slim ? 0.5f / 16f : 1f / 16f;
			matrices.translate(left ? off : -off, 0, 0);
			LimbGeo geometry = limbGeometry(fx, left, 0f, 0f, net.veloclient.velo.client.cosmetics.wear.WearTint.rgb(item.color()), new Matrix4f(matrices.last().pose()), slim ? 1.5f : 2f, 0.6f);
			if (geometry != null) {
				queue.submitCustomGeometry(matrices, layer, (pose2, consumer) -> emitLimbTo(consumer, geometry, new Matrix4f(pose2.pose())));
			}
			matrices.popPose();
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
