package net.veloclient.server;

import io.github.jaredmdobson.concentus.OpusDecoder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The minute of party voice a player attached to a report ({@code data/voice-reports/<reportId>.vclip}): the Opus frames
 * as the relay had them in RAM, kept only so staff can listen, deleted when the report is handled or after
 * {@value #RETENTION_DAYS} days. Staff get it as a mixed (or one-speaker) WAV, decoded here with Concentus.
 */
final class VoiceClips {

	static final int RETENTION_DAYS = 30;
	private static final int MAGIC = 0x56434C50; // VCLP
	private static final int RATE = 48_000;
	private static final int FRAME = 960;

	private final Path dir;

	VoiceClips(Path dataDir) {
		this.dir = dataDir == null ? null : dataDir.resolve("voice-reports");
	}

	private Path file(String reportId) {
		if (dir == null || reportId == null || !reportId.matches("[A-Za-z0-9_-]{1,64}")) {
			return null;
		}
		return dir.resolve(reportId + ".vclip");
	}

	/** Stores the frames for a report; returns how many seconds they span (0 = nothing stored). */
	synchronized int save(String reportId, List<VoiceService.Frame> frames) throws IOException {
		Path f = file(reportId);
		if (f == null || frames.isEmpty()) {
			return 0;
		}
		Files.createDirectories(dir);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeInt(1);
			out.writeInt(frames.size());
			for (VoiceService.Frame frame : frames) {
				out.writeLong(frame.at());
				byte[] uuid = new byte[16];
				VoiceService.putUuid(uuid, 0, frame.speaker());
				out.write(uuid);
				out.writeInt(frame.seq());
				out.writeShort(frame.opus().length);
				out.write(frame.opus());
			}
		}
		Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
		Files.write(tmp, bytes.toByteArray());
		Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		long span = frames.get(frames.size() - 1).at() - frames.get(0).at();
		return (int) Math.max(1, Math.round(span / 1000.0));
	}

	synchronized List<VoiceService.Frame> load(String reportId) throws IOException {
		Path f = file(reportId);
		if (f == null || !Files.exists(f)) {
			return List.of();
		}
		List<VoiceService.Frame> frames = new ArrayList<>();
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(f)))) {
			if (in.readInt() != MAGIC || in.readInt() != 1) {
				throw new IOException("not a voice clip");
			}
			int count = in.readInt();
			for (int i = 0; i < count; i++) {
				long at = in.readLong();
				byte[] uuid = new byte[16];
				in.readFully(uuid);
				int seq = in.readInt();
				byte[] opus = new byte[in.readUnsignedShort()];
				in.readFully(opus);
				frames.add(new VoiceService.Frame(at, VoiceService.getUuid(uuid, 0), seq, opus));
			}
		}
		return frames;
	}

	synchronized void delete(String reportId) {
		Path f = file(reportId);
		if (f != null) {
			try {
				Files.deleteIfExists(f);
			} catch (IOException e) {
				System.out.println("[voice] could not delete " + f + ": " + e.getMessage());
			}
		}
	}

	/** Deletes clips older than the retention (called hourly). */
	synchronized void sweep() {
		if (dir == null || !Files.isDirectory(dir)) {
			return;
		}
		long cutoff = System.currentTimeMillis() - RETENTION_DAYS * 86_400_000L;
		try (var files = Files.list(dir)) {
			for (Path f : files.toList()) {
				if (Files.getLastModifiedTime(f).toMillis() < cutoff) {
					Files.deleteIfExists(f);
				}
			}
		} catch (IOException e) {
			System.out.println("[voice] clip sweep failed: " + e.getMessage());
		}
	}

	/** Who talks in the clip (uuid -> seconds of audio). */
	static Map<String, Integer> speakers(List<VoiceService.Frame> frames) {
		Map<String, Integer> counts = speakerFrames(frames);
		counts.replaceAll((k, v) -> Math.max(1, v / 50));
		return counts;
	}

	private static Map<String, Integer> speakerFrames(List<VoiceService.Frame> frames) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (VoiceService.Frame f : frames) {
			counts.merge(f.speaker(), 1, Integer::sum);
		}
		return counts;
	}

	/**
	 * The clip as a 48 kHz mono WAV: every speaker decoded in sequence order and placed on the timeline where the
	 * relay received it (small jitter is absorbed so a speaker's frames stay continuous). {@code only} = one speaker.
	 */
	static byte[] wav(List<VoiceService.Frame> frames, String only) {
		if (frames.isEmpty()) {
			return wavBytes(new short[0], 0);
		}
		long start = frames.get(0).at();
		long end = frames.get(frames.size() - 1).at();
		int most = 0;
		for (int count : speakerFrames(frames).values()) {
			most = Math.max(most, count);
		}
		// frames that arrived in a burst still need their full length after one another
		int total = (int) Math.min(RATE * 70L, Math.max((end - start) * RATE / 1000, 0) + (long) most * FRAME + FRAME * 4);
		int[] mix = new int[total];
		Map<String, OpusDecoder> decoders = new HashMap<>();
		Map<String, Integer> cursors = new HashMap<>();
		Map<String, Integer> lastSeq = new HashMap<>();
		short[] pcm = new short[FRAME];
		for (VoiceService.Frame f : frames) {
			if (only != null && !only.equals(f.speaker())) {
				continue;
			}
			try {
				OpusDecoder decoder = decoders.get(f.speaker());
				if (decoder == null) {
					decoder = new OpusDecoder(RATE, 1);
					decoders.put(f.speaker(), decoder);
				}
				int n = decoder.decode(f.opus(), 0, f.opus().length, pcm, 0, FRAME, false);
				int at = (int) ((f.at() - start) * RATE / 1000);
				Integer cursor = cursors.get(f.speaker());
				Integer prev = lastSeq.get(f.speaker());
				// continuous talk: right after the previous frame; after a pause: where it arrived
				if (cursor != null && prev != null && f.seq() == prev + 1 && at - cursor < RATE / 5) {
					at = cursor;
				}
				for (int i = 0; i < n && at + i < total; i++) {
					if (at + i >= 0) {
						mix[at + i] += pcm[i];
					}
				}
				cursors.put(f.speaker(), at + n);
				lastSeq.put(f.speaker(), f.seq());
			} catch (Exception e) {
				// a damaged frame: skip it
			}
		}
		short[] out = new short[total];
		for (int i = 0; i < total; i++) {
			out[i] = (short) Math.max(-32768, Math.min(32767, mix[i]));
		}
		return wavBytes(out, total);
	}

	private static byte[] wavBytes(short[] pcm, int length) {
		ByteBuffer b = ByteBuffer.allocate(44 + length * 2).order(ByteOrder.LITTLE_ENDIAN);
		b.putInt(0x46464952).putInt(36 + length * 2).putInt(0x45564157);
		b.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
		b.putInt(0x61746164).putInt(length * 2);
		for (int i = 0; i < length; i++) {
			b.putShort(pcm[i]);
		}
		return b.array();
	}
}
