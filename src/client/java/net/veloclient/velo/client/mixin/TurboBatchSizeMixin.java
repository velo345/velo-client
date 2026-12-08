package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** See BatchIndexSize; forgotten whenever the list is cleared, the only way its contents change. Only with Sodium. */
//? if >=1.21.11 && <26.2 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch", remap = false)
public abstract class TurboBatchSizeMixin implements net.veloclient.velo.client.modules.performance.BatchIndexSize {

	@org.spongepowered.asm.mixin.Unique
	private int velo$indexSize;

	@Override
	public int velo$indexSize() {
		return velo$indexSize;
	}

	@Override
	public void velo$indexSize(int size) {
		velo$indexSize = size;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "clear", at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
	private void velo$forget(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		velo$indexSize = 0;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboBatchSizeMixin {
	// Sodium 0.9 keeps this number itself
}
*///?}
