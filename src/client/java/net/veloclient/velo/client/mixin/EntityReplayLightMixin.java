package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Velo Turbo entity replay: a client light update makes the kept entity states stale (light, shadows; {@code EntityReplay}). */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.multiplayer.ClientLevel.class)
public abstract class EntityReplayLightMixin {

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "update", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I"))
	private int velo$lightUpdates(net.minecraft.world.level.lighting.LevelLightEngine engine,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original) {
		int n = original.call(engine);
		if (n != 0) {
			net.veloclient.velo.client.modules.performance.EntityReplay.bump();
		}
		return n;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class EntityReplayLightMixin {
}
//?}
