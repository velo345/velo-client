package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
*///?}

/**
 * Vanilla's Vulkan texture upload packs the pixels into the staging buffer with an alignment of 1, so after an upload
 * with an odd size the next one starts in the middle of a texel. Vulkan requires the buffer offset of an image copy to
 * be a multiple of the texel size: NVIDIA reads it anyway, AMD reads the pixels 1-3 bytes off, which turned the soft
 * edges of white icons cyan, magenta and yellow. Always on: it is a correctness fix, not a Turbo switch.
 */
//? if >=26.3 {
/*@Mixin(com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder.class)
public abstract class VulkanTextureUploadAlignMixin {

	@ModifyArg(method = "writeToTexture", index = 1, require = 0, at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanTransientMemory;uploadStaging(Ljava/nio/ByteBuffer;JI)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
	private long velo$alignToTexel(long alignment) {
		return Math.max(16L, alignment); // 16 = the largest texel Minecraft uses (RGBA32F)
	}
}
*///?} else if >=26.2 {
/*@Mixin(com.mojang.blaze3d.vulkan.VulkanCommandEncoder.class)
public abstract class VulkanTextureUploadAlignMixin {

	@ModifyArg(method = "writeToTexture", index = 1, require = 0, at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/vulkan/VulkanTransientMemory;uploadStaging(Ljava/nio/ByteBuffer;JI)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
	private long velo$alignToTexel(long alignment) {
		return Math.max(16L, alignment); // 16 = the largest texel Minecraft uses (RGBA32F)
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VulkanTextureUploadAlignMixin {
	// 26.2 and newer only (VeloMixinPlugin skips it elsewhere); Velo's own backend aligns its staging memory itself.
}
//?}
