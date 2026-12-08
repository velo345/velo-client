package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.3 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else if >=26.1 && <26.2 {
/*import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.textures.GpuSampler;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
*///?} else if >=1.21.11 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.render.BlockRenderLayerGroup;
import net.minecraft.client.render.SectionRenderState;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
//?}

/**
 * The moment without an open render pass in which {@code TerrainOcclusion} looks at the depth of the opaque terrain.
 * 26.2 has one right after Sodium's own draw and needs nothing here. Only with Sodium (VeloMixinPlugin).
 */
//? if >=26.3 {
/*@Mixin(LevelRenderer.class)
public abstract class TurboTerrainOcclusionPassMixin {

	@Shadow
	@Final
	private net.minecraft.client.renderer.LevelTargetBundle targets;
	@Shadow
	@Final
	private net.minecraft.client.renderer.texture.TextureManager textureManager;
	@Shadow
	@Final
	private net.minecraft.client.renderer.state.level.LevelRenderState levelRenderState;
	@Shadow
	private GpuSampler chunkLayerSampler;

	@Unique
	private boolean velo$terrainDone;

	// Entities are drawn into the same pass as the terrain. On a picture frame the terrain gets a pass of its own first:
	// both passes keep what is in the targets, so the image is the same.
	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"),
			require = 0)
	private void velo$terrainFirst(CallbackInfo ci, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) ChunkSectionsToRender chunks) {
		velo$terrainDone = false;
		if (!TerrainOcclusion.ON || !TerrainOcclusion.wantsPicture()) {
			return;
		}
		TerrainOcclusion.forgetDrawn();
		var main = (com.mojang.blaze3d.pipeline.RenderTarget) targets.main.get();
		var atlas = textureManager.getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
		try (var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Velo terrain first",
				main.getColorTextureView(), java.util.Optional.empty(), main.getDepthTextureView(), java.util.OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);
			chunks.renderGroup(ChunkSectionLayerGroup.OPAQUE, pass, chunkLayerSampler, atlas, levelRenderState.renderWireframeTerrain);
		}
		velo$terrainDone = true;
		TerrainOcclusion.picture();
	}

	@WrapOperation(method = "executeSolid", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Z)V"),
			require = 0)
	private void velo$notTwice(ChunkSectionsToRender chunks, ChunkSectionLayerGroup group, com.mojang.renderpearl.api.commands.RenderPass pass,
			GpuSampler sampler, GpuTextureView atlas, boolean wireframe, Operation<Void> original) {
		if (velo$terrainDone && group == ChunkSectionLayerGroup.OPAQUE) {
			velo$terrainDone = false;
			return;
		}
		original.call(chunks, group, pass, sampler, atlas, wireframe);
	}
}
*///?} else if >=26.1 && <26.2 {
/*@Mixin(ChunkSectionsToRender.class)
public abstract class TurboTerrainOcclusionPassMixin {

	// wraps the whole method, so it also surrounds the code Sodium puts in its place
	@WrapMethod(method = "renderGroup")
	private void velo$lookAtDepth(ChunkSectionLayerGroup group, GpuSampler sampler, Operation<Void> original) {
		original.call(group, sampler);
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.picture();
		}
	}
}
*///?} else if >=1.21.11 && <26.1 {
@Mixin(SectionRenderState.class)
public abstract class TurboTerrainOcclusionPassMixin {

	// wraps the whole method, so it also surrounds the code Sodium puts in its place
	@WrapMethod(method = "renderSection")
	private void velo$lookAtDepth(BlockRenderLayerGroup group, GpuSampler sampler, Operation<Void> original) {
		original.call(group, sampler);
		if (TerrainOcclusion.ON && group == BlockRenderLayerGroup.OPAQUE) {
			TerrainOcclusion.picture();
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOcclusionPassMixin {
	// nothing to do on this version
}
*///?}
