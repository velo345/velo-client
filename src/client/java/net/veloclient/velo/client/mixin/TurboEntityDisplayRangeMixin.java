package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/**
 * Velo Turbo: a display's view range is asked every frame by the distance check (a synched-data read per display, 4% of
 * a frame at a spawn full of displays). It changes only when the server sends new data: read it once per tick.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.world.entity.Display.class)
public abstract class TurboEntityDisplayRangeMixin extends net.minecraft.world.entity.Entity {

	@Unique
	private float velo$range;
	@Unique
	private int velo$rangeTick = -1;

	protected TurboEntityDisplayRangeMixin(net.minecraft.world.entity.EntityType<?> type, net.minecraft.world.level.Level level) {
		super(type, level);
	}

	@Shadow
	private float getViewRange() {
		throw new AssertionError();
	}

	@Inject(method = "shouldRenderAtSqrDistance", at = @At("HEAD"), cancellable = true)
	private void velo$cachedRange(double distanceSqr, CallbackInfoReturnable<Boolean> cir) {
		if (velo$rangeTick != this.tickCount) {
			velo$range = getViewRange();
			velo$rangeTick = this.tickCount;
		}
		double r = velo$range * 64.0 * getViewScale();
		cir.setReturnValue(distanceSqr < r * r);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityDisplayRangeMixin {
}
//?}
