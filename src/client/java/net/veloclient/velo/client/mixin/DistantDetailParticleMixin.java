package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Detail, particles: a new particle further from the camera than the particle distance is dropped before it
 * joins the engine (no ticking, no drawing). Vanilla already skips most particles past 32 blocks; this also drops the
 * ones servers force out to any distance (fireworks, explosions, plugin effects) and pulls the line closer.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.particle.ParticleManager.class)
public abstract class DistantDetailParticleMixin {

	@Inject(method = "addParticle(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$dropFar(net.minecraft.client.particle.Particle particle, CallbackInfo ci) {
		if (DistantDetailModule.particlesOn()) {
			ParticlePosAccessor pos = (ParticlePosAccessor) particle;
			if (DistantDetailModule.dropParticle(pos.velo$x(), pos.velo$y(), pos.velo$z())) {
				ci.cancel();
			}
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.particle.ParticleEngine.class)
public abstract class DistantDetailParticleMixin {

	@Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$dropFar(net.minecraft.client.particle.Particle particle, CallbackInfo ci) {
		if (DistantDetailModule.particlesOn()) {
			ParticlePosAccessor pos = (ParticlePosAccessor) particle;
			if (DistantDetailModule.dropParticle(pos.velo$x(), pos.velo$y(), pos.velo$z())) {
				ci.cancel();
			}
		}
	}
}
*///?}
