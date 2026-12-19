package net.veloclient.velo.vk;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.systems.GpuDevice;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gl.GlBackend;
import net.minecraft.client.gl.ShaderSourceGetter;
import net.veloclient.velo.client.modules.performance.AutoVulkan;
import net.veloclient.velo.client.util.ParkedGame;
import net.veloclient.velo.client.util.RendererStatus;
import net.veloclient.velo.vk.boot.VkChoice;
import net.veloclient.velo.vk.core.VkCore;
import net.veloclient.velo.vk.mc.VkGpuDevice;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVulkan;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.shaderc.Shaderc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides whether this start renders with Velo's Vulkan renderer, and stands in for the few places where Minecraft (and
 * mods) talk to OpenGL or the window's GL context directly. Those call sites are rewritten to land here; on an OpenGL
 * start everything is passed straight on.
 *
 * <p>On by default. {@link VkChoice} has already ruled out the player's choice, the mods and earlier failures; here the
 * graphics card and driver are asked. {@link net.veloclient.velo.client.util.VulkanState} remembers starts that go wrong.
 */
public final class VkBoot {

	private static final Logger LOGGER = LoggerFactory.getLogger("velo-vulkan");
	/** Frames on screen after which the start counts as good. */
	private static final int FRAMES_TO_TRUST = 600;
	/** For tests: {@code probe} (driver refused), {@code start} (dies before drawing), {@code lost}, {@code abort}. */
	private static final String TEST_FAIL = System.getProperty("velo.vulkan.testFail", "");

	private static Boolean active;
	private static VkGpuDevice device;
	private static boolean vsync;
	private static int frames;
	private static int allFrames;
	private static boolean marked;
	private static long sessionStart;

	private VkBoot() {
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

	private static boolean decide() {
		if (!VkChoice.wanted()) {
			return false;
		}
		try {
			biggerStack();
			if (!GLFWVulkan.glfwVulkanSupported()) {
				return no("driver", "no Vulkan loader on this system");
			}
			// the natives the renderer needs (bundled for Linux and Windows on x86-64 only)
			Shaderc.shaderc_compiler_release(Shaderc.shaderc_compiler_initialize());
			Class.forName("org.lwjgl.util.vma.Vma", true, VkBoot.class.getClassLoader());
			// NVK (Mesa's open NVIDIA driver) says "GeForce" too, but the renderer has never run on it
			VkCore.goodGpu = name -> AutoVulkan.goodVulkanGpu(name) && !name.contains("(NVK");
			String why = TEST_FAIL.equals("probe") ? "test: driver refused" : VkCore.probe();
			if (why != null) {
				return no(why.contains("integrated") || why.contains("software") || why.contains("not a graphics card") ? "gpu" : "driver", why);
			}
			return true;
		} catch (Throwable t) {
			LOGGER.warn("Vulkan check failed", t);
			return no("error", t.toString());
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

	private static boolean no(String reason, String why) {
		System.setProperty("velo.vulkan.refused", "true");
		RendererStatus.openGl(reason, why);
		return false;
	}

	// ---------------------------------------------------------------- rewritten call sites

	public static long createWindow(int width, int height, CharSequence title, long monitor, long share) {
		if (active()) {
			GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
			net.veloclient.velo.vk.boot.EssentialSupport.addPatches();
		}
		return GLFW.glfwCreateWindow(width, height, title, monitor, share);
	}

	public static GpuDevice createDevice(long window, int debugVerbosity, boolean sync, ShaderSourceGetter shaderSources,
			boolean renderDebugLabels) {
		if (!active()) {
			return new GlBackend(window, debugVerbosity, sync, shaderSources, renderDebugLabels);
		}
		VkCore.onDeviceLost = () -> VkChoice.state().deviceLost();
		sessionStart = System.currentTimeMillis();
		// a waiting game (Instant Play) is closed by the launcher whenever the setup changes: that is not a failed start,
		// so nothing is noted until its window is shown
		if (!ParkedGame.waiting()) {
			mark();
		}
		Runtime.getRuntime().addShutdownHook(new Thread(VkBoot::closed, "Velo Vulkan state"));
		if (TEST_FAIL.equals("start")) {
			throw new IllegalStateException("test: Vulkan dies before drawing");
		}
		device = new VkGpuDevice(window, shaderSources, vsync, FabricLoader.getInstance().getGameDir().resolve("velo-vulkan"));
		LOGGER.info("Rendering with Velo's Vulkan renderer: {}", device.getImplementationInformation());
		RendererStatus.vulkan();
		return device;
	}

	public static void swapBuffers(long window) {
		if (device == null) {
			GLFW.glfwSwapBuffers(window);
			return;
		}
		device.endFrame();
		if (!ParkedGame.waiting()) {
			if (!marked) {
				mark();
			}
			if (frames < FRAMES_TO_TRUST && ++frames == FRAMES_TO_TRUST) {
				VkChoice.state().drawing();
			}
		}
		if (!TEST_FAIL.isEmpty() && ++allFrames == 900) {
			if (TEST_FAIL.equals("lost")) {
				VkCore.check(-4, "test"); // VK_ERROR_DEVICE_LOST
			} else if (TEST_FAIL.equals("abort")) {
				Runtime.getRuntime().halt(134); // like a driver crash: nothing runs afterwards
			}
		}
	}

	private static void mark() {
		marked = true;
		if (sessionStart == 0) {
			sessionStart = System.currentTimeMillis();
		}
		VkChoice.state().starting();
	}

	/** The game is closing: normally, or after Minecraft wrote a crash report. */
	public static void closed() {
		if (marked) {
			VkChoice.state().closed(frames > 0, crashReported());
		}
	}

	private static boolean crashReported() {
		java.io.File[] reports = FabricLoader.getInstance().getGameDir().resolve("crash-reports").toFile().listFiles();
		if (reports != null) {
			for (java.io.File report : reports) {
				if (report.lastModified() >= sessionStart - 1000) {
					try {
						// only a crash in the renderer counts against Vulkan (VulkanState.rendererCrash)
						if (net.veloclient.velo.client.util.VulkanState.rendererCrash(java.nio.file.Files.readString(report.toPath()))) {
							return true;
						}
					} catch (java.io.IOException | RuntimeException e) {
						return true; // unreadable: count it, like before
					}
				}
			}
		}
		return false;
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
