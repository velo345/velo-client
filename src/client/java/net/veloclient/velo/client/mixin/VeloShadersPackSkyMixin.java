package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Experimental shader packs (dev builds, 26.2): the sky renderer opens one render pass per element (sky disc, sunset,
 * stars, sun, moon, end sky). While a pack runs, the pass becomes the pack's (its G-buffer targets) and the pipeline its
 * {@code gbuffers_skybasic} / {@code gbuffers_skytextured} program with the element's render stage; the pass label tells
 * the elements apart ({@code ShaderPackTerrain.entities}). Otherwise untouched.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.SkyRenderer.class)
public abstract class VeloShadersPackSkyMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"renderSkyDisc", "renderDarkDisc", "renderSun", "renderMoon",
			"renderStars", "renderSunriseAndSunset", "renderEndSky"}, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"),
			require = 0)
	private com.mojang.blaze3d.systems.RenderPass velo$packPass(com.mojang.blaze3d.systems.CommandEncoder encoder, java.util.function.Supplier<String> label,
			com.mojang.blaze3d.textures.GpuTextureView color, java.util.Optional<?> clearColor, com.mojang.blaze3d.textures.GpuTextureView depth,
			java.util.OptionalDouble clearDepth, com.llamalad7.mixinextras.injector.wrapoperation.Operation<com.mojang.blaze3d.systems.RenderPass> original) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (hook != null && clearColor.isEmpty() && clearDepth.isEmpty()) {
			Object pass = hook.openPass("sky:" + label.get(), encoder, color, depth);
			if (pass != null) {
				return (com.mojang.blaze3d.systems.RenderPass) pass;
			}
		}
		return original.call(encoder, label, color, clearColor, depth, clearDepth);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"renderSkyDisc", "renderDarkDisc", "renderSun", "renderMoon",
			"renderStars", "renderSunriseAndSunset", "renderEndSky"}, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"), require = 0)
	private void velo$packPipeline(com.mojang.blaze3d.systems.RenderPass pass, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		original.call(pass, hook == null ? pipeline : (com.mojang.blaze3d.pipeline.RenderPipeline) hook.pipelineFor(pass, pipeline));
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"renderSun", "renderMoon", "renderEndSky"},
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderPass;bindTexture(Ljava/lang/String;Lcom/mojang/blaze3d/textures/GpuTextureView;Lcom/mojang/blaze3d/textures/GpuSampler;)V"),
			require = 0)
	private void velo$packTextures(com.mojang.blaze3d.systems.RenderPass pass, String name, com.mojang.blaze3d.textures.GpuTextureView view,
			com.mojang.blaze3d.textures.GpuSampler sampler, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		original.call(pass, name, view, sampler);
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (hook != null) {
			hook.textureBound(pass, name, view, sampler);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersPackSkyMixin {
	// Shader pack sky programs: 26.2 only.
}
//?}
