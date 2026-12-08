package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Velo Turbo - mob data once per tick ({@code MobTickCache}): where an entity's answers are kept. */
//? if >=1.21.4 && <26.1 {
@Mixin(net.minecraft.entity.Entity.class)
public abstract class MobTickCacheEntityMixin implements net.veloclient.velo.client.modules.performance.MobTickCache.Owner {

	@org.spongepowered.asm.mixin.Unique
	private net.veloclient.velo.client.modules.performance.MobTickCache.Kept velo$kept;

	@Override
	public net.veloclient.velo.client.modules.performance.MobTickCache.Kept velo$kept() {
		if (velo$kept == null) {
			velo$kept = new net.veloclient.velo.client.modules.performance.MobTickCache.Kept();
		}
		return velo$kept;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.world.entity.Entity.class)
public abstract class MobTickCacheEntityMixin implements net.veloclient.velo.client.modules.performance.MobTickCache.Owner {

	@org.spongepowered.asm.mixin.Unique
	private net.veloclient.velo.client.modules.performance.MobTickCache.Kept velo$kept;

	@Override
	public net.veloclient.velo.client.modules.performance.MobTickCache.Kept velo$kept() {
		if (velo$kept == null) {
			velo$kept = new net.veloclient.velo.client.modules.performance.MobTickCache.Kept();
		}
		return velo$kept;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class MobTickCacheEntityMixin {
	// no render states on 1.21.1
}
*///?}
