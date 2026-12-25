package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo: a name tag's width, measured again every frame to centre it (letter by letter through the font), is kept
 * for the same name object - see {@link net.veloclient.velo.client.modules.performance.NameTagWidths}. 26.x.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.SubmitNodeCollection.class)
public abstract class TurboNameTagWidthMixin {

	@WrapOperation(method = "submitNameTag", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/network/chat/FormattedText;)I"))
	private int velo$knownWidth(net.minecraft.client.gui.Font font, net.minecraft.network.chat.FormattedText name, Operation<Integer> original) {
		int known = net.veloclient.velo.client.modules.performance.NameTagWidths.get(font, name);
		if (known >= 0) {
			return known;
		}
		int width = original.call(font, name);
		net.veloclient.velo.client.modules.performance.NameTagWidths.put(font, name, width);
		return width;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboNameTagWidthMixin {
	// 26.x only.
}
//?}
