package net.veloclient.velo.client.voice;

import net.veloclient.velo.client.voice.dsp.EchoCanceller;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.openal.ALCapabilities;
import org.lwjgl.openal.EXTThreadLocalContext;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plays the party: one OpenAL streaming source per speaker on Velo's own device/context (current only on this
 * thread), kept ~60 ms ahead. In 3D a speaker sits where their player is, relative to the camera, fading out
 * linearly to {@link VoiceConfig#range}; a speaker whose player isn't in your world (other server/world, or talking
 * from the launcher in 3D) is silent - except launcher speakers, who are always heard flat (2D). Everything queued is
 * also written to the echo canceller's far-end reference at the time it will be heard.
 *
 * <p>Offline harness: {@code -Dvelo.voice.testOutput=<file.wav>} mixes into memory instead of OpenAL.
 */
final class VoicePlayback {

	private static final int TARGET_QUEUED = 3;
	private static final int BUFFERS = 8;

	/** Where a speaker is relative to the listener's head (x right, y up, z towards the back), or null when unknown. */
	interface Positions {
		float[] relative(String uuid);
	}

	private final Map<String, VoiceSpeaker> speakers = new ConcurrentHashMap<>();
	private final Map<String, Source> sources = new ConcurrentHashMap<>();
	private final EchoCanceller.FarEnd farEnd;
	private volatile Positions positions = uuid -> null;
	private volatile boolean running;
	private volatile String device;
	private volatile String failure;
	private Thread thread;
	private final Path testOutput;
	private short[] recording;
	private int recorded;

	private static final class Source {
		int id;
		final ArrayDeque<Integer> free = new ArrayDeque<>();
		int queued;
	}

	VoicePlayback(EchoCanceller.FarEnd farEnd) {
		this.farEnd = farEnd;
		String out = System.getProperty("velo.voice.testOutput");
		this.testOutput = out == null || out.isBlank() ? null : Path.of(out);
	}

	void setPositions(Positions positions) {
		this.positions = positions == null ? uuid -> null : positions;
	}

	VoiceSpeaker speaker(String uuid) {
		return speakers.computeIfAbsent(uuid, VoiceSpeaker::new);
	}

	VoiceSpeaker existing(String uuid) {
		return speakers.get(uuid);
	}

	Map<String, VoiceSpeaker> speakers() {
		return speakers;
	}

	String failure() {
		return failure;
	}

	synchronized void start(String outputDevice) {
		if (running) {
			return;
		}
		running = true;
		device = outputDevice;
		thread = Thread.ofPlatform().daemon().name("velo-voice-play").start(this::run);
	}

