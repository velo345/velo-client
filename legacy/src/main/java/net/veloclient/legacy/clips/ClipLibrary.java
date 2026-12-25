package net.veloclient.legacy.clips;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.velo.client.clips.FfmpegTool;
import net.veloclient.velo.client.clips.core.ClipTools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The clips on disk, in the modern mod's layout so the launcher and the other versions see them:
 * {@code velo-clips/clip-<time>.mp4|avi} with a {@code .jpg} thumbnail and a {@code .json} sidecar.
 */
public final class ClipLibrary {

	/** A clip in the list; {@code seconds} 0 = unknown. */
	public record Entry(Path file, long created, long size, double seconds, int height) {
		public String name() {
			return file.getFileName().toString();
		}
	}

	private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
	private static volatile Path dir;

	private ClipLibrary() {
	}

	/** First call on the client thread. */
	public static Path dir() {
		Path d = dir;
		if (d == null) {
			dir = d = Minecraft.getInstance().gameDir.toPath().resolve("velo-clips").toAbsolutePath().normalize();
		}
		return d;
	}

	static String newName() {
		String base = "clip-" + NAME.format(LocalDateTime.now());
		String name = base;
		for (int i = 2; Files.exists(dir().resolve(name + ".mp4")) || Files.exists(dir().resolve(name + ".avi")); i++) {
			name = base + "-" + i;
		}
		return name;
	}

	public static Path sibling(Path clip, String ext) {
		String n = clip.getFileName().toString();
		int dot = n.lastIndexOf('.');
		return clip.resolveSibling((dot < 0 ? n : n.substring(0, dot)) + ext);
	}

	static JsonObject meta(double seconds, int fps, int width, int height, String trigger, String server) {
		JsonObject meta = new JsonObject();
		meta.addProperty("createdAt", System.currentTimeMillis());
		meta.addProperty("seconds", Math.round(seconds * 10) / 10.0);
		meta.addProperty("fps", fps);
		meta.addProperty("width", width);
		meta.addProperty("height", height);
		meta.addProperty("trigger", trigger);
		if (server != null) {
			meta.addProperty("server", server);
		}
		return meta;
	}

	static void writeMeta(Path clip, JsonObject meta) throws IOException {
		Files.writeString(sibling(clip, ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(meta), StandardCharsets.UTF_8);
	}

	private static JsonObject readMeta(Path clip) {
		try {
			return new JsonParser().parse(Files.readString(sibling(clip, ".json"))).getAsJsonObject();
		} catch (Exception e) {
			return new JsonObject();
		}
	}

	/** Newest first. Reads the disk: not every frame. */
	public static List<Entry> list() {
		List<Entry> out = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir())) {
			for (Path f : files.toList()) {
				String n = f.getFileName().toString();
				if (!(n.endsWith(".mp4") || n.endsWith(".avi")) || n.endsWith(".tmp.mp4")) {
					continue;
				}
				JsonObject meta = readMeta(f);
				out.add(new Entry(f, Files.getLastModifiedTime(f).toMillis(), Files.size(f),
						meta.has("seconds") ? meta.get("seconds").getAsDouble() : 0, meta.has("height") ? meta.get("height").getAsInt() : 0));
			}
		} catch (IOException e) {
			// no clips yet
		}
		out.sort(Comparator.comparingLong(Entry::created).reversed());
		return out;
	}

	public static boolean delete(Path clip) {
		try {
			Files.deleteIfExists(clip);
			Files.deleteIfExists(sibling(clip, ".jpg"));
			Files.deleteIfExists(sibling(clip, ".json"));
			return true;
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Couldn't delete {}", clip, e);
			return false;
		}
	}

	/** Saves {@code from..to} of a clip as a new one; {@code done} gets it, or null, on a background thread. */
	public static void trim(Path clip, double from, double to, Consumer<Path> done) {
		ClipThreads.builder().daemon().name("velo-clips-trim").start(() -> {
			Path out = null;
			try {
				String n = clip.getFileName().toString();
				out = clip.resolveSibling(n.substring(0, n.lastIndexOf('.')) + "-trim-" + System.currentTimeMillis() / 1000 + ".mp4");
				Path ffmpeg = FfmpegTool.binary();
				ClipTools.trim(ffmpeg, clip, out, from, to);
				ClipTools.thumbnail(ffmpeg, out, (to - from) * 2 / 3, sibling(out, ".jpg"));
				JsonObject meta = readMeta(clip);
				meta.remove("shareUrl");
				meta.remove("shareExpires");
				meta.addProperty("seconds", Math.round((to - from) * 10) / 10.0);
				meta.addProperty("trimmedFrom", n);
				meta.addProperty("createdAt", System.currentTimeMillis());
				writeMeta(out, meta);
				done.accept(out);
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Trimming {} failed", clip, e);
				if (out != null) {
					delete(out);
				}
				done.accept(null);
			}
		});
	}

	static void thumbnail(Path ffmpeg, Path clip, double at, Path jpg) {
		try {
			ClipTools.thumbnail(ffmpeg, clip, at, jpg);
		} catch (Exception e) {
			VeloLegacy.LOGGER.debug("No thumbnail for {}", clip, e);
		}
	}

	/** The clip's length, or {@code fallback}. */
	static double seconds(Path ffmpeg, Path clip, double fallback) {
		try {
			double s = ClipTools.probe(ffmpeg, clip.toString()).seconds();
			return s > 0 ? s : fallback;
		} catch (IOException e) {
			return fallback;
		}
	}

	static void run(List<String> command, int timeoutSeconds) throws IOException, InterruptedException {
		Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
		String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
			p.destroyForcibly();
			throw new IOException("FFmpeg took too long");
		}
		if (p.exitValue() != 0) {
			throw new IOException("FFmpeg failed: " + output.lines().reduce((a, b) -> b).orElse("exit " + p.exitValue()));
		}
	}
}
