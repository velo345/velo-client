package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.clips.FfmpegTool;
import net.veloclient.velo.client.clips.FrameCapture;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.devbuild.rewind.studio.ClipTime;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.StudioMixer;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Rewind Studio's export: every frame of the project is drawn on its own clock, at the video's own size, however long it
 * takes. The game's clock only moves by what one frame needs, so slow motion is as exact as everything else. A thumbnail is
 * the same with a single frame.
 */
public final class StudioExport {

	enum State { IDLE, PREPARING, RENDERING, FINISHING, DONE, FAILED }

	static volatile State state = State.IDLE;
	static volatile String message = "";
	static volatile Path output;
	/** The last frames small, for the export window. */
	static volatile BufferedImage preview;
	static volatile long previewNo;

	private static final int RATE = StudioMixer.RATE;
	private static final ArrayBlockingQueue<Object[]> QUEUE = new ArrayBlockingQueue<>(4);

	private static int outW;
	private static int outH;
	private static int fps;
	private static int quality;
	private static boolean poster;
	private static int frame;
	private static int first;
	private static int total;
	private static long started;

	private static volatile Process process;
	private static WritableByteChannel pipe;
	private static volatile Thread writer;
	private static volatile boolean aborted;
	private static Path audioFile;
	private static OutputStream audioOut;
	private static StudioMixer mixer;

	private StudioExport() {
	}

	static boolean active() {
		return state == State.RENDERING;
	}

	static boolean busy() {
		return state == State.PREPARING || state == State.RENDERING || state == State.FINISHING;
	}

	static double progress() {
		return switch (state) {
			case RENDERING -> total <= 0 ? 0 : (frame - first) / (double) total;
			case FINISHING, DONE -> 1;
			default -> 0;
		};
	}

	/** Seconds left at the speed so far, or -1. */
	static double left() {
		int done = frame - first;
		return state != State.RENDERING || done < 10 ? -1 : (System.nanoTime() - started) / 1e9 / done * (total - done);
	}

	static int framesDone() {
		return frame - first;
	}

	static int framesTotal() {
		return total;
	}

	/** For {@link StudioTest}. */
	static String debug() {
		RewindPlayer p = RewindPlayer.current();
		return "settling " + settling + " stood " + stood + " misses " + misses + " tail " + tail + "/" + tailFrame + " want tick " + RewindApply.previewTick
				+ " at " + (p == null ? "-" : p.clipPosition() + "+" + partial()) + " terrain " + (ClientCompat.inWorld() && terrain()) + " captured " + captured
				+ " queue " + QUEUE.size() + " mixer " + (mixer != null && mixer.loading());
	}

	// ---- the game's clock ----

	private static double virtualMs;
	/** How far the game's clock was left ahead of (or behind) the real one: it must never jump back. */
	private static long shift;
	private static long lastReal;
	private static int windowW;
	private static int windowH;

	static long clock(long realMs) {
		if (state != State.RENDERING) {
			return realMs == Long.MIN_VALUE ? realMs : realMs + shift;
		}
		if (realMs != Long.MIN_VALUE) {
			if (virtualMs < 0) {
				virtualMs = realMs + shift;
			}
			lastReal = realMs;
			resize(true);
		}
		return virtualMs < 0 ? realMs : (long) virtualMs;
	}

	private static void leaveClock() {
		if (virtualMs >= 0) {
			shift = (long) virtualMs - lastReal;
			virtualMs = -1;
		}
	}

	// The world is drawn at the video's size, the GUI at the window's.
	private static void resize(boolean video) {
		if (windowW <= 0) {
			return;
		}
		int w = video ? outW : windowW;
		int h = video ? outH : windowH;
		MinecraftClient mc = MinecraftClient.getInstance();
		var window = mc.getWindow();
		//? if <26.1 {
		var target = mc.getFramebuffer();
		int nowW = window.getFramebufferWidth();
		int nowH = window.getFramebufferHeight();
		//?} else {
		/*int nowW = window.getWidth();
		int nowH = window.getHeight();
		*///?}
		//? if >=26.1 && <26.2 {
		/*var target = mc.getMainRenderTarget();
		*///?} else if >=26.2 {
		/*var target = mc.gameRenderer.mainRenderTarget();
		*///?}
		if (video && (nowW != outW || nowH != outH)) {
			windowW = nowW;
			windowH = nowH;
			w = outW;
			h = outH;
		}
		if (nowW == w && nowH == h) {
			return;
		}
		//? if <26.1 {
		window.setFramebufferWidth(w);
		window.setFramebufferHeight(h);
		//?} else {
		/*window.setWidth(w);
		window.setHeight(h);
		*///?}
		target.resize(w, h);
	}

