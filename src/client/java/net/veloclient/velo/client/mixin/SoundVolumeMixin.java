package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.veloclient.velo.client.sound.SoundVolumes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sound Volume: scales each sound's volume right where the engine turns it into the channel gain - when it starts
 * (play) and whenever it's re-applied (ticking sounds like music, and refreshes after a volume change). Only the gain is
 * scaled; the distance a sound can be heard from (vanilla derives it from the raw volume) stays untouched. Vanilla
 * clamps the result to full loudness, so above 100 % only lifts quieter sounds up to that ceiling.
 */
//? if <1.21.5 {
/*@Mixin(net.minecraft.client.sound.SoundSystem.class)
public abstract class SoundVolumeMixin {

	@WrapOperation(method = {"play(Lnet/minecraft/client/sound/SoundInstance;)V",
			"getAdjustedVolume(Lnet/minecraft/client/sound/SoundInstance;)F"}, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/sound/SoundSystem;getAdjustedVolume(FLnet/minecraft/sound/SoundCategory;)F"))
	private float velo$soundVolume(net.minecraft.client.sound.SoundSystem self, float volume, net.minecraft.sound.SoundCategory category,
			Operation<Float> original, @Local(argsOnly = true) net.minecraft.client.sound.SoundInstance sound) {
		return original.call(self, SoundVolumes.anyChange() ? SoundVolumes.scale(String.valueOf(sound.getId()), volume) : volume, category);
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.sound.SoundSystem.class)
public abstract class SoundVolumeMixin {

	@WrapOperation(method = {"play(Lnet/minecraft/client/sound/SoundInstance;)Lnet/minecraft/client/sound/SoundSystem$PlayResult;",
			"getAdjustedVolume(Lnet/minecraft/client/sound/SoundInstance;)F"}, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/sound/SoundSystem;getAdjustedVolume(FLnet/minecraft/sound/SoundCategory;)F"))
	private float velo$soundVolume(net.minecraft.client.sound.SoundSystem self, float volume, net.minecraft.sound.SoundCategory category,
			Operation<Float> original, @Local(argsOnly = true) net.minecraft.client.sound.SoundInstance sound) {
		return original.call(self, SoundVolumes.anyChange() ? SoundVolumes.scale(String.valueOf(sound.getId()), volume) : volume, category);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.sounds.SoundEngine.class)
public abstract class SoundVolumeMixin {

	@WrapOperation(method = {"play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			"calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F"}, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"))
	private float velo$soundVolume(net.minecraft.client.sounds.SoundEngine self, float volume, net.minecraft.sounds.SoundSource source,
			Operation<Float> original, @Local(argsOnly = true) net.minecraft.client.resources.sounds.SoundInstance sound) {
		return original.call(self, SoundVolumes.anyChange() ? SoundVolumes.scale(String.valueOf(sound.getIdentifier()), volume) : volume, source);
	}
}
*///?}
