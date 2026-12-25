package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.cosmetics.render.AuraFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Your hand effects (flames, ice, lightning on the wrist slot) on your own bare hand in first person: vanilla draws it through the
 * player renderer's arm methods, and the effect is drawn right after, on the same arm pose.
 */
//? if <1.21.10 {
/*@Mixin(net.minecraft.client.render.entity.PlayerEntityRenderer.class)
public abstract class FirstPersonLimbFxMixin {
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.entity.PlayerEntityRenderer.class)
public abstract class FirstPersonLimbFxMixin {

	@Inject(method = "renderRightArm", at = @At("TAIL"), require = 0)
	private void velo$rightHandFx(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue, int light,
			net.minecraft.util.Identifier skin, boolean sleeve, CallbackInfo ci) {
		AuraFeatureRenderer.firstPersonHand(matrices, queue, ((net.minecraft.client.render.entity.model.PlayerEntityModel) ((net.minecraft.client.render.entity.PlayerEntityRenderer) (Object) this).getModel()).rightArm, false);
	}

	@Inject(method = "renderLeftArm", at = @At("TAIL"), require = 0)
	private void velo$leftHandFx(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue, int light,
			net.minecraft.util.Identifier skin, boolean sleeve, CallbackInfo ci) {
		AuraFeatureRenderer.firstPersonHand(matrices, queue, ((net.minecraft.client.render.entity.model.PlayerEntityModel) ((net.minecraft.client.render.entity.PlayerEntityRenderer) (Object) this).getModel()).leftArm, true);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.entity.player.AvatarRenderer.class)
public abstract class FirstPersonLimbFxMixin {

	@Inject(method = "renderRightHand", at = @At("TAIL"), require = 0)
	private void velo$rightHandFx(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue, int light,
			net.minecraft.resources.Identifier skin, boolean sleeve, CallbackInfo ci) {
		AuraFeatureRenderer.firstPersonHand(matrices, queue, ((net.minecraft.client.renderer.entity.player.AvatarRenderer<?>) (Object) this).getModel().rightArm, false);
	}

	@Inject(method = "renderLeftHand", at = @At("TAIL"), require = 0)
	private void velo$leftHandFx(com.mojang.blaze3d.vertex.PoseStack matrices, net.minecraft.client.renderer.SubmitNodeCollector queue, int light,
			net.minecraft.resources.Identifier skin, boolean sleeve, CallbackInfo ci) {
		AuraFeatureRenderer.firstPersonHand(matrices, queue, ((net.minecraft.client.renderer.entity.player.AvatarRenderer<?>) (Object) this).getModel().leftArm, true);
	}
}
*///?}
