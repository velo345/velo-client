package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

// Rewind Studio: how far away the world is without anybody in it - what the cut-out compares the finished frame with.
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class StudioCutMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "method_62214", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/WorldRenderer;pushEntityRenders(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/state/WorldRenderState;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;)V"))
	private void velo$beforeEntities(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioCut.beforeEntities();
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioCutMixin {
}
*///?} else if <26.2 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class StudioCutMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;submitEntities(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"))
	private void velo$beforeEntities(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioCut.beforeEntities();
	}
}
*///?} else if <26.3 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class StudioCutMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSolid()V"))
	private void velo$beforeEntities(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.devbuild.rewind.StudioCut.beforeEntities();
	}
}
*///?} else if <26.4 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class StudioCutMixin {

	@org.spongepowered.asm.mixin.Shadow
	private com.mojang.renderpearl.api.textures.GpuSampler chunkLayerSampler;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.renderer.state.level.LevelRenderState levelRenderState;

	// Terrain and entities share one pass here: only when it is needed, the terrain is drawn once more ahead of it.
	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", ordinal = 0,
			target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
	private void velo$beforeEntities(com.mojang.renderpearl.api.buffers.GpuBufferSlice fog, boolean improved, net.minecraft.client.renderer.chunk.ChunkSectionsToRender chunks,
			net.minecraft.client.renderer.feature.FeatureRenderDispatcher.PreparedFrame prepared, boolean a, boolean b, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (!net.veloclient.velo.devbuild.rewind.StudioCut.wantsBefore()) {
			return;
		}
		var client = net.minecraft.client.Minecraft.getInstance();
		var main = client.gameRenderer.mainRenderTarget();
		var blocks = client.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
		try (var pass = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "velo studio terrain",
				main.getColorTextureView(), java.util.Optional.empty(), main.getDepthTextureView(), java.util.OptionalDouble.empty())) {
			com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
			chunks.renderGroup(net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.OPAQUE, pass, chunkLayerSampler, blocks, levelRenderState.renderWireframeTerrain);
		}
		net.veloclient.velo.devbuild.rewind.StudioCut.beforeEntities();
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class StudioCutMixin {

	@org.spongepowered.asm.mixin.Shadow
	private com.mojang.renderpearl.api.textures.GpuSampler chunkLayerSampler;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.renderer.state.level.LevelRenderState levelRenderState;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.renderer.LevelTargetBundle targets;

	@org.spongepowered.asm.mixin.Shadow
	private net.minecraft.client.renderer.chunk.ChunkSectionsToRender.ImprovedFogTextures getImprovedFogTextures() {
		throw new AssertionError();
	}

	// Terrain and entities share one pass here: only when it is needed, the terrain is drawn once more ahead of it.
	@org.spongepowered.asm.mixin.injection.Inject(method = "lambda$addMainPass$0", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", ordinal = 0,
			target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
	private void velo$beforeEntities(com.mojang.renderpearl.api.buffers.GpuBufferSlice fog, net.minecraft.client.renderer.feature.FeatureRenderDispatcher.PreparedFrame prepared, boolean improved,
			net.minecraft.client.renderer.chunk.ChunkSectionsToRender chunks, boolean a, boolean b, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (!net.veloclient.velo.devbuild.rewind.StudioCut.wantsBefore()) {
			return;
		}
		var client = net.minecraft.client.Minecraft.getInstance();
		var main = client.gameRenderer.mainRenderTarget();
		var blocks = client.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).textureView();
		var near = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.NEAREST);
		try (var pass = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "velo studio terrain",
				net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH, main.getColorTextureView(), java.util.Optional.empty(), main.getDepthTextureView(), java.util.OptionalDouble.of(0))) {
			com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("WaterMaskSampler", targets.waterMask.get().getColorTextureView(), near);
			chunks.renderGroup(net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.OPAQUE, pass, chunkLayerSampler, blocks, getImprovedFogTextures(), levelRenderState.renderWireframeTerrain,
					prepared.hasAnyWaterMask());
		}
		net.veloclient.velo.devbuild.rewind.StudioCut.beforeEntities();
	}
}
*///?}
