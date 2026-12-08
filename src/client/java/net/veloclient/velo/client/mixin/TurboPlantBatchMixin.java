package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** See PlantBatchKey. Only with Sodium (VeloMixinPlugin). */
//? if >=1.21.11 {
//? if >=26.2 {
/*@Mixin(targets = "net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch", remap = false)
*///?} else {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch", remap = false)
//?}
public abstract class TurboPlantBatchMixin implements net.veloclient.velo.client.modules.performance.PlantBatchKey {

	@org.spongepowered.asm.mixin.Unique
	private long velo$cameraKey;

	@Override
	public long velo$cameraKey() {
		return velo$cameraKey;
	}

	@Override
	public void velo$cameraKey(long key) {
		velo$cameraKey = key;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboPlantBatchMixin {
	// not on this version
}
*///?}
