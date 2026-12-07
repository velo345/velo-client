package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.veloclient.velo.client.modules.performance.FontStringMemo;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.veloclient.velo.client.modules.performance.FontStringMemo;
*///?}

/**
 * Velo Turbo: the width of a plain string is measured once per content (see
 * {@link net.veloclient.velo.client.modules.performance.FontStringMemo}) - the F3 overlay measures every line twice
 * per frame. 1.21.11 and 26.1+ (VeloMixinPlugin).
 */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.font.TextRenderer.class)
public abstract class TurboFontWidthMixin {

	@WrapMethod(method = "getWidth(Ljava/lang/String;)I", require = 0)
	private int velo$keptWidth(String text, Operation<Integer> original) {
		int known = FontStringMemo.width(this, text);
		if (known >= 0) {
			return known;
		}
		int width = original.call(text);
		FontStringMemo.storeWidth(this, text, width);
		return width;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.gui.Font.class)
public abstract class TurboFontWidthMixin {

	@WrapMethod(method = "width(Ljava/lang/String;)I", require = 0)
	private int velo$keptWidth(String text, Operation<Integer> original) {
		int known = FontStringMemo.width(this, text);
		if (known >= 0) {
			return known;
		}
		int width = original.call(text);
		FontStringMemo.storeWidth(this, text, width);
		return width;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboFontWidthMixin {
	// 1.21.11 and 26.1+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}
