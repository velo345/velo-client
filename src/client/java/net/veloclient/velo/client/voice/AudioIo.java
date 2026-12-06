package net.veloclient.velo.client.voice;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;
import org.lwjgl.openal.EnumerateAllExt;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Audio devices for party voice. Capture goes through OpenAL's capture API (no context needed); playback opens its
 * own OpenAL device + context made current only on the voice playback thread ({@code ALC_EXT_thread_local_context}),
 * so Minecraft's sound engine, its device and its context are never touched.
 */
public final class AudioIo {

	public static final int RATE = 48_000;

	private AudioIo() {
	}

	/** Makes sure LWJGL's ALC is loaded (it is once Minecraft's sound engine started; the offline harness needs this). */
	static synchronized boolean ensureAlc() {
		try {
			ALC.getFunctionProvider();
			return true;
		} catch (IllegalStateException notYet) {
			try {
				ALC.create();
				return true;
			} catch (Throwable t) {
				return false;
			}
		} catch (Throwable t) {
			return false;
		}
	}

	private static volatile List<String> cachedInputs;
	private static volatile List<String> cachedOutputs;
	private static volatile long cachedAt;

	/** Device lists for the settings screen, re-read every 3 seconds (enumerating is slow on some drivers). */
	public static List<String> cachedInputDevices() {
		refreshCache();
		return cachedInputs;
	}

	public static List<String> cachedOutputDevices() {
		refreshCache();
		return cachedOutputs;
	}

	private static void refreshCache() {
		long now = System.currentTimeMillis();
		if (cachedInputs == null || now - cachedAt > 3000) {
			cachedAt = now;
			cachedInputs = inputDevices();
			cachedOutputs = outputDevices();
		}
	}

