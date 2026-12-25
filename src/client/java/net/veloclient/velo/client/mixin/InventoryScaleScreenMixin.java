package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.veloclient.velo.client.modules.qol.InventoryScale;
import net.veloclient.velo.client.modules.qol.ScaledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Inventory Size: a scaled container screen is laid out for {@code window / scale} and drawn scaled up again. */
@Mixin(Screen.class)
public abstract class InventoryScaleScreenMixin implements ScaledScreen {

	@Unique
	private float velo$scale = 1f;

	@Override
	public float velo$inventoryScale() {
		return velo$scale;
	}

	//? if <1.21.11 {
	/*@WrapMethod(method = "init(Lnet/minecraft/client/MinecraftClient;II)V")
	private void velo$initSize(net.minecraft.client.MinecraftClient client, int width, int height, Operation<Void> original) {
		velo$scale = InventoryScale.forLayout(this, velo$scale, width, height);
		boolean divide = velo$scale != 1f && InventoryScale.isWindowSize(width, height);
		original.call(client, divide ? InventoryScale.virtual(width, velo$scale) : width,
				divide ? InventoryScale.virtual(height, velo$scale) : height);
	}

	@WrapMethod(method = "resize")
	private void velo$resizeSize(net.minecraft.client.MinecraftClient client, int width, int height, Operation<Void> original) {
		velo$scale = InventoryScale.forLayout(this, velo$scale, width, height);
		boolean divide = velo$scale != 1f && InventoryScale.isWindowSize(width, height);
		original.call(client, divide ? InventoryScale.virtual(width, velo$scale) : width,
				divide ? InventoryScale.virtual(height, velo$scale) : height);
	}
	*///?} else {
	@WrapMethod(method = "init(II)V")
	private void velo$initSize(int width, int height, Operation<Void> original) {
		velo$scale = InventoryScale.forLayout(this, velo$scale, width, height);
		boolean divide = velo$scale != 1f && InventoryScale.isWindowSize(width, height);
		original.call(divide ? InventoryScale.virtual(width, velo$scale) : width,
				divide ? InventoryScale.virtual(height, velo$scale) : height);
	}

	@WrapMethod(method = "resize")
	private void velo$resizeSize(int width, int height, Operation<Void> original) {
		velo$scale = InventoryScale.forLayout(this, velo$scale, width, height);
		boolean divide = velo$scale != 1f && InventoryScale.isWindowSize(width, height);
		original.call(divide ? InventoryScale.virtual(width, velo$scale) : width,
				divide ? InventoryScale.virtual(height, velo$scale) : height);
	}
	//?}

	//? if <26.1 {
	@WrapMethod(method = "renderWithTooltip")
	//?} else {
	/*@WrapMethod(method = "extractRenderStateWithTooltipAndSubtitles")
	*///?}
	private void velo$drawScaled(DrawContext context, int mouseX, int mouseY, float delta, Operation<Void> original) {
		float s = velo$scale;
		if (s == 1f) {
			original.call(context, mouseX, mouseY, delta);
			return;
		}
		//? if <1.21.5 {
		/*// Older versions work the mouse out themselves, in window units.
		mouseX = (int) (mouseX / s);
		mouseY = (int) (mouseY / s);
		*///?}
		InventoryScale.begin(context, s);
		try {
			original.call(context, mouseX, mouseY, delta);
		} finally {
			InventoryScale.end(context);
		}
	}
}
