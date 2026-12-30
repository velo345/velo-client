package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.3 {
/*import com.mojang.blaze3d.textures.GpuSampler;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else if >=26.2 {
/*import com.mojang.blaze3d.textures.GpuSampler;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else if >=26.1 {
/*import com.mojang.blaze3d.textures.GpuSampler;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else if >=1.21.11 {
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.render.BlockRenderLayerGroup;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/** Drives {@code TerrainOcclusion} around Sodium's opaque terrain. Only with Sodium (VeloMixinPlugin). */
//? if >=26.4 {
/*// 26.4: drawChunkLayer takes no sampler any more
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class TurboTerrainOcclusionDrawMixin {

	@Shadow
	private RenderSectionManager renderSectionManager;

	// 26.3 fills the draw lists here, ahead of drawing, and drawing only reads them: lists dropped any later leave their
	// whole region out of the frame (Iris stops the game over it).
	@Inject(method = "prepareChunkRendering", at = @At("HEAD"), require = 0)
	private void velo$leaveHiddenOut(ChunkRenderMatrices matrices, double x, double y, double z, CallbackInfo ci) {
		if (TerrainOcclusion.ON && renderSectionManager != null) {
			TerrainOcclusion.beforeOpaque(renderSectionManager, x, y, z);
		}
	}

	// a render pass is open here: the picture is taken by TurboTerrainOcclusionPassMixin
	@Inject(method = "drawChunkLayer", at = @At("TAIL"), require = 0)
	private void velo$remember(com.mojang.renderpearl.api.commands.RenderPass pass, ChunkSectionLayerGroup group,
			ChunkRenderMatrices matrices, double x, double y, double z,
			net.minecraft.client.renderer.oit.OitStage stage, boolean last, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.drawn(renderSectionManager, matrices, x, y, z);
		}
	}
}
*///?} else if >=26.3 {
/*@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class TurboTerrainOcclusionDrawMixin {

	@Shadow
	private RenderSectionManager renderSectionManager;

	// 26.3 fills the draw lists here, ahead of drawing, and drawing only reads them: lists dropped any later leave their
	// whole region out of the frame (Iris stops the game over it).
	@Inject(method = "prepareChunkRendering", at = @At("HEAD"), require = 0)
	private void velo$leaveHiddenOut(ChunkRenderMatrices matrices, double x, double y, double z, CallbackInfo ci) {
		if (TerrainOcclusion.ON && renderSectionManager != null) {
			TerrainOcclusion.beforeOpaque(renderSectionManager, x, y, z);
		}
	}

	// a render pass is open here: the picture is taken by TurboTerrainOcclusionPassMixin
	@Inject(method = "drawChunkLayer", at = @At("TAIL"), require = 0)
	private void velo$remember(com.mojang.renderpearl.api.commands.RenderPass pass, ChunkSectionLayerGroup group,
			ChunkRenderMatrices matrices, double x, double y, double z, GpuSampler sampler,
			net.minecraft.client.renderer.oit.OitStage stage, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.drawn(renderSectionManager, matrices, x, y, z);
		}
	}
}
*///?} else if >=26.2 {
/*@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class TurboTerrainOcclusionDrawMixin {

	@Shadow
	private RenderSectionManager renderSectionManager;

	@Inject(method = "drawChunkLayer", at = @At("HEAD"), require = 0)
	private void velo$leaveHiddenOut(ChunkSectionLayerGroup group, ChunkRenderMatrices matrices, double x, double y, double z,
			GpuSampler sampler, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.beforeOpaque(renderSectionManager, x, y, z);
		}
	}

	@Inject(method = "drawChunkLayer", at = @At("TAIL"), require = 0)
	private void velo$lookAtDepth(ChunkSectionLayerGroup group, ChunkRenderMatrices matrices, double x, double y, double z,
			GpuSampler sampler, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.drawn(renderSectionManager, matrices, x, y, z);
			TerrainOcclusion.picture();
		}
	}
}
*///?} else if >=26.1 {
/*@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class TurboTerrainOcclusionDrawMixin {

	@Shadow
	private RenderSectionManager renderSectionManager;

	@Inject(method = "drawChunkLayer", at = @At("HEAD"), require = 0)
	private void velo$leaveHiddenOut(ChunkSectionLayerGroup group, ChunkRenderMatrices matrices, double x, double y, double z,
			GpuSampler sampler, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.beforeOpaque(renderSectionManager, x, y, z);
		}
	}

	// Sodium's own state is still in charge here: the picture is taken by TurboTerrainOcclusionPassMixin
	@Inject(method = "drawChunkLayer", at = @At("TAIL"), require = 0)
	private void velo$remember(ChunkSectionLayerGroup group, ChunkRenderMatrices matrices, double x, double y, double z,
			GpuSampler sampler, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == ChunkSectionLayerGroup.OPAQUE) {
			TerrainOcclusion.drawn(renderSectionManager, matrices, x, y, z);
		}
	}
}
*///?} else if >=1.21.11 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class TurboTerrainOcclusionDrawMixin {

	@Shadow
	private RenderSectionManager renderSectionManager;

	@Inject(method = "drawChunkLayer", at = @At("HEAD"), require = 0)
	private void velo$leaveHiddenOut(BlockRenderLayerGroup group, ChunkRenderMatrices matrices, double x, double y, double z,
			GpuSampler sampler, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == BlockRenderLayerGroup.OPAQUE) {
			TerrainOcclusion.beforeOpaque(renderSectionManager, x, y, z);
		}
	}

	// Sodium's own state is still in charge here: the picture is taken by TurboTerrainOcclusionPassMixin
	@Inject(method = "drawChunkLayer", at = @At("TAIL"), require = 0)
	private void velo$remember(BlockRenderLayerGroup group, ChunkRenderMatrices matrices, double x, double y, double z,
			GpuSampler sampler, CallbackInfo ci) {
		if (TerrainOcclusion.ON && group == BlockRenderLayerGroup.OPAQUE) {
			TerrainOcclusion.drawn(renderSectionManager, matrices, x, y, z);
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOcclusionDrawMixin {
	// no hidden-section culling on this version
}
*///?}
