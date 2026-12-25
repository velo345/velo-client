package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 26.4: a render type's own (non-OIT) pipeline; the GPU optimizations derive their twin pipelines from it. */
//? if >=26.4 {
/*@Mixin(net.minecraft.client.renderer.rendertype.RenderType.class)
public interface RenderTypeAccessor {

	@Accessor("nonOitPipeline")
	com.mojang.blaze3d.pipeline.RenderPipeline velo$pipeline();
}
*///?} else {
@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "net.veloclient.velo.client.mixin.RenderTypeAccessorBefore264")
public interface RenderTypeAccessor {
}
//?}
