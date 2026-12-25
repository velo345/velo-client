package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

// Velo Rewind: the clip's volume tracks (all audio, players, mobs, blocks, ...) scale the game's sounds while a replay plays.
//? if >=1.21.11 && <26.1 {
import org.spongepowered.asm.mixin.Mixin;

// Velo Rewind: the clip's volume tracks (all audio, players, mobs, blocks, ...) scale the game's sounds while a replay plays.
@Mixin(net.minecraft.client.sound.SoundSystem.class)
public abstract class RewindSoundMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "getAdjustedVolume(FLnet/minecraft/sound/SoundCategory;)F",
			at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
	private void velo$rewindVolume(float volume, net.minecraft.sound.SoundCategory source,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
		float gain = net.veloclient.velo.devbuild.rewind.RewindSound.categoryGain(source.ordinal());
		if (gain != 1f) {
			cir.setReturnValue(cir.getReturnValueF() * gain);
		}
	}

	// Rewind Studio's export plays the game's sounds on the video's clock
	@org.spongepowered.asm.mixin.injection.Inject(method = "play(Lnet/minecraft/client/sound/SoundInstance;)Lnet/minecraft/client/sound/SoundSystem$PlayResult;",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$studioExportSound(net.minecraft.client.sound.SoundInstance sound,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.sound.SoundSystem.PlayResult> cir) {
		if (net.veloclient.velo.devbuild.rewind.StudioGameSound.play(sound)) {
			cir.setReturnValue(net.minecraft.client.sound.SoundSystem.PlayResult.NOT_STARTED);
		}
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class RewindSoundMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.sounds.SoundEngine.class)
public abstract class RewindSoundMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "calculateVolume(FLnet/minecraft/sounds/SoundSource;)F",
			at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
	private void velo$rewindVolume(float volume, net.minecraft.sounds.SoundSource source,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
		float gain = net.veloclient.velo.devbuild.rewind.RewindSound.categoryGain(source.ordinal());
		if (gain != 1f) {
			cir.setReturnValue(cir.getReturnValueF() * gain);
		}
	}

	// Rewind Studio's export plays the game's sounds on the video's clock
	@org.spongepowered.asm.mixin.injection.Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$studioExportSound(net.minecraft.client.resources.sounds.SoundInstance sound,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.sounds.SoundEngine.PlayResult> cir) {
		if (net.veloclient.velo.devbuild.rewind.StudioGameSound.play(sound)) {
			cir.setReturnValue(net.minecraft.client.sounds.SoundEngine.PlayResult.NOT_STARTED);
		}
	}
}
*///?}
