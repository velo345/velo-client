package net.veloclient.velo.client.voice;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;
import net.veloclient.velo.client.voice.dsp.EchoCanceller;
import net.veloclient.velo.client.voice.dsp.Fft;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Offline bench for the party voice chain: synthetic microphone (voice-like harmonics + room tone + mains hum + DC)
 * -> {@link VoiceProcessor} -> Opus -> {@link VoiceSpeaker} -> mix, measured with numbers (hum, noise floor, speech
 * fidelity, clipping, loss concealment). Pure Java, no audio device. Run: tools/voice/run-bench.sh
 */
public final class VoiceBench {

	static final int FS = AudioIo.RATE;
	static final int FR = VoiceProcessor.FRAME;

	// ---------- signals ----------

	static final int LEAD = 8 * FS;

	/** Syllable envelope phase: true while a syllable (0.45 s) is on inside the speech section. */
	static boolean syllable(int i, int total) {
		if (i < LEAD || i >= total - LEAD) {
			return false;
		}
		return (((double) (i - LEAD) / FS) % 0.7) < 0.45;
	}

	/** The speech section's pause (>= 60 ms after a syllable ends, 20 ms before the next): what plays between syllables. */
	static boolean pause(int i, int total) {
		if (i < LEAD || i >= total - LEAD) {
			return false;
		}
		double t = ((double) (i - LEAD) / FS) % 0.7;
		return t >= 0.51 && t < 0.68;
	}

	/** Voice-like: 130 Hz harmonics with two formant bumps, syllables of 0.45 s with 0.25 s pauses, 8 s of silence before and after. */
	static float[] voice(int seconds, double levelDb) {
		int n = seconds * FS;
		float[] out = new float[n];
		double phase = 0;
		for (int i = 0; i < n; i++) {
			if (!syllable(i, n)) {
				continue;
			}
			double t = (double) i / FS;
			double f0 = 130 + 8 * Math.sin(2 * Math.PI * 5 * t) + 15 * Math.sin(2 * Math.PI * 0.7 * t);
			phase += 2 * Math.PI * f0 / FS;
			double s = 0;
			for (int h = 1; h * f0 < 5000; h++) {
				double f = h * f0;
				double a = 1.0 / h + 0.9 * Math.exp(-Math.pow((f - 700) / 160, 2)) + 0.6 * Math.exp(-Math.pow((f - 1800) / 300, 2));
				s += a * Math.sin(h * phase);
			}
			double u = ((double) (i - LEAD) / FS) % 0.7;
			out[i] = (float) (s * (0.5 - 0.5 * Math.cos(2 * Math.PI * u / 0.45)));
		}
		scaleRms(out, levelDb, true);
		return out;
	}

	/** Scales to the given RMS in dBFS (over active samples only when {@code active}). */
	static void scaleRms(float[] x, double db, boolean active) {
		double sum = 0;
		int cnt = 0;
		for (float v : x) {
			if (!active || Math.abs(v) > 1e-6) {
				sum += v * v;
				cnt++;
			}
		}
		double rms = Math.sqrt(sum / Math.max(1, cnt));
		float g = (float) (Math.pow(10, db / 20) / rms);
		for (int i = 0; i < x.length; i++) {
			x[i] *= g;
		}
	}

	record Mic(String name, double noiseDb, double humDb, double dcLsb, double rumbleDb) {
	}

	/** voice plus the microphone's own noise: white room tone, 50 Hz mains hum (+ harmonics), low rumble, DC. */
	static float[] mic(float[] voice, Mic m, long seed) {
		Random r = new Random(seed);
		float[] out = new float[voice.length];
		double noise = Math.pow(10, m.noiseDb / 20);
		double hum = Math.pow(10, m.humDb / 20) * Math.sqrt(2);
		double rumble = Math.pow(10, m.rumbleDb / 20);
		double lp = 0;
		for (int i = 0; i < out.length; i++) {
			double t = (double) i / FS;
			lp = lp * 0.995 + r.nextGaussian() * 0.1;
			double v = voice[i] + r.nextGaussian() * noise + lp * rumble;
			v += hum * (Math.sin(2 * Math.PI * 50 * t) + 0.5 * Math.sin(2 * Math.PI * 100 * t + 1) + 0.3 * Math.sin(2 * Math.PI * 150 * t + 2));
			v += m.dcLsb / 32768.0;
			out[i] = (float) v;
		}
		return out;
	}