	private static float partial() {
		MinecraftClient mc = MinecraftClient.getInstance();
		//? if <26.1 {
		return mc.getRenderTickCounter().getTickProgress(true);
		//?} else {
		/*return mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		*///?}
	}

	private static boolean terrain() {
		MinecraftClient mc = MinecraftClient.getInstance();
		//? if <26.1 {
		return mc.worldRenderer.isTerrainRenderComplete();
		//?} else {
		/*return mc.levelRenderer.hasRenderedAllSections();
		*///?}
	}

	// ---- start and stop ----

	static void start(int width, int height, int frameRate, int quality) {
		begin(width, height, frameRate, quality, -1);
	}

	/** One moment as a picture. */
	static void thumbnail(int width, int height, double at) {
		begin(width, height, Studio.project == null ? 60 : Studio.project.fps, 2, Math.max(0, at));
	}

	private static void begin(int width, int height, int frameRate, int q, double posterAt) {
		StudioProject p = Studio.project;
		if (p == null || busy() || RewindExport.busy()) {
			return;
		}
		if (posterAt < 0 && p.length() <= 0) {
			state = State.FAILED;
			message = "There is nothing on the timeline yet";
			return;
		}
		Studio.commit();
		Studio.playing = false;
		StudioSound.stop();
		outW = Math.max(16, width) / 2 * 2;
		outH = Math.max(16, height) / 2 * 2;
		fps = Math.max(1, frameRate);
		quality = q;
		poster = posterAt >= 0;
		job++;
		state = State.PREPARING;
		message = "Getting FFmpeg ready";
		aborted = false;
		preview = null;
		MinecraftClient mc = MinecraftClient.getInstance();
		FfmpegTool.ensure(problem -> mc.execute(() -> {
			if (state != State.PREPARING) {
				return;
			}
			if (Studio.project == null) {
				state = State.IDLE;
				return;
			}
			if (FfmpegTool.binary() == null && !poster) {
				state = State.FAILED;
				message = "FFmpeg isn't available: " + problem;
				return;
			}
			try {
				Path dir = RewindLibraryScreen.folder().resolve(poster ? "thumbnails" : "exports");
				Files.createDirectories(dir);
				String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
				String name = Studio.project.name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
				output = dir.resolve(name + " " + stamp + (poster ? ".png" : ".mp4"));
				first = poster ? (int) Math.floor(posterAt * fps + 1e-6) : 0;
				frame = first;
				total = poster ? 1 : Math.max(1, (int) Math.ceil(Studio.project.length() * fps - 1e-6));
				virtualMs = -1;
				windowW = ClientCompat.framebufferWidth();
				windowH = ClientCompat.framebufferHeight();
				settling = true;
				since = started = System.nanoTime();
				waitMedia = 0;
				misses = 0;
				dropRing();
				PENDING.clear();
				if (!poster) {
					mixer = new StudioMixer(FfmpegTool.binary(), StudioSound.cache());
					mixer.prepare(Studio.project);
					audioFile = output.resolveSibling("." + output.getFileName() + ".audio.raw");
					audioOut = new java.io.BufferedOutputStream(Files.newOutputStream(audioFile), 1 << 16);
				}
				StudioGameSound.clear();
				RewindSound.exporting = true;
				Studio.touch();
				state = State.RENDERING;
				message = poster ? "Drawing the thumbnail" : "Rendering";
				writer = Thread.ofPlatform().daemon().name("velo-studio-export").start(StudioExport::write);
			} catch (Exception e) {
				fail("Couldn't start: " + e.getMessage(), e);
			}
		}));
	}

