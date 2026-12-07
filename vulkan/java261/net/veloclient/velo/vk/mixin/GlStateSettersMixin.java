package net.veloclient.velo.vk.mixin;

import com.mojang.blaze3d.opengl.GlStateManager;
import net.veloclient.velo.vk.VkBoot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mods still set OpenGL state through Blaze3D now and then (blend on, depth test off ...). Under Vulkan each pipeline brings
 * its own state and there is no OpenGL context, so the call does nothing instead of ending the process.
 */
@Mixin(value = GlStateManager.class, remap = false)
public class GlStateSettersMixin {

	@Inject(method = {"_enableBlend", "_disableBlend", "_blendFuncSeparate", "_enableDepthTest", "_disableDepthTest",
			"_depthFunc", "_depthMask", "_enableCull", "_disableCull", "_enablePolygonOffset", "_disablePolygonOffset",
			"_polygonOffset", "_disableScissorTest", "_glBindFramebuffer"}, at = @At("HEAD"), cancellable = true)
	private static void velo$notUnderVulkan(CallbackInfo ci) {
		if (VkBoot.device() != null) {
			ci.cancel();
		}
	}
}
