package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import net.veloclient.velo.client.modules.performance.GpuHeldMeshes;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo GPU item meshes, the recording side: a big item model GpuHeldMeshes takes is not written by vanilla's quad
 * writer this frame (its glint and outline still are - those items never qualify). 26.2 (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.ItemFeatureRenderer.class)
public abstract class TurboEntityHeldMeshMixin {

	@Inject(method = "prepareMainSubmit", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$keepOnGpu(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit, CallbackInfo ci) {
		if (GpuHeldMeshes.record(submit)) {
			ci.cancel();
		}
	}

	// a glowing item's outline is drawn from the same mesh (GpuHeldMeshes.flushOutline)
	@Inject(method = "prepareOutlineSubmit", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$outlineOnGpu(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit, CallbackInfo ci) {
		if (GpuHeldMeshes.recordOutline(submit)) {
			ci.cancel();
		}
	}
}
*///?} else if >=1.21.9 && <26.1 {
@Mixin(net.minecraft.client.render.command.ItemCommandRenderer.class)
public abstract class TurboEntityHeldMeshMixin {

	// the first of the two writer calls is the item itself, the second its glowing outline
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render", at = @org.spongepowered.asm.mixin.injection.At(
			value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/render/item/ItemRenderer;renderItem(Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;II[ILjava/util/List;Lnet/minecraft/client/render/RenderLayer;Lnet/minecraft/client/render/item/ItemRenderState$Glint;)V"),
			require = 0)
	private void velo$keepOnGpu(net.minecraft.item.ItemDisplayContext context, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.VertexConsumerProvider consumers, int light, int overlay, int[] tints,
			java.util.List<net.minecraft.client.render.model.BakedQuad> quads, net.minecraft.client.render.RenderLayer layer,
			net.minecraft.client.render.item.ItemRenderState.Glint glint,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (net.veloclient.velo.client.modules.performance.GpuHeldMeshes.firstPerson(context) && !Boolean.getBoolean("velo.fpAll")
				|| !net.veloclient.velo.client.modules.performance.GpuHeldMeshes.record(matrices.peek(), light, overlay, tints, quads, layer, glint)) {
			original.call(context, matrices, consumers, light, overlay, tints, quads, layer, glint);
		}
	}
}
//?} else if >=26.1 && <26.2 {
/*@Mixin(net.minecraft.client.renderer.feature.ItemFeatureRenderer.class)
public abstract class TurboEntityHeldMeshMixin {

	// record() leaves items with a glint or an outline to vanilla, so skipping the whole writer loses nothing
	@org.spongepowered.asm.mixin.injection.Inject(method = "renderItem", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true,
			require = 0)
	private void velo$keepOnGpu(net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,
			net.minecraft.client.renderer.OutlineBufferSource outlines, net.minecraft.client.renderer.SubmitNodeStorage.ItemSubmit submit,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.client.modules.performance.GpuHeldMeshes.record(submit)) {
			ci.cancel();
		}
	}
}
*///?} else if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.ItemFeatureRenderer.class)
public abstract class TurboEntityHeldMeshMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "prepareMainSubmit", at = @org.spongepowered.asm.mixin.injection.At("HEAD"),
			cancellable = true, require = 0)
	private void velo$keepOnGpu(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit submit,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.client.modules.performance.GpuHeldMeshes.record(submit)) {
			ci.cancel();
		}
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboEntityHeldMeshMixin {
	// 1.21.10 and newer only (VeloMixinPlugin skips it elsewhere).
}
*///?}