	static short[] toPcm(float[] x) {
		short[] p = new short[x.length];
		for (int i = 0; i < x.length; i++) {
			p[i] = (short) Math.max(-32768, Math.min(32767, Math.round(x[i] * 32767f)));
		}
		return p;
	}

	// ---------- the chain ----------

	record Result(short[] out, boolean[] sent, int packets, int underruns, int concealed) {
	}

	/**
	 * Sender (VoiceProcessor + encoder as VoiceChat.captureLoop does it) -> optional loss -> receiver (VoiceSpeaker +
	 * mix as VoicePlayback does it). {@code loss}: fraction of packets dropped.
	 */
	static Result chain(short[] mic, VoiceConfig config, double loss, long seed) throws Exception {
		VoiceProcessor proc = new VoiceProcessor(new EchoCanceller.FarEnd());
		OpusEncoder enc = new OpusEncoder(FS, 1, OpusApplication.OPUS_APPLICATION_VOIP);
		enc.setBitrate(32_000);
		enc.setComplexity(5);
		enc.setUseInbandFEC(true);
		enc.setPacketLossPercent(8);
		enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
		long[] clk = {0};
		VoiceSpeaker speaker = new VoiceSpeaker("bench", () -> clk[0]);
		Random r = new Random(seed);
		int frames = mic.length / FR;
		short[] out = new short[frames * FR];
		boolean[] sent = new boolean[frames];
		short[] frame = new short[FR];
		short[] pcm = new short[FR];
		byte[] packet = new byte[1275];
		java.util.Map<Integer, Integer> seqToFrame = new java.util.HashMap<>();
		int seq = 100;
		int packets = 0;
		boolean wasSending = false;
		// the network: 2-frame lead (what the prebuffer waits for); the receiver polls every 5 ms like VoicePlayback and
		// keeps three 20 ms buffers queued ahead of the sound card, which drains one per 20 ms once started
		java.util.ArrayDeque<Object[]> wire = new java.util.ArrayDeque<>();
		int queued = 0;
		boolean started = false;
		int underruns = 0;
		for (int f = 0; f < frames; f++) {
			System.arraycopy(mic, f * FR, frame, 0, FR);
			boolean voice = proc.process(frame, System.nanoTime(), config);
			boolean send = config.pushToTalk || voice;
			if (send) {
				int len = enc.encode(frame, 0, FR, packet, 0, packet.length);
				seq++;
				packets++;
				sent[f] = true;
				seqToFrame.put(seq, f);
				if (r.nextDouble() >= loss) {
					wire.add(new Object[] {seq, java.util.Arrays.copyOf(packet, len), false});
				}
				wasSending = true;
			} else if (wasSending) {
				seq++;
				wire.add(new Object[] {seq, new byte[0], true});
				wasSending = false;
			}
			for (int sub = 0; sub < 4; sub++) {
				clk[0] = (f * 20L + sub * 5L) * 1_000_000L;
				if (sub == 0) {
					while (wire.size() > 2 || (!send && !wire.isEmpty())) {
						Object[] p = wire.poll();
						speaker.offer((Integer) p[0], (byte[]) p[1], (Boolean) p[2], false);
					}
					if (started) {
						if (queued > 0) {
							queued--;
						} else {
							underruns++;
						}
					}
				}
				while (queued < 3 && speaker.next(pcm)) {
					queued++;
					started = true;
					Integer src = seqToFrame.get(speaker.lastSeq);
					if (src != null) {
						float g = config.outputVolume;
						for (int i = 0; i < FR; i++) {
							out[src * FR + i] = (short) Math.max(-32768, Math.min(32767, Math.round(pcm[i] * g)));
						}
					}
				}
			}
		}
		return new Result(out, sent, packets, underruns, speaker.statConcealed);
	}

