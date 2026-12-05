package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Experimental shader packs (dev builds, 26.2): the game compiles every shader from GLSL on the render thread. For the
 * pack's programs the SPIR-V is already compiled off-thread (and kept on disk) - this hands it over instead
 * ({@code ShaderPackTerrain.spirvCache}), so picking a big pack doesn't freeze the game while shaderc runs.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.glsl.GlslCompiler.class)
public abstract class VeloShadersSpirvCacheMixin {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.renderer.ShaderDefines globalDefines;

	@org.spongepowered.asm.mixin.injection.Inject(method = "createIntermediary", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true,
			require = 0)
	private void velo$cachedSpirv(String filename, String source, com.mojang.blaze3d.shaders.ShaderType type,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule> cir) {
		var cache = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.spirvCache;
		if (cache == null) {
			return;
		}
		byte[] spirv = cache.apply(com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(source, globalDefines));
		if (spirv == null) {
			return;
		}
		java.nio.ByteBuffer copy = org.lwjgl.system.MemoryUtil.memCalloc(spirv.length);
		copy.put(spirv).flip();
		try {
			cir.setReturnValue(com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule.createFromSpirv(filename, copy));
		} catch (com.mojang.blaze3d.vulkan.glsl.ShaderCompileException | RuntimeException e) {
			// not usable: the game compiles the GLSL itself
			org.lwjgl.system.MemoryUtil.memFree(copy);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersSpirvCacheMixin {
	// Shader pack SPIR-V cache: 26.2 only.
}
//?}
