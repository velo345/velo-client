package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Velo Turbo - Sodium's immediate quad writers (item quads, entity model cuboids) open a MemoryStack frame per quad or
 * cuboid, and {@code MemoryStack.stackPush()} is a ThreadLocal lookup: 1.9% of the render thread in a crystal-PvP report
 * (2026-12-13), more with a crowd. On the render thread the stack is looked up once and pushed directly - the very same
 * object stackPush() returns there, so the frame, its close() and everything written into it behave identically.
 * Other threads take the original call. Off with {@code -Dvelo.noEncodeStackCache=true}.
 */
@Pseudo
@Mixin(targets = {
		"net.caffeinemc.mods.sodium.client.render.immediate.model.BakedModelEncoder",
		"net.caffeinemc.mods.sodium.client.render.immediate.model.EntityRenderer",
		"net.caffeinemc.mods.sodium.client.render.model.QuadEncoder"}, remap = false)
public abstract class TurboSodiumEncodeStackMixin {

	@Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noEncodeStackCache");
	@Unique
	private static Thread velo$thread;
	@Unique
	private static MemoryStack velo$stack;

	@WrapOperation(method = {"writeQuadVertices", "renderCuboid"}, remap = false, require = 0,
			at = @At(value = "INVOKE", target = "Lorg/lwjgl/system/MemoryStack;stackPush()Lorg/lwjgl/system/MemoryStack;", remap = false))
	private static MemoryStack velo$renderThreadStack(Operation<MemoryStack> original) {
		if (VELO$ON) {
			Thread current = Thread.currentThread();
			if (current == velo$thread) {
				return velo$stack.push();
			}
			if (velo$thread == null && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
				velo$stack = MemoryStack.stackGet();
				velo$thread = current;
				return velo$stack.push();
			}
		}
		return original.call();
	}
}
