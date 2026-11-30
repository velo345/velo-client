package net.veloclient.velo.vk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.systems.GpuDevice;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gl.GlBackend;
import net.minecraft.client.gl.ShaderSourceGetter;
import net.veloclient.velo.client.util.ParkedGame;
import net.veloclient.velo.vk.core.VkCore;
import net.veloclient.velo.vk.mc.VkGpuDevice;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVulkan;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides whether this start renders with Velo's Vulkan renderer, and stands in for the few places where Minecraft (and
 * mods) talk to OpenGL or the window's GL context directly. Those call sites are rewritten to land here; on an OpenGL
 * start everything is passed straight on.
 *
 * <p>Off unless the game starts with {@code -Dvelo.vulkan=true}. A start that never got as far as drawing leaves a
 * marker behind, and the next start uses OpenGL.
 */
public final class VkBoot {

	private static final Logger LOGGER = LoggerFactory.getLogger("velo-vulkan");
	/** Frames on screen after which the start counts as good. */
	private static final int FRAMES_TO_TRUST = 600;

	private static Boolean active;
	private static VkGpuDevice device;
	private static boolean vsync;
	private static int frames;
	private static boolean marked;

	private VkBoot() {
	}

	public static boolean requested() {
		return Boolean.getBoolean("velo.vulkan");
	}

	/** Whether this start draws with Vulkan. Decided once, before the window is made. */
	public static boolean active() {
		if (active == null) {
			active = decide();
		}
		return active;
	}

	public static VkGpuDevice device() {
		return device;
	}

	private static Path marker() {
		return FabricLoader.getInstance().getConfigDir().resolve("velo-vulkan-starting");
	}

	private static String build() {
		return FabricLoader.getInstance().getModContainer("velo-client")
				.map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	private static boolean decide() {
		if (!requested()) {
			return false;
		}
		try {
			String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
			if (os.contains("mac")) {
				return no("not on macOS");
			}
			for (String mod : new String[] {"iris", "vulkanmod", "canvas"}) {
				if (FabricLoader.getInstance().isModLoaded(mod)) {
					return no(mod + " is installed");
				}
			}
			if (!Boolean.getBoolean("velo.vulkan.ignoreMarker") && Files.exists(marker())
					&& Files.readString(marker()).equals(build())) {
				return no("the last start with it didn't get to the screen (delete " + marker() + " to try again)");
			}
			biggerStack();
			if (!GLFWVulkan.glfwVulkanSupported()) {
				return no("no Vulkan loader on this system");
			}
			String why = VkCore.probe();
			if (why != null) {
				return no(why);
			}
			return true;
		} catch (Throwable t) {
			LOGGER.warn("Vulkan check failed", t);
			return no(t.toString());
		}
	}

	/**
	 * NVIDIA's list of device extensions overflows LWJGL's 64 KB per-thread stack while a device is created: give this
	 * (the render) thread a bigger one. The system property only helps if nothing used the stack before us.
	 */
	@SuppressWarnings("unchecked")
	private static void biggerStack() {
		try {
			if (MemoryStack.stackGet().getSize() >= 512 * 1024 || MemoryStack.stackGet().getFrameIndex() != 0) {
				return;
			}
			java.lang.reflect.Field field = MemoryStack.class.getDeclaredField("TLS");
			field.setAccessible(true);
			((ThreadLocal<MemoryStack>) field.get(null)).set(MemoryStack.create(512 * 1024));
		} catch (ReflectiveOperationException e) {
			LOGGER.warn("Couldn't enlarge the native stack: {}", e.toString());
		}
	}

	private static boolean no(String why) {
		LOGGER.warn("Using OpenGL, not Velo's Vulkan renderer: {}", why);
		return false;
	}

	// ---------------------------------------------------------------- rewritten call sites

	public static long createWindow(int width, int height, CharSequence title, long monitor, long share) {
		if (active()) {
			GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
		}
		return GLFW.glfwCreateWindow(width, height, title, monitor, share);
	}

	public static GpuDevice createDevice(long window, int debugVerbosity, boolean sync, ShaderSourceGetter shaderSources,
			boolean renderDebugLabels) {
		if (!active()) {
			return new GlBackend(window, debugVerbosity, sync, shaderSources, renderDebugLabels);
		}
		// a waiting game (Instant Play) is closed by the launcher whenever the setup changes: that is not a failed start,
		// so it leaves no marker; one is written once its window is shown
		if (!ParkedGame.waiting()) {
			mark();
		}
		device = new VkGpuDevice(window, shaderSources, vsync, FabricLoader.getInstance().getGameDir().resolve("velo-vulkan"));
		LOGGER.info("Rendering with Velo's Vulkan renderer: {}", device.getImplementationInformation());
		return device;
	}

	public static void swapBuffers(long window) {
		if (device == null) {
			GLFW.glfwSwapBuffers(window);
			return;
		}
		device.endFrame();
		if (frames < FRAMES_TO_TRUST && !ParkedGame.waiting()) {
			if (!marked) {
				mark();
			}
			if (++frames == FRAMES_TO_TRUST) {
				started();
			}
		}
	}

	private static void mark() {
		marked = true;
		try {
			Files.createDirectories(marker().getParent());
			Files.writeString(marker(), build());
		} catch (IOException e) {
			LOGGER.warn("Couldn't write the Vulkan start marker: {}", e.toString());
		}
	}

	/** The renderer works on this machine: a later crash is not its start-up's fault. */
	public static void started() {
		try {
			Files.deleteIfExists(marker());
		} catch (IOException ignored) {
		}
	}

	public static void swapInterval(int interval) {
		if (active != null && active) {
			vsync = interval != 0;
			if (device != null) {
				device.setVsync(vsync);
			}
			return;
		}
		GLFW.glfwSwapInterval(interval);
	}

	public static void bindFramebuffer(int target, int framebuffer) {
		if (device == null) {
			GlStateManager._glBindFramebuffer(target, framebuffer);
		}
	}

	// state changes some mods' own screens make

	public static void glEnable(int cap) {
		if (device == null) {
			org.lwjgl.opengl.GL11.glEnable(cap);
		}
	}

	public static void glDisable(int cap) {
		if (device == null) {
			org.lwjgl.opengl.GL11.glDisable(cap);
		}
	}

	public static void glScissor(int x, int y, int width, int height) {
		if (device == null) {
			org.lwjgl.opengl.GL11.glScissor(x, y, width, height);
		}
	}

	// OpenGL fences some mods put around frames: the renderer limits frames in flight itself

	public static long glFenceSync(int condition, int flags) {
		return device == null ? org.lwjgl.opengl.GL32C.glFenceSync(condition, flags) : 1L;
	}

	public static int glClientWaitSync(long sync, int flags, long timeout) {
		return device == null ? org.lwjgl.opengl.GL32C.glClientWaitSync(sync, flags, timeout)
				: org.lwjgl.opengl.GL32C.GL_ALREADY_SIGNALED;
	}

	public static void glDeleteSync(long sync) {
		if (device == null) {
			org.lwjgl.opengl.GL32C.glDeleteSync(sync);
		}
	}
}
