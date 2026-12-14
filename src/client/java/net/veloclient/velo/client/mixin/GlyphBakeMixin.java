package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/** Velo Turbo: world text from baked vertex runs - see {@link net.veloclient.velo.client.modules.performance.GlyphBake}. */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.TextFeatureRenderer.class)
public abstract class GlyphBakeMixin extends net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> {

	@Inject(method = "buildGroup", at = @At("HEAD"), cancellable = true)
	private void velo$bake(net.minecraft.client.renderer.feature.FeatureFrameContext context,
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits, CallbackInfo ci) {
		if (net.veloclient.velo.client.modules.performance.GlyphBake.run(context.font(), submits, this::getVertexBuilder)) {
			ci.cancel();
		}
	}
}
*///?} else if >=26.1 {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class GlyphBakeMixin {
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class GlyphBakeMixin {
}
//?}
