package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.6 {
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
//?}

/**
 * The player standing in the title screen's place takes the light of the spot: an entity in a menu is always fully lit,
 * so the finished picture of it (you, cosmetics, pet) is laid onto the screen in that light's colour.
 */
//? if <1.21.6 {
/*// no picture-in-picture GUI elements before 1.21.6.
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class PipTintMixin {
}
*///?} elif <26.1 {
@Mixin(net.minecraft.client.gui.render.SpecialGuiElementRenderer.class)
public abstract class PipTintMixin {

	@ModifyConstant(method = "renderElement", constant = @Constant(intValue = -1), require = 0)
	private int velo$light(int white, net.minecraft.client.gui.render.state.special.SpecialGuiElementRenderState element,
			net.minecraft.client.gui.render.state.GuiRenderState state) {
		return element instanceof net.minecraft.client.gui.render.state.special.EntityGuiElementRenderState entity
				? EntityPreviewWidget.tintOf(entity.renderState()) : white;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.gui.render.pip.PictureInPictureRenderer.class)
public abstract class PipTintMixin {

	@ModifyConstant(method = "blitTexture", constant = @Constant(intValue = -1), require = 0)
	private int velo$light(int white, net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState element,
			net.minecraft.client.renderer.state.gui.GuiRenderState state) {
		return element instanceof net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState entity
				? EntityPreviewWidget.tintOf(entity.renderState()) : white;
	}
}
*///?}
