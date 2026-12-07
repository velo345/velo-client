package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo Turbo - the particle frustum check without Particle Core's wrapper cost (see
 * {@link net.veloclient.velo.client.modules.performance.ParticleCoreBridge}). Only applied when that mod is installed
 * (VeloMixinPlugin); this wrapper sits outside the mod's own, so while the mod only passes the call on, Velo asks the
 * frustum directly and never builds the Operation chain through the mod's handler. Any other case calls the original.
 */
//? if >=26.1 {
/*@Mixin(value = net.minecraft.client.particle.QuadParticleGroup.class, priority = 2000)
public abstract class TurboParticleCullFastMixin {

	@org.spongepowered.asm.mixin.Unique
	private static final boolean velo$VERIFY = Boolean.getBoolean("velo.particleCullVerify");

	@Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
	private void velo$cullFrame(CallbackInfoReturnable<?> cir) {
		net.veloclient.velo.client.modules.performance.ParticleCoreBridge.beginFrame(net.minecraft.client.particle.QuadParticleGroup.class);
	}

	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/culling/Frustum;pointInFrustum(DDD)Z"), require = 0)
	private boolean velo$cull(net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z, Operation<Boolean> original,
			@Local net.minecraft.client.particle.SingleQuadParticle particle) {
		if (net.veloclient.velo.client.modules.performance.ParticleCoreBridge.bypass) {
			boolean visible = frustum == null || net.veloclient.velo.client.modules.performance.ParticleCoreBridge.blacklisted(particle)
					|| frustum.pointInFrustum(x, y, z);
			if (velo$VERIFY) {
				// dev check: the mod's own wrapper chain must give the same answer for every particle
				net.veloclient.velo.client.modules.performance.ParticleCoreBridge.verified(visible, original.call(frustum, x, y, z));
			}
			return visible;
		}
		return original.call(frustum, x, y, z);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboParticleCullFastMixin {
	// 26.1+ only.
}
//?}
