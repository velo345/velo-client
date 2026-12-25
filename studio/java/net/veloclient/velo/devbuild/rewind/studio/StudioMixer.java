package net.veloclient.velo.devbuild.rewind.studio;

import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Mixes the project's sound: the audio lanes and the sound of the videos, each with its cut, speed, volume, tone, echo and
 * room. Playing and exporting go through the same code, so the finished video sounds like the editor.
 */
public final class StudioMixer {

	public static final int RATE = 48000;

	/** A decoded file: 48 kHz stereo, on disk and mapped. */
	public static final class Pcm {
		private final ShortBuffer data;
		public final int frames;
		/** Loudest value of every 1/100 s, 0..1, for the waveform. */
		public final byte[] peaks;
		/** How loud it feels in the same steps. */
		public final byte[] body;

		Pcm(ShortBuffer data) {
			this.data = data;
			frames = data.limit() / 2;
			int step = RATE / 100;
			peaks = new byte[frames / step + 1];
			body = new byte[peaks.length];
			for (int k = 0; k < peaks.length; k++) {
				int most = 0;
				double sum = 0;
				int n = 0;
				for (int i = k * step; i < Math.min(frames, (k + 1) * step); i += 3) {
					int v = Math.max(Math.abs((int) data.get(i * 2)), Math.abs((int) data.get(i * 2 + 1)));
					most = Math.max(most, v);
					sum += (double) v * v;
					n++;
				}
				peaks[k] = (byte) Math.min(127, most >> 8);
				body[k] = (byte) Math.min(127, n == 0 ? 0 : Math.sqrt(sum / n) / 256);
			}
		}

		/** The highest and lowest sample between two seconds, -1..1, for a close look at the wave. */
		public void range(double from, double to, float[] out) {
			int a = (int) Math.max(0, from * RATE);
			int b = (int) Math.min(frames, Math.max(to * RATE, a + 1));
			int hop = Math.max(1, (b - a) / 48);
			float lo = 0;
			float hi = 0;
			for (int i = a; i < b; i += hop) {
				float v = (data.get(i * 2) + data.get(i * 2 + 1)) / 65536f;
				lo = i == a ? v : Math.min(lo, v);
				hi = i == a ? v : Math.max(hi, v);
			}
			out[0] = hi;
			out[1] = lo;
		}

		float at(double frame, int channel) {
			int i = (int) Math.floor(frame);
			if (i < 0 || i >= frames - 1) {
				return 0;
			}
			float f = (float) (frame - i);
			return (data.get(i * 2 + channel) * (1 - f) + data.get(i * 2 + 2 + channel) * f) / 32768f;
		}
	}

