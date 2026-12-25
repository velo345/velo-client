package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Velo Turbo - particle math on several cores: the layers of a submittable, so blocks can be put together. */
//? if >=1.21.9 && <26.1 {
@Mixin(net.minecraft.client.particle.BillboardParticleSubmittable.class)
public abstract class ParallelParticlesOutputMixin implements net.veloclient.velo.client.modules.performance.ParallelParticles.Output {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private java.util.Map<Object, Object> bufferByType;

	@org.spongepowered.asm.mixin.Shadow
	private int particles;

	@Override
	public java.util.Map<Object, Object> velo$buffers() {
		return bufferByType;
	}

	@Override
	public int velo$particles() {
		return particles;
	}

	@Override
	public void velo$particles(int count) {
		particles = count;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class ParallelParticlesOutputMixin {
	// 1.21.10 / 1.21.11 only.
}
*///?}
