package net.veloclient.velo.client.voice.dsp;

/**
 * Pure-Java acoustic echo cancellation: a partitioned-block frequency-domain NLMS filter (overlap-save, 480-sample
 * blocks, 1024 FFT, 26 partitions = ~260 ms of echo path) that learns how the party's voices, played by our own
 * output, come back into the microphone and subtracts them. The far-end reference is exactly what playback queued
 * ({@link FarEnd}). Step size shrinks while the near end talks (double talk) and the filter resets if it diverges.
 * Not thread-safe; one per capture stream.
 */
public final class EchoCanceller {

	public static final int BLOCK = 480;
	private static final int M = 1024;
	private static final int P = 26;
	private static final float MU = 0.35f;
	private static final int DIVERGED_RESET = 6;

	private final Fft fft = new Fft(M);
	private final float[] xbuf = new float[M];
	private final float[][] xre = new float[P][M];
	private final float[][] xim = new float[P][M];
	private final float[][] wre = new float[P][M];
	private final float[][] wim = new float[P][M];
	private final float[] power = new float[M];
	private final float[] yre = new float[M];
	private final float[] yim = new float[M];
	private final float[] ere = new float[M];
	private final float[] eim = new float[M];
	private int head;
	private int constrain;
	private int divergedRun;
	/** Echo return loss enhancement of the last block, dB (for the settings screen / tests). */
	private float erle;

	/** Removes the echo of {@code far} from {@code mic} (both {@link #BLOCK} samples at {@code offset}), in place. */
	public void process(float[] mic, int micOffset, float[] far, int farOffset) {
		System.arraycopy(xbuf, BLOCK, xbuf, 0, M - BLOCK);
		System.arraycopy(far, farOffset, xbuf, M - BLOCK, BLOCK);
		float farEnergy = 0;
		for (int i = 0; i < BLOCK; i++) {
			farEnergy += far[farOffset + i] * far[farOffset + i];
		}
		head = (head + P - 1) % P;
		float[] r = xre[head];
		float[] im = xim[head];
		System.arraycopy(xbuf, 0, r, 0, M);
		java.util.Arrays.fill(im, 0);
		fft.transform(r, im, false);

		java.util.Arrays.fill(yre, 0);
		java.util.Arrays.fill(yim, 0);
		java.util.Arrays.fill(power, 1e-6f);
		for (int p = 0; p < P; p++) {
			int idx = (head + p) % P;
			float[] ar = xre[idx];
			float[] ai = xim[idx];
			float[] br = wre[p];
			float[] bi = wim[p];
			for (int k = 0; k < M; k++) {
				yre[k] += ar[k] * br[k] - ai[k] * bi[k];
				yim[k] += ar[k] * bi[k] + ai[k] * br[k];
				power[k] += ar[k] * ar[k] + ai[k] * ai[k];
			}
		}
		fft.transform(yre, yim, true);
		float scale = 1f / M;
		float micEnergy = 0;
		float echoEnergy = 0;
		float errEnergy = 0;
		java.util.Arrays.fill(ere, 0);
		java.util.Arrays.fill(eim, 0);
		for (int i = 0; i < BLOCK; i++) {
			float y = yre[M - BLOCK + i] * scale;
			float d = mic[micOffset + i];
			float e = d - y;
			micEnergy += d * d;
			echoEnergy += y * y;
			errEnergy += e * e;
			ere[M - BLOCK + i] = e;
		}
		boolean diverged = errEnergy > micEnergy * 4 && micEnergy > 1e-6f;
		if (diverged) {
			// the estimate makes things worse: let the mic through untouched and keep learning from the error; only a run
			// of these blocks (not the first loud far-end onset against a quiet room) throws the filter away
			if (++divergedRun >= DIVERGED_RESET) {
				reset();
				divergedRun = 0;
				erle = 0;
				return;
			}
			erle = 0;
		} else {
			divergedRun = 0;
			for (int i = 0; i < BLOCK; i++) {
				mic[micOffset + i] = ere[M - BLOCK + i];
			}
		}
		if (!diverged) {
			erle = (float) (10 * Math.log10((micEnergy + 1e-9) / (errEnergy + 1e-9)));
		}
		if (farEnergy < 1e-5f) {
			return;
		}
		// double talk: the more the error exceeds the predicted echo, the slower it learns
		float rate = MU * Math.max(0.03f, Math.min(1f, Math.max(echoEnergy, farEnergy * 0.05f) / (errEnergy + 1e-9f)));
		fft.transform(ere, eim, false);
		for (int p = 0; p < P; p++) {
			int idx = (head + p) % P;
			float[] ar = xre[idx];
			float[] ai = xim[idx];
			float[] br = wre[p];
			float[] bi = wim[p];
			for (int k = 0; k < M; k++) {
				float g = rate / power[k];
				// conj(X) * E
				br[k] += g * (ar[k] * ere[k] + ai[k] * eim[k]);
				bi[k] += g * (ar[k] * eim[k] - ai[k] * ere[k]);
			}
		}
		// gradient constraint, one partition per block (keeps the cost flat)
		int p = constrain;
		constrain = (constrain + 1) % P;
		float[] br = wre[p];
		float[] bi = wim[p];
		fft.transform(br, bi, true);
		for (int i = 0; i < M; i++) {
			if (i >= BLOCK) {
				br[i] = 0;
				bi[i] = 0;
			} else {
				br[i] *= scale;
				bi[i] = 0;
			}
		}
		fft.transform(br, bi, false);
	}

