package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

// Rewind Studio: the depth of the world is kept right after it is drawn - it is thrown away for the hand.
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.render.GameRenderer.class)
public abstract class StudioDepthMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderWorld", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"))
	private void velo$studioDepth(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.Studio.afterWorld();
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioDepthMixin {
}
*///?} else if <26.3 {
/*@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class StudioDepthMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderLevel", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"))
	private void velo$studioDepth(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.Studio.afterWorld();
	}
}
*///?} else if <26.4 {
/*@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class StudioDepthMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderLevel", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V"))
	private void velo$studioDepth(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.Studio.afterWorld();
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class StudioDepthMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderLevel", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Z)V"))
	private void velo$studioDepth(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.Studio.afterWorld();
	}
}
*///?}
