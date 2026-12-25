package net.veloclient.velo.client.report;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.network.VeloServerClient;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Questions the Velo team asked about the player's bug reports (staff panel, or a YouTrack comment starting with
 * "@player"). Checked shortly after the start and then every few minutes while signed in; a new question shows a toast
 * that opens {@link net.veloclient.velo.client.gui.ReportQuestionsScreen}, where the player answers. The answer goes
 * back to the report (and its YouTrack issue as a comment).
 */
public final class ReportQuestions {

	/** One message of a conversation: {@code team} true = the Velo team asked. */
	public record Message(boolean team, String name, String text, long at) {
	}

	/** A report with its conversation. */
	public record Question(String id, String title, long createdAt, boolean unread, boolean answered, long updated, List<Message> thread) {
	}

	private static volatile List<Question> last = List.of();
	/** Questions already shown as a toast this session (report id + message count). */
	private static final Set<String> TOASTED = new HashSet<>();
	private static boolean started;

	private ReportQuestions() {
	}

	/** The last known conversations (may be empty). */
	public static List<Question> last() {
		return last;
	}

	public static int unreadCount() {
		return (int) last.stream().filter(Question::unread).count();
	}

	public static synchronized void start() {
		if (started) {
			return;
		}
		started = true;
		Thread t = new Thread(() -> {
			try {
				Thread.sleep(25_000);
				while (true) {
					try {
						check();
					} catch (Exception ignored) {
						// offline / signed out: next round
					}
					Thread.sleep(4 * 60_000);
				}
			} catch (InterruptedException ignored) {
				// shutting down
			}
		}, "velo-report-questions");
		t.setDaemon(true);
		t.start();
	}

	private static void check() throws Exception {
		JsonObject body = call(HttpRequest.newBuilder(uri("/v1/reports/questions")).GET());
		if (body == null) {
			return;
		}
		List<Question> list = parse(body);
		last = list;
		for (Question q : list) {
			if (q.unread() && TOASTED.add(q.id() + ":" + q.thread().size())) {
				Message ask = lastTeam(q);
				MinecraftClient.getInstance().execute(() -> net.veloclient.velo.client.social.NotificationOverlay.show(
						new net.veloclient.velo.client.social.NotificationOverlay.Toast(null, null, "The Velo team replied to your report",
								"About your report \"" + shorten(q.title(), 40) + "\"" + (ask == null ? "" : ": " + shorten(ask.text(), 70)),
								15_000, () -> open(q.id()), null, null)));
			}
		}
	}

	/** Opens the answer window on {@code reportId} (null: the newest). Render thread. */
	public static void open(String reportId) {
		MinecraftClient client = MinecraftClient.getInstance();
		client.setScreen(new net.veloclient.velo.client.gui.ReportQuestionsScreen(net.veloclient.velo.client.util.ClientCompat.currentScreen(), reportId));
	}

	/** Refreshes the list in the background; {@code done} on the render thread. */
	public static void refresh(Runnable done) {
		Thread.ofVirtual().start(() -> {
			try {
				check();
			} catch (Exception ignored) {
				// keep what we had
			}
			MinecraftClient.getInstance().execute(done);
		});
	}

	/** Marks a question opened (no more toasts for it). */
	public static void markRead(String id) {
		Thread.ofVirtual().start(() -> {
			try {
				JsonObject req = new JsonObject();
				req.addProperty("id", id);
				call(HttpRequest.newBuilder(uri("/v1/reports/read")).header("Content-Type", "application/json")
						.POST(HttpRequest.BodyPublishers.ofString(req.toString())));
			} catch (Exception ignored) {
				// a toast again next start at worst
			}
		});
	}

	/** Sends an answer; {@code onDone} gets null on success or the reason it failed (render thread). */
	public static void reply(String id, String text, Consumer<String> onDone) {
		Thread.ofVirtual().start(() -> {
			String error = null;
			try {
				JsonObject req = new JsonObject();
				req.addProperty("id", id);
				req.addProperty("text", text);
				JsonObject body = call(HttpRequest.newBuilder(uri("/v1/reports/reply")).header("Content-Type", "application/json")
						.POST(HttpRequest.BodyPublishers.ofString(req.toString())));
				if (body == null) {
					error = "Sign in to the Velo Network first";
				} else {
					last = parse(body);
				}
			} catch (IllegalStateException e) {
				error = e.getMessage();
			} catch (Exception e) {
				error = "Couldn't reach the Velo server";
			}
			String result = error;
			MinecraftClient.getInstance().execute(() -> onDone.accept(result));
		});
	}

	private static URI uri(String path) {
		String base = VeloServerClient.serverBaseUrl();
		if (base == null) {
			throw new IllegalStateException("The Velo server is turned off (Velo Network module settings)");
		}
		return URI.create(base + path);
	}

	/** null when not signed in; throws IllegalStateException with the server's message on an error. */
	private static JsonObject call(HttpRequest.Builder request) throws Exception {
		String token = VeloServerClient.sessionToken();
		if (token == null) {
			return null;
		}
		HttpResponse<String> response = VeloServerClient.HTTP.send(request.header("Authorization", "Bearer " + token)
				.timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofString());
		JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
		if (response.statusCode() / 100 != 2) {
			throw new IllegalStateException(body.has("error") ? body.get("error").getAsString() : "HTTP " + response.statusCode());
		}
		return body;
	}

	private static List<Question> parse(JsonObject body) {
		List<Question> out = new ArrayList<>();
		JsonArray array = body.has("questions") ? body.getAsJsonArray("questions") : new JsonArray();
		for (JsonElement e : array) {
			JsonObject o = e.getAsJsonObject();
			List<Message> thread = new ArrayList<>();
			for (JsonElement m : o.getAsJsonArray("thread")) {
				JsonObject mo = m.getAsJsonObject();
				thread.add(new Message("team".equals(str(mo, "from")), str(mo, "name"), str(mo, "text"), mo.get("at").getAsLong()));
			}
			out.add(new Question(str(o, "id"), str(o, "title"), o.get("createdAt").getAsLong(), o.get("unread").getAsBoolean(),
					o.get("answered").getAsBoolean(), o.get("updated").getAsLong(), List.copyOf(thread)));
		}
		return List.copyOf(out);
	}

	private static Message lastTeam(Question q) {
		for (int i = q.thread().size() - 1; i >= 0; i--) {
			if (q.thread().get(i).team()) {
				return q.thread().get(i);
			}
		}
		return null;
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	private static String shorten(String s, int max) {
		return s == null ? "" : s.length() <= max ? s : s.substring(0, max - 1) + "…";
	}
}
