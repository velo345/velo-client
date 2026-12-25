package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.11 && <26.1 {
/** Rewind Studio: what a hand holds follows a bent elbow. */
@Mixin(net.minecraft.client.render.entity.model.PlayerEntityModel.class)
public abstract class StudioHandMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "setArmAngle(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/util/Arm;Lnet/minecraft/client/util/math/MatrixStack;)V", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$studioHand(net.minecraft.client.render.entity.state.PlayerEntityRenderState state, net.minecraft.util.Arm arm, net.minecraft.client.util.math.MatrixStack matrices, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		org.joml.Matrix4f m = net.veloclient.velo.devbuild.rewind.StudioActors.elbow(state, arm == net.minecraft.util.Arm.LEFT);
		if (m != null) {
			matrices.multiplyPositionMatrix(m);
		}
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioHandMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.model.player.PlayerModel.class)
public abstract class StudioHandMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$studioHand(net.minecraft.client.renderer.entity.state.AvatarRenderState state, net.minecraft.world.entity.HumanoidArm arm, com.mojang.blaze3d.vertex.PoseStack matrices, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		org.joml.Matrix4f m = net.veloclient.velo.devbuild.rewind.StudioActors.elbow(state, arm == net.minecraft.world.entity.HumanoidArm.LEFT);
		if (m != null) {
			matrices.mulPose(m);
		}
	}
}
*///?}
