package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Sodium counts a draw list's indices on every frame it draws it; once per fill is enough. Only with Sodium. */
//? if >=1.21.11 && <26.2 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class TurboBatchSizeDrawMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", require = 0,
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
					target = "Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;getIndexBufferSize()I"))
	private int velo$countedOnce(net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch batch,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original) {
		var kept = (net.veloclient.velo.client.modules.performance.BatchIndexSize) (Object) batch;
		int size = kept.velo$indexSize();
		if (size == 0) {
			size = original.call(batch);
			kept.velo$indexSize(size);
		}
		return size;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboBatchSizeDrawMixin {
	// Sodium 0.9 keeps this number itself
}
*///?}
