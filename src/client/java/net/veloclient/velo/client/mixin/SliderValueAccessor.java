package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where a vanilla slider stands (0..1), for drawing it in Velo's look. */
//? if <26.1 {
@Mixin(net.minecraft.client.gui.widget.SliderWidget.class)
//?} else {
/*@Mixin(net.minecraft.client.gui.components.AbstractSliderButton.class)
*///?}
public interface SliderValueAccessor {

	@Accessor("value")
	double velo$value();
}
