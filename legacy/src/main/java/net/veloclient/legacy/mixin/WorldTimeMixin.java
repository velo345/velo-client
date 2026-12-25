package net.veloclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.World;
import net.veloclient.legacy.feature.MoreModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Time, Weather & Fog: the time of day and weather you see - only for the world on your screen, never the server's. */
@Mixin(World.class)
public abstract class WorldTimeMixin {

	@Inject(method = "getTimeOfDay(F)F", at = @At("HEAD"), cancellable = true)
	private void velo$time(float tickDelta, CallbackInfoReturnable<Float> cir) {
		long t = MoreModules.TimeWeather.time();
		if (t >= 0 && (Object) this == Minecraft.getInstance().world) {
			World self = (World) (Object) this;
			cir.setReturnValue(self.dimension.getTimeOfDay(t, 0f));
		}
	}

	@Inject(method = "getRain", at = @At("HEAD"), cancellable = true)
	private void velo$rain(float tickDelta, CallbackInfoReturnable<Float> cir) {
		if (MoreModules.TimeWeather.clear() && (Object) this == Minecraft.getInstance().world) {
			cir.setReturnValue(0f);
		}
	}

	@Inject(method = "getThunder", at = @At("HEAD"), cancellable = true)
	private void velo$thunder(float tickDelta, CallbackInfoReturnable<Float> cir) {
		if (MoreModules.TimeWeather.clear() && (Object) this == Minecraft.getInstance().world) {
			cir.setReturnValue(0f);
		}
	}
}
