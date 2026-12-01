package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** One fence per frame on OpenGL (1.21.11) - see {@code util/FenceBatch}. Skipped elsewhere by VeloMixinPlugin. */
//? if >=1.21.11 && <26.1 {
@Mixin(net.minecraft.client.gl.GlCommandEncoder.class)
public abstract class FenceBatchMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "createFence", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true,
			require = 0)
	private void velo$shareFence(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.mojang.blaze3d.buffers.GpuFence> cir) {
		com.mojang.blaze3d.buffers.GpuFence shared = net.veloclient.velo.client.util.FenceBatch.share();
		if (shared != null) {
			cir.setReturnValue(shared);
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class FenceBatchMixin {
	// 1.21.11 only (VeloMixinPlugin skips it elsewhere).
}
*///?}
