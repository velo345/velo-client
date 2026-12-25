package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.11 && <26.1 {
/** Rewind Studio: actors get their place, size and pose from the scene. */
@Mixin(net.minecraft.client.render.entity.EntityRenderManager.class)
public abstract class StudioEntityMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "getAndUpdateRenderState", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$studioActor(net.minecraft.entity.Entity entity, float partial,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.render.entity.state.EntityRenderState> cir) {
		net.veloclient.velo.devbuild.rewind.StudioScene.extracted(entity, cir.getReturnValue(), partial);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/entity/EntityRenderer;render(Lnet/minecraft/client/render/entity/state/EntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V"))
	private void velo$studioPlace(net.minecraft.client.render.entity.EntityRenderer<?, ?> renderer, net.minecraft.client.render.entity.state.EntityRenderState state, net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue, net.minecraft.client.render.state.CameraRenderState camera,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		org.joml.Matrix4f m = net.veloclient.velo.devbuild.rewind.StudioActors.placement(state);
		if (m == null) {
			original.call(renderer, state, matrices, queue, camera);
			net.veloclient.velo.devbuild.rewind.StudioScene.after(renderer, state, matrices.peek().getPositionMatrix(), queue);
			return;
		}
		matrices.push();
		matrices.multiplyPositionMatrix(m);
		original.call(renderer, state, matrices, queue, camera);
		net.veloclient.velo.devbuild.rewind.StudioScene.after(renderer, state, matrices.peek().getPositionMatrix(), queue);
		matrices.pop();
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioEntityMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderDispatcher.class)
public abstract class StudioEntityMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "extractEntity", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$studioActor(net.minecraft.world.entity.Entity entity, float partial,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.renderer.entity.state.EntityRenderState> cir) {
		net.veloclient.velo.devbuild.rewind.StudioScene.extracted(entity, cir.getReturnValue(), partial);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "submit", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
	private void velo$studioPlace(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer, net.minecraft.client.renderer.entity.state.EntityRenderState state, com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue, net.minecraft.client.renderer.state.level.CameraRenderState camera,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		org.joml.Matrix4f m = net.veloclient.velo.devbuild.rewind.StudioActors.placement(state);
		if (m == null) {
			original.call(renderer, state, matrices, queue, camera);
			net.veloclient.velo.devbuild.rewind.StudioScene.after(renderer, state, matrices.last().pose(), queue);
			return;
		}
		matrices.pushPose();
		matrices.mulPose(m);
		original.call(renderer, state, matrices, queue, camera);
		net.veloclient.velo.devbuild.rewind.StudioScene.after(renderer, state, matrices.last().pose(), queue);
		matrices.popPose();
	}
}
*///?}
