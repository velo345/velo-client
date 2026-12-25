package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Voices;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Records a voice line with the microphone: the line opens first, then 3-2-1, and only what comes after is kept. */
final class VoiceMic {
	private static final int RATE = 48000;
	static final double COUNT = 3;

	private final Path file;
	/** Set once the microphone is open; 0 = not yet. */
	private volatile long go;
	private volatile boolean stop;
	private volatile boolean keep = true;
	private volatile double level;
	private volatile double seconds;
	volatile String problem;
	/** The file is complete (or thrown away: then {@link #file()} is null). */
	volatile boolean finished;

	VoiceMic(Path root) {
		file = root.resolve("lines").resolve("mic-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".wav");
		Thread t = new Thread(this::run, "Velo Studio microphone");
		t.setDaemon(true);
		t.start();
	}

	/** Seconds until it counts; NaN = the microphone is still opening. */
	double countdown() {
		return go == 0 ? Double.NaN : (go - System.nanoTime()) / 1e9;
	}

	boolean running() {
		return go != 0 && System.nanoTime() >= go && !stop;
	}

	double seconds() {
		return seconds;
	}

	/** How loud it is, 0..1. */
	double level() {
		return level;
	}

	void stop(boolean keep) {
		if (!stop) {
			this.keep = keep;
			stop = true;
		}
	}

	Path file() {
		return keep && problem == null && seconds > 0.3 ? file : null;
	}

	private void run() {
		var format = new javax.sound.sampled.AudioFormat(RATE, 16, 1, true, false);
		long bytes = 0;
		try {
			Files.createDirectories(file.getParent());
			try (var line = RewindAudio.micLine(format); RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
				out.write(Voices.header(RATE, 1, 0));
				line.open(format, RATE / 5 * 2);
				line.start();
				go = System.nanoTime() + (long) (COUNT * 1e9);
				byte[] buf = new byte[RATE / 100 * 2];
				while (!stop) {
					int n = line.read(buf, 0, buf.length);
					if (n <= 0) {
						throw new IllegalStateException("The microphone stopped");
					}
					int peak = 0;
					for (int i = 0; i + 1 < n; i += 2) {
						peak = Math.max(peak, Math.abs((short) (buf[i] & 255 | buf[i + 1] << 8)));
					}
					level = Math.max(peak / 32768.0, level * 0.93);
					if (System.nanoTime() >= go) {
						out.write(buf, 0, n);
						bytes += n;
						seconds = bytes / 2.0 / RATE;
					}
				}
				line.stop();
				out.seek(0);
				out.write(Voices.header(RATE, 1, bytes));
			}
		} catch (Exception e) {
			Studio.LOG.warn("Rewind Studio: couldn't record the microphone", e);
			problem = e instanceof IllegalArgumentException || e instanceof javax.sound.sampled.LineUnavailableException ? "No microphone found, or another app has it" : e.getMessage();
		} finally {
			if (file() == null) {
				try {
					Files.deleteIfExists(file);
				} catch (Exception e) {
					Studio.LOG.debug("Couldn't delete {}", file, e);
				}
			}
			level = 0;
			finished = true;
		}
	}
}