	synchronized void stop() {
		running = false;
		Thread t = thread;
		thread = null;
		if (t != null) {
			try {
				t.join(1000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/** Device change: reopen on the new device. */
	void restart(String outputDevice) {
		stop();
		start(outputDevice);
	}

	private void run() {
		if (testOutput != null) {
			runRecording();
			return;
		}
		long dev = 0;
		long ctx = 0;
		try {
			if (!AudioIo.ensureAlc()) {
				failure = "No audio system";
				return;
			}
			String resolved = AudioIo.resolve(device, AudioIo.outputDevices());
			String name = resolved.isEmpty() ? null : resolved;
			dev = ALC10.alcOpenDevice(name);
			if (dev == 0 && name != null) {
				dev = ALC10.alcOpenDevice((CharSequence) null);
			}
			if (dev == 0) {
				failure = "No output device";
				return;
			}
			ALCCapabilities alcCaps = ALC.createCapabilities(dev);
			if (!alcCaps.ALC_EXT_thread_local_context) {
				failure = "Audio driver without thread contexts";
				return;
			}
			ctx = ALC10.alcCreateContext(dev, (int[]) null);
			if (ctx == 0 || !EXTThreadLocalContext.alcSetThreadContext(ctx)) {
				failure = "Couldn't open audio output";
				return;
			}
			ALCapabilities caps = AL.createCapabilities(alcCaps);
			AL.setCurrentThread(caps);
			AL10.alDistanceModel(AL11.AL_LINEAR_DISTANCE_CLAMPED);
			failure = null;
			short[] pcm = new short[VoiceProcessor.FRAME];
			float[] ref = new float[VoiceProcessor.FRAME];
			while (running) {
				long now = System.nanoTime();
				VoiceConfig config = VoiceConfig.get();
				for (VoiceSpeaker speaker : speakers.values()) {
					pump(speaker, config, pcm, ref, now);
				}
				cleanup(now);
				sleep(5);
			}
		} catch (Throwable t) {
			failure = "Audio output failed: " + t.getClass().getSimpleName();
			VoiceChat.LOG.warn("Velo voice: playback stopped", t);
		} finally {
			for (Source s : sources.values()) {
				release(s);
			}
			sources.clear();
			try {
				if (ctx != 0) {
					EXTThreadLocalContext.alcSetThreadContext(0L);
					ALC10.alcDestroyContext(ctx);
				}
				if (dev != 0) {
					ALC10.alcCloseDevice(dev);
				}
				AL.setCurrentThread(null);
			} catch (Throwable ignored) {
				// shutting down anyway
			}
		}
	}

	private void pump(VoiceSpeaker speaker, VoiceConfig config, short[] pcm, float[] ref, long now) {
		Source source = sources.get(speaker.uuid);
		if (source == null) {
			source = new Source();
			source.id = AL10.alGenSources();
			int[] ids = new int[BUFFERS];
			AL10.alGenBuffers(ids);
			for (int id : ids) {
				source.free.add(id);
			}
			AL10.alSourcef(source.id, AL10.AL_MAX_GAIN, 4f);
			sources.put(speaker.uuid, source);
		}
		int processed = AL10.alGetSourcei(source.id, AL10.AL_BUFFERS_PROCESSED);
		while (processed-- > 0) {
			source.free.add(AL10.alSourceUnqueueBuffers(source.id));
			source.queued--;
		}
		float gain = gainOf(speaker.uuid, config);
		float[] rel = place(speaker, config);
		float distanceGain = 1f;
		if (rel == null) {
			AL10.alSourcei(source.id, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
			AL10.alSource3f(source.id, AL10.AL_POSITION, 0f, 0f, 0f);
		} else if (rel.length == 0) {
			distanceGain = 0f; // 3D and not in this world: silent
		} else {
			AL10.alSourcei(source.id, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
			AL10.alSource3f(source.id, AL10.AL_POSITION, rel[0], rel[1], rel[2]);
			AL10.alSourcef(source.id, AL10.AL_REFERENCE_DISTANCE, 3f);
			AL10.alSourcef(source.id, AL10.AL_MAX_DISTANCE, Math.max(4f, config.range));
			AL10.alSourcef(source.id, AL10.AL_ROLLOFF_FACTOR, 1f);
			distanceGain = linear(rel, config.range);
		}
		// the volume is applied (and limited) on the samples; OpenAL only does the distance fade
		AL10.alSourcef(source.id, AL10.AL_GAIN, rel != null && rel.length == 0 ? 0f : 1f);
		if (rel == null) {
			AL10.alSourcef(source.id, AL10.AL_ROLLOFF_FACTOR, 0f);
		}
		while (source.queued < TARGET_QUEUED && !source.free.isEmpty() && speaker.next(pcm)) {
			int buffer = source.free.poll();
			float total = gain * distanceGain;
			if (total > 0.001f && farEnd != null) {
				for (int i = 0; i < pcm.length; i++) {
					ref[i] = pcm[i] / 32768f;
				}
			}
			VoiceMixer.apply(pcm, pcm.length, gain, config.limiter);
			AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, pcm, AudioIo.RATE);
			// when this frame will be heard: after what's still queued ahead of it
			int offset = AL10.alGetSourcei(source.id, AL11.AL_SAMPLE_OFFSET);
			long ahead = Math.max(0, (long) source.queued * VoiceProcessor.FRAME - offset);
			AL10.alSourceQueueBuffers(source.id, buffer);
			source.queued++;
			if (total > 0.001f && farEnd != null) {
				farEnd.write(now + ahead * 1_000_000_000L / AudioIo.RATE, ref, pcm.length, total);
			}
		}
		if (source.queued > 0 && AL10.alGetSourcei(source.id, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
			AL10.alSourcePlay(source.id);
		}
	}

	/** null = play flat (2D); empty array = silent (3D, not here); else the position relative to the head. */
	private float[] place(VoiceSpeaker speaker, VoiceConfig config) {
		if (!config.proximity || speaker.launcher || "self".equals(speaker.uuid)) {
			return null;
		}
		float[] rel = positions.relative(speaker.uuid);
		return rel == null ? new float[0] : rel;
	}

	static float linear(float[] rel, float range) {
		float d = (float) Math.sqrt(rel[0] * rel[0] + rel[1] * rel[1] + rel[2] * rel[2]);
		float max = Math.max(4f, range);
		if (d <= 3f) {
			return 1f;
		}
		return Math.max(0f, 1f - (d - 3f) / (max - 3f));
	}

	static float gainOf(String uuid, VoiceConfig config) {
		if (config.deafened || config.locallyMuted(uuid)) {
			return 0f;
		}
		return Math.max(0f, Math.min(2f, config.outputVolume)) * Math.max(0f, Math.min(2f, config.volumeOf(uuid)));
	}

	private void cleanup(long now) {
		for (Map.Entry<String, VoiceSpeaker> e : speakers.entrySet()) {
			if (e.getValue().idle(now, 30_000_000_000L)) {
				speakers.remove(e.getKey());
				Source s = sources.remove(e.getKey());
				if (s != null) {
					release(s);
				}
			}
		}
	}

	private static void release(Source s) {
		try {
			AL10.alSourceStop(s.id);
			int processed = AL10.alGetSourcei(s.id, AL10.AL_BUFFERS_QUEUED);
			while (processed-- > 0) {
				s.free.add(AL10.alSourceUnqueueBuffers(s.id));
			}
			AL10.alDeleteSources(s.id);
			for (int b : s.free) {
				AL10.alDeleteBuffers(b);
			}
		} catch (Throwable ignored) {
			// context already gone
		}
	}

	/** Offline harness: a 20 ms clock mixing every speaker into one recording. */
	private void runRecording() {
		recording = new short[AudioIo.RATE * 120];
		short[] pcm = new short[VoiceProcessor.FRAME];
		long next = System.nanoTime();
		while (running) {
			VoiceConfig config = VoiceConfig.get();
			float[] mix = new float[VoiceProcessor.FRAME];
			for (VoiceSpeaker speaker : speakers.values()) {
				if (speaker.next(pcm)) {
					float g = gainOf(speaker.uuid, config);
					float[] rel = place(speaker, config);
					if (rel != null) {
						g *= rel.length == 0 ? 0f : linear(rel, config.range);
					}
					for (int i = 0; i < pcm.length; i++) {
						mix[i] += pcm[i] / 32768f * g;
					}
				}
			}
			for (int i = 0; i < mix.length && recorded < recording.length; i++) {
				recording[recorded++] = (short) Math.round(VoiceMixer.soft(mix[i], config.limiter) * 32767f);
			}
			next += 20_000_000L;
			long wait = next - System.nanoTime();
			if (wait > 0) {
				sleep(wait / 1_000_000L);
			}
		}
		try {
			AudioIo.writeWav(testOutput, recording, recorded);
		} catch (java.io.IOException e) {
			failure = "Couldn't write " + testOutput;
		}
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(Math.max(1, millis));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
