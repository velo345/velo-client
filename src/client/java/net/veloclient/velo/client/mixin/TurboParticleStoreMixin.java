package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.9 {
import org.spongepowered.asm.mixin.Shadow;
//?}

/** Velo Turbo - GPU particles: lets {@code GpuParticles} read a layer's particle arrays. */
//? if >=1.21.9 && <26.1 {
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
//?} else if >=26.1 {
/*@Mixin(targets = "net.minecraft.client.renderer.state.level.QuadParticleRenderState$Storage")
public abstract class TurboParticleStoreMixin implements net.veloclient.velo.client.modules.performance.ParticleStore {

	@Shadow
	private float[] floatValues;
	@Shadow
	private int[] intValues;
	@Shadow
	private int currentParticleIndex;

	@Override
	public float[] velo$floats() {
		return floatValues;
	}

	@Override
	public int[] velo$ints() {
		return intValues;
	}

	@Override
	public int velo$count() {
		return currentParticleIndex;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboParticleStoreMixin {
	// 1.21.10 and newer only.
}
*///?}
