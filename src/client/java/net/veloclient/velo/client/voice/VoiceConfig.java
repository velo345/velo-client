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
	/** 90 Hz high-pass on the microphone (DC, rumble, mains hum). */
	public boolean highPass = true;
	/** Soft limiter on playback so loud volume settings never hard-clip. */
	public boolean limiter = true;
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
			diskStamp = stamp();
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
			diskStamp = stamp();
		} catch (RuntimeException | LinkageError e) {
			// the offline harness has no config folder
		}
	}

	/** Size and mtime of voice.json as this instance last read or wrote it (0 = no file / unknown). */
	private static long diskStamp;

	private static long stamp() {
		try {
			java.nio.file.Path file = net.veloclient.velo.config.VeloPaths.config().resolve(CONFIG_ID + ".json");
			return java.nio.file.Files.exists(file) ? java.nio.file.Files.getLastModifiedTime(file).toMillis() * 31 + java.nio.file.Files.size(file) : 0;
		} catch (java.io.IOException | RuntimeException | LinkageError e) {
			return 0;
		}
	}

	/**
	 * Picks up edits somebody else made to voice.json while the game runs - the launcher's Voice Chat settings
	 * (launcher-rs/VOICE_SETTINGS.md) - into this very instance, so every reader sees them on the next frame and a
	 * changed device reopens. Called by the voice supervisor several times a second; one stat call when nothing changed.
	 */
	public static synchronized void refreshFromDisk() {
		if (instance == null) {
			return;
		}
		long now = stamp();
		if (now == 0 || now == diskStamp) {
			return;
		}
		diskStamp = now;
		VoiceConfig fresh;
		try {
			fresh = ConfigManager.load(CONFIG_ID, VoiceConfig.class, null);
		} catch (RuntimeException | LinkageError e) {
			return;
		}
		if (fresh == null) {
			return;
		}
		for (java.lang.reflect.Field f : VoiceConfig.class.getDeclaredFields()) {
			int mod = f.getModifiers();
			if (java.lang.reflect.Modifier.isStatic(mod) || java.lang.reflect.Modifier.isFinal(mod)) {
				continue;
			}
			try {
				f.set(instance, f.get(fresh));
			} catch (IllegalAccessException ignored) {
				// public fields only
			}
		}
		if (instance.inputDevice == null) {
			instance.inputDevice = "";
		}
		if (instance.outputDevice == null) {
			instance.outputDevice = "";
		}
		if (instance.playerVolume == null) {
			instance.playerVolume = new LinkedHashMap<>();
		}
		if (instance.localMuted == null) {
			instance.localMuted = new LinkedHashMap<>();
		}
		instance.inputVolume = Math.max(0f, Math.min(2f, instance.inputVolume));
		instance.outputVolume = Math.max(0f, Math.min(2f, instance.outputVolume));
		instance.threshold = Math.max(-80f, Math.min(0f, instance.threshold));
	}

	public float volumeOf(String uuid) {
		Float v = playerVolume.get(uuid);
		return v == null ? 1f : v;
	}

	public boolean locallyMuted(String uuid) {
		return Boolean.TRUE.equals(localMuted.get(uuid));
	}
}
