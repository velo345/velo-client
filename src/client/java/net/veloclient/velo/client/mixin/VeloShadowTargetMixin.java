package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
//? if >=26.2 && <26.3 {
/*import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import net.veloclient.velo.client.modules.rendering.VeloShadowMap;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
*///?}

/**
 * Velo Shaders' shadow pass, inside Sodium's chunk renderer: its draws go to the shadow map while
 * {@link VeloShadowMap#rendering}, and block-face culling (which drops the sides facing away from
 * the camera - exactly what the sun sees) stays off while the shadow map is in use. The draw
 * batches are cached, and the shadow pass fills them first, so the camera pass shares them.
 */
@Pseudo
//? if >=26.3 {
/*@Mixin(value = net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer.class, remap = false)
public abstract class VeloShadowTargetMixin implements net.veloclient.velo.client.modules.rendering.VeloShouldDrawAccess {

	@org.spongepowered.asm.mixin.Shadow(remap = false)
	@org.spongepowered.asm.mixin.Final
	private boolean[] shouldDraw;

	@Override
	public boolean[] velo$shouldDraw() {
		return shouldDraw;
	}

	// The shadow pass prepares and draws its own section list, so it must not use (or refill) the batches Sodium
	// caches for the camera. 26.3 fills them in prepare() and draws them in render().
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"prepare", "render"}, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;"),
			require = 0)
	private net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch velo$shadowBatch(
			net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion region,
			net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch> original) {
		if (net.veloclient.velo.client.modules.rendering.VeloShadowMap.rendering) {
			return net.veloclient.velo.client.modules.rendering.VeloShadowLists.INSTANCE.batch(region, pass);
		}
		return original.call(region, pass);
	}

	// Block-face culling drops the sides facing away from the camera - exactly what the sun sees.
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "prepare", at = @org.spongepowered.asm.mixin.injection.At(value = "FIELD",
			target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"), require = 0)
	private boolean velo$allFacesForShadows(boolean original) {
		return original && !net.veloclient.velo.client.modules.rendering.VeloShadowMap.rendering;
	}

	// ---- a running shader pack (26.3): its pipeline and textures on the pass Sodium draws into ----

	@org.spongepowered.asm.mixin.Unique
	private com.mojang.renderpearl.api.pipeline.RenderPipeline velo$program;

	// Sodium's RenderPipeline for this pass (26.3 passes take the compiled one, so the original is caught here)
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;Lnet/minecraft/client/renderer/oit/OitStage;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"),
			require = 0)
	private com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline velo$catchProgram(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline> original) {
		velo$program = pipeline;
		return original.call(pipeline);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;Lnet/minecraft/client/renderer/oit/OitStage;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setPipeline(Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;)V"),
			require = 0)
	private void velo$packPipeline(com.mojang.renderpearl.api.commands.RenderPass pass, com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline compiled,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrainPass) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		boolean ours = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering
				|| (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packDrawing
						&& !net.veloclient.velo.client.modules.rendering.VeloShadowMap.rendering);
		if (hook != null && ours && velo$program != null && hook.bindPipeline(pass, terrainPass, velo$program)) {
			return;
		}
		original.call(pass, compiled);
	}

	// After Sodium bound the block atlas: the pack's own textures and uniforms.
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;Lnet/minecraft/client/renderer/oit/OitStage;)V",
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V"),
			require = 0)
	private void velo$packTextures(com.mojang.renderpearl.api.commands.RenderPass pass, String name, com.mojang.renderpearl.api.textures.GpuTextureView view,
			com.mojang.renderpearl.api.textures.GpuSampler sampler, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrainPass) {
		original.call(pass, name, view, sampler);
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (hook != null && "u_BlockTex".equals(name)) {
			if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering) {
				hook.bindShadow(pass, terrainPass, view);
			} else if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packDrawing
					&& !net.veloclient.velo.client.modules.rendering.VeloShadowMap.rendering) {
				hook.bind(pass, terrainPass, view);
			}
		}
	}
}
*///?} else if >=26.2 {
/*@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class VeloShadowTargetMixin {

	// The shadow pass draws its own section list, so it must not use (or refill) the batches Sodium caches for the camera.
	@WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;"),
			require = 1)
	private net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch velo$shadowBatch(
			net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion region,
			net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass,
			Operation<net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch> original) {
		if (VeloShadowMap.rendering) {
			return net.veloclient.velo.client.modules.rendering.VeloShadowLists.INSTANCE.batch(region, pass);
		}
		return original.call(region, pass);
	}

	@ModifyExpressionValue(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V", at = @At(value = "FIELD",
			target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"), require = 1)
	private boolean velo$allFacesForShadows(boolean original) {
		return original && !VeloShadersModule.shadowMapActive() && !net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering;
	}

	@WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"),
			require = 1)
	private RenderPass velo$intoShadowMap(CommandEncoder encoder, Supplier<String> label, GpuTextureView color, Optional<?> clearColor,
			GpuTextureView depth, OptionalDouble clearDepth, Operation<RenderPass> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrainPass) {
		var packHook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering && packHook != null) {
			Object shadowPass = packHook.openShadowPass(encoder, terrainPass);
			if (shadowPass != null) {
				return (RenderPass) shadowPass;
			}
		}
		if (VeloShadowMap.rendering) {
			var target = VeloShadowMap.target();
			return original.call(encoder, (Supplier<String>) () -> "Velo shadow map", target.getColorTextureView(), clearColor,
					target.getDepthTextureView(), clearDepth);
		}
		// a running shader pack draws the terrain into its G-buffer (several colour targets)
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (hook != null) {
			Object pass = hook.openPass(encoder, terrainPass, color, depth);
			if (pass != null) {
				return (RenderPass) pass;
			}
		}
		return original.call(encoder, label, color, clearColor, depth, clearDepth);
	}

	// The pack's terrain pipeline instead of Sodium's (same vertex format, same push constants).
	@WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"), require = 0)
	private void velo$packPipeline(RenderPass pass, com.mojang.blaze3d.pipeline.RenderPipeline pipeline, Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrainPass) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (hook != null && net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering) {
			pipeline = (com.mojang.blaze3d.pipeline.RenderPipeline) hook.shadowPipeline(terrainPass, pipeline);
		} else if (hook != null && !VeloShadowMap.rendering) {
			pipeline = (com.mojang.blaze3d.pipeline.RenderPipeline) hook.pipeline(terrainPass, pipeline);
		}
		original.call(pass, pipeline);
	}

	// After Sodium bound the block atlas: the pack's own textures and uniforms.
	@WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderPass;bindTexture(Ljava/lang/String;Lcom/mojang/blaze3d/textures/GpuTextureView;Lcom/mojang/blaze3d/textures/GpuSampler;)V"), require = 0)
	private void velo$packTextures(RenderPass pass, String name, GpuTextureView view, com.mojang.blaze3d.textures.GpuSampler sampler, Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrainPass) {
		original.call(pass, name, view, sampler);
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook;
		if (hook != null && "u_BlockTex".equals(name)) {
			if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering) {
				hook.bindShadow(pass, terrainPass, view);
			} else if (!VeloShadowMap.rendering) {
				hook.bind(pass, terrainPass, view);
			}
		}
	}
}
*///?} else if >=26.1 {
/*@Mixin(value = net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer.class, remap = false)
public abstract class VeloShadowTargetMixin {

	// 26.1 (Sodium 0.8): the shadow pass draws its own section list, so it must not use (or refill) the camera's batches;
	// Velo's Vulkan terrain picks the shadow targets and program itself (SodiumTerrain.shadowPass).
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;)V", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"),
			require = 1)
	private net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch velo$shadowBatch(
			net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion region,
			net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch> original) {
		if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering) {
			return net.veloclient.velo.client.modules.rendering.VeloShadowLists.INSTANCE.batch(region, pass);
		}
		return original.call(region, pass);
	}

	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZLcom/mojang/blaze3d/textures/GpuSampler;)V", at = @org.spongepowered.asm.mixin.injection.At(value = "FIELD",
			target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"), require = 1)
	private boolean velo$allFacesForShadows(boolean original) {
		return original && !net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering;
	}
}
*///?} else if >=1.21.11 {
@Mixin(value = net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer.class, remap = false)
public abstract class VeloShadowTargetMixin {

	// 26.1 (Sodium 0.8): the shadow pass draws its own section list, so it must not use (or refill) the camera's batches;
	// Velo's Vulkan terrain picks the shadow targets and program itself (SodiumTerrain.shadowPass).
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"),
			require = 1)
	private net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch velo$shadowBatch(
			net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion region,
			net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch> original) {
		if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering) {
			return net.veloclient.velo.client.modules.rendering.VeloShadowLists.INSTANCE.batch(region, pass);
		}
		return original.call(region, pass);
	}

	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render", at = @org.spongepowered.asm.mixin.injection.At(value = "FIELD",
			target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"), require = 1)
	private boolean velo$allFacesForShadows(boolean original) {
		return original && !net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.shadowRendering;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadowTargetMixin {
	// Velo Shaders' shadow pass: 26.2 with Sodium only (VeloMixinPlugin skips it elsewhere).
}
*///?}
