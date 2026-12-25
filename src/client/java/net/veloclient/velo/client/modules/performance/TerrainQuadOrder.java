package net.veloclient.velo.client.modules.performance;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Velo Turbo - terrain quad order (Sodium). A section's quads are stored per face direction, in the order the blocks were
 * walked. A face pointing towards +X can only be seen from a larger X, so of all the planes in that list the one with the
 * largest X is always the nearest - no matter where the camera is. Storing each list nearest plane first lets the depth
 * test throw away covered pixels before they are textured. It costs a small sort on the meshing thread, nothing per frame.
 *
 * <p>Planes are grouped per block and the groups sorted; inside a group the original order stays, so quads that share (or
 * nearly share) a plane - the grass side overlay, resource pack decals - are drawn in the same order as before. Only
 * opaque and cutout geometry in Sodium's own compact vertex format; translucent quads and shader mods' formats are left
 * alone. Off by default (it saved a little GPU time but no measurable FPS); try it with -Dvelo.quadOrder=true.
 */
public final class TerrainQuadOrder {

	public static final boolean ON = Boolean.getBoolean("velo.quadOrder") && !Boolean.getBoolean("velo.turboOff");
	/** Bytes per vertex of the format this reads (positions: 20 bits per axis, split over the first two ints). */
	public static final int STRIDE = 20;
	private static final int QUAD = STRIDE * 4;
	/** 20 bits cover 32 blocks. */
	private static final int UNITS_PER_BLOCK_SHIFT = 15;
	/** Group borders sit 0.7 of a block in, where block models have no planes. */
	private static final int BORDER = (int) (0.3f * (1 << UNITS_PER_BLOCK_SHIFT));
	private static final int GROUPS = 34;

	private static final class Scratch {
		byte[] group = new byte[4096];
		ByteBuffer copy = ByteBuffer.allocateDirect(4096 * QUAD).order(ByteOrder.nativeOrder());
		final int[] start = new int[GROUPS];
	}

	private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

	private TerrainQuadOrder() {
	}

	/**
	 * Reorders one direction's quads in place.
	 *
	 * @param vertices the direction's vertex data, starting at its first vertex
	 * @param facing   0 +X, 1 +Y, 2 +Z, 3 -X, 4 -Y, 5 -Z
	 */
	public static void order(ByteBuffer vertices, int vertexCount, int facing) {
		int quads = vertexCount / 4;
		if (quads < 2) {
			return;
		}
		ByteBuffer data = vertices.slice().order(ByteOrder.nativeOrder());
		Scratch scratch = SCRATCH.get();
		if (scratch.group.length < quads) {
			int size = Integer.highestOneBit(quads - 1) << 1;
			scratch.group = new byte[size];
			scratch.copy = ByteBuffer.allocateDirect(size * QUAD).order(ByteOrder.nativeOrder());
		}
		byte[] group = scratch.group;
		int[] start = scratch.start;
		java.util.Arrays.fill(start, 0);
		int shift = facing % 3 * 10;
		boolean positive = facing < 3;
		boolean sorted = true;
		int previous = 0;
		for (int i = 0; i < quads; i++) {
			int high = data.getInt(i * QUAD);
			int low = data.getInt(i * QUAD + 4);
			int coordinate = (high >>> shift & 1023) << 10 | low >>> shift & 1023;
			int g = coordinate + BORDER >>> UNITS_PER_BLOCK_SHIFT;
			if (positive) {
				g = GROUPS - 2 - g;
			}
			sorted &= g >= previous;
			previous = g;
			group[i] = (byte) g;
			start[g]++;
		}
		if (sorted) {
			return;
		}
		int next = 0;
		for (int g = 0; g < GROUPS; g++) {
			int count = start[g];
			start[g] = next;
			next += count;
		}
		ByteBuffer copy = scratch.copy;
		copy.put(0, data, 0, quads * QUAD);
		for (int i = 0; i < quads; i++) {
			data.put(start[group[i]]++ * QUAD, copy, i * QUAD, QUAD);
		}
	}
}
