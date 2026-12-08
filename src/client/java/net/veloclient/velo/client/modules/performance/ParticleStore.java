package net.veloclient.velo.client.modules.performance;

/** The game's per-layer particle arrays (1.21.11: BillboardParticleSubmittable$Vertices), for {@link GpuParticles}. */
public interface ParticleStore {

	/** 12 per particle: x, y, z, the quaternion, size, u0, u1, v0, v1. */
	float[] velo$floats();

	/** 2 per particle: colour, light. */
	int[] velo$ints();

	int velo$count();
}
