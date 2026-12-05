package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.FlatSprite;
import net.veloclient.velo.client.modules.performance.NoTextureModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.Executor;

/**
 * No Texture: when an atlas is stitched (every resource reload, on a loader thread) the sprites of a flattened atlas are
 * filled with their average colour first, so the mipmaps, the upload and Sodium all see flat sprites. A flat atlas also
 * gets no mipmaps (they would look the same): smaller upload, plain sampling. Nothing of this runs per frame.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.texture.SpriteLoader.class)
public abstract class FlatAtlasMixin {

	@Shadow
	@Final
	private net.minecraft.util.Identifier id;

	@Inject(method = "stitch", at = @At("HEAD"))
	private void velo$flatten(List<net.minecraft.client.texture.SpriteContents> sprites, int mipLevel, Executor executor,
			CallbackInfoReturnable<?> cir) {
		String path = id.getPath();
		if (path.endsWith("/blocks.png")) {
			NoTextureModule.builtWith();
		}
		if (NoTextureModule.flattensAtlas(path)) {
			int flat = 0;
			for (var sprite : sprites) {
				if (((FlatSprite) (Object) sprite).velo$flatten()) {
					flat++;
				}
			}
			net.veloclient.velo.VeloClient.LOGGER.info("No Texture: {} of {} sprites flattened in {}", flat, sprites.size(), path);
		}
	}

	@ModifyVariable(method = "stitch", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int velo$noMipmaps(int mipLevel) {
		return NoTextureModule.noMipmaps() && NoTextureModule.flattensAtlas(id.getPath()) ? 0 : mipLevel;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.texture.SpriteLoader.class)
public abstract class FlatAtlasMixin {

	@Shadow
	@Final
	private net.minecraft.resources.Identifier location;

	@Inject(method = "stitch", at = @At("HEAD"))
	private void velo$flatten(List<net.minecraft.client.renderer.texture.SpriteContents> sprites, int mipLevel, Executor executor,
			CallbackInfoReturnable<?> cir) {
		String path = location.getPath();
		if (path.endsWith("/blocks.png")) {
			NoTextureModule.builtWith();
		}
		if (NoTextureModule.flattensAtlas(path)) {
			int flat = 0;
			for (var sprite : sprites) {
				if (((FlatSprite) (Object) sprite).velo$flatten()) {
					flat++;
				}
			}
			net.veloclient.velo.VeloClient.LOGGER.info("No Texture: {} of {} sprites flattened in {}", flat, sprites.size(), path);
		}
	}

	@ModifyVariable(method = "stitch", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int velo$noMipmaps(int mipLevel) {
		return NoTextureModule.noMipmaps() && NoTextureModule.flattensAtlas(location.getPath()) ? 0 : mipLevel;
	}
}
*///?}
