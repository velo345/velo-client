package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.google.common.collect.ImmutableMap;
import net.veloclient.velo.client.modules.performance.TerrainSampling;
import org.spongepowered.asm.mixin.injection.At;
//?}

/**
 * Hands every shader source the game's own loader reads (vanilla's terrain, and Sodium's on versions where it loads
 * through the game) to {@link TerrainSampling}.
 */
//? if >=26.3 {
/*@Mixin(targets = "net.minecraft.client.renderer.ShaderManager")
public abstract class TurboTerrainShaderMixin {

	@SuppressWarnings({"unchecked", "rawtypes"})
	@WrapOperation(method = "loadShader", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableMap$Builder;put(Ljava/lang/Object;Ljava/lang/Object;)Lcom/google/common/collect/ImmutableMap$Builder;",
			remap = false), require = 0)
	private static ImmutableMap.Builder velo$terrainSampling(ImmutableMap.Builder builder, Object key, Object value,
			Operation<ImmutableMap.Builder> original) {
		return original.call(builder, key, value instanceof String source ? TerrainSampling.patch(source) : value);
	}

	// 26.3 keeps the sampling function in an include file, which is read on its own
	@WrapOperation(method = {"loadInclude", "lambda$listAllIncludes$0"}, at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/pipeline/ShaderSource$CachedIncludeSource;create(Lnet/minecraft/resources/Identifier;Ljava/lang/String;)Lcom/mojang/renderpearl/api/pipeline/ShaderSource$CachedIncludeSource;"),
			require = 0)
	private static com.mojang.renderpearl.api.pipeline.ShaderSource.CachedIncludeSource velo$terrainSamplingInclude(
			net.minecraft.resources.Identifier id, String source,
			Operation<com.mojang.renderpearl.api.pipeline.ShaderSource.CachedIncludeSource> original) {
		return original.call(id, TerrainSampling.patch(source));
	}
}
*///?} else if >=26.1 {
/*@Mixin(targets = "net.minecraft.client.renderer.ShaderManager")
public abstract class TurboTerrainShaderMixin {

	@SuppressWarnings({"unchecked", "rawtypes"})
	@WrapOperation(method = "loadShader", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableMap$Builder;put(Ljava/lang/Object;Ljava/lang/Object;)Lcom/google/common/collect/ImmutableMap$Builder;",
			remap = false), require = 0)
	private static ImmutableMap.Builder velo$terrainSampling(ImmutableMap.Builder builder, Object key, Object value,
			Operation<ImmutableMap.Builder> original) {
		return original.call(builder, key, value instanceof String source ? TerrainSampling.patch(source) : value);
	}
}
*///?} else if >=1.21.11 {
@Mixin(net.minecraft.client.gl.ShaderLoader.class)
public abstract class TurboTerrainShaderMixin {

	@SuppressWarnings({"unchecked", "rawtypes"})
	@WrapOperation(method = "loadShaderSource", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableMap$Builder;put(Ljava/lang/Object;Ljava/lang/Object;)Lcom/google/common/collect/ImmutableMap$Builder;",
			remap = false), require = 0)
	private static ImmutableMap.Builder velo$terrainSampling(ImmutableMap.Builder builder, Object key, Object value,
			Operation<ImmutableMap.Builder> original) {
		return original.call(builder, key, value instanceof String source ? TerrainSampling.patch(source) : value);
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainShaderMixin {
	// no RGSS texture filtering before 1.21.11
}
*///?}
