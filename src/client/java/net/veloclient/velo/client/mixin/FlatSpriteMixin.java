package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.FlatSprite;
import net.veloclient.velo.client.modules.performance.NoTextureModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No Texture: a sprite of a flattened atlas is filled with its average colour (before the atlas makes its mipmaps) and
 * then reports no animation - all its frames look the same, so the per-tick frame uploads would be wasted work.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.texture.SpriteContents.class)
public abstract class FlatSpriteMixin implements FlatSprite {

	@Shadow
	@Final
	private net.minecraft.client.texture.NativeImage image;

	@Shadow
	@Final
	private net.minecraft.util.Identifier id;

	@Unique
	private boolean velo$flat;

	@Override
	public void velo$flatten() {
		if (!NoTextureModule.flattensSprite(id.getPath())) {
			return;
		}
		NoTextureModule.flatten(image);
		velo$flat = true;
	}

	// isAnimated (1.21.5+; Sodium's animation marks read it) - not there on 1.21.1/1.21.4
	@Inject(method = "isAnimated", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$still(CallbackInfoReturnable<Boolean> cir) {
		if (velo$flat) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "createAnimator", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noAnimator(CallbackInfoReturnable<Object> cir) {
		if (velo$flat) {
			cir.setReturnValue(null);
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.texture.SpriteContents.class)
public abstract class FlatSpriteMixin implements FlatSprite {

	@Shadow
	@Final
	private com.mojang.blaze3d.platform.NativeImage originalImage;

	@Shadow
	@Final
	private net.minecraft.resources.Identifier name;

	@Unique
	private boolean velo$flat;

	@Override
	public void velo$flatten() {
		if (!NoTextureModule.flattensSprite(name.getPath())) {
			return;
		}
		NoTextureModule.flatten(originalImage);
		velo$flat = true;
	}

	@Inject(method = "isAnimated", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$still(CallbackInfoReturnable<Boolean> cir) {
		if (velo$flat) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "createAnimationState", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$noAnimator(CallbackInfoReturnable<Object> cir) {
		if (velo$flat) {
			cir.setReturnValue(null);
		}
	}
}
*///?}
