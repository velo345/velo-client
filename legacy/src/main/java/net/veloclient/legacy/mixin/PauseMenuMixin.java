package net.veloclient.legacy.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.veloclient.legacy.menu.DrawerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Velo Menu" in the pause menu (the free row between Achievements/Stats and Options), like the modern versions. */
@Mixin(GameMenuScreen.class)
public abstract class PauseMenuMixin extends Screen {

	private static final int VELO_ID = 7741;

	@Inject(method = "init", at = @At("TAIL"))
	private void velo$button(CallbackInfo ci) {
		this.buttons.add(new ButtonWidget(VELO_ID, this.width / 2 - 100, this.height / 4 + 72 - 16, "Velo Menu"));
	}

	@Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
	private void velo$click(ButtonWidget button, CallbackInfo ci) {
		if (button.id == VELO_ID) {
			ci.cancel();
			this.minecraft.openScreen(new DrawerScreen());
		}
	}
}
