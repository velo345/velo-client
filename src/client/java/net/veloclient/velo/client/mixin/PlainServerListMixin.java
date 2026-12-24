package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.gui.servers.SceneColumn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A vanilla list that lies on Velo's card (Essential's Friends / Discover tabs) draws no background of its own. */
//? if <26.1 {
@Mixin(net.minecraft.client.gui.widget.EntryListWidget.class)
public abstract class PlainServerListMixin {
	@Inject(method = {"drawMenuListBackground", "drawHeaderAndFooterSeparators"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$plain(net.minecraft.client.gui.DrawContext context, CallbackInfo ci) {
		if (SceneColumn.PLAIN.contains(this)) {
			ci.cancel();
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.gui.components.AbstractSelectionList.class)
public abstract class PlainServerListMixin {
	@Inject(method = {"extractListBackground", "extractListSeparators"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$plain(net.minecraft.client.gui.GuiGraphicsExtractor context, CallbackInfo ci) {
		if (SceneColumn.PLAIN.contains(this)) {
			ci.cancel();
		}
	}
}
*///?}
