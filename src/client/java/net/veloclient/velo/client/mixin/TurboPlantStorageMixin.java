package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Crossed plants: which sorted mesh sits where (PlantFaces). Only with Sodium (VeloMixinPlugin). */
//? if >=1.21.11 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage", remap = false)
public abstract class TurboPlantStorageMixin {

	@org.spongepowered.asm.mixin.Shadow
	public abstract long getDataPointer(int section);

	@org.spongepowered.asm.mixin.injection.Inject(method = "setVertexData", at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$placed(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) int section,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) int[] segments) {
		net.veloclient.velo.client.modules.performance.PlantFaces.placed(getDataPointer(section), section, segments);
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "removeData(IZZ)V", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$removed(int section, boolean vertices, boolean indices, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (vertices) {
			net.veloclient.velo.client.modules.performance.PlantFaces.removed(getDataPointer(section));
		}
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "delete", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$deleted(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		for (int section = 0; section < 256; section++) {
			net.veloclient.velo.client.modules.performance.PlantFaces.removed(getDataPointer(section));
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboPlantStorageMixin {
	// not on this version
}
*///?}
