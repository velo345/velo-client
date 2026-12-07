package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo: the back-to-front sort of blended meshes (the eyes layer of auras, wings glow and hand / foot effects, slime,
 * ...) done with one primitive sort. Vanilla sorts an int[] of quad numbers with a boxed-free but comparator-driven merge sort
 * ({@code IntArrays.mergeSort} + {@code Floats.compare}): with a crowd of cosmetics that was 10-14% of the render thread. Here
 * the distance (the very same {@code Vector3f.distanceSquared} call, so the same float) and the quad number go into one long
 * per quad, {@code Arrays.sort(long[])} orders them, and the quad number in the low bits keeps equal distances in their original
 * order exactly like the stable merge sort - the index buffer is identical. Only the camera-relative sort
 * ({@code VertexSorting.DISTANCE_TO_ORIGIN}) takes this path; any other sorting runs vanilla's code.
 * Kill switch {@code -Dvelo.noFastSort=true}; A/B name {@code fastSort}.
 */
//? if >=26.1 {
/*@Mixin(targets = "com.mojang.blaze3d.vertex.MeshData$SortState")
public abstract class TurboVertexSortMixin {

	private static final boolean ENABLED = !Boolean.getBoolean("velo.noFastSort");
	private static final boolean AB = net.veloclient.velo.client.util.PerfAB.listed("fastSort");
	private static final Vector3f ORIGIN = new Vector3f();
	private static final Vector3f POINT = new Vector3f();
	private static long[] keys = new long[1024];
	private static int[] ka = new int[1024], ia = new int[1024], kb = new int[1024], ib = new int[1024];
	private static final int[] COUNT = new int[2048];
	// Below this many quads one Arrays.sort over (key, number) longs is cheaper than three radix passes.
	private static final int RADIX_FROM = Integer.getInteger("velo.sortRadixFrom", 1500);
	private static final boolean CHECK = Boolean.getBoolean("velo.sortCheck");
	private static long checked;
	private static final boolean STATS = Boolean.getBoolean("velo.sortStats");
	private static long statCalls, statQuads, statAt;
	private static int statMax;

	@WrapOperation(method = {"buildSortedIndexBuffer", "writeSortedIndexBuffer"}, at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vertex/VertexSorting;sort(Lcom/mojang/blaze3d/vertex/CompactVectorArray;)[I"), require = 0)
	private int[] velo$fastSort(VertexSorting sorting, CompactVectorArray centroids, Operation<int[]> original) {
		if (!ENABLED || sorting != VertexSorting.DISTANCE_TO_ORIGIN || AB && net.veloclient.velo.client.util.PerfAB.offPhase
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return original.call(sorting, centroids);
		}
		int n = centroids.size();
		if (STATS) {
			statCalls++;
			statQuads += n;
			statMax = Math.max(statMax, n);
			long now = System.currentTimeMillis();
			if (now - statAt > 5000) {
				if (statAt != 0) {
					net.veloclient.velo.VeloClient.LOGGER.info("[sortstats] sorts={} quads={} avg={} max={}", statCalls, statQuads, statQuads / Math.max(1, statCalls), statMax);
				}
				statAt = now;
				statCalls = 0;
				statQuads = 0;
				statMax = 0;
			}
		}
		int[] fast = n < RADIX_FROM ? small(centroids, n) : radix(centroids, n);
		if (CHECK) {
			int[] reference = original.call(sorting, centroids);
			if (!java.util.Arrays.equals(fast, reference)) {
				net.veloclient.velo.VeloClient.LOGGER.error("[sortCheck] MISMATCH with {} quads", n);
			} else if (++checked % 500 == 1) {
				net.veloclient.velo.VeloClient.LOGGER.info("[sortCheck] ok ({} sorts compared, latest {} quads)", checked, n);
			}
			return reference;
		}
		return fast;
	}

	private static int[] small(CompactVectorArray centroids, int n) {
		if (keys.length < n) {
			keys = new long[Math.max(n, keys.length * 2)];
		}
		long[] k = keys;
		Vector3f p = POINT;
		for (int i = 0; i < n; i++) {
			int bits = Float.floatToIntBits(ORIGIN.distanceSquared(centroids.get(i, p)));
			// signed-int order of the key = Float.compare order; the complement turns it into "farthest first"
			int key = bits ^ ((bits >> 31) & 0x7fffffff);
			k[i] = (long) ~key << 32 | i;
		}
		java.util.Arrays.sort(k, 0, n);
		int[] out = new int[n];
		for (int i = 0; i < n; i++) {
			out[i] = (int) k[i];
		}
		return out;
	}

	// Stable LSD radix sort (3 passes of 11 bits) of (key, quad number): the same order as the stable merge sort, in linear time.
	private static int[] radix(CompactVectorArray centroids, int n) {
		if (ka.length < n) {
			int size = Math.max(n, ka.length * 2);
			ka = new int[size];
			ia = new int[size];
			kb = new int[size];
			ib = new int[size];
		}
		int[] k0 = ka, i0 = ia, k1 = kb, i1 = ib;
		Vector3f p = POINT;
		for (int i = 0; i < n; i++) {
			int bits = Float.floatToIntBits(ORIGIN.distanceSquared(centroids.get(i, p)));
			int key = bits ^ ((bits >> 31) & 0x7fffffff);
			// unsigned ascending order of this value = farthest first
			k0[i] = ~key ^ 0x80000000;
			i0[i] = i;
		}
		int[] count = COUNT;
		for (int shift = 0; shift < 33; shift += 11) {
			java.util.Arrays.fill(count, 0);
			for (int i = 0; i < n; i++) {
				count[(k0[i] >>> shift) & 2047]++;
			}
			int sum = 0;
			for (int d = 0; d < 2048; d++) {
				int c = count[d];
				count[d] = sum;
				sum += c;
			}
			for (int i = 0; i < n; i++) {
				int at = count[(k0[i] >>> shift) & 2047]++;
				k1[at] = k0[i];
				i1[at] = i0[i];
			}
			int[] t = k0;
			k0 = k1;
			k1 = t;
			t = i0;
			i0 = i1;
			i1 = t;
		}
		return java.util.Arrays.copyOf(i0, n);
	}
}
*///?} else {
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class TurboVertexSortMixin {
}
//?}
