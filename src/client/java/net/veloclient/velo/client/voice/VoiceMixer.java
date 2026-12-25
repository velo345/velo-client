package net.veloclient.velo.client.voice;

/**
 * Playback gain with headroom. Volumes go up to 2 x 2 (output x per player); applied inside OpenAL that hard-clips the
 * peaks of a loud voice into harsh noise, so the gain is applied here and the signal is eased into full scale by a
 * soft knee instead. Also what the offline bench mixes with.
 */
final class VoiceMixer {

	/** Below this (of full scale) the signal passes untouched. */
	private static final float KNEE = 0.85f;

	private VoiceMixer() {
	}

	/** {@code pcm * gain}, limited when {@code limiter}, else hard-clipped. */
	static void apply(short[] pcm, int length, float gain, boolean limiter) {
		for (int i = 0; i < length; i++) {
			pcm[i] = (short) Math.round(soft(pcm[i] / 32768f * gain, limiter) * 32767f);
		}
	}

	/** One sample, -1..1 range after the limit. */
	static float soft(float x, boolean limiter) {
		float a = Math.abs(x);
		if (!limiter || a <= KNEE) {
			return Math.max(-1f, Math.min(1f, x));
		}
		float room = 1f - KNEE;
		float y = KNEE + room * (float) Math.tanh((a - KNEE) / room);
		return x < 0 ? -y : y;
	}
}
