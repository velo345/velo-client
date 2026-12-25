package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A particle's position (protected in vanilla), for Velo's allocation-free particle hooks. */
@Mixin(net.minecraft.client.particle.Particle.class)
public interface ParticlePosAccessor {

	@Accessor("x")
	double velo$x();

	@Accessor("y")
	double velo$y();

	@Accessor("z")
	double velo$z();
}
