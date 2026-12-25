package net.veloclient.velo.devbuild.rewind.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Turns text into a voice and a voice into words. Free voices and the listening run on this PC (their files are loaded
 * once, when first used); ElevenLabs voices need the user's own key, which stays in a file of its own.
 */
public final class Voices {

	private static final String BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/";

	/** Something loaded once: the program, voices, or what it needs to understand speech. */
	public record Pack(String id, String name, String url, String sha256, int mb) {
	}

	/** A voice to pick. {@code id} is what projects save. */
	public record Voice(String id, String name, String language, String note, String pack, int speaker, String code) {
		public boolean eleven() {
			return id.startsWith("eleven:");
		}
	}

	/** Work in the background, for the progress bar. */
	public static final class Job {
		public volatile String what = "Starting";
		/** 0..1, below 0 = no idea how long. */
		public volatile double progress = -1;
		public volatile String problem;
		public volatile boolean done;
		private volatile boolean cancelled;
		private volatile Process process;

		public void cancel() {
			cancelled = true;
			Process p = process;
			if (p != null) {
				p.destroyForcibly();
			}
		}

		public boolean cancelled() {
			return cancelled;
		}

		void check() throws IOException {
			if (cancelled) {
				throw new IOException("Stopped");
			}
		}

		void say(String w, double p) {
			what = w;
			progress = p;
		}
	}

	/** A finished voice line. */
	public record Spoken(Path file, List<Speech.Word> words, boolean guessed) {
	}

	private static final Map<String, Pack> PACKS = new LinkedHashMap<>();
	private static final List<Voice> FREE = new ArrayList<>();

	private static void pack(String id, String name, String path, String sha, int mb) {
		PACKS.put(id, new Pack(id, name, BASE + path, sha, mb));
	}

	private static void kokoro(int speaker, String name, String language, String note, String code) {
		FREE.add(new Voice("free:kokoro:" + speaker, name, language, note, "kokoro", speaker, code));
	}

	private static void piper(String file, String name, String language, String note, int mb, String sha) {
		pack(file, name, "tts-models/vits-piper-" + file + "-int8.tar.bz2", sha, mb);
		FREE.add(new Voice("free:" + file + ":0", name, language, note, file, 0, ""));
	}

	/** Recognition: understands 25 languages, big; or ten languages, small. */
	public static final String EAR_BEST = "ear-best";
	public static final String EAR_SMALL = "ear-small";

