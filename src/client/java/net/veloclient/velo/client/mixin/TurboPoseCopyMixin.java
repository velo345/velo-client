package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.10 {
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
//?}

/** Velo Turbo (1.21.10+): the render queue's pose copies come from {@link net.veloclient.velo.client.util.PosePool}. */
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.SubmitNodeCollection.class)
public abstract class TurboPoseCopyMixin {

	@WrapOperation(method = {"submitModel", "submitItem", "submitBlockModel", "submitBreakingBlockModel", "submitFlame", "submitCustomGeometry",
			"submitShapeOutline", "submitCrumblingOverlay"}, require = 0, at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;copy()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
	private com.mojang.blaze3d.vertex.PoseStack.Pose velo$pooled(com.mojang.blaze3d.vertex.PoseStack.Pose pose,
			Operation<com.mojang.blaze3d.vertex.PoseStack.Pose> original) {
		return net.veloclient.velo.client.util.PosePool.copy(pose);
	}
}
*///?} else if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.SubmitNodeCollection.class)
public abstract class TurboPoseCopyMixin {

	@WrapOperation(method = {"submitModel", "submitItem", "submitBlockModel", "submitBreakingBlockModel", "submitFlame", "submitCustomGeometry",
			"submitShapeOutline"}, require = 0, at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;copy()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
	private com.mojang.blaze3d.vertex.PoseStack.Pose velo$pooled(com.mojang.blaze3d.vertex.PoseStack.Pose pose,
			Operation<com.mojang.blaze3d.vertex.PoseStack.Pose> original) {
		return net.veloclient.velo.client.util.PosePool.copy(pose);
	}
}
*///?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.SubmitNodeCollection.class)
public abstract class TurboPoseCopyMixin {

	@WrapOperation(method = {"submitModel", "submitItem", "submitBlockModel", "submitBreakingBlockModel", "submitFlame", "submitModelPart"},
			require = 0, at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;copy()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
	private com.mojang.blaze3d.vertex.PoseStack.Pose velo$pooled(com.mojang.blaze3d.vertex.PoseStack.Pose pose,
			Operation<com.mojang.blaze3d.vertex.PoseStack.Pose> original) {
		return net.veloclient.velo.client.util.PosePool.copy(pose);
	}
}
*///?} else if >=1.21.10 {
@Mixin(net.minecraft.client.render.command.BatchingRenderCommandQueue.class)
public abstract class TurboPoseCopyMixin {

	@WrapOperation(method = {"submitModel", "submitItem", "submitBlock", "submitBlockStateModel", "submitFire", "submitModelPart"}, require = 0,
			at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/util/math/MatrixStack$Entry;copy()Lnet/minecraft/client/util/math/MatrixStack$Entry;"))
	private net.minecraft.client.util.math.MatrixStack.Entry velo$pooled(net.minecraft.client.util.math.MatrixStack.Entry pose,
			Operation<net.minecraft.client.util.math.MatrixStack.Entry> original) {
		return net.veloclient.velo.client.util.PosePool.copy(pose);
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboPoseCopyMixin {
}
*///?}
