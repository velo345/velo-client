package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.veloclient.velo.client.modules.performance.NoLightModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * No Light without Sodium: vanilla's block model renderer takes its flat path (no ambient occlusion: no neighbour light
 * and shade reads per face corner). Sodium has its own lighting - see NoLightSodiumMixin.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.block.BlockModelRenderer.class)
public abstract class NoLightBlockMixin {

	@ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MinecraftClient;isAmbientOcclusionEnabled()Z"), require = 0)
	private boolean velo$noSmooth(boolean ambientOcclusion) {
		return ambientOcclusion && !NoLightModule.active()
				&& !net.veloclient.velo.client.modules.performance.DistantDetailModule.farFlatShading();
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.block.ModelBlockRenderer.class)
public abstract class NoLightBlockMixin {

	@ModifyExpressionValue(method = "tesselateBlock", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;ambientOcclusion:Z",
			opcode = org.objectweb.asm.Opcodes.GETFIELD), require = 0)
	private boolean velo$noSmooth(boolean ambientOcclusion) {
		return ambientOcclusion && !NoLightModule.active()
				&& !net.veloclient.velo.client.modules.performance.DistantDetailModule.farFlatShading();
	}
}
*///?}
