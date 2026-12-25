package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Crossed plants, meshing side (PlantFaces). Only with Sodium (VeloMixinPlugin). */
//? if >=1.21.11 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers", remap = false)
public abstract class TurboPlantMeshMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "createMesh", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$sortPlants(net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass, int visibleSlices,
			boolean forceUnassigned, boolean sliceReordering,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts> cir) {
		if (cir.getReturnValue() != null && !pass.isTranslucent()) {
			net.veloclient.velo.client.modules.performance.PlantFaces.sort(cir.getReturnValue());
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboPlantMeshMixin {
	// not on this version
}
*///?}
