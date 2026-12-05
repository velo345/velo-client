package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Shader packs (dev builds, 26.2): pipelines with a pack geometry stage (PackVulkan.GEOMETRY by pipeline location).
 * The geometry GLSL is compiled with the game's compiler settings, its bindings join the pipeline's bind group, its
 * inputs are matched to the vertex outputs and the fragment inputs to its outputs (instead of the vertex outputs);
 * the module is handed to VeloShadersVkStagesMixin through PackVulkan.PENDING_GEOMETRY.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.glsl.GlslCompiler.class)
public abstract class VeloShadersVkGeometryMixin {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private long shaderCompiler;

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private long shaderOptions;

	@org.spongepowered.asm.mixin.Unique
	private static final ThreadLocal<com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule> velo$geometry = new ThreadLocal<>();

	@org.spongepowered.asm.mixin.Shadow
	private static void addToBindGroup(java.util.List<com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.Entry> entries,
			com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule module, com.mojang.blaze3d.pipeline.RenderPipeline pipeline)
			throws com.mojang.blaze3d.vulkan.glsl.ShaderCompileException {
		throw new AssertionError();
	}

	@org.spongepowered.asm.mixin.Unique
	@SuppressWarnings("unchecked")
	private static <T extends Throwable> RuntimeException velo$sneaky(Throwable t) throws T {
		throw (T) t;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "compile", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$compileGeometry(com.mojang.blaze3d.vulkan.VulkanDevice device, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule vertex, com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule fragment,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> cir) throws com.mojang.blaze3d.vulkan.glsl.ShaderCompileException {
		velo$geometry.remove();
		net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.remove();
		String src = net.veloclient.velo.client.modules.rendering.PackVulkan.GEOMETRY.get(pipeline.getLocation().toString());
		if (src == null) {
			return;
		}
		String name = pipeline.getLocation() + " geometry";
		java.nio.ByteBuffer source = org.lwjgl.system.MemoryUtil.memUTF8(src, false);
		java.nio.ByteBuffer file = org.lwjgl.system.MemoryUtil.memUTF8(name);
		java.nio.ByteBuffer entry = org.lwjgl.system.MemoryUtil.memUTF8("main");
		long result = 0;
		try {
			result = org.lwjgl.util.shaderc.Shaderc.shaderc_compile_into_spv(shaderCompiler, source, org.lwjgl.util.shaderc.Shaderc.shaderc_geometry_shader,
					file, entry, shaderOptions);
			if (org.lwjgl.util.shaderc.Shaderc.shaderc_result_get_compilation_status(result) != org.lwjgl.util.shaderc.Shaderc.shaderc_compilation_status_success) {
				throw new com.mojang.blaze3d.vulkan.glsl.ShaderCompileException(name + ": " + org.lwjgl.util.shaderc.Shaderc.shaderc_result_get_error_message(result));
			}
			java.nio.ByteBuffer bytes = org.lwjgl.util.shaderc.Shaderc.shaderc_result_get_bytes(result);
			java.nio.ByteBuffer copy = org.lwjgl.system.MemoryUtil.memCalloc(bytes.remaining());
			org.lwjgl.system.MemoryUtil.memCopy(bytes, copy);
			velo$geometry.set(com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule.createFromSpirv(name, copy));
		} finally {
			if (result != 0) {
				org.lwjgl.util.shaderc.Shaderc.shaderc_result_release(result);
			}
			org.lwjgl.system.MemoryUtil.memFree(source);
			org.lwjgl.system.MemoryUtil.memFree(file);
			org.lwjgl.system.MemoryUtil.memFree(entry);
		}
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "compile", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;rebind(Ljava/util/List;Ljava/util/List;)V"), require = 0)
	private void velo$rebind(com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule module, java.util.List<String> names,
			java.util.List<com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.Entry> entries, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) com.mojang.blaze3d.vulkan.VulkanDevice device,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true, ordinal = 1) com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule fragment) {
		com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule geometry = velo$geometry.get();
		if (geometry == null) {
			original.call(module, names, entries);
			return;
		}
		try {
			if (module != fragment) {
				// first call (vertex): the geometry stage's bindings join the group before anything is numbered
				addToBindGroup(entries, geometry, pipeline);
				original.call(module, names, entries);
				return;
			}
			// names = the vertex outputs: they feed the geometry inputs; the fragment reads the geometry outputs
			geometry.rebind(names, entries);
			java.util.List<String> geometryOutputs = new java.util.ArrayList<>();
			for (Object o : geometry.outputs()) {
				java.lang.reflect.Method m = o.getClass().getDeclaredMethod("name");
				m.setAccessible(true);
				geometryOutputs.add((String) m.invoke(o));
			}
			original.call(module, geometryOutputs, entries);
			net.veloclient.velo.client.modules.rendering.PackVulkan.PENDING_GEOMETRY.set(geometry.createVulkanShaderModule(device));
		} catch (Throwable t) {
			throw velo$sneaky(t);
		}
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "addToBindGroup", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vulkan/glsl/SpvSampler;dimensions()I"), require = 0)
	private static int velo$volumeDimension(@org.spongepowered.asm.mixin.injection.Coerce Object sampler, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original) {
		int d = original.call(sampler);
		// 3D samplers (SpvDim3D = 2) bind like 2D ones: the same combined image sampler descriptor
		return d == 2 && net.veloclient.velo.client.modules.rendering.PackVulkan.active ? 1 : d;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "compile", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 0)
	private void velo$closeGeometry(com.mojang.blaze3d.vulkan.VulkanDevice device, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule vertex, com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule fragment,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> cir) {
		com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule geometry = velo$geometry.get();
		if (geometry != null) {
			geometry.close();
			velo$geometry.remove();
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkGeometryMixin {
	// Shader pack geometry stages: 26.2 only.
}
//?}
