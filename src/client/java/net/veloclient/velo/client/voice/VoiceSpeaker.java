package net.veloclient.velo.client.voice;

import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusException;

import java.util.TreeMap;
import java.util.function.LongSupplier;

/**
 * One remote party member's incoming stream: a small jitter buffer ordered by sequence number, the Opus decoder, and
 * packet-loss concealment (a missing frame between two received ones is filled by the decoder's PLC, or by Opus
 * in-band FEC from the next packet). The network thread {@link #offer}s, the playback thread pulls {@link #next}.
 */
final class VoiceSpeaker {

	/** Frames buffered before playback starts (40 ms) - or the first frame once it waited this long. */
	private static final int PREBUFFER = 2;
	private static final long PREBUFFER_WAIT_NANOS = 60_000_000L;
	/** More than this many frames waiting = we fell behind: skip ahead. */
	private static final int MAX_BUFFERED = 12;
	private static final int MAX_CONCEALED = 4;
	private static final long IDLE_RESET_NANOS = 250_000_000L;
	/** A missing frame with later ones already here is only concealed once it is this overdue: UDP reorders, and a late real frame beats an invented one. */
	private static final long HOLE_GRACE_NANOS = 40_000_000L;
	private static final int HOLE_GRACE_AHEAD = 4;

	final String uuid;
	private final LongSupplier clock;
	/** Counters for the offline bench: frames the decoder had to invent, frames skipped to catch up, late packets dropped. */
	volatile int statConcealed;
	volatile int statSkipped;
	volatile int statLate;
	/** Sequence number of the frame the last {@link #next} produced (bench: places it on the source timeline). */
	volatile int lastSeq;
	private final TreeMap<Integer, byte[]> packets = new TreeMap<>();
	private OpusDecoder decoder;
	private boolean playing;
	private int expected;
	private int concealed;
	private long firstWaitNanos;
	private long holeSince;
	volatile long lastPacketNanos;
	volatile boolean launcher;
	private volatile boolean ended;
	/** Smoothed loudness 0..1 of what was last decoded (indicator glow). */
	volatile float level;
	volatile long lastHeardNanos;

	VoiceSpeaker(String uuid) {
		this(uuid, System::nanoTime);
	}

	/** The bench drives a virtual clock. */
	VoiceSpeaker(String uuid, LongSupplier clock) {
		this.uuid = uuid;
		this.clock = clock;
	}

	synchronized void offer(int seq, byte[] opus, boolean end, boolean fromLauncher) {
		lastPacketNanos = clock.getAsLong();
		launcher = fromLauncher;
		if (end) {
			ended = true;
		}
		if (opus.length == 0) {
			return;
		}
		ended = false;
		if (playing && seq - expected < 0) {
			statLate++;
			return; // too late
		}
		if (packets.size() < 64) {
			packets.put(seq, opus);
		}
	}

	/** The next 20 ms of audio (960 samples into {@code out}), or false when there's nothing to play right now. */
	synchronized boolean next(short[] out) {
		long now = clock.getAsLong();
		if (!playing) {
			if (packets.isEmpty()) {
				return false;
			}
			if (packets.size() < PREBUFFER) {
				if (firstWaitNanos == 0) {
					firstWaitNanos = now;
				}
				if (now - firstWaitNanos < PREBUFFER_WAIT_NANOS && !ended) {
					return false;
				}
			}
			playing = true;
			firstWaitNanos = 0;
			expected = packets.firstKey();
			concealed = 0;
		}
		while (packets.size() > MAX_BUFFERED) {
			packets.pollFirstEntry();
			statSkipped++;
			expected = packets.firstKey();
		}
		byte[] opus = packets.remove(expected);
		if (opus != null) {
			holeSince = 0;
			concealed = 0;
			lastSeq = expected;
			expected++;
			return decode(opus, out, false);
		}
		if (packets.isEmpty()) {
			if (ended || now - lastPacketNanos > IDLE_RESET_NANOS) {
				playing = false;
				holeSince = 0;
				level *= 0.5f;
			}
			return false;
		}
		// a gap: give the packet a moment to turn up (unless a lot has piled up behind it), then conceal it
		// (FEC from the following packet when it's the very next one)
		if (holeSince == 0) {
			holeSince = now;
		}
		if (now - holeSince < HOLE_GRACE_NANOS && packets.size() < HOLE_GRACE_AHEAD) {
			return false;
		}
		if (concealed >= MAX_CONCEALED) {
			expected = packets.firstKey();
			concealed = 0;
			byte[] resume = packets.remove(expected);
			lastSeq = expected;
			expected++;
			return decode(resume, out, false);
		}
		concealed++;
		statConcealed++;
		byte[] following = packets.get(expected + 1);
		lastSeq = expected;
		expected++;
		return following != null ? decode(following, out, true) : decode(null, out, false);
	}

	private boolean decode(byte[] opus, short[] out, boolean fec) {
		try {
			if (decoder == null) {
				decoder = new OpusDecoder(AudioIo.RATE, 1);
			}
			int n = opus == null ? decoder.decode(null, 0, 0, out, 0, out.length, false)
					: decoder.decode(opus, 0, opus.length, out, 0, out.length, fec);
			for (int i = Math.max(0, n); i < out.length; i++) {
				out[i] = 0;
			}
		} catch (OpusException | RuntimeException e) {
			java.util.Arrays.fill(out, (short) 0);
			decoder = null;
			return true;
		}
		double sum = 0;
		for (short s : out) {
			sum += (double) s * s;
		}
		float rms = (float) Math.sqrt(sum / out.length) / 32768f;
		float l = Math.min(1f, rms * 6f);
		level = Math.max(l, level * 0.8f);
		if (l > 0.02f) {
			lastHeardNanos = clock.getAsLong();
		}
		return true;
	}

	synchronized boolean idle(long now, long nanos) {
		return packets.isEmpty() && now - lastPacketNanos > nanos;
	}
}
