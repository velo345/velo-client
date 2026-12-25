package net.veloclient.legacy.clips;

import com.google.gson.JsonObject;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.velo.client.clips.MjpegAvi;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The buffer for PCs without a graphics card encoder (as in the modern mod): frames are JPEG-compressed on two
 * background threads and kept in memory; saving writes an MJPEG AVI. No sound.
 */
final class RingRecorder implements Recorder {

	private record Frame(byte[] jpeg, long nanos, int width, int height) {
	}

	private static final long MAX_BUFFER_BYTES = 160L * 1024 * 1024;
	private static final ExecutorService ENCODER = Executors.newFixedThreadPool(2, r -> {
		Thread thread = new Thread(r, "velo-clip-encoder");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});
	private static final ThreadLocal<BufferedImage> IMAGE = new ThreadLocal<>();
	private static final ThreadLocal<byte[]> SCRATCH = ThreadLocal.withInitial(() -> new byte[0]);

	private final FrameSource source;
	private final int rate;
	private final int seconds;
	private final float quality;
	private final ArrayDeque<Frame> ring = new ArrayDeque<>();
	private final AtomicInteger queued = new AtomicInteger();
	private long bufferedBytes;
	private volatile boolean closed;
	/** Stepped down while the encoders can't keep up (weak CPU), never below 360p. */
	private int height;
	private int wanted;
	private int dropped;
	private long windowStart;

	RingRecorder(FrameSource source, int fps, int maxHeight, int seconds, float quality) {
		this.source = source;
		this.rate = fps;
		this.height = maxHeight;
		this.seconds = seconds;
		this.quality = quality;
	}

	@Override
	public boolean wants() {
		boolean ok = queued.get() < 4;
		long now = System.nanoTime();
		wanted++;
		if (!ok) {
			dropped++;
		}
		if (windowStart == 0) {
			windowStart = now;
		} else if (now - windowStart >= 3_000_000_000L) {
			if (wanted >= 10 && dropped * 4 > wanted && height > 360) {
				height = height > 540 ? 540 : height > 480 ? 480 : 360;
				VeloLegacy.LOGGER.info("Clips: the encoders can't keep up - recording at {}p instead", height);
			}
			wanted = 0;
			dropped = 0;
			windowStart = now;
		}
		return ok;
	}

	@Override
	public int height() {
		return height;
	}

	@Override
	public int fps() {
		return rate;
	}

	@Override
	public void offer(ByteBuffer bgra, int width, int h, long nanos, long slot) {
		queued.incrementAndGet();
		ENCODER.execute(() -> {
			try {
				if (!closed) {
					encode(bgra, width, h, nanos);
				}
			} catch (Throwable t) {
				VeloLegacy.LOGGER.debug("Clip frame dropped", t);
			} finally {
				source.recycle(bgra);
				queued.decrementAndGet();
			}
		});
	}

	private void encode(ByteBuffer bgra, int width, int h, long nanos) throws IOException {
		byte[] row = SCRATCH.get();
		if (row.length != width * 4) {
			row = new byte[width * 4];
			SCRATCH.set(row);
		}
		BufferedImage image = IMAGE.get();
		if (image == null || image.getWidth() != width || image.getHeight() != h) {
			image = new BufferedImage(width, h, BufferedImage.TYPE_3BYTE_BGR);
			IMAGE.set(image);
		}
		byte[] out = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
		ByteBuffer view = bgra.duplicate();
		view.position(0);
		int o = 0;
		for (int y = 0; y < h; y++) {
			view.get(row);
			for (int i = 0; i < row.length; i += 4) {
				out[o++] = row[i];
				out[o++] = row[i + 1];
				out[o++] = row[i + 2];
			}
		}
		byte[] jpeg = jpeg(image, quality);
		synchronized (ring) {
			Frame frame = new Frame(jpeg, nanos, width, h);
			// the two encoders can finish out of order
			if (ring.isEmpty() || ring.peekLast().nanos <= nanos) {
				ring.addLast(frame);
			} else {
				Frame later = ring.pollLast();
				ring.addLast(frame);
				ring.addLast(later);
			}
			bufferedBytes += jpeg.length;
			while (!ring.isEmpty() && (nanos - ring.peekFirst().nanos > seconds * 1_000_000_000L || bufferedBytes > MAX_BUFFER_BYTES)) {
				bufferedBytes -= ring.pollFirst().jpeg.length;
			}
		}
	}

	private static byte[] jpeg(BufferedImage image, float quality) throws IOException {
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		try {
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(quality);
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(128 * 1024);
			try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(bytes)) {
				writer.setOutput(stream);
				writer.write(null, new IIOImage(image, null, null), param);
			}
			return bytes.toByteArray();
		} finally {
			writer.dispose();
		}
	}

	@Override
	public double bufferedSeconds() {
		synchronized (ring) {
			return ring.size() < 2 ? 0 : (ring.peekLast().nanos - ring.peekFirst().nanos) / 1e9;
		}
	}

	@Override
	public void save(String trigger, String server, Consumer<Path> done) {
		List<Frame> frames;
		synchronized (ring) {
			frames = new ArrayList<>(ring);
		}
		if (frames.size() < 2) {
			done.accept(null);
			return;
		}
		ClipThreads.builder().daemon().name("velo-clip-writer").start(() -> {
			try {
				frames.sort(Comparator.comparingLong(Frame::nanos));
				// every frame of a clip has one size (the window may have been resized meanwhile)
				Frame last = frames.get(frames.size() - 1);
				frames.removeIf(f -> f.width != last.width || f.height != last.height);
				Files.createDirectories(ClipLibrary.dir());
				String name = ClipLibrary.newName();
				Path file = ClipLibrary.dir().resolve(name + ".avi");
				long t0 = frames.get(0).nanos;
				double length = (last.nanos - t0) / 1e9;
				// one picture per 1/fps of real time: a missing frame shows the one before a little longer
				long step = 1_000_000_000L / rate;
				int count = (int) Math.max(2, Math.round(length * rate) + 1);
				List<byte[]> jpegs = new ArrayList<>(count);
				int j = 0;
				for (int k = 0; k < count; k++) {
					long t = t0 + k * step;
					while (j + 1 < frames.size() && frames.get(j + 1).nanos <= t + step / 2) {
						j++;
					}
					jpegs.add(frames.get(j).jpeg);
				}
				MjpegAvi.write(file, jpegs, rate, last.width, last.height);
				Files.write(ClipLibrary.dir().resolve(name + ".jpg"), frames.get(frames.size() * 2 / 3).jpeg);
				JsonObject meta = ClipLibrary.meta(length, rate, last.width, last.height, trigger, server);
				ClipLibrary.writeMeta(file, meta);
				done.accept(file);
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Saving clip failed", e);
				done.accept(null);
			}
		});
	}

	@Override
	public void close() {
		closed = true;
		synchronized (ring) {
			ring.clear();
			bufferedBytes = 0;
		}
	}
}
