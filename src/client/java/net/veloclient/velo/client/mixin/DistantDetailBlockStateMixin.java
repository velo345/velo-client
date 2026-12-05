package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Distant Detail, far terrain (vanilla and Sodium chunk builders alike - both ask the block state):
 * <ul>
 * <li>render shape: plants, flowers, torches, rails, redstone dust... (no collision) report an invisible shape while a
 * far section is built, so the builder skips them (no model, no faces);</li>
 * <li>face culling: in a far section a leaf face towards another leaf block is skipped, so a tree is a solid shell
 * (together with the opaque leaf layer of DistantDetailLeavesMixin: vanilla's "fast leaves").</li>
 * </ul>
 * What a block state is (leaves / small plant / decoration / keep) is decided once and kept on the state. Outside far
 * section builds (and with the module off) only a volatile flag is read.
 */
//? if <26.1 {
@Mixin(net.minecraft.block.AbstractBlock.AbstractBlockState.class)
public abstract class DistantDetailBlockStateMixin {

	@Unique
	private byte velo$distantKind;

	@Shadow
	public abstract net.minecraft.block.Block getBlock();

	@ModifyReturnValue(method = "getRenderType", at = @At("RETURN"), require = 0)
	private net.minecraft.block.BlockRenderType velo$skipFar(net.minecraft.block.BlockRenderType type) {
		if (type != net.minecraft.block.BlockRenderType.MODEL || !DistantDetailModule.terrainOn()) {
			return type;
		}
		return DistantDetailModule.skip(velo$kind()) ? net.minecraft.block.BlockRenderType.INVISIBLE : type;
	}

	@ModifyReturnValue(method = "isSideInvisible", at = @At("RETURN"), require = 0)
	private boolean velo$leafShell(boolean invisible, net.minecraft.block.BlockState neighbor, net.minecraft.util.math.Direction side) {
		if (invisible || !DistantDetailModule.terrainOn() || velo$kind() != DistantDetailModule.LEAVES) {
			return invisible;
		}
		return neighbor.getBlock() instanceof net.minecraft.block.LeavesBlock && DistantDetailModule.farLeaves();
	}

	@Unique
	private int velo$kind() {
		int kind = velo$distantKind;
		if (kind == 0) {
			kind = velo$classify();
			velo$distantKind = (byte) kind;
		}
		return kind;
	}

	@Unique
	private int velo$classify() {
		net.minecraft.block.Block block = getBlock();
		if (block instanceof net.minecraft.block.LeavesBlock) {
			return DistantDetailModule.LEAVES;
		}
		// fire and portals light up the distance; snow layers and powder snow cover the ground
		if (block instanceof net.minecraft.block.AbstractFireBlock || block instanceof net.minecraft.block.NetherPortalBlock
				|| block instanceof net.minecraft.block.SnowBlock || block instanceof net.minecraft.block.PowderSnowBlock) {
			return DistantDetailModule.KEEP;
		}
		net.minecraft.block.BlockState self = (net.minecraft.block.BlockState) (Object) this;
		try {
			if (!self.getCollisionShape(net.minecraft.world.EmptyBlockView.INSTANCE, net.minecraft.util.math.BlockPos.ORIGIN).isEmpty()) {
				return DistantDetailModule.KEEP;
			}
		} catch (RuntimeException e) {
			return DistantDetailModule.KEEP; // a shape that needs a real world: leave it alone
		}
		return self.isReplaceable() && !(block instanceof net.minecraft.block.VineBlock)
				? DistantDetailModule.SMALL_PLANT : DistantDetailModule.DECORATION;
	}
}
//?} else {
/*@Mixin(net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase.class)
public abstract class DistantDetailBlockStateMixin {

	@Unique
	private byte velo$distantKind;

	@Shadow
	public abstract net.minecraft.world.level.block.Block getBlock();

	@ModifyReturnValue(method = "getRenderShape", at = @At("RETURN"), require = 0)
	private net.minecraft.world.level.block.RenderShape velo$skipFar(net.minecraft.world.level.block.RenderShape type) {
		if (type != net.minecraft.world.level.block.RenderShape.MODEL || !DistantDetailModule.terrainOn()) {
			return type;
		}
		return DistantDetailModule.skip(velo$kind()) ? net.minecraft.world.level.block.RenderShape.INVISIBLE : type;
	}

	@ModifyReturnValue(method = "skipRendering", at = @At("RETURN"), require = 0)
	private boolean velo$leafShell(boolean invisible, net.minecraft.world.level.block.state.BlockState neighbor, net.minecraft.core.Direction side) {
		if (invisible || !DistantDetailModule.terrainOn() || velo$kind() != DistantDetailModule.LEAVES) {
			return invisible;
		}
		return neighbor.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock && DistantDetailModule.farLeaves();
	}

	@Unique
	private int velo$kind() {
		int kind = velo$distantKind;
		if (kind == 0) {
			kind = velo$classify();
			velo$distantKind = (byte) kind;
		}
		return kind;
	}

	@Unique
	private int velo$classify() {
		net.minecraft.world.level.block.Block block = getBlock();
		if (block instanceof net.minecraft.world.level.block.LeavesBlock) {
			return DistantDetailModule.LEAVES;
		}
		// fire and portals light up the distance; snow layers and powder snow cover the ground
		if (block instanceof net.minecraft.world.level.block.BaseFireBlock || block instanceof net.minecraft.world.level.block.NetherPortalBlock
				|| block instanceof net.minecraft.world.level.block.SnowLayerBlock || block instanceof net.minecraft.world.level.block.PowderSnowBlock) {
			return DistantDetailModule.KEEP;
		}
		net.minecraft.world.level.block.state.BlockState self = (net.minecraft.world.level.block.state.BlockState) (Object) this;
		try {
			if (!self.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO).isEmpty()) {
				return DistantDetailModule.KEEP;
			}
		} catch (RuntimeException e) {
			return DistantDetailModule.KEEP; // a shape that needs a real world: leave it alone
		}
		return self.canBeReplaced() && !(block instanceof net.minecraft.world.level.block.VineBlock)
				? DistantDetailModule.SMALL_PLANT : DistantDetailModule.DECORATION;
	}
}
*///?}
