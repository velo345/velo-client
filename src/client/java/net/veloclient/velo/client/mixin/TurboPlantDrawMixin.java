package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
//? if >=26.2 {
/*import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
*///?} else {
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
//?}
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.veloclient.velo.client.modules.performance.PlantBatchKey;
import net.veloclient.velo.client.modules.performance.PlantFaces;
import org.spongepowered.asm.mixin.injection.At;
//?}

/** Crossed plants, drawing side (PlantFaces). Only with Sodium (VeloMixinPlugin). */
//? if >=1.21.11 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class TurboPlantDrawMixin {

	// Sodium keeps a far region's list while the camera moves: fine for block faces, not for diagonal ones.
	// 26.3 makes the lists in prepare() and only reads them in render(): a list dropped there would stay empty.
	//? if >=26.3 {
	/*@WrapOperation(method = "prepare", require = 0, at = @At(value = "INVOKE", target =
			"Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;"))
	*///?} else if >=26.2 {
	/*@WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE", target =
			"Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;"))
	*///?} else {
	@WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE", target =
			"Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"))
	//?}
	private MultiDrawBatch velo$listFor(RenderRegion region, TerrainRenderPass pass, Operation<MultiDrawBatch> original,
			@Local(argsOnly = true) CameraTransform camera) {
		MultiDrawBatch batch = original.call(region, pass);
		PlantBatchKey made = (PlantBatchKey) (Object) batch;
		long key = PlantFaces.wanted(pass.isTranslucent()) ? PlantFaces.cameraKey(camera.x, camera.z) : 0L;
		// also when it stops being wanted (shaders switched on): a list with faces left out has to go
		if (batch.isFilled && made.velo$cameraKey() != key) {
			batch.clear();
		}
		if (!batch.isFilled) {
			made.velo$cameraKey(key);
		}
		PlantFaces.filling(key != 0L && !batch.isFilled, key, region.getChunkX(), region.getChunkZ());
		return batch;
	}

	//? if >=26.2 {
	/*@WrapOperation(method = "fillCommandBuffer", require = 0, at = @At(value = "INVOKE", target =
			"Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;addSharedIndexedDrawCommands(Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;JI)V"))
	*///?} else {
	@WrapOperation(method = "fillCommandBuffer", require = 0, at = @At(value = "INVOKE", target =
			"Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;addSharedIndexedDrawCommands(Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;JI)V"))
	//?}
	private static void velo$leaveBacksOut(MultiDrawBatch batch, long data, int visible, Operation<Void> original) {
		if (!PlantFaces.emit(batch, data, visible)) {
			original.call(batch, data, visible);
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboPlantDrawMixin {
	// no Sodium hooks on this version
}
*///?}
