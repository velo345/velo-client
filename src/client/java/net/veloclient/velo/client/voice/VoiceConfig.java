package net.veloclient.velo.client.voice;

import net.veloclient.velo.config.ConfigManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Party voice settings ({@code ~/.velo-client/config/voice.json}). Plain fields: the audio threads read them live,
 * the settings screen writes them and calls {@link #save()}.
 */
public final class VoiceConfig {

	private static final String CONFIG_ID = "voice";

	/** Party voice at all (join the party = in voice). */
	public boolean enabled = true;
	/** 3D proximity (true, the in-game default) or hear the whole party everywhere (2D). */
	public boolean proximity = true;
	/** Blocks at which a party member fades out completely in 3D. */
	public float range = 48f;
	/** OpenAL device names; empty = system default. */
	public String inputDevice = "";
	public String outputDevice = "";
	/** 0..2 (1 = unchanged). */
	public float inputVolume = 1f;
	public float outputVolume = 1f;
	/** Push to talk (true) or voice activity (false). */
	public boolean pushToTalk = false;
	/** Voice activity threshold in dBFS (-80..0) when {@link #autoSensitivity} is off. */
	public float threshold = -45f;
	public boolean autoSensitivity = true;
	public boolean noiseSuppression = true;
	public boolean echoCancellation = true;
	public boolean muted = false;
	public boolean deafened = false;
	/** Show the small speaking list on the HUD. */
	public boolean hudList = true;
	/** Per-player volume (uuid without dashes -> 0..2). */
	public Map<String, Float> playerVolume = new LinkedHashMap<>();
	/** Players muted only on this PC (server-side mutes live on the server). */
	public Map<String, Boolean> localMuted = new LinkedHashMap<>();

	private static VoiceConfig instance;

	public static synchronized VoiceConfig get() {
		if (instance == null) {
			VoiceConfig loaded;
			try {
				loaded = ConfigManager.load(CONFIG_ID, VoiceConfig.class, new VoiceConfig());
			} catch (RuntimeException | LinkageError e) {
				loaded = new VoiceConfig();
			}
			if (loaded.playerVolume == null) {
				loaded.playerVolume = new LinkedHashMap<>();
			}
			if (loaded.localMuted == null) {
				loaded.localMuted = new LinkedHashMap<>();
			}
			instance = loaded;
		}
		return instance;
	}

	/** Tests and the offline harness: use this config instead of the file. */
	public static synchronized void use(VoiceConfig config) {
		instance = config;
	}

	public void save() {
		try {
			ConfigManager.save(CONFIG_ID, this);
		} catch (RuntimeException | LinkageError e) {
			// the offline harness has no config folder
		}
	}

	public float volumeOf(String uuid) {
		Float v = playerVolume.get(uuid);
		return v == null ? 1f : v;
	}

	public boolean locallyMuted(String uuid) {
		return Boolean.TRUE.equals(localMuted.get(uuid));
	}
}
