package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Unique;
*///?}

/** Velo static displays: a display's freeze record - see {@link net.veloclient.velo.client.modules.performance.StaticDisplays}. 26.2. */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.world.entity.Display.class)
public abstract class TurboStaticDisplayMixin implements net.veloclient.velo.client.modules.performance.StaticDisplays.Holder {

	@Shadow
	private int interpolationDuration;
	@Shadow
	private long interpolationStartClientTick;

	@Shadow
	private float getViewRange() {
		throw new AssertionError();
	}

	@Unique
	private Object velo$frozen;

	@Inject(method = "onSyncedDataUpdated", at = @At("HEAD"), require = 0)
	private void velo$changed(net.minecraft.network.syncher.EntityDataAccessor<?> accessor, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.changed(velo$frozen, this, accessor.id(),
				velo$frozen == null ? null : ((net.minecraft.world.entity.Entity) (Object) this).getEntityData().get(accessor));
	}

	@Override
	public float velo$viewRange() {
		return getViewRange();
	}

	@Override
	public Object velo$frozen() {
		return velo$frozen;
	}

	@Override
	public void velo$setFrozen(Object frozen) {
		velo$frozen = frozen;
	}

	@Override
	public boolean velo$settled() {
		return interpolationDuration <= 0
				|| ((net.minecraft.world.entity.Entity) (Object) this).tickCount - interpolationStartClientTick >= interpolationDuration;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStaticDisplayMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
