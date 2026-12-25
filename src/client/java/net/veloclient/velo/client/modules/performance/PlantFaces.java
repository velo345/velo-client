package net.veloclient.velo.client.modules.performance;

//? if >=1.21.11 {
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
//? if >=26.2 {
/*import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
*///?} else {
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
//?}
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
//?}

/**
 * Crossed plants (grass, flowers, saplings...) are two diagonal planes with a front and a back each, so half of their
 * faces always point away from the camera. The GPU throws those out, but only after working through their vertices.
 * Sodium leaves faces that point away out of the draw list for the six block directions only; this does it for the four
 * diagonal ones. At meshing time the diagonal faces move to the end of the section's "no direction" group, sorted by
 * where they look; when the draw list is made, a group that faces away from everywhere in the camera's own section is
 * left out. The picture is the same. Off with shaders (they move plants and look from the sun).
 * {@code -Dvelo.noPlantCull=true} turns it off.
 */
public final class PlantFaces {

	private PlantFaces() {
	}

	//? if >=1.21.11 {
	public static final boolean ON = !Boolean.getBoolean("velo.noPlantCull") && !Boolean.getBoolean("velo.turboOff");
	private static final int STRIDE = 20; // Sodium's compact vertex
	private static final int UNASSIGNED = ModelQuadFacing.UNASSIGNED.ordinal();

	/** Vertex counts of a mesh's "no direction" group after sorting: the rest first, then the four diagonals. */
	private record Groups(int rest, int[] counts, float[] nearest) {
	}

	private record Placed(Groups groups, int section) {
	}

	// meshes are built on worker threads and uploaded later (or dropped): keyed by the mesh's own segment array
	private static final java.util.Map<int[], Groups> BUILT = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
	// render thread: by the address of the section's draw data
	private static final Long2ObjectOpenHashMap<Placed> PLACED = new Long2ObjectOpenHashMap<>();
	private static boolean usable;
	private static int cameraX;
	private static int cameraZ;
	private static int regionX;
	private static int regionZ;

	// ---------------------------------------------------------------- meshing

	public static void sort(BuiltSectionMeshParts mesh) {
		if (!ON) {
			return;
		}
		int[] segments = mesh.getVertexSegments();
		int total = 0;
		int first = -1;
		int count = 0;
		for (int i = 0; i + 1 < segments.length; i += 2) {
			if (first < 0 && segments[i + 1] == UNASSIGNED && segments[i] > 0) {
				first = total;
				count = segments[i];
			}
			total += segments[i];
		}
		java.nio.ByteBuffer data = mesh.getVertexData().getDirectBuffer();
		if (first < 0 || (count & 3) != 0 || data.capacity() != total * STRIDE) {
			return;
		}
		java.nio.ByteBuffer vertices = data.duplicate().order(java.nio.ByteOrder.nativeOrder());
		int quads = count / 4;
		byte[] group = new byte[quads];
		int[] size = new int[5];
		float[] nearest = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
		float[] p = new float[9];
		for (int q = 0; q < quads; q++) {
			for (int v = 0; v < 3; v++) {
				int at = (first + q * 4 + v) * STRIDE;
				int high = vertices.getInt(at);
				int low = vertices.getInt(at + 4);
				for (int axis = 0; axis < 3; axis++) {
					int packed = (high >>> axis * 10 & 0x3FF) << 10 | low >>> axis * 10 & 0x3FF;
					p[v * 3 + axis] = packed * (32f / (1 << 20)) - 8f;
				}
			}
			float ax = p[3] - p[0], ay = p[4] - p[1], az = p[5] - p[2];
			float bx = p[6] - p[0], by = p[7] - p[1], bz = p[8] - p[2];
			float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
			float length = Math.max(Math.abs(nx), Math.abs(nz));
			// upright and at 45 degrees; anything else stays where it is and is always drawn
			if (length > 1e-4f && Math.abs(ny) <= length * 0.01f && Math.abs(Math.abs(nx) - Math.abs(nz)) <= length * 0.01f) {
				int diagonal = (nx > 0 ? 0 : 1) | (nz > 0 ? 0 : 2);
				group[q] = (byte) (diagonal + 1);
				nearest[diagonal] = Math.min(nearest[diagonal], (nx > 0 ? p[0] : -p[0]) + (nz > 0 ? p[2] : -p[2]));
			}
			size[group[q]]++;
		}
		if (size[0] == quads) {
			return;
		}
		int base = first * STRIDE;
		byte[] before = new byte[count * STRIDE];
		data.duplicate().position(base).get(before);
		java.nio.ByteBuffer out = data.duplicate();
		out.position(base);
		for (int g = 0; g < 5; g++) {
			for (int q = 0; q < quads; q++) {
				if (group[q] == g) {
					out.put(before, q * 4 * STRIDE, 4 * STRIDE);
				}
			}
		}
		BUILT.put(segments, new Groups(size[0] * 4, new int[] {size[1] * 4, size[2] * 4, size[3] * 4, size[4] * 4}, nearest));
	}

