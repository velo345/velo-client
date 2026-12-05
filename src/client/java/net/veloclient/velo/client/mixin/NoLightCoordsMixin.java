package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.NoLightModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No Light without Sodium: block light lookups (chunk meshes, block entities) answer "full brightness" straight away
 * instead of reading the light engine. The lightmap is white then anyway (NoLightLightmapMixin / LightmapFullBrightMixin).
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class NoLightCoordsMixin {

	@Inject(method = "getLightmapCoordinates*", at = @At("HEAD"), cancellable = true, require = 0)
	private static void velo$full(CallbackInfoReturnable<Integer> cir) {
		if (NoLightModule.active()) {
			cir.setReturnValue(NoLightModule.FULL);
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.block.BlockModelLighter.class)
public abstract class NoLightCoordsMixin {

	@Inject(method = "getLightCoords", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$full(CallbackInfoReturnable<Integer> cir) {
		if (NoLightModule.active()) {
			cir.setReturnValue(NoLightModule.FULL);
		}
	}
}
*///?}
