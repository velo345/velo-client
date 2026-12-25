package net.veloclient.velo.client.cosmetics.render;

import net.veloclient.velo.client.util.BulkVertexSink;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

/**
 * Fast vertex output for the 3D cosmetics (bodywear, wings, pets): every mesh vertex is transformed once per frame (not
 * once per quad corner), then all quads go into the buffer in one go - straight into its memory (26.2+, BulkVertexSink),
 * or elsewhere through Sodium's bulk writer. Minecraft's per-vertex calls cost ~40 ns each and were most of a
 * third-person frame. Returns false when the buffer can't take either path; the caller then writes vertex by vertex.
 */
public final class CosmeticVertexWriter {

	/** One mesh transformed by one matrix: reused when another pass draws the same mesh with the same matrix (wings + glow). */
	private record Transformed(float[] data, Matrix4f m, float scale, float squeeze, float[] positions, byte[] normals, boolean[] done) {
	}

	private static final java.util.ArrayDeque<Transformed> RECENT = new java.util.ArrayDeque<>();

	/** Transforms the vertices {@code quads} uses (each once), or hands back what an earlier pass this frame already did. */
	private static Transformed transformed(int[] quads, int vertexCount, float[] data, int stride, int posOff, int nrmOff, float scale,
			float squeeze, Matrix4f m, Matrix3f n) {
		Transformed t = null;
		for (Transformed r : RECENT) {
			if (r.data() == data && r.scale() == scale && r.squeeze() == squeeze && r.m().equals(m) && r.positions().length >= vertexCount * 3) {
				t = r;
				break;
			}
		}
		if (t == null) {
			t = new Transformed(data, new Matrix4f(m), scale, squeeze, new float[vertexCount * 3], new byte[vertexCount * 3], new boolean[vertexCount]);
			RECENT.addFirst(t);
			if (RECENT.size() > 8) {
				RECENT.removeLast();
			}
		}
		float[] p = t.positions();
		byte[] nb = t.normals();
		boolean[] done = t.done();
		for (int k = 0; k < quads.length; k++) {
			int v = quads[k];
			if (done[v]) {
				continue;
			}
			done[v] = true;
			int i = v * stride;
			float x = data[i + posOff];
			if (squeeze != 0) {
				x = squeeze + (x - squeeze) * 0.75f;
			}
			x *= scale;
			float y = data[i + posOff + 1] * scale, z = data[i + posOff + 2] * scale;
			p[v * 3] = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
			p[v * 3 + 1] = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
			p[v * 3 + 2] = m.m02() * x + m.m12() * y + m.m22() * z + m.m32();
			float a = data[i + nrmOff], b = data[i + nrmOff + 1], c = data[i + nrmOff + 2];
			float nx = n.m00() * a + n.m10() * b + n.m20() * c;
			float ny = n.m01() * a + n.m11() * b + n.m21() * c;
			float nz = n.m02() * a + n.m12() * b + n.m22() * c;
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			float inv = len > 1e-6f ? 127f / len : 0f;
			nb[v * 3] = (byte) (int) (nx * inv);
			nb[v * 3 + 1] = (byte) (int) (ny * inv);
			nb[v * 3 + 2] = (byte) (int) (nz * inv);
		}
		return t;
	}

	private CosmeticVertexWriter() {
	}

