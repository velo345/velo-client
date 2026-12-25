package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.3 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import net.veloclient.velo.client.modules.performance.FrameStats;
import net.veloclient.velo.client.modules.performance.FrameWaitLog;
import org.spongepowered.asm.mixin.injection.At;
*///?} else if >=26.2 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vulkan.VulkanCommandEncoder;
import net.veloclient.velo.client.modules.performance.FrameStats;
import net.veloclient.velo.client.modules.performance.FrameWaitLog;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Frame-wait log, throttle side (see {@link net.veloclient.velo.client.modules.performance.FrameWaitLog}): times the wait
 * after every queue submit for the GPU to finish the submit before last (a timeline-semaphore wait - on MoltenVK an
 * MTLSharedEvent wait). Measurement only; applied only with {@code -Dvelo.macPresentStats=true}.
 */
//? if >=26.3 {
/*@Mixin(VulkanCommandEncoder.class)
public abstract class MacPresentThrottleMixin {

	@WrapOperation(method = "submit", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;awaitSubmitCompletion(JJ)Z"), require = 0)
	private boolean velo$timeThrottle(VulkanCommandEncoder encoder, long index, long timeout, Operation<Boolean> original) {
		long start = System.nanoTime();
		try {
			return original.call(encoder, index, timeout);
		} finally {
			FrameWaitLog.add(FrameStats.Phase.THROTTLE_IN_SUBMIT, System.nanoTime() - start);
		}
	}
}
*///?} else if >=26.2 {
/*@Mixin(VulkanCommandEncoder.class)
public abstract class MacPresentThrottleMixin {

	@WrapOperation(method = "submit", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vulkan/VulkanCommandEncoder;awaitSubmitCompletion(JJ)Z"), require = 0)
	private boolean velo$timeThrottle(VulkanCommandEncoder encoder, long index, long timeout, Operation<Boolean> original) {
		long start = System.nanoTime();
		try {
			return original.call(encoder, index, timeout);
		} finally {
			FrameWaitLog.add(FrameStats.Phase.THROTTLE_IN_SUBMIT, System.nanoTime() - start);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class MacPresentThrottleMixin {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
//?}
