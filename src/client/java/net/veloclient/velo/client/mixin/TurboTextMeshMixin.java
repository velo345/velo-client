package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo GPU text, the taking side (see {@link net.veloclient.velo.client.modules.performance.GpuTextMeshes}): text
 * blocks with a GPU mesh are taken out of the group before vanilla lays out, poses and writes their letters.
 */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.feature.TextFeatureRenderer.class)
public abstract class TurboTextMeshMixin {

	@org.spongepowered.asm.mixin.Unique
	private net.minecraft.client.gui.Font velo$font;

	@Inject(method = "buildGroup", at = @At("HEAD"), require = 0)
	private void velo$rememberFont(net.minecraft.client.renderer.feature.FeatureFrameContext context, java.util.List<?> submits, CallbackInfo ci) {
		velo$font = context.font();
	}

	@ModifyVariable(method = "buildGroup", at = @At("HEAD"), argsOnly = true, require = 0)
	private java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> velo$takeMeshes(
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits) {
		return net.veloclient.velo.client.modules.performance.GpuTextMeshes.take(velo$font, submits);
	}
}
*///?} else if >=1.21.11 && <26.1 {
// 1.21.11: text commands are written right away (TextCommandRenderer.render): the list it walks loses the taken blocks
@Mixin(net.minecraft.client.render.command.TextCommandRenderer.class)
public abstract class TurboTextMeshMixin {

	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/command/BatchingRenderCommandQueue;getTextCommands()Ljava/util/List;"), require = 0)
	private java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> velo$takeMeshes(
			java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> commands) {
		return net.veloclient.velo.client.modules.performance.GpuTextMeshes.take(commands);
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTextMeshMixin {
	// 1.21.11 and 26.2+ only.
}
*///?}
