package net.veloclient.velo.client.network;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.velo.VeloClient;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The game's side of Velo friends &amp; messaging (server: {@code SocialService}). Rides on the
 * session {@link VeloServerClient} already authenticates, so it needs no login of its own: one
 * daemon thread long-polls {@code /v1/social/poll} (the server holds each request open until
 * something happens, so messages arrive within a second without hammering it), and every action
 * (send, accept, block...) is a fire-and-forget request whose result comes back as a future.
 *
 * <p>Everything the UI reads ({@link #snapshot()}, {@link #conversation}) is an immutable copy
 * replaced wholesale, so the render thread never sees a half-updated list.
 */
public final class SocialClient {

	private static final Gson GSON = new Gson();

	// ---- Wire shapes (match the server's records) ----

	public static final class Activity {
		public String kind;
		public String detail;
	}

	public static final class Friend {
		public String uuid;
		public String username;
		public boolean online;
		public Activity activity;
		public long lastSeen;
		public int unread;
	}

	public static final class Request {
		public String uuid;
		public String username;
		public long time;
	}

	public static final class PlayerRef {
		public String uuid;
		public String username;
	}

	public static final class Me {
		public String uuid;
		public String username;
		public boolean invisible;
	}

	public static final class Message {
		public long id;
		public String from;
		public String to;
		public String text;
		public long time;
		public String kind;
		public Map<String, Object> waypoint;

		public boolean isWaypoint() {
			return "waypoint".equals(kind) && waypoint != null;
		}
	}

	public static final class State {
		public Me me;
		public List<Friend> friends = List.of();
		public List<Request> incoming = List.of();
		public List<Request> outgoing = List.of();
		public List<PlayerRef> blocked = List.of();
		public long seq;
	}

	/** Something the notification popups / open screens should react to. */
	public record Event(String type, Friend friend, Request request, Message message, String fromName) {
	}

	private static volatile State state;
	private static volatile Thread pollThread;
	private static volatile boolean running;
	private static final Map<String, List<Message>> CONVERSATIONS = new ConcurrentHashMap<>();
	private static final List<Consumer<Event>> LISTENERS = new CopyOnWriteArrayList<>();
	private static volatile String lastPresenceFingerprint;
	private static volatile long lastPresenceSentMillis;

	private SocialClient() {
	}

	public static void addListener(Consumer<Event> listener) {
		LISTENERS.add(listener);
	}

	/** Latest known friends/requests state, or null before the first successful load. */
	public static State snapshot() {
		return state;
	}

	public static boolean isReady() {
		return state != null && (demo || VeloServerClient.sessionToken() != null);
	}

	private static volatile boolean demo;
	private static volatile String lastError;
	private static volatile String lastLoggedError;

	/** Why the friends list isn't loading right now (shown on the Friends screen), or null. */
	public static String lastError() {
		return lastError;
	}

	private static void fail(String message, Exception cause) {
		lastError = message;
		if (!message.equals(lastLoggedError)) {
			lastLoggedError = message;
			VeloClient.LOGGER.warn("Velo friends: {}", message, cause);
		}
	}

	/**
	 * Dev-only (screenshot tour / UI testing with {@code -Dvelo.demo=true}): shows {@code fake} as
	 * the friends state without any server. Never used in normal play.
	 */
	public static void loadDemo(State fake, Map<String, List<Message>> conversations) {
		demo = true;
		state = fake;
		CONVERSATIONS.putAll(conversations);
	}

	/** Dev-only (screenshot tour): shows {@code fake} as your party without any server. */
	public static void loadDemoParty(JsonObject fake) {
		demo = true;
		party = fake;
	}

	/** Dev-only: pretend an event arrived (drives the popups in the screenshot tour). */
	public static void publishDemo(Event event) {
		publish(event);
	}

	public static List<Message> conversation(String uuid) {
		return CONVERSATIONS.getOrDefault(uuid, List.of());
	}

	/** Your friends right now (empty when not connected). */
	public static List<Friend> friends() {
		State current = state;
		return current == null || current.friends == null ? List.of() : List.copyOf(current.friends);
	}

	public static Friend friend(String uuid) {
		State current = state;
		if (current == null || uuid == null) {
			return null;
		}
		for (Friend friend : current.friends) {
			if (friend.uuid.equals(uuid)) {
				return friend;
			}
		}
		return null;
	}

	public static int totalUnread() {
		State current = state;
		if (current == null) {
			return 0;
		}
		int total = 0;
		for (Friend friend : current.friends) {
			total += friend.unread;
		}
		return total;
	}

	static synchronized void start() {
		if (running) {
			return;
		}
		running = true;
		int mine = ++generation;
		pollThread = Thread.ofPlatform().daemon().name("velo-social").start(() -> pollLoop(mine));
	}

	static synchronized void stop() {
		running = false;
		Thread thread = pollThread;
		pollThread = null;
		if (thread != null) {
			thread.interrupt();
		}
		state = null;
		CONVERSATIONS.clear();
		lastPresenceFingerprint = null;
	}

	/** Another account: nothing of the old one's party or staff rank stays. */
	static void forget() {
		party = null;
		partyInvites = List.of();
		staffLevel = null;
		staffTeam = null;
		staffCheckedAt = 0;
		lastError = null;
		lastLoggedError = null;
	}

	// a restart while the old thread is still in a request must not leave two loops running
	private static volatile int generation;

	private static void pollLoop(int mine) {
		long since = 0;
		while (running && mine == generation) {
			try {
				if (demo) {
					Thread.sleep(5000);
					continue;
				}
				String token = VeloServerClient.sessionToken();
				String base = VeloServerClient.serverBaseUrl();
				if (token == null || base == null) {
					state = null;
					since = 0;
					Thread.sleep(2000);
					continue;
				}
				if (state == null || since == 0) {
					reloadState();
					since = state.seq;
					if (lastError != null || lastLoggedError == null) {
						VeloClient.LOGGER.info("Velo friends: connected as {} ({} friends, {} requests)",
								state.me != null ? state.me.username : "?", state.friends.size(), state.incoming.size());
						lastLoggedError = "";
					}
					lastError = null;
					publish(new Event("state", null, null, null, null));
				}
				JsonObject result = get("/v1/social/poll?since=" + since, Duration.ofSeconds(40));
				if (result.has("reset") && result.get("reset").getAsBoolean()) {
					since = 0;
					continue;
				}
				since = result.get("seq").getAsLong();
				boolean reload = false;
				for (JsonElement element : result.getAsJsonArray("events")) {
					reload |= handleEvent(element.getAsJsonObject());
				}
				if (reload) {
					reloadState();
					publish(new Event("state", null, null, null, null));
				}
			} catch (InterruptedException e) {
				if (!running) {
					return;
				}
			} catch (VeloServerClient.HttpStatusException e) {
				if (e.status == 401) {
					VeloServerClient.invalidateSession(VeloServerClient.sessionToken());
				}
				fail("server answered HTTP " + e.status + (e.status == 404 ? " - the Velo server needs updating" : ""), e);
				since = 0;
				sleepQuietly(5000);
			} catch (Exception e) {
				fail(e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : ""), e);
				since = 0;
				sleepQuietly(5000);
			}
		}
	}

	/** Cuts a retry wait short (Friends screen "Retry"). */
	static void wake() {
		Thread thread = pollThread;
		if (thread != null && state == null) {
			thread.interrupt();
		}
	}

	private static void sleepQuietly(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException ignored) {
			// Woken early (retry) or stopping - the loop checks which.
		}
	}

	/** @return whether the friends/requests list needs reloading because of this event. */
	private static boolean handleEvent(JsonObject event) {
		String type = event.get("type").getAsString();
		JsonElement data = event.get("data");
		switch (type) {
			case "message" -> {
				JsonObject payload = data.getAsJsonObject();
				Message message = GSON.fromJson(payload.get("message"), Message.class);
				String fromName = payload.has("fromName") ? payload.get("fromName").getAsString() : message.from;
				String other = message.from.equals(myUuid()) ? message.to : message.from;
				appendMessage(other, message);
				publish(new Event("message", friend(other), null, message, fromName));
				return true;
			}
			case "friend_request" -> {
				publish(new Event("friend_request", null, GSON.fromJson(data, Request.class), null, null));
				return true;
			}
			case "friend_online", "presence", "friend_added" -> {
				Friend friend = GSON.fromJson(data, Friend.class);
				replaceFriend(friend);
				publish(new Event(type, friend, null, null, null));
				return type.equals("friend_added");
			}
			case "friend_removed" -> {
				PlayerRef ref = GSON.fromJson(data, PlayerRef.class);
				CONVERSATIONS.remove(ref.uuid);
				return true;
			}
			case "party" -> {
				JsonObject payload = data.getAsJsonObject();
				party = payload.has("party") && payload.get("party").isJsonObject() ? payload.getAsJsonObject("party") : null;
				publishParty(type, payload);
				return false;
			}
			case "world_invite", "world_knock" -> {
				if (data != null && data.isJsonObject()) {
					net.veloclient.velo.client.hosting.WorldHosting.onEvent(type, data.getAsJsonObject());
				}
				return false;
			}
			case "notes", "note_mention" -> {
				JsonObject payload = data != null && data.isJsonObject() ? data.getAsJsonObject() : new JsonObject();
				for (var listener : EVENT_LISTENERS) {
					listener.accept(type, payload);
				}
				return false;
			}
			case "party_ping", "party_waypoint", "party_chat", "party_invite", "party_launch", "party_follow" -> {
				publishParty(type, data != null && data.isJsonObject() ? data.getAsJsonObject() : new JsonObject());
				return false;
			}
			default -> {
				// state_changed / read / anything newer than this client: just resync.
				return true;
			}
		}
	}

	private static void replaceFriend(Friend updated) {
		State current = state;
		if (current == null) {
			return;
		}
		List<Friend> friends = new ArrayList<>(current.friends);
		boolean found = false;
		for (int i = 0; i < friends.size(); i++) {
			if (friends.get(i).uuid.equals(updated.uuid)) {
				friends.set(i, updated);
				found = true;
			}
		}
		if (!found) {
			friends.add(updated);
		}
		State copy = copyOf(current);
		copy.friends = List.copyOf(friends);
		state = copy;
	}

	private static State copyOf(State source) {
		State copy = new State();
		copy.me = source.me;
		copy.friends = source.friends;
		copy.incoming = source.incoming;
		copy.outgoing = source.outgoing;
		copy.blocked = source.blocked;
		copy.seq = source.seq;
		return copy;
	}

	private static void appendMessage(String other, Message message) {
		CONVERSATIONS.compute(other, (key, existing) -> {
			List<Message> list = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
			if (list.stream().noneMatch(m -> m.id == message.id)) {
				list.add(message);
			}
			return List.copyOf(list);
		});
	}

	private static String myUuid() {
		State current = state;
		return current != null && current.me != null ? current.me.uuid : VeloServerClient.authenticatedUuid();
	}

	private static void reloadState() throws Exception {
		try {
			JsonObject partyState = get("/v1/party/state", Duration.ofSeconds(15));
			party = partyState.has("party") && partyState.get("party").isJsonObject() ? partyState.getAsJsonObject("party") : null;
			if (partyState.has("invites")) {
				List<JsonObject> invites = new ArrayList<>();
				for (JsonElement e : partyState.getAsJsonArray("invites")) {
					invites.add(e.getAsJsonObject());
				}
				partyInvites = List.copyOf(invites);
			}
		} catch (Exception ignored) {
			// Server without parties.
		}
		State loaded = GSON.fromJson(get("/v1/social/state", Duration.ofSeconds(15)), State.class);
		if (loaded.friends == null) {
			loaded.friends = List.of();
		}
		if (loaded.incoming == null) {
			loaded.incoming = List.of();
		}
		if (loaded.outgoing == null) {
			loaded.outgoing = List.of();
		}
		if (loaded.blocked == null) {
			loaded.blocked = List.of();
		}
		state = loaded;
		SocialStatusCache.remember(loaded.me != null && loaded.me.invisible);
	}

	private static void publish(Event event) {
		for (Consumer<Event> listener : LISTENERS) {
			try {
				listener.accept(event);
			} catch (RuntimeException e) {
				VeloClient.LOGGER.error("Velo social listener failed", e);
			}
		}
	}

	// ---- Actions (all async; the future completes with an error message, or null on success) ----

	public static CompletableFuture<String> sendRequest(String target) {
		JsonObject body = new JsonObject();
		body.addProperty("target", target);
		return action("/v1/social/request", body);
	}

	public static CompletableFuture<String> respond(String uuid, boolean accept) {
		JsonObject body = new JsonObject();
		body.addProperty("uuid", uuid);
		body.addProperty("accept", accept);
		return action("/v1/social/respond", body);
	}

	public static CompletableFuture<String> cancelRequest(String uuid) {
		return action("/v1/social/cancel", uuidBody(uuid));
	}

	public static CompletableFuture<String> unfriend(String uuid) {
		return action("/v1/social/unfriend", uuidBody(uuid));
	}

	public static CompletableFuture<String> block(String uuid) {
		JsonObject body = new JsonObject();
		body.addProperty("target", uuid);
		return action("/v1/social/block", body);
	}

	public static CompletableFuture<String> unblock(String uuid) {
		return action("/v1/social/unblock", uuidBody(uuid));
	}

	public static CompletableFuture<String> setInvisible(boolean invisible) {
		SocialStatusCache.remember(invisible);
		State current = state;
		if (current != null && current.me != null) {
			State copy = copyOf(current);
			Me me = new Me();
			me.uuid = current.me.uuid;
			me.username = current.me.username;
			me.invisible = invisible;
			copy.me = me;
			state = copy;
		}
		JsonObject body = new JsonObject();
		body.addProperty("invisible", invisible);
		return action("/v1/social/status", body);
	}

	public static CompletableFuture<String> sendMessage(String to, String text) {
		JsonObject body = new JsonObject();
		body.addProperty("to", to);
		body.addProperty("text", text);
		return action("/v1/social/message", body);
	}

	public static CompletableFuture<String> markRead(String uuid) {
		Friend friend = friend(uuid);
		if (friend != null && friend.unread > 0) {
			Friend copy = GSON.fromJson(GSON.toJson(friend), Friend.class);
			copy.unread = 0;
			replaceFriend(copy);
		}
		return action("/v1/social/read", uuidBody(uuid));
	}

	// ---- Party ----

	private static volatile JsonObject party;
	private static final List<java.util.function.BiConsumer<String, JsonObject>> PARTY_LISTENERS = new CopyOnWriteArrayList<>();
	/** {@code (type, data)} for feature events (notes, note_mention), called on the event thread. */
	private static final List<java.util.function.BiConsumer<String, JsonObject>> EVENT_LISTENERS = new CopyOnWriteArrayList<>();

	public static void addEventListener(java.util.function.BiConsumer<String, JsonObject> listener) {
		EVENT_LISTENERS.add(listener);
	}

	/** A signed-in GET against the Velo API for features with their own routes; completes with the JSON or fails. */
	public static CompletableFuture<JsonObject> apiGet(String path) {
		if (demo) {
			return CompletableFuture.failedFuture(new java.io.IOException("Demo"));
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				return get(path, Duration.ofSeconds(15));
			} catch (Exception e) {
				throw new java.util.concurrent.CompletionException(new java.io.IOException(errorText(e)));
			}
		});
	}

	/** A signed-in POST against the Velo API; completes with the JSON answer or fails with a readable message. */
	public static CompletableFuture<JsonObject> apiPost(String path, JsonObject body) {
		if (demo) {
			return CompletableFuture.failedFuture(new java.io.IOException("Demo"));
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				return post(path, body);
			} catch (Exception e) {
				throw new java.util.concurrent.CompletionException(new java.io.IOException(errorText(e)));
			}
		});
	}

	/** The party you're in (members, leader, ...), or null. Managed from the launcher; the game pings and shares into it. */
	public static JsonObject party() {
		return party;
	}

	/** In a Velo party (even alone in it). */
	public static boolean inPartyOrSolo() {
		return party != null;
	}

	public static boolean inParty() {
		JsonObject p = party;
		return p != null && p.has("members") && p.getAsJsonArray("members").size() > 1;
	}

	/** {@code (type, data)} for party events: party, party_ping, party_waypoint, party_chat, party_invite, party_launch. */
	public static void addPartyListener(java.util.function.BiConsumer<String, JsonObject> listener) {
		PARTY_LISTENERS.add(listener);
	}

	private static volatile List<JsonObject> partyInvites = List.of();

	/** Party invites waiting for an answer (newest last). */
	public static List<JsonObject> partyInvites() {
		return partyInvites;
	}

	public static String myUuidPublic() {
		return myUuid();
	}

	public static boolean isPartyLeader() {
		JsonObject p = party;
		String me = myUuid();
		return p != null && me != null && me.equals(p.get("leader").getAsString());
	}

	private static void trackParty(String type, JsonObject data) {
		switch (type) {
			case "party_invite" -> {
				List<JsonObject> list = new ArrayList<>(partyInvites);
				list.removeIf(i -> i.get("party").getAsString().equals(data.get("party").getAsString()));
				list.add(data);
				partyInvites = List.copyOf(list);
			}
			case "party_chat" -> {
				JsonObject current = party;
				if (current != null && current.has("chat")) {
					current.getAsJsonArray("chat").add(data);
				}
			}
			case "party" -> {
				JsonObject current = party;
				if (current != null) {
					String id = current.get("id").getAsString();
					partyInvites = partyInvites.stream().filter(i -> !id.equals(i.get("party").getAsString())).toList();
				}
			}
			default -> {
			}
		}
	}

	private static CompletableFuture<String> partyAction(String path, JsonObject body) {
		return action(path, body).thenApply(error -> {
			try {
				JsonObject partyState = get("/v1/party/state", Duration.ofSeconds(15));
				party = partyState.has("party") && partyState.get("party").isJsonObject() ? partyState.getAsJsonObject("party") : null;
				List<JsonObject> invites = new ArrayList<>();
				if (partyState.has("invites")) {
					for (JsonElement e : partyState.getAsJsonArray("invites")) {
						invites.add(e.getAsJsonObject());
					}
				}
				partyInvites = List.copyOf(invites);
				publishParty("party_refresh", new JsonObject());
			} catch (Exception ignored) {
				// Next poll catches up.
			}
			return error;
		});
	}

	public static CompletableFuture<String> partyCreate() {
		return partyAction("/v1/party/create", new JsonObject());
	}

	public static CompletableFuture<String> partyInvite(String target) {
		JsonObject body = new JsonObject();
		body.addProperty("target", target);
		return partyAction("/v1/party/invite", body);
	}

	public static CompletableFuture<String> partyRespond(String partyId, boolean accept) {
		JsonObject body = new JsonObject();
		body.addProperty("party", partyId);
		body.addProperty("accept", accept);
		return partyAction("/v1/party/respond", body);
	}

	public static CompletableFuture<String> partyLeave() {
		return partyAction("/v1/party/leave", new JsonObject());
	}

	public static CompletableFuture<String> partyKick(String uuid) {
		return partyAction("/v1/party/kick", uuidBody(uuid));
	}

	public static CompletableFuture<String> partyTransfer(String uuid) {
		return partyAction("/v1/party/transfer", uuidBody(uuid));
	}

	private static void publishParty(String type, JsonObject data) {
		trackParty(type, data);
		for (var listener : PARTY_LISTENERS) {
			try {
				listener.accept(type, data);
			} catch (RuntimeException e) {
				VeloClient.LOGGER.warn("Party listener failed", e);
			}
		}
	}

	public static CompletableFuture<String> partyPing(Map<String, Object> payload) {
		JsonObject body = new JsonObject();
		body.add("payload", GSON.toJsonTree(payload));
		return action("/v1/party/ping", body);
	}

	public static CompletableFuture<String> partyWaypoint(Map<String, Object> waypoint) {
		JsonObject body = new JsonObject();
		body.add("payload", GSON.toJsonTree(waypoint));
		return action("/v1/party/waypoint", body);
	}

	/** An answer from the Velo server: the JSON, or the error text to show. */
	public record Reply(JsonObject json, String error) {
		public boolean ok() {
			return error == null;
		}
	}

	/** POST (body non-null) or GET to the Velo server as you; the reply arrives off the render thread. */
	public static CompletableFuture<Reply> request(String path, JsonObject body) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				return new Reply(body == null ? get(path, Duration.ofSeconds(15)) : post(path, body), null);
			} catch (Exception e) {
				return new Reply(null, errorText(e));
			}
		});
	}

	/** Reports a player's chat to the Velo Client team ({@code context}: "dm" or "party"). */
	public static CompletableFuture<Reply> reportPlayer(String target, String category, String reason, String context, boolean includeHistory) {
		JsonObject body = new JsonObject();
		body.addProperty("target", target);
		body.addProperty("category", category);
		body.addProperty("reason", reason);
		body.addProperty("context", context);
		body.addProperty("includeHistory", includeHistory);
		return request("/v1/social/report", body);
	}

	private static volatile String staffLevel;
	private static volatile String staffTeam;
	private static volatile long staffCheckedAt;

	/** Your place on the Velo team ("helper", "mod", "admin") or null - helpers get the clip & world reports too. */
	public static String staffTeam() {
		staffLevel();
		return staffTeam;
	}

	/** Reports a world from Discover to the Velo staff. */
	public static CompletableFuture<Reply> reportWorld(String worldId, String category, String reason) {
		JsonObject body = new JsonObject();
		body.addProperty("world", worldId);
		body.addProperty("category", category);
		body.addProperty("reason", reason);
		return request("/v1/worlds/report", body);
	}

	/** Reports someone's shared clip to the Velo staff. */
	public static CompletableFuture<Reply> reportClip(String clipId, String category, String reason) {
		JsonObject body = new JsonObject();
		body.addProperty("id", clipId);
		body.addProperty("category", category);
		body.addProperty("reason", reason);
		return request("/v1/clips/report", body);
	}

	/** Your Velo Client staff level ("mod", "admin") or null; refreshed in the background at most once a minute. */
	public static String staffLevel() {
		long now = System.currentTimeMillis();
		if (now - staffCheckedAt > 60_000 && VeloServerClient.sessionToken() != null) {
			staffCheckedAt = now;
			request("/v1/staff/me", null).thenAccept(r -> {
				if (r.ok()) {
					staffLevel = r.json().has("level") && !r.json().get("level").isJsonNull() ? r.json().get("level").getAsString() : null;
					staffTeam = r.json().has("team") && !r.json().get("team").isJsonNull() ? r.json().get("team").getAsString() : null;
				}
			});
		}
		return staffLevel;
	}

	/** The leader made a voice chat group for the party ({@code null} name = remove it). */
	public static CompletableFuture<String> partyVoice(String name, String password) {
		JsonObject body = new JsonObject();
		if (name != null) {
			body.addProperty("name", name);
			body.addProperty("password", password == null ? "" : password);
		}
		return action("/v1/party/voice", body);
	}

	/** The leader joined a server and asked the party to follow: members get a popup. */
	public static CompletableFuture<String> partyFollow(String server, String serverName) {
		JsonObject body = new JsonObject();
		body.addProperty("server", server);
		body.addProperty("serverName", serverName == null ? "" : serverName);
		return action("/v1/party/follow", body);
	}

	/** Live position for the party's map arrows; {@code null} stops sharing. */
	public static CompletableFuture<String> partyPosition(Map<String, Object> position) {
		JsonObject body = new JsonObject();
		if (position != null) {
			body.add("payload", GSON.toJsonTree(position));
		}
		return action("/v1/party/position", body);
	}

	/** The other members' live positions (those who share), as the server has them. */
	public static CompletableFuture<List<JsonObject>> partyPositions() {
		if (demo) {
			return CompletableFuture.completedFuture(List.of());
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				JsonObject result = get("/v1/party/positions", Duration.ofSeconds(8));
				List<JsonObject> out = new ArrayList<>();
				if (result.has("positions")) {
					for (JsonElement e : result.getAsJsonArray("positions")) {
						out.add(e.getAsJsonObject());
					}
				}
				return out;
			} catch (Exception e) {
				return List.<JsonObject>of();
			}
		});
	}

	/** Storage Memory party sync: your storage for the world you're in (gzip+base64); {@code data} null stops sharing. */
	public static CompletableFuture<String> partyStorageShare(String server, String world, String data) {
		JsonObject body = new JsonObject();
		body.addProperty("server", server);
		body.addProperty("world", world);
		if (data != null) {
			body.addProperty("data", data);
		}
		return action("/v1/party/storage-share", body);
	}

	/** The other members' shared storage ({@code data} only when newer than {@code since}), or null when unreachable. */
	public static CompletableFuture<JsonObject> partyStorageShares(long since) {
		if (demo) {
			return CompletableFuture.completedFuture(null);
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				return get("/v1/party/storage-shares?since=" + since, Duration.ofSeconds(15));
			} catch (Exception e) {
				return null;
			}
		});
	}

	public static CompletableFuture<String> partyChat(String text) {
		JsonObject body = new JsonObject();
		body.addProperty("text", text);
		return action("/v1/party/chat", body);
	}

	public static CompletableFuture<String> shareWaypoint(List<String> to, Map<String, Object> waypoint) {
		JsonObject body = new JsonObject();
		body.add("to", GSON.toJsonTree(to));
		body.add("waypoint", GSON.toJsonTree(waypoint));
		return action("/v1/social/share-waypoint", body);
	}

	/** Loads the latest messages with {@code uuid} into {@link #conversation}. */
	public static CompletableFuture<String> loadConversation(String uuid) {
		if (demo) {
			return CompletableFuture.completedFuture(null);
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				JsonObject result = get("/v1/social/messages?with=" + URLEncoder.encode(uuid, StandardCharsets.UTF_8), Duration.ofSeconds(15));
				List<Message> messages = new ArrayList<>();
				for (JsonElement element : result.getAsJsonArray("messages")) {
					messages.add(GSON.fromJson(element, Message.class));
				}
				CONVERSATIONS.put(uuid, List.copyOf(messages));
				return null;
			} catch (Exception e) {
				return errorText(e);
			}
		});
	}

	/** Reports where this player is (server/singleplayer/realm/menu) - sent on change and refreshed every minute. */
	public static void reportPresence(String kind, String detail) {
		String fingerprint = kind + "\u0000" + detail;
		long now = System.currentTimeMillis();
		if (fingerprint.equals(lastPresenceFingerprint) && now - lastPresenceSentMillis < 60_000) {
			return;
		}
		if (VeloServerClient.sessionToken() == null) {
			return;
		}
		lastPresenceFingerprint = fingerprint;
		lastPresenceSentMillis = now;
		JsonObject body = new JsonObject();
		body.addProperty("kind", kind);
		if (detail != null) {
			body.addProperty("detail", detail);
		}
		action("/v1/social/presence", body).thenAccept(error -> {
			if (error != null) {
				lastPresenceFingerprint = null;
			}
		});
	}

	private static JsonObject uuidBody(String uuid) {
		JsonObject body = new JsonObject();
		body.addProperty("uuid", uuid);
		return body;
	}

	private static CompletableFuture<String> action(String path, JsonObject body) {
		if (demo) {
			return CompletableFuture.completedFuture(null);
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				post(path, body);
				return null;
			} catch (Exception e) {
				return errorText(e);
			}
		});
	}

	private static String errorText(Exception e) {
		if (e instanceof VeloServerClient.HttpStatusException status) {
			String message = status.getMessage();
			int brace = message.indexOf('{');
			if (brace >= 0) {
				try {
					JsonObject json = JsonParser.parseString(message.substring(brace)).getAsJsonObject();
					if (json.has("error")) {
						return json.get("error").getAsString();
					}
				} catch (RuntimeException ignored) {
					// Not a JSON error body (e.g. a proxy's HTML 502 page).
				}
			}
			return status.status >= 500 ? "The Velo server is unavailable right now" : "Request failed (HTTP " + status.status + ")";
		}
		return VeloServerClient.sessionToken() == null ? "Not connected to the Velo server" : "Couldn't reach the Velo server";
	}

	private static JsonObject get(String path, Duration timeout) throws Exception {
		String token = VeloServerClient.sessionToken();
		String base = VeloServerClient.serverBaseUrl();
		if (token == null || base == null) {
			throw new java.io.IOException("Not connected");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
				.header("Authorization", "Bearer " + token)
				.header("Accept", "application/json")
				.timeout(timeout)
				.GET()
				.build();
		return send(request);
	}

	private static JsonObject post(String path, JsonObject body) throws Exception {
		String token = VeloServerClient.sessionToken();
		String base = VeloServerClient.serverBaseUrl();
		if (token == null || base == null) {
			throw new java.io.IOException("Not connected");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
				.header("Authorization", "Bearer " + token)
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.timeout(Duration.ofSeconds(15))
				.POST(HttpRequest.BodyPublishers.ofString(body.toString()))
				.build();
		return send(request);
	}

	private static JsonObject send(HttpRequest request) throws Exception {
		HttpResponse<String> response = VeloServerClient.HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() / 100 != 2) {
			throw new VeloServerClient.HttpStatusException(response.statusCode(), response.body());
		}
		return JsonParser.parseString(response.body()).getAsJsonObject();
	}
}
