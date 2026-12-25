package net.veloclient.legacy.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.veloclient.legacy.menu.DrawerScreen;
import net.veloclient.legacy.menu.VeloStyle;
import net.minecraft.client.render.platform.GlStateManager;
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
		this.buttons.add(new ButtonWidget(VELO_ID, 0, 0, "Velo Menu"));
		VeloStyle.layoutPause(this.buttons, this.width, this.height, VELO_ID);
	}

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void velo$render(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
		ci.cancel();
		this.fillGradient(0, 0, this.width, this.height, 0x60101014, 0x90101014);
		GlStateManager.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);   // over the HUD's item icons
		VeloStyle.panel(this.buttons, this.width, this.height);
		VeloStyle.heading("Paused", this.width, this.height);
		for (ButtonWidget button : this.buttons) {
			button.render(this.minecraft, mouseX, mouseY);
		}
	}

	@Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
	private void velo$click(ButtonWidget button, CallbackInfo ci) {
		if (button.id == VELO_ID) {
			ci.cancel();
			this.minecraft.openScreen(new DrawerScreen());
		}
	}
}
