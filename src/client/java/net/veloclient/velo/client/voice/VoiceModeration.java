package net.veloclient.velo.client.voice;

import com.google.gson.JsonObject;
import net.veloclient.velo.client.network.SocialClient;

import java.util.concurrent.CompletableFuture;

/** Voice mutes (kept on the Velo server, so they hold in every party and in the launcher) and voice reports. */
public final class VoiceModeration {

	private VoiceModeration() {
	}

	/** Never hear {@code uuid} again (or again hear them). Completes with an error message, or null. */
	public static CompletableFuture<String> setServerMute(String uuid, boolean muted) {
		JsonObject body = new JsonObject();
		body.addProperty("uuid", uuid);
		body.addProperty("muted", muted);
		return SocialClient.request("/v1/voice/mute", body).thenApply(SocialClient.Reply::error);
	}

	/**
	 * Reports {@code uuid} from party voice; with {@code attachVoice} the relay attaches the last 60 seconds of the
	 * party's voice it holds in memory. Completes with the reply (error or {@code voiceSeconds}).
	 */
	public static CompletableFuture<SocialClient.Reply> report(String uuid, String category, String reason, boolean attachVoice) {
		JsonObject body = new JsonObject();
		body.addProperty("target", uuid);
		body.addProperty("category", category);
		body.addProperty("reason", reason == null ? "" : reason);
		body.addProperty("attachVoice", attachVoice);
		return SocialClient.request("/v1/voice/report", body);
	}
}
