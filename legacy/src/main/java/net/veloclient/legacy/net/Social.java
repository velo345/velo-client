package net.veloclient.legacy.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.ServerListEntry;
import net.minecraft.text.LiteralText;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Friends, chat and parties: the same endpoints as the modern client. One background thread long-polls the server and
 * swaps in new snapshots; the screen only reads them. Popups become a line in the game chat.
 */
public final class Social {

	public record Friend(String uuid, String name, boolean online, String kind, String detail, long lastSeen, int unread) {
	}

	public record Person(String uuid, String name) {
	}

	public record Msg(String from, String text, long time) {
	}

	public record State(String me, boolean invisible, List<Friend> friends, List<Person> incoming, List<Person> outgoing, List<Person> blocked) {
	}

	public record Member(String uuid, String name, boolean online) {
	}

	public record Line(String from, String name, String text, boolean system) {
	}

	public record Party(String id, String leader, List<Member> members, List<Line> chat) {
	}

	public record Invite(String party, String leader) {
	}

	private static volatile State state;
	private static volatile Party party;
	private static volatile List<Invite> invites = List.of();
	private static final Map<String, List<Msg>> CHATS = new ConcurrentHashMap<>();
	private static volatile Thread thread;
	private static volatile boolean resync;
	private static volatile long seq;
	/** The friend whose chat is on screen: no popup for them, and their messages count as read. */
	private static volatile String openChat;
	private static String presence;
	private static long presenceAt;
	private static int ticks;
	/** Dev screenshots: fixed sample data, nothing is sent. */
	private static boolean sample;

	private Social() {
	}

	public static State state() {
		return state;
	}

	public static Party party() {
		return party;
	}

	public static List<Invite> invites() {
		return invites;
	}

	public static List<Msg> chat(String uuid) {
		return CHATS.getOrDefault(uuid, List.of());
	}

	public static Friend friend(String uuid) {
		State s = state;
		if (s != null) {
			for (Friend f : s.friends) {
				if (f.uuid.equals(uuid)) {
					return f;
				}
			}
		}
		return null;
	}

	/** Unread messages, friend requests and party invites together (the badge on the menu's Friends row). */
	public static int waiting() {
		State s = state;
		if (s == null) {
			return 0;
		}
		int n = s.incoming.size() + invites.size();
		for (Friend f : s.friends) {
			n += f.unread;
		}
		return n;
	}

	public static synchronized void start() {
		if (thread != null || sample) {
			return;
		}
		thread = new Thread(Social::loop, "velo-social");
		thread.setDaemon(true);
		thread.start();
	}

	static synchronized void stop() {
		if (thread != null) {
			thread.interrupt();
			thread = null;
		}
	}

	private static void loop() {
		String token = null;
		while (!Thread.currentThread().isInterrupted()) {
			try {
				String now = VeloNetwork.sessionToken();
				if (now == null) {
					if (token != null) {
						clear();
						token = null;
					}
					Thread.sleep(2000);
					continue;
				}
				if (!now.equals(token) || resync) {
					token = now;
					resync = false;
					refresh();
					continue;
				}
				JsonObject reply = VeloNetwork.api("/v1/social/poll?since=" + seq, null, 40);
				if (Json.bool(reply, "reset")) {
					resync = true;
					continue;
				}
				if (reply.has("seq")) {
					seq = reply.get("seq").getAsLong();
				}
				if (reply.has("events")) {
					boolean stale = false;
					for (JsonElement e : reply.getAsJsonArray("events")) {
						stale |= event(e.getAsJsonObject());
					}
					resync |= stale;
				}
			} catch (InterruptedException e) {
				return;
			} catch (Exception e) {
				VeloLegacy.LOGGER.debug("Velo social poll failed", e);
				try {
					Thread.sleep(8000);
				} catch (InterruptedException stop) {
					return;
				}
				resync = true;
			}
		}
	}

	private static void clear() {
		state = null;
		party = null;
		invites = List.of();
		CHATS.clear();
		seq = 0;
		Async.later(() -> presence = null);
	}