	public static List<String> inputDevices() {
		if (!ensureAlc()) {
			return List.of();
		}
		try {
			List<String> list = ALUtil.getStringList(0L, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
			return list == null ? List.of() : List.copyOf(list);
		} catch (Throwable t) {
			return List.of();
		}
	}

	public static List<String> outputDevices() {
		if (!ensureAlc()) {
			return List.of();
		}
		try {
			List<String> list = ALC10.alcIsExtensionPresent(0L, "ALC_ENUMERATE_ALL_EXT")
					? ALUtil.getStringList(0L, EnumerateAllExt.ALC_ALL_DEVICES_SPECIFIER)
					: ALUtil.getStringList(0L, ALC10.ALC_DEVICE_SPECIFIER);
			return list == null ? List.of() : List.copyOf(list);
		} catch (Throwable t) {
			return List.of();
		}
	}

	/**
	 * The device from {@code available} that a saved name means, or "" for the system default. Names come from two
	 * audio APIs (OpenAL's "OpenAL Soft on Headset (USB)" here, cpal's plain "Headset (USB)" in the launcher's settings),
	 * so the match is loose: exact, then without the prefix and case, then one contains the other.
	 */
	public static String resolve(String wanted, List<String> available) {
		if (wanted == null || wanted.isBlank()) {
			return "";
		}
		if (available.contains(wanted)) {
			return wanted;
		}
		String w = displayName(wanted).trim().toLowerCase(java.util.Locale.ROOT);
		for (String d : available) {
			if (displayName(d).trim().toLowerCase(java.util.Locale.ROOT).equals(w)) {
				return d;
			}
		}
		for (String d : available) {
			String n = displayName(d).trim().toLowerCase(java.util.Locale.ROOT);
			if (!n.isEmpty() && (n.contains(w) || w.contains(n))) {
				return d;
			}
		}
		return "";
	}

	/** "OpenAL Soft on Headset (USB)" -> "Headset (USB)". */
	public static String displayName(String device) {
		if (device == null || device.isEmpty()) {
			return "System default";
		}
		return device.startsWith("OpenAL Soft on ") ? device.substring("OpenAL Soft on ".length()) : device;
	}

	/** A microphone: delivers 20 ms frames of 48 kHz mono 16-bit audio. */
	public interface MicInput {
		boolean open();

		/** Fills {@code frame} (960 samples) when a full frame is ready and returns when it was recorded (nanoTime), else -1. */
		long read(short[] frame);

		void shutdown();

		String name();
	}

	/** The real microphone through OpenAL capture. */
	static final class OpenAlMic implements MicInput {
		private final String device;
		private long handle;

		OpenAlMic(String device) {
			this.device = device == null || device.isEmpty() ? null : device;
		}

		@Override
		public boolean open() {
			if (!ensureAlc()) {
				return false;
			}
			String resolved = resolve(device, inputDevices());
			String wanted = resolved.isEmpty() ? null : resolved;
			try {
				handle = ALC11.alcCaptureOpenDevice(wanted, RATE, AL10.AL_FORMAT_MONO16, RATE / 4);
				if (handle == 0 && wanted != null) {
					handle = ALC11.alcCaptureOpenDevice((CharSequence) null, RATE, AL10.AL_FORMAT_MONO16, RATE / 4);
				}
				if (handle == 0) {
					return false;
				}
				ALC11.alcCaptureStart(handle);
				return true;
			} catch (Throwable t) {
				handle = 0;
				return false;
			}
		}

		@Override
		public long read(short[] frame) {
			if (handle == 0) {
				return -1;
			}
			int available = ALC10.alcGetInteger(handle, ALC11.ALC_CAPTURE_SAMPLES);
			if (available < frame.length) {
				return -1;
			}
			long now = System.nanoTime();
			ALC11.alcCaptureSamples(handle, frame, frame.length);
			return now - available * 1_000_000_000L / RATE;
		}

		@Override
		public void shutdown() {
			if (handle != 0) {
				try {
					ALC11.alcCaptureStop(handle);
					ALC11.alcCaptureCloseDevice(handle);
				} catch (Throwable ignored) {
					// device already gone
				}
				handle = 0;
			}
		}

		@Override
		public String name() {
			return displayName(device);
		}
	}

	/**
	 * A WAV file played as the microphone in real time, looping ({@code -Dvelo.voice.testInput=file.wav}: headless tests
	 * and the offline harness, never the real mic). 16-bit PCM; stereo is mixed down; other rates are resampled.
	 */
	public static final class WavMic implements MicInput {
		private final Path file;
		private short[] samples;
		private int position;
		private long startNanos;
		private long framesGiven;

		public WavMic(Path file) {
			this.file = file;
		}

		@Override
		public boolean open() {
			try {
				samples = readWav(file);
				startNanos = System.nanoTime();
				return samples.length > 0;
			} catch (IOException e) {
				return false;
			}
		}

		@Override
		public long read(short[] frame) {
			long due = startNanos + framesGiven * 20_000_000L;
			if (System.nanoTime() < due + 20_000_000L) {
				return -1;
			}
			for (int i = 0; i < frame.length; i++) {
				frame[i] = samples[position];
				position = (position + 1) % samples.length;
			}
			framesGiven++;
			return due;
		}

		@Override
		public void shutdown() {
		}

		@Override
		public String name() {
			return "Test file " + file.getFileName();
		}
	}

	/** 16-bit PCM WAV -> 48 kHz mono. */
	public static short[] readWav(Path file) throws IOException {
		try (InputStream raw = Files.newInputStream(file); DataInputStream in = new DataInputStream(raw)) {
			byte[] all = in.readAllBytes();
			ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
			if (all.length < 44 || b.getInt(0) != 0x46464952 || b.getInt(8) != 0x45564157) {
				throw new IOException("not a WAV file");
			}
			int channels = 1;
			int rate = RATE;
			int bits = 16;
			int pos = 12;
			while (pos + 8 <= all.length) {
				int id = b.getInt(pos);
				int size = b.getInt(pos + 4);
				if (id == 0x20746d66) {
					channels = b.getShort(pos + 10);
					rate = b.getInt(pos + 12);
					bits = b.getShort(pos + 22);
				} else if (id == 0x61746164) {
					if (bits != 16) {
						throw new IOException("only 16-bit WAV");
					}
					int count = Math.min(size, all.length - pos - 8) / 2 / channels;
					short[] mono = new short[count];
					for (int i = 0; i < count; i++) {
						int sum = 0;
						for (int c = 0; c < channels; c++) {
							sum += b.getShort(pos + 8 + (i * channels + c) * 2);
						}
						mono[i] = (short) (sum / channels);
					}
					return rate == RATE ? mono : resample(mono, rate);
				}
				pos += 8 + size + (size & 1);
			}
			throw new IOException("no audio data");
		}
	}

	private static short[] resample(short[] in, int rate) {
		int count = (int) ((long) in.length * RATE / rate);
		short[] out = new short[count];
		for (int i = 0; i < count; i++) {
			double src = (double) i * rate / RATE;
			int a = (int) src;
			int bIdx = Math.min(a + 1, in.length - 1);
			double t = src - a;
			out[i] = (short) Math.round(in[a] * (1 - t) + in[bIdx] * t);
		}
		return out;
	}

	/** Writes 48 kHz mono 16-bit PCM as a WAV (the offline harness records what it heard). */
	public static void writeWav(Path file, short[] pcm, int length) throws IOException {
		ByteBuffer b = ByteBuffer.allocate(44 + length * 2).order(ByteOrder.LITTLE_ENDIAN);
		b.putInt(0x46464952).putInt(36 + length * 2).putInt(0x45564157);
		b.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
		b.putInt(0x61746164).putInt(length * 2);
		for (int i = 0; i < length; i++) {
			b.putShort(pcm[i]);
		}
		Files.write(file, b.array());
	}

	static List<String> withDefault(List<String> devices) {
		List<String> out = new ArrayList<>();
		out.add("");
		out.addAll(devices);
		return out;
	}
}
