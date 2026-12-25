package net.veloclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.OptionSliderWidget;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.menu.VeloStyle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla buttons and option sliders in the Velo glass look. */
@Mixin(ButtonWidget.class)
public abstract class ButtonStyleMixin {

	@Shadow protected int width;
	@Shadow protected int height;
	@Shadow public int x;
	@Shadow public int y;
	@Shadow public boolean visible;
	@Shadow protected boolean hovered;

	@Shadow
	protected abstract void renderBackground(Minecraft mc, int mouseX, int mouseY);

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void velo$render(Minecraft mc, int mouseX, int mouseY, CallbackInfo ci) {
		ButtonWidget self = (ButtonWidget) (Object) this;
		if (!VeloStyle.styles(self)) {
			return;
		}
		ci.cancel();
		if (!this.visible) {
			return;
		}
		this.hovered = mouseX >= this.x && mouseY >= this.y && mouseX < this.x + this.width && mouseY < this.y + this.height;
		float fill = -1f;
		if (self instanceof OptionSliderWidget) {
			// vanilla moves the value while dragging here and draws its knob; keep the first, hide the second
			GlStateManager.colorMask(false, false, false, false);
			try {
				this.renderBackground(mc, mouseX, mouseY);
			} finally {
				GlStateManager.colorMask(true, true, true, true);
			}
			fill = ((OptionSliderAccessor) self).velo$value();
		}
		VeloStyle.button(self, this.x, this.y, this.width, this.height, this.hovered, fill);
		if (fill < 0f) {
			this.renderBackground(mc, mouseX, mouseY);
		}
	}
}
