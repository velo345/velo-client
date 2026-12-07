package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
//?} else if >=26.1 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
*///?}

/**
 * The GUI renderer sorts every layer's elements each frame with a comparator that boxes and re-hashes on every
 * comparison; this swaps in the allocation-free equivalent ({@link net.veloclient.velo.client.util.GuiElementOrder}):
 * the same order, so the same picture. 1.21.11 and 26.1+.
 */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.gui.render.GuiRenderer.class)
public abstract class GuiSortCompareMixin {

	@ModifyArg(method = "prepare", index = 0, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/render/state/GuiRenderState;sortSimpleElements(Ljava/util/Comparator;)V"))
	private java.util.Comparator<net.minecraft.client.gui.render.state.SimpleGuiElementRenderState> velo$noBoxing(
			java.util.Comparator<net.minecraft.client.gui.render.state.SimpleGuiElementRenderState> vanilla) {
		if (!net.veloclient.velo.client.util.GuiElementOrder.ON || net.veloclient.velo.client.util.GuiElementOrder.AB
				&& net.veloclient.velo.client.util.PerfAB.offPhase || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.fastDrawPath) {
			return vanilla;
		}
		return net.veloclient.velo.client.util.GuiElementOrder.COMPARATOR;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.gui.render.GuiRenderer.class)
public abstract class GuiSortCompareMixin {

	@ModifyArg(method = "prepare", index = 0, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;sortElements(Ljava/util/Comparator;)V"))
	private java.util.Comparator<net.minecraft.client.renderer.state.gui.GuiElementRenderState> velo$noBoxing(
			java.util.Comparator<net.minecraft.client.renderer.state.gui.GuiElementRenderState> vanilla) {
		if (!net.veloclient.velo.client.util.GuiElementOrder.ON || net.veloclient.velo.client.util.GuiElementOrder.AB
				&& net.veloclient.velo.client.util.PerfAB.offPhase || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.fastDrawPath) {
			return vanilla;
		}
		return net.veloclient.velo.client.util.GuiElementOrder.COMPARATOR;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class GuiSortCompareMixin {
	// 1.21.11 and 26.1+ only (older versions have no GUI render state to sort).
}
*///?}
