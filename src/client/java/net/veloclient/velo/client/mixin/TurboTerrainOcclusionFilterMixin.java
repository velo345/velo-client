package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if (>=1.21.11 && <26.1) || >=26.2 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.veloclient.velo.client.modules.performance.TerrainOcclusion;
import org.spongepowered.asm.mixin.injection.At;
//?}

/** Leaves hidden sections out of a region's draw batch. Only with Sodium (VeloMixinPlugin). */
//? if (>=1.21.11 && <26.1) || >=26.2 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class TurboTerrainOcclusionFilterMixin {

	@WrapOperation(method = "fillCommandBuffer", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderList;sectionsWithGeometryIterator(Z)Lnet/caffeinemc/mods/sodium/client/util/iterator/ByteIterator;"),
			require = 0)
	private static ByteIterator velo$skipHidden(ChunkRenderList list, boolean reverse, Operation<ByteIterator> original) {
		ByteIterator sections = original.call(list, reverse);
		return TerrainOcclusion.ON ? TerrainOcclusion.visible(list.getRegion(), sections) : sections;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOcclusionFilterMixin {
	// no hidden-section culling on this version
}
*///?}
