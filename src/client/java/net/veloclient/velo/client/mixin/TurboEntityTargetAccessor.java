package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** GPU entities on 1.21.10: the framebuffer a render layer draws into. */
//? if >=1.21.9 && <1.21.11 {
/*@Mixin(net.minecraft.client.render.RenderLayer.MultiPhaseParameters.class)
public interface TurboEntityTargetAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("target")
	net.minecraft.client.render.RenderPhase.Target velo$target();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public interface TurboEntityTargetAccessor {
	// 1.21.10 only (VeloMixinPlugin skips it elsewhere).
}
//?}