	private final Path ffmpeg;
	private final Path cache;
	private final Map<String, Pcm> loaded = new ConcurrentHashMap<>();
	private final Map<String, String> failed = new ConcurrentHashMap<>();
	private final Map<String, Boolean> running = new ConcurrentHashMap<>();
	private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "Velo Studio sound");
		t.setDaemon(true);
		return t;
	});

	public StudioMixer(Path ffmpeg, Path cache) {
		this.ffmpeg = ffmpeg;
		this.cache = cache;
	}

	/** The file's sound, or null while it is being read (starts reading). */
	public Pcm pcm(String media, double tempo) {
		String key = key(media, tempo);
		Pcm p = loaded.get(key);
		if (p == null && !failed.containsKey(key) && running.putIfAbsent(key, true) == null) {
			pool.execute(() -> {
				try {
					load(key, media, tempo);
				} finally {
					running.remove(key);
				}
			});
		}
		return p;
	}

	public boolean loading() {
		return !running.isEmpty();
	}

	/** Why a file has no sound, or null. */
	public String problem(String media) {
		return failed.get(key(media, 1));
	}

	/** Reads everything the project needs before an export starts. */
	public void prepare(StudioProject p) {
		for (StudioProject.Item i : p.items) {
			if (i.audible() && !i.muted && i.media != null) {
				String key = key(i.media, tempo(i));
				if (!loaded.containsKey(key) && !failed.containsKey(key)) {
					load(key, i.media, tempo(i));
				}
			}
		}
	}

	private static String key(String media, double tempo) {
		return String.format(Locale.ROOT, "%.3f|%s", tempo, media);
	}

	/** A steady speed keeps the voice's pitch: FFmpeg stretches the file. A changing speed is played like a record. */
	private static double tempo(StudioProject.Item i) {
		return i.props.animated("speed") || i.props.get("pitch", 0, 1) < 0.5 ? 1 : Math.round(Items.speed(i, 0) * 1000) / 1000.0;
	}

	private void load(String key, String media, double tempo) {
		try {
			Path src = Path.of(media);
			String id = java.util.UUID.nameUUIDFromBytes((key + Files.size(src) + Files.getLastModifiedTime(src)).getBytes(StandardCharsets.UTF_8)).toString();
			Files.createDirectories(cache);
			Path file = cache.resolve(id + ".pcm");
			if (!Files.exists(file)) {
				Path tmp = cache.resolve(id + ".tmp");
				List<String> cmd = new ArrayList<>(List.of(ffmpeg.toString(), "-v", "error", "-nostdin", "-y", "-i", media, "-vn", "-sn"));
				if (tempo != 1) {
					StringBuilder f = new StringBuilder();
					double left = tempo;
					// one filter only does half to double speed
					while (left > 2 || left < 0.5) {
						double s = left > 2 ? 2 : 0.5;
						f.append("atempo=").append(s).append(',');
						left /= s;
					}
					cmd.addAll(List.of("-af", f + "atempo=" + String.format(Locale.ROOT, "%.5f", left)));
				}
				cmd.addAll(List.of("-ac", "2", "-ar", String.valueOf(RATE), "-f", "s16le", tmp.toString()));
				Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
				String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
				if (!p.waitFor(10, TimeUnit.MINUTES) || p.exitValue() != 0 || !Files.exists(tmp) || Files.size(tmp) < 8) {
					Files.deleteIfExists(tmp);
					failed.put(key, said.contains("does not contain any stream") || said.isBlank() ? "This file has no sound" : "This file could not be read");
					return;
				}
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
			try (FileChannel c = FileChannel.open(file, StandardOpenOption.READ)) {
				MappedByteBuffer m = c.map(FileChannel.MapMode.READ_ONLY, 0, Math.min(Integer.MAX_VALUE - 8L, c.size() & ~3L));
				loaded.put(key, new Pcm(m.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()));
			}
		} catch (IOException | RuntimeException e) {
			failed.put(key, "This file could not be read");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	// ---- mixing ----

	/** Filters and echo of one item remember what was before; a jump clears them. */
	private static final class Voice {
		double next = Double.NaN;
		final Filter[][] f = new Filter[2][6];
		float[] echo;
		int echoAt;
		Room room;

		Voice() {
			for (Filter[] c : f) {
				for (int i = 0; i < c.length; i++) {
					c[i] = new Filter();
				}
			}
		}
	}

	private final Map<StudioProject.Item, Voice> voices = new WeakHashMap<>();
	private static final int BLOCK = 256;

	/** Adds {@code frames} stereo frames from project second {@code from} to {@code out} (left, right, left ...). */
	public synchronized void mix(StudioProject p, double from, int frames, float[] out) {
		for (int done = 0; done < frames; done += BLOCK) {
			int n = Math.min(BLOCK, frames - done);
			double t = from + done / (double) RATE;
			for (StudioProject.Item i : List.copyOf(p.items)) {
				// an echo rings on after the item's end
				if (i.audible() && !i.muted && !i.hidden && i.media != null && !p.laneMuted.getOrDefault(i.lane, false) && t + n / (double) RATE > i.start && t < i.end() + 2) {
					voice(p, i, t, n, out, done);
				}
			}
		}
	}

	private void voice(StudioProject p, StudioProject.Item i, double t, int n, float[] out, int at) {
		boolean tail = t >= i.end();
		double echo = i.prop("echo", t - i.start);
		double room = i.prop("room", t - i.start);
		if (tail && echo <= 0 && room <= 0) {
			return;
		}
		double tempo = tempo(i);
		Pcm pcm = pcm(i.media, tempo);
		if (pcm == null) {
			return;
		}
		Voice v = voices.computeIfAbsent(i, k -> new Voice());
		if (Math.abs(v.next - t) > 0.002) {
			v = new Voice();
			voices.put(i, v);
		}
		v.next = t + n / (double) RATE;
		double local = t - i.start;
		double cross = cross(p, i, t);
		double gain = i.prop("volume", local) * duck(p, i, t) * cross;
		double pan = i.prop("pan", local);
		float gl = (float) (gain * Math.min(1, 1 - pan));
		float gr = (float) (gain * Math.min(1, 1 + pan));
		tone(v, i, local);
		boolean steady = !i.props.animated("speed");
		double speed = Items.speed(i, local) / tempo;
		double src = (steady ? i.in / tempo + local * speed : Items.source(i, local)) * RATE;
		int echoLen = (int) (i.prop("echo_time", local) * RATE);
		if (echo > 0 && v.echo == null) {
			v.echo = new float[RATE * 2 + 2];
		}
		if (room > 0 && v.room == null) {
			v.room = new Room();
		}
		for (int k = 0; k < n; k++) {
			double lt = local + k / (double) RATE;
			float l = 0;
			float r = 0;
			if (lt >= 0 && lt < i.length) {
				double fade = Items.fade(i, lt) * Math.min(1, Math.min(lt, i.length - lt) * 400); // no clicks at the cuts
				l = (float) (pcm.at(src + k * speed, 0) * fade);
				r = (float) (pcm.at(src + k * speed, 1) * fade);
			}
			for (int b = 0; b < 6; b++) {
				l = v.f[0][b].run(l);
				r = v.f[1][b].run(r);
			}
			if (v.echo != null) {
				int size = v.echo.length / 2;
				int back = Math.floorMod(v.echoAt - Math.max(1, Math.min(size - 1, echoLen)), size);
				float el = v.echo[back * 2];
				float er = v.echo[back * 2 + 1];
				v.echo[v.echoAt * 2] = l + el * (float) (echo * 0.6);
				v.echo[v.echoAt * 2 + 1] = r + er * (float) (echo * 0.6);
				v.echoAt = (v.echoAt + 1) % size;
				l += el * (float) (echo * 0.7);
				r += er * (float) (echo * 0.7);
			}
			if (v.room != null) {
				float wet = (float) room;
				float m = v.room.run((l + r) * 0.5f);
				l = l * (1 - wet * 0.4f) + m * wet;
				r = r * (1 - wet * 0.4f) + v.room.other * wet;
			}
			out[(at + k) * 2] += l * gl;
			out[(at + k) * 2 + 1] += r * gr;
		}
	}

	private static void tone(Voice v, StudioProject.Item i, double t) {
		double bass = i.prop("bass", t);
		double mid = i.prop("mid", t);
		double treble = i.prop("treble", t);
		double muffle = i.prop("muffle", t);
		double thin = i.prop("thin", t);
		for (int c = 0; c < 2; c++) {
			v.f[c][0].shelf(150, bass, true);
			v.f[c][1].peak(1200, mid);
			v.f[c][2].shelf(5000, treble, false);
			v.f[c][3].pass(muffle > 0 ? 18000 * Math.pow(0.02, muffle) : 0, true);
			v.f[c][4].pass(thin > 0 ? 40 + 560 * thin : 0, false);
			v.f[c][5].pass(thin > 0 ? 18000 * Math.pow(0.16, thin) : 0, true);
		}
	}

	/** The sound of clips on the main track crossfades with their transition. */
	private static double cross(StudioProject p, StudioProject.Item i, double t) {
		if (i.lane != 0) {
			return 1;
		}
		StudioProject.Shot s = p.shot(t);
		return !s.transition() ? 1 : s.a() == i ? Math.cos(s.mix() * Math.PI / 2) : s.b() == i ? Math.sin(s.mix() * Math.PI / 2) : 1;
	}

	/** Lower while something with "lower others" plays, with a soft way there and back. */
	public static double duck(StudioProject p, StudioProject.Item self, double t) {
		double low = 0;
		for (StudioProject.Item o : p.items) {
			if (o != self && o.audible() && !o.muted && !o.hidden && o.prop("duck", 0) >= 0.5) {
				double d = Math.max(o.start - t, t - o.end());
				low = Math.max(low, Math.max(0, Math.min(1, 1 - d / 0.3)));
			}
		}
		return 1 - 0.75 * low * low * (3 - 2 * low);
	}

	/** One biquad, or nothing. */
	private static final class Filter {
		private boolean on;
		private double b0;
		private double b1;
		private double b2;
		private double a1;
		private double a2;
		private double z1;
		private double z2;

		float run(float x) {
			if (!on) {
				return x;
			}
			double y = b0 * x + z1;
			z1 = b1 * x - a1 * y + z2;
			z2 = b2 * x - a2 * y;
			return (float) y;
		}

		private void set(double b0, double b1, double b2, double a0, double a1, double a2) {
			on = true;
			this.b0 = b0 / a0;
			this.b1 = b1 / a0;
			this.b2 = b2 / a0;
			this.a1 = a1 / a0;
			this.a2 = a2 / a0;
		}

		void peak(double hz, double db) {
			if (Math.abs(db) < 0.05) {
				on = false;
				return;
			}
			double a = Math.pow(10, db / 40);
			double w = 2 * Math.PI * hz / RATE;
			double al = Math.sin(w) / 1.6;
			double c = Math.cos(w);
			set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a);
		}

		void shelf(double hz, double db, boolean low) {
			if (Math.abs(db) < 0.05) {
				on = false;
				return;
			}
			double a = Math.pow(10, db / 40);
			double w = 2 * Math.PI * hz / RATE;
			double c = low ? Math.cos(w) : -Math.cos(w);
			double q = 2 * Math.sqrt(a) * Math.sin(w) / 2 * Math.sqrt(2);
			double s = low ? 1 : -1;
			set(a * (a + 1 - (a - 1) * c + q), s * 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - q),
					a + 1 + (a - 1) * c + q, s * -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - q);
		}

		void pass(double hz, boolean low) {
			if (hz <= 0) {
				on = false;
				return;
			}
			double w = 2 * Math.PI * Math.min(hz, RATE * 0.45) / RATE;
			double c = Math.cos(w);
			double al = Math.sin(w) / 1.414;
			if (low) {
				set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al);
			} else {
				set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al);
			}
		}
	}

	/** A small hall: four echoes that feed themselves, smeared by two all-passes. */
	private static final class Room {
		private static final int[] LEN = {1557, 1617, 1491, 1422};
		private final float[][] comb = new float[4][];
		private final int[] at = new int[4];
		private final float[] low = new float[4];
		private final float[] ap1 = new float[556];
		private final float[] ap2 = new float[441];
		private int p1;
		private int p2;
		float other;

		Room() {
			for (int i = 0; i < 4; i++) {
				comb[i] = new float[LEN[i]];
			}
		}

		float run(float x) {
			float a = 0;
			float b = 0;
			for (int i = 0; i < 4; i++) {
				float y = comb[i][at[i]];
				low[i] = y * 0.7f + low[i] * 0.3f;
				comb[i][at[i]] = x * 0.3f + low[i] * 0.84f;
				at[i] = (at[i] + 1) % LEN[i];
				a += y;
				b += i % 2 == 0 ? y : -y;
			}
			float d = ap1[p1];
			ap1[p1] = a + d * 0.5f;
			a = d - ap1[p1] * 0.5f;
			p1 = (p1 + 1) % ap1.length;
			d = ap2[p2];
			ap2[p2] = b + d * 0.5f;
			other = d - ap2[p2] * 0.5f;
			p2 = (p2 + 1) % ap2.length;
			return a;
		}
	}

	/** To 16 bit, with a soft ceiling instead of cracking. */
	public static void pack(float[] in, int frames, byte[] out, float gain) {
		for (int i = 0; i < frames * 2; i++) {
			float x = in[i] * gain;
			float a = Math.abs(x);
			if (a > 0.8f) {
				x = Math.signum(x) * (0.8f + 0.2f * (float) Math.tanh((a - 0.8f) / 0.2f));
			}
			int v = Math.max(-32768, Math.min(32767, Math.round(x * 32767)));
			out[i * 2] = (byte) v;
			out[i * 2 + 1] = (byte) (v >> 8);
		}
	}

	public void close() {
		pool.shutdownNow();
	}
}
