package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.veloclient.velo.client.modules.performance.ChunkSearchPacing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fewer chunk searches: whether Sodium wants this frame's chunks finished at once (its second boolean). */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class SearchPacingRendererMixin {

	@Inject(method = "setupTerrain", at = @At("HEAD"))
	private void velo$immediate(CallbackInfo ci, @Local(argsOnly = true, ordinal = 1) boolean immediately) {
		ChunkSearchPacing.immediate(immediately);
	}
}
