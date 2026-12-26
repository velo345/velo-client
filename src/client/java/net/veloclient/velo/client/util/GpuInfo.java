package net.veloclient.velo.client.util;

/**
 * The graphics card and rendering backend, from Minecraft's own render device - never direct
 * OpenGL calls (26.2 can run on Vulkan, where a GL call has no context and aborts the game).
 */
public final class GpuInfo {

	private static String cached;

	private GpuInfo() {
	}

	/**
	 * True when the game renders through OpenGL (26.2+ can run either backend: old Intel graphics without Vulkan falls
	 * back to OpenGL). False when unknown or Vulkan. Cheap after the device exists (cached by {@link #describe()}).
	 */
	public static boolean openGl() {
		String d = describe();
		return d != null && d.contains("(OpenGL");
	}

	/** For bug reports: backend, vendor, renderer and driver version. */
	public static String full() {
		try {
			//? if <1.21.5 {
			/*return "OpenGL, vendor " + com.mojang.blaze3d.platform.GlDebugInfo.getVendor() + ", renderer "
					+ com.mojang.blaze3d.platform.GlDebugInfo.getRenderer() + ", version " + com.mojang.blaze3d.platform.GlDebugInfo.getVersion();
			*///?} else {
			var device = com.mojang.blaze3d.systems.RenderSystem.tryGetDevice();
			if (device == null) {
				return "no graphics device yet";
			}
			//?}
			//? if <1.21.5 {
			/*// (returned above)
			*///?} else if <26.2 {
			return device.getBackendName() + ", vendor " + device.getVendor() + ", renderer " + device.getRenderer() + ", version " + device.getVersion();
			//?} else {
			/*var info = device.getDeviceInfo();
			return info.backendName() + ", vendor " + info.vendorName() + ", renderer " + info.name() + ", version " + info.driverInfo();
			*///?}
		} catch (Throwable t) {
			return "graphics device unreadable";
		}
	}

	/** e.g. "NVIDIA GeForce RTX 3070 (Vulkan, 580.95)", or null when unknown. */
	public static String describe() {
		if (cached != null) {
			return cached.isEmpty() ? null : cached;
		}
		try {
			//? if <1.21.5 {
			/*cached = com.mojang.blaze3d.platform.GlDebugInfo.getRenderer() + " (OpenGL " + com.mojang.blaze3d.platform.GlDebugInfo.getVersion() + ")";
			if (true) {
				return cached;
			}
			Object device = null;
			*///?} else {
			var device = com.mojang.blaze3d.systems.RenderSystem.tryGetDevice();
			if (device == null) {
				return null;
			}
			//?}
			//? if <1.21.5 {
			/*// (set above)
			*///?} else if <26.2 {
			cached = device.getRenderer() + " (" + device.getBackendName() + " " + device.getVersion() + ")";
			//?} else {
			/*var info = device.getDeviceInfo();
			cached = info.name() + " (" + info.backendName() + ", " + info.driverInfo() + ")";
			*///?}
		} catch (Throwable t) {
			cached = "";
		}
		return cached == null || cached.isEmpty() ? null : cached;
	}
}