	/** Stops and throws away what is there. */
	static void cancel() {
		if (!busy()) {
			state = State.IDLE;
			return;
		}
		aborted = true;
		if (state == State.PREPARING) {
			state = State.IDLE;
			return;
		}
		Process proc = process;
		Path out = output;
		Thread w = writer;
		stop();
		state = State.IDLE;
		message = "";
		Thread.ofVirtual().start(() -> {
			try {
				if (proc != null) {
					proc.destroyForcibly();
				}
				if (w != null) {
					w.join(5000);
				}
				if (out != null) {
					Files.deleteIfExists(out);
				}
				if (audioFile != null) {
					Files.deleteIfExists(audioFile);
				}
			} catch (Exception ignored) {
			}
			drain();
		});
	}

	static void reset() {
		if (!busy()) {
			state = State.IDLE;
			message = "";
		}
	}

	// Everything the game was lent goes back.
	private static void stop() {
		resize(false);
		windowW = 0;
		leaveClock();
		RewindSound.exporting = false;
		RewindApply.previewTick = -1;
		Studio.forced = null;
		Studio.other = null;
		dropRing();
		PENDING.clear();
		StudioGameSound.clear();
		RewindPlayer p = RewindPlayer.current();
		if (p != null) {
			p.hold(true);
		}
		if (audioOut != null) {
			try {
				audioOut.close();
			} catch (java.io.IOException ignored) {
			}
			audioOut = null;
		}
		if (mixer != null) {
			mixer.close();
			mixer = null;
		}
		Studio.touch();
	}

	private static void fail(String why, Throwable e) {
		Studio.LOG.warn("Rewind Studio export: {}", why, e);
		MinecraftClient.getInstance().execute(() -> {
			if (state == State.RENDERING) {
				stop();
			}
			state = State.FAILED;
			message = why;
			Process proc = process;
			if (proc != null) {
				proc.destroyForcibly();
			}
			drain();
		});
	}

	private static void drain() {
		for (Object[] f = QUEUE.poll(); f != null; f = QUEUE.poll()) {
			FrameCapture.release((ByteBuffer) f[0]);
		}
	}

	// ---- frames ----

	private static boolean settling;
	/** Counts up with every export: a frame that arrives late never ends up in the next one. */
	private static volatile int job;
	private static boolean jumped;
	private static long since;
	private static long waitMedia;
	private static int stood;
	private static int misses;
	private static long lastNanos;
	private static boolean captured;

	private static String ringFor;
	private static boolean tail;
	private static int ringFirst;
	private static int ringCount;
	private static int ringStep = 1;
	private static int tailFrame;
	private static StudioPass.Picture[] ring;
	private static final Map<Integer, float[]> PENDING = new HashMap<>();

	private static void dropRing() {
		if (ring != null) {
			for (StudioPass.Picture p : ring) {
				if (p != null) {
					p.close();
				}
			}
		}
		ring = null;
		ringFor = null;
		tail = false;
	}

	private static boolean world(Item i) {
		return i != null && i.kind == Kind.REWIND && !Studio.broken(i);
	}

	/** Every drawn frame of the game while it renders: takes it if it is the one the video needs next. */
	static void frame() {
		long now = System.nanoTime();
		double real = Math.min(50, (now - lastNanos) / 1e6);
		lastNanos = now;
		StudioProject p = Studio.project;
		if (p == null) {
			cancel();
			return;
		}
		if (ClientCompat.framebufferWidth() != outW || ClientCompat.framebufferHeight() != outH) {
			// started in the middle of a frame: the next one has the video's size
			return;
		}
		try {
			step(p, real);
		} catch (Exception e) {
			fail("Rendering failed: " + e.getMessage(), e);
		}
		resize(false);
	}

