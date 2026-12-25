package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.FlatSprite;
import net.veloclient.velo.client.modules.performance.NoTextureModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * No Texture: a sprite of a flattened atlas is filled with its average colour (before the atlas makes its mipmaps).
 * Animated sprites keep their animation (every frame is the same colour now): 26.2 uploads a whole animated strip as
 * the first frame when the animation is taken away, and the reload fails.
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

	@Shadow
	net.minecraft.client.texture.NativeImage[] mipmapLevelsImages;

	@Override
	public boolean velo$flatten() {
		if (!NoTextureModule.flattensSprite(id.getPath())) {
			return false;
		}
		boolean flat = NoTextureModule.flatten(image);
		// mip images made before this reload's stitch (none normally: they are made right after)
		if (mipmapLevelsImages != null) {
			for (var level : mipmapLevelsImages) {
				if (level != null && level != image) {
					NoTextureModule.flatten(level);
				}
			}
		}
		return flat;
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

	@Shadow
	private com.mojang.blaze3d.platform.NativeImage[] byMipLevel;

	@Override
	public boolean velo$flatten() {
		if (!NoTextureModule.flattensSprite(name.getPath())) {
			return false;
		}
		boolean flat = NoTextureModule.flatten(originalImage);
		// mip images made before this reload's stitch (none normally: they are made right after)
		if (byMipLevel != null) {
			for (var level : byMipLevel) {
				if (level != null && level != originalImage) {
					NoTextureModule.flatten(level);
				}
			}
		}
		return flat;
	}
}
*///?}
