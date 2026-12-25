package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 && <26.2 {
/*import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.veloclient.velo.client.modules.rendering.VeloShaderPasses;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * 26.1 and 1.21.11: a shader pack's screen passes (VeloShaderPasses.PackHook, Velo's Vulkan renderer) or Velo Shaders'
 * light chain right after the level, a pack's composite passes after the hand, and a catch-up plus Velo Shaders' grade
 * before the entity outline. Only applied on 26.1 and 1.21.11 (VeloMixinPlugin).
 */
//? if >=26.1 && <26.2 {
/*@Mixin(GameRenderer.class)
public abstract class VkPackFramesMixin {

	@Inject(method = "renderLevel(Lnet/minecraft/client/DeltaTracker;)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZLnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V"),
			require = 0)
	private void velo$packLevel(CallbackInfo ci) {
		if (VeloShaderPasses.packHook == null && !net.veloclient.velo.client.modules.rendering.VeloShadersModule.active()) {
			return;
		}
		// the pack's and Velo Shaders' sun/moon read these (on 26.2+ VeloShadersSkyMixin captures them)
		var sky = ((GameRenderer) (Object) this).getGameRenderState().levelRenderState.skyRenderState;
		net.veloclient.velo.client.modules.rendering.VeloShadersModule.captureSky(sky.sunAngle, sky.skyColor,
				sky.moonPhase == null ? 0 : sky.moonPhase.ordinal());
		VeloShaderPasses.light(Minecraft.getInstance().getMainRenderTarget());
	}

	@Inject(method = "renderLevel(Lnet/minecraft/client/DeltaTracker;)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;FLorg/joml/Matrix4fc;)V"),
			require = 0)
	private void velo$packAfterHand(CallbackInfo ci) {
		VeloShaderPasses.afterHand(Minecraft.getInstance().getMainRenderTarget());
	}

	@Inject(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V"),
			require = 0)
	private void velo$packCatchUp(CallbackInfo ci) {
		VeloShaderPasses.grade(Minecraft.getInstance().getMainRenderTarget());
	}
}
*///?} else if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.render.GameRenderer.class)
public abstract class VkPackFramesMixin {

	// 1.21.11 (Yarn) on Velo's Vulkan renderer: the same three points (VkPackSkyMixin captures the sun for the uniforms),
	// and the level draw's view rotation, projection and fog colour for the pack's uniforms (26.x has them in its frame state)
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lnet/minecraft/client/render/WorldRenderer;render(Lnet/minecraft/client/util/memory/ObjectAllocator;Lnet/minecraft/client/render/RenderTickCounter;ZLnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"),
			require = 0)
	private void velo$packCapture(net.minecraft.client.render.WorldRenderer renderer, net.minecraft.client.util.memory.ObjectAllocator allocator,
			net.minecraft.client.render.RenderTickCounter ticks, boolean outline, net.minecraft.client.render.Camera camera, org.joml.Matrix4f view,
			org.joml.Matrix4f projection, org.joml.Matrix4f culling, com.mojang.blaze3d.buffers.GpuBufferSlice fog, org.joml.Vector4f fogColor,
			boolean sky, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		net.veloclient.velo.client.modules.rendering.VkPackFrame.capture(view, projection, fogColor);
		original.call(renderer, allocator, ticks, outline, camera, view, projection, culling, fog, fogColor, sky);
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER,
					target = "Lnet/minecraft/client/render/WorldRenderer;render(Lnet/minecraft/client/util/memory/ObjectAllocator;Lnet/minecraft/client/render/RenderTickCounter;ZLnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"),
			require = 0)
	private void velo$packLevel(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.rendering.VeloShaderPasses.light(net.minecraft.client.MinecraftClient.getInstance().getFramebuffer());
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER,
					target = "Lnet/minecraft/client/render/GameRenderer;renderHand(FZLorg/joml/Matrix4f;)V"),
			require = 0)
	private void velo$packAfterHand(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.rendering.VeloShaderPasses.afterHand(net.minecraft.client.MinecraftClient.getInstance().getFramebuffer());
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/render/RenderTickCounter;Z)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lnet/minecraft/client/render/WorldRenderer;drawEntityOutlinesFramebuffer()V"),
			require = 0)
	private void velo$packCatchUp(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.rendering.VeloShaderPasses.grade(net.minecraft.client.MinecraftClient.getInstance().getFramebuffer());
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VkPackFramesMixin {
	// 26.1 and 1.21.11 only (VeloMixinPlugin skips it elsewhere).
}
*///?}
