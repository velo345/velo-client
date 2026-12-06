package net.veloclient.velo.client.voice.dsp;

/**
 * Second-order Butterworth high-pass for the microphone (48 kHz): takes out DC offset, desk rumble and the 50/60 Hz
 * mains hum that cheap microphones and USB ground loops add, before anything else sees the signal. Not thread-safe.
 */
public final class HighPass {

	private final float b0;
	private final float b1;
	private final float b2;
	private final float a1;
	private final float a2;
	private float z1;
	private float z2;

	public HighPass(float cutoffHz) {
		double w = 2 * Math.PI * cutoffHz / 48_000.0;
		double cos = Math.cos(w);
		double alpha = Math.sin(w) / (2 * Math.sqrt(0.5));
		double a0 = 1 + alpha;
		b0 = (float) ((1 + cos) / 2 / a0);
		b1 = (float) (-(1 + cos) / a0);
		b2 = b0;
		a1 = (float) (-2 * cos / a0);
		a2 = (float) ((1 - alpha) / a0);
	}

	public void process(float[] x, int length) {
		float s1 = z1;
		float s2 = z2;
		for (int i = 0; i < length; i++) {
			float in = x[i];
			float out = b0 * in + s1;
			s1 = b1 * in - a1 * out + s2;
			s2 = b2 * in - a2 * out;
			x[i] = out;
		}
		z1 = s1;
		z2 = s2;
	}

	public void reset() {
		z1 = 0;
		z2 = 0;
	}
}
