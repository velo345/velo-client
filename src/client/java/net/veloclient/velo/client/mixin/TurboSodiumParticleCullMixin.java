package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.2 {
/*import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo - particle section culling: vanilla only frustum-tests each particle, so smoke, rain splashes and torch
 * flames behind walls are still rotated, lit and written as vertices every frame. Sodium already knows which chunk
 * sections are occluded; a particle whose section it culled is skipped as if it were off screen.
 * Only with Sodium on 26.2+ (VeloMixinPlugin), switchable via PerformanceBoostModule.turboParticleCull.
 */
//? if >=1.21.11 && <26.1 {
@Mixin(value = net.minecraft.client.particle.BillboardParticleRenderer.class, priority = 1500)
public abstract class TurboSodiumParticleCullMixin {

	// -Dvelo.perfAB=sectioncull: the section culling takes part in the in-run A/B
	@org.spongepowered.asm.mixin.Unique
	private static final boolean velo$AB = net.veloclient.velo.client.util.PerfAB.listed("sectioncull");

	@org.spongepowered.asm.mixin.injection.Inject(method = "render", at = @At("HEAD"), require = 0)
	private void velo$newPass(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> cir) {
		net.veloclient.velo.client.modules.performance.SodiumVisibility.newPass();
	}

	// @ModifyExpressionValue, not @WrapOperation: Operation.call allocated a lambda + boxed arguments for every particle in
	// every frame (~4% of the render thread's garbage with particles on screen); this hook allocates nothing and still
	// composes with another mod's wrap of the same frustum call.
	@ModifyExpressionValue(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/Frustum;intersectPoint(DDD)Z"), require = 0)
	private boolean velo$sectionCull(boolean visible, @Local net.minecraft.client.particle.BillboardParticle particle) {
		if (!visible || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turboParticleCull
				|| !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo
				|| velo$AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return visible;
		}
		ParticlePosAccessor p = (ParticlePosAccessor) particle;
		return net.veloclient.velo.client.modules.performance.SodiumVisibility.pointVisible(p.velo$x(), p.velo$y(), p.velo$z());
	}
}
//?} else if >=26.2 {
/*@Mixin(value = net.minecraft.client.particle.QuadParticleGroup.class, priority = 1500)
public abstract class TurboSodiumParticleCullMixin {

	// -Dvelo.perfAB=sectioncull: the section culling takes part in the in-run A/B
	@org.spongepowered.asm.mixin.Unique
	private static final boolean velo$AB = net.veloclient.velo.client.util.PerfAB.listed("sectioncull");

	@org.spongepowered.asm.mixin.injection.Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
	private void velo$newPass(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> cir) {
		net.veloclient.velo.client.modules.performance.SodiumVisibility.newPass();
	}

	// @ModifyExpressionValue, not @WrapOperation: Operation.call allocated a lambda + boxed arguments for every particle in
	// every frame (~4% of the render thread's garbage with particles on screen); this hook allocates nothing and still
	// composes with another mod's wrap of the same frustum call.
	@ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/culling/Frustum;pointInFrustum(DDD)Z"), require = 0)
	private boolean velo$sectionCull(boolean visible, @Local net.minecraft.client.particle.SingleQuadParticle particle) {
		if (!visible || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turboParticleCull
				|| !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo
				|| velo$AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			return visible;
		}
		ParticlePosAccessor p = (ParticlePosAccessor) particle;
		return net.veloclient.velo.client.modules.performance.SodiumVisibility.pointVisible(p.velo$x(), p.velo$y(), p.velo$z());
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboSodiumParticleCullMixin {
	// Particle groups + Sodium's section tree: 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}
