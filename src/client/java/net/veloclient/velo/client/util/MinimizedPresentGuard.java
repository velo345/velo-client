package net.veloclient.velo.client.util;

/**
 * "Is the game window minimized right now?" for the OpenGL present path (see VulkanEraGlMinimizedMixin): Windows' own
 * answer at the moment of the blit, not the flag vanilla's window callbacks set some time earlier. Elsewhere, and
 * whenever the native call isn't available, it says no and vanilla behaves as before. Kill switch
 * {@code -Dvelo.noMinimizedBlitGuard=true}.
 */
public final class MinimizedPresentGuard {

	private static final boolean OFF = Boolean.getBoolean("velo.noMinimizedBlitGuard");
	private static boolean wasMinimized;

	private MinimizedPresentGuard() {
	}

	/** Render thread. True while Windows has the game window minimized. */
	public static boolean minimized() {
		if (OFF || !WindowFront.windows()) {
			return false;
		}
		boolean minimized = WindowFront.iconic();
		if (minimized && !wasMinimized) {
			org.slf4j.LoggerFactory.getLogger("Velo").info("Window minimized mid-frame - skipping the OpenGL blit/swap (Intel driver crash guard)");
		}
		wasMinimized = minimized;
		return minimized;
	}
}
