package net.veloclient.velo.client.modules.performance;

/** What {@link TerrainOcclusion} keeps on a Sodium render region: one bit per section that is left out. */
public interface OcclusionRegion {

	/** The 256 section bits, or null if nothing in this region is left out. */
	long[] velo$hidden();

	/** Sets the bits; true if they differ from before, so the region's draw batches have to be filled again. */
	boolean velo$hide(long a, long b, long c, long d, int epoch);

	int velo$epoch();
}
