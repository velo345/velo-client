package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.NoLightModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * No Light without Sodium: vanilla's block model renderer takes its flat path (no ambient occlusion: no neighbour light
 * and shade reads per face corner). Sodium has its own lighting - see NoLightSodiumMixin.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.block.BlockModelRenderer.class)
public abstract class NoLightBlockMixin {

	@Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MinecraftClient;isAmbientOcclusionEnabled()Z"), require = 0)
	private boolean velo$noSmooth() {
		return !NoLightModule.active() && !net.veloclient.velo.client.modules.performance.DistantDetailModule.farFlatShading()
				&& net.minecraft.client.MinecraftClient.isAmbientOcclusionEnabled();
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.block.ModelBlockRenderer.class)
public abstract class NoLightBlockMixin {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private boolean ambientOcclusion;

	@Redirect(method = "tesselateBlock", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;ambientOcclusion:Z",
			opcode = org.objectweb.asm.Opcodes.GETFIELD), require = 0)
	private boolean velo$noSmooth(net.minecraft.client.renderer.block.ModelBlockRenderer self) {
		return !NoLightModule.active() && !net.veloclient.velo.client.modules.performance.DistantDetailModule.farFlatShading() && ambientOcclusion;
	}
}
*///?}
