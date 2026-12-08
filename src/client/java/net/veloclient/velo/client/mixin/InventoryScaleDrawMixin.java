package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.modules.qol.InventoryScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Inventory Size: what the pose does not cover while a scaled screen draws - the window size tooltips keep inside, and
 * the player doll, enchanting book and loom banner, which are placed in window units (1.21.1: clip areas instead).
 */
@Mixin(DrawContext.class)
public abstract class InventoryScaleDrawMixin implements net.veloclient.velo.client.modules.qol.ScaledScreen.Hooked {

	//? if <26.1 {
	@ModifyReturnValue(method = "getScaledWindowWidth", at = @At("RETURN"))
	//?} else {
	/*@ModifyReturnValue(method = "guiWidth", at = @At("RETURN"))
	*///?}
	private int velo$windowWidth(int original) {
		return InventoryScale.virtual(original, InventoryScale.drawing());
	}

	//? if <26.1 {
	@ModifyReturnValue(method = "getScaledWindowHeight", at = @At("RETURN"))
	//?} else {
	/*@ModifyReturnValue(method = "guiHeight", at = @At("RETURN"))
	*///?}
	private int velo$windowHeight(int original) {
		return InventoryScale.virtual(original, InventoryScale.drawing());
	}

	//? if <1.21.2 {
	/*@WrapMethod(method = "enableScissor")
	private void velo$clip(int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}
	*///?}

	//? if >=1.21.9 && <26.1 {
	@WrapMethod(method = "addEntity")
	private void velo$entity(net.minecraft.client.render.entity.state.EntityRenderState state, float scale, org.joml.Vector3f translation,
			org.joml.Quaternionf rotation, org.joml.Quaternionf camera, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(state, scale * InventoryScale.drawing(), translation, rotation, camera,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}

	@WrapMethod(method = "addBookModel")
	private void velo$book(net.minecraft.client.render.entity.model.BookModel model, net.minecraft.util.Identifier texture, float scale,
			float open, float flip, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(model, texture, scale * InventoryScale.drawing(), open, flip,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}

	@WrapMethod(method = "addBannerResult")
	private void velo$banner(net.minecraft.client.render.block.entity.model.BannerFlagBlockModel model, net.minecraft.util.DyeColor color,
			net.minecraft.component.type.BannerPatternsComponent patterns, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(model, color, patterns,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}
	//?} else if >=26.1 && <26.2 {
	/*@WrapMethod(method = "entity")
	private void velo$entity(net.minecraft.client.renderer.entity.state.EntityRenderState state, float scale, org.joml.Vector3f translation,
			org.joml.Quaternionf rotation, org.joml.Quaternionf camera, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(state, scale * InventoryScale.drawing(), translation, rotation, camera,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}
	*///?} else if >=26.2 {
	/*@WrapMethod(method = "entity")
	private void velo$entity(net.minecraft.client.renderer.entity.state.EntityRenderState state, float scale, org.joml.Vector3fc translation,
			org.joml.Quaternionfc rotation, org.joml.Quaternionfc camera, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(state, scale * InventoryScale.drawing(), translation, rotation, camera,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}
	*///?}

	//? if >=26.1 {
	/*@WrapMethod(method = "book")
	private void velo$book(net.minecraft.client.model.object.book.BookModel model, net.minecraft.resources.Identifier texture, float scale,
			float open, float flip, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(model, texture, scale * InventoryScale.drawing(), open, flip,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}

	@WrapMethod(method = "bannerPattern")
	private void velo$banner(net.minecraft.client.model.object.banner.BannerFlagModel model, net.minecraft.world.item.DyeColor color,
			net.minecraft.world.level.block.entity.BannerPatternLayers patterns, int x1, int y1, int x2, int y2, Operation<Void> original) {
		original.call(model, color, patterns,
				InventoryScale.toWindow(x1), InventoryScale.toWindow(y1), InventoryScale.toWindow(x2), InventoryScale.toWindow(y2));
	}
	*///?}
}
