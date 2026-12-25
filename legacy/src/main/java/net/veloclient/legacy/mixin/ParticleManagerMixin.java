package net.veloclient.legacy.mixin;

import net.minecraft.block.state.BlockState;
import net.minecraft.client.ParticleManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.veloclient.legacy.feature.MoreModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No Break Particles: no particles when a block breaks / while mining. */
@Mixin(ParticleManager.class)
public abstract class ParticleManagerMixin {

	@Inject(method = "addBlockMiningParticles(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/state/BlockState;)V", at = @At("HEAD"), cancellable = true)
	private void velo$break(BlockPos pos, BlockState state, CallbackInfo ci) {
		if (MoreModules.NoBreakParticles.noBreak()) {
			ci.cancel();
		}
	}

	@Inject(method = "addBlockMiningParticles(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/math/Direction;)V", at = @At("HEAD"), cancellable = true)
	private void velo$mining(BlockPos pos, Direction face, CallbackInfo ci) {
		if (MoreModules.NoBreakParticles.noMining()) {
			ci.cancel();
		}
	}
}