	/**
	 * @param data      per-vertex floats: position at {@code posOff} (x,y,z), normal at {@code nrmOff}; {@code stride} floats each
	 * @param uv        texture coordinates (u,v) at {@code uvOff} with {@code uvStride} floats per vertex (may be {@code data})
	 * @param scale     position scale (1/16 for skin-pixel meshes)
	 * @param squeeze   bodywear slim-arm squeeze edge (0 = none)
	 * @param colors    per-vertex ARGB, or null to use {@code argb} everywhere
	 */
	public static boolean writeQuads(Object consumer, int[] quads, int vertexCount, float[] data, int stride, int posOff, int nrmOff,
			float[] uv, int uvStride, int uvOff, float scale, float squeeze, Matrix4f m, Matrix3f n, int argb, int[] colors,
			int overlay, int light) {
		if (quads.length == 0) {
			return false;
		}
		long direct = consumer instanceof BulkVertexSink sink ? sink.velo$reserveEntityVertices(quads.length) : -1L;
		Object sodium = direct == -1L ? sodiumWriter(consumer) : null;
		long pointer = sodium != null ? scratch(quads.length) : direct;
		if (pointer == -1L) {
			return false;
		}
		long start = pointer;
		Transformed t = transformed(quads, vertexCount, data, stride, posOff, nrmOff, scale, squeeze, m, n);
		float[] p = t.positions();
		byte[] nb = t.normals();
		int abgr = abgr(argb);
		long overlayLight = (overlay & 0xFFFFFFFFL) | (long) light << 32;
		for (int k = 0; k < quads.length; k++) {
			int v = quads[k];
			int i3 = v * 3;
			int iu = v * uvStride + uvOff;
			// little-endian (checked by the bulk sink): two values per 64-bit write
			MemoryUtil.memPutLong(pointer, (Float.floatToRawIntBits(p[i3]) & 0xFFFFFFFFL) | (long) Float.floatToRawIntBits(p[i3 + 1]) << 32);
			MemoryUtil.memPutLong(pointer + 8L, (Float.floatToRawIntBits(p[i3 + 2]) & 0xFFFFFFFFL)
					| (long) (colors == null ? abgr : abgr(colors[v])) << 32);
			MemoryUtil.memPutLong(pointer + 16L, (Float.floatToRawIntBits(uv[iu]) & 0xFFFFFFFFL) | (long) Float.floatToRawIntBits(uv[iu + 1]) << 32);
			MemoryUtil.memPutLong(pointer + 24L, overlayLight);
			MemoryUtil.memPutInt(pointer + 32L, (nb[i3] & 0xFF) | (nb[i3 + 1] & 0xFF) << 8 | (nb[i3 + 2] & 0xFF) << 16);
			pointer += BulkVertexSink.ENTITY_VERTEX_SIZE;
		}
		return sodium == null || push(sodium, start, quads.length);
	}

	/**
	 * Vertices already expanded per corner and rebuilt every frame (pets): written straight into the buffer, without the
	 * per-mesh transform cache above (keyed by array identity, which a reused per-frame array would fool) and without
	 * an index array. Normals in {@code data} must be unit length. An identity {@code m} (the usual world submit) skips
	 * the transform entirely.
	 */
	public static boolean writeExpanded(Object consumer, int count, float[] data, int stride, int posOff, int nrmOff, int uvOff,
			Matrix4f m, int argb, int overlay, int light) {
		if (count == 0) {
			return true;
		}
		long direct = consumer instanceof BulkVertexSink sink ? sink.velo$reserveEntityVertices(count) : -1L;
		Object sodium = direct == -1L ? sodiumWriter(consumer) : null;
		long pointer = sodium != null ? scratch(count) : direct;
		if (pointer == -1L) {
			return false;
		}
		long start = pointer;
		boolean identity = (m.properties() & Matrix4f.PROPERTY_IDENTITY) != 0;
		boolean translationOnly = !identity && (m.properties() & Matrix4f.PROPERTY_TRANSLATION) != 0;
		long colorBits = (long) abgr(argb) << 32;
		long overlayLight = (overlay & 0xFFFFFFFFL) | (long) light << 32;
		for (int v = 0, i = 0; v < count; v++, i += stride) {
			float x = data[i + posOff], y = data[i + posOff + 1], z = data[i + posOff + 2];
			float a = data[i + nrmOff], b = data[i + nrmOff + 1], c = data[i + nrmOff + 2];
			if (translationOnly) {
				x += m.m30();
				y += m.m31();
				z += m.m32();
			} else if (!identity) {
				float px = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
				float py = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
				float pz = m.m02() * x + m.m12() * y + m.m22() * z + m.m32();
				x = px;
				y = py;
				z = pz;
				float nx = m.m00() * a + m.m10() * b + m.m20() * c;
				float ny = m.m01() * a + m.m11() * b + m.m21() * c;
				float nz = m.m02() * a + m.m12() * b + m.m22() * c;
				float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
				float inv = len > 1e-6f ? 1f / len : 0f;
				a = nx * inv;
				b = ny * inv;
				c = nz * inv;
			}
			MemoryUtil.memPutLong(pointer, (Float.floatToRawIntBits(x) & 0xFFFFFFFFL) | (long) Float.floatToRawIntBits(y) << 32);
			MemoryUtil.memPutLong(pointer + 8L, (Float.floatToRawIntBits(z) & 0xFFFFFFFFL) | colorBits);
			MemoryUtil.memPutLong(pointer + 16L, (Float.floatToRawIntBits(data[i + uvOff]) & 0xFFFFFFFFL)
					| (long) Float.floatToRawIntBits(data[i + uvOff + 1]) << 32);
			MemoryUtil.memPutLong(pointer + 24L, overlayLight);
			MemoryUtil.memPutInt(pointer + 32L, ((int) (a * 127f) & 0xFF) | ((int) (b * 127f) & 0xFF) << 8 | ((int) (c * 127f) & 0xFF) << 16);
			pointer += BulkVertexSink.ENTITY_VERTEX_SIZE;
		}
		return sodium == null || push(sodium, start, count);
	}

