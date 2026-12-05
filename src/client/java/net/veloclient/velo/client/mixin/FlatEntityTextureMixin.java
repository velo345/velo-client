package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.NoTextureModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No Texture with "Blocks, items & mobs": textures loaded on their own (mobs, chests, signs ... - "textures/entity/")
 * are flattened to their average colour as they are read, once per resource reload.
 */
//? if <1.21.2 {
/*// 1.21.1 reads these through a protected nested class: the atlases are flattened there, mob textures stay
@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "net.veloclient.velo.client.mixin.NoTextureContentsBefore1212")
public abstract class FlatEntityTextureMixin {
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.texture.TextureContents.class)
public abstract class FlatEntityTextureMixin {

	@Inject(method = "load", at = @At("RETURN"))
	private static void velo$flatten(net.minecraft.resource.ResourceManager manager, net.minecraft.util.Identifier id,
			CallbackInfoReturnable<net.minecraft.client.texture.TextureContents> cir) {
		if (NoTextureModule.flattensTexture(id.getPath()) && cir.getReturnValue() != null) {
			NoTextureModule.flatten(cir.getReturnValue().image());
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.texture.TextureContents.class)
public abstract class FlatEntityTextureMixin {

	@Inject(method = "load", at = @At("RETURN"))
	private static void velo$flatten(net.minecraft.server.packs.resources.ResourceManager manager, net.minecraft.resources.Identifier id,
			CallbackInfoReturnable<net.minecraft.client.renderer.texture.TextureContents> cir) {
		if (NoTextureModule.flattensTexture(id.getPath()) && cir.getReturnValue() != null) {
			NoTextureModule.flatten(cir.getReturnValue().image());
		}
	}
}
*///?}
