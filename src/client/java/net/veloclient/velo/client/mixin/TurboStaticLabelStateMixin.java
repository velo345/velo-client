package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.Unique;
*///?}

/** Velo static displays: the record of the text display a render state was extracted from. 26.2+. */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState.class)
public abstract class TurboStaticLabelStateMixin implements net.veloclient.velo.client.modules.performance.StaticDisplays.Slot {

	@Unique
	private Object velo$frozen;

	@Override
	public Object velo$frozen() {
		return velo$frozen;
	}

	@Override
	public void velo$setFrozen(Object frozen) {
		velo$frozen = frozen;
	}
}
*///?} else if >=1.21.11 && <26.1 {
// 1.21.11: on every display's state (text and block displays freeze there)
@Mixin(net.minecraft.client.render.entity.state.DisplayEntityRenderState.class)
public abstract class TurboStaticLabelStateMixin implements net.veloclient.velo.client.modules.performance.StaticDisplays.Slot {

	@org.spongepowered.asm.mixin.Unique
	private Object velo$frozen;

	@Override
	public Object velo$frozen() {
		return velo$frozen;
	}

	@Override
	public void velo$setFrozen(Object frozen) {
		velo$frozen = frozen;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStaticLabelStateMixin {
	// 1.21.11 and 26.2+ only.
}
*///?}