	/** Aura particles and hand / foot effects through the bulk path (the A/B name is {@code auraBulk}, kill switch {@code -Dvelo.noAuraBulk}). */
	private static final boolean PARTICLES_ON = !Boolean.getBoolean("velo.noAuraBulk");
	private static final boolean PARTICLES_AB = net.veloclient.velo.client.util.PerfAB.listed("auraBulk");
	private static final org.joml.Vector3f PARTICLE_POINT = new org.joml.Vector3f();

	/**
	 * Pre-built particle vertices ({x, y, z, u, v, ARGB as raw float bits} per corner, {@code size} floats) transformed by {@code pose} and written
	 * straight into an ENTITY-format builder (or handed to Sodium's bulk writer) - the same bytes the per-vertex {@code addVertex(x, y, z, color, u, v, overlay, light, 0, 1, 0)} call writes.
	 * False when the builder can't take the bulk path (the caller then writes vertex by vertex).
	 */
	public static boolean writeParticles(Object consumer, float[] d, int size, Matrix4f pose, int overlay, int light) {
		if (!PARTICLES_ON || size <= 0 || PARTICLES_AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return false;
		}
		int count = size / 6;
		// 26.2+ writes into the buffer itself; older versions hand Sodium the finished vertices in one go.
		long direct = consumer instanceof BulkVertexSink sink ? sink.velo$reserveEntityVertices(count) : -1L;
		Object sodium = direct == -1L ? sodiumWriter(consumer) : null;
		long pointer = sodium != null ? scratch(count) : direct;
		if (pointer == -1L) {
			return false;
		}
		long start = pointer;
		org.joml.Vector3f p = PARTICLE_POINT;
		long overlayLight = (overlay & 0xFFFFFFFFL) | (long) light << 32;
		// the normal (0, 1, 0) packed the way BufferBuilder does it
		int normal = (int) (1f * 127f) & 0xFF;
		for (int i = 0; i < size; i += 6) {
			pose.transformPosition(d[i], d[i + 1], d[i + 2], p);
			MemoryUtil.memPutLong(pointer, (Float.floatToRawIntBits(p.x) & 0xFFFFFFFFL) | (long) Float.floatToRawIntBits(p.y) << 32);
			MemoryUtil.memPutLong(pointer + 8L, (Float.floatToRawIntBits(p.z) & 0xFFFFFFFFL) | (long) abgr(Float.floatToRawIntBits(d[i + 5])) << 32);
			MemoryUtil.memPutLong(pointer + 16L, (Float.floatToRawIntBits(d[i + 3]) & 0xFFFFFFFFL) | (long) Float.floatToRawIntBits(d[i + 4]) << 32);
			MemoryUtil.memPutLong(pointer + 24L, overlayLight);
			MemoryUtil.memPutInt(pointer + 32L, normal << 8);
			pointer += BulkVertexSink.ENTITY_VERTEX_SIZE;
		}
		return sodium == null || push(sodium, start, count);
	}

	private static long scratch;
	private static int scratchVertices;

	/** Room for {@code count} vertices before they go to Sodium (render thread only). */
	private static long scratch(int count) {
		if (count > scratchVertices) {
			scratchVertices = Math.max(count, 4096);
			scratch = MemoryUtil.nmemRealloc(scratch, (long) scratchVertices * BulkVertexSink.ENTITY_VERTEX_SIZE);
		}
		return scratch;
	}

	private static Object sodiumWriter(Object consumer) {
		return com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread() ? net.veloclient.velo.client.util.SodiumWriter.tryOf(consumer) : null;
	}

	private static boolean push(Object writer, long from, int count) {
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			//? if <26.1 {
			return net.veloclient.velo.client.util.SodiumWriter.push(writer, stack, from, count,
					net.minecraft.client.render.VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
			//?} else {
			/*return net.veloclient.velo.client.util.SodiumWriter.push(writer, stack, from, count, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			*///?}
		}
	}

	private static int abgr(int argb) {
		return argb & 0xFF00FF00 | (argb >> 16) & 0xFF | (argb & 0xFF) << 16;
	}
}
