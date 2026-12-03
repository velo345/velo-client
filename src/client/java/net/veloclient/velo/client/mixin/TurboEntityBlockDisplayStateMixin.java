package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.Unique;
*///?}

/** Velo GPU block displays: the block state a block display's render state was extracted from. 26.2 only. */
//? if >=26.2 && <26.3 {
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
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityBlockDisplayStateMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}
