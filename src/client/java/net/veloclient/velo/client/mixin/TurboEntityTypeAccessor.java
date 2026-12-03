package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** GPU entities on 26.1: a render type's setup (private) - its texture matrix and layering for the twin draws. */
//? if >=26.1 && <26.2 {
/*@Mixin(net.minecraft.client.renderer.rendertype.RenderType.class)
public interface TurboEntityTypeAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("state")
	net.minecraft.client.renderer.rendertype.RenderSetup velo$state();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public interface TurboEntityTypeAccessor {
	// 26.1 only (VeloMixinPlugin skips it elsewhere).
}
//?}
