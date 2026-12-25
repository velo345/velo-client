package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** GPU entities on 26.1: a render setup's texture matrix (glint scrolling) and view-offset layering, as RenderType.draw applies them. */
//? if >=26.1 && <26.2 {
/*@Mixin(net.minecraft.client.renderer.rendertype.RenderSetup.class)
public interface TurboEntitySetupAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("textureTransform")
	net.minecraft.client.renderer.rendertype.TextureTransform velo$texturing();

	@org.spongepowered.asm.mixin.gen.Accessor("layeringTransform")
	net.minecraft.client.renderer.rendertype.LayeringTransform velo$layering();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public interface TurboEntitySetupAccessor {
	// 26.1 only (VeloMixinPlugin skips it elsewhere).
}
//?}
