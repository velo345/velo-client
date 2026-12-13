package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Distant Detail, far block resolution with Sodium: its world slice answers the mesher's block-state reads, so the
 * coordinates are snapped to the cell corner here (see {@link DistantDetailCoarseMixin}). Sodium's own classes are not
 * needed to compile; the mixin is only applied when they are there.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
public abstract class DistantDetailCoarseSodiumMixin {

	@ModifyVariable(method = "getBlockState(III)", at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false, require = 0)
	private int velo$x(int x) {
		return DistantDetailModule.coarseOn() && DistantDetailModule.coarseCell() != 0 ? DistantDetailModule.coarseSnap(x, DistantDetailModule.coarseCell()) : x;
	}

	@ModifyVariable(method = "getBlockState(III)", at = @At("HEAD"), argsOnly = true, ordinal = 1, remap = false, require = 0)
	private int velo$y(int y) {
		return DistantDetailModule.coarseOn() && DistantDetailModule.coarseCell() != 0 ? DistantDetailModule.coarseSnap(y, DistantDetailModule.coarseCell()) : y;
	}

	@ModifyVariable(method = "getBlockState(III)", at = @At("HEAD"), argsOnly = true, ordinal = 2, remap = false, require = 0)
	private int velo$z(int z) {
		return DistantDetailModule.coarseOn() && DistantDetailModule.coarseCell() != 0 ? DistantDetailModule.coarseSnap(z, DistantDetailModule.coarseCell()) : z;
	}
}
