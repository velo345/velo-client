package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
//?} else {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
*///?}
import net.veloclient.velo.client.gui.title.TitleScreenTheme;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces vanilla's rotating-cubemap panorama with {@link
 * TitleScreenTheme#drawPanorama}.
 *
 * <p>{@code TitleScreen.render()} calls {@code renderPanoramaBackground(...)}
 * directly (confirmed by reading the real decompiled bytecode) - a
 * completely different method from {@code renderBackground(...)}, which a
 * previous version of this mixin cancelled instead and which turns out to
 * never actually be invoked for the title screen at all, so that cancel was
 * a no-op the whole time (this is why the panorama previously never visibly
 * moved - vanilla's own cubemap kept drawing underneath, unaffected).
 * {@code renderPanoramaBackground} is declared on {@code Screen}, not
 * overridden by {@code TitleScreen} itself, so this targets {@code Screen}
 * directly (same reasoning as {@link ScreenAccessMixin}'s doc: a method not
 * declared on the exact mixin target class doesn't reliably attach) and
 * gates the replacement to only actually apply when the screen genuinely is
 * a {@code TitleScreen} at runtime - every other panorama-capable vanilla
 * screen keeps its own.
 */
//? if <26.1 {
@Mixin(Screen.class)
public abstract class TitlePanoramaMixin {

	@Inject(method = "renderPanoramaBackground", at = @At("HEAD"), cancellable = true)
	private void velo$panorama(DrawContext context, float delta, CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		// every screen under the title screen (server and world dialogs, create world, options...): the same place behind it.
		// The server and world lists draw it themselves (SceneColumn), and so do Velo's own pages.
		if (net.veloclient.velo.client.gui.window.MenuScene.available()
				&& !(((Object) this) instanceof TitleScreen || ((Object) this) instanceof ConnectScreen
						|| ((Object) this) instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen
						|| ((Object) this) instanceof net.minecraft.client.gui.screen.world.SelectWorldScreen)
				// add server / direct connect draw the place with their own card
				&& !net.veloclient.velo.client.gui.servers.DirectPreview.hidesLabels(this)
				&& ((Object) this).getClass().getName().startsWith("net.minecraft.")) {
			Screen dialog = (Screen) (Object) this;
			// the screens under singleplayer (and confirmations) are narrow: you stand beside them
			if (dialog instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen
					|| dialog instanceof net.minecraft.client.gui.screen.world.EditWorldScreen
					|| dialog instanceof net.minecraft.client.gui.screen.ConfirmScreen) {
				net.veloclient.velo.client.gui.window.MenuScene.besideDialog(context, dialog.width, dialog.height, 165);
			} else if (net.veloclient.velo.client.gui.servers.VeloSkin.titleOptions(dialog)) {
				// options: two columns of buttons (310 wide), you stand to the right of them
				net.veloclient.velo.client.gui.window.MenuScene.besideDialog(context, dialog.width, dialog.height, 175);
			} else {
				net.veloclient.velo.client.gui.window.MenuScene.draw(context, dialog.width, dialog.height, 0.5f);
			}
			ci.cancel();
			return;
		}
		// the connecting screen keeps the place too: your figure leaves it there
		if (!(((Object) this) instanceof TitleScreen || ((Object) this) instanceof ConnectScreen)) {
			return;
		}
		Screen self = (Screen) (Object) this;
		if (TitleScreenTheme.tryDrawPanorama(context, self.width, self.height)) {
			ci.cancel();
		}
	}
}
//?} else {
/*@Mixin(Screen.class)
public abstract class TitlePanoramaMixin {

	@Inject(method = "extractPanorama", at = @At("HEAD"), cancellable = true)
	private void velo$panorama(GuiGraphicsExtractor context, float delta, CallbackInfo ci) {
		if (!net.veloclient.velo.client.gui.VeloScreens.title()) {
			return; // the player picked vanilla's screen (Settings > Screens)
		}
		// every screen under the title screen (server and world dialogs, create world, options...): the same place behind it.
		// The server and world lists draw it themselves (SceneColumn), and so do Velo's own pages.
		if (net.veloclient.velo.client.gui.window.MenuScene.available()
				&& !(((Object) this) instanceof TitleScreen || ((Object) this) instanceof ConnectScreen
						|| ((Object) this) instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
						|| ((Object) this) instanceof net.minecraft.client.gui.screens.worldselection.SelectWorldScreen)
				// add server / direct connect draw the place with their own card
				&& !net.veloclient.velo.client.gui.servers.DirectPreview.hidesLabels(this)
				&& ((Object) this).getClass().getName().startsWith("net.minecraft.")) {
			Screen dialog = (Screen) (Object) this;
			// the screens under singleplayer (and confirmations) are narrow: you stand beside them
			if (dialog instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen
					|| dialog instanceof net.minecraft.client.gui.screens.worldselection.EditWorldScreen
					|| dialog instanceof net.minecraft.client.gui.screens.ConfirmScreen) {
				net.veloclient.velo.client.gui.window.MenuScene.besideDialog(context, dialog.width, dialog.height, 165);
			} else if (net.veloclient.velo.client.gui.servers.VeloSkin.titleOptions(dialog)) {
				// options: two columns of buttons (310 wide), you stand to the right of them
				net.veloclient.velo.client.gui.window.MenuScene.besideDialog(context, dialog.width, dialog.height, 175);
			} else {
				net.veloclient.velo.client.gui.window.MenuScene.draw(context, dialog.width, dialog.height, 0.5f);
			}
			ci.cancel();
			return;
		}
		// the connecting screen keeps the place too: your figure leaves it there
		if (!(((Object) this) instanceof TitleScreen || ((Object) this) instanceof ConnectScreen)) {
			return;
		}
		Screen self = (Screen) (Object) this;
		if (TitleScreenTheme.tryDrawPanorama(context, self.width, self.height)) {
			ci.cancel();
		}
	}
}
*///?}
