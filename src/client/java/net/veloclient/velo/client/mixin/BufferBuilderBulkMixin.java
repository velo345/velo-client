package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.veloclient.velo.client.util.BulkVertexSink;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;

import java.nio.ByteOrder;
*///?}

/**
 * Bulk vertex reservation for {@link net.veloclient.velo.client.util.BulkVertexSink} (26.2). Does
 * exactly what {@code count} calls of vanilla's beginVertex would - same validation, same vertex
 * count and last-vertex pointer afterwards - in one buffer reservation.
 */
//? if >=26.2 {
/*@Mixin(BufferBuilder.class)
public abstract class BufferBuilderBulkMixin implements BulkVertexSink {

	@Shadow
	@Final
	private ByteBufferBuilder buffer;
	@Shadow
	private long vertexPointer;
	@Shadow
	private int vertices;
	@Shadow
	@Final
	private PrimitiveTopology primitiveTopology;
	@Shadow
	@Final
	private boolean entityFormat;
	@Shadow
	@Final
	private int vertexSize;
	@Shadow
	private int elementsToFill;
	@Shadow
	private boolean building;
	@Shadow
	@Final
	private int initialElementsToFill;

	@Override
	public long velo$reserveEntityVertices(int count) {
		// Anything unusual takes vanilla's path, which also produces vanilla's errors.
		if (count <= 0 || !entityFormat || !building || elementsToFill != 0 || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN
				|| vertexSize != ENTITY_VERTEX_SIZE || primitiveTopology == PrimitiveTopology.LINES
				|| vertices + count > 16777215) {
			return -1L;
		}
		long pointer = buffer.reserve(vertexSize * count);
		vertices += count;
		vertexPointer = pointer + (long) vertexSize * (count - 1);
		return pointer;
	}

	@Override
	public long velo$reserveRawVertices(int count) {
		if (count <= 0 || !building || elementsToFill != 0 || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN
				|| primitiveTopology == PrimitiveTopology.LINES || vertices + count > 16777215) {
			return -1L;
		}
		long pointer = buffer.reserve(vertexSize * count);
		vertices += count;
		vertexPointer = pointer + (long) vertexSize * (count - 1);
		return pointer;
	}

	@Override
	public long velo$reservePositionColorVertices(int count) {
		// Exactly POSITION_COLOR (GUI shapes): position at 0, colour at 12, nothing else to fill.
		if (count <= 0 || !building || elementsToFill != 0 || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN
				|| vertexSize != POSITION_COLOR_VERTEX_SIZE || primitiveTopology == PrimitiveTopology.LINES
				|| initialElementsToFill != 2 || vertices + count > 16777215) {
			// 16 bytes with only position (3 floats) + colour = POSITION_COLOR (elements[] moved package on 26.3)
			return -1L;
		}
		long pointer = buffer.reserve(vertexSize * count);
		vertices += count;
		vertexPointer = pointer + (long) vertexSize * (count - 1);
		return pointer;
	}
}
*///?} else if >=26.1 {
/*@Mixin(com.mojang.blaze3d.vertex.BufferBuilder.class)
public abstract class BufferBuilderBulkMixin implements net.veloclient.velo.client.util.BulkVertexSink {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private com.mojang.blaze3d.vertex.ByteBufferBuilder buffer;
	@org.spongepowered.asm.mixin.Shadow
	private long vertexPointer;
	@org.spongepowered.asm.mixin.Shadow
	private int vertices;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private com.mojang.blaze3d.vertex.VertexFormat.Mode mode;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private int vertexSize;
	@org.spongepowered.asm.mixin.Shadow
	private int elementsToFill;
	@org.spongepowered.asm.mixin.Shadow
	private boolean building;

	// 26.1 (2026-12-03): only the raw reservation the bulk glyph path uses, for quads; entity/position-colour callers keep
	// vanilla's per-vertex path here.
	@Override
	public long velo$reserveEntityVertices(int count) {
		return -1L;
	}

	@Override
	public long velo$reserveRawVertices(int count) {
		if (count <= 0 || !building || elementsToFill != 0 || java.nio.ByteOrder.nativeOrder() != java.nio.ByteOrder.LITTLE_ENDIAN
				|| mode != com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS || vertices + count > 16777215) {
			return -1L;
		}
		long pointer = buffer.reserve(vertexSize * count);
		vertices += count;
		vertexPointer = pointer + (long) vertexSize * (count - 1);
		return pointer;
	}
}
*///?} else {
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class BufferBuilderBulkMixin {
}
//?}