	// ---------------------------------------------------------------- uploading

	public static void placed(long pointer, int section, int[] segments) {
		Groups groups = ON ? BUILT.get(segments) : null;
		if (groups == null) {
			PLACED.remove(pointer);
		} else {
			PLACED.put(pointer, new Placed(groups, section));
		}
	}

	public static void removed(long pointer) {
		PLACED.remove(pointer);
	}

	// ---------------------------------------------------------------- drawing

	/** Where a draw list was made from; a list made from elsewhere has to be made again. 0 = nothing left out of it. */
	public static long cameraKey(double x, double z) {
		long sectionX = (int) Math.floor(x) >> 4;
		long sectionZ = (int) Math.floor(z) >> 4;
		return 1L << 62 | (sectionX & 0x3FFFFFFFL) << 32 | sectionZ & 0xFFFFFFFFL;
	}

	public static boolean wanted(boolean translucent) {
		return ON && !translucent && !PLACED.isEmpty() && !net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()
				&& net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook == null
				&& !net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering
				&& !net.veloclient.velo.client.util.IrisPack.inUse();
	}

	/** Before a region's draw list is filled. */
	public static void filling(boolean allowed, long camera, int regionChunkX, int regionChunkZ) {
		usable = allowed;
		cameraX = (int) (camera >>> 32) << 2 >> 2;
		cameraZ = (int) camera;
		regionX = regionChunkX;
		regionZ = regionChunkZ;
	}

	/** Writes the section's draw commands without the planes that face away; false leaves them to Sodium. */
	public static boolean emit(MultiDrawBatch batch, long pointer, int visible) {
		if (!usable) {
			return false;
		}
		Placed placed = PLACED.get(pointer);
		if (placed == null) {
			return false;
		}
		// the camera's section as seen from this section, with a block of slack
		float lowX = (cameraX - regionX - LocalSectionIndex.unpackX(placed.section)) * 16f - 1f;
		float lowZ = (cameraZ - regionZ - LocalSectionIndex.unpackZ(placed.section)) * 16f - 1f;
		float highX = lowX + 18f;
		float highZ = lowZ + 18f;
		Groups groups = placed.groups;
		int away = 0;
		for (int g = 0; g < 4; g++) {
			if (groups.counts[g] > 0 && ((g & 1) == 0 ? highX : -lowX) + ((g & 2) == 0 ? highZ : -lowZ) < groups.nearest[g]) {
				away |= 1 << g;
			}
		}
		if (away == 0) {
			return false;
		}
		//? if >=26.2 {
		/*long element = SectionRenderDataUnsafe.getBaseElement(pointer);
		*///?} else {
		long element = SectionRenderDataUnsafe.getBaseElement(pointer) << 2;
		//?}
		long facings = SectionRenderDataUnsafe.getFacingList(pointer);
		long vertex = SectionRenderDataUnsafe.getBaseVertex(pointer);
		long run = 0;
		for (int i = 0; i < ModelQuadFacing.COUNT; i++) {
			long count = SectionRenderDataUnsafe.getVertexCount(pointer, i);
			if (count == 0) {
				continue;
			}
			int facing = (int) (facings >>> i * 8) & 0xFF;
			boolean seen = (visible >>> facing & 1) != 0;
			if (facing != UNASSIGNED || !seen) {
				if (seen) {
					run += count;
				} else {
					flush(batch, element, vertex - run, run);
					run = 0;
				}
				vertex += count;
				continue;
			}
			run += groups.rest;
			vertex += groups.rest;
			for (int g = 0; g < 4; g++) {
				int part = groups.counts[g];
				if ((away >>> g & 1) == 0) {
					run += part;
				} else {
					flush(batch, element, vertex - run, run);
					run = 0;
				}
				vertex += part;
			}
		}
		flush(batch, element, vertex - run, run);
		return true;
	}

	private static void flush(MultiDrawBatch batch, long element, long baseVertex, long vertices) {
		if (vertices == 0) {
			return;
		}
		int at = batch.size++;
		//? if >=26.2 {
		/*batch.put(at, (int) ((vertices >> 2) * 6), (int) baseVertex, element);
		*///?} else {
		org.lwjgl.system.MemoryUtil.memPutInt(batch.pElementCount + (long) at * 4, (int) ((vertices >> 2) * 6));
		org.lwjgl.system.MemoryUtil.memPutInt(batch.pBaseVertex + (long) at * 4, (int) baseVertex);
		org.lwjgl.system.MemoryUtil.memPutAddress(batch.pElementPointer + ((long) at << org.lwjgl.system.Pointer.POINTER_SHIFT), element);
		//?}
	}
	//?}
}
