package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo GPU block displays, the drawing side: right after vanilla's solid features of the frame; the frame's displays
 * are dropped when vanilla closes it. 26.2 opens a pass of its own there; 26.3 draws into the pass vanilla's solid
 * features ran in. 26.2 and 26.3 (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(targets = "net.minecraft.client.renderer.feature.FeatureRenderDispatcher$PreparedFrame")
public abstract class TurboEntityBlockDisplayDrawMixin {

	@Shadow
	private net.minecraft.client.renderer.SubmitNodeStorage submitNodeStorage;

	@Inject(method = "executeSolid", at = @At("TAIL"), require = 0)
	private void velo$drawBlockDisplays(CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.draw(submitNodeStorage);
	}

	// Frozen text displays go where vanilla's text goes: after its text and custom geometry, before its translucent blocks and
	// items. Those write depth - text drawn after them vanished behind a translucent display.
	@Inject(method = "executeTranslucent", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/SubmitNodeStorage;getSubmitsPerOrder()Lit/unimi/dsi/fastutil/ints/Int2ObjectAVLTreeMap;", ordinal = 1), require = 0)
	private void velo$drawFrozenTextInOrder(CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.flushFrozenLeft();
	}

	// the same if the one above found no place: nothing is left to draw otherwise
	@Inject(method = "executeTranslucent", at = @At("TAIL"), require = 0)
	private void velo$drawFrozenText(CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.flushFrozenLeft();
	}

	@Inject(method = "close", at = @At("HEAD"), require = 0)
	private void velo$endBlockDisplays(CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.endFrame(submitNodeStorage);
	}
}
*///?} else if >=26.3 {
/*@Mixin(targets = "net.minecraft.client.renderer.feature.FeatureRenderDispatcher$PreparedFrame")
public abstract class TurboEntityBlockDisplayDrawMixin {

	@Shadow
	private net.minecraft.client.renderer.SubmitNodeStorage submitNodeStorage;

	@Inject(method = "executeSolid", at = @At("TAIL"), require = 0)
	private void velo$drawBlockDisplays(com.mojang.renderpearl.api.commands.RenderPass pass, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.draw(submitNodeStorage, pass);
	}

	// Velo static displays: frozen text displays go where vanilla's text goes: after its text and custom geometry, before its
	// translucent blocks and items. Those write depth - text drawn after them vanished behind a translucent display.
	@Inject(method = "executeTranslucent", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/SubmitNodeStorage;getSubmitsPerOrder()Lit/unimi/dsi/fastutil/ints/Int2ObjectAVLTreeMap;", ordinal = 1), require = 0)
	private void velo$drawFrozenTextInOrder(com.mojang.renderpearl.api.commands.RenderPass pass, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.drawFrozenInto(submitNodeStorage, pass);
	}

	// the same if the one above found no place: nothing is left to draw otherwise
	@Inject(method = "executeTranslucent", at = @At("TAIL"), require = 0)
	private void velo$drawFrozenText(com.mojang.renderpearl.api.commands.RenderPass pass, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.drawFrozenInto(submitNodeStorage, pass);
	}

	@Inject(method = "close", at = @At("HEAD"), require = 0)
	private void velo$endBlockDisplays(CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.endFrame(submitNodeStorage);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayDrawMixin {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
//?}
