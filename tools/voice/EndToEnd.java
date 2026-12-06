package net.veloclient.velo.client.voice;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The real capture/playback path without a server or sound card: a WAV plays as the microphone ({@code velo.voice.testInput}),
 * VoiceChat's mic test sends it through VoiceProcessor + Opus + VoiceSpeaker into the real OpenAL playback, and OpenAL
 * Soft's "wave" backend writes what it would have played to a file. Run via {@code tools/voice/run-bench.sh e2e}.
 */
public final class EndToEnd {

	public static void main(String[] args) throws Exception {
		Path dir = Path.of(args[0]);
		int seconds = Integer.parseInt(args[1]);
		float[] clean = VoiceBench.voice(32, -22);
		VoiceBench.Mic mic = new VoiceBench.Mic("typical", Double.parseDouble(args.length > 2 ? args[2] : "-58"), -52, 60, -70);
		short[] pcm = VoiceBench.toPcm(VoiceBench.mic(clean, mic, 1));
		Path wav = dir.resolve("mic.wav");
		AudioIo.writeWav(wav, pcm, pcm.length);
		System.setProperty("velo.voice.testInput", wav.toString());
		VoiceConfig cfg = new VoiceConfig();
		cfg.echoCancellation = true;
		VoiceConfig.use(cfg);
		VoiceChat.start(new VoiceChat.Env() {
			public String apiBase() { return null; }
			public String token() { return null; }
			public String selfUuid() { return "self"; }
			public java.util.List<String> partyMembers() { return java.util.List.of(); }
			public com.google.gson.JsonObject voiceState(String uuid) { return null; }
		});
		VoiceChat.setMicTest(true);
		Thread.sleep(seconds * 1000L);
		VoiceChat.setMicTest(false);
		Thread.sleep(1500);
		VoiceChat.shutdown();
		System.out.println("playback failure: " + VoiceChat.playbackFailure());
		Thread.sleep(500);
		// read what OpenAL wrote
		byte[] all = Files.readAllBytes(dir.resolve("out.wav"));
		ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
		int pos = 12;
		int channels = 2;
		int rate = 48000;
		int bits = 16;
		int fmtTag = 1;
		short[] mono = null;
		while (pos + 8 <= all.length) {
			int id = b.getInt(pos);
			int size = b.getInt(pos + 4);
			if (id == 0x20746d66) {
				fmtTag = b.getShort(pos + 8);
				channels = b.getShort(pos + 10);
				rate = b.getInt(pos + 12);
				bits = b.getShort(pos + 22);
			} else if (id == 0x61746164) {
				int avail = all.length - pos - 8;
				if (size <= 0 || size > avail) {
					size = avail;
				}
				int bytes = bits / 8;
				int n = size / bytes / channels;
				mono = new short[n];
				for (int i = 0; i < n; i++) {
					double sum = 0;
					for (int c = 0; c < channels; c++) {
						int at = pos + 8 + (i * channels + c) * bytes;
						sum += bits == 16 ? b.getShort(at) / 32768.0 : bits == 32 && fmtTag == 3 || bits == 32 ? b.getFloat(at) : 0;
					}
					mono[i] = (short) Math.max(-32768, Math.min(32767, Math.round(sum / channels * 32767)));
				}
				break;
			}
			pos += 8 + size + (size & 1);
		}
		System.out.printf("wave out: %d ch, %d Hz, %d bit, tag %d, %.1f s%n", channels, rate, bits, fmtTag, mono == null ? 0 : mono.length / (double) rate);
		if (mono == null) {
			return;
		}
		// the first non-silent sample marks when the mic file started (the wave backend runs from device open)
		int first = 0;
		while (first < mono.length && Math.abs(mono[first]) < 4) {
			first++;
		}
		System.out.printf("device output starts at %.2f s%n", first / (double) rate);
		int total = 32 * AudioIo.RATE;
		short[] out = mono;
		double silence = VoiceBench.rmsDb(out, Math.max(0, first - 2 * rate), Math.max(1, first));
		System.out.printf("before the first voice: rms %.1f dBFS%n", silence);
		// per-second table of peak and rms across the whole run
		StringBuilder sb = new StringBuilder("per second (rms dBFS / peak): ");
		for (int s = 0; s * rate + rate <= out.length; s++) {
			sb.append(String.format("%.0f/%d ", VoiceBench.rmsDb(out, s * rate, (s + 1) * rate), VoiceBench.peak(java.util.Arrays.copyOfRange(out, s * rate, (s + 1) * rate))));
		}
		System.out.println(sb);
		// clicks: sample-to-sample jumps in the first silent part of the file
		AudioIo.writeWav(dir.resolve("out48.wav"), out, out.length);
		System.out.printf("whole file: max jump %.3f of full scale%n", VoiceBench.maxJump(out, 0, out.length));
	}
}
