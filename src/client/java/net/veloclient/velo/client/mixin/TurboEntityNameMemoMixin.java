package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import org.spongepowered.asm.mixin.Unique;
//?} else if >=26.1 {
/*import org.spongepowered.asm.mixin.Unique;
*///?}

/** Velo Turbo: remembers each entity's last name tag component (see TurboEntityNameTagMixin). 26.2+ (VeloMixinPlugin). */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.entity.Entity.class)
public abstract class TurboEntityNameMemoMixin implements net.veloclient.velo.client.util.StableName {

	@Unique
	private Object velo$lastName;

	@Override
	public Object velo$lastName() {
		return velo$lastName;
	}

	@Override
	public void velo$lastName(Object name) {
		velo$lastName = name;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.world.entity.Entity.class)
public abstract class TurboEntityNameMemoMixin implements net.veloclient.velo.client.util.StableName {

	@Unique
	private Object velo$lastName;
	@Unique
	private long velo$nameStamp = Long.MIN_VALUE;
	@Unique
	private Object velo$attrA, velo$attrB, velo$belowValue;
	@Unique
	private long velo$belowStamp = Long.MIN_VALUE;

	@Override
	public Object velo$lastName() {
		return velo$lastName;
	}

	@Override
	public void velo$lastName(Object name) {
		velo$lastName = name;
	}

	@Override
	public Object velo$attr(int slot) {
		return slot == 0 ? velo$attrA : velo$attrB;
	}

	@Override
	public void velo$attr(int slot, Object value) {
		if (slot == 0) {
			velo$attrA = value;
		} else {
			velo$attrB = value;
		}
	}

	@Override
	public long velo$belowStamp() {
		return velo$belowStamp;
	}

	@Override
	public Object velo$below() {
		return velo$belowValue;
	}

	@Override
	public void velo$below(long stamp, Object value) {
		velo$belowStamp = stamp;
		velo$belowValue = value;
	}

	@Override
	public long velo$nameStamp() {
		return velo$nameStamp;
	}

	@Override
	public void velo$nameStamp(long stamp) {
		velo$nameStamp = stamp;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityNameMemoMixin {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}
