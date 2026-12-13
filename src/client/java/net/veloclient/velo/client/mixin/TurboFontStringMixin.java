package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.FontStringMemo;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.FontStringMemo;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo: a plain string drawn again with the same content gets the very same character sequence object back, so
 * the prepared-text memo ({@code FontPrepareMemo}) recognises it (see
 * {@link net.veloclient.velo.client.modules.performance.FontStringMemo}). 1.21.11 and 26.1+ (VeloMixinPlugin).
 */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.gui.DrawContext.class)
public abstract class TurboFontStringMixin {

	@WrapOperation(method = "drawText(Lnet/minecraft/client/font/TextRenderer;Ljava/lang/String;IIIZ)V", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/util/Language;reorder(Lnet/minecraft/text/StringVisitable;)Lnet/minecraft/text/OrderedText;"))
	private net.minecraft.text.OrderedText velo$sameSequence(net.minecraft.util.Language language,
			net.minecraft.text.StringVisitable text, Operation<net.minecraft.text.OrderedText> original) {
		if (!FontStringMemo.active()) {
			return original.call(language, text);
		}
		String key = text.getString();
		if (FontStringMemo.sequence(language, key) instanceof net.minecraft.text.OrderedText kept) {
			return kept;
		}
		net.minecraft.text.OrderedText made = original.call(language, text);
		FontStringMemo.storeSequence(language, key, made);
		return made;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.gui.GuiGraphicsExtractor.class)
public abstract class TurboFontStringMixin {

	@WrapOperation(method = "text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/locale/Language;getVisualOrder(Lnet/minecraft/network/chat/FormattedText;)Lnet/minecraft/util/FormattedCharSequence;"))
	private net.minecraft.util.FormattedCharSequence velo$sameSequence(net.minecraft.locale.Language language,
			net.minecraft.network.chat.FormattedText text, Operation<net.minecraft.util.FormattedCharSequence> original) {
		if (!FontStringMemo.active()) {
			return original.call(language, text);
		}
		//? if >=26.4 {
		/^String key = text.getString(Integer.MAX_VALUE);
		^///?} else {
		String key = text.getString();
		//?}
		if (FontStringMemo.sequence(language, key) instanceof net.minecraft.util.FormattedCharSequence kept) {
			return kept;
		}
		net.minecraft.util.FormattedCharSequence made = original.call(language, text);
		FontStringMemo.storeSequence(language, key, made);
		return made;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboFontStringMixin {
	// 1.21.11 and 26.1+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}
