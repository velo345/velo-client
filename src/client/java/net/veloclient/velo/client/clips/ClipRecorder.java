package net.veloclient.velo.client.clips;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.pvp.FightTracker;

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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Keeps the last N seconds of gameplay in memory so a clip can be saved after the moment happened
 * (one key, or automatically after a won fight). Frames are grabbed from the GPU at a fixed rate
 * ({@link FrameGrabber}), scaled down and JPEG-compressed on a background thread and kept in a ring
 * buffer - about 25-60 MB for 30 seconds, nothing written to disk until you save. Saved clips land
 * in {@code .minecraft/velo-clips/} as MJPEG AVI with a thumbnail and a JSON sidecar (fight recap,
 * server, length), which the in-game Media screen and the launcher's gallery read.
 */
public final class ClipRecorder {

	private record Frame(byte[] jpeg, long nanos, int width, int height) {
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final long MAX_BUFFER_BYTES = 160L * 1024 * 1024;
	private static final ArrayDeque<Frame> RING = new ArrayDeque<>();
	private static final AtomicInteger QUEUED = new AtomicInteger();
	// Two encoders at normal-minus-one priority: one at MIN+1 fell behind at 720p+ / 60 FPS (the game's own threads
	// starved it), the pool ran dry and frames were skipped - choppy clips (2026-11-08).
	private static final ExecutorService ENCODER = Executors.newFixedThreadPool(2, r -> {
		Thread thread = new Thread(r, "velo-clip-encoder");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});
	private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "velo-clip-writer");
		thread.setDaemon(true);
		return thread;
	});

	private static volatile boolean active;
	private static volatile int fps = 24;
	private static volatile int maxHeight = 480;
	/**
	 * Steps the recording height down while the encoders can't keep up (a weak CPU / laptop): frames dropped at a full
	 * queue made clips choppy (2026-11-22, an Intel HD 4600 laptop). Never below 360p; reset when the settings change.
	 */
	private static volatile int adaptiveHeight = Integer.MAX_VALUE;
	private static int wanted;
	private static int dropped;
	private static long windowStart;

	private static int height() {
		return Math.min(maxHeight, adaptiveHeight);
	}

	/** Counts a frame that was due: {@code ok} = captured, else dropped at a full queue. Every 3 s, steps down if needed. */
	private static void track(boolean ok, long now) {
		wanted++;
		if (!ok) {
			dropped++;
		}
		if (windowStart == 0) {
			windowStart = now;
		}
		if (now - windowStart < 3_000_000_000L) {
			return;
		}
		int current = height();
		if (wanted >= 10 && dropped * 4 > wanted && current > 360) {
			int next = current > 540 ? 540 : current > 480 ? 480 : 360;
			adaptiveHeight = next;
			VeloClient.LOGGER.info("Clips: the encoders can't keep up ({} of {} frames dropped) - recording at {}p instead", dropped, wanted, next);
		}
		wanted = 0;
		dropped = 0;
		windowStart = now;
	}
	private static volatile int seconds = 30;
	private static volatile float quality = 0.75f;
	/** Fixed capture grid (as in Clips Pro): slot n starts at origin + n/fps; 0 = not started. */
	private static long gridOrigin;
	private static int gridFps;
	private static long lastSlot = -1;
	private static long bufferedBytes;
	private static final ThreadLocal<byte[][]> SCRATCH = ThreadLocal.withInitial(() -> new byte[][] {new byte[0]});
	private static final ThreadLocal<BufferedImage[]> IMAGE = ThreadLocal.withInitial(() -> new BufferedImage[1]);
	private static final ThreadLocal<ByteArrayOutputStream> OUT = ThreadLocal.withInitial(() -> new ByteArrayOutputStream(256 * 1024));
	private static final ThreadLocal<ImageWriter> JPEG_WRITER = ThreadLocal.withInitial(() -> ImageIO.getImageWritersByFormatName("jpeg").next());

	private ClipRecorder() {
	}

	public static void configure(boolean enabled, int framesPerSecond, int height, int lengthSeconds, float jpegQuality) {
		fps = Math.max(5, Math.min(60, framesPerSecond));
		maxHeight = Math.max(240, height);
		adaptiveHeight = Integer.MAX_VALUE;
		seconds = Math.max(5, Math.min(120, lengthSeconds));
		quality = Math.max(0.3f, Math.min(0.95f, jpegQuality));
		if (active && !enabled) {
			synchronized (RING) {
				RING.clear();
				bufferedBytes = 0;
			}
			FrameGrabber.clear();
		}
		active = enabled;
	}

	public static boolean active() {
		return active || ProClipRecorder.active();
	}

	/** Seconds of footage currently buffered. */
	public static double bufferedSeconds() {
		if (ProClipRecorder.active()) {
			return ProClipRecorder.bufferedSeconds();
		}
		synchronized (RING) {
			return RING.size() < 2 ? 0 : (RING.getLast().nanos - RING.getFirst().nanos) / 1e9;
		}
	}

	public static Path clipsDir() {
		return FabricLoader.getInstance().getGameDir().resolve("velo-clips");
	}

	/** Another frame consumer (Velo Rewind's video export): runs first, every rendered frame. */
	public static volatile Runnable frameHook;

	/** Called at the end of every rendered frame (GameRenderer#render). */
	public static void onFrameRendered() {
		net.veloclient.velo.client.report.SpikeRecorder.frame();
		net.veloclient.velo.client.util.PerfTelemetry.frame();
		Runnable hook = frameHook;
		if (hook != null) {
			hook.run();
		}
		if (ProClipRecorder.active()) {
			ProClipRecorder.onFrameRendered();
			return;
		}
		if (!active) {
			return;
		}
		if (net.veloclient.velo.client.pvp.PvpCompat.localPlayer() == null) {
			return;
		}
		long now = System.nanoTime();
		int rate = fps;
		if (gridOrigin == 0 || gridFps != rate || now - gridOrigin < 0) {
			gridOrigin = now;
			gridFps = rate;
			lastSlot = -1;
		}
		long slot = (now - gridOrigin) * rate / 1_000_000_000L;
		if (slot <= lastSlot) {
			return;
		}
		lastSlot = slot;   // one count per due frame, not per rendered one
		if (QUEUED.get() >= 4) {
			track(false, now);
			return;
		}
		track(true, now);
		try {
			// The frame's time is when it was shown (now), not when its GPU copy arrived a frame or two later - stamping it
			// on arrival made the gaps between frames jitter, which the saved clip played back as stutter.
			// stamped with its slot's exact time: the save step maps slots 1:1 (a drifting phase made it skip and repeat)
			final long stamp = gridOrigin + slot * 1_000_000_000L / rate;
			FrameGrabber.grab((rgba, width, height) -> {
				QUEUED.incrementAndGet();
				ENCODER.execute(() -> {
					try {
						encode(rgba, width, height, stamp);
					} catch (Throwable t) {
						VeloClient.LOGGER.debug("Clip frame dropped", t);
					} finally {
						FrameGrabber.release(rgba);
						QUEUED.decrementAndGet();
					}
				});
			}, height());
		} catch (Throwable t) {
			// A GPU hiccup must never take the frame down with it; stop instead of failing every frame.
			VeloClient.LOGGER.warn("Clip recording stopped: frame capture failed", t);
			active = false;
		}
	}

	private static void encode(ByteBuffer rgba, int width, int height, long stamp) throws IOException {
		int outH = Math.min(height, height());
		int outW = Math.max(2, Math.round(width * (outH / (float) height)) & ~1);
		outH &= ~1;
		int bytes = width * height * 4;
		byte[][] holder = SCRATCH.get();
		if (holder[0].length < bytes) {
			holder[0] = new byte[bytes];
		}
		byte[] scratch = holder[0];
		rgba.get(0, scratch, 0, bytes);
		// one picture per encoder thread, reused: a new 720p image per frame was ~85 MB/s of garbage at 30 FPS - the GC
		// then paused the game while recording on PCs without a hardware encoder (2026-11-28)
		BufferedImage[] picture = IMAGE.get();
		if (picture[0] == null || picture[0].getWidth() != outW || picture[0].getHeight() != outH) {
			picture[0] = new BufferedImage(outW, outH, BufferedImage.TYPE_3BYTE_BGR);
		}
		BufferedImage image = picture[0];
		byte[] out = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
		float sx = width / (float) outW;
		float sy = height / (float) outH;
		int stride = width * 4;
		for (int oy = 0; oy < outH; oy++) {
			// GPU rows come bottom-up.
			int y0 = height - 1 - Math.min(height - 1, (int) (oy * sy));
			int y1 = Math.max(0, y0 - (sy >= 2 ? (int) (sy / 2) : 0));
			int o = oy * outW * 3;
			for (int ox = 0; ox < outW; ox++) {
				int x0 = Math.min(width - 1, (int) (ox * sx));
				int x1 = Math.min(width - 1, x0 + (sx >= 2 ? (int) (sx / 2) : 0));
				int a = y0 * stride + x0 * 4;
				int b = y0 * stride + x1 * 4;
				int c = y1 * stride + x0 * 4;
				int d = y1 * stride + x1 * 4;
				out[o++] = (byte) (((scratch[a + 2] & 0xFF) + (scratch[b + 2] & 0xFF) + (scratch[c + 2] & 0xFF) + (scratch[d + 2] & 0xFF)) >> 2);
				out[o++] = (byte) (((scratch[a + 1] & 0xFF) + (scratch[b + 1] & 0xFF) + (scratch[c + 1] & 0xFF) + (scratch[d + 1] & 0xFF)) >> 2);
				out[o++] = (byte) (((scratch[a] & 0xFF) + (scratch[b] & 0xFF) + (scratch[c] & 0xFF) + (scratch[d] & 0xFF)) >> 2);
			}
		}
		byte[] jpeg = jpeg(image, quality);
		synchronized (RING) {
			// two encoders can finish out of order: keep the ring sorted by time
			Frame frame = new Frame(jpeg, stamp, outW, outH);
			if (RING.isEmpty() || RING.getLast().nanos <= stamp) {
				RING.addLast(frame);
			} else {
				Frame later = RING.pollLast();
				RING.addLast(frame);
				RING.addLast(later);
			}
			bufferedBytes += jpeg.length;
			long keep = (long) seconds * 1_000_000_000L;
			while (!RING.isEmpty() && (stamp - RING.getFirst().nanos > keep || bufferedBytes > MAX_BUFFER_BYTES)) {
				bufferedBytes -= RING.removeFirst().jpeg.length;
			}
		}
	}

	static byte[] jpeg(BufferedImage image, float quality) throws IOException {
		ImageWriter writer = JPEG_WRITER.get();   // one per thread, reused (creating one per frame was most of the setup cost)
		try {
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(quality);
			ByteArrayOutputStream bytes = OUT.get();   // reused per thread (only the finished JPEG is copied out)
			bytes.reset();
			try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(bytes)) {
				writer.setOutput(stream);
				writer.write(null, new IIOImage(image, null, null), param);
			}
			return bytes.toByteArray();
		} finally {
			writer.reset();
		}
	}

	/**
	 * Saves what's buffered (optionally only the last {@code lastSeconds}) to a new clip.
	 * {@code done} gets the saved file, or null if there was nothing to save / it failed.
	 */
	public static void save(String trigger, FightTracker.Recap recap, double lastSeconds, Consumer<Path> done) {
		if (ProClipRecorder.active()) {
			ProClipRecorder.save(trigger, recap, lastSeconds, done);
			return;
		}
		List<Frame> frames;
		synchronized (RING) {
			frames = new ArrayList<>(RING);
		}
		frames.sort(java.util.Comparator.comparingLong(Frame::nanos));
		if (lastSeconds > 0 && !frames.isEmpty()) {
			long cut = frames.getLast().nanos - (long) (lastSeconds * 1e9);
			frames.removeIf(f -> f.nanos < cut);
		}
		if (frames.size() < 2) {
			done.accept(null);
			return;
		}
		// All frames of a clip must share one size (the window may have been resized meanwhile).
		Frame last = frames.getLast();
		frames.removeIf(f -> f.width != last.width || f.height != last.height);
		String server = net.veloclient.velo.client.util.ClientCompat.currentServerAddress();
		WRITER.execute(() -> {
			try {
				Files.createDirectories(clipsDir());
				String name = "clip-" + DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").format(LocalDateTime.now());
				Path file = clipsDir().resolve(name + ".avi");
				double length = (frames.getLast().nanos - frames.getFirst().nanos) / 1e9;
				// Constant frame rate: one picture per 1/fps of real time - where a frame is missing (skipped while the
				// encoders were busy) the last one is shown a little longer, instead of time jumping ahead (stutter).
				int clipRate = fps;
				double clipFps = clipRate;
				long step = 1_000_000_000L / clipRate, t0 = frames.getFirst().nanos;
				int slots = (int) Math.max(2, Math.round(length * clipRate) + 1);
				List<byte[]> jpegs = new ArrayList<>(slots);
				int j = 0;
				for (int k = 0; k < slots; k++) {
					long t = t0 + k * step;
					while (j + 1 < frames.size() && frames.get(j + 1).nanos <= t + step / 2) {
						j++;
					}
					jpegs.add(frames.get(j).jpeg);
				}
				MjpegAvi.write(file, jpegs, clipFps, last.width, last.height);
				Files.write(clipsDir().resolve(name + ".jpg"), frames.get(frames.size() * 2 / 3).jpeg);
				JsonObject meta = new JsonObject();
				meta.addProperty("createdAt", System.currentTimeMillis());
				meta.addProperty("seconds", Math.round(length * 10) / 10.0);
				meta.addProperty("fps", Math.round(clipFps * 10) / 10.0);
				meta.addProperty("width", last.width);
				meta.addProperty("height", last.height);
				meta.addProperty("trigger", trigger);
				if (server != null) {
					meta.addProperty("server", server);
				}
				if (recap != null) {
					meta.add("recap", GSON.toJsonTree(recap));
				}
				Files.writeString(clipsDir().resolve(name + ".json"), GSON.toJson(meta), StandardCharsets.UTF_8);
				MinecraftClient.getInstance().execute(() -> done.accept(file));
			} catch (Exception e) {
				VeloClient.LOGGER.warn("Saving clip failed", e);
				MinecraftClient.getInstance().execute(() -> done.accept(null));
			}
		});
	}
}
