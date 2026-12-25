package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Rewind Studio: a held world stands where the playhead is, between two ticks, exactly as it looks while it plays. */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.render.RenderTickCounter.Dynamic.class)
public abstract class StudioTickMixin {

	@org.spongepowered.asm.mixin.Shadow
	private boolean tickFrozen;

	@org.spongepowered.asm.mixin.injection.Inject(method = "getTickProgress", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$studioTick(boolean ignoreFreeze, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
		if (!ignoreFreeze && tickFrozen) {
			float held = net.veloclient.velo.devbuild.rewind.Studio.heldPartial();
			if (held >= 0) {
				cir.setReturnValue(held);
			}
		}
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioTickMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.DeltaTracker.Timer.class)
public abstract class StudioTickMixin {

	@org.spongepowered.asm.mixin.Shadow
	private boolean frozen;

	@org.spongepowered.asm.mixin.injection.Inject(method = "getGameTimeDeltaPartialTick", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
	private void velo$studioTick(boolean ignoreFreeze, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
		if (!ignoreFreeze && frozen) {
			float held = net.veloclient.velo.devbuild.rewind.Studio.heldPartial();
			if (held >= 0) {
				cir.setReturnValue(held);
			}
		}
	}
}
*///?}