	private static void refresh() throws Exception {
		JsonObject json = VeloNetwork.api("/v1/social/state", null, 15);
		state = parseState(json);
		seq = json.has("seq") ? json.get("seq").getAsLong() : 0;
		applyParty(VeloNetwork.api("/v1/party/state", null, 15));
		String open = openChat;
		if (open != null) {
			loadChat(open);
		}
	}

	/** One poll event; true when the whole state has to be read again. */
	private static boolean event(JsonObject event) throws Exception {
		String type = Json.string(event, "type");
		JsonObject data = event.has("data") && event.get("data").isJsonObject() ? event.getAsJsonObject("data") : new JsonObject();
		if (type == null) {
			return false;
		}
		switch (type) {
			case "message" -> {
				if (!data.has("message")) {
					return true;
				}
				JsonObject m = data.getAsJsonObject("message");
				State s = state;
				String from = Json.string(m, "from");
				boolean mine = s != null && from != null && from.equals(s.me);
				String other = mine ? Json.string(m, "to") : from;
				if (other == null) {
					return true;
				}
				Msg msg = msg(m);
				List<Msg> list = new ArrayList<>(chat(other));
				list.add(msg);
				CHATS.put(other, List.copyOf(list));
				if (!mine && !other.equals(openChat)) {
					String name = Json.string(data, "fromName");
					notifyChat((name == null ? "A friend" : name) + ": " + msg.text);
				} else if (!mine) {
					VeloNetwork.api("/v1/social/read", one("uuid", other), 10);
				}
				return true;
			}
			case "friend_request" -> {
				notifyChat(named(data) + " wants to be your friend");
				return true;
			}
			case "friend_added" -> {
				notifyChat("You and " + named(data) + " are now friends");
				return true;
			}
			case "friend_online" -> {
				notifyChat(named(data) + " is online");
				return true;
			}
			case "party" -> {
				applyParty(VeloNetwork.api("/v1/party/state", null, 15));
				return false;
			}
			case "party_invite" -> {
				String leader = Json.string(data, "leaderName");
				notifyChat((leader == null ? "Someone" : leader) + " invited you to a party");
				applyParty(VeloNetwork.api("/v1/party/state", null, 15));
				return false;
			}
			case "party_chat" -> {
				applyParty(VeloNetwork.api("/v1/party/state", null, 15));
				if (!"system".equals(Json.string(data, "kind")) && state != null && !state.me.equals(Json.string(data, "from"))) {
					notifyChat("[Party] " + Json.string(data, "name") + ": " + Json.string(data, "text"));
				}
				return false;
			}
			case "party_ping", "party_waypoint", "party_launch", "party_follow", "world_invite", "world_knock" -> {
				return false;   // not on 1.8.9
			}
			default -> {
				return true;
			}
		}
	}

	private static String named(JsonObject data) {
		String name = Json.string(data, "username");
		if (name == null && data.has("friend") && data.get("friend").isJsonObject()) {
			name = Json.string(data.getAsJsonObject("friend"), "username");
		}
		return name == null ? "Someone" : name;
	}

	private static void notifyChat(String text) {
		Async.later(() -> {
			Minecraft mc = Minecraft.getInstance();
			if (mc.world != null) {
				mc.gui.getChat().addMessage(new LiteralText("§c[Velo] §r" + text.replace('§', ' ')));
			}
		});
	}

	// ---- parsing ----

	private static State parseState(JsonObject json) {
		JsonObject me = json.has("me") && json.get("me").isJsonObject() ? json.getAsJsonObject("me") : null;
		List<Friend> friends = new ArrayList<>();
		for (JsonObject f : objects(json, "friends")) {
			JsonObject a = f.has("activity") && f.get("activity").isJsonObject() ? f.getAsJsonObject("activity") : null;
			friends.add(new Friend(Json.string(f, "uuid"), Json.string(f, "username"), Json.bool(f, "online"), Json.string(a, "kind"),
					Json.string(a, "detail"), number(f, "lastSeen"), (int) number(f, "unread")));
		}
		friends.sort((a, b) -> a.online != b.online ? (a.online ? -1 : 1) : a.name.compareToIgnoreCase(b.name));
		return new State(me == null ? "" : String.valueOf(Json.string(me, "uuid")), Json.bool(me, "invisible"), List.copyOf(friends),
				people(json, "incoming"), people(json, "outgoing"), people(json, "blocked"));
	}

