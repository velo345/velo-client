package net.veloclient.legacy.clips;

import net.minecraft.client.Minecraft;
import net.minecraft.client.options.ServerListEntry;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.velo.client.clips.FfmpegTool;

import java.nio.file.Path;

/**
 * The replay buffer: picks the recorder (graphics card encoder when the PC has one, else the in-memory one), feeds
 * it frames on a fixed 1/fps grid and saves on request. Everything here runs on the client thread.
 */
public final class Clips {

	/** What the module's settings ask for. */
	public record Settings(int seconds, int fps, int height, float quality, boolean graphicsCard, boolean shrink,
			boolean desktopSound, float desktopVolume, boolean micSound, float micVolume) {
	}

	private static final FrameSource SOURCE = new GlFrameSource();
	/** 0 unknown, 1 checking, 2 graphics card encoder, 3 none. */
	private static volatile int hardware;
	private static volatile String status = "";
	private static Settings settings;
	private static boolean videoBackend;
	private static Recorder recorder;
	private static long gridOrigin;
	private static long lastSlot = -1;

	private Clips() {
	}

	public static boolean active() {
		return recorder != null;
	}

	/** What is going on, for the Clips screen ("" when all is well). */
	public static String status() {
		return FfmpegTool.downloading() ? "Downloading FFmpeg..." : status;
	}

	static void status(String text) {
		status = text;
	}

	public static double bufferedSeconds() {
		return recorder == null ? 0 : recorder.bufferedSeconds();
	}

	/** True when clips have sound and MP4 (the graphics card encoder is in use). */
	public static boolean graphicsCard() {
		return recorder != null && videoBackend;
	}

	/** Starts, restarts or keeps the recorder; cheap when nothing changed. */
	public static void apply(Settings wanted) {
		if (wanted.graphicsCard && hardware == 0) {
			probe();
		}
		boolean video = wanted.graphicsCard && hardware == 2;
		if (recorder != null && wanted.equals(settings) && video == videoBackend) {
			return;
		}
		if (!SOURCE.supported()) {
			status = "This graphics card can't record (needs OpenGL 3.0)";
			return;
		}
		close();
		settings = wanted;
		videoBackend = video;
		recorder = video
				? new VideoRecorder(SOURCE, Math.min(30, wanted.fps), Math.min(720, wanted.height), wanted.seconds, wanted.shrink,
						new VideoRecorder.Sound(wanted.desktopSound, wanted.desktopVolume, wanted.micSound, wanted.micVolume))
				: new RingRecorder(SOURCE, wanted.fps, wanted.height, wanted.seconds, wanted.quality);
		gridOrigin = 0;
	}

	/** Module off: the buffer is dropped, FFmpeg ends and the graphics card buffers are freed. */
	public static void stop() {
		if (recorder == null) {
			return;
		}
		close();
		SOURCE.release();
		status = "";
	}

	private static void close() {
		if (recorder != null) {
			recorder.close();
			recorder = null;
		}
	}

	public static void shutdown() {
		Recorder r = recorder;
		close();
		if (r instanceof VideoRecorder video) {
			video.join();
		}
	}

	private static void probe() {
		hardware = 1;
		FfmpegTool.ensure(problem -> {
			if (problem != null) {
				hardware = 3;
				return;
			}
			ClipThreads.builder().daemon().name("velo-clips-encoder-probe").start(() -> {
				FfmpegTool.Encoder encoder = FfmpegTool.encoder(6000);
				hardware = encoder != null && !"libx264".equals(encoder.name()) ? 2 : 3;
				VeloLegacy.LOGGER.info("Clips: {}", hardware == 2 ? "recording on the graphics card (" + encoder.label() + ")"
						: "no graphics card encoder - the in-memory buffer");
			});
		});
	}

	/** End of every finished frame, before it is shown. */
	public static void frame(Minecraft mc) {
		Recorder r = recorder;
		if (r == null || mc.player == null || mc.width < 2 || mc.height < 2) {
			return;
		}
		long now = System.nanoTime();
		if (gridOrigin == 0) {
			gridOrigin = now;
			lastSlot = -1;
		}
		long slot = (now - gridOrigin) * r.fps() / 1_000_000_000L;
		if (slot <= lastSlot) {
			return;
		}
		lastSlot = slot;
		if (!r.wants()) {
			return;
		}
		int height = Math.max(2, Math.min(mc.height, r.height()) & ~1);
		int width = Math.max(2, Math.round(mc.width * (height / (float) mc.height)) & ~1);
		try {
			SOURCE.grab(mc.width, mc.height, width, height, now, slot, r::offer);
		} catch (Throwable t) {
			// a graphics hiccup must never take the game down: stop instead of failing every frame
			VeloLegacy.LOGGER.warn("Clip recording stopped: frame capture failed", t);
			status = "Recording stopped: frame capture failed";
			close();
		}
	}

	/** F8: saves the buffer and says so. */
	public static void saveNow() {
		Minecraft mc = Minecraft.getInstance();
		Recorder r = recorder;
		if (r == null) {
			ClipToast.show("Clips are off", "Turn on the Clips module to keep a replay buffer.");
			return;
		}
		double buffered = r.bufferedSeconds();
		ServerListEntry server = mc.isSingleplayer() ? null : mc.getCurrentServerEntry();
		r.save("key", server == null ? null : server.ip, file -> mc.executeTask(() -> {
			if (file != null) {
				ClipToast.show("Clip saved", String.format(java.util.Locale.ROOT, "%.0f seconds - R-Shift > Menu > Clips", buffered));
			} else {
				ClipToast.show("Nothing to save yet", "The replay buffer is still empty.");
			}
		}));
	}

	/** For tests: the newest clip saved by this session. */
	public static Path newest() {
		var list = ClipLibrary.list();
		return list.isEmpty() ? null : list.get(0).file();
	}
}
