package net.veloclient.velo.vk.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import net.veloclient.velo.vk.VkBoot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * When the Vulkan backend can't start, Minecraft closes its window and tries OpenGL with a new one - but Window.close also
 * terminates GLFW, so the OpenGL window then failed with "GLFW library is not initialized" and the game didn't start at all.
 * That one close keeps GLFW running.
 */
@Mixin(Window.class)
public class WindowFallbackMixin {

	@WrapOperation(method = "close", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwTerminate()V"))
	private void velo$keepGlfwForOpenGl(Operation<Void> original) {
		if (VkBoot.takeFallbackClose()) {
			return;
		}
		original.call();
	}
}
