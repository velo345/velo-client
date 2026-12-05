package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * 1.21.11 on Velo's Vulkan renderer: a shader pack's sun/moon uniforms read the sky state vanilla extracts each frame
 * (26.1 reads it in VkPackFramesMixin, 26.2+ in VeloShadersSkyMixin). Only applied on 1.21.11 (VeloMixinPlugin).
 */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.render.SkyRendering.class)
public abstract class VkPackSkyMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "updateRenderState", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$captureSky(net.minecraft.client.world.ClientWorld world, float tickProgress, net.minecraft.client.render.Camera camera,
			net.minecraft.client.render.state.SkyRenderState state, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.rendering.VeloShadersModule.captureSky(state.sunAngle, state.skyColor,
				state.moonPhase == null ? 0 : state.moonPhase.ordinal());
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VkPackSkyMixin {
	// 1.21.11 only (VeloMixinPlugin skips it elsewhere).
}
*///?}
