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
 * 26.1 on Velo's Vulkan renderer: a shader pack's screen passes (VeloShaderPasses.PackHook) right after the level, its
 * composite passes after the hand, and a catch-up before the entity outline. Only applied on 26.1 (VeloMixinPlugin);
 * does nothing unless the Shader Packs module runs a pack.
 */
//? if >=26.1 && <26.2 {
/*@Mixin(GameRenderer.class)
public abstract class VkPackFramesMixin {

	@Inject(method = "renderLevel(Lnet/minecraft/client/DeltaTracker;)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZLnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V"),
			require = 0)
	private void velo$packLevel(CallbackInfo ci) {
		if (VeloShaderPasses.packHook == null) {
			return;
		}
		// the pack's sun/moon uniforms read these (on 26.2+ VeloShadersSkyMixin captures them)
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
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VkPackFramesMixin {
	// 26.1 only (VeloMixinPlugin skips it elsewhere).
}
//?}
