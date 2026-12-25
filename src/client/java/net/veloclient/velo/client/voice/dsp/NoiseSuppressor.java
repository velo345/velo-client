package net.veloclient.velo.client.voice.dsp;

/**
 * Pure-Java noise suppression for 48 kHz mono voice: STFT (960-sample sqrt-Hann windows, 480 hop, 1024 FFT), a
 * minimum-tracking noise estimate and a decision-directed Wiener gain with a floor (fans, keyboards and hum drop by up
 * to ~18 dB while speech stays natural). Adds one hop (10 ms) of latency. Not thread-safe; one per capture stream.
 */
public final class NoiseSuppressor {

	public static final int HOP = 480;
	private static final int WIN = 960;
	private static final int N = 1024;
	private static final int BINS = N / 2 + 1;
	private static final float FLOOR = 0.12f;
	private static final float RISE = 1.004f;

	private final Fft fft = new Fft(N);
	private final float[] window = new float[WIN];
	private final float[] in = new float[WIN];
	private final float[] overlap = new float[HOP];
	private final float[] re = new float[N];
	private final float[] im = new float[N];
	private final float[] smooth = new float[BINS];
	private final float[] noise = new float[BINS];
	private final float[] gainPrev = new float[BINS];
	private final float[] gammaPrev = new float[BINS];
	private int frames;

	public NoiseSuppressor() {
		for (int i = 0; i < WIN; i++) {
			window[i] = (float) Math.sqrt(0.5 - 0.5 * Math.cos(2 * Math.PI * i / WIN));
		}
		java.util.Arrays.fill(gainPrev, 1f);
		java.util.Arrays.fill(gammaPrev, 1f);
	}

	/** Processes {@code length} (a multiple of 480) samples in place, values in -1..1. */
	public void process(float[] samples, int offset, int length) {
		for (int at = offset; at < offset + length; at += HOP) {
			hop(samples, at);
		}
	}

	private void hop(float[] samples, int at) {
		System.arraycopy(in, HOP, in, 0, HOP);
		System.arraycopy(samples, at, in, HOP, HOP);
		for (int i = 0; i < WIN; i++) {
			re[i] = in[i] * window[i];
			im[i] = 0;
		}
		for (int i = WIN; i < N; i++) {
			re[i] = 0;
			im[i] = 0;
		}
		fft.transform(re, im, false);
		frames++;
		for (int k = 0; k < BINS; k++) {
			float p = re[k] * re[k] + im[k] * im[k];
			smooth[k] = frames == 1 ? p : 0.7f * smooth[k] + 0.3f * p;
			if (frames <= 5) {
				noise[k] = frames == 1 ? smooth[k] : Math.min(noise[k], smooth[k]) * 0.5f + smooth[k] * 0.5f;
			} else if (smooth[k] < noise[k]) {
				noise[k] = 0.8f * noise[k] + 0.2f * smooth[k];
			} else {
				noise[k] = Math.min(noise[k] * RISE + 1e-12f, smooth[k]);
			}
			float n = noise[k] * 1.6f + 1e-10f;
			float gamma = p / n;
			float xi = 0.98f * gainPrev[k] * gainPrev[k] * gammaPrev[k] + 0.02f * Math.max(gamma - 1f, 0f);
			float g = xi / (1f + xi);
			if (g < FLOOR) {
				g = FLOOR;
			}
			gainPrev[k] = g;
			gammaPrev[k] = Math.min(gamma, 1000f);
			re[k] *= g;
			im[k] *= g;
			if (k > 0 && k < N / 2) {
				re[N - k] = re[k];
				im[N - k] = -im[k];
			}
		}
		fft.transform(re, im, true);
		float scale = 1f / N;
		for (int i = 0; i < HOP; i++) {
			samples[at + i] = overlap[i] + re[i] * scale * window[i];
			overlap[i] = re[HOP + i] * scale * window[HOP + i];
		}
	}
}
