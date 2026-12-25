package net.veloclient.velo.vk.mixin;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vulkan wants attributes on their component's alignment; Minecraft's line format puts a float at byte 19. Everyone who
 * writes vertices asks the format for offsets, so padding the format is invisible to them.
 */
@Mixin(VertexFormat.Builder.class)
public class VertexFormatAlignMixin {

	@Shadow
	private int offset;

	@Inject(method = "add", at = @At("HEAD"))
	private void velo$alignElement(String name, VertexFormatElement element, CallbackInfoReturnable<VertexFormat.Builder> cir) {
		int size = element.type().size();
		offset = (offset + size - 1) / size * size;
	}

	@Inject(method = "build", at = @At("HEAD"))
	private void velo$alignStride(CallbackInfoReturnable<VertexFormat> cir) {
		offset = offset + 3 & ~3;
	}
}
