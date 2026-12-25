package net.veloclient.velo.devbuild.rewind.studio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;

/**
 * Frames of a video file, decoded by FFmpeg into raw pixels at the size they are needed. Played forwards it just keeps
 * reading; a jump starts FFmpeg again at the new place. The editor takes what is there, an export waits for the frame.
 */
public final class VideoSource implements AutoCloseable {

	public final int width;
	public final int height;
	private final double fps;
	private final Path ffmpeg;
	private final String file;
	private Process process;
	private InputStream in;
	/** Number of the frame that {@link #next} will be, counted from the file's start. */
	private long at = -1;
	private byte[] current;
	private long currentNo = -1;
	private byte[] spare;
	private boolean ended;
	private volatile long wanted = -1;
	private volatile boolean closed;
	private volatile byte[] ready;
	private volatile long readyNo = -1;
	private Thread worker;

	/** @param fps how many frames a second are decoded; the project's rate or the video's, whichever is lower */
	public VideoSource(Path ffmpeg, String file, int width, int height, double fps) {
		this.ffmpeg = ffmpeg;
		this.file = file;
		this.width = width;
		this.height = height;
		this.fps = fps;
	}

	/** The frame at a second of the file as RGBA rows from the top, or null. Keep no reference: it is reused. */
	public byte[] frame(double second, boolean wait) {
		long no = Math.max(0, (long) Math.floor(second * fps + 1e-4));
		if (wait) {
			stopWorker();
			return decode(no);
		}
		wanted = no;
		if (worker == null) {
			worker = new Thread(this::work, "Velo Studio video");
			worker.setDaemon(true);
			worker.start();
		}
		synchronized (this) {
			notifyAll();
		}
		return ready;
	}

	/** Number of the frame {@link #frame} gave out: unchanged = no new upload needed. */
	public long shown() {
		return worker != null ? readyNo : currentNo;
	}

	private void work() {
		long done = -1;
		while (!closed) {
			long no = wanted;
			if (no == done) {
				synchronized (this) {
					try {
						wait(200);
					} catch (InterruptedException e) {
						return;
					}
				}
				continue;
			}
			byte[] f = decode(no);
			done = no;
			if (f != null) {
				// handed over as a copy: the reader goes on with its own buffers
				ready = f.clone();
				readyNo = currentNo;
			}
		}
	}

	private void stopWorker() {
		if (worker != null) {
			closed = true;
			worker.interrupt();
			try {
				worker.join(2000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			worker = null;
			closed = false;
		}
	}

	private byte[] decode(long no) {
		if (no == currentNo) {
			return current;
		}
		if (process == null || no < currentNo || no > at + fps * 3) {
			open(no);
		}
		while (!ended && currentNo < no) {
			byte[] b = spare == null ? new byte[width * height * 4] : spare;
			try {
				int n = in.readNBytes(b, 0, b.length);
				if (n < b.length) {
					ended = true;
					break;
				}
			} catch (IOException e) {
				ended = true;
				break;
			}
			spare = current;
			current = b;
			currentNo = at++;
		}
		return current;
	}

	private void open(long no) {
		kill();
		ended = false;
		at = no;
		currentNo = no - 1;
		try {
			process = new ProcessBuilder(List.of(ffmpeg.toString(), "-v", "error", "-nostdin", "-ss", String.format(java.util.Locale.ROOT, "%.4f", no / fps), "-i", file,
					"-an", "-sn", "-vf", "scale=" + width + ":" + height + ":flags=bicubic,fps=" + String.format(java.util.Locale.ROOT, "%.4f", fps),
					"-pix_fmt", "rgba", "-f", "rawvideo", "-")).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			in = new java.io.BufferedInputStream(process.getInputStream(), 1 << 16);
		} catch (IOException e) {
			ended = true;
		}
	}

	private void kill() {
		if (process != null) {
			process.destroyForcibly();
			process = null;
		}
	}

	@Override
	public void close() {
		closed = true;
		Thread w = worker;
		if (w != null) {
			w.interrupt();
		}
		kill();
	}
}
