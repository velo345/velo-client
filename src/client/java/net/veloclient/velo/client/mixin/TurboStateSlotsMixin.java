package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.Unique;
*///?}

/** Velo Turbo (26.1+): where a display entity keeps its two render states ({@code RecycledStates}). */
//? if >=26.1 {
/*@Mixin(net.minecraft.world.entity.Display.class)
public abstract class TurboStateSlotsMixin implements net.veloclient.velo.client.util.RecycledStates.Slots {

	@Unique
	private Object velo$state0;
	@Unique
	private Object velo$state1;
	@Unique
	private int velo$stamp0;
	@Unique
	private int velo$stamp1;

	@Override
	public Object velo$state(int slot) {
		return slot == 0 ? velo$state0 : velo$state1;
	}

	@Override
	public int velo$stamp(int slot) {
		return slot == 0 ? velo$stamp0 : velo$stamp1;
	}

	@Override
	public void velo$keep(int slot, Object state, int stamp) {
		if (slot == 0) {
			velo$state0 = state;
			velo$stamp0 = stamp;
		} else {
			velo$state1 = state;
			velo$stamp1 = stamp;
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStateSlotsMixin {
}
//?}