	static {
		String v = "v1.13.8/sherpa-onnx-v1.13.8-";
		pack("tool-linux-x64", "Voice engine", v + "linux-x64-shared.tar.bz2", "c0bdb7907d3a74bba1d55d22bf4d9fa75586cf1530614ebe88a27b9118e015c4", 28);
		pack("tool-linux-arm64", "Voice engine", v + "linux-aarch64-shared-cpu.tar.bz2", "4e3734f82bc1379fd91f219f5869c7e9d03b7a4f7561907d8abca4849c51a789", 28);
		pack("tool-mac-arm64", "Voice engine", v + "osx-arm64-shared.tar.bz2", "b10e5c7e2c30ea03de9c442655d14860d9edc475c6251d58a8f5f06e913a1d56", 20);
		pack("tool-mac-x64", "Voice engine", v + "osx-x64-shared.tar.bz2", "54aad64acee9d2d596535a6080d6f22602a720af5460e1d50461b1e1b06bee40", 22);
		pack("tool-win-x64", "Voice engine", v + "win-x64-shared-MT-Release.tar.bz2", "6dffdc715a4465b989446a6105265d2cb345e7101591a17d35534b6758f6e8df", 24);
		pack("tool-win-arm64", "Voice engine", v + "win-arm64-shared-MT-Release.tar.bz2", "455ea18dc44aea188b4f7976037dea3d77e3f8d7afe0760f34244a7a0db53c4c", 23);
		pack(EAR_BEST, "Speech recognition", "asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2", "45894326b0394a80b928be7f80dad937e94275acd0ebbd8de356c95f4d539f9d", 488);
		pack(EAR_SMALL, "Speech recognition (small)", "asr-models/sherpa-onnx-nemo-fast-conformer-transducer-be-de-en-es-fr-hr-it-pl-ru-uk-20k-int8.tar.bz2",
				"06072bad277f0f4c29cc866d7c62b0e47936da39afafeae453faa925025ccad6", 106);
		pack("kokoro", "Kokoro voices", "tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2", "72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653", 132);

		String us = "English (US)";
		kokoro(3, "Heart", us, "Warm, the best one", "us");
		kokoro(2, "Bella", us, "Lively", "us");
		kokoro(16, "Michael", us, "Calm narrator", "us");
		kokoro(14, "Fenrir", us, "Strong", "us");
		kokoro(18, "Puck", us, "Cheeky", "us");
		kokoro(17, "Onyx", us, "Deep", "us");
		kokoro(11, "Adam", us, "Deep and dry", "us");
		kokoro(12, "Echo", us, "Clear", "us");
		kokoro(13, "Eric", us, "Friendly", "us");
		kokoro(15, "Liam", us, "Young", "us");
		kokoro(19, "Santa", us, "Ho ho ho", "us");
		kokoro(6, "Nicole", us, "Whispers", "us");
		kokoro(9, "Sarah", us, "Even", "us");
		kokoro(7, "Nova", us, "Bright", "us");
		kokoro(5, "Kore", us, "Firm", "us");
		kokoro(1, "Aoede", us, "Soft", "us");
		kokoro(0, "Alloy", us, "Neutral", "us");
		kokoro(4, "Jessica", us, "Quick", "us");
		kokoro(8, "River", us, "Relaxed", "us");
		kokoro(10, "Sky", us, "Light", "us");
		String gb = "English (UK)";
		kokoro(21, "Emma", gb, "Elegant", "gb");
		kokoro(22, "Isabella", gb, "Clear", "gb");
		kokoro(20, "Alice", gb, "Young", "gb");
		kokoro(23, "Lily", gb, "Soft", "gb");
		kokoro(26, "George", gb, "Documentary", "gb");
		kokoro(25, "Fable", gb, "Storyteller", "gb");
		kokoro(24, "Daniel", gb, "News", "gb");
		kokoro(27, "Lewis", gb, "Deep", "gb");
		piper("de_DE-thorsten-medium", "Thorsten", "German", "Clear and quick", 20, "07e240b7b9c1fc9211d5a69512f8cbe11b3286c2ed79c15c076ac6ed427fdf13");
		piper("de_DE-thorsten-high", "Thorsten HD", "German", "Finer, slower to make", 35, "cc6f0abde2b9d5811c9e692b0f625c3de2a0687383fd4a571f547e6dd0ca4823");
		piper("de_DE-kerstin-low", "Kerstin", "German", "Calm", 20, "bcd8039667940cf2efc939b844f4b33d0823096572fcc1a8caaa2faa77f3379c");
		pack("de_DE-thorsten_emotional-medium", "Thorsten with feelings", "tts-models/vits-piper-de_DE-thorsten_emotional-medium-int8.tar.bz2",
				"e522bea5bb42d8f572b85a39ccb2d7ec114d6c2838c198827aadaeea3d31822a", 23);
		String[] moods = {"Amused", "Angry", "Disgusted", "Drunk", "Neutral", "Sleepy", "Surprised", "Whisper"};
		for (int i = 0; i < moods.length; i++) {
			if (i != 4) {
				FREE.add(new Voice("free:de_DE-thorsten_emotional-medium:" + i, "Thorsten " + moods[i].toLowerCase(Locale.ROOT), "German", moods[i],
						"de_DE-thorsten_emotional-medium", i, ""));
			}
		}
		piper("en_US-john-medium", "John", us, "Plain, small download", 20, "2ea2f6cf88bba033be71c941d00cd4d2af35d23655b5d68b7fe8239d519f17b4");
		piper("en_US-kristin-medium", "Kristin", us, "Plain, small download", 20, "16289d7ee8e6b2311a0a0af6531a55f498f82499644a1bb6fddb991fe6fa950c");
		piper("en_US-norman-medium", "Norman", us, "Old radio, small download", 20, "cb481a514bc213ccf3899391c0f27fdcc4e4b814ec30496f28089a027b5aa01b");
		piper("en_US-joe-medium", "Joe", us, "Plain, small download", 20, "644527f29eca0ada5595d7b6e4daf6388f5ac0c4870b4d42996a6687fcefeb37");
		piper("en_US-bryce-medium", "Bryce", us, "Plain, small download", 20, "89cd4f464c91579440565927bfca9d26555f577c4e37431167568c934fdb82f6");
		piper("en_GB-cori-medium", "Cori", gb, "Plain, small download", 20, "169ca8aff3adb271f009a4924c99928a811dbf2b52eaca2dbb460e8c34478c93");
		kokoro(28, "Dora", "Spanish", "Lively", "es");
		kokoro(29, "Alex", "Spanish", "Calm", "es");
		piper("es_ES-davefx-medium", "Dave", "Spanish", "Spain, small download", 20, "8bb8ac1cefb727caec9bd9c6c3185c673c8b42c53bd29bb25d5a7715dac37125");
		piper("es_MX-ald-medium", "Aldo", "Spanish", "Mexico, small download", 20, "447e82d080719409db08e54a4b6eec2e4b6ba850b98dcaf09d3fc67bf30ff692");
		kokoro(30, "Siwis", "French", "Clear", "fr");
		piper("fr_FR-siwis-medium", "Siwis light", "French", "Small download", 20, "3909cff9b3cfd4820c66aa13bf554315c82e34899c161f0b446ece372bc4b5ec");
		kokoro(35, "Sara", "Italian", "Clear", "it");
		kokoro(36, "Nicola", "Italian", "Calm", "it");
		piper("it_IT-paola-medium", "Paola", "Italian", "Small download", 20, "2b975ed305391c056944a4dde67ee754dd824099503a860295bb4c1d724662d8");
		kokoro(42, "Dora", "Portuguese (Brazil)", "Clear", "pt-br");
		kokoro(43, "Alex", "Portuguese (Brazil)", "Calm", "pt-br");
		piper("pt_BR-faber-medium", "Faber", "Portuguese (Brazil)", "Small download", 20, "dbc8b1d7d729fd417ea78a350ed35696c928770ac93513d3f507bd4e88eee3fd");
		piper("pl_PL-gosia-medium", "Gosia", "Polish", "Clear", 20, "72acac4c4b031725c41a61b3af0314a3d30e1ec2cd83ee410ea5f9e6d2d9d4fb");
		piper("pl_PL-darkman-medium", "Darkman", "Polish", "Deep", 20, "0ec47b7d591e48913da887ea7e81287f4ef621d9c5aa1848700d2d736ed3f99c");
		piper("nl_NL-pim-medium", "Pim", "Dutch", "Clear", 20, "10433635e34020dced7067b84880c2c7b91c1b9b861e9be8b1a832ead891880e");
		piper("nl_NL-ronnie-medium", "Ronnie", "Dutch", "Calm", 20, "eb16022c9c8ee48b75dc833e8a8b04e08730929ea68cde9b67e2dc712f988978");
		piper("ru_RU-denis-medium", "Denis", "Russian", "Clear", 20, "d710e29eb7854c42461d16d65d3cef753cc559639ca75806edc75ba71f23af66");
		piper("uk_UA-ukrainian_tts-medium", "Lada", "Ukrainian", "Clear", 20, "9e3e20f311e3c486d989c3d481d9537741deb7beaeed1aa63c737574498b1e75");
		piper("sv_SE-nst-medium", "Nst", "Swedish", "Clear", 20, "ac568458aac847d44b7945ba06f9b352122ae718b50b43af924a7ded8be1a933");
		piper("cs_CZ-jirka-medium", "Jirka", "Czech", "Clear", 20, "45377b35ce823eaac5d76a5530b48fb5ad386a4e07db6ff36aa7c417d6bd0a6d");
		piper("da_DK-talesyntese-medium", "Tale", "Danish", "Clear", 20, "83c5b433e97c86109d659d7adcfc865bdf5bc570baa1e1ce8357f4fbf7346a7e");
		piper("fi_FI-harri-medium", "Harri", "Finnish", "Clear", 20, "b69b4c4465787dd4b9778d16b812ed7577a4051551cd87b88e0762309499c3c5");
		kokoro(47, "Xiaoxiao", "Chinese", "Lively", "zh");
		kokoro(50, "Yunxi", "Chinese", "Young", "zh");
		kokoro(31, "Alpha", "Hindi", "Clear", "hi");
		kokoro(33, "Omega", "Hindi", "Calm", "hi");
	}

