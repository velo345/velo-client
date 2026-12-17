package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.gen.Invoker;
*///?}

/** Velo GPU block displays (26.2+): calls the private render-type group's builder from {@link TurboEntityBlockDisplayCaptureMixin}. */
//? if >=26.2 {
/*@Mixin(targets = "net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer$Group")
public interface TurboEntityBlockDisplayGroupInvoker {

	@Invoker("getVertexBuilder")
	com.mojang.blaze3d.vertex.VertexConsumer velo$vertexBuilder(net.minecraft.client.renderer.rendertype.RenderType type);
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public interface TurboEntityBlockDisplayGroupInvoker {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
//?}
