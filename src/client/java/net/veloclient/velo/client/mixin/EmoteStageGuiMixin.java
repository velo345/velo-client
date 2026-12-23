package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.5 {
import net.veloclient.velo.client.gui.widget.EmoteStage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/**
 * The game draws all GUI entities of a kind into one shared picture, so only one could show per screen. Every
 * {@link EmoteStage} preview brings its own renderer; this hands its element to that one.
 */
//? if >=1.21.5 && <26.1 {
@Mixin(net.minecraft.client.gui.render.GuiRenderer.class)
public abstract class EmoteStageGuiMixin {

	@Shadow
	@Final
	private net.minecraft.client.gui.render.state.GuiRenderState state;

	@Inject(method = "prepareSpecialElement", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$stage(net.minecraft.client.gui.render.state.special.SpecialGuiElementRenderState element, int scale, CallbackInfo ci) {
		if (element instanceof net.minecraft.client.gui.render.state.special.EntityGuiElementRenderState entity
				&& EmoteStage.rendererFor(entity.renderState()) instanceof net.minecraft.client.gui.render.EntityGuiElementRenderer own) {
			own.render(entity, this.state, scale);
			ci.cancel();
		}
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.gui.render.GuiRenderer.class)
public abstract class EmoteStageGuiMixin {

	@Shadow
	@Final
	private net.minecraft.client.renderer.state.gui.GuiRenderState renderState;

	@Shadow
	@Final
	private net.minecraft.client.renderer.feature.FeatureRenderDispatcher featureRenderDispatcher;

	@Inject(method = "preparePictureInPictureState", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$stage(net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState element, int scale, CallbackInfo ci) {
		if (element instanceof net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState entity
				&& EmoteStage.rendererFor(entity.renderState()) instanceof net.minecraft.client.gui.render.pip.GuiEntityRenderer own) {
			own.prepare(entity, this.renderState, this.featureRenderDispatcher, scale);
			ci.cancel();
		}
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class EmoteStageGuiMixin {
	// no GUI entity states before 1.21.5
}
*///?}
