package net.veloclient.legacy.ui;

import net.minecraft.client.render.vertex.BufferBuilder;
import net.veloclient.legacy.mixin.BufferBuilderAccessor;

import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * Vertices collected in a reused int array and copied into the Tesselator in one go: the same bytes that
 * {@code vertex().texture().color().nextVertex()} writes, without the per-element bookkeeping.
 */
public final class Verts {

	private int[] data = new int[4096];
	private int size;
	private final int stride;

	/** @param stride ints per vertex: 4 for POSITION_COLOR, 6 for POSITION_TEX_COLOR */
	public Verts(int stride) {
		this.stride = stride;
	}

	public boolean isEmpty() {
		return size == 0;
	}

	private void room() {
		if (size + stride > data.length) {
			data = Arrays.copyOf(data, data.length * 2);
		}
	}

	/** The colour as its bytes lie in the buffer (R, G, B, A on little-endian machines). */
	public static int packed(int r, int g, int b, int a) {
		return java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN ? a << 24 | b << 16 | g << 8 | r
				: r << 24 | g << 16 | b << 8 | a;
	}

	public void color(float x, float y, float z, int argb) {
		room();
		data[size++] = Float.floatToRawIntBits(x);
		data[size++] = Float.floatToRawIntBits(y);
		data[size++] = Float.floatToRawIntBits(z);
		data[size++] = packed((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, (argb >>> 24) & 0xFF);
	}

	public void textured(float x, float y, float u, float v, int packedColor) {
		room();
		data[size++] = Float.floatToRawIntBits(x);
		data[size++] = Float.floatToRawIntBits(y);
		data[size++] = 0;
		data[size++] = Float.floatToRawIntBits(u);
		data[size++] = Float.floatToRawIntBits(v);
		data[size++] = packedColor;
	}

	/** Appends everything to {@code b} (between its begin and end, matching format) and empties this. */
	public void into(BufferBuilder b) {
		BufferBuilderAccessor a = (BufferBuilderAccessor) b;
		int at = a.velo$vertexCount() * stride;
		a.velo$intBuffer().position(at);
		a.velo$grow(size + stride);
		IntBuffer ints = a.velo$intBuffer();
		ints.position(at);
		ints.put(data, 0, size);
		a.velo$setVertexCount(a.velo$vertexCount() + size / stride);
		size = 0;
	}
}
