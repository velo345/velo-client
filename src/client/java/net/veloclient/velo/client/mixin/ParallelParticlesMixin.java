package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Velo Turbo - particle math on several cores ({@code ParallelParticles}): note each particle, render them at the end. */
//? if >=1.21.9 && <26.1 {
@Mixin(value = net.minecraft.client.particle.BillboardParticleRenderer.class, priority = 900)
public abstract class ParallelParticlesMixin {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	net.minecraft.client.particle.BillboardParticleSubmittable submittable;

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", require = 0, at = @org.spongepowered.asm.mixin.injection.At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/particle/BillboardParticle;render(Lnet/minecraft/client/particle/BillboardParticleSubmittable;Lnet/minecraft/client/render/Camera;F)V"))
	private void velo$later(net.minecraft.client.particle.BillboardParticle particle, net.minecraft.client.particle.BillboardParticleSubmittable into,
			net.minecraft.client.render.Camera camera, float tickDelta,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (!net.veloclient.velo.client.modules.performance.ParallelParticles.later(particle)) {
			// one that stays on this thread: what was noted before it goes in first, so the order holds
			net.veloclient.velo.client.modules.performance.ParallelParticles.flush(into, camera, tickDelta);
			original.call(particle, into, camera, tickDelta);
		}
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "render", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$renderNoted(net.minecraft.client.render.Frustum frustum, net.minecraft.client.render.Camera camera, float tickDelta,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.render.Submittable> cir) {
		net.veloclient.velo.client.modules.performance.ParallelParticles.flush(submittable, camera, tickDelta);
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class ParallelParticlesMixin {
	// 1.21.10 / 1.21.11 only.
}
*///?}
