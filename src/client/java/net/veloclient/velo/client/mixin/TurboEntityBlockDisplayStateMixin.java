package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.Unique;
*///?}

/** Velo GPU block displays: the block state a block display's render state was extracted from. 26.1+. */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.state.BlockDisplayEntityRenderState.class)
public abstract class TurboEntityBlockDisplayStateMixin implements net.veloclient.velo.client.modules.performance.GpuBlockDisplays.Keyed {

	@Unique
	private Object velo$block;

	@Override
	public Object velo$block() {
		return velo$block;
	}

	@Override
	public void velo$setBlock(Object state) {
		velo$block = state;
	}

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
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayStateMixin {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
//?}
