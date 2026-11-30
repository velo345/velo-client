package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** GPU cosmetics on 1.21.11: what vanilla's own layer draw uses to find its textures and target. */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.render.RenderSetup.class)
public interface GpuCosmeticsSetupAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("outputTarget")
	net.minecraft.client.render.OutputTarget velo$outputTarget();
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public interface GpuCosmeticsSetupAccessor {
	// 1.21.11 only (VeloMixinPlugin skips it elsewhere).
}
*///?}
