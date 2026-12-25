package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.11 && <26.1 {
/** Rewind Studio: poses where models are really drawn (each one is put into its pose again there). */
@Mixin(net.minecraft.client.render.command.ModelCommandRenderer.class)
public abstract class StudioModelMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/render/command/OrderedRenderCommandQueueImpl$ModelCommand;Lnet/minecraft/client/render/RenderLayer;Lnet/minecraft/client/render/VertexConsumer;Lnet/minecraft/client/render/OutlineVertexConsumerProvider;Lnet/minecraft/client/render/VertexConsumerProvider$Immediate;)V", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/model/Model;setAngles(Ljava/lang/Object;)V", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER))
	private void velo$studioPose(net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.ModelCommand<?> c, net.minecraft.client.render.RenderLayer layer,
			net.minecraft.client.render.VertexConsumer to, net.minecraft.client.render.OutlineVertexConsumerProvider outline,
			net.minecraft.client.render.VertexConsumerProvider.Immediate crack, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioScene.pose(c.model(), c.state(), c.matricesEntry().getPositionMatrix(), false);
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioModelMixin {
}
*///?} else if <26.2 {
/*@Mixin(net.minecraft.client.renderer.feature.ModelFeatureRenderer.class)
public abstract class StudioModelMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderModel", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/model/Model;setupAnim(Ljava/lang/Object;)V", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER))
	private void velo$studioPose(net.minecraft.client.renderer.SubmitNodeStorage.ModelSubmit<?> c, net.minecraft.client.renderer.rendertype.RenderType type,
			com.mojang.blaze3d.vertex.VertexConsumer to, net.minecraft.client.renderer.OutlineBufferSource outline,
			net.minecraft.client.renderer.MultiBufferSource.BufferSource crack, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioScene.pose(c.model(), c.state(), c.pose().pose(), false);
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.feature.ModelFeatureRenderer.class)
public abstract class StudioModelMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "prepareModel", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/model/Model;setupAnim(Ljava/lang/Object;)V", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER))
	private void velo$studioPose(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> c, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioScene.pose(c.model(), c.state(), c.pose().pose(), false);
	}
}
*///?}
