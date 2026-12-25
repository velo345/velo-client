package net.veloclient.legacy.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.veloclient.legacy.lobby.LobbyPrefs;
import net.veloclient.legacy.lobby.LobbyView;
import net.veloclient.legacy.menu.VeloStyle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The remembered place behind the title screen, with a button for its style (Off, Clear, Dusk, Misty). */
@Mixin(TitleScreen.class)
public abstract class TitleScreenLobbyMixin extends Screen {

	private static final int PLACE_ID = 7742;

	@Inject(method = "init", at = @At("TAIL"))
	private void velo$init(CallbackInfo ci) {
		LobbyView.opened();
		this.buttons.add(new ButtonWidget(PLACE_ID, 4, 4, 100, 20, LobbyPrefs.label()));
		VeloStyle.layoutTitle(this.buttons, this.width, this.height, PLACE_ID);
	}

	@Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
	private void velo$click(ButtonWidget button, CallbackInfo ci) {
		if (button.id == PLACE_ID) {
			ci.cancel();
			LobbyPrefs.next();
			button.message = LobbyPrefs.label();
		}
	}

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void velo$render(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
		ci.cancel();
		if (!LobbyView.draw(this.minecraft, this.width, this.height)) {
			this.fillGradient(0, 0, this.width, this.height, 0xFF17171C, 0xFF0B0B0E);
		}
		VeloStyle.heading("VELO", this.width, this.height);
		for (ButtonWidget button : this.buttons) {
			button.render(this.minecraft, mouseX, mouseY);
		}
		this.drawString(this.textRenderer, "Minecraft 1.8.9", 4, this.height - 10, 0x80FFFFFF);
		String copyright = "Copyright Mojang AB. Do not distribute!";
		this.drawString(this.textRenderer, copyright, this.width - this.textRenderer.getWidth(copyright) - 2, this.height - 10, 0x80FFFFFF);
	}

	@Inject(method = "drawBackground", at = @At("HEAD"), cancellable = true)
	private void velo$background(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
		if (LobbyView.draw(this.minecraft, this.width, this.height)) {
			ci.cancel();
		}
	}
}
