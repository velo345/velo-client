package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.gen.Accessor;
*///?}

/** The level's own submit storage (Velo static displays add their instances to that frame). 26.2. */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public interface TurboLevelStorageAccessor {
	@Accessor("submitNodeStorage")
	net.minecraft.client.renderer.SubmitNodeStorage velo$submitNodeStorage();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public interface TurboLevelStorageAccessor {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
