package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/** Tells {@code TerrainOcclusion} about new section meshes. Only with Sodium (VeloMixinPlugin). */
//? if >=26.2 && <26.3 {
/*@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager", remap = false)
public abstract class TurboTerrainOcclusionRebuildMixin {

	@Inject(method = "updateSectionInfo", at = @At("HEAD"), require = 0)
	private void velo$terrainChanged(RenderSection section, net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionInfo info,
			CallbackInfoReturnable<Integer> cir) {
		if (TerrainOcclusion.ON) {
			TerrainOcclusion.sectionChanged(section.getCenterX(), section.getCenterY(), section.getCenterZ());
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOcclusionRebuildMixin {
	// hidden-section culling is 26.2 only
}
//?}
