package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** GPU entities on 1.21.10: a multi-phase render layer's phases (its output target). */
//? if >=1.21.9 && <1.21.11 {
/*@Mixin(net.minecraft.client.render.RenderLayer.MultiPhase.class)
public interface TurboEntityPhasesAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("phases")
	net.minecraft.client.render.RenderLayer.MultiPhaseParameters velo$phases();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public interface TurboEntityPhasesAccessor {
	// 1.21.10 only (VeloMixinPlugin skips it elsewhere).
}
//?}
