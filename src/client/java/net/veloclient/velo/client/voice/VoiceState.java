package net.veloclient.velo.client.voice;

import com.google.gson.JsonObject;

import java.util.UUID;

/**
 * Read-only voice indicators for any UI (HUD speaking list, tab list, above heads, the pause menu's party panel, the
 * friends screens). Cheap and safe on the render thread. Uuids may be passed with or without dashes.
 */
public final class VoiceState {

	/** What to show next to a party member. */
	public enum Status {
		/** Not in voice (or not in your party). */
		OFF,
		/** In voice but their link isn't up yet. */
		CONNECTING,
		CONNECTED,
		/** Microphone muted. */
		MUTED,
		/** Hears nothing (and says nothing). */
		DEAFENED,
		/** In voice without a working microphone. */
		NO_MIC,
		/** Talking from the Velo launcher (always heard in 2D). */
		LAUNCHER
	}

	public static final int GREEN = 0xFF3BD16F;
	public static final int RED = 0xFFE5484D;
	public static final int GREY = 0xFF8A8F98;

	private VoiceState() {
	}

	private static String key(UUID uuid) {
		return uuid == null ? "" : uuid.toString().replace("-", "");
	}

	private static String key(String uuid) {
		return uuid == null ? "" : uuid.replace("-", "").toLowerCase();
	}

	/** You are connected to party voice. */
	public static boolean active() {
		return VoiceChat.link() == VoiceChat.Link.CONNECTED;
	}

	public static boolean isSpeaking(UUID uuid) {
		return isSpeaking(key(uuid));
	}

	public static boolean isSpeaking(String uuid) {
		String k = key(uuid);
		if (k.equals(VoiceChat.demoSpeaker())) {
			return true;
		}
		if (k.equals(VoiceChat.selfUuid())) {
			return VoiceChat.selfSpeaking() && (active() || VoiceChat.micTest());
		}
		VoiceSpeaker speaker = VoiceChat.remote(k);
		return speaker != null && !VoiceConfig.get().deafened && !VoiceConfig.get().locallyMuted(k)
				&& System.nanoTime() - speaker.lastHeardNanos < 250_000_000L;
	}

	/** 0..1 smoothed loudness (for a pulsing glow); 0 when silent. */
	public static float level(UUID uuid) {
		return level(key(uuid));
	}

	public static float level(String uuid) {
		String k = key(uuid);
		if (k.equals(VoiceChat.selfUuid())) {
			return VoiceChat.selfLevel();
		}
		VoiceSpeaker speaker = VoiceChat.remote(k);
		return speaker == null || !isSpeaking(k) ? 0f : speaker.level;
	}

	public static Status state(UUID uuid) {
		return state(key(uuid));
	}

	public static Status state(String uuid) {
		String k = key(uuid);
		if (k.equals(VoiceChat.selfUuid())) {
			VoiceConfig c = VoiceConfig.get();
			VoiceChat.Link link = VoiceChat.link();
			if (link == VoiceChat.Link.OFF || link == VoiceChat.Link.ERROR || link == VoiceChat.Link.NO_UDP) {
				return Status.OFF;
			}
			if (link == VoiceChat.Link.CONNECTING) {
				return Status.CONNECTING;
			}
			if (c.deafened) {
				return Status.DEAFENED;
			}
			if (c.muted) {
				return Status.MUTED;
			}
			return VoiceChat.noMic() ? Status.NO_MIC : Status.CONNECTED;
		}
		JsonObject s = VoiceChat.serverState(k);
		if (s == null) {
			return VoiceChat.remote(k) != null && isSpeaking(k) ? Status.CONNECTED : Status.OFF;
		}
		if (!bool(s, "connected")) {
			return Status.CONNECTING;
		}
		if (bool(s, "deafened")) {
			return Status.DEAFENED;
		}
		if (bool(s, "muted")) {
			return Status.MUTED;
		}
		if (bool(s, "noMic")) {
			return Status.NO_MIC;
		}
		return s.has("kind") && "launcher".equals(s.get("kind").getAsString()) ? Status.LAUNCHER : Status.CONNECTED;
	}

	/** You muted this player (only for you). */
	public static boolean mutedByMe(UUID uuid) {
		return VoiceConfig.get().locallyMuted(key(uuid));
	}

	/**
	 * ARGB of the ring/glow to draw around a member's head, 0 for none: green while speaking, red when muted or
	 * deafened, grey without a microphone.
	 */
	public static int ringColor(UUID uuid) {
		return ringColor(key(uuid));
	}

	public static int ringColor(String uuid) {
		if (isSpeaking(uuid)) {
			return GREEN;
		}
		return switch (state(uuid)) {
			case MUTED, DEAFENED -> RED;
			case NO_MIC -> GREY;
			default -> 0;
		};
	}

	/** Short label for tooltips and lists. */
	public static String label(Status status) {
		return switch (status) {
			case OFF -> "Not in voice";
			case CONNECTING -> "Connecting";
			case CONNECTED -> "In voice";
			case MUTED -> "Muted";
			case DEAFENED -> "Deafened";
			case NO_MIC -> "No microphone";
			case LAUNCHER -> "In voice (launcher)";
		};
	}

	private static boolean bool(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() && o.get(key).getAsBoolean();
	}
}
