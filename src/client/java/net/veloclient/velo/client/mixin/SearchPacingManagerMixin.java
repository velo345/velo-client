package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.modules.performance.ChunkSearchPacing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Velo Turbo - fewer chunk searches ({@code ChunkSearchPacing}). Sodium up to 0.8 only (VeloMixinPlugin). */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager", remap = false)
public abstract class SearchPacingManagerMixin {

	@ModifyReturnValue(method = "needsUpdate", at = @At("RETURN"))
	private boolean velo$pace(boolean dirty) {
		return ChunkSearchPacing.searchNow(dirty);
	}

	@Inject(method = "update", at = @At("HEAD"))
	private void velo$searchStarts(CallbackInfo ci) {
		ChunkSearchPacing.searchStarts();
	}

	@Inject(method = "update", at = @At("RETURN"))
	private void velo$searchEnds(CallbackInfo ci) {
		ChunkSearchPacing.searchEnds();
	}

	// The old lists would still name the removed section.
	@Inject(method = "onSectionRemoved", at = @At("HEAD"))
	private void velo$removed(int x, int y, int z, CallbackInfo ci) {
		ChunkSearchPacing.urgent();
	}

	@Inject(method = "scheduleRebuild(IIIZ)V", at = @At("HEAD"))
	private void velo$edited(int x, int y, int z, boolean important, CallbackInfo ci) {
		if (important) {
			ChunkSearchPacing.urgent();
		}
	}
}
