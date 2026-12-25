package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Detail without Sodium: vanilla's section builder tells the module which section this thread builds, so the
 * block-state and lighting hooks know whether it is a far one (Sodium: DistantDetailSodiumTaskMixin).
 */
//? if <26.1 {
@Mixin(net.minecraft.client.render.chunk.SectionBuilder.class)
public abstract class DistantDetailSectionMixin {

	@Inject(method = "build", at = @At("HEAD"), require = 0)
	private void velo$begin(net.minecraft.util.math.ChunkSectionPos pos, net.minecraft.client.render.chunk.ChunkRendererRegion region,
			com.mojang.blaze3d.systems.VertexSorter sorter, net.minecraft.client.render.chunk.BlockBufferAllocatorStorage buffers,
			CallbackInfoReturnable<Object> cir) {
		DistantDetailModule.beginSection(pos.getSectionX(), pos.getSectionY(), pos.getSectionZ());
	}

	@Inject(method = "build", at = @At("RETURN"), require = 0)
	private void velo$end(CallbackInfoReturnable<Object> cir) {
		DistantDetailModule.endSection(true);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.chunk.SectionCompiler.class)
public abstract class DistantDetailSectionMixin {

	@Inject(method = "compile", at = @At("HEAD"), require = 0)
	private void velo$begin(net.minecraft.core.SectionPos pos, net.minecraft.client.renderer.chunk.RenderSectionRegion region,
			com.mojang.blaze3d.vertex.VertexSorting sorter, net.minecraft.client.renderer.SectionBufferBuilderPack buffers,
			CallbackInfoReturnable<Object> cir) {
		DistantDetailModule.beginSection(pos.x(), pos.y(), pos.z());
	}

	@Inject(method = "compile", at = @At("RETURN"), require = 0)
	private void velo$end(CallbackInfoReturnable<Object> cir) {
		DistantDetailModule.endSection(true);
	}
}
*///?}
