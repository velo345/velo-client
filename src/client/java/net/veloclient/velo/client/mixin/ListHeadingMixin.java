package net.veloclient.velo.client.mixin;

//? if <1.21.5 {
/*import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.TitleKit;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
*///?}
//? if <26.1 {
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
//?} else {
/*import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
*///?}
import org.spongepowered.asm.mixin.Mixin;

/**
 * 1.21.1 and 1.21.4 draw the server and world list headings straight from render(), with no widget {@code VeloSkin}
 * could restyle. Over the title's place they become the same big heading the newer versions have.
 */
//? if <26.1 {
@Mixin({MultiplayerScreen.class, SelectWorldScreen.class})
//?} else {
/*@Mixin({JoinMultiplayerScreen.class, SelectWorldScreen.class})
*///?}
public abstract class ListHeadingMixin {

	//? if <1.21.5 {
	/*@Redirect(method = "render", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/DrawContext;drawCenteredTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;III)V"))
	private void velo$heading(DrawContext context, TextRenderer renderer, Text title, int x, int y, int color) {
		if (!net.veloclient.velo.client.gui.window.MenuScene.available()) {
			context.drawCenteredTextWithShadow(renderer, title, x, y, color);
			return;
		}
		String words = (Object) this instanceof MultiplayerScreen ? "Multiplayer" : "Singleplayer";
		TitleKit.heading(context, words, TitleKit.margin(), y + 4, 0xFFFFFFFF);
	}
	*///?}
}
