package net.veloclient.velo.dev.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.dev.christmas.ChristmasModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Christmas Mode: every biome snows on your screen - the game's own snow (weather renderer, particles, sound), not a fake one. */
//? if <26.1 {
@Mixin(net.minecraft.world.biome.Biome.class)
public abstract class ChristmasSnowMixin {

	@ModifyReturnValue(method = "getPrecipitation", at = @At("RETURN"), require = 0)
	private net.minecraft.world.biome.Biome.Precipitation velo$snow(net.minecraft.world.biome.Biome.Precipitation kind) {
		return ChristmasModule.snowEverywhere() ? net.minecraft.world.biome.Biome.Precipitation.SNOW : kind;
	}

	@ModifyReturnValue(method = "hasPrecipitation", at = @At("RETURN"), require = 0)
	private boolean velo$has(boolean has) {
		return has || ChristmasModule.snowEverywhere();
	}
}
//?} else {
/*@Mixin(net.minecraft.world.level.biome.Biome.class)
public abstract class ChristmasSnowMixin {

	@ModifyReturnValue(method = "getPrecipitationAt", at = @At("RETURN"), require = 0)
	private net.minecraft.world.level.biome.Biome.Precipitation velo$snow(net.minecraft.world.level.biome.Biome.Precipitation kind) {
		return ChristmasModule.snowEverywhere() ? net.minecraft.world.level.biome.Biome.Precipitation.SNOW : kind;
	}

	@ModifyReturnValue(method = "hasPrecipitation", at = @At("RETURN"), require = 0)
	private boolean velo$has(boolean has) {
		return has || ChristmasModule.snowEverywhere();
	}
}
*///?}
