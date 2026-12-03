package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opponent Armor: marks whose armor / elytra is being drawn, so {@code OpponentArmorTintMixin} tints only the pieces of
 * players that get the durability tint. Cleared right after, so nothing else picks it up.
 */
//? if <1.21.5 {
/*// 1.21.1: OpponentArmorTintMixin knows the entity itself (renderArmor gets it) - nothing to mark here.
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class OpponentArmorWearerMixin {
}
*///?} else if <26.1 {
@Mixin({net.minecraft.client.render.entity.feature.ArmorFeatureRenderer.class, net.minecraft.client.render.entity.feature.ElytraFeatureRenderer.class})
public abstract class OpponentArmorWearerMixin {

	@Inject(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/client/render/entity/state/BipedEntityRenderState;FF)V",
			at = @At("HEAD"), require = 0)
	private void velo$opponentArmorBegin(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			int light, net.minecraft.client.render.entity.state.BipedEntityRenderState state, float limbAngle, float limbDistance, CallbackInfo ci) {
		net.veloclient.velo.client.modules.pvp.OpponentArmorModule.beginWearer(
				state instanceof net.minecraft.client.render.entity.state.PlayerEntityRenderState player ? player.id : Integer.MIN_VALUE);
	}

	@Inject(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/client/render/entity/state/BipedEntityRenderState;FF)V",
			at = @At("RETURN"), require = 0)
	private void velo$opponentArmorEnd(net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			int light, net.minecraft.client.render.entity.state.BipedEntityRenderState state, float limbAngle, float limbDistance, CallbackInfo ci) {
		net.veloclient.velo.client.modules.pvp.OpponentArmorModule.endWearer();
	}
}
//?} else {
/*@Mixin({net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer.class, net.minecraft.client.renderer.entity.layers.WingsLayer.class})
public abstract class OpponentArmorWearerMixin {

	@Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
			at = @At("HEAD"), require = 0)
	private void velo$opponentArmorBegin(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector collector,
			int light, net.minecraft.client.renderer.entity.state.HumanoidRenderState state, float yRot, float xRot, CallbackInfo ci) {
		net.veloclient.velo.client.modules.pvp.OpponentArmorModule.beginWearer(
				state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState player ? player.id : Integer.MIN_VALUE);
	}

	@Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
			at = @At("RETURN"), require = 0)
	private void velo$opponentArmorEnd(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector collector,
			int light, net.minecraft.client.renderer.entity.state.HumanoidRenderState state, float yRot, float xRot, CallbackInfo ci) {
		net.veloclient.velo.client.modules.pvp.OpponentArmorModule.endWearer();
	}
}
*///?}