	private final Path root;
	private final Supplier<Path> ffmpeg;
	private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();
	private volatile List<Voice> eleven = List.of();
	private volatile boolean asked;

	public Voices(Path root, Supplier<Path> ffmpeg) {
		this.root = root;
		this.ffmpeg = ffmpeg;
	}

	public Path root() {
		return root;
	}

	public static List<Voice> free() {
		return FREE;
	}

	/** Every voice that can be picked now. */
	public List<Voice> all() {
		List<Voice> l = new ArrayList<>(eleven);
		l.addAll(FREE);
		return l;
	}

	public Voice voice(String id) {
		for (Voice v : all()) {
			if (v.id.equals(id)) {
				return v;
			}
		}
		return id != null && id.startsWith("eleven:") ? new Voice(id, "ElevenLabs voice", "", "", "", 0, "") : null;
	}

	// ---- packs ----

	private static String os() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		return os.contains("mac") || os.contains("darwin") ? "mac" : os.contains("win") ? "win" : "linux";
	}

	private static Pack tool() {
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		return PACKS.get("tool-" + os() + "-" + (arch.contains("aarch64") || arch.contains("arm") ? "arm64" : "x64"));
	}

	private Path dir(String pack) {
		return root.resolve("packs").resolve(pack);
	}

	public boolean has(String pack) {
		return Files.isDirectory(dir(pack));
	}

	/** Megabytes still to load before this voice can speak; 0 = ready. */
	public int missing(Voice v) {
		return v.eleven() ? 0 : (has(v.pack) ? 0 : PACKS.get(v.pack).mb) + (has(tool().id) ? 0 : tool().mb);
	}

	public int missingEar(String ear) {
		return (has(ear) ? 0 : PACKS.get(ear).mb) + (has(tool().id) ? 0 : tool().mb);
	}

	/** The recognition that is there, the better one first; null = none yet. */
	public String ear() {
		return !has(tool().id) ? null : has(EAR_BEST) ? EAR_BEST : has(EAR_SMALL) ? EAR_SMALL : null;
	}

	public void remove(String pack) throws IOException {
		if (PACKS.containsKey(pack)) {
			delete(dir(pack));
		}
	}

	private synchronized void need(Pack p, Job job) throws Exception {
		if (has(p.id)) {
			return;
		}
		Path packs = Files.createDirectories(root.resolve("packs"));
		Path part = packs.resolve(p.id + ".part");
		Path tmp = packs.resolve(p.id + ".tmp");
		String what = "Loading: " + p.name + " (" + p.mb + " MB, once)";
		job.say(what, 0);
		try {
			HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(URI.create(p.url)).timeout(Duration.ofSeconds(60)).GET().build(),
					HttpResponse.BodyHandlers.ofInputStream());
			if (r.statusCode() != 200) {
				r.body().close();
				throw new IOException("The download answered " + r.statusCode());
			}
			long all = r.headers().firstValueAsLong("content-length").orElse(p.mb * 1_000_000L);
			MessageDigest sha = MessageDigest.getInstance("SHA-256");
			try (InputStream in = r.body(); OutputStream out = Files.newOutputStream(part)) {
				byte[] buf = new byte[1 << 16];
				long n = 0;
				for (int k; (k = in.read(buf)) > 0; ) {
					job.check();
					out.write(buf, 0, k);
					sha.update(buf, 0, k);
					n += k;
					job.progress = Math.min(1, n / (double) all) * 0.85;
				}
			}
			if (!HexFormat.of().formatHex(sha.digest()).equals(p.sha256)) {
				throw new IOException("The download is damaged, try again");
			}
			delete(tmp);
			unpack(part, tmp, job);
			Files.move(tmp, dir(p.id));
		} finally {
			Files.deleteIfExists(part);
			delete(tmp);
		}
	}

	/** Only what is needed, without the archive's own top folder. */
	private static void unpack(Path archive, Path to, Job job) throws IOException {
		Files.createDirectories(to);
		job.say(job.what, 0.87);
		try (InputStream raw = new BufferedInputStream(Files.newInputStream(archive), 1 << 16);
				TarArchiveInputStream tar = new TarArchiveInputStream(new BZip2CompressorInputStream(raw, true))) {
			for (TarArchiveEntry e; (e = tar.getNextTarEntry()) != null; ) {
				job.check();
				String name = e.getName().replace('\\', '/');
				while (name.startsWith("./")) {
					name = name.substring(2);
				}
				int cut = name.indexOf('/');
				name = cut < 0 ? "" : name.substring(cut + 1);
				if (name.isEmpty() || !e.isFile() || e.isSymbolicLink() || e.isLink() || name.startsWith("test_wavs/") || name.startsWith("include/")) {
					continue;
				}
				if (name.startsWith("bin/") && !name.endsWith(".dll") && !name.matches("bin/sherpa-onnx-offline(-tts)?(\\.exe)?")) {
					continue;
				}
				Path file = to.resolve(name).normalize();
				if (!file.startsWith(to)) {
					throw new IOException("A strange file in the download");
				}
				Files.createDirectories(file.getParent());
				Files.copy(tar, file, StandardCopyOption.REPLACE_EXISTING);
				if (name.startsWith("bin/")) {
					file.toFile().setExecutable(true);
				}
			}
		}
	}

	private static void delete(Path dir) throws IOException {
		if (!Files.exists(dir)) {
			return;
		}
		List<Path> all;
		try (Stream<Path> s = Files.walk(dir)) {
			all = s.sorted(java.util.Comparator.reverseOrder()).toList();
		}
		for (Path p : all) {
			Files.deleteIfExists(p);
		}
	}

	// ---- running the engine ----

	private interface Lines {
		void line(String s);
	}

	/** Runs a program of the engine from {@link #root}, so all paths can be short and plain. */
	private void run(Job job, List<String> command, Lines lines) throws Exception {
		job.check();
		Process p = new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true).start();
		job.process = p;
		StringBuilder tail = new StringBuilder();
		try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
			for (String s; (s = r.readLine()) != null; ) {
				lines.line(s);
				if (!s.startsWith("progress=") && !s.startsWith("{")) {
					tail.append(s).append('\n');
					if (tail.length() > 1200) {
						tail.delete(0, tail.length() - 600);
					}
				}
			}
			p.waitFor();
		} finally {
			job.process = null;
			p.destroyForcibly();
		}
		job.check();
		if (p.exitValue() != 0) {
			String[] l = tail.toString().strip().split("\n");
			throw new IOException("The voice engine stopped: " + l[l.length - 1]);
		}
	}

	private String program(String name) {
		return dir(tool().id).resolve("bin").resolve(name + (os().equals("win") ? ".exe" : "")).toAbsolutePath().toString();
	}

	private static int threads() {
		return Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() / 2));
	}

	/**
	 * The text as an argument. The engine reads its arguments as UTF-8, but Windows hands them over in its own old
	 * character set: written so that turning it into that set gives the UTF-8 bytes.
	 */
	static String argument(String text, String charset) {
		if (charset == null || !Charset.isSupported(charset)) {
			return text;
		}
		Charset cs = Charset.forName(charset);
		if (cs.equals(StandardCharsets.UTF_8) || cs.newEncoder().maxBytesPerChar() > 1.01f) {
			return text;
		}
		StringBuilder b = new StringBuilder();
		for (byte x : text.getBytes(StandardCharsets.UTF_8)) {
			String c = new String(new byte[] {x}, cs);
			b.append(c.equals("�") ? String.valueOf((char) (x & 255)) : c);
		}
		return b.toString();
	}

	/** Nothing in it that a command line could stumble over; every line a sentence. */
	static String spoken(String text) {
		StringBuilder b = new StringBuilder();
		for (String l : text.replace("\r", "").split("\n")) {
			String s = l.replaceAll("[\"„“”«»*_\\\\\\p{Cntrl}]", " ").strip();
			if (!s.isEmpty()) {
				b.append(b.isEmpty() ? "" : " ").append(s).append(Speech.ends(s, ".,!?;:…。！？") ? "" : ".");
			}
		}
		int i = 0;
		while (i < b.length() && "-–— ".indexOf(b.charAt(i)) >= 0) {
			i++;
		}
		return b.substring(i);
	}

	/** Says a text. {@code speed} 1 = as the voice likes it. Takes a while: never on the game's thread. */
	public Spoken speak(String text, String voice, double speed, Job job) throws Exception {
		String say = spoken(text);
		if (say.codePoints().noneMatch(Character::isLetterOrDigit)) {
			throw new IOException("Write something to say first");
		}
		if (say.length() > 5000) {
			throw new IOException("Too long for one line, split it up (5000 letters at most)");
		}
		Voice v = voice(voice);
		if (v == null) {
			throw new IOException("There is no voice called " + voice);
		}
		speed = Math.max(0.5, Math.min(2, speed));
		String name = "voice-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
		Files.createDirectories(root.resolve("lines"));
		if (v.eleven()) {
			return eleven(text, v, speed, root.resolve("lines").resolve(name + ".mp3"), job);
		}
		need(tool(), job);
		need(PACKS.get(v.pack), job);
		job.say(v.name + " is speaking", 0);
		List<String> c = new ArrayList<>();
		c.add(program("sherpa-onnx-offline-tts"));
		String dir = "packs/" + v.pack + "/";
		String scale = String.format(Locale.ROOT, "%.3f", 1 / speed);
		if (v.pack.equals("kokoro")) {
			c.addAll(List.of("--kokoro-model=" + dir + "model.int8.onnx", "--kokoro-voices=" + dir + "voices.bin", "--kokoro-tokens=" + dir + "tokens.txt",
					"--kokoro-data-dir=" + dir + "espeak-ng-data", "--kokoro-length-scale=" + scale));
			switch (v.code) {
				case "us" -> c.add("--kokoro-lexicon=" + dir + "lexicon-us-en.txt");
				case "gb" -> c.add("--kokoro-lexicon=" + dir + "lexicon-gb-en.txt");
				case "zh" -> {
					c.add("--kokoro-lexicon=" + dir + "lexicon-us-en.txt," + dir + "lexicon-zh.txt");
					c.add("--tts-rule-fsts=" + dir + "phone-zh.fst," + dir + "date-zh.fst," + dir + "number-zh.fst");
				}
				default -> c.add("--kokoro-lang=" + v.code);
			}
		} else {
			c.addAll(List.of("--vits-model=" + dir + v.pack + ".onnx", "--vits-tokens=" + dir + "tokens.txt", "--vits-data-dir=" + dir + "espeak-ng-data",
					"--vits-length-scale=" + scale));
		}
		c.addAll(List.of("--num-threads=" + threads(), "--sid=" + v.speaker, "--output-filename=lines/" + name + ".wav"));
		c.add(os().equals("win") ? argument(say, System.getProperty("sun.jnu.encoding")) : say);
		run(job, c, s -> {
			if (s.startsWith("progress=")) {
				try {
					job.progress = Math.min(1, Double.parseDouble(s.substring(9).trim()));
				} catch (NumberFormatException e) {
					// only for the bar
				}
			}
		});
		Path wav = root.resolve("lines").resolve(name + ".wav");
		if (!Files.isRegularFile(wav) || Files.size(wav) < 1000) {
			throw new IOException("This voice can't say that");
		}
		return time(wav, text, !v.code.equals("zh") && !v.code.equals("hi"), job);
	}

	/** When every word of a text is said in a file. */
	public Spoken time(Path file, String text, Job job) throws Exception {
		return time(file, text, true, job);
	}

	private Spoken time(Path file, String text, boolean known, Job job) throws Exception {
		if (known && ear() != null) {
			job.say("Finding the words", -1);
			List<Speech.Word> heard = listen(file, 0, 0, ear(), job);
			if (!heard.isEmpty()) {
				return new Spoken(file, Speech.fit(text, heard), false);
			}
		}
		short[] pcm = decode(file, 0, 0, job);
		return new Spoken(file, Speech.guess(text, body(pcm), 0, pcm.length / (double) HZ), true);
	}

	// ---- listening ----

	private static final int HZ = 16000;

	private short[] decode(Path file, double from, double seconds, Job job) throws Exception {
		Path f = ffmpeg.get();
		if (f == null) {
			throw new IOException("FFmpeg isn't there yet");
		}
		job.check();
		List<String> c = new ArrayList<>(List.of(f.toString(), "-v", "error", "-nostdin"));
		if (from > 0) {
			c.addAll(List.of("-ss", String.format(Locale.ROOT, "%.4f", from)));
		}
		if (seconds > 0) {
			c.addAll(List.of("-t", String.format(Locale.ROOT, "%.4f", seconds)));
		}
		c.addAll(List.of("-i", file.toAbsolutePath().toString(), "-vn", "-ac", "1", "-ar", String.valueOf(HZ), "-f", "s16le", "-"));
		Process p = new ProcessBuilder(c).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		job.process = p;
		try (InputStream in = p.getInputStream()) {
			byte[] b = in.readAllBytes();
			p.waitFor(20, TimeUnit.SECONDS);
			job.check();
			if (b.length < 2) {
				throw new IOException("There is no sound in it");
			}
			short[] s = new short[b.length / 2];
			ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
			return s;
		} finally {
			job.process = null;
			p.destroyForcibly();
		}
	}

	/** Loudness of every 1/100 s, 0..127. */
	static byte[] body(short[] pcm) {
		int step = HZ / 100;
		byte[] b = new byte[pcm.length / step + 1];
		for (int k = 0; k < b.length; k++) {
			double sum = 0;
			int n = 0;
			for (int i = k * step; i < Math.min(pcm.length, (k + 1) * step); i++) {
				sum += (double) pcm[i] * pcm[i];
				n++;
			}
			b[k] = (byte) Math.min(127, n == 0 ? 0 : Math.sqrt(sum / n) / 256);
		}
		return b;
	}

	/** What is said in a file (seconds of the file; {@code to} 0 = all of it), word by word. */
	public List<Speech.Word> listen(Path file, double from, double to, String ear, Job job) throws Exception {
		need(tool(), job);
		need(PACKS.get(ear), job);
		job.say("Listening", 0);
		short[] pcm = decode(file, from, to > 0 ? to - from : 0, job);
		byte[] body = body(pcm);
		// pieces of up to 28 s, cut where it is quiet
		List<int[]> pieces = new ArrayList<>();
		for (int a = 0; a < body.length; ) {
			int e = Math.min(body.length, a + 2800);
			if (e < body.length) {
				int best = e;
				double least = 1e9;
				for (int k = a + 1600; k < e - 10; k++) {
					double v = 0;
					for (int j = -8; j <= 8; j++) {
						v += body[k + j];
					}
					if (v <= least) {
						least = v;
						best = k;
					}
				}
				e = best;
			}
			int most = 0;
			for (int k = a; k < e; k++) {
				most = Math.max(most, body[k]);
			}
			if (most > 1 && e - a > 15) {
				pieces.add(new int[] {a, e});
			}
			a = e;
		}
		List<Speech.Word> words = new ArrayList<>();
		String base = "hear-" + System.nanoTime() + "-";
		Path tmp = Files.createDirectories(root.resolve("tmp"));
		try {
			String dir = "packs/" + ear + "/";
			// a hundred at once: the command line has an end
			for (int at = 0; at < pieces.size(); at += 100) {
				List<int[]> now = pieces.subList(at, Math.min(pieces.size(), at + 100));
				List<String> c = new ArrayList<>(List.of(program("sherpa-onnx-offline"), "--encoder=" + dir + "encoder.int8.onnx", "--decoder=" + dir + "decoder.int8.onnx",
						"--joiner=" + dir + "joiner.int8.onnx", "--tokens=" + dir + "tokens.txt", "--model-type=nemo_transducer", "--num-threads=" + threads(), "--print-args=false"));
				for (int i = 0; i < now.size(); i++) {
					int a = now.get(i)[0] * (HZ / 100);
					wav(tmp.resolve(base + (at + i) + ".wav"), pcm, a, Math.min(pcm.length, now.get(i)[1] * (HZ / 100)));
					c.add("tmp/" + base + (at + i) + ".wav");
				}
				int first = at;
				int[] n = {0};
				run(job, c, s -> {
					if (s.startsWith("{") && s.contains("\"tokens\"") && n[0] < now.size()) {
						int[] piece = now.get(n[0]++);
						words(JsonParser.parseString(s).getAsJsonObject(), from + piece[0] / 100.0, from + piece[1] / 100.0, words);
						job.progress = (first + n[0]) / (double) pieces.size();
					}
				});
			}
		} finally {
			for (int i = 0; i < pieces.size(); i++) {
				Files.deleteIfExists(tmp.resolve(base + i + ".wav"));
			}
		}
		int most = 1;
		for (byte b : body) {
			most = Math.max(most, b);
		}
		for (Speech.Word w : words) {
			// the recognition begins a word early: wait for the voice
			for (int k = (int) ((w.from - from) * 100); k >= 0 && k < body.length && body[k] < most / 14 && w.to - w.from > 0.12; k++) {
				w.from += 0.01;
			}
		}
		return words;
	}

	/** Tokens into words: a space in front begins a new one. */
	static void words(JsonObject o, double from, double end, List<Speech.Word> out) {
		JsonArray tokens = o.getAsJsonArray("tokens");
		JsonArray times = o.getAsJsonArray("timestamps");
		JsonArray lengths = o.has("durations") && o.get("durations").isJsonArray() ? o.getAsJsonArray("durations") : new JsonArray();
		Speech.Word w = null;
		boolean open = true;
		int first = out.size();
		for (int i = 0; i < tokens.size() && i < times.size(); i++) {
			String t = tokens.get(i).getAsString().replace('▁', ' ');
			double a = from + times.get(i).getAsDouble();
			double b = i < lengths.size() ? a + lengths.get(i).getAsDouble() : -1;
			if (t.startsWith(" ")) {
				open = true;
			}
			t = t.strip();
			if (t.isEmpty()) {
				continue;
			}
			if (w == null || open && t.codePoints().anyMatch(Character::isLetterOrDigit)) {
				w = new Speech.Word("", a, a);
				out.add(w);
			}
			open = false;
			w.text += t;
			if (t.codePoints().anyMatch(Character::isLetterOrDigit)) {
				w.to = b > 0 ? b : a + 0.08 + 0.04 * t.length();
			}
		}
		for (int i = first; i < out.size(); i++) {
			// words follow each other: small holes are the recognition's, not the speaker's
			Speech.Word x = out.get(i);
			double next = i + 1 < out.size() ? out.get(i + 1).from : end;
			x.to = Math.min(next, next - x.to < 0.25 && i + 1 < out.size() ? next : x.to);
			x.to = Math.max(x.to, x.from + 0.02);
		}
	}

	static void wav(Path file, short[] pcm, int from, int to) throws IOException {
		int n = Math.max(0, to - from);
		ByteBuffer b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN);
		b.put(header(HZ, 1, n * 2L));
		for (int i = 0; i < n; i++) {
			b.putShort(pcm[from + i]);
		}
		Files.write(file, b.array());
	}

	/** The first 44 bytes of a .wav with 16-bit sound. */
	public static byte[] header(int rate, int channels, long bytes) {
		ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt((int) (36 + bytes)).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
		b.putInt(16).putShort((short) 1).putShort((short) channels).putInt(rate).putInt(rate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16);
		b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt((int) bytes);
		return b.array();
	}

	// ---- ElevenLabs ----

	public static final Map<String, String> MODELS = new LinkedHashMap<>();

	static {
		MODELS.put("eleven_multilingual_v2", "Multilingual v2 - best quality");
		MODELS.put("eleven_turbo_v2_5", "Turbo v2.5 - half the price");
		MODELS.put("eleven_flash_v2_5", "Flash v2.5 - fastest");
		MODELS.put("eleven_v3", "v3 - most feeling, [laughs] and so on");
	}

	private Path settings() {
		return root.resolve("voice.json");
	}

	private JsonObject kept;

	private synchronized JsonObject settingsJson() {
		if (kept == null) {
			kept = readSettings();
		}
		return kept;
	}

	private JsonObject readSettings() {
		try {
			return Files.isRegularFile(settings()) ? JsonParser.parseString(Files.readString(settings())).getAsJsonObject() : new JsonObject();
		} catch (Exception e) {
			return new JsonObject();
		}
	}

	private synchronized void set(String key, String value) throws IOException {
		JsonObject o = settingsJson();
		if (value == null || value.isBlank()) {
			o.remove(key);
		} else {
			o.addProperty(key, value.strip());
		}
		Files.createDirectories(root);
		Path f = settings();
		if (!Files.exists(f)) {
			Files.createFile(f);
		}
		try {
			Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
		} catch (UnsupportedOperationException e) {
			// Windows: the user's own folder is private already
		}
		Files.writeString(f, o.toString());
	}

	/** Something the user chose last, "" = nothing yet. */
	public String last(String what) {
		JsonObject o = settingsJson();
		return o.has("last_" + what) ? o.get("last_" + what).getAsString() : "";
	}

	public void last(String what, String value) {
		try {
			set("last_" + what, value);
		} catch (IOException e) {
			// then it is chosen again next time
		}
	}

	private String key() {
		JsonObject o = settingsJson();
		return o.has("eleven") ? o.get("eleven").getAsString() : "";
	}

	public boolean hasKey() {
		return !key().isEmpty();
	}

	/** The user's own ElevenLabs key; empty = forget it. Never leaves this class except to ElevenLabs. */
	public void key(String k) throws IOException {
		set("eleven", k);
		eleven = List.of();
		asked = false;
	}

	public String model() {
		JsonObject o = settingsJson();
		return o.has("model") ? o.get("model").getAsString() : "eleven_multilingual_v2";
	}

	public void model(String m) throws IOException {
		set("model", m);
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("https://api.elevenlabs.io/v1/" + path)).header("xi-api-key", key()).timeout(Duration.ofSeconds(120));
	}

	private JsonObject ask(HttpRequest r) throws Exception {
		HttpResponse<String> a = http.send(r, HttpResponse.BodyHandlers.ofString());
		if (a.statusCode() == 200) {
			return JsonParser.parseString(a.body()).getAsJsonObject();
		}
		String why = "";
		try {
			JsonElement d = JsonParser.parseString(a.body()).getAsJsonObject().get("detail");
			why = d.isJsonObject() ? d.getAsJsonObject().get("message").getAsString() : d.getAsString();
		} catch (RuntimeException e) {
			// the number has to do
		}
		throw new IOException("ElevenLabs: " + (!why.isEmpty() ? why : a.statusCode() == 401 ? "the key isn't right" : "error " + a.statusCode()));
	}

	/** Asks for the voices of the user's account (once; {@code again} = anew). */
	public void loadEleven(boolean again) throws Exception {
		if (!hasKey() || asked && !again) {
			return;
		}
		asked = true;
		List<Voice> l = new ArrayList<>();
		for (JsonElement e : ask(request("voices").GET().build()).getAsJsonArray("voices")) {
			JsonObject o = e.getAsJsonObject();
			String name = o.get("name").getAsString();
			String note = "";
			if (o.has("labels") && o.get("labels").isJsonObject()) {
				List<String> n = new ArrayList<>();
				o.getAsJsonObject("labels").entrySet().forEach(x -> {
					if (List.of("accent", "description", "descriptive", "use_case").contains(x.getKey()) && x.getValue().isJsonPrimitive()) {
						n.add(x.getValue().getAsString().replace('_', ' '));
					}
				});
				note = String.join(", ", n);
			}
			int dash = name.indexOf(" - ");
			if (dash > 0) {
				note = name.substring(dash + 3);
				name = name.substring(0, dash);
			}
			l.add(new Voice("eleven:" + o.get("voice_id").getAsString(), name, "ElevenLabs", note, "", 0, ""));
		}
		eleven = List.copyOf(l);
	}

	private Spoken eleven(String text, Voice v, double speed, Path file, Job job) throws Exception {
		if (!hasKey()) {
			throw new IOException("Put in your ElevenLabs key first");
		}
		job.say(v.name + " is speaking", -1);
		String id = v.id.substring(7);
		if (!id.matches("[A-Za-z0-9]+")) {
			throw new IOException("That is not an ElevenLabs voice");
		}
		JsonObject b = new JsonObject();
		b.addProperty("text", text.strip());
		b.addProperty("model_id", model());
		JsonObject s = new JsonObject();
		s.addProperty("speed", Math.max(0.7, Math.min(1.2, speed)));
		b.add("voice_settings", s);
		JsonObject a = ask(request("text-to-speech/" + id + "/with-timestamps?output_format=mp3_44100_128").header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(b.toString())).build());
		job.check();
		Files.write(file, Base64.getDecoder().decode(a.get("audio_base64").getAsString()));
		List<Speech.Word> heard = new ArrayList<>();
		if (a.has("alignment") && a.get("alignment").isJsonObject()) {
			letters(a.getAsJsonObject("alignment"), heard);
		}
		return heard.isEmpty() ? time(file, text, job) : new Spoken(file, Speech.fit(text, heard), false);
	}

	/** Letters with times into words. */
	static void letters(JsonObject o, List<Speech.Word> out) {
		JsonArray c = o.getAsJsonArray("characters");
		JsonArray from = o.getAsJsonArray("character_start_times_seconds");
		JsonArray to = o.getAsJsonArray("character_end_times_seconds");
		Speech.Word w = null;
		boolean stage = false;
		for (int i = 0; i < c.size(); i++) {
			String s = c.get(i).getAsString();
			if (s.equals("[")) {
				stage = true; // [laughs] is played, not said
			}
			if (s.isBlank() || stage) {
				w = null;
			} else {
				if (w == null) {
					w = new Speech.Word("", from.get(i).getAsDouble(), 0);
					out.add(w);
				}
				w.text += s;
				w.to = to.get(i).getAsDouble();
			}
			if (s.equals("]")) {
				stage = false;
			}
		}
	}
}
