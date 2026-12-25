package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

// Velo Rewind backgrounds: without the world's sky / clouds / weather the frame shows the clear colour - set to green, blue
// or black for a green screen (terrain goes in RewindChunkMixin / RewindSodiumChunkMixin).
//? if >=1.21.11 && <26.1 {
import org.spongepowered.asm.mixin.Mixin;

// Velo Rewind backgrounds: without the world's sky / clouds / weather the frame shows the clear colour - set to green, blue
// or black for a green screen (terrain goes in RewindChunkMixin / RewindSodiumChunkMixin).
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class RewindBackgroundMixin {

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "render", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true)
	private org.joml.Vector4f velo$rewindClear(org.joml.Vector4f fog) {
		int rgb = net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor();
		if (rgb >= 0) {
			fog.set((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, 1f);
		}
		return fog;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = {"renderSky", "renderClouds", "renderWeather"},
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$rewindNoSky(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor() >= 0) {
			ci.cancel();
		}
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class RewindBackgroundMixin {
}
*///?} else if <26.2 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class RewindBackgroundMixin {

	// 26.1 names the level pass renderLevel (render on 26.2+)
	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "renderLevel", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true)
	private org.joml.Vector4f velo$rewindClear(org.joml.Vector4f fog) {
		int rgb = net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor();
		if (rgb >= 0) {
			fog.set((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, 1f);
		}
		return fog;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = {"addSkyPass", "addCloudsPass", "addWeatherPass"},
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$rewindNoSky(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor() >= 0) {
			ci.cancel();
		}
	}
}
*///?} else if <26.4 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class RewindBackgroundMixin {

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "render", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true)
	private org.joml.Vector4f velo$rewindClear(org.joml.Vector4f fog) {
		int rgb = net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor();
		if (rgb >= 0) {
			fog.set((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, 1f);
		}
		return fog;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = {"addSkyPass", "addCloudsPass", "addWeatherPass", "blitClouds"},
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$rewindNoSky(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor() >= 0) {
			ci.cancel();
		}
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class RewindBackgroundMixin {

	// 26.4 clears with the fog colour of the camera state instead of a render argument
	@org.spongepowered.asm.mixin.injection.Inject(method = "render", at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
	private void velo$rewindClear(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.state.level.CameraRenderState camera) {
		int rgb = net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor();
		if (rgb >= 0 && camera.fogData != null) {
			camera.fogData.color.set((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, 1f);
		}
	}

	// without a sky the game fills the sky target with that colour
	@org.spongepowered.asm.mixin.injection.Inject(method = "shouldRenderSky", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$rewindFlatSky(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
		if (net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor() >= 0) {
			cir.setReturnValue(false);
		}
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = {"addCloudsPass", "blitClouds"},
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$rewindNoSky(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor() >= 0) {
			ci.cancel();
		}
	}
}
*///?}
