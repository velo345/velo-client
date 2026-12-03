package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import net.veloclient.velo.client.modules.performance.GpuModelMeshes;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo GPU model meshes, the recording side: a model GpuModelMeshes takes is posed (setupAnim) but not written by
 * vanilla's part walk this frame. 26.2+ (VeloMixinPlugin).
 */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.feature.ModelFeatureRenderer.class)
public abstract class TurboEntityModelMeshMixin {

	@Inject(method = "prepareModel", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$keepOnGpu(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> submit, CallbackInfo ci) {
		if (GpuModelMeshes.record(submit)) {
			ci.cancel();
		}
	}
}
*///?} else if >=1.21.9 && <26.1 {
// 1.21.11: vanilla poses the model and writes it in one private method, together with its outline and breaking-crack
// copies - only the first write (the model's own layer) is skipped; the outline and crack copies stay vanilla's.
@Mixin(net.minecraft.client.render.command.ModelCommandRenderer.class)
public abstract class TurboEntityModelMeshMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/minecraft/client/render/command/OrderedRenderCommandQueueImpl$ModelCommand;Lnet/minecraft/client/render/RenderLayer;Lnet/minecraft/client/render/VertexConsumer;Lnet/minecraft/client/render/OutlineVertexConsumerProvider;Lnet/minecraft/client/render/VertexConsumerProvider$Immediate;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lnet/minecraft/client/model/Model;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V",
					ordinal = 0), require = 0)
	private void velo$keepOnGpu(net.minecraft.client.model.Model<?> model, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.VertexConsumer vertices, int light, int overlay, int color,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.ModelCommand<?> command,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.render.RenderLayer layer) {
		if (!net.veloclient.velo.client.modules.performance.GpuModelMeshes.record(command, layer)) {
			original.call(model, matrices, vertices, light, overlay, color);
		}
	}
}
//?} else if >=26.1 && <26.2 {
/*// 26.1: the same as 1.21.11 - only the model's own write is skipped, its outline and breaking-crack copies stay vanilla's.
@Mixin(net.minecraft.client.renderer.feature.ModelFeatureRenderer.class)
public abstract class TurboEntityModelMeshMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderModel",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lnet/minecraft/client/model/Model;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V",
					ordinal = 0), require = 0)
	private void velo$keepOnGpu(net.minecraft.client.model.Model<?> model, com.mojang.blaze3d.vertex.PoseStack poseStack,
			com.mojang.blaze3d.vertex.VertexConsumer buffer, int light, int overlay, int color,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.SubmitNodeStorage.ModelSubmit<?> submit,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.rendertype.RenderType type) {
		if (!net.veloclient.velo.client.modules.performance.GpuModelMeshes.record(submit, type)) {
			original.call(model, poseStack, buffer, light, overlay, color);
		}
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboEntityModelMeshMixin {
	// 1.21.11, 26.1 and 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}
