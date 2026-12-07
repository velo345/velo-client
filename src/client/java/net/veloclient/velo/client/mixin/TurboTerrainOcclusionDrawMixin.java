package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import com.mojang.blaze3d.textures.GpuSampler;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/** Drives {@code TerrainOcclusion} around Sodium's opaque terrain. Only with Sodium (VeloMixinPlugin). */
//? if >=26.2 && <26.3 {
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
			TerrainOcclusion.afterOpaque(renderSectionManager, matrices, x, y, z);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOcclusionDrawMixin {
	// hidden-section culling is 26.2 only
}
//?}