	private static void applyParty(JsonObject json) {
		Party next = null;
		if (json.has("party") && json.get("party").isJsonObject()) {
			JsonObject p = json.getAsJsonObject("party");
			List<Member> members = new ArrayList<>();
			for (JsonObject m : objects(p, "members")) {
				members.add(new Member(Json.string(m, "uuid"), String.valueOf(Json.string(m, "name")), Json.bool(m, "online")));
			}
			List<Line> chat = new ArrayList<>();
			for (JsonObject l : objects(p, "chat")) {
				chat.add(new Line(Json.string(l, "from"), Json.string(l, "name"), String.valueOf(Json.string(l, "text")),
						"system".equals(Json.string(l, "kind"))));
			}
			next = new Party(Json.string(p, "id"), Json.string(p, "leader"), List.copyOf(members), List.copyOf(chat));
		}
		party = next;
		List<Invite> list = new ArrayList<>();
		for (JsonObject i : objects(json, "invites")) {
			String id = Json.string(i, "party");
			if (next == null || !id.equals(next.id)) {
				list.add(new Invite(id, String.valueOf(Json.string(i, "leaderName"))));
			}
		}
		invites = List.copyOf(list);
	}

	private static Msg msg(JsonObject m) {
		String text = "waypoint".equals(Json.string(m, "kind")) && m.has("waypoint") && m.get("waypoint").isJsonObject()
				? waypointText(m.getAsJsonObject("waypoint")) : String.valueOf(Json.string(m, "text"));
		return new Msg(Json.string(m, "from"), text, number(m, "time"));
	}

	private static String waypointText(JsonObject w) {
		return "Waypoint " + Json.string(w, "name") + " at " + number(w, "x") + " " + number(w, "y") + " " + number(w, "z");
	}

	private static long number(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : 0L;
	}

	private static List<JsonObject> objects(JsonObject o, String key) {
		List<JsonObject> out = new ArrayList<>();
		if (o.has(key) && o.get(key).isJsonArray()) {
			JsonArray array = o.getAsJsonArray(key);
			for (JsonElement e : array) {
				out.add(e.getAsJsonObject());
			}
		}
		return out;
	}

	private static List<Person> people(JsonObject o, String key) {
		List<Person> out = new ArrayList<>();
		for (JsonObject p : objects(o, key)) {
			out.add(new Person(Json.string(p, "uuid"), String.valueOf(Json.string(p, "username"))));
		}
		return List.copyOf(out);
	}

	// ---- actions (called on the client thread; {@code done} gets the line to show) ----

	private static JsonObject one(String key, String value) {
		JsonObject body = new JsonObject();
		body.addProperty(key, value);
		return body;
	}

	private static void action(String path, JsonObject body, String okText, java.util.function.BiConsumer<Boolean, String> done) {
		if (sample) {
			done.accept(true, okText);
			return;
		}
		Async.run(() -> {
			VeloNetwork.api(path, body, 15);
			// read back at once: the long poll may still be waiting
			if (path.startsWith("/v1/party/")) {
				applyParty(VeloNetwork.api("/v1/party/state", null, 15));
			} else {
				state = parseState(VeloNetwork.api("/v1/social/state", null, 15));
			}
			return okText;
		}, text -> done.accept(true, text), error -> done.accept(false, error));
	}

	public static void request(String target, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/social/request", one("target", target.trim()), "Friend request sent", done);
	}

	public static void respond(String uuid, boolean accept, java.util.function.BiConsumer<Boolean, String> done) {
		JsonObject body = one("uuid", uuid);
		body.addProperty("accept", accept);
		action("/v1/social/respond", body, accept ? "You're now friends" : "Request declined", done);
	}

	public static void cancel(String uuid, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/social/cancel", one("uuid", uuid), "Request cancelled", done);
	}

	public static void unfriend(String uuid, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/social/unfriend", one("uuid", uuid), "Friend removed", done);
	}

	public static void block(String target, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/social/block", one("target", target), "Blocked", done);
	}

	public static void unblock(String uuid, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/social/unblock", one("uuid", uuid), "Unblocked", done);
	}