	// ---------- measurements ----------

	static double db(double power) {
		return 10 * Math.log10(power + 1e-12);
	}

	static double rmsDb(short[] x, int from, int to) {
		double s = 0;
		for (int i = from; i < to; i++) {
			double v = x[i] / 32768.0;
			s += v * v;
		}
		return db(s / Math.max(1, to - from));
	}

	/** Welch power spectrum (per-bin power, 4096 FFT, Hann, 50% overlap) of x over [from,to). */
	static double[] spectrum(short[] x, int from, int to) {
		int n = 4096;
		Fft fft = new Fft(n);
		double[] acc = new double[n / 2 + 1];
		float[] w = new float[n];
		double wp = 0;
		for (int i = 0; i < n; i++) {
			w[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / n));
			wp += w[i] * w[i];
		}
		int count = 0;
		for (int at = from; at + n <= to; at += n / 2) {
			float[] re = new float[n];
			float[] im = new float[n];
			for (int i = 0; i < n; i++) {
				re[i] = x[at + i] / 32768f * w[i];
			}
			fft.transform(re, im, false);
			for (int k = 0; k <= n / 2; k++) {
				acc[k] += (re[k] * re[k] + im[k] * im[k]) / wp;
			}
			count++;
		}
		for (int k = 0; k < acc.length; k++) {
			acc[k] /= Math.max(1, count);
		}
		return acc;
	}

	static double band(double[] spec, double lo, double hi) {
		double s = 0;
		for (int k = 0; k < spec.length; k++) {
			double f = (double) k * FS / 4096;
			if (f >= lo && f < hi) {
				s += spec[k];
			}
		}
		return db(s);
	}

	/** Mean power (dBFS) of the output in [from,to) in a narrow band around f (+-3 Hz) via a long DFT. */
	static double tone(short[] x, int from, int to, double f) {
		double re = 0;
		double im = 0;
		for (int i = from; i < to; i++) {
			double w = 0.5 - 0.5 * Math.cos(2 * Math.PI * (i - from) / (to - from));
			double v = x[i] / 32768.0 * w;
			re += v * Math.cos(2 * Math.PI * f * i / FS);
			im += v * Math.sin(2 * Math.PI * f * i / FS);
		}
		double n = to - from;
		return db(2 * (re * re + im * im) / (n * n) * 4.0 / 3.0 * 0.5 * 2) ;
	}

	/** RMS (dBFS) over the samples where {@code pick} is true, plus the share of frames that were sent. */
	static double rmsWhere(short[] x, java.util.function.IntPredicate pick) {
		double s = 0;
		long c = 0;
		for (int i = 0; i < x.length; i++) {
			if (pick.test(i)) {
				double v = x[i] / 32768.0;
				s += v * v;
				c++;
			}
		}
		return db(s / Math.max(1, c));
	}

	static double sentShare(boolean[] sent, int fromSample, int toSample) {
		int a = fromSample / FR;
		int b = toSample / FR;
		int c = 0;
		for (int f = a; f < b; f++) {
			if (sent[f]) {
				c++;
			}
		}
		return 100.0 * c / (b - a);
	}

	static double maxJump(short[] x, int from, int to) {
		double m = 0;
		for (int i = from + 1; i < to; i++) {
			m = Math.max(m, Math.abs(x[i] - x[i - 1]) / 32768.0);
		}
		return m;
	}



	/** What the Rust launcher does on the game's empty end packet: decode(&[], 5760 samples) = PLC for 120 ms. */
	static void endTail() throws Exception {
		System.out.println("\n== end-of-speech: PLC tail the launcher appends on the game's empty end packet (Concentus stands in for libopus) ==");
		float[] v = voice(32, -22);
		short[] pcm = toPcm(v);
		OpusEncoder enc = new OpusEncoder(FS, 1, OpusApplication.OPUS_APPLICATION_VOIP);
		enc.setBitrate(32_000);
		enc.setComplexity(5);
		enc.setUseInbandFEC(true);
		enc.setPacketLossPercent(8);
		enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
		short[] f = new short[FR];
		byte[] pk = new byte[1275];
		double worst = -99;
		int n = 0;
		double sumTail = 0;
		for (int syl = 0; syl < 20; syl++) {
			io.github.jaredmdobson.concentus.OpusDecoder dec = new io.github.jaredmdobson.concentus.OpusDecoder(FS, 1);
			int start = LEAD + (int) (syl * 0.7 * FS);
			double lastRms = 0;
			for (int at = start; at < start + 0.45 * FS - FR; at += FR) {
				System.arraycopy(pcm, at, f, 0, FR);
				int len = enc.encode(f, 0, FR, pk, 0, pk.length);
				dec.decode(pk, 0, len, f, 0, FR, false);
				lastRms = rmsDb(f, 0, FR);
			}
			short[] tail = new short[FR * 6];
			int got = dec.decode(null, 0, 0, tail, 0, tail.length, false);
			double tailRms = rmsDb(tail, 0, got);
			sumTail += tailRms - lastRms;
			n++;
			worst = Math.max(worst, tailRms - lastRms);
		}
		System.out.printf("tail after the last decoded frame: mean %.1f dB, worst %.1f dB relative to that frame (0 dB = as loud as the voice)%n", sumTail / n, worst);
	}


	/** The party member's voice comes out of the speakers and into your microphone (60 ms later, -10 dB, + a reflection). */
	static void echoTest() {
		System.out.println("\n== echo canceller: far voice from the speakers leaks into the mic (you are silent), 60 ms path, -10 dB ==");
		float[] far = voice(32, -22);
		int n = far.length;
		float[] micIn = new float[n];
		Random r = new Random(2);
		for (int i = 0; i < n; i++) {
			double e = 0.3 * far[Math.max(0, i - 2880)] + 0.12 * far[Math.max(0, i - 3900)];
			micIn[i] = (float) (e + r.nextGaussian() * Math.pow(10, -62 / 20.0));
		}
		for (boolean aec : new boolean[] {false, true}) {
			EchoCanceller.FarEnd fe = new EchoCanceller.FarEnd();
			VoiceProcessor proc = new VoiceProcessor(fe);
			VoiceConfig c = config(false, aec, true);
			c.pushToTalk = true;
			short[] mic = toPcm(micIn);
			short[] out = new short[n];
			short[] frame = new short[FR];
			long t0 = 1_000_000_000_000L;
			float[] ref = new float[FR];
			for (int f = 0; f < n / FR; f++) {
				for (int i = 0; i < FR; i++) {
					ref[i] = far[f * FR + i];
				}
				fe.write(t0 + f * 20_000_000L, ref, FR, 1f);
				System.arraycopy(mic, f * FR, frame, 0, FR);
				proc.process(frame, t0 + f * 20_000_000L, c);
				System.arraycopy(frame, 0, out, f * FR, FR);
			}
			int a = LEAD, b = 12 * FS, c2 = 20 * FS, d = n - LEAD;
			System.out.printf("AEC %-3s: echo in mic %6.1f dBFS -> out %6.1f dBFS (first 4 s of talk); later %6.1f -> %6.1f (ERLE %.1f dB)%n", aec ? "on" : "off",
					rmsDb(mic, a, a + 4 * FS), rmsDb(out, a, a + 4 * FS), rmsDb(mic, c2, d), rmsDb(out, c2, d), rmsDb(mic, c2, d) - rmsDb(out, c2, d));
		}
	}

	// ---------- stage isolation (pink noise, gate forced open) ----------

	static float[] pink(int n, double db, long seed) {
		Random r = new Random(seed);
		float[] out = new float[n];
		double b0 = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, b5 = 0, b6 = 0;
		for (int i = 0; i < n; i++) {
			double w = r.nextGaussian();
			b0 = 0.99886 * b0 + w * 0.0555179;
			b1 = 0.99332 * b1 + w * 0.0750759;
			b2 = 0.96900 * b2 + w * 0.1538520;
			b3 = 0.86650 * b3 + w * 0.3104856;
			b4 = 0.55000 * b4 + w * 0.5329522;
			b5 = -0.7616 * b5 - w * 0.0168980;
			out[i] = (float) (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362);
			b6 = w * 0.115926;
		}
		scaleRms(out, db, false);
		return out;
	}

	/** Biggest narrow peak (dB over the median of the +-8 neighbouring bins), 40..3000 Hz: a comb/hum shows up here. */
	static String peaks(short[] x, int from, int to) {
		double[] sp = spectrum(x, from, to);
		double bestDb = -99;
		double bestF = 0;
		for (int k = 12; k < 3000 * 4096 / FS; k++) {
			double[] nb = new double[16];
			int c = 0;
			for (int j = -8; j <= 8; j++) {
				if (Math.abs(j) > 1) {
					nb[c++] = sp[k + j];
				}
			}
			java.util.Arrays.sort(nb, 0, c);
			double med = nb[c / 2];
			double d = db(sp[k]) - db(med);
			if (d > bestDb) {
				bestDb = d;
				bestF = (double) k * FS / 4096;
			}
		}
		return String.format("%.1f dB at %.0f Hz", bestDb, bestF);
	}

	static void stages() throws Exception {
		System.out.println("\n== stage isolation: pink noise -30 dBFS, 12 s, gate forced open (push to talk) ==");
		int n = 12 * FS;
		float[] in = pink(n, -30, 3);
		short[] pcm = toPcm(in);
		System.out.printf("%-28s rms %6.1f  strongest narrow peak: %s%n", "input", rmsDb(pcm, 2 * FS, n), peaks(pcm, 2 * FS, n));
		// NS only
		float[] w = in.clone();
		new net.veloclient.velo.client.voice.dsp.NoiseSuppressor().process(w, 0, n / FR * FR);
		short[] ns = toPcm(w);
		System.out.printf("%-28s rms %6.1f  strongest narrow peak: %s%n", "noise suppressor only", rmsDb(ns, 2 * FS, n), peaks(ns, 2 * FS, n));
		// AEC only, silent far end
		w = in.clone();
		EchoCanceller ec = new EchoCanceller();
		float[] far = new float[EchoCanceller.BLOCK];
		for (int at = 0; at + EchoCanceller.BLOCK <= n; at += EchoCanceller.BLOCK) {
			ec.process(w, at, far, 0);
		}
		short[] ae = toPcm(w);
		System.out.printf("%-28s rms %6.1f  strongest narrow peak: %s%n", "echo canceller only (no far)", rmsDb(ae, 2 * FS, n), peaks(ae, 2 * FS, n));
		// Opus only
		short[] op = opusOnly(pcm, 0);
		System.out.printf("%-28s rms %6.1f  strongest narrow peak: %s%n", "Opus 32k only", rmsDb(op, 2 * FS, n), peaks(op, 2 * FS, n));
		// full chain, PTT
		VoiceConfig c = config(true, true, true);
		c.pushToTalk = true;
		Result res = chain(pcm, c, 0, 5);
		System.out.printf("%-28s rms %6.1f  strongest narrow peak: %s%n", "full chain (PTT)", rmsDb(res.out, 2 * FS, n), peaks(res.out, 2 * FS, n));
		c.noiseSuppression = false;
		res = chain(pcm, c, 0, 5);
		System.out.printf("%-28s rms %6.1f  strongest narrow peak: %s%n", "full chain, NS off (PTT)", rmsDb(res.out, 2 * FS, n), peaks(res.out, 2 * FS, n));
		// with a 50 Hz hum on top, speech-level voice: hum left in the output while talking
		short[] hum = toPcm(mic(voice(32, -22), new Mic("t", -58, -44, 100, -60), 1));
		c = config(true, true, true);
		c.pushToTalk = true;
		res = chain(hum, c, 0, 5);
		int a = LEAD + 2 * FS;
		int b = 32 * FS - LEAD;
		System.out.printf("%-28s hum50 in %6.1f out %6.1f | hum100 in %6.1f out %6.1f | DC out %6.1f (speech section, PTT)%n", "hum while talking, NS on",
				tone(hum, a, b, 50), tone(res.out, a, b, 50), tone(hum, a, b, 100), tone(res.out, a, b, 100), tone(res.out, a, b, 3));
		c.noiseSuppression = false;
		res = chain(hum, c, 0, 5);
		System.out.printf("%-28s hum50 in %6.1f out %6.1f | hum100 in %6.1f out %6.1f | DC out %6.1f (speech section, PTT)%n", "hum while talking, NS off",
				tone(hum, a, b, 50), tone(res.out, a, b, 50), tone(hum, a, b, 100), tone(res.out, a, b, 100), tone(res.out, a, b, 3));
	}

	static short[] opusOnly(short[] pcm, double loss) throws Exception {
		OpusEncoder enc = new OpusEncoder(FS, 1, OpusApplication.OPUS_APPLICATION_VOIP);
		enc.setBitrate(32_000);
		enc.setComplexity(5);
		enc.setUseInbandFEC(true);
		enc.setPacketLossPercent(8);
		enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
		io.github.jaredmdobson.concentus.OpusDecoder dec = new io.github.jaredmdobson.concentus.OpusDecoder(FS, 1);
		short[] out = new short[pcm.length / FR * FR];
		short[] f = new short[FR];
		byte[] pk = new byte[1275];
		for (int at = 0; at + FR <= pcm.length; at += FR) {
			System.arraycopy(pcm, at, f, 0, FR);
			int len = enc.encode(f, 0, FR, pk, 0, pk.length);
			dec.decode(pk, 0, len, f, 0, FR, false);
			System.arraycopy(f, 0, out, at, FR);
		}
		return out;
	}

	// ---------- far-end ring junk while the mic isn't read ----------

	static void farEndJunk() {
		System.out.println("\n== far-end ring: playback runs 40 s while the mic is muted, then the mic opens (silence + low noise) ==");
		for (boolean fixed : new boolean[] {false, true}) {
			EchoCanceller.FarEnd fe = new EchoCanceller.FarEnd();
			VoiceProcessor proc = new VoiceProcessor(fe);
			float[] talk = pink(FS, -25, 7);
			long t0 = System.nanoTime();
			// 40 s of party voices written to the far end, nobody reads it
			for (int k = 0; k < 2000; k++) {
				float[] ref = new float[FR];
				System.arraycopy(talk, (k * FR) % (FS - FR), ref, 0, FR);
				fe.write(t0 + k * 20_000_000L, ref, FR, 1f);
			}
			if (fixed) {
				proc.reset();
			}
			short[] mic = toPcm(pink(10 * FS, -60, 4));
			VoiceConfig c = config(false, true, true);
			c.pushToTalk = true;
			short[] out = new short[mic.length];
			short[] frame = new short[FR];
			long t = t0 + 40_000_000_000L;
			for (int f = 0; f < mic.length / FR; f++) {
				System.arraycopy(mic, f * FR, frame, 0, FR);
				proc.process(frame, t + f * 20_000_000L, c);
				System.arraycopy(frame, 0, out, f * FR, FR);
			}
			System.out.printf("%-34s mic in %6.1f dBFS -> AEC output %6.1f dBFS%n", fixed ? "after reset() (stale ring cleared)" : "stale ring kept (current code)", rmsDb(mic, 0, mic.length), rmsDb(out, 0, out.length));
		}
	}

	// ---------- output gain ----------

	static void gainClip() {
		System.out.println("\n== playback gain: a -22 dBFS voice at output volume x speaker volume ==");
		float[] v = voice(32, -22);
		short[] pcm = toPcm(v);
		for (float g : new float[] {1f, 2f, 4f}) {
			for (boolean limiter : new boolean[] {false, true}) {
				short[] y = pcm.clone();
				VoiceMixer.apply(y, y.length, g, limiter);
				int clipped = 0;
				double err = 0;
				for (int i = 0; i < y.length; i++) {
					if (Math.abs(y[i]) >= 32767) {
						clipped++;
					}
					double ideal = pcm[i] * (double) g;
					double d = (y[i] - Math.max(-32767, Math.min(32767, ideal))) / 32768.0;
					err += d * d;
				}
				// distortion = what the limiter/clipper adds against the ideal (unclipped) scaled voice, relative to the voice
				double ideal = 0;
				for (short s : pcm) {
					ideal += (s * (double) g / 32768.0) * (s * (double) g / 32768.0);
				}
				double distort = 0;
				for (int i = 0; i < y.length; i++) {
					double e = y[i] / 32768.0 - pcm[i] * (double) g / 32768.0;
					distort += e * e;
				}
				System.out.printf("gain %.0fx %-12s: %5d samples at full scale (hard clip), distortion vs ideal %6.1f dB%n", g, limiter ? "soft limiter" : "plain (OpenAL)", clipped, db(distort / ideal));
			}
		}
	}

	// ---------- jitter / drift ----------

	static void jitter() throws Exception {
		for (boolean fifo : new boolean[] {true, false}) {
			jitter(fifo);
		}
	}

	static void jitter(boolean fifo) throws Exception {
		System.out.println("\n== jitter buffer (" + (fifo ? "in-order delivery, queueing delay" : "independent packet delays = reordering") + "): a 16 s talk spurt, count what the decoder had to invent ==");
		float[] v = voice(32, -22);
		short[] pcm = toPcm(v);
		OpusEncoder enc = new OpusEncoder(FS, 1, OpusApplication.OPUS_APPLICATION_VOIP);
		enc.setBitrate(32_000);
		enc.setComplexity(5);
		enc.setUseInbandFEC(true);
		enc.setPacketLossPercent(8);
		enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
		int frames = pcm.length / FR;
		byte[][] packets = new byte[frames][];
		short[] f = new short[FR];
		byte[] pk = new byte[1275];
		for (int i = 0; i < frames; i++) {
			System.arraycopy(pcm, i * FR, f, 0, FR);
			packets[i] = java.util.Arrays.copyOf(pk, enc.encode(f, 0, FR, pk, 0, pk.length));
		}
		for (int jitterMs : new int[] {0, 30, 60, 120, 240}) {
			Random r = new Random(11);
			long[] clk = {0};
			VoiceSpeaker sp = new VoiceSpeaker("j", () -> clk[0]);
			long[] arrive = new long[frames];
			long last = 0;
			for (int i = 0; i < frames; i++) {
				long a = i * 20L + (jitterMs == 0 ? 0 : (long) (-Math.log(1 - r.nextDouble()) * jitterMs / 3));
				if (fifo) {
					a = Math.max(a, last);
				} // a network queue delivers in order: a late packet holds up the ones behind it
				arrive[i] = a;
				last = a;
			}
			short[] out = new short[frames * FR + FR * 12];
			short[] pcmOut = new short[FR];
			int played = 0;
			int silentTicks = 0;
			boolean[] done = new boolean[frames];
			long start = System.nanoTime();
			// virtual clock: 5 ms ticks like VoicePlayback's loop, a consumer that takes a frame every 20 ms once started
			long nextConsume = Long.MAX_VALUE;
			int queued = 0;
			int refills = 0;
			int underruns = 0;
			long end = frames * 20L + 400;
			for (long ms = 0; ms <= end; ms += 5) {
				clk[0] = ms * 1_000_000L;
				for (int i = 0; i < frames; i++) {
					if (!done[i] && arrive[i] <= ms) {
						sp.offer(i + 100, packets[i], false, false);
						done[i] = true;
					}
				}
				if (nextConsume != Long.MAX_VALUE && ms >= nextConsume) {
					if (queued > 0) {
						queued--;
					} else {
						underruns++;
					}
					nextConsume += 20;
				}
				while (queued < 3 && sp.next(pcmOut)) {
					queued++;
					played++;
					if (nextConsume == Long.MAX_VALUE) {
						nextConsume = ms + 20;
					}
				}
			}
			System.out.printf("mean jitter %2d ms: %d frames played of %d sent, speaker underruns %d, concealed/skipped %s%n", jitterMs, played, frames, underruns, sp.statConcealed + "/" + sp.statSkipped + " late " + sp.statLate);
		}
	}


	static VoiceConfig config(boolean ns, boolean aec, boolean auto) {
		VoiceConfig c = new VoiceConfig();
		c.noiseSuppression = ns;
		c.echoCancellation = aec;
		c.autoSensitivity = auto;
		return c;
	}

	static void row(String label, Result res, int total) {
		int s0 = 0;
		int s1 = LEAD;
		short[] out = res.out;
		// silence section: skip the first 2 s (floor tracking settles) and report both
		double early = sentShare(res.sent, 0, 2 * FS);
		double late = sentShare(res.sent, 2 * FS, LEAD);
		double silRms = rmsDb(out, 2 * FS, LEAD);
		double h50 = tone(out, 2 * FS, LEAD, 50);
		double h100 = tone(out, 2 * FS, LEAD, 100);
		double pauseRms = rmsWhere(out, i -> pause(i, total));
		double pausePeakJump = 0;
		System.out.printf("%-44s | silence sent %5.1f%%/%5.1f%% rms %6.1f hum50 %6.1f hum100 %6.1f | pause rms %6.1f | peak %5d | concealed %d, AL underruns %d%n",
				label, early, late, silRms, h50, h100, pauseRms, peak(out), res.concealed, res.underruns);
	}

	static int peak(short[] x) {
		int p = 0;
		for (short s : x) {
			p = Math.max(p, Math.abs(s));
		}
		return p;
	}

	public static void main(String[] args) throws Exception {
		int seconds = 8 + 16 + 8;
		int total = seconds * FS;
		float[] clean = voice(seconds, -22);
		List<Mic> mics = new ArrayList<>();
		mics.add(new Mic("clean   (noise -70, no hum)", -70, -200, 0, -200));
		mics.add(new Mic("typical (noise -58, hum -52, dc 60)", -58, -52, 60, -70));
		mics.add(new Mic("noisy   (noise -50, hum -44, dc 200)", -50, -44, 200, -58));
		System.out.println("silence sent = share of 20 ms frames sent in room-tone-only audio (first 2 s / after); rms/hum = dBFS of what the listener hears");
		for (Mic m : mics) {
			short[] pcm = toPcm(mic(clean, m, 1));
			System.out.printf("%-44s | input: silence rms %6.1f hum50 %6.1f%n", m.name, rmsDb(pcm, 2 * FS, LEAD), tone(pcm, 2 * FS, LEAD, 50));
			for (boolean ns : new boolean[] {false, true}) {
				for (boolean auto : new boolean[] {true}) {
					Result res = chain(pcm, config(ns, true, auto), 0, 5);
					row("  " + (ns ? "NS on " : "NS off") + (auto ? " auto" : " fixed"), res, total);
				}
			}
		}
		echoTest();
		endTail();
		stages();
		farEndJunk();
		gainClip();
		jitter();
		Mic typical = mics.get(1);
		short[] pcm = toPcm(mic(clean, typical, 1));
		for (double loss : new double[] {0, 0.05, 0.15, 0.30}) {
			row(String.format("typical NS on, %2.0f%% packet loss", loss * 100), chain(pcm, config(true, true, true), loss, 9), total);
		}
	}
}
