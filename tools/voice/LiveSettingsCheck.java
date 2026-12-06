package net.veloclient.velo.client.voice;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The launcher edits voice.json while the game runs: the same VoiceConfig instance must follow (run with -Dvelo.bench.config=dir). */
public final class LiveSettingsCheck {
	static void check(boolean ok, String what) {
		System.out.println((ok ? "ok   " : "FAIL ") + what);
		if (!ok) {
			System.exit(1);
		}
	}

	public static void main(String[] args) throws Exception {
		Path dir = Path.of(System.getProperty("velo.bench.config"));
		Files.createDirectories(dir);
		Files.deleteIfExists(dir.resolve("voice.json"));
		VoiceConfig c = VoiceConfig.get();
		check(c.noiseSuppression && c.highPass && c.outputVolume == 1f, "defaults without a file");
		c.pushToTalk = true;
		c.save();
		VoiceConfig.refreshFromDisk();
		check(VoiceConfig.get() == c && c.pushToTalk, "own save is not re-read as a foreign change");
		Thread.sleep(20);
		// what the launcher writes: only the keys it knows, plus one the game owns kept as-is by the launcher
		Files.writeString(dir.resolve("voice.json"), "{\"inputDevice\":\"headset (usb)\",\"outputVolume\":0.5,\"noiseSuppression\":false,\"pushToTalk\":false,\"threshold\":-40,\"autoSensitivity\":false,\"proximity\":false}");
		VoiceConfig.refreshFromDisk();
		check(VoiceConfig.get() == c, "same instance (readers keep their reference)");
		check(!c.noiseSuppression && c.outputVolume == 0.5f && !c.pushToTalk && !c.autoSensitivity && c.threshold == -40f && !c.proximity, "launcher keys applied live");
		check(c.highPass && c.limiter && c.echoCancellation, "keys the launcher did not write keep their defaults");
		check(c.playerVolume != null && c.localMuted != null, "maps never null");
		List<String> devices = List.of("OpenAL Soft on Speakers (Realtek)", "OpenAL Soft on Headset (USB)");
		check("OpenAL Soft on Headset (USB)".equals(AudioIo.resolve(c.inputDevice, devices)), "launcher's plain device name finds the OpenAL device");
		check("".equals(AudioIo.resolve("", devices)) && "".equals(AudioIo.resolve("Gone device", devices)), "empty or unknown name = system default");
		check("OpenAL Soft on Speakers (Realtek)".equals(AudioIo.resolve("OpenAL Soft on Speakers (Realtek)", devices)), "exact name stays");
		Files.writeString(dir.resolve("voice.json"), "{ broken");
		VoiceConfig.refreshFromDisk();
		check(c.outputVolume == 0.5f, "a broken file changes nothing");
		System.out.println("all live-settings checks passed");
	}
}
