package net.veloclient.velo.client.voice;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.client.network.VeloServerClient;

import java.util.ArrayList;
import java.util.List;

/**
 * Party voice inside the game: hands {@link VoiceChat} the Velo session and the party (from {@link SocialClient}),
 * and the world positions of party members for 3D ({@link VoiceWorld}). Started once from the client entrypoint.
 */
public final class VoiceGame {

	private VoiceGame() {
	}

	public static void init() {
		VoiceChat.start(new VoiceChat.Env() {
			@Override
			public String apiBase() {
				return VeloServerClient.serverBaseUrl();
			}

			@Override
			public String token() {
				return VeloServerClient.sessionToken();
			}

			@Override
			public String selfUuid() {
				String uuid = SocialClient.myUuidPublic();
				return uuid == null ? null : uuid.replace("-", "").toLowerCase();
			}

			@Override
			public List<String> partyMembers() {
				JsonObject party = SocialClient.party();
				if (party == null || !party.has("members") || !party.get("members").isJsonArray()) {
					return List.of();
				}
				List<String> out = new ArrayList<>();
				for (JsonElement e : party.getAsJsonArray("members")) {
					if (e.isJsonObject() && e.getAsJsonObject().has("uuid")) {
						out.add(e.getAsJsonObject().get("uuid").getAsString().replace("-", "").toLowerCase());
					}
				}
				return out;
			}

			@Override
			public JsonObject voiceState(String uuid) {
				JsonObject member = member(uuid);
				return member != null && member.has("voiceState") && member.get("voiceState").isJsonObject() ? member.getAsJsonObject("voiceState") : null;
			}
		});
		VoiceChat.setPositions(VoiceWorld::relative);
		VoiceWorld.register();
		VoiceKeys.register();
		VoiceIndicators.register();
	}

	/** The party member's entry from the party view (uuid without dashes), or null. */
	public static JsonObject member(String uuid) {
		JsonObject party = SocialClient.party();
		if (party == null || !party.has("members") || !party.get("members").isJsonArray()) {
			return null;
		}
		String k = uuid.replace("-", "").toLowerCase();
		JsonArray members = party.getAsJsonArray("members");
		for (JsonElement e : members) {
			if (e.isJsonObject()) {
				JsonObject m = e.getAsJsonObject();
				if (m.has("uuid") && k.equals(m.get("uuid").getAsString().replace("-", "").toLowerCase())) {
					return m;
				}
			}
		}
		return null;
	}

	/** A party member's name from the party view, or null. */
	public static String nameOf(String uuid) {
		JsonObject m = member(uuid);
		return m != null && m.has("name") && !m.get("name").isJsonNull() ? m.get("name").getAsString() : null;
	}
}
