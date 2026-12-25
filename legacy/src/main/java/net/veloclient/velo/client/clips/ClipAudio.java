package net.veloclient.velo.client.clips;

import java.io.OutputStream;

/** Public door to the shared, package-private {@link AudioCapture} for the 1.8.9 recorder. */
public final class ClipAudio {

	public static final int RATE = AudioCapture.RATE;

	private final AudioCapture capture;

	private ClipAudio(AudioCapture capture) {
		this.capture = capture;
	}

	/** Desktop sound and/or the microphone; null when there is nothing to record. */
	public static ClipAudio open(boolean desktop, float desktopVolume, boolean mic, float micVolume) {
		AudioCapture capture = AudioCapture.open(desktop, desktopVolume, mic, micVolume);
		if (!capture.hasSources()) {
			capture.close();
			return null;
		}
		return new ClipAudio(capture);
	}

	/** Writes mixed PCM (s16le, 48 kHz, stereo) to {@code out} until {@link #close}. */
	public void start(OutputStream out) {
		capture.start(out);
	}

	/** System.nanoTime of the first sample. */
	public long startNanos() {
		return capture.startNanos;
	}

	public void close() {
		capture.close();
	}
}
