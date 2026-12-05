package net.veloclient.velo.client.voice;

import net.veloclient.velo.client.voice.dsp.EchoCanceller;
import net.veloclient.velo.client.voice.dsp.NoiseSuppressor;

/**
 * The microphone chain for one 20 ms frame (960 samples, 48 kHz mono): input volume, echo cancellation against what
 * the speakers play, noise suppression, then the voice activity decision (fixed threshold or automatic: the tracked
 * noise floor + 10 dB) with a 300 ms hangover so word endings aren't cut. Runs on the capture thread.
 */
public final class VoiceProcessor {

	public static final int FRAME = 960;
	private static final int HANGOVER_FRAMES = 15;

	private final EchoCanceller.FarEnd farEnd;
	private final EchoCanceller echo = new EchoCanceller();
	private final NoiseSuppressor noise = new NoiseSuppressor();
	private final float[] work = new float[FRAME];
	private final float[] far = new float[FRAME];
	private float floorDb = -60f;
	private int hangover;
	private volatile float levelDb = -100f;
	private volatile float autoThreshold = -45f;

	public VoiceProcessor(EchoCanceller.FarEnd farEnd) {
		this.farEnd = farEnd;
	}

	/**
	 * Processes {@code pcm} in place. {@code recordedNanos}: when the frame's first sample hit the microphone.
	 * Returns whether voice activity says to send it (push to talk decides elsewhere).
	 */
	public boolean process(short[] pcm, long recordedNanos, VoiceConfig config) {
		float gain = Math.max(0f, Math.min(2f, config.inputVolume));
		for (int i = 0; i < FRAME; i++) {
			work[i] = pcm[i] / 32768f * gain;
		}
		if (config.echoCancellation && farEnd != null) {
			farEnd.read(recordedNanos, far, 0, FRAME);
			echo.process(work, 0, far, 0);
			echo.process(work, EchoCanceller.BLOCK, far, EchoCanceller.BLOCK);
		}
		if (config.noiseSuppression) {
			noise.process(work, 0, FRAME);
		}
		double sum = 0;
		for (int i = 0; i < FRAME; i++) {
			float v = Math.max(-1f, Math.min(1f, work[i]));
			sum += v * v;
			pcm[i] = (short) Math.round(v * 32767f);
		}
		float db = (float) (10 * Math.log10(sum / FRAME + 1e-10));
		levelDb = db;
		// noise floor: follows quiet frames down quickly, creeps up slowly through speech
		if (db < floorDb) {
			floorDb = floorDb * 0.7f + db * 0.3f;
		} else {
			floorDb = Math.min(db, floorDb + 0.04f);
		}
		float threshold = config.autoSensitivity ? Math.max(-62f, Math.min(-22f, floorDb + 10f)) : config.threshold;
		autoThreshold = Math.max(-62f, Math.min(-22f, floorDb + 10f));
		if (db >= threshold) {
			hangover = HANGOVER_FRAMES;
			return true;
		}
		if (hangover > 0) {
			hangover--;
			return true;
		}
		return false;
	}

	/** Loudness of the last processed frame, dBFS (the settings meter). */
	public float levelDb() {
		return levelDb;
	}

	/** Where automatic sensitivity currently puts the threshold, dBFS. */
	public float autoThresholdDb() {
		return autoThreshold;
	}

	public float echoReductionDb() {
		return echo.erle();
	}

	/** After a device change or a pause: forget the adapted echo path. */
	public void reset() {
		echo.reset();
		hangover = 0;
	}
}
