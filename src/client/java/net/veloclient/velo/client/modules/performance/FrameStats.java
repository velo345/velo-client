package net.veloclient.velo.client.modules.performance;

import java.util.Arrays;

/**
 * Frame-time statistics for the frame-wait log ({@link FrameWaitLog}); plain Java, no game classes, so it can be checked
 * on its own (tools/macpresent/FrameStatsCheck.java).
 *
 * <p>Definitions (the same ones the rival chart's wording suggests, written down so two logs compare):
 * <ul>
 * <li>FPS = frames / seconds spanned by the frames.</li>
 * <li>1 % low = frames per second of the slowest 1 % of frames: 1 / (mean frame time of the slowest ceil(n / 100) frames).
 * 0.1 % low the same with ceil(n / 1000). With fewer than 100 (1000) frames it is the slowest single frame.</li>
 * <li>Wait columns = average milliseconds per frame the render thread spent inside each call, see {@link Phase}.</li>
 * </ul>
 */
public final class FrameStats {

	/** The calls that can park the render thread. */
	public enum Phase {
		/** {@code GpuSurface.acquireNextTexture()} (vkAcquireNextImageKHR). */
		ACQUIRE,
		/** The end-of-frame {@code CommandEncoder.submit()}: on MoltenVK this is where the frame is encoded and a Metal drawable is taken. */
		SUBMIT,
		/** Part of SUBMIT: the throttle that waits for the GPU to finish the submit before last. */
		THROTTLE_IN_SUBMIT,
		/** {@code GpuSurface.present()} (vkQueuePresentKHR / the GL swap). */
		PRESENT,
		/** The throttle wait inside any other submit of the frame (uploads, readbacks). */
		THROTTLE_OTHER
	}

	private long[] frameNanos = new long[1024];
	private int frames;
	private long spanNanos;
	private final long[] waitNanos = new long[Phase.values().length];
	private int presents;

	/** One finished frame: its length (start of this frame to start of the next) and the waits measured in it. */
	public void add(long frameLengthNanos, long[] waits, boolean presented) {
		if (frames == frameNanos.length) {
			frameNanos = Arrays.copyOf(frameNanos, frames * 2);
		}
		frameNanos[frames++] = frameLengthNanos;
		spanNanos += frameLengthNanos;
		for (int i = 0; i < waitNanos.length; i++) {
			waitNanos[i] += waits[i];
		}
		if (presented) {
			presents++;
		}
	}

	public int frames() {
		return frames;
	}

	public long spanNanos() {
		return spanNanos;
	}

	public void reset() {
		frames = 0;
		spanNanos = 0;
		presents = 0;
		Arrays.fill(waitNanos, 0L);
	}

	/** FPS of the slowest {@code fraction} of the frames (at least one frame); 0 with no frames. */
	public double low(double fraction) {
		if (frames == 0) {
			return 0;
		}
		long[] sorted = Arrays.copyOf(frameNanos, frames);
		Arrays.sort(sorted);
		int n = Math.max(1, (int) Math.ceil(frames * fraction));
		double sum = 0;
		for (int i = frames - n; i < frames; i++) {
			sum += sorted[i];
		}
		double mean = sum / n;
		return mean <= 0 ? 0 : 1e9 / mean;
	}

	public double fps() {
		return spanNanos <= 0 ? 0 : frames * 1e9 / spanNanos;
	}

	public double avgFrameMs() {
		return frames == 0 ? 0 : spanNanos / 1e6 / frames;
	}

	/** Average milliseconds per frame spent in one phase. */
	public double waitMs(Phase phase) {
		return frames == 0 ? 0 : waitNanos[phase.ordinal()] / 1e6 / frames;
	}

	/** All render-thread wait per frame, each nanosecond once (the in-submit throttle is part of SUBMIT already). */
	public double totalWaitMs() {
		return waitMs(Phase.ACQUIRE) + waitMs(Phase.SUBMIT) + waitMs(Phase.PRESENT) + waitMs(Phase.THROTTLE_OTHER);
	}

	/** Share of the frame time the render thread spent in those calls, 0..1. */
	public double waitShare() {
		double frame = avgFrameMs();
		return frame <= 0 ? 0 : Math.min(1.0, totalWaitMs() / frame);
	}

	/** Frames that went through {@code present()} (not proof that each one reached the screen: see the doc). */
	public int presents() {
		return presents;
	}

	/** One log line body; the same text for a window and for the whole run. */
	public String line() {
		return String.format(java.util.Locale.ROOT,
				"frames=%d span=%.1fs fps=%.1f low1=%.1f low01=%.1f frame_ms=%.3f | wait_ms/frame acquire=%.3f submit=%.3f (throttle %.3f) present=%.3f throttle_other=%.3f total=%.3f (%.0f%% of frame) | present_calls=%d",
				frames, spanNanos / 1e9, fps(), low(0.01), low(0.001), avgFrameMs(),
				waitMs(Phase.ACQUIRE), waitMs(Phase.SUBMIT), waitMs(Phase.THROTTLE_IN_SUBMIT), waitMs(Phase.PRESENT),
				waitMs(Phase.THROTTLE_OTHER), totalWaitMs(), 100.0 * waitShare(), presents);
	}
}
