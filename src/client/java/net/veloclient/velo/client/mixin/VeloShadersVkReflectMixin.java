package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Shader packs (dev builds, 26.2), while a pack runs: SPIR-V reflection lists storage images with the sampled images
 * and storage buffers with the uniform buffers (so the pipeline gets bindings for them, see VeloShadersVkBindMixin),
 * and 3D samplers pass the dimension check.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule.class)
public abstract class VeloShadersVkReflectMixin {

	@org.spongepowered.asm.mixin.Unique
	private static final ThreadLocal<java.util.List<Long>> velo$allocations = ThreadLocal.withInitial(java.util.ArrayList::new);

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "createFromSpirv", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lorg/lwjgl/util/spvc/Spvc;spvc_resources_get_resource_list_for_type(JILorg/lwjgl/PointerBuffer;Lorg/lwjgl/PointerBuffer;)I"),
			require = 0)
	private static int velo$storageImages(long resources, int type, org.lwjgl.PointerBuffer list, org.lwjgl.PointerBuffer count,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original) {
		int r = original.call(resources, type, list, count);
		if (r != 0 || !net.veloclient.velo.client.modules.rendering.PackVulkan.active) {
			return r;
		}
		// storage images join the sampled images, storage buffers the uniform buffers
		int extra;
		if (type == org.lwjgl.util.spvc.Spvc.SPVC_RESOURCE_TYPE_SAMPLED_IMAGE) {
			extra = org.lwjgl.util.spvc.Spvc.SPVC_RESOURCE_TYPE_STORAGE_IMAGE;
		} else if (type == org.lwjgl.util.spvc.Spvc.SPVC_RESOURCE_TYPE_UNIFORM_BUFFER) {
			extra = org.lwjgl.util.spvc.Spvc.SPVC_RESOURCE_TYPE_STORAGE_BUFFER;
		} else {
			return r;
		}
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			org.lwjgl.PointerBuffer list2 = stack.callocPointer(1);
			org.lwjgl.PointerBuffer count2 = stack.callocPointer(1);
			if (original.call(resources, extra, list2, count2) != 0 || count2.get(0) == 0) {
				return r;
			}
			long n = count.get(0);
			long m = count2.get(0);
			long size = org.lwjgl.util.spvc.SpvcReflectedResource.SIZEOF;
			long merged = org.lwjgl.system.MemoryUtil.nmemAlloc((n + m) * size);
			if (n > 0) {
				org.lwjgl.system.MemoryUtil.memCopy(list.get(0), merged, n * size);
			}
			org.lwjgl.system.MemoryUtil.memCopy(list2.get(0), merged + n * size, m * size);
			velo$allocations.get().add(merged);
			list.put(0, merged);
			count.put(0, n + m);
			return r;
		}
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "createFromSpirv", at = {@org.spongepowered.asm.mixin.injection.At("RETURN"),
			@org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Lorg/lwjgl/util/spvc/Spvc;spvc_context_destroy(J)V")}, require = 0)
	private static void velo$free(String name, java.nio.ByteBuffer spirv,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule> cir) {
		java.util.List<Long> a = velo$allocations.get();
		a.forEach(org.lwjgl.system.MemoryUtil::nmemFree);
		a.clear();
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "rebind", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vulkan/glsl/SpvSampler;dimensions()I"), require = 0)
	private int velo$volumeDimension(@org.spongepowered.asm.mixin.injection.Coerce Object sampler, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original) {
		int d = original.call(sampler);
		// SpvDim3D (2) counts as 2D for the check: the descriptor is the same combined image sampler
		return d == 2 && net.veloclient.velo.client.modules.rendering.PackVulkan.active ? 1 : d;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersVkReflectMixin {
	// Shader pack storage images / 3D samplers: 26.2 only.
}
//?}
