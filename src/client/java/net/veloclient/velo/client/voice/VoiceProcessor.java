package net.veloclient.velo.client.voice;

import net.veloclient.velo.client.voice.dsp.EchoCanceller;
import net.veloclient.velo.client.voice.dsp.HighPass;
import net.veloclient.velo.client.voice.dsp.NoiseSuppressor;

/**
 * The microphone chain for one 20 ms frame (960 samples, 48 kHz mono): input volume, a 90 Hz high-pass (DC offset,
 * rumble, mains hum), echo cancellation against what the speakers play, noise suppression, then the voice activity
 * decision (fixed threshold or automatic: the room noise floor + 10 dB, found as the quietest frame of the last two
 * seconds) with a 300 ms hangover so word endings aren't cut and a 5 ms fade-in when the gate opens. Runs on the
 * capture thread.
 */
public final class VoiceProcessor {

	public static final int FRAME = 960;
	private static final int HANGOVER_FRAMES = 15;
	/** The noise floor is the quietest frame of this many (2 s). */
	private static final int FLOOR_WINDOW = 100;
	/** Frames to listen to the room before the first one can open the gate (the floor needs something to measure). */
	private static final int SETTLE_FRAMES = 6;
	private static final int FADE_IN = 240;

	private final EchoCanceller.FarEnd farEnd;
	private final EchoCanceller echo = new EchoCanceller();
	private final NoiseSuppressor noise = new NoiseSuppressor();
	private final float[] work = new float[FRAME];
	private final float[] far = new float[FRAME];
	private final HighPass highPass = new HighPass(90f);
	private final float[] levels = new float[FLOOR_WINDOW];
	private int levelCount;
	private float floorDb = -60f;
	private int hangover;
	private boolean open;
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
		if (config.highPass) {
			highPass.process(work, FRAME);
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
		// noise floor: the quietest frame of the last two seconds (speech never lasts that long without a dip)
		levels[levelCount % FLOOR_WINDOW] = db;
		levelCount++;
		float min = db;
		for (int i = 0, n = Math.min(levelCount, FLOOR_WINDOW); i < n; i++) {
			min = Math.min(min, levels[i]);
		}
		floorDb = min;
		float auto = Math.max(-62f, Math.min(-22f, floorDb + 10f));
		autoThreshold = auto;
		float threshold = config.autoSensitivity ? auto : config.threshold;
		boolean was = open;
		if (levelCount > SETTLE_FRAMES && db >= (was ? threshold - 3f : threshold)) {
			hangover = HANGOVER_FRAMES;
			open = true;
		} else if (hangover > 0) {
			hangover--;
		} else {
			open = false;
		}
		if (open && !was && !config.pushToTalk) {
			// a gate that opens mid-wave clicks: ramp the first 5 ms in
			for (int i = 0; i < FADE_IN; i++) {
				pcm[i] = (short) Math.round(pcm[i] * (float) i / FADE_IN);
			}
		}
		return open;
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
		highPass.reset();
		if (farEnd != null) {
			farEnd.clear();
		}
		hangover = 0;
		open = false;
		levelCount = 0;
	}
}
