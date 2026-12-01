package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.veloclient.velo.client.modules.performance.PerformanceBoostModule;
import net.veloclient.velo.client.util.BulkVertexSink;
import org.lwjgl.system.MemoryUtil;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Transforms each distinct corner of an entity-model cube once per draw instead of once per face
 * vertex (26.x; on 1.21.11 Sodium already covers this).
 *
 * Vanilla's Cube#compile runs the pose matrix over all 24 face vertices of a cube, but a cube has
 * only 8 distinct corners - every corner is shared by three faces. Every mob, player, armor piece
 * and block entity model goes through here each frame, so this was one of the largest render-
 * thread costs with many entities around. Same inputs through the same matrix call give the
 * bit-identical vertex positions, so the output is exactly vanilla's.
 */
//? if >=26.1 {
/*@Mixin(ModelPart.Cube.class)
public abstract class ModelCubeCornerMixin {

	@Shadow
	@Final
	public ModelPart.Polygon[] polygons;

	// Distinct corner positions (x, y, z triples, already divided into world units) and, for each
	// face vertex in polygon order, the index of its corner. Built on first use; cubes never change.
	@Unique
	private float[] velo$corners;
	@Unique
	private int[] velo$cornerOf;
	// Flat copies for the direct writer (2026-12-01): each face vertex's u, v and each polygon's vertex count, so the hot
	// loop reads two flat arrays instead of chasing polygon -> vertex records. velo$firstPolygon notices a replaced array.
	@Unique
	private float[] velo$uv;
	@Unique
	private int[] velo$polySize;
	@Unique
	private Object velo$firstPolygon;

	// Scratch owned by the render thread: no float[] + Vector3f per cube per
	// frame any more - those were ~18% of everything the 26.2 render thread allocated with a crowd in view. Any other
	// thread allocates its own, exactly as before. -Dvelo.noCubeScratch=true always allocates.
	@Unique
	private static final boolean VELO$SCRATCH = !Boolean.getBoolean("velo.noCubeScratch");
	@Unique
	private static volatile Thread velo$scratchOwner;
	@Unique
	private static float[] velo$scratchCorners = new float[24];
	@Unique
	private static final Vector3f VELO$SCRATCH_VEC = new Vector3f();

	@Inject(method = "compile", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$compileSharedCorners(PoseStack.Pose pose, VertexConsumer builder, int lightCoords, int overlayCoords,
			int color, CallbackInfo ci) {
		if (!PerformanceBoostModule.fastDrawPath) {
			return;
		}
		int[] cornerOf = velo$cornerOf;
		float[] corners = velo$corners;
		if (cornerOf == null || velo$firstPolygon != (polygons.length > 0 ? polygons[0] : null)) {
			velo$buildCorners();
			cornerOf = velo$cornerOf;
			corners = velo$corners;
		}
		int cornerCount = corners.length / 3;
		Matrix4f matrix = pose.pose();
		Vector3f scratch;
		float[] transformed;
		Thread me = Thread.currentThread();
		if (VELO$SCRATCH && (velo$scratchOwner == me || velo$scratchOwner == null && velo$claimScratch(me))) {
			scratch = VELO$SCRATCH_VEC;
			transformed = velo$scratchCorners;
			if (transformed.length < corners.length) {
				transformed = velo$scratchCorners = new float[corners.length];
			}
		} else {
			scratch = new Vector3f();
			transformed = new float[corners.length];
		}
		for (int i = 0; i < cornerCount; i++) {
			int at = i * 3;
			matrix.transformPosition(corners[at], corners[at + 1], corners[at + 2], scratch);
			transformed[at] = scratch.x();
			transformed[at + 1] = scratch.y();
			transformed[at + 2] = scratch.z();
		}
		if (builder instanceof BulkVertexSink sink) {
			long pointer = sink.velo$reserveEntityVertices(cornerOf.length);
			if (pointer != -1L) {
				velo$writeDirect(pointer, pose, transformed, cornerOf, color, overlayCoords, lightCoords, scratch);
				ci.cancel();
				return;
			}
		}
		int k = 0;
		for (ModelPart.Polygon polygon : polygons) {
			Vector3f normal = pose.transformNormal(polygon.normal(), scratch);
			float nx = normal.x();
			float ny = normal.y();
			float nz = normal.z();
			for (ModelPart.Vertex vertex : polygon.vertices()) {
				int at = cornerOf[k++] * 3;
				builder.addVertex(transformed[at], transformed[at + 1], transformed[at + 2], color, vertex.u(), vertex.v(),
						overlayCoords, lightCoords, nx, ny, nz);
			}
		}
		ci.cancel();
	}

	@Unique
	private static synchronized boolean velo$claimScratch(Thread me) {
		// only the render thread owns the shared scratch; any other thread keeps allocating its own
		if (velo$scratchOwner == null && "Render thread".equals(me.getName())) {
			velo$scratchOwner = me;
		}
		return velo$scratchOwner == me;
	}

	// Writes every face vertex straight into reserved ENTITY-format memory, byte for byte what
	// BufferBuilder's own entity fast path writes per vertex (26.2 only; see BulkVertexSink).
	// The three normal bytes go out as one int (byte 35 is the format's padding, written as 0).
	@Unique
	private void velo$writeDirect(long pointer, PoseStack.Pose pose, float[] transformed, int[] cornerOf, int color,
			int overlayCoords, int lightCoords, Vector3f scratch) {
		int abgr = ARGB.toABGR(color);
		if (!VELO$FLAT_WRITE) {
			velo$writeDirectRecords(pointer, pose, transformed, cornerOf, abgr, overlayCoords, lightCoords, scratch);
			return;
		}
		float[] uv = velo$uv;
		int[] polySize = velo$polySize;
		ModelPart.Polygon[] polys = polygons;
		int k = 0;
		for (int p = 0; p < polys.length; p++) {
			Vector3f normal = pose.transformNormal(polys[p].normal(), scratch);
			int packedNormal = (velo$normalByte(normal.x()) & 0xFF) | (velo$normalByte(normal.y()) & 0xFF) << 8
					| (velo$normalByte(normal.z()) & 0xFF) << 16;
			if (!VELO$LITTLE_ENDIAN) {
				packedNormal = Integer.reverseBytes(packedNormal);
			}
			for (int end = k + polySize[p]; k < end; k++) {
				int at = cornerOf[k] * 3;
				MemoryUtil.memPutFloat(pointer, transformed[at]);
				MemoryUtil.memPutFloat(pointer + 4L, transformed[at + 1]);
				MemoryUtil.memPutFloat(pointer + 8L, transformed[at + 2]);
				MemoryUtil.memPutInt(pointer + 12L, abgr);
				MemoryUtil.memPutFloat(pointer + 16L, uv[k * 2]);
				MemoryUtil.memPutFloat(pointer + 20L, uv[k * 2 + 1]);
				MemoryUtil.memPutInt(pointer + 24L, overlayCoords);
				MemoryUtil.memPutInt(pointer + 28L, lightCoords);
				MemoryUtil.memPutInt(pointer + 32L, packedNormal);
				pointer += BulkVertexSink.ENTITY_VERTEX_SIZE;
			}
		}
	}

	// The pre-2026-12-01 writer (per polygon / vertex record, three normal bytes): -Dvelo.noCubeFlatWrite=true.
	@Unique
	private static final boolean VELO$FLAT_WRITE = !Boolean.getBoolean("velo.noCubeFlatWrite");

	@Unique
	private void velo$writeDirectRecords(long pointer, PoseStack.Pose pose, float[] transformed, int[] cornerOf, int abgr,
			int overlayCoords, int lightCoords, Vector3f scratch) {
		int k = 0;
		for (ModelPart.Polygon polygon : polygons) {
			Vector3f normal = pose.transformNormal(polygon.normal(), scratch);
			byte nx = velo$normalByte(normal.x());
			byte ny = velo$normalByte(normal.y());
			byte nz = velo$normalByte(normal.z());
			for (ModelPart.Vertex vertex : polygon.vertices()) {
				int at = cornerOf[k++] * 3;
				MemoryUtil.memPutFloat(pointer, transformed[at]);
				MemoryUtil.memPutFloat(pointer + 4L, transformed[at + 1]);
				MemoryUtil.memPutFloat(pointer + 8L, transformed[at + 2]);
				MemoryUtil.memPutInt(pointer + 12L, abgr);
				MemoryUtil.memPutFloat(pointer + 16L, vertex.u());
				MemoryUtil.memPutFloat(pointer + 20L, vertex.v());
				MemoryUtil.memPutInt(pointer + 24L, overlayCoords);
				MemoryUtil.memPutInt(pointer + 28L, lightCoords);
				MemoryUtil.memPutByte(pointer + 32L, nx);
				MemoryUtil.memPutByte(pointer + 33L, ny);
				MemoryUtil.memPutByte(pointer + 34L, nz);
				pointer += BulkVertexSink.ENTITY_VERTEX_SIZE;
			}
		}
	}

	@Unique
	private static final boolean VELO$LITTLE_ENDIAN = java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN;

	@Unique
	private static byte velo$normalByte(float c) {
		return (byte) ((int) (Mth.clamp(c, -1.0F, 1.0F) * 127.0F) & 0xFF);
	}

	@Unique
	private void velo$buildCorners() {
		int vertexCount = 0;
		for (ModelPart.Polygon polygon : polygons) {
			vertexCount += polygon.vertices().length;
		}
		float[] unique = new float[vertexCount * 3];
		int[] cornerOf = new int[vertexCount];
		float[] uv = new float[vertexCount * 2];
		int[] polySize = new int[polygons.length];
		for (int p = 0; p < polygons.length; p++) {
			polySize[p] = polygons[p].vertices().length;
		}
		int uniqueCount = 0;
		int k = 0;
		for (ModelPart.Polygon polygon : polygons) {
			for (ModelPart.Vertex vertex : polygon.vertices()) {
				float x = vertex.worldX();
				float y = vertex.worldY();
				float z = vertex.worldZ();
				uv[k * 2] = vertex.u();
				uv[k * 2 + 1] = vertex.v();
				int found = -1;
				for (int i = 0; i < uniqueCount; i++) {
					int at = i * 3;
					// Bitwise equality, so -0.0/0.0 or NaN never merge two positions vanilla would transform differently.
					if (Float.floatToRawIntBits(unique[at]) == Float.floatToRawIntBits(x)
							&& Float.floatToRawIntBits(unique[at + 1]) == Float.floatToRawIntBits(y)
							&& Float.floatToRawIntBits(unique[at + 2]) == Float.floatToRawIntBits(z)) {
						found = i;
						break;
					}
				}
				if (found < 0) {
					found = uniqueCount++;
					unique[found * 3] = x;
					unique[found * 3 + 1] = y;
					unique[found * 3 + 2] = z;
				}
				cornerOf[k++] = found;
			}
		}
		velo$corners = java.util.Arrays.copyOf(unique, uniqueCount * 3);
		velo$uv = uv;
		velo$polySize = polySize;
		velo$firstPolygon = polygons.length > 0 ? polygons[0] : null;
		velo$cornerOf = cornerOf; // published last: a concurrent first call just builds it twice
	}
}
*///?} else {
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class ModelCubeCornerMixin {
}
//?}
