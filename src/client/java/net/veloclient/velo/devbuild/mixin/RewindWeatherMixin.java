package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

// Backgrounds without a world, from 26.3 on: clouds and weather are drawn together with the other see-through things there,
// so taking away their passes (RewindBackgroundMixin) isn't enough.
//? if >=26.3 {
/*@Mixin({net.minecraft.client.renderer.CloudRenderer.class, net.minecraft.client.renderer.WeatherEffectRenderer.class})
public abstract class RewindWeatherMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = {"render*", "renderOit"},
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
	private void velo$rewindNoWeather(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.devbuild.rewind.RewindApply.backgroundColor() >= 0) {
			ci.cancel();
		}
	}
}
*///?} else {
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class RewindWeatherMixin {
}
//?}
