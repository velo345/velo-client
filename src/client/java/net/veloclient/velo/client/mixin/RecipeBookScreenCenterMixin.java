package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.qol.CenteredInventoryModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

/** 26.4 only: Centered Inventory keeps the container centred while the recipe book is open (the screen sets leftPos itself now). */
//? if <26.4 {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class RecipeBookScreenCenterMixin {
}
//?} else {
/*@Mixin(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class)
public abstract class RecipeBookScreenCenterMixin {

	@Shadow
	protected int leftPos;

	@Shadow
	protected int imageWidth;

	// AbstractRecipeBookScreen.updateScreenPositions sets leftPos (beside the book) and then calls this one.
	@Inject(method = "updateScreenPositions", at = @At("HEAD"), require = 0)
	private void velo$center(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (CenteredInventoryModule.on() && (Object) this instanceof net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen<?>) {
			leftPos = (((net.minecraft.client.gui.screens.Screen) (Object) this).width - imageWidth) / 2;
		}
	}
}
*///?}
