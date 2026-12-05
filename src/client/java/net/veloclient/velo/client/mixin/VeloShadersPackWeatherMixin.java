package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Experimental shader packs (dev builds, 26.2): rain and snow are drawn in a render pass the weather renderer opens itself. While a pack runs, the pass becomes the pack's (its G-buffer
 * targets), the pipelines its {@code gbuffers_weather} program ({@code ShaderPackTerrain.entities}); otherwise untouched.
 */
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.WeatherEffectRenderer.class)
public abstract class VeloShadersPackWeatherMixin {

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$recording;

	// 26.3: rain and snow go into the game's open main pass - drawn into a recording stand-in instead, which the pack
	// replays with its gbuffers_weather program once that pass is closed (PackEntities.recordPass). OIT weather stays vanilla.
	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
	private void velo$packWeather(net.minecraft.client.renderer.state.level.WeatherRenderState state, com.mojang.renderpearl.api.commands.RenderPass pass,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (hook == null || velo$recording) {
			return;
		}
		Object recorder = hook.recordPass("weather");
		if (recorder == null) {
			return;
		}
		velo$recording = true;
		try {
			((net.minecraft.client.renderer.WeatherEffectRenderer) (Object) this).render(state, (com.mojang.renderpearl.api.commands.RenderPass) recorder);
			ci.cancel();
		} finally {
			velo$recording = false;
		}
	}
}
*///?} else if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.WeatherEffectRenderer.class)
public abstract class VeloShadersPackWeatherMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"),
			require = 0)
	private com.mojang.blaze3d.systems.RenderPass velo$packPass(com.mojang.blaze3d.systems.CommandEncoder encoder, java.util.function.Supplier<String> label,
			com.mojang.blaze3d.textures.GpuTextureView color, java.util.Optional<?> clearColor, com.mojang.blaze3d.textures.GpuTextureView depth,
			java.util.OptionalDouble clearDepth, com.llamalad7.mixinextras.injector.wrapoperation.Operation<com.mojang.blaze3d.systems.RenderPass> original) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (hook != null) {
			Object pass = hook.openPass("weather", encoder, color, depth);
			if (pass != null) {
				return (com.mojang.blaze3d.systems.RenderPass) pass;
			}
		}
		return original.call(encoder, label, color, clearColor, depth, clearDepth);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"render"}, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"), require = 0)
	private void velo$packPipeline(com.mojang.blaze3d.systems.RenderPass pass, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		original.call(pass, hook == null ? pipeline : (com.mojang.blaze3d.pipeline.RenderPipeline) hook.pipelineFor(pass, pipeline));
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"render", "renderWeather"}, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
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
public abstract class VeloShadersPackWeatherMixin {
	// Shader pack gbuffers_weather program: 26.2 only.
}
//?}
