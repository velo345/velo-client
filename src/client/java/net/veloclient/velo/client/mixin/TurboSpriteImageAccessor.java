package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** The picture of a sprite: GpuHeldMeshes (1.21.10, 1.21.11) sorts an item's faces only when it has see-through pixels. */
//? if >=1.21.9 && <26.1 {
@Mixin(net.minecraft.client.texture.SpriteContents.class)
public interface TurboSpriteImageAccessor {
	@org.spongepowered.asm.mixin.gen.Accessor("image")
	net.minecraft.client.texture.NativeImage velo$image();
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public interface TurboSpriteImageAccessor {
}
*///?}
