package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Velo Turbo - GPU particles (26.2+): the particle state's layer map, for {@code GpuParticles}. */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.state.level.QuadParticleRenderState.class)
public abstract class TurboParticleLayersMixin implements net.veloclient.velo.client.modules.performance.ParticleLayers {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private java.util.Map<?, ?> particles;

	@Override
	public java.util.Map<?, ?> velo$layers() {
		return particles;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboParticleLayersMixin {
	// 26.2 and newer only.
}
//?}
