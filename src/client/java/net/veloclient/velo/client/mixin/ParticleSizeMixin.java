package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.modules.rendering.ParticleSizeModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Particle Size: the size every billboard particle is drawn at, scaled. A @ModifyReturnValue, not a cancellable @Inject:
 * that one allocated a CallbackInfoReturnable for every particle in every frame, even at size 100%.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.particle.BillboardParticle.class)
public abstract class ParticleSizeMixin {

	@ModifyReturnValue(method = "getSize", at = @At("RETURN"), require = 0)
	private float velo$size(float size) {
		float f = ParticleSizeModule.factor();
		return f != 1f ? size * f : size;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.particle.SingleQuadParticle.class)
public abstract class ParticleSizeMixin {

	@ModifyReturnValue(method = "getQuadSize", at = @At("RETURN"), require = 0)
	private float velo$size(float size) {
		float f = ParticleSizeModule.factor();
		return f != 1f ? size * f : size;
	}
}
*///?}
