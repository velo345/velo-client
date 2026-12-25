package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.veloclient.velo.client.clips.FfmpegTool;
import net.veloclient.velo.devbuild.rewind.studio.StudioMixer;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;

import java.nio.file.Path;

/** What the sound and video items of the project sound like while the editor plays (the world plays its own sounds). */
final class StudioSound {

	private static StudioMixer mixer;
	private static volatile Thread thread;
	private static volatile StudioProject project;
	/** The playhead when it was last told, and when that was. */
	private static volatile double at;
	private static volatile long atNanos;
	private static volatile boolean playing;
	/** Loudness of the last block, left and right, for the meters. */
	static volatile float left;
	static volatile float right;

	private StudioSound() {
	}

	static Path cache() {
		return RewindLibraryScreen.folder().resolve("cache");
	}

	/** For waveforms, too; null while FFmpeg isn't there. */
	static synchronized StudioMixer mixer() {
		if (mixer == null && FfmpegTool.binary() != null) {
			mixer = new StudioMixer(FfmpegTool.binary(), cache());
		}
		return mixer;
	}

	/** Every frame of the editor. */
	static void update(StudioProject p, double time, boolean on) {
		project = p;
		at = time;
		atNanos = System.nanoTime();
		playing = on;
		if (on && thread == null && mixer() != null) {
			Thread t = new Thread(StudioSound::run, "Velo Studio sound");
			t.setDaemon(true);
			thread = t;
			t.start();
		}
	}

	static synchronized void stop() {
		playing = false;
		thread = null;
		project = null;
		left = right = 0;
		if (mixer != null) {
			mixer.close();
			mixer = null;
		}
	}

	private static void run() {
		var format = new javax.sound.sampled.AudioFormat(StudioMixer.RATE, 16, 2, true, false);
		int n = StudioMixer.RATE / 50;
		int buffer = n * 4;
		try (var line = javax.sound.sampled.AudioSystem.getSourceDataLine(format)) {
			line.open(format, buffer * 4);
			line.start();
			float[] mix = new float[n * 2];
			byte[] out = new byte[n * 4];
			double clock = -1;
			while (thread == Thread.currentThread()) {
				StudioProject p = project;
				StudioMixer m = mixer;
				boolean on = playing && p != null && m != null && System.nanoTime() - atNanos < 500_000_000L;
				java.util.Arrays.fill(mix, 0);
				if (on) {
					// what is written now is heard after what waits in the line
					double queued = (line.getBufferSize() - line.available()) / 4.0 / StudioMixer.RATE;
					double want = at + (System.nanoTime() - atNanos) / 1e9 + queued;
					if (Math.abs(clock - want) > 0.08) {
						clock = Math.max(0, want);
					}
					try {
						m.mix(p, clock, n, mix);
					} catch (RuntimeException e) {
						// the project changed under it: the next block is right again
					}
					clock += n / (double) StudioMixer.RATE;
				} else {
					clock = -1;
				}
				float l = 0;
				float r = 0;
				for (int k = 0; k < n; k++) {
					l = Math.max(l, Math.abs(mix[k * 2]));
					r = Math.max(r, Math.abs(mix[k * 2 + 1]));
				}
				left = Math.max(l, left * 0.85f);
				right = Math.max(r, right * 0.85f);
				StudioMixer.pack(mix, n, out, 1);
				line.write(out, 0, out.length);
			}
		} catch (Exception e) {
			Studio.LOG.warn("Rewind Studio: no sound output", e);
			Studio.say("No sound output: " + e.getMessage());
		}
	}
}
//?}
