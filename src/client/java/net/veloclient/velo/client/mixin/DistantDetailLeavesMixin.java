package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Distant Detail, fast leaves: in a far section leaves go into the opaque layer - vanilla's own "fast leaves" look
 * (no alpha test; the inner faces are culled by DistantDetailBlockStateMixin). Vanilla's section builder and Sodium
 * both ask this helper for a block's layer, per block state, on the builder thread.
 */
//? if <1.21.10 {
/*@Mixin(net.minecraft.client.render.RenderLayers.class)
public abstract class DistantDetailLeavesMixin {

	@ModifyReturnValue(method = "getBlockLayer", at = @At("RETURN"), require = 0)
	private static net.minecraft.client.render.RenderLayer velo$fastLeaves(net.minecraft.client.render.RenderLayer layer,
			net.minecraft.block.BlockState state) {
		return state.getBlock() instanceof net.minecraft.block.LeavesBlock && DistantDetailModule.farLeaves()
				? net.minecraft.client.render.RenderLayer.getSolid() : layer;
	}
}
*///?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.render.RenderLayers.class)
public abstract class DistantDetailLeavesMixin {

	@ModifyReturnValue(method = "getBlockLayer", at = @At("RETURN"), require = 0)
	private static net.minecraft.client.render.BlockRenderLayer velo$fastLeaves(net.minecraft.client.render.BlockRenderLayer layer,
			net.minecraft.block.BlockState state) {
		return state.getBlock() instanceof net.minecraft.block.LeavesBlock && DistantDetailModule.farLeaves()
				? net.minecraft.client.render.BlockRenderLayer.SOLID : layer;
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.BlockRenderLayers.class)
public abstract class DistantDetailLeavesMixin {

	@ModifyReturnValue(method = "getBlockLayer", at = @At("RETURN"), require = 0)
	private static net.minecraft.client.render.BlockRenderLayer velo$fastLeaves(net.minecraft.client.render.BlockRenderLayer layer,
			net.minecraft.block.BlockState state) {
		return state.getBlock() instanceof net.minecraft.block.LeavesBlock && DistantDetailModule.farLeaves()
				? net.minecraft.client.render.BlockRenderLayer.SOLID : layer;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.block.ModelBlockRenderer.class)
public abstract class DistantDetailLeavesMixin {

	// 26.x: the leaves layer follows the "cutout leaves" option through this helper - forced opaque when far
	@ModifyReturnValue(method = "forceOpaque", at = @At("RETURN"), require = 0)
	private static boolean velo$fastLeaves(boolean opaque, boolean cutoutLeaves, net.minecraft.world.level.block.state.BlockState state) {
		return opaque || state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock && DistantDetailModule.farLeaves();
	}
}
*///?}
