package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.11 && <26.1 {
/** Rewind Studio: poses on living things. */
@Mixin(net.minecraft.client.render.entity.LivingEntityRenderer.class)
public abstract class StudioPoseMixin {

	@org.spongepowered.asm.mixin.Shadow
	protected net.minecraft.client.render.entity.model.EntityModel<?> model;

	// what is worn and held goes by the model as it stands here
	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/entity/model/EntityModel;setAngles(Ljava/lang/Object;)V", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER))
	private void velo$studioPose(net.minecraft.client.render.entity.state.LivingEntityRenderState state, net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue, net.minecraft.client.render.state.CameraRenderState camera,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioScene.pose(this.model, state, matrices.peek().getPositionMatrix(), true);
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioPoseMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.LivingEntityRenderer.class)
public abstract class StudioPoseMixin {

	@org.spongepowered.asm.mixin.Shadow
	protected net.minecraft.client.model.EntityModel<?> model;

	// what is worn and held goes by the model as it stands here
	@org.spongepowered.asm.mixin.injection.Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Ljava/lang/Object;)V", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER))
	private void velo$studioPose(net.minecraft.client.renderer.entity.state.LivingEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue, net.minecraft.client.renderer.state.level.CameraRenderState camera,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioScene.pose(this.model, state, matrices.last().pose(), true);
	}
}
*///?}
