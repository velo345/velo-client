package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.3 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.client.modules.performance.FrameStats;
import net.veloclient.velo.client.modules.performance.FrameWaitLog;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else if >=26.2 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuSurface;
import com.mojang.blaze3d.systems.SurfaceException;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.client.modules.performance.FrameStats;
import net.veloclient.velo.client.modules.performance.FrameWaitLog;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Frame-wait log, frame side (macOS present experiment, see {@link FrameWaitLog}): times the three calls of
 * {@code renderFrame} that can park the render thread - the swapchain acquire, the end-of-frame submit and the present - and
 * marks each frame's start. Pure measurement: every call still runs exactly as before. Only applied when the launcher passes
 * {@code -Dvelo.macPresentStats=true} (VeloMixinPlugin).
 */
//? if >=26.3 {
/*@Mixin(Minecraft.class)
public abstract class MacPresentProbeMixin {

	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void velo$frameBegin(boolean advanceGameTime, CallbackInfo ci) {
		FrameWaitLog.frameBegin();
	}

	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V"), require = 0)
	private void velo$timeAcquire(GpuSurface surface, Operation<Void> original) throws SurfaceException {
		long start = System.nanoTime();
		try {
			original.call(surface);
		} finally {
			FrameWaitLog.add(FrameStats.Phase.ACQUIRE, System.nanoTime() - start);
		}
	}

	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;submit()V"), require = 0)
	private void velo$timeSubmit(CommandEncoder encoder, Operation<Void> original) {
		long start = System.nanoTime();
		FrameWaitLog.submitBegin();
		try {
			original.call(encoder);
		} finally {
			FrameWaitLog.submitEnd(System.nanoTime() - start);
		}
	}

	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"), require = 0)
	private void velo$timePresent(GpuSurface surface, Operation<Void> original) {
		long start = System.nanoTime();
		try {
			original.call(surface);
		} finally {
			FrameWaitLog.add(FrameStats.Phase.PRESENT, System.nanoTime() - start);
			FrameWaitLog.presented();
		}
	}
}
*///?} else if >=26.2 {
/*@Mixin(Minecraft.class)
public abstract class MacPresentProbeMixin {

	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void velo$frameBegin(boolean advanceGameTime, CallbackInfo ci) {
		FrameWaitLog.frameBegin();
	}

	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuSurface;acquireNextTexture()V"), require = 0)
	private void velo$timeAcquire(GpuSurface surface, Operation<Void> original) throws SurfaceException {
		long start = System.nanoTime();
		try {
			original.call(surface);
		} finally {
			FrameWaitLog.add(FrameStats.Phase.ACQUIRE, System.nanoTime() - start);
		}
	}

	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;submit()V"), require = 0)
	private void velo$timeSubmit(CommandEncoder encoder, Operation<Void> original) {
		long start = System.nanoTime();
		FrameWaitLog.submitBegin();
		try {
			original.call(encoder);
		} finally {
			FrameWaitLog.submitEnd(System.nanoTime() - start);
		}
	}

	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuSurface;present()V"), require = 0)
	private void velo$timePresent(GpuSurface surface, Operation<Void> original) {
		long start = System.nanoTime();
		try {
			original.call(surface);
		} finally {
			FrameWaitLog.add(FrameStats.Phase.PRESENT, System.nanoTime() - start);
			FrameWaitLog.presented();
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class MacPresentProbeMixin {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere, and everywhere unless -Dvelo.macPresentStats=true).
}
//?}