	private static void step(StudioProject p, double real) {
		if (mixer != null && mixer.loading()) {
			message = "Reading the sounds";
			virtualMs += real;
			return;
		}
		double t = frame / (double) fps;
		StudioProject.Shot s = p.shot(t);
		boolean both = s.transition() && world(s.a()) && world(s.b());
		if (both && !s.b().id.equals(ringFor)) {
			// two recordings at once: the end of the first is drawn ahead and kept
			dropRing();
			ringFor = s.b().id;
			ringFirst = tailFrame = frame;
			ringCount = 1;
			while (!poster && frame + ringCount < first + total && s.b() == p.shot((frame + ringCount) / (double) fps).b()
					&& p.shot((frame + ringCount) / (double) fps).transition()) {
				ringCount++;
			}
			int room = (int) Math.max(4, Math.min(64, 700_000_000L / ((s.b().trans.look.deep() ? 8L : 4L) * outW * outH)));
			ringStep = (ringCount + room - 1) / room;
			ring = new StudioPass.Picture[(ringCount + ringStep - 1) / ringStep];
			tail = true;
			Studio.touch();
			settle(true);
		} else if (!both && ringFor != null) {
			dropRing();
		}
		Item want = both ? tail ? s.a() : s.b() : Studio.wanted(s);
		Studio.forced = both ? want : null;
		double at = tail ? tailFrame / (double) fps : t;
		if (!follow(want, at, real)) {
			return;
		}
		if (tail) {
			int k = tailFrame - ringFirst;
			if (k % ringStep == 0) {
				ring[k / ringStep] = Studio.tail(want, at);
			}
			if (!poster) {
				float[] sound = sound(want, p.shot(at), at, tailFrame);
				if (sound != null) {
					PENDING.put(tailFrame, sound);
				}
			}
			move(want, at, at + 1.0 / fps);
			if (++tailFrame >= ringFirst + ringCount) {
				tail = false;
				Studio.touch();
				settle(true);
			}
			return;
		}
		Studio.other = both ? ring[Math.min(ring.length - 1, (frame - ringFirst) / ringStep)] : null;
		if (Studio.loading(t)) {
			if (waitMedia == 0) {
				waitMedia = System.nanoTime();
			}
			// drawing is what makes them load
			captured = true;
			Studio.draw(t);
			if (System.nanoTime() - waitMedia < 20_000_000_000L && Studio.loading(t)) {
				return;
			}
		}
		waitMedia = 0;
		captured = false;
		Studio.draw(t);
		if (!captured) {
			return;
		}
		if (!poster) {
			sound(p, want, s, t);
		}
		move(want, t, t + 1.0 / fps);
		frame++;
		if (frame >= first + total) {
			finish();
		}
	}

	/** The second of the video the world shows now. */
	static double at() {
		return (tail ? tailFrame : frame) / (double) Math.max(1, fps);
	}

	/** Whether a thumbnail is being made. */
	static boolean poster() {
		return active() && poster;
	}

	/**
	 * From {@link Studio#draw}, when the picture is complete; true when it was taken. A see-through thumbnail comes twice:
	 * {@code side} 1 on black, then 2 on white.
	 */
	static boolean capture(int side) {
		if (captured != (side == 2)) {
			return false;
		}
		int mine = job;
		captured = FrameCapture.grab((rgba, w, h) -> {
			try {
				while (mine == job && !aborted && (state == State.RENDERING || state == State.FINISHING)) {
					if (QUEUE.offer(new Object[] {rgba, w, h, side}, 200, TimeUnit.MILLISECONDS)) {
						return;
					}
				}
			} catch (InterruptedException ignored) {
			}
			FrameCapture.release(rgba);
		}, 8192);
		return captured;
	}

	private static void settle(boolean jump) {
		settling = true;
		jumped |= jump;
		stood = 0;
		since = System.nanoTime();
	}

	// Brings the world to a moment and holds it there until it is really drawn; true when this frame shows it.
	private static boolean follow(Item want, double at, double real) {
		RewindPlayer p = RewindPlayer.current();
		if (!world(want)) {
			if (p != null) {
				p.hold(true);
			}
			settling = false;
			return true;
		}
		if (!Studio.follow(want, at)) {
			settle(true);
			virtualMs += real;
			return Studio.broken(want);
		}
		p = RewindPlayer.current();
		int length = want.clip.length;
		double tick = Math.max(0, Math.min(length, ClipTime.of(want).tick(at - want.start)));
		int whole = (int) Math.floor(tick + 1e-6);
		RewindApply.previewTick = tick;
		if (!settling) {
			double pos = p.clipPosition() + partial();
			if (Math.abs(pos - tick) < 0.15 || p.clipPosition() >= length && tick >= length - 1) {
				misses = 0;
				return true;
			}
			if (++misses > 3) {
				return true;
			}
			Studio.touch();
			settle(false);
			return false;
		}
		if (p.clipPosition() != whole) {
			Studio.touch();
			return false;
		}
		p.hold(true);
		p.setSpeed(1);
		stood++;
		double waited = (System.nanoTime() - since) / 1e9;
		if (stood < 3 || jumped && waited < 0.9 || !terrain() && waited < 8 || (!StudioBuilds.ready() || !StudioPictures.ready() || !StudioModels.ready()) && waited < 20) {
			virtualMs += 1; // (a whole tick may pass: the world is frozen)
			return false;
		}
		double d = (((tick - whole - partial()) % 1) + 1) % 1 * 50;
		if (d > 1.01 && d < 49.4) {
			virtualMs += d;
			return false;
		}
		settling = false;
		jumped = false;
		if (tick < length) {
			p.hold(false);
		}
		return false;
	}

