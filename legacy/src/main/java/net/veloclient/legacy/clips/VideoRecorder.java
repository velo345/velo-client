package net.veloclient.legacy.clips;

import com.google.gson.JsonObject;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.velo.client.clips.ClipAudio;
import net.veloclient.velo.client.clips.FfmpegTool;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The graphics card encoder buffer (the modern mod's engine at the free limits): frames are piped into FFmpeg,
 * which writes one-second pieces into a ring in {@code velo-clips/.buffer/}; saving joins the last pieces without
 * re-encoding, so clips are MP4 H.264 with sound.
 */
final class VideoRecorder implements Recorder {

	private record Frame(ByteBuffer pixels, int width, int height, long nanos, long slot) {
	}

	/** Sound settings; see {@link ClipAudio}. */
	record Sound(boolean desktop, float desktopVolume, boolean mic, float micVolume) {
	}

	private static final int KBPS = 6000;
	/** The previous session's writer: the next one waits for it, both use the same ring folder. */
	private static Thread previous;

	private final FrameSource source;
	private final int rate;
	private final int maxHeight;
	private final int seconds;
	private final boolean shrink;
	private final Sound sound;
	private final BlockingQueue<Frame> queue = new ArrayBlockingQueue<>(6);
	private final Thread writer;
	private volatile boolean closed;
	private Process process;
	private WritableByteChannel pipe;
	private Process audioProcess;
	private volatile ClipAudio audio;
	private int encoderWidth;
	private int encoderHeight;
	private volatile long startNanos;
	private long framesWritten;
	private long baseSlot;
	/** Encoder failures in a row: each waits longer, a failing hardware encoder is demoted, six stop the session. */
	private int failures;
	private long retryAt;
	private long encoderStartedAt;

	VideoRecorder(FrameSource source, int fps, int maxHeight, int seconds, boolean shrink, Sound sound) {
		this.source = source;
		this.rate = fps;
		this.maxHeight = maxHeight;
		this.seconds = seconds;
		this.shrink = shrink;
		this.sound = sound;
		Thread before = previous;
		writer = ClipThreads.builder().daemon().name("velo-clips-video").priority(Thread.NORM_PRIORITY - 1).start(() -> {
			try {
				if (before != null) {
					before.join(10_000);
				}
				writeLoop();
			} catch (InterruptedException ignored) {
				// shutting down
			} finally {
				stopEncoder();
				clearBuffer();
			}
		});
		previous = writer;
	}

	@Override
	public boolean wants() {
		return !closed && queue.remainingCapacity() > 0;
	}

	@Override
	public void offer(ByteBuffer pixels, int width, int height, long nanos, long slot) {
		if (closed || !queue.offer(new Frame(pixels, width, height, nanos, slot))) {
			source.recycle(pixels);
		}
	}

	@Override
	public int height() {
		return maxHeight;
	}

	@Override
	public int fps() {
		return rate;
	}

	@Override
	public double bufferedSeconds() {
		return startNanos == 0 ? 0 : Math.min(seconds, (System.nanoTime() - startNanos) / 1e9);
	}

	@Override
	public void close() {
		closed = true;
	}

	/** Game shutdown: give FFmpeg a moment to finish its files. */
	void join() {
		try {
			writer.join(5000);
		} catch (InterruptedException ignored) {
			Thread.currentThread().interrupt();
		}
	}

	private void writeLoop() throws InterruptedException {
		while (!closed) {
			Frame frame = queue.poll(200, TimeUnit.MILLISECONDS);
			if (frame == null) {
				continue;
			}
			try {
				if (process == null || !process.isAlive() || frame.width != encoderWidth || frame.height != encoderHeight) {
					if (process != null && !process.isAlive()) {
						failed("the encoder quit (exit " + process.exitValue() + ")");
					}
					if (System.nanoTime() < retryAt || closed) {
						continue;
					}
					start(frame.width, frame.height, frame.nanos);
					baseSlot = frame.slot;
					if (process == null) {
						continue;
					}
				} else if (failures > 0 && System.nanoTime() - encoderStartedAt > 30_000_000_000L) {
					failures = 0;
				}
				// by slot number: a slot nobody rendered in (a stall) repeats the last picture, so clips play in real time
				long due = frame.slot - baseSlot + 1;
				int copies = (int) Math.min(8, Math.max(0, due - framesWritten));
				for (int i = 0; i < copies; i++) {
					ByteBuffer view = frame.pixels.duplicate();
					view.position(0).limit(frame.width * frame.height * 4);
					while (view.hasRemaining()) {
						pipe.write(view);
					}
					framesWritten++;
				}
			} catch (IOException e) {
				VeloLegacy.LOGGER.debug("Clips encoder pipe failed", e);
				failed(e.getMessage());
			} finally {
				source.recycle(frame.pixels);
			}
		}
	}

	private void failed(String why) {
		stopEncoder();
		failures++;
		VeloLegacy.LOGGER.warn("Clips: encoder failure {} ({})", failures, why);
		if (failures >= 2) {
			FfmpegTool.demoteHardwareEncoder();
		}
		if (failures >= 6) {
			closed = true;
			Clips.status("Recording stopped: FFmpeg keeps failing on this PC. Turn Clips off and on to try again.");
			return;
		}
		retryAt = System.nanoTime() + Math.min(60_000L, 1000L << (failures - 1)) * 1_000_000L;
	}

	/** FFmpeg below the game's priority on Linux and macOS. */
	static List<String> command(Path ffmpeg) {
		List<String> command = new ArrayList<>();
		if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") && Files.isExecutable(Path.of("/usr/bin/nice"))) {
			command.addAll(List.of("/usr/bin/nice", "-n", "10"));
		}
		command.addAll(List.of(ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-y"));
		return command;
	}

	private static Path bufferDir() {
		return ClipLibrary.dir().resolve(".buffer");
	}

	private List<String> segmentArgs(String list, String pattern) {
		String ring = String.valueOf(seconds + 4);
		return List.of("-f", "segment", "-segment_time", "1", "-segment_wrap", ring, "-segment_format", "mpegts", "-reset_timestamps", "1",
				"-segment_list", bufferDir().resolve(list).toString(), "-segment_list_type", "csv", "-segment_list_size", ring,
				bufferDir().resolve(pattern).toString());
	}

	private void start(int width, int height, long nanos) throws IOException {
		stopEncoder();
		Path ffmpeg = FfmpegTool.binary();
		FfmpegTool.Encoder encoder = FfmpegTool.encoder(KBPS);
		if (ffmpeg == null || encoder == null) {
			retryAt = System.nanoTime() + 5_000_000_000L;
			return;
		}
		encoderStartedAt = System.nanoTime();
		FfmpegTool.quietCrashDialogs();
		Path dir = bufferDir();
		Files.createDirectories(dir);
		clearBuffer();
		List<String> command = command(ffmpeg);
		boolean vaapi = "h264_vaapi".equals(encoder.name());
		if (vaapi) {
			command.addAll(List.of("-vaapi_device", FfmpegTool.vaapiDevice()));
		}
		// frames arrive scaled, even-sized and top-down
		command.addAll(List.of("-f", "rawvideo", "-pix_fmt", "bgra", "-video_size", width + "x" + height,
				"-framerate", String.valueOf(rate), "-i", "pipe:0", "-filter_threads", "1"));
		if (vaapi) {
			command.addAll(List.of("-vf", "format=nv12,hwupload"));
		} else if (!"h264_nvenc".equals(encoder.name())) {
			command.addAll(List.of("-pix_fmt", "yuv420p"));
		}
		if (!"libx264".equals(encoder.name())) {
			command.addAll(List.of("-threads", "2"));
		}
		command.addAll(encoder.args());
		command.addAll(List.of("-g", String.valueOf(rate), "-force_key_frames", "expr:gte(t,n_forced*1)"));
		command.addAll(segmentArgs("video.csv", "v%03d.ts"));
		process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(dir.resolve("encoder.log").toFile()).start();
		pipe = Channels.newChannel(process.getOutputStream());
		encoderWidth = width;
		encoderHeight = height;
		startNanos = nanos;
		framesWritten = 0;
		Clips.status("");
		startAudio(ffmpeg);
		VeloLegacy.LOGGER.info("Clips: recording {}x{} at {} FPS with {}{}", width, height, rate, encoder.label(), audio != null ? " + sound" : "");
	}

	private void startAudio(Path ffmpeg) {
		if (!sound.desktop && !sound.mic) {
			return;
		}
		ClipAudio capture = ClipAudio.open(sound.desktop, sound.desktopVolume, sound.mic, sound.micVolume);
		if (capture == null) {
			Clips.status(sound.desktop ? "No sound source found - clips are silent" : "");
			return;
		}
		try {
			List<String> command = command(ffmpeg);
			command.addAll(List.of("-f", "s16le", "-ar", String.valueOf(ClipAudio.RATE), "-ac", "2", "-i", "pipe:0", "-c:a", "aac", "-b:a", "128k"));
			command.addAll(segmentArgs("audio.csv", "a%03d.ts"));
			audioProcess = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(bufferDir().resolve("audio.log").toFile()).start();
			capture.start(audioProcess.getOutputStream());
			audio = capture;
		} catch (IOException e) {
			capture.close();
			VeloLegacy.LOGGER.warn("Clips: sound recording failed to start", e);
		}
	}

	private void stopEncoder() {
		startNanos = 0;
		if (audio != null) {
			audio.close();
			audio = null;
		}
		if (audioProcess != null) {
			finish(audioProcess);
			audioProcess = null;
		}
		if (process != null) {
			finish(process);
			process = null;
			pipe = null;
		}
	}

	private static void finish(Process p) {
		try {
			OutputStream in = p.getOutputStream();
			in.close();
		} catch (IOException ignored) {
			// already gone
		}
		try {
			if (!p.waitFor(3, TimeUnit.SECONDS)) {
				p.destroyForcibly();
			}
		} catch (InterruptedException e) {
			p.destroyForcibly();
		}
	}

	private static void clearBuffer() {
		try (Stream<Path> files = Files.list(bufferDir())) {
			for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".ts") || p.getFileName().toString().endsWith(".csv")).toList()) {
				Files.deleteIfExists(f);
			}
		} catch (IOException ignored) {
			// nothing there yet
		}
	}

	// ---------------------------------------------------------------- saving

	private record Piece(Path file, double start, double end) {
	}

	/** A ring's finished pieces, oldest first (read again if FFmpeg was just rewriting the list). */
	private List<Piece> pieces(String list) {
		for (int attempt = 0; attempt < 3; attempt++) {
			try {
				List<Piece> all = new ArrayList<>();
				for (String line : Files.readAllLines(bufferDir().resolve(list), StandardCharsets.UTF_8)) {
					String[] parts = line.split(",");
					if (parts.length >= 3) {
						Path file = bufferDir().resolve(parts[0].replace("\"", ""));
						if (Files.exists(file)) {
							all.add(new Piece(file, Double.parseDouble(parts[1]), Double.parseDouble(parts[2])));
						}
					}
				}
				// the ring reuses file names: only the newest entry per file counts, and not the one being overwritten
				Set<Path> seen = new HashSet<>();
				List<Piece> fresh = new ArrayList<>();
				for (int i = all.size() - 1; i >= 0; i--) {
					if (seen.add(all.get(i).file)) {
						fresh.add(0, all.get(i));
					}
				}
				int keep = seconds + 2;
				return fresh.size() > keep ? new ArrayList<>(fresh.subList(fresh.size() - keep, fresh.size())) : fresh;
			} catch (Exception e) {
				try {
					Thread.sleep(30);
				} catch (InterruptedException ignored) {
					return List.of();
				}
			}
		}
		return List.of();
	}

	private static Path concatList(String name, List<Piece> pieces) throws IOException {
		StringBuilder sb = new StringBuilder();
		for (Piece piece : pieces) {
			sb.append("file '").append(piece.file.toAbsolutePath().toString().replace("'", "'\\''")).append("'\n");
		}
		Path list = bufferDir().resolve(name);
		Files.writeString(list, sb.toString(), StandardCharsets.UTF_8);
		return list;
	}

	@Override
	public void save(String trigger, String server, Consumer<Path> done) {
		long videoStart = startNanos;
		ClipAudio capture = audio;
		long audioStart = capture == null ? 0 : capture.startNanos();
		int width = encoderWidth;
		int height = encoderHeight;
		ClipThreads.builder().daemon().name("velo-clips-save").start(() -> {
			try {
				List<Piece> pick = pieces("video.csv");
				if (videoStart == 0 || pick.isEmpty()) {
					done.accept(null);
					return;
				}
				Files.createDirectories(ClipLibrary.dir());
				String name = ClipLibrary.newName();
				Path out = ClipLibrary.dir().resolve(name + ".mp4");
				Path ffmpeg = FfmpegTool.binary();
				List<String> command = new ArrayList<>(List.of(ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-y",
						"-f", "concat", "-safe", "0", "-i", concatList("video.txt", pick).toString()));
				// the sound pieces that overlap the picture, shifted so both start at the same moment
				double from = videoStart / 1e9 + pick.get(0).start;
				double to = videoStart / 1e9 + pick.get(pick.size() - 1).end;
				List<Piece> heard = capture == null ? List.of() : pieces("audio.csv").stream()
						.filter(a -> audioStart / 1e9 + a.end > from && audioStart / 1e9 + a.start < to).toList();
				if (!heard.isEmpty()) {
					double offset = audioStart / 1e9 + heard.get(0).start - from;
					command.addAll(List.of("-itsoffset", String.format(Locale.ROOT, "%.3f", offset), "-f", "concat", "-safe", "0",
							"-i", concatList("audio.txt", heard).toString(), "-map", "0:v", "-map", "1:a", "-shortest", "-bsf:a", "aac_adtstoasc"));
				}
				command.addAll(List.of("-c", "copy", "-movflags", "+faststart", out.toString()));
				try {
					ClipLibrary.run(command, 120);
				} catch (IOException soundTrouble) {
					// FFmpeg may complain about a cut-off sound piece and still write the clip
					if (heard.isEmpty() || !Files.exists(out) || Files.size(out) == 0) {
						throw soundTrouble;
					}
				}
				double length = ClipLibrary.seconds(ffmpeg, out, pick.size());
				ClipLibrary.thumbnail(ffmpeg, out, length * 2 / 3, ClipLibrary.sibling(out, ".jpg"));
				JsonObject meta = ClipLibrary.meta(length, rate, width, height, trigger, server);
				meta.addProperty("pro", true);
				meta.addProperty("audio", !heard.isEmpty());
				ClipLibrary.writeMeta(out, meta);
				done.accept(out);
				if (shrink) {
					shrink(out);
				}
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Saving a clip failed", e);
				done.accept(null);
			}
		});
	}

	/** Saved clips shrink in the background; the smaller copy replaces the original only when done and smaller. */
	private static void shrink(Path clip) {
		Path smaller = clip.resolveSibling(clip.getFileName().toString().replace(".mp4", ".small.tmp.mp4"));
		try {
			List<String> command = command(FfmpegTool.binary());
			command.addAll(List.of("-i", clip.toString(), "-vf", "hqdn3d=2:1.5:3:3,scale=-2:'min(1080,ih)':flags=lanczos",
					"-c:v", "libx264", "-preset", "medium", "-tune", "animation", "-crf", "28", "-maxrate", "4000k", "-bufsize", "8000k",
					"-pix_fmt", "yuv420p", "-profile:v", "high", "-threads", String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors() / 2)),
					"-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart", smaller.toString()));
			ClipLibrary.run(command, 1800);
			// deleted while it was shrinking: it stays deleted
			if (Files.exists(clip) && Files.size(smaller) < Files.size(clip)) {
				Files.move(smaller, clip, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (Exception e) {
			VeloLegacy.LOGGER.debug("Couldn't compress {}", clip, e);
		} finally {
			try {
				Files.deleteIfExists(smaller);
			} catch (IOException ignored) {
				// left behind
			}
		}
	}
}
