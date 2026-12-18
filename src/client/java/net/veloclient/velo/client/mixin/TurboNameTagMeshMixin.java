package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo GPU text for name tags (see {@link net.veloclient.velo.client.modules.performance.GpuTextMeshes#takeNameTags}):
 * a player's name that stays the same is written once into a GPU mesh and then only drawn with the tag's matrix. Vanilla
 * keeps walking every submit (Essential's icon hooks that loop) but lays out and writes nothing for the taken ones.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.NameTagFeatureRenderer.class)
public abstract class TurboNameTagMeshMixin {

	@Inject(method = "buildGroup", at = @At("HEAD"), require = 0)
	private void velo$takeNameTags(net.minecraft.client.renderer.feature.FeatureFrameContext context,
			java.util.List<net.minecraft.client.renderer.feature.NameTagFeatureRenderer.Submit> submits, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.takeNameTags(context.font(), submits);
	}

	@WrapOperation(method = "buildGroup", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/feature/NameTagFeatureRenderer;prepareText(Lnet/minecraft/client/gui/Font;Lnet/minecraft/client/renderer/feature/NameTagFeatureRenderer$Submit;)Lnet/minecraft/client/gui/Font$PreparedText;"))
	private net.minecraft.client.gui.Font.PreparedText velo$skipTaken(net.minecraft.client.gui.Font font,
			net.minecraft.client.renderer.feature.NameTagFeatureRenderer.Submit submit, Operation<net.minecraft.client.gui.Font.PreparedText> original) {
		return net.veloclient.velo.client.modules.performance.GpuTextMeshes.nameTagTaken(submit)
				? net.veloclient.velo.client.modules.performance.GpuTextMeshes.NO_TEXT : original.call(font, submit);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboNameTagMeshMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
