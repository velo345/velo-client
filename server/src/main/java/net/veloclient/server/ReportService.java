package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Bug and crash reports sent from the game (pause menu "Report a bug", or the "it crashed last
 * time" prompt) and from the launcher's crash dialog. Each report is one gzip'd JSON file in
 * {@code reports/}; the owner reads them in the launcher.
 */
final class ReportService {

	static final int MAX_REPORT_BYTES = 4 * 1024 * 1024;
	private static final int MAX_LOG_CHARS = 600_000;
	private static final Gson GSON = new GsonBuilder().create();

	static final class Report {
		String id;
		long createdAt;
		/** "crash" or "bug". */
		String kind;
		/** "game" or "launcher". */
		String source;
		String uuid;
		String username;
		String message;
		String title;
		Map<String, String> system;
		List<String> mods;
		List<String> modules;
		String log;
		String crash;
		/** new, seen, fixed, wontfix. */
		String status = "new";
		String note;
		/** Sent automatically (opt-in crash telemetry) rather than by the player pressing Send. */
		boolean auto;
		/** Launcher "Report a bug": launcher, game, cosmetics, store, mods, other. */
		String area;
		/** Launcher: which page / profile the report came from. */
		com.google.gson.JsonObject context;
		/** Launcher Doctor: what it found, which fixes it tried, what the player changed afterwards. */
		com.google.gson.JsonObject doctor;
		/** Questions from the team about this report and the player's answers, oldest first. */
		List<Message> thread;
		/** The team asked something the player hasn't opened yet. */
		boolean playerUnread;
	}

	/** One line of a report's conversation: {@code from} "team" or "player". */
	static final class Message {
		String from;
		String name;
		String text;
		long at;
	}

	/**
	 * {@code group} clusters reports with the same cause (same root exception and top frames of
	 * the stack, or the same normalized title when there's no stack trace); {@code groupLabel} is a
	 * short readable name for it.
	 */
	record Summary(String id, long createdAt, String kind, String source, String username, String title, String message, String status,
			String version, String minecraft, String group, String groupLabel, boolean auto, String uuid) {
	}

	private final Path dir;
	private final Map<String, Summary> index = new ConcurrentHashMap<>();
	/** Reports that have a conversation (so "questions for me" doesn't read every report). */
	private final java.util.Set<String> withThread = ConcurrentHashMap.newKeySet();

	ReportService(Path dataDir) throws IOException {
		this.dir = dataDir.resolve("reports");
		Files.createDirectories(dir);
		try (var files = Files.list(dir)) {
			for (Path path : files.filter(p -> p.toString().endsWith(".json.gz")).toList()) {
				try {
					Report report = read(path);
					if (scrub(report)) {
						write(report); // reports stored before the redaction existed
					}
					index.put(report.id, summary(report));
					if (report.thread != null && !report.thread.isEmpty()) {
						withThread.add(report.id);
					}
				} catch (IOException | RuntimeException ignored) {
					// Skip a broken file.
				}
			}
		}
	}

	/** Told about every new report (the bug-report log in Discord). */
	private volatile java.util.function.BiConsumer<Summary, Report> listener;

	void setListener(java.util.function.BiConsumer<Summary, Report> listener) {
		this.listener = listener;
	}

	String submit(Report incoming, String uuid, String username) throws IOException {
		Report report = new Report();
		report.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		report.createdAt = System.currentTimeMillis();
		report.kind = "crash".equals(incoming.kind) ? "crash" : "bug";
		report.source = "launcher".equals(incoming.source) ? "launcher" : "game";
		report.uuid = uuid;
		report.username = username != null ? username : clip(incoming.username, 16);
		report.message = clip(incoming.message, 4000);
		report.title = clip(incoming.title, 200);
		report.system = incoming.system;
		report.mods = incoming.mods;
		report.modules = incoming.modules;
		report.log = tail(incoming.log);
		report.crash = clip(incoming.crash, MAX_LOG_CHARS);
		report.auto = incoming.auto;
		report.area = clip(incoming.area, 24);
		report.context = small(incoming.context);
		report.doctor = small(incoming.doctor);
		write(report);
		Summary summary = summary(report);
		index.put(report.id, summary);
		var notify = listener;
		if (notify != null) {
			try {
				notify.accept(summary, report);
			} catch (RuntimeException e) {
				System.out.println("[reports] Discord notification failed: " + e.getMessage());
			}
		}
		return report.id;
	}

	/** Free-form JSON from a launcher, dropped when it's unreasonably big. */
	private static com.google.gson.JsonObject small(com.google.gson.JsonObject json) {
		return json == null || json.toString().length() > 200_000 ? null : json;
	}

	/** A player's own reports, newest first (title, status, when) - for "Your reports" in the launcher. */
	List<Map<String, Object>> mine(String uuid) {
		String key = uuid == null ? "" : uuid.replace("-", "").toLowerCase(java.util.Locale.ROOT);
		return index.values().stream()
				.filter(s -> !s.auto() && s.uuid() != null && s.uuid().replace("-", "").toLowerCase(java.util.Locale.ROOT).equals(key))
				.sorted(Comparator.comparingLong(s -> -s.createdAt())).limit(20)
				.map(s -> Map.<String, Object>of("id", s.id(), "createdAt", s.createdAt(), "kind", s.kind() == null ? "bug" : s.kind(),
						"title", s.title() == null ? "" : s.title(), "status", s.status() == null ? "new" : s.status()))
				.toList();
	}

	// ---- Asking the player (2026-11-28: "contact players when a report doesn't say enough") ----

	/** Told when the player answers a question: (report id, answer) - YouTrack gets it as a comment. */
	volatile java.util.function.BiConsumer<String, String> replyListener;
	/** Told when the team asks from the staff panel: (report id, question) - YouTrack gets it as a comment. */
	volatile java.util.function.BiConsumer<String, String> askListener;

	private static String key(String uuid) {
		return uuid == null ? "" : uuid.replace("-", "").toLowerCase(java.util.Locale.ROOT);
	}

	/** The team asks the reporter something; it shows up in their game / launcher. */
	synchronized Report ask(String id, String teamName, String text, boolean fromPanel) throws IOException {
		String clean = clip(text == null ? "" : text.strip(), 2000);
		if (clean == null || clean.isEmpty()) {
			throw new NewsService.NewsException(400, "Write a question first");
		}
		Report report = get(id);
		if (report.uuid == null || report.uuid.isBlank()) {
			throw new NewsService.NewsException(409, "This report was sent without signing in - nobody to ask");
		}
		if (report.thread == null) {
			report.thread = new java.util.ArrayList<>();
		}
		if (report.thread.size() >= 60) {
			throw new NewsService.NewsException(409, "This conversation is full");
		}
		Message m = new Message();
		m.from = "team";
		m.name = teamName == null || teamName.isBlank() ? "Velo team" : clip(teamName, 32);
		m.text = clean;
		m.at = System.currentTimeMillis();
		report.thread.add(m);
		report.playerUnread = true;
		if ("new".equals(report.status)) {
			report.status = "seen";
		}
		write(report);
		index.put(id, summary(report));
		withThread.add(id);
		var notify = askListener;
		if (fromPanel && notify != null) {
			notify.accept(id, m.name + ": " + clean);
		}
		return report;
	}

	/** The player answers (only the reporter may). */
	synchronized Report reply(String id, String uuid, String username, String text) throws IOException {
		String clean = clip(text == null ? "" : text.strip(), 4000);
		if (clean == null || clean.isEmpty()) {
			throw new NewsService.NewsException(400, "Write an answer first");
		}
		Report report = get(id);
		if (report.thread == null || report.thread.isEmpty() || !key(report.uuid).equals(key(uuid))) {
			throw new NewsService.NewsException(404, "No such question");
		}
		long mine = report.thread.stream().filter(x -> "player".equals(x.from)).count();
		if (mine >= 30) {
			throw new NewsService.NewsException(429, "That's a lot of answers - the team will get back to you");
		}
		Message m = new Message();
		m.from = "player";
		m.name = username == null ? report.username : username;
		m.text = clean;
		m.at = System.currentTimeMillis();
		report.thread.add(m);
		report.playerUnread = false;
		write(report);
		var notify = replyListener;
		if (notify != null) {
			notify.accept(id, clean);
		}
		return report;
	}

	/** The player opened the question. */
	synchronized void markRead(String id, String uuid) throws IOException {
		Report report = get(id);
		if (report.playerUnread && key(report.uuid).equals(key(uuid))) {
			report.playerUnread = false;
			write(report);
		}
	}

	/** Every report with a conversation (id only) - the staff panel's "Asked" filter. */
	java.util.Set<String> askedIds() {
		return java.util.Set.copyOf(withThread);
	}

	/** A player's reports with a conversation, newest activity first. */
	List<Map<String, Object>> questions(String uuid) {
		String me = key(uuid);
		List<Map<String, Object>> out = new java.util.ArrayList<>();
		for (String id : withThread) {
			Summary s = index.get(id);
			if (s == null || !key(s.uuid()).equals(me) || me.isEmpty()) {
				continue;
			}
			try {
				Report r = get(id);
				if (r.thread == null || r.thread.isEmpty()) {
					continue;
				}
				Map<String, Object> row = new java.util.LinkedHashMap<>();
				row.put("id", r.id);
				row.put("title", r.title == null || r.title.isBlank() ? ("crash".equals(r.kind) ? "Crash report" : "Bug report") : r.title);
				row.put("createdAt", r.createdAt);
				row.put("unread", r.playerUnread);
				row.put("answered", "player".equals(r.thread.get(r.thread.size() - 1).from));
				row.put("updated", r.thread.get(r.thread.size() - 1).at);
				row.put("thread", r.thread.stream().map(x -> Map.<String, Object>of("from", x.from, "name", x.name == null ? "" : x.name,
						"text", x.text == null ? "" : x.text, "at", x.at)).toList());
				out.add(row);
			} catch (IOException | RuntimeException ignored) {
				// skip a report that can't be read
			}
		}
		out.sort(Comparator.comparingLong(m -> -((Long) m.get("updated"))));
		return out.size() > 20 ? out.subList(0, 20) : out;
	}

	List<Summary> list() {
		return index.values().stream().sorted(Comparator.comparingLong(s -> -s.createdAt())).toList();
	}

	Report get(String id) throws IOException {
		Path path = path(id);
		if (path == null || !Files.exists(path)) {
			throw new NewsService.NewsException(404, "No such report");
		}
		return read(path);
	}

	/** Told when the owner changes a report's status (YouTrack follows). */
	volatile java.util.function.BiConsumer<String, String> statusListener;

	void setStatus(String id, String status, String note) throws IOException {
		setStatusQuiet(id, status, note);
		var notify = statusListener;
		if (notify != null) {
			notify.accept(id, status);
		}
	}

	/** Like setStatus, without telling YouTrack (used when the change came from YouTrack). */
	void setStatusQuiet(String id, String status, String note) throws IOException {
		if (!List.of("new", "seen", "fixed", "wontfix").contains(status)) {
			throw new NewsService.NewsException(400, "Unknown status");
		}
		Report report = get(id);
		report.status = status;
		if (note != null) {
			report.note = clip(note, 2000);
		}
		write(report);
		index.put(id, summary(report));
	}

	void delete(String id) throws IOException {
		Path path = path(id);
		if (path == null || !Files.deleteIfExists(path)) {
			throw new NewsService.NewsException(404, "No such report");
		}
		index.remove(id);
	}

	private Path path(String id) {
		return id != null && id.matches("[0-9a-f]{12}") ? dir.resolve(id + ".json.gz") : null;
	}

	/** Minecraft access tokens (JWTs) and the launch argument carrying them - native crash dumps include the command line. */
	private static final java.util.regex.Pattern SECRET = java.util.regex.Pattern.compile(
			"(--accessToken\\s+)\\S+|eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}");

	static String redact(String text) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		return SECRET.matcher(text).replaceAll(m -> m.group(1) != null
				? java.util.regex.Matcher.quoteReplacement(m.group(1) + "<redacted>") : "<redacted>");
	}

	/** True when the report held a secret (now removed). */
	private static boolean scrub(Report report) {
		String crash = redact(report.crash);
		String log = redact(report.log);
		String message = redact(report.message);
		boolean changed = !java.util.Objects.equals(crash, report.crash) || !java.util.Objects.equals(log, report.log)
				|| !java.util.Objects.equals(message, report.message);
		report.crash = crash;
		report.log = log;
		report.message = message;
		return changed;
	}

	private void write(Report report) throws IOException {
		scrub(report);
		Path tmp = dir.resolve(report.id + ".tmp");
		try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
			out.write(GSON.toJson(report).getBytes(StandardCharsets.UTF_8));
		}
		Files.move(tmp, path(report.id), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	private static Report read(Path path) throws IOException {
		try (InputStream in = new GZIPInputStream(Files.newInputStream(path))) {
			return GSON.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), Report.class);
		}
	}

	private static Summary summary(Report r) {
		String version = r.system == null ? null : r.system.get("Velo Client");
		String minecraft = r.system == null ? null : r.system.get("Minecraft");
		String message = r.message == null ? "" : r.message.length() > 160 ? r.message.substring(0, 160) + "..." : r.message;
		String[] signature = signature(r);
		return new Summary(r.id, r.createdAt, r.kind, r.source, r.username, r.title, message, r.status, version, minecraft,
				signature[0], signature[1], r.auto, r.uuid);
	}

	private static final java.util.regex.Pattern EXCEPTION = java.util.regex.Pattern.compile(
			"^(?:Caused by: )?((?:[a-zA-Z_$][\\w$]*\\.)+[A-Z][\\w$]*(?:Exception|Error|Throwable))(?::.*)?$");
	private static final java.util.regex.Pattern FRAME = java.util.regex.Pattern.compile("^\\s*at\\s+([\\w$.<>/]+)\\(");

	/**
	 * {@code [groupId, label]}. The root cause (the last "Caused by") plus its first three frames
	 * outside the JDK, with line numbers, lambda/mixin-handler counters and the "Caused by" chain
	 * above it ignored - so the same bug lands in one group across versions and players.
	 */
	static String[] signature(Report r) {
		String text = r.crash != null ? r.crash : "crash".equals(r.kind) ? r.log : null;
		String[] froze = r.crash == null ? freezeSignature(text) : null;
		if (froze != null) {
			return froze;
		}
		if (text != null) {
			String exception = null;
			List<String> frames = new java.util.ArrayList<>();
			List<String> current = new java.util.ArrayList<>();
			for (String raw : text.split("\\R")) {
				String line = raw.strip();
				if (line.startsWith("A detailed walkthrough of the error")) {
					break; // Minecraft crash reports repeat the stack below; the first one is the real one.
				}
				var ex = EXCEPTION.matcher(line);
				if (ex.matches()) {
					exception = ex.group(1);
					current = new java.util.ArrayList<>();
					frames = current;
					continue;
				}
				var frame = FRAME.matcher(raw);
				if (exception != null && frame.find() && current.size() < 3) {
					String method = frame.group(1);
					if (method.startsWith("java.") || method.startsWith("jdk.") || method.startsWith("sun.")) {
						continue;
					}
					current.add(method.replaceAll("\\$lambda\\$\\w*\\$\\d+", "\\$lambda")
							.replaceAll("\\$[a-z]{3}\\d{3}\\$", "\\$")
							.replaceAll("\\$\\d+", "\\$"));
				}
			}
			if (exception != null) {
				String key = exception + "|" + String.join("|", frames);
				String shortEx = exception.substring(exception.lastIndexOf('.') + 1);
				String top = frames.isEmpty() ? "" : " at " + shortName(frames.get(0));
				return new String[] {hash(key), shortEx + top};
			}
		}
		String title = r.title != null && !r.title.isBlank() ? r.title : r.message != null ? r.message : "";
		String normalized = title.toLowerCase(java.util.Locale.ROOT).replaceAll("0x[0-9a-f]+|\\d+", "#").replaceAll("\\s+", " ").strip();
		String label = title.length() > 80 ? title.substring(0, 80) + "..." : title;
		return new String[] {hash(r.kind + "|" + normalized), label.isBlank() ? "(no title)" : label};
	}

	/**
	 * A game that froze and was closed (exit -805306369) has no crash report, and its log's last exception is some
	 * harmless ERROR from earlier (pack metadata, a font file) - that grouped one freeze under many titles (VELO-267,
	 * 273, 275). When the Velo freeze watchdog's dump comes after every exception, group by the render thread's frames.
	 */
	static String[] freezeSignature(String log) {
		if (log == null) {
			return null;
		}
		int dump = log.lastIndexOf("Velo freeze watchdog:");
		if (dump < 0) {
			return null;
		}
		String[] after = log.substring(dump).split("\\R");
		List<String> frames = new java.util.ArrayList<>();
		boolean render = false;
		for (String raw : after) {
			String line = raw.strip();
			if (EXCEPTION.matcher(line).matches()) {
				return null; // something threw after the freeze: that's the better story
			}
			if (line.startsWith("\"")) {
				render = line.startsWith("\"Render thread\"");
				continue;
			}
			var frame = FRAME.matcher(raw);
			if (render && frames.size() < 3 && frame.find()) {
				if (frame.group(1).contains("$$Lambda")) {
					continue;
				}
				String method = frame.group(1).replaceAll("^.*/", "");
				if (method.startsWith("java.") || method.startsWith("jdk.") || method.startsWith("sun.") || method.startsWith("org.lwjgl.system.")
						|| method.startsWith("it.unimi.")) {
					continue;
				}
				frames.add(method.replaceAll("\\$\\d+", "\\$"));
			}
		}
		if (frames.isEmpty()) {
			return null;
		}
		return new String[] {hash("freeze|" + String.join("|", frames)), "Freeze in " + shortName(frames.get(0))};
	}

	/** "net.veloclient.velo.client.Foo.bar" -> "Foo.bar". */
	private static String shortName(String method) {
		int dot = method.lastIndexOf('.');
		int classDot = dot > 0 ? method.lastIndexOf('.', dot - 1) : -1;
		return classDot >= 0 ? method.substring(classDot + 1) : method;
	}

	private static String hash(String key) {
		try {
			byte[] digest = java.security.MessageDigest.getInstance("SHA-1").digest(key.getBytes(StandardCharsets.UTF_8));
			return java.util.HexFormat.of().formatHex(digest).substring(0, 10);
		} catch (java.security.NoSuchAlgorithmException e) {
			return Integer.toHexString(key.hashCode());
		}
	}

	private static String clip(String text, int max) {
		if (text == null) {
			return null;
		}
		return text.length() > max ? text.substring(0, max) : text;
	}

	/** Keeps the end of a long log - that's where the problem usually is. */
	private static String tail(String log) {
		if (log == null || log.length() <= MAX_LOG_CHARS) {
			return log;
		}
		return "[... " + (log.length() - MAX_LOG_CHARS) + " earlier characters cut ...]\n" + log.substring(log.length() - MAX_LOG_CHARS);
	}
}