	public void reset() {
		for (int p = 0; p < P; p++) {
			java.util.Arrays.fill(wre[p], 0);
			java.util.Arrays.fill(wim[p], 0);
		}
	}

	public float erle() {
		return erle;
	}

	/**
	 * What the speakers play, on a sample clock: playback writes each frame at the time it will be heard, capture
	 * reads the block it just recorded; slots are cleared once read, so silence reads as zeros. Thread-safe.
	 */
	public static final class FarEnd {
		private static final int SIZE = 1 << 17;
		private final float[] ring = new float[SIZE];
		private final long origin = System.nanoTime();
		private long readUpTo = -1;
		/** Wall clock of the last read: while the microphone isn't being read (muted, no mic) nothing is kept. */
		private long lastReadWall;

		/** Forget everything (the microphone just (re)opened). */
		public synchronized void clear() {
			java.util.Arrays.fill(ring, 0f);
			readUpTo = -1;
			lastReadWall = 0;
		}

		private long index(long nanos) {
			return (nanos - origin) * 48 / 1_000_000;
		}

		public synchronized void write(long playNanos, float[] pcm, int length, float gain) {
			if (System.nanoTime() - lastReadWall > 1_500_000_000L) {
				return; // nobody reads: the ring would pile up copies of old speech on itself and feed junk to the filter later
			}
			long start = index(playNanos);
			for (int i = 0; i < length; i++) {
				long at = start + i;
				if (at <= readUpTo) {
					continue;
				}
				ring[(int) (at & (SIZE - 1))] += pcm[i] * gain;
			}
		}

		public synchronized void read(long recordedNanos, float[] out, int offset, int length) {
			lastReadWall = System.nanoTime();
			long start = index(recordedNanos);
			for (int i = 0; i < length; i++) {
				long at = start + i;
				int slot = (int) (at & (SIZE - 1));
				out[offset + i] = ring[slot];
			}
			// clear everything up to the end of this block (incl. anything skipped since the last read)
			long from = Math.max(readUpTo + 1, start + length - SIZE / 2);
			for (long at = from; at < start + length; at++) {
				ring[(int) (at & (SIZE - 1))] = 0;
			}
			readUpTo = Math.max(readUpTo, start + length - 1);
		}
	}
}
