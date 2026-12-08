package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import org.spongepowered.asm.mixin.Shadow;
//?}

/** Velo Turbo - GPU particles (1.21.11): lets {@code GpuParticles} read a layer's particle arrays. */
//? if >=1.21.11 && <26.1 {
@Mixin(targets = "net.minecraft.client.particle.BillboardParticleSubmittable$Vertices")
public abstract class TurboParticleStoreMixin implements net.veloclient.velo.client.modules.performance.ParticleStore {

	@Shadow
	private float[] floatData;
	@Shadow
	private int[] intData;
	@Shadow
	private int nextVertexIndex;

	@Override
	public float[] velo$floats() {
		return floatData;
	}

	@Override
	public int[] velo$ints() {
		return intData;
	}

	@Override
	public int velo$count() {
		return nextVertexIndex;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboParticleStoreMixin {
	// 1.21.11 only.
}
*///?}