	// The game's clock on to the next frame.
	private static void move(Item want, double from, double to) {
		if (!world(want)) {
			virtualMs += (to - from) * 1000;
			return;
		}
		ClipTime ct = ClipTime.of(want);
		double a = ct.tick(from - want.start);
		double b = ct.tick(to - want.start);
		virtualMs += Math.max(0, b - a) * 50;
		RewindApply.previewTick = b;
	}

	// ---- sound ----

	private static long sampleAt(int f) {
		return Math.round(f * (double) RATE / fps);
	}

	// The world's own sound (voices, game) for one frame of a recording's item, or null.
	private static float[] sound(Item i, StudioProject.Shot s, double t, int f) {
		RewindPlayer p = RewindPlayer.current();
		if (!world(i) || p == null) {
			return null;
		}
		int n = (int) (sampleAt(f + 1) - sampleAt(f));
		ClipTime ct = ClipTime.of(i);
		double start = p.clipStart(i.clip);
		long a = Math.round((start + ct.tick(t - i.start)) * RATE / 20);
		long b = Math.round((start + ct.tick(t + 1.0 / fps - i.start)) * RATE / 20);
		int m = (int) Math.max(1, Math.min(n * 10L, b - a));
		ByteArrayOutputStream raw = new ByteArrayOutputStream(m * 4);
		RewindSound.mixExport(a, m, raw);
		var in = ByteBuffer.wrap(raw.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer();
		float[] out = new float[n * 2];
		StudioGameSound.mix(out, n, m / (double) n, p.position());
		double gain = i.muted || i.hidden || Studio.project.laneMuted.getOrDefault(i.lane, false) ? 0
				: i.prop("volume", t - i.start) * Items.fade(i, t - i.start) * StudioMixer.duck(Studio.project, i, t);
		if (s.transition()) {
			gain *= s.a() == i ? Math.cos(s.mix() * Math.PI / 2) : Math.sin(s.mix() * Math.PI / 2);
		}
		for (int k = 0; k < n; k++) {
			double x = k * (double) m / n;
			int x0 = (int) x;
			int x1 = Math.min(m - 1, x0 + 1);
			float w = (float) (x - x0);
			for (int c = 0; c < 2; c++) {
				float v = (in.get(x0 * 2 + c) * (1 - w) + in.get(x1 * 2 + c) * w) / 32768f;
				out[k * 2 + c] = (float) ((out[k * 2 + c] + v) * gain);
			}
		}
		return out;
	}

	private static void sound(StudioProject p, Item want, StudioProject.Shot s, double t) {
		int n = (int) (sampleAt(frame + 1) - sampleAt(frame));
		float[] out = new float[n * 2];
		add(out, sound(want, s, t, frame));
		add(out, PENDING.remove(frame));
		mixer.mix(p, sampleAt(frame) / (double) RATE, n, out);
		byte[] bytes = new byte[n * 4];
		StudioMixer.pack(out, n, bytes, 1);
		try {
			audioOut.write(bytes);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	private static void add(float[] out, float[] more) {
		for (int k = 0; more != null && k < Math.min(out.length, more.length); k++) {
			out[k] += more[k];
		}
	}

	// ---- writing ----

	private static void write() {
		int done = 0;
		BufferedImage onBlack = null;
		try {
			while (!aborted && (state == State.RENDERING || !QUEUE.isEmpty() || state == State.FINISHING && done < framesDone())) {
				Object[] f = QUEUE.poll(200, TimeUnit.MILLISECONDS);
				if (f == null) {
					continue;
				}
				ByteBuffer rgba = (ByteBuffer) f[0];
				int w = (int) f[1];
				int h = (int) f[2];
				try {
					if (poster) {
						BufferedImage img = picture(rgba, w, h, outW, outH);
						if ((int) f[3] == 1) {
							onBlack = img;
							continue;
						}
						if ((int) f[3] == 2 && onBlack != null) {
							img = clear(onBlack, img);
						}
						javax.imageio.ImageIO.write(img, "png", output.toFile());
						preview = img;
						previewNo++;
					} else {
						if (process == null) {
							encoder(w, h);
						}
						if (done % 12 == 0) {
							double k = Math.min(1, 480.0 / Math.max(outW, outH));
							preview = picture(rgba, w, h, Math.max(2, (int) (outW * k)), Math.max(2, (int) (outH * k)));
							previewNo++;
						}
						rgba.position(0).limit(w * h * 4);
						while (rgba.hasRemaining()) {
							pipe.write(rgba);
						}
					}
					done++;
				} finally {
					FrameCapture.release(rgba);
				}
			}
		} catch (Exception e) {
			if (!aborted) {
				fail("Writing the video failed: " + e.getMessage(), e);
			}
		}
	}

	// The same picture on black and on white: how much the two differ is how much shows through.
	private static BufferedImage clear(BufferedImage black, BufferedImage white) {
		BufferedImage out = new BufferedImage(black.getWidth(), black.getHeight(), BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < out.getHeight(); y++) {
			for (int x = 0; x < out.getWidth(); x++) {
				int b = black.getRGB(x, y);
				int w = white.getRGB(x, y);
				int through = 0;
				for (int s = 0; s <= 16; s += 8) {
					through += Math.max(0, (w >> s & 0xFF) - (b >> s & 0xFF));
				}
				int a = 255 - Math.min(255, Math.round(through / 3f));
				int c = 0;
				for (int s = 0; a > 0 && s <= 16; s += 8) {
					c |= Math.min(255, Math.round((b >> s & 0xFF) * 255f / a)) << s;
				}
				out.setRGB(x, y, a << 24 | c);
			}
		}
		return out;
	}

	/** Rows from the bottom up, the frame cut out of the window's picture. */
	private static BufferedImage picture(ByteBuffer rgba, int w, int h, int toW, int toH) {
		int[] cut = cut(w, h);
		var px = rgba.duplicate().clear().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		BufferedImage out = new BufferedImage(toW, toH, BufferedImage.TYPE_INT_RGB);
		boolean same = cut[0] == toW && cut[1] == toH;
		int steps = same ? 1 : 3;
		for (int y = 0; y < toH; y++) {
			for (int x = 0; x < toW; x++) {
				int r = 0;
				int g = 0;
				int b = 0;
				for (int k = 0; k < steps * steps; k++) {
					int sx = cut[2] + Math.min(cut[0] - 1, (int) ((x + (k % steps + 0.5) / steps) * cut[0] / toW));
					int sy = cut[3] + Math.min(cut[1] - 1, (int) ((y + (k / steps + 0.5) / steps) * cut[1] / toH));
					int c = px.get((h - 1 - sy) * w + sx);
					r += c & 0xFF;
					g += c >> 8 & 0xFF;
					b += c >> 16 & 0xFF;
				}
				int n = steps * steps;
				out.setRGB(x, y, r / n << 16 | g / n << 8 | b / n);
			}
		}
		return out;
	}

	// Width, height, left, top of the video inside a window's picture.
	private static int[] cut(int w, int h) {
		double a = Studio.project == null ? outW / (double) outH : Studio.aspect();
		int cw = w;
		int ch = h;
		if (Math.abs(w / (double) h - a) > 0.004) {
			if (w / (double) h > a) {
				cw = (int) Math.round(h * a) & ~1;
			} else {
				ch = (int) Math.round(w / a) & ~1;
			}
		}
		return new int[] {cw, ch, (w - cw) / 2, (h - ch) / 2};
	}

	private static List<String> codec() {
		var enc = FfmpegTool.encoder(20_000);
		String name = enc == null ? "libx264" : enc.name();
		int q = switch (quality) {
			case 0 -> 25;
			case 1 -> 19;
			default -> 14;
		};
		return switch (name) {
			case "h264_nvenc" -> List.of("-c:v", "h264_nvenc", "-preset", "p6", "-rc", "vbr", "-cq", "" + q, "-b:v", "0");
			case "h264_amf" -> List.of("-c:v", "h264_amf", "-quality", "quality", "-rc", "cqp", "-qp_i", "" + (q - 1), "-qp_p", "" + (q + 1));
			case "h264_qsv" -> List.of("-c:v", "h264_qsv", "-global_quality", "" + q);
			case "h264_videotoolbox" -> List.of("-c:v", "h264_videotoolbox", "-b:v", quality == 0 ? "10000k" : quality == 1 ? "24000k" : "50000k");
			default -> List.of("-c:v", "libx264", "-preset", quality > 1 ? "medium" : "veryfast", "-crf", "" + (q - 1));
		};
	}

	private static void encoder(int w, int h) throws Exception {
		int[] cut = cut(w, h);
		String filter = "vflip" + (cut[0] == w && cut[1] == h ? "" : ",crop=" + cut[0] + ":" + cut[1] + ":" + cut[2] + ":" + cut[3])
				+ (cut[0] == outW && cut[1] == outH ? "" : ",scale=" + outW + ":" + outH + ":flags=lanczos")
				+ ",scale=out_color_matrix=bt709:out_range=tv";
		List<String> cmd = new ArrayList<>(List.of(FfmpegTool.binary().toString(), "-hide_banner", "-loglevel", "error", "-y",
				"-f", "rawvideo", "-pix_fmt", "rgba", "-video_size", w + "x" + h, "-framerate", String.valueOf(fps), "-i", "pipe:0",
				"-vf", filter, "-pix_fmt", "yuv420p"));
		cmd.addAll(codec());
		cmd.addAll(List.of("-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv",
				"-movflags", "+faststart", output.toString()));
		Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(output.resolveSibling("export.log").toFile()).start();
		pipe = Channels.newChannel(proc.getOutputStream());
		process = proc;
	}

	private static void finish() {
		state = State.FINISHING;
		message = "Saving";
		stop();
		Thread w = writer;
		int frames = framesDone();
		Thread.ofVirtual().start(() -> {
			try {
				if (w != null) {
					w.join(60_000);
				}
				boolean ok;
				if (poster) {
					ok = Files.exists(output);
				} else {
					if (pipe != null) {
						pipe.close();
					}
					ok = process != null && process.waitFor(300, TimeUnit.SECONDS) && process.exitValue() == 0 && Files.exists(output);
					if (ok) {
						message = "Adding the sound";
						mux();
					}
				}
				if (state != State.FINISHING) {
					return;
				}
				message = ok ? poster ? "Saved the thumbnail" : "Saved " + frames + " frames" : "FFmpeg couldn't finish the video (see export.log)";
				state = ok ? State.DONE : State.FAILED;
			} catch (Exception e) {
				fail("Saving failed: " + e.getMessage(), e);
			} finally {
				process = null;
				pipe = null;
				writer = null;
			}
		});
	}

	private static void mux() throws Exception {
		Path tmp = output.resolveSibling("." + output.getFileName() + ".mux.mp4");
		Process p = new ProcessBuilder(FfmpegTool.binary().toString(), "-hide_banner", "-loglevel", "error", "-y", "-i", output.toString(),
				"-f", "s16le", "-ar", String.valueOf(RATE), "-ac", "2", "-i", audioFile.toString(), "-map", "0:v", "-map", "1:a",
				"-c:v", "copy", "-c:a", "aac", "-b:a", "256k", "-movflags", "+faststart", tmp.toString())
				.redirectErrorStream(true).redirectOutput(output.resolveSibling("export-audio.log").toFile()).start();
		if (p.waitFor(300, TimeUnit.SECONDS) && p.exitValue() == 0 && Files.size(tmp) > 0) {
			Files.move(tmp, output, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		} else {
			Files.deleteIfExists(tmp);
			Studio.say("The video has no sound: FFmpeg couldn't add it (see export-audio.log)");
		}
		Files.deleteIfExists(audioFile);
	}
}
//?}