	public static void invisible(boolean on, java.util.function.BiConsumer<Boolean, String> done) {
		JsonObject body = new JsonObject();
		body.addProperty("invisible", on);
		action("/v1/social/status", body, on ? "You appear offline now" : "You appear online now", done);
	}

	public static void message(String to, String text, java.util.function.BiConsumer<Boolean, String> done) {
		JsonObject body = one("to", to);
		body.addProperty("text", text);
		if (sample) {
			List<Msg> list = new ArrayList<>(chat(to));
			list.add(new Msg(state.me, text, System.currentTimeMillis()));
			CHATS.put(to, list);
			done.accept(true, "");
			return;
		}
		Async.run(() -> {
			VeloNetwork.api("/v1/social/message", body, 15);
			loadChat(to);
			return "";
		}, ok -> done.accept(true, ok), error -> done.accept(false, error));
	}

	/** Which chat is on screen (null = none): loads it and marks it read. */
	public static void openChat(String uuid) {
		openChat = uuid;
		if (uuid == null || sample) {
			return;
		}
		Friend f = friend(uuid);
		boolean unread = f != null && f.unread > 0;
		Async.run(() -> {
			loadChat(uuid);
			if (unread) {
				VeloNetwork.api("/v1/social/read", one("uuid", uuid), 10);
				state = parseState(VeloNetwork.api("/v1/social/state", null, 15));
			}
			return null;
		}, ok -> { }, error -> { });
	}

	private static void loadChat(String uuid) throws Exception {
		List<Msg> list = new ArrayList<>();
		for (JsonObject m : objects(VeloNetwork.api("/v1/social/messages?with=" + URLEncoder.encode(uuid, StandardCharsets.UTF_8), null, 15), "messages")) {
			list.add(msg(m));
		}
		CHATS.put(uuid, List.copyOf(list));
	}

	public static void partyCreate(java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/party/create", new JsonObject(), "Party started", done);
	}

	public static void partyInvite(String target, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/party/invite", one("target", target), "Party invite sent", done);
	}

	public static void partyRespond(String id, boolean accept, java.util.function.BiConsumer<Boolean, String> done) {
		JsonObject body = one("party", id);
		body.addProperty("accept", accept);
		action("/v1/party/respond", body, accept ? "You joined the party" : "Invite declined", done);
	}

	public static void partyLeave(java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/party/leave", new JsonObject(), "You left the party", done);
	}

	public static void partyKick(String uuid, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/party/kick", one("uuid", uuid), "Removed from the party", done);
	}

	public static void partyTransfer(String uuid, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/party/transfer", one("uuid", uuid), "Leadership handed over", done);
	}

	public static void partyChat(String text, java.util.function.BiConsumer<Boolean, String> done) {
		action("/v1/party/chat", one("text", text), "", done);
	}

	// ---- presence ----

	/** Client thread, once a tick: replies of actions, and what you're doing for your friends. */
	public static void tick(Minecraft mc) {
		Async.drain();
		if (++ticks % 100 != 0 || sample || VeloNetwork.sessionToken() == null) {
			return;
		}
		String kind = "menu";
		String detail = null;
		if (mc.world != null && mc.player != null) {
			ServerListEntry server = mc.getCurrentServerEntry();
			if (mc.isIntegratedServerRunning() && mc.getServer() != null) {
				kind = "singleplayer";
				detail = mc.getServer().getWorldName();
			} else if (server != null) {
				kind = "server";
				detail = server.ip;
			}
		}
		String print = kind + "|" + detail;
		long now = System.currentTimeMillis();
		if (print.equals(presence) && now - presenceAt < 60_000) {
			return;
		}
		presence = print;
		presenceAt = now;
		JsonObject body = one("kind", kind);
		if (detail != null) {
			body.addProperty("detail", detail);
		}
		Async.run(() -> VeloNetwork.api("/v1/social/presence", body, 10), ok -> { }, error -> presence = null);
	}

	/** Dev only: the screens with made-up friends for screenshots. */
	public static void sample(State s, Party p, List<Invite> i, Map<String, List<Msg>> chats) {
		sample = true;
		stop();
		state = s;
		party = p;
		invites = i;
		CHATS.putAll(chats);
	}

	public static boolean isSample() {
		return sample;
	}
}
