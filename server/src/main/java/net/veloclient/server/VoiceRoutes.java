package net.veloclient.server;

import com.sun.net.httpserver.HttpServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /v1/voice/*} - see {@link VoiceService}. Bearer-session auth like the party routes; {@code join} is refused
 * for voice-banned players (SocialRoutes maps it to the "voice" service).
 * <ul>
 * <li>{@code POST /v1/voice/join {key, kind, flags}} - X25519 public key (base64) in, session id + server key + relay out</li>
 * <li>{@code POST /v1/voice/leave {kind}}</li>
 * <li>{@code GET /v1/voice/party} - who in your party is speaking, and everyone's voice state (the launcher polls it)</li>
 * <li>{@code GET /v1/voice/mutes}, {@code POST /v1/voice/mute {uuid, muted}} - players you never want to hear</li>
 * </ul>
 */
final class VoiceRoutes {

	private VoiceRoutes() {
	}

	private record JoinRequest(String key, String kind, int flags) {
	}

	private record LeaveRequest(String kind) {
	}

	private record MuteRequest(String uuid, boolean muted) {
	}

	private record Ok(boolean ok) {
	}

	static void register(HttpServer server, SessionRegistry registry, SocialService social, VoiceService voice) {
		SocialRoutes.route(server, registry, "/v1/voice/join", "POST", (ex, me) -> {
			JoinRequest r = JsonHttp.readBody(ex, JoinRequest.class);
			JsonHttp.writeJson(ex, 200, voice.join(me, r.kind(), r.key(), r.flags()));
		});
		SocialRoutes.route(server, registry, "/v1/voice/leave", "POST", (ex, me) -> {
			LeaveRequest r = JsonHttp.readBody(ex, LeaveRequest.class);
			voice.leave(me, r == null ? null : r.kind());
			JsonHttp.writeJson(ex, 200, new Ok(true));
		});
		SocialRoutes.route(server, registry, "/v1/voice/party", "GET", (ex, me) -> JsonHttp.writeJson(ex, 200, voice.partyView(me)));
		SocialRoutes.route(server, registry, "/v1/voice/mutes", "GET", (ex, me) -> {
			List<Map<String, String>> list = new ArrayList<>();
			for (String uuid : voice.mutes(me)) {
				Map<String, String> entry = new LinkedHashMap<>();
				entry.put("uuid", uuid);
				entry.put("name", social.usernameOf(uuid));
				list.add(entry);
			}
			JsonHttp.writeJson(ex, 200, Map.of("muted", list));
		});
		SocialRoutes.route(server, registry, "/v1/voice/mute", "POST", (ex, me) -> {
			MuteRequest r = JsonHttp.readBody(ex, MuteRequest.class);
			voice.setMuted(me, SocialRoutes.requireUuid(r.uuid()), r.muted());
			JsonHttp.writeJson(ex, 200, new Ok(true));
		});
	}
}
