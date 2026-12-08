package net.veloclient.velo.client.mixin;

//? if >=26.1 {
/*import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.biome.Biome;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.RainColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else {
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.biome.Biome;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.RainColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/** Rain and snow: the biome and light of a column are asked once a tick instead of once a frame (RainColumns). */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.WeatherEffectRenderer.class)
public abstract class TurboRainMixin {

	@Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
	private void velo$frame(CallbackInfo ci) {
		RainColumns.frame();
	}

	@WrapOperation(method = "extractRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
	private Biome.Precipitation velo$kind(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos, Operation<Biome.Precipitation> original) {
		long key = pos.asLong();
		@SuppressWarnings("unchecked")
		Biome.Precipitation kind = (Biome.Precipitation) RainColumns.kind(level, key);
		if (kind == null) {
			kind = original.call(level, pos);
			RainColumns.keepKind(key, kind);
		}
		return kind;
	}

	@WrapOperation(method = "extractRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/util/LightCoordsUtil;getLightCoords(Lnet/minecraft/world/level/BlockAndLightGetter;Lnet/minecraft/core/BlockPos;)I"))
	private int velo$light(BlockAndLightGetter level, BlockPos pos, Operation<Integer> original) {
		long key = pos.asLong();
		int light = RainColumns.light(level, key);
		if (light == RainColumns.MISSING) {
			light = original.call(level, pos);
			RainColumns.keepLight(key, light);
		}
		return light;
	}
}
*///?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.WeatherEffectRenderer.class)
public abstract class TurboRainMixin {

	@Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
	private void velo$frame(CallbackInfo ci) {
		RainColumns.frame();
	}

	@WrapOperation(method = "extractRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;getPrecipitationAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
	private Biome.Precipitation velo$kind(net.minecraft.client.renderer.WeatherEffectRenderer self, net.minecraft.world.level.Level level, BlockPos pos, Operation<Biome.Precipitation> original) {
		long key = pos.asLong();
		@SuppressWarnings("unchecked")
		Biome.Precipitation kind = (Biome.Precipitation) RainColumns.kind(level, key);
		if (kind == null) {
			kind = original.call(self, level, pos);
			RainColumns.keepKind(key, kind);
		}
		return kind;
	}

	@WrapOperation(method = "extractRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;getLightCoords(Lnet/minecraft/world/level/BlockAndLightGetter;Lnet/minecraft/core/BlockPos;)I"))
	private int velo$light(BlockAndLightGetter level, BlockPos pos, Operation<Integer> original) {
		long key = pos.asLong();
		int light = RainColumns.light(level, key);
		if (light == RainColumns.MISSING) {
			light = original.call(level, pos);
			RainColumns.keepLight(key, light);
		}
		return light;
	}
}
*///?} else if >=1.21.4 {
@Mixin(net.minecraft.client.render.WeatherRendering.class)
public abstract class TurboRainMixin {

	@Inject(method = "buildPrecipitationPieces", at = @At("HEAD"), require = 0)
	private void velo$frame(CallbackInfo ci) {
		RainColumns.frame();
	}

	@WrapOperation(method = "buildPrecipitationPieces", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/WeatherRendering;getPrecipitationAt(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/world/biome/Biome$Precipitation;"))
	private Biome.Precipitation velo$kind(net.minecraft.client.render.WeatherRendering self, net.minecraft.world.World level, BlockPos pos, Operation<Biome.Precipitation> original) {
		long key = pos.asLong();
		@SuppressWarnings("unchecked")
		Biome.Precipitation kind = (Biome.Precipitation) RainColumns.kind(level, key);
		if (kind == null) {
			kind = original.call(self, level, pos);
			RainColumns.keepKind(key, kind);
		}
		return kind;
	}

	@WrapOperation(method = "buildPrecipitationPieces", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/WorldRenderer;getLightmapCoordinates(Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/util/math/BlockPos;)I"))
	private int velo$light(BlockRenderView level, BlockPos pos, Operation<Integer> original) {
		long key = pos.asLong();
		int light = RainColumns.light(level, key);
		if (light == RainColumns.MISSING) {
			light = original.call(level, pos);
			RainColumns.keepLight(key, light);
		}
		return light;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class TurboRainMixin {

	@Inject(method = "renderWeather", at = @At("HEAD"), require = 0)
	private void velo$frame(CallbackInfo ci) {
		RainColumns.frame();
	}

	@WrapOperation(method = "renderWeather", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/World;getBiome(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/registry/entry/RegistryEntry;"))
	private net.minecraft.registry.entry.RegistryEntry<Biome> velo$kind(net.minecraft.world.World level, BlockPos pos, Operation<net.minecraft.registry.entry.RegistryEntry<Biome>> original) {
		long key = pos.asLong();
		@SuppressWarnings("unchecked")
		net.minecraft.registry.entry.RegistryEntry<Biome> kind = (net.minecraft.registry.entry.RegistryEntry<Biome>) RainColumns.kind(level, key);
		if (kind == null) {
			kind = original.call(level, pos);
			RainColumns.keepKind(key, kind);
		}
		return kind;
	}

	@WrapOperation(method = "renderWeather", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/WorldRenderer;getLightmapCoordinates(Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/util/math/BlockPos;)I"))
	private int velo$light(BlockRenderView level, BlockPos pos, Operation<Integer> original) {
		long key = pos.asLong();
		int light = RainColumns.light(level, key);
		if (light == RainColumns.MISSING) {
			light = original.call(level, pos);
			RainColumns.keepLight(key, light);
		}
		return light;
	}
}
*///?}
