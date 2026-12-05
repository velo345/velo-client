package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Direct Connect and Add / Edit Server with Velo's live preview card: vanilla's own title and field labels are drawn inside the card
 * by {@link net.veloclient.velo.client.gui.servers.DirectPreview}, so vanilla draws them empty.
 */
//? if <26.1 {
@Mixin({net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen.class, net.minecraft.client.gui.screen.multiplayer.AddServerScreen.class})
public abstract class DirectConnectLabelMixin {

	@ModifyArg(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", require = 0, index = 1, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/DrawContext;drawCenteredTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;III)V"))
	private net.minecraft.text.Text velo$cardTitle(net.minecraft.text.Text text) {
		return net.veloclient.velo.client.gui.servers.DirectPreview.hidesLabels(this) ? net.minecraft.text.Text.empty() : text;
	}

	//? if <1.21.6 {
	/*@ModifyArg(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", require = 0, index = 1, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;III)I"))
	*///?} else {
	@ModifyArg(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", require = 0, index = 1, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;III)V"))
	//?}
	private net.minecraft.text.Text velo$cardLabel(net.minecraft.text.Text text) {
		return net.veloclient.velo.client.gui.servers.DirectPreview.hidesLabels(this) ? net.minecraft.text.Text.empty() : text;
	}
}
//?} else {
/*@Mixin({net.minecraft.client.gui.screens.DirectJoinServerScreen.class, net.minecraft.client.gui.screens.ManageServerScreen.class})
public abstract class DirectConnectLabelMixin {

	@ModifyArg(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", require = 0, index = 1, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;centeredText(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
	private net.minecraft.network.chat.Component velo$cardTitle(net.minecraft.network.chat.Component text) {
		return net.veloclient.velo.client.gui.servers.DirectPreview.hidesLabels(this) ? net.minecraft.network.chat.Component.empty() : text;
	}

	@ModifyArg(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", require = 0, index = 1, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
	private net.minecraft.network.chat.Component velo$cardLabel(net.minecraft.network.chat.Component text) {
		return net.veloclient.velo.client.gui.servers.DirectPreview.hidesLabels(this) ? net.minecraft.network.chat.Component.empty() : text;
	}
}
*///?}
