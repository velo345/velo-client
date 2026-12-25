package net.veloclient.velo.client.lobby;

//? if >=26.1 {
/*import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

// Turns a captured place into one static mesh with the game's own block and fluid models: textures, biome colours,
// smooth light and corner shading come from vanilla's renderer, everything the camera can never see is left out.
final class SceneMesher {

	static final int STRIDE = 32;
	private static final net.minecraft.core.Direction[] SIDES = {net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH,
			net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.EAST};

	// flags in the fourth light byte
	private static final int WATER = 255;

	static final class Mesh {
		ByteBuffer bytes = MemoryUtil.memAlloc(1 << 20);

		int quads() {
			return bytes.position() / STRIDE / 4;
		}

		void vertex(float x, float y, float z, int argb, float u, float v, int block, int sky, int emission, int flag, float nx, float ny, float nz) {
			if (bytes.remaining() < STRIDE) {
				bytes = MemoryUtil.memRealloc(bytes, bytes.capacity() * 2);
			}
			bytes.putFloat(x).putFloat(y).putFloat(z);
			bytes.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
			bytes.putFloat(u).putFloat(v);
			bytes.put((byte) block).put((byte) sky).put((byte) emission).put((byte) flag);
			bytes.put((byte) Math.round(nx * 127)).put((byte) Math.round(ny * 127)).put((byte) Math.round(nz * 127)).put((byte) 0);
		}

		void free() {
			if (bytes != null) {
				MemoryUtil.memFree(bytes);
				bytes = null;
			}
		}
	}

	// one block drawn by an entity-style model: chests, beds, banners, signs, heads
	record Special(float x, float y, float z, net.minecraft.world.level.block.state.BlockState state, float distance) {
	}

	final SceneLevel level;
	final Mesh solid = new Mesh(), cutout = new Mesh(), translucent = new Mesh();
	final java.util.List<Special> specials = new java.util.ArrayList<>();
	private final SceneData data;
	private final net.minecraft.client.renderer.block.BlockStateModelSet models;
	private final net.minecraft.client.renderer.block.FluidRenderer fluids;
	private final net.minecraft.client.color.block.BlockColors colors;
	private final float camX, camY, camZ;
	private final boolean fancyLeaves;

	SceneMesher(SceneLevel level, net.minecraft.client.renderer.block.BlockStateModelSet models, net.minecraft.client.renderer.block.FluidStateModelSet fluidModels,
			net.minecraft.client.color.block.BlockColors colors, float[] camera) {
		this.level = level;
		this.data = level.data;
		this.models = models;
		this.fluids = new net.minecraft.client.renderer.block.FluidRenderer(fluidModels);
		this.colors = colors;
		camX = camera[0];
		camY = camera[1];
		camZ = camera[2];
		fancyLeaves = true;
	}

	void free() {
		solid.free();
		cutout.free();
		translucent.free();
	}

	void build() {
		net.minecraft.client.renderer.block.BlockModelLighter.enableCaching();
		try {
			blocks();
		} finally {
			net.minecraft.client.renderer.block.BlockModelLighter.clearCache();
		}
		if (data.dimension != SceneData.NETHER) {
			far();
		}
		sort();
	}

	// ---- the detailed area ----

	// air reachable from the open: caves nobody can look into are skipped completely
	private java.util.BitSet openAir() {
		int size = SceneData.LAYER * SceneData.HEIGHT;
		java.util.BitSet open = new java.util.BitSet(size);
		boolean[] closed = new boolean[level.palette.length];
		for (int i = 0; i < closed.length; i++) {
			closed[i] = level.palette[i].isSolidRender();
		}
		it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue queue = new it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue(4096);
		int cam = SceneData.index(clamp(camX), Math.max(0, Math.min(SceneData.HEIGHT - 1, (int) camY)), clamp(camZ));
		open.set(cam);
		queue.enqueue(cam);
		if (data.dimension != SceneData.NETHER) {
			for (int i = size - SceneData.LAYER; i < size; i++) {
				if (!closed[data.blocks[i]] && !open.get(i)) {
					open.set(i);
					queue.enqueue(i);
				}
			}
		}
		int[] steps = {1, -1, SceneData.SIZE, -SceneData.SIZE, SceneData.LAYER, -SceneData.LAYER};
		while (!queue.isEmpty()) {
			int at = queue.dequeueInt();
			int x = at % SceneData.SIZE, z = at / SceneData.SIZE % SceneData.SIZE, y = at / SceneData.LAYER;
			for (int d = 0; d < 6; d++) {
				if (d == 0 && x == SceneData.SIZE - 1 || d == 1 && x == 0 || d == 2 && z == SceneData.SIZE - 1 || d == 3 && z == 0
						|| d == 4 && y == SceneData.HEIGHT - 1 || d == 5 && y == 0) {
					continue;
				}
				int next = at + steps[d];
				if (!open.get(next) && !closed[data.blocks[next]]) {
					open.set(next);
					queue.enqueue(next);
				}
			}
		}
		return open;
	}

	private static int clamp(float v) {
		return Math.max(0, Math.min(SceneData.SIZE - 1, (int) v));
	}

	private static boolean touches(java.util.BitSet open, int x, int y, int z) {
		return open.get(SceneData.index(x, y, z)) || x > 0 && open.get(SceneData.index(x - 1, y, z)) || x < SceneData.SIZE - 1 && open.get(SceneData.index(x + 1, y, z))
				|| z > 0 && open.get(SceneData.index(x, y, z - 1)) || z < SceneData.SIZE - 1 && open.get(SceneData.index(x, y, z + 1))
				|| y > 0 && open.get(SceneData.index(x, y - 1, z)) || y < SceneData.HEIGHT - 1 && open.get(SceneData.index(x, y + 1, z))
				|| x == 0 || z == 0 || x == SceneData.SIZE - 1 || z == SceneData.SIZE - 1;
	}

	private int emission;

	private void blocks() {
		java.util.BitSet open = openAir();
		var renderer = new net.minecraft.client.renderer.block.ModelBlockRenderer(true, true, colors);
		var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		var output = new LobbyFluid((translucent, x, y, z, color, u, v, light, water) -> (translucent ? this.translucent : solid)
				.vertex(x, y, z, color, u, v, light & 255, light >> 8, water ? 0 : 255, water ? WATER : 0, 0, 1, 0));
		for (int y = 0; y < SceneData.HEIGHT; y++) {
			for (int z = 0; z < SceneData.SIZE; z++) {
				for (int x = 0; x < SceneData.SIZE; x++) {
					int id = data.blocks[SceneData.index(x, y, z)];
					if (id == 0 || !touches(open, x, y, z)) {
						continue;
					}
					var state = level.palette[id];
					if (state.isAir()) {
						continue;
					}
					pos.set(x, y, z);
					var fluid = state.getFluidState();
					if (!fluid.isEmpty()) {
						output.begin(x, y, z, fluid.is(net.minecraft.tags.FluidTags.WATER));
						fluids.tesselate(level, pos, output, state, fluid);
					}
					if (state.getRenderShape() != net.minecraft.world.level.block.RenderShape.INVISIBLE) {
						twins.clear();
						leafAt = state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock ? pos : null;
						emission = state.getLightEmission() >= 7 ? state.getLightEmission() : 0;
						renderer.tesselateBlock(this::put, x, y, z, level, pos, state, models.get(state), state.getSeed(pos));
					}
					if (state.hasBlockEntity() && special(state)) {
						float dx = x + 0.5f - camX, dy = y - camY, dz = z + 0.5f - camZ;
						specials.add(new Special(x, y, z, state, dx * dx + dy * dy + dz * dz));
					}
				}
			}
		}
		specials.sort((a, b) -> Float.compare(a.distance(), b.distance()));
		while (specials.size() > 40) {
			specials.removeLast();
		}
	}

	private static boolean special(net.minecraft.world.level.block.state.BlockState state) {
		var block = state.getBlock();
		return block instanceof net.minecraft.world.level.block.AbstractChestBlock || block instanceof net.minecraft.world.level.block.BedBlock
				|| block instanceof net.minecraft.world.level.block.AbstractBannerBlock || block instanceof net.minecraft.world.level.block.ShulkerBoxBlock
				|| block instanceof net.minecraft.world.level.block.AbstractSkullBlock || block instanceof net.minecraft.world.level.block.SignBlock
				|| block instanceof net.minecraft.world.level.block.DecoratedPotBlock;
	}

	// the see-through faces of the block being meshed: {corner sum, normal}
	private final java.util.List<float[]> twins = new java.util.ArrayList<>();
	private net.minecraft.core.BlockPos leafAt;

	// Nothing is culled here, so a face that shares its place with one facing the other way would flicker through it:
	// plant crosses come with both sides, and two leaf blocks both bring the face between them. One of the two is enough.
	private boolean twin(net.minecraft.client.resources.model.geometry.BakedQuad quad) {
		var side = quad.direction();
		if (leafAt != null && side.getStepX() + side.getStepY() + side.getStepZ() < 0
				&& level.getBlockState(leafAt.relative(side)).getBlock() instanceof net.minecraft.world.level.block.LeavesBlock) {
			return true;
		}
		var a = quad.position(0);
		var b = quad.position(1);
		var c = quad.position(2);
		var d = quad.position(3);
		float ux = b.x() - a.x(), uy = b.y() - a.y(), uz = b.z() - a.z(), vx = c.x() - a.x(), vy = c.y() - a.y(), vz = c.z() - a.z();
		float[] face = {a.x() + b.x() + c.x() + d.x(), a.y() + b.y() + c.y() + d.y(), a.z() + b.z() + c.z() + d.z(),
				uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx};
		for (float[] o : twins) {
			if (Math.abs(o[0] - face[0]) < 0.01f && Math.abs(o[1] - face[1]) < 0.01f && Math.abs(o[2] - face[2]) < 0.01f
					&& o[3] * face[3] + o[4] * face[4] + o[5] * face[5] < 0) {
				return true;
			}
		}
		twins.add(face);
		return false;
	}

	private void put(float x, float y, float z, net.minecraft.client.resources.model.geometry.BakedQuad quad, com.mojang.blaze3d.vertex.QuadInstance look) {
		var material = quad.materialInfo();
		Mesh mesh = switch (material.layer()) {
			case SOLID -> solid;
			case CUTOUT -> cutout;
			default -> translucent;
		};
		// flat things on the ground (petals, leaf litter, lily pads) have a second face underneath in the same plane: nothing
		// is culled here, so the two would flicker through each other
		if (mesh != solid && quad.direction() == net.minecraft.core.Direction.DOWN && quad.position(0).y() > 0.001f && quad.position(0).y() < 0.5f) {
			return;
		}
		if (mesh != solid && twin(quad)) {
			return;
		}
		float nx = 0, ny = 1, nz = 0;
		var p0 = quad.position(0);
		if (LobbyGpu.shades(material)) {
			var p1 = quad.position(1);
			var p2 = quad.position(2);
			float ax = p1.x() - p0.x(), ay = p1.y() - p0.y(), az = p1.z() - p0.z(), bx = p2.x() - p0.x(), by = p2.y() - p0.y(), bz = p2.z() - p0.z();
			nx = ay * bz - az * by;
			ny = az * bx - ax * bz;
			nz = ax * by - ay * bx;
			float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (length < 1e-6f) {
				nx = quad.direction().getStepX();
				ny = quad.direction().getStepY();
				nz = quad.direction().getStepZ();
			} else {
				nx /= length;
				ny /= length;
				nz /= length;
			}
		}
		int glow = Math.max(emission, material.lightEmission()) * 17;
		for (int i = 0; i < 4; i++) {
			var p = quad.position(i);
			long uv = quad.packedUV(i);
			int light = look.getLightCoordsWithEmission(i, material.lightEmission());
			mesh.vertex(x + p.x(), y + p.y(), z + p.z(), LobbyGpu.color(look, i), net.minecraft.client.model.geom.builders.UVPair.unpackU(uv),
					net.minecraft.client.model.geom.builders.UVPair.unpackV(uv), Math.min(255, (light & 0xFFFF) * 255 / 240), Math.min(255, (light >> 16 & 0xFFFF) * 255 / 240),
					glow, 0, nx, ny, nz);
		}
	}


	// ---- the land beyond ----

	private final java.util.Map<net.minecraft.world.level.block.state.BlockState, float[][]> farSprites = new java.util.IdentityHashMap<>();

	// {top uv, side uv, below uv}: u0 v0 u1 v1, and whether top and side take the biome colour
	private float[][] sprites(net.minecraft.world.level.block.state.BlockState state) {
		return farSprites.computeIfAbsent(state, s -> {
			float[] base;
			if (!s.getFluidState().isEmpty()) {
				var still = net.minecraft.client.Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(s.getFluidState()).stillMaterial().sprite();
				base = new float[] {still.getU0(), still.getV0(), still.getU1(), still.getV1(), 1};
				return new float[][] {base, base, base};
			}
			var model = models.get(s);
			var particle = model.particleMaterial().sprite();
			base = new float[] {particle.getU0(), particle.getV0(), particle.getU1(), particle.getV1(), s.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock ? 1 : 0};
			var parts = new java.util.ArrayList<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart>();
			model.collectParts(net.minecraft.util.RandomSource.create(1), parts);
			float[] top = base, side = base;
			for (var part : parts) {
				for (var quad : part.getQuads(net.minecraft.core.Direction.UP)) {
					if (top == base) {
						top = uv(quad);
					}
				}
				for (var quad : part.getQuads(net.minecraft.core.Direction.NORTH)) {
					if (side == base) {
						side = uv(quad);
					}
				}
			}
			return new float[][] {top, side, base};
		});
	}

	private static float[] uv(net.minecraft.client.resources.model.geometry.BakedQuad quad) {
		var sprite = quad.materialInfo().sprite();
		return new float[] {sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1(), quad.materialInfo().isTinted() ? 1 : 0};
	}

	private boolean covered(int cx, int cz) {
		int x = SceneData.FAR_START + cx * SceneData.CELL, z = SceneData.FAR_START + cz * SceneData.CELL;
		int h = data.farY[cz * SceneData.FAR + cx];
		return x >= 0 && z >= 0 && x < SceneData.SIZE && z < SceneData.SIZE && h >= 0 && h < SceneData.HEIGHT;
	}

	private void far() {
		for (int cz = 0; cz < SceneData.FAR; cz++) {
			for (int cx = 0; cx < SceneData.FAR; cx++) {
				int i = cz * SceneData.FAR + cx;
				int h = data.farY[i];
				float x = SceneData.FAR_START + cx * SceneData.CELL, z = SceneData.FAR_START + cz * SceneData.CELL;
				if (h == SceneData.NO_HEIGHT || covered(cx, cz)) {
					continue;
				}
				var state = level.palette[data.farBlock[i]];
				if (state.isAir()) {
					continue;
				}
				float[][] sprites = sprites(state);
				boolean water = state.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
				int tint = data.farTint[i] | 0xFF000000;
				float top = h + (water ? 0.89f : 1);
				float dx = x + 1 - camX, dz = z + 1 - camZ;
				boolean near = dx * dx + dz * dz < 110 * 110;
				int flag = water ? WATER : 0;
				int step = near ? 1 : 2;
				for (int a = 0; a < 2; a += step) {
					for (int b = 0; b < 2; b += step) {
						flat(x + a, top, z + b, step, sprites[0], sprites[0][4] > 0 ? tint : -1, flag);
					}
				}
				for (var side : SIDES) {
					int ox = cx + side.getStepX(), oz = cz + side.getStepZ();
					if (ox < 0 || oz < 0 || ox >= SceneData.FAR || oz >= SceneData.FAR) {
						continue;
					}
					int other = data.farY[oz * SceneData.FAR + ox];
					if (other == SceneData.NO_HEIGHT || other >= h) {
						continue;
					}
					float y = top;
					float[] sprite = sprites[1];
					int color = sprites[1][4] > 0 ? tint : -1;
					for (int piece = 0; piece < 24 && y > other + 1; piece++) {
						float tall = Math.min(piece == 0 ? 1 : 2, y - other - 1);
						wall(x, y, z, tall, side, sprite, color, flag);
						y -= tall;
						sprite = sprites[2];
						color = sprites[2][4] > 0 ? tint : -1;
					}
				}
			}
		}
	}

	private void flat(float x, float y, float z, float size, float[] uv, int color, int flag) {
		solid.vertex(x, y, z, color, uv[0], uv[1], 0, 255, 0, flag, 0, 1, 0);
		solid.vertex(x, y, z + size, color, uv[0], uv[3], 0, 255, 0, flag, 0, 1, 0);
		solid.vertex(x + size, y, z + size, color, uv[2], uv[3], 0, 255, 0, flag, 0, 1, 0);
		solid.vertex(x + size, y, z, color, uv[2], uv[1], 0, 255, 0, flag, 0, 1, 0);
	}

	private void wall(float x, float y, float z, float tall, net.minecraft.core.Direction side, float[] uv, int color, int flag) {
		float nx = side.getStepX(), nz = side.getStepZ();
		float ax = nx > 0 ? x + 2 : x, az = nz > 0 ? z + 2 : z, bx = nx != 0 ? ax : x + 2, bz = nz != 0 ? az : z + 2;
		float v1 = tall < 1 ? uv[1] + (uv[3] - uv[1]) * tall : uv[3];
		// the pipeline draws both faces, so the order only has to be a ring
		solid.vertex(ax, y, az, color, uv[0], uv[1], 0, 235, 0, flag, nx, 0, nz);
		solid.vertex(ax, y - tall, az, color, uv[0], v1, 0, 215, 0, flag, nx, 0, nz);
		solid.vertex(bx, y - tall, bz, color, uv[2], v1, 0, 215, 0, flag, nx, 0, nz);
		solid.vertex(bx, y, bz, color, uv[2], uv[1], 0, 235, 0, flag, nx, 0, nz);
	}

	// see-through quads far to near, once: the camera hardly moves
	private void sort() {
		int quads = translucent.quads(), size = STRIDE * 4;
		if (quads < 2) {
			return;
		}
		ByteBuffer in = translucent.bytes;
		long[] keys = new long[quads];
		for (int q = 0; q < quads; q++) {
			float x = 0, y = 0, z = 0;
			for (int i = 0; i < 4; i++) {
				int at = q * size + i * STRIDE;
				x += in.getFloat(at) / 4;
				y += in.getFloat(at + 4) / 4;
				z += in.getFloat(at + 8) / 4;
			}
			float d = (x - camX) * (x - camX) + (y - camY) * (y - camY) + (z - camZ) * (z - camZ);
			keys[q] = (long) (1e7f - Math.min(9e6f, d * 16)) << 32 | q;
		}
		java.util.Arrays.sort(keys);
		ByteBuffer out = MemoryUtil.memAlloc(in.capacity());
		for (long key : keys) {
			MemoryUtil.memCopy(MemoryUtil.memAddress0(in) + (key & 0xFFFFFFFFL) * size, MemoryUtil.memAddress0(out) + out.position(), size);
			out.position(out.position() + size);
		}
		MemoryUtil.memFree(in);
		translucent.bytes = out;
	}

	// what each block casts in the shadow map, see SceneShadow.shapes
	static void shapes(SceneLevel level, float[][] shapes, boolean[] leaves) {
		for (int i = 0; i < shapes.length; i++) {
			var state = level.palette[i];
			leaves[i] = state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock;
			if (state.isAir() || !leaves[i] && !LobbyGpu.blocksMotion(state)) {
				continue;
			}
			if (leaves[i] || state.isSolidRender()) {
				shapes[i] = new float[0];
				continue;
			}
			var shape = state.getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO);
			if (shape.isEmpty() || !state.canOcclude() && net.minecraft.world.level.block.Block.isShapeFullBlock(shape)) {
				continue; // glass
			}
			var list = shape.toAabbs();
			float[] out = new float[list.size() * 6];
			int at = 0;
			for (var b : list) {
				out[at++] = (float) b.minX;
				out[at++] = (float) b.minY;
				out[at++] = (float) b.minZ;
				out[at++] = (float) b.maxX;
				out[at++] = (float) b.maxY;
				out[at++] = (float) b.maxZ;
			}
			shapes[i] = out;
		}
	}
}
*///?}
