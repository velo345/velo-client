package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo - particle extract reuse: every visible particle, every frame, allocated a fresh rotation quaternion (only
 * its four floats are handed on, nothing keeps it) - a render-thread scratch is reused instead. Off with -Dvelo.particleReuse=false.
 * NOT LISTED in the mixin config since 2026-12-07: the wrap around the constructor costs more than the allocation it saves
 * (26.3 crowd + particle storm, 3 interleaved runs with and without the mixin: 299 vs 290 FPS standing without it).
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.particle.SingleQuadParticle.class)
public abstract class TurboParticleReuseMixin {

	@Unique
	private static final boolean ON = !"false".equals(System.getProperty("velo.particleReuse"));
	@Unique
	private static final Quaternionf VELO$SCRATCH = new Quaternionf();

	// WrapOperation (chains with other mods): off or off the render thread, original makes the fresh one
	@WrapOperation(method = "extract", at = @At(value = "NEW", target = "()Lorg/joml/Quaternionf;"), require = 0)
	private Quaternionf velo$scratchRotation(Operation<Quaternionf> original) {
		// extraction runs on the render thread only; anything else (another thread, a mod calling in) gets a fresh one
		if (!ON || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return original.call();
		}
		return VELO$SCRATCH.identity();
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboParticleReuseMixin {
	// 26.2+ only.
}
//?}
