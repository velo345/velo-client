package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Distant Detail, far block resolution (vanilla's chunk builder): in a section built from coarse blocks every block
 * state read is redirected to the corner of its 2x2x2 / 4x4x4 / 8x8x8 cell, so a cell is one block and the faces
 * between its blocks are never made. The cells divide 16, so the corner is always inside the section being built.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.chunk.ChunkRendererRegion.class)
public abstract class DistantDetailCoarseMixin {

	@ModifyVariable(method = "getBlockState", at = @At("HEAD"), argsOnly = true, require = 0)
	private net.minecraft.util.math.BlockPos velo$coarse(net.minecraft.util.math.BlockPos pos) {
		if (!DistantDetailModule.coarseOn()) {
			return pos;
		}
		int cell = DistantDetailModule.coarseCell();
		if (cell == 0) {
			return pos;
		}
		int x = DistantDetailModule.coarseSnap(pos.getX(), cell);
		int y = DistantDetailModule.coarseSnap(pos.getY(), cell);
		int z = DistantDetailModule.coarseSnap(pos.getZ(), cell);
		return x == pos.getX() && y == pos.getY() && z == pos.getZ() ? pos : new net.minecraft.util.math.BlockPos(x, y, z);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.chunk.RenderSectionRegion.class)
public abstract class DistantDetailCoarseMixin {

	@ModifyVariable(method = "getBlockState", at = @At("HEAD"), argsOnly = true, require = 0)
	private net.minecraft.core.BlockPos velo$coarse(net.minecraft.core.BlockPos pos) {
		if (!DistantDetailModule.coarseOn()) {
			return pos;
		}
		int cell = DistantDetailModule.coarseCell();
		if (cell == 0) {
			return pos;
		}
		int x = DistantDetailModule.coarseSnap(pos.getX(), cell);
		int y = DistantDetailModule.coarseSnap(pos.getY(), cell);
		int z = DistantDetailModule.coarseSnap(pos.getZ(), cell);
		return x == pos.getX() && y == pos.getY() && z == pos.getZ() ? pos : new net.minecraft.core.BlockPos(x, y, z);
	}
}
*///?}
