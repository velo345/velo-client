package net.veloclient.velo.vk;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import net.caffeinemc.mods.sodium.client.gl.device.GLRenderDevice;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.veloclient.velo.vk.mc.SodiumDevice;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GLCapabilities;

/** Where Sodium's rewritten OpenGL calls land (see the mixin plugin). On an OpenGL start they do what they did before. */
public final class VkSodium {

	private static final AtomicInteger BUFFERS = new AtomicInteger();
	private static GLCapabilities none;

	private VkSodium() {
	}

	public static RenderDevice createRenderDevice() {
		return VkBoot.device() != null ? new SodiumDevice(VkBoot.device()) : new GLRenderDevice();
	}

	public static int genBuffer() {
		return VkBoot.device() != null ? BUFFERS.incrementAndGet() : GL20C.glGenBuffers();
	}

	/** With Vulkan: a capability set with nothing in it, so every "does OpenGL have X" answers no. */
	public static GLCapabilities capabilities() {
		if (VkBoot.device() == null) {
			return GL.getCapabilities();
		}
		if (none == null) {
			try {
				Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
				field.setAccessible(true);
				Object unsafe = field.get(null);
				none = (GLCapabilities) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, GLCapabilities.class);
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		}
		return none;
	}
}
