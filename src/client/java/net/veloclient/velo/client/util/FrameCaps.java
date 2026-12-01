package net.veloclient.velo.client.util;

/** Velo's rules on top of vanilla's frame limit (FrameCapMixin), shared by every version's hook. */
public final class FrameCaps {

	private FrameCaps() {
	}

	private static volatile int lastLimit;

	/** The limit last applied (for the lag recorder's report). */
	public static int lastLimit() {
		return lastLimit;
	}

	public static int apply(int vanilla) {
		int limit = limit(vanilla);
		lastLimit = limit;
		return limit;
	}

	private static int limit(int vanilla) {
		if (ParkedGame.waiting()) {
			return ParkedGame.frameCap(vanilla);
		}
		if (WindowOcclusion.covered()) {
			return Math.min(vanilla, WindowOcclusion.HIDDEN_FPS);
		}
		return net.veloclient.velo.client.modules.performance.LowLatencyModule.vanillaLimit(vanilla);
	}
}
