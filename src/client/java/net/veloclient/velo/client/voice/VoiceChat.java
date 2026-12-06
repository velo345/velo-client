package net.veloclient.velo.client.voice;

import com.google.gson.JsonObject;
import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;
import net.veloclient.velo.client.voice.dsp.EchoCanceller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Velo party voice: join a party and you're in voice. A supervisor thread connects when you're in a party with
 * someone (and voice is on), keeps the encrypted session alive, reconnects with backoff and leaves when the party
 * does. The capture thread runs the microphone chain ({@link VoiceProcessor}) and sends Opus frames while you talk
 * (voice activity or push to talk); {@link VoicePlayback} plays everyone else. Minecraft-free: the game side plugs
 * in through {@link Env} and {@link VoicePlayback.Positions} (see {@code VoiceGame}).
 */
public final class VoiceChat {

	static final Logger LOG = LoggerFactory.getLogger("Velo voice");

	/** What voice needs from the rest of the client. */
	public interface Env {
		String apiBase();

		String token();

		/** Own uuid (32 hex, no dashes), or null before sign-in. */
		String selfUuid();

		/** Party members incl. yourself (32 hex), empty without a party. */
		List<String> partyMembers();

		/** The server's {@code voiceState} of a member from the party view, or null. */
		JsonObject voiceState(String uuid);

		/** "game" or "launcher". */
		default String kind() {
			return "game";
		}
	}

	/** Your own link to the relay. */
	public enum Link {
		OFF, CONNECTING, CONNECTED, NO_UDP, ERROR
	}

	private static final long SPEAKING_NANOS = 250_000_000L;
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

	private static volatile Env env;
	private static volatile VoiceConnection connection;
	private static final EchoCanceller.FarEnd FAR_END = new EchoCanceller.FarEnd();
	private static final VoicePlayback PLAYBACK = new VoicePlayback(FAR_END);
	private static final VoiceProcessor PROCESSOR = new VoiceProcessor(FAR_END);
	private static volatile Thread supervisor;
	private static volatile Thread capture;
	private static volatile boolean captureRunning;
	private static volatile boolean micOpen;
	private static volatile boolean noMic;
	private static volatile Link link = Link.OFF;
	private static volatile String lastError;
	private static volatile long retryAt;
	private static volatile long backoff = 2000;
	private static volatile long lastKeepalive;
	private static volatile boolean pushToTalkHeld;
	private static volatile boolean micTest;
	private static volatile long meterUntil;
	private static volatile long selfSpeakingNanos;
	private static volatile float selfLevel;
	private static volatile String micName = "";
	private static volatile String openedInput;
	private static volatile String openedOutput;
	private static volatile boolean leaveSent = true;

	private VoiceChat() {
	}

	/** Starts the supervisor (once). Safe to call before sign-in: it waits for a session and a party. */
	public static synchronized void start(Env environment) {
		env = environment;
		if (supervisor != null) {
			return;
		}
		supervisor = Thread.ofPlatform().daemon().name("velo-voice").start(VoiceChat::supervise);
	}

	public static void setPositions(VoicePlayback.Positions positions) {
		PLAYBACK.setPositions(positions);
	}

	// ---- controls (any thread) ----

	public static boolean muted() {
		return VoiceConfig.get().muted;
	}

	public static boolean deafened() {
		return VoiceConfig.get().deafened;
	}

	public static void setMuted(boolean muted) {
		VoiceConfig c = VoiceConfig.get();
		c.muted = muted;
		if (!muted) {
			c.deafened = false;
		}
		c.save();
		lastKeepalive = 0;
	}

	/** Deafen = hear nothing and say nothing (like Discord); undeafen restores the mic. */
	public static void setDeafened(boolean deafened) {
		VoiceConfig c = VoiceConfig.get();
		c.deafened = deafened;
		c.save();
		lastKeepalive = 0;
	}

	public static boolean proximity() {
		return VoiceConfig.get().proximity;
	}

	public static void setProximity(boolean proximity) {
		VoiceConfig c = VoiceConfig.get();
		c.proximity = proximity;
		c.save();
		lastKeepalive = 0;
	}

	public static void setPushToTalkHeld(boolean held) {
		pushToTalkHeld = held;
	}

	/** Hear yourself through the whole chain (no party needed). */
	public static void setMicTest(boolean on) {
		micTest = on;
	}

	public static boolean micTest() {
		return micTest;
	}

	/** Keeps the microphone open for the settings meter for a moment (called every frame while the meter shows). */
	public static void wantMeter() {
		meterUntil = System.currentTimeMillis() + 1500;
	}

	public static Link link() {
		return demoParty != null ? Link.CONNECTED : link;
	}

	// ---- dev only: the screenshot tour's "voice" scene shows the indicators with a fake party, no network ----

	private static volatile JsonObject demoParty;
	private static volatile String demoSpeaker;

	/** A fake party (null = off) with {@code speaker} (uuid without dashes) talking; never connects anywhere. */
	public static void demo(JsonObject party, String speaker) {
		demoParty = party;
		demoSpeaker = speaker;
	}

	static JsonObject demoParty() {
		return demoParty;
	}

	static String demoSpeaker() {
		return demoSpeaker;
	}

	public static String lastError() {
		return lastError;
	}

	public static boolean hasMicrophone() {
		return !noMic;
	}

	public static String microphoneName() {
		return micName;
	}

	public static float inputLevelDb() {
		return micOpen ? PROCESSOR.levelDb() : -100f;
	}

	public static float autoThresholdDb() {
		return PROCESSOR.autoThresholdDb();
	}

	public static float echoReductionDb() {
		return PROCESSOR.echoReductionDb();
	}

	public static long rttMillis() {
		VoiceConnection c = connection;
		return c == null ? -1 : c.rtt();
	}

	/** Players in voice with you right now (the relay's count). */
	public static int connectedMates() {
		VoiceConnection c = connection;
		return c == null ? 0 : c.mates();
	}

	public static String playbackFailure() {
		return PLAYBACK.failure();
	}

	/** Reconnect now (after a settings change, a ban appeal, a network change). */
	public static void retryNow() {
		retryAt = 0;
		backoff = 2000;
		lastError = null;
	}

	// ---- for VoiceState ----

	static String selfUuid() {
		Env e = env;
		return e == null ? null : e.selfUuid();
	}

	static boolean selfSpeaking() {
		return System.nanoTime() - selfSpeakingNanos < SPEAKING_NANOS;
	}

	static float selfLevel() {
		return selfSpeaking() ? selfLevel : 0f;
	}

	static VoiceSpeaker remote(String uuid) {
		return PLAYBACK.existing(uuid);
	}

	static Map<String, VoiceSpeaker> remotes() {
		return PLAYBACK.speakers();
	}

	static JsonObject serverState(String uuid) {
		Env e = env;
		return e == null ? null : e.voiceState(uuid);
	}

	static boolean noMic() {
		return noMic;
	}

	static int flags() {
		VoiceConfig c = VoiceConfig.get();
		int f = 0;
		if (c.muted || c.deafened) {
			f |= 1;
		}
		if (c.deafened) {
			f |= 2;
		}
		if (noMic) {
			f |= 4;
		}
		if (c.proximity && "game".equals(env == null ? "game" : env.kind())) {
			f |= 8;
		}
		return f;
	}

	// ---- the supervisor ----

	private static void supervise() {
		while (true) {
			try {
				step();
			} catch (Throwable t) {
				LOG.warn("Velo voice: supervisor step failed", t);
			}
			try {
				Thread.sleep(200);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private static void step() {
		Env e = env;
		VoiceConfig.refreshFromDisk();
		VoiceConfig config = VoiceConfig.get();
		long now = System.currentTimeMillis();
		List<String> members = e == null ? List.of() : e.partyMembers();
		boolean want = e != null && config.enabled && e.token() != null && e.apiBase() != null && members.size() >= 2 && demoParty == null;
		VoiceConnection c = connection;

		if (c != null && (!want || !c.isOpen())) {
			disconnect(c, !c.isOpen() ? link : Link.OFF);
			c = null;
		}
		if (want && c == null && now >= retryAt) {
			link = Link.CONNECTING;
			try {
				c = VoiceConnection.open(HTTP, e.apiBase(), e.token(), e.kind(), flags(), new VoiceConnection.Listener() {
					@Override
					public void audio(String speaker, int seq, boolean end, boolean launcher, byte[] opus) {
						PLAYBACK.speaker(speaker).offer(seq, opus, end, launcher);
					}

					@Override
					public void kicked(String reason) {
						lastError = reason == null || reason.isBlank() ? "Disconnected from voice" : reason;
						link = Link.ERROR;
						retryAt = System.currentTimeMillis() + 60_000;
					}
				});
				connection = c;
				leaveSent = false;
				lastKeepalive = 0;
				lastError = null;
				LOG.info("Velo voice: joined party voice");
			} catch (VoiceConnection.JoinException ex) {
				lastError = ex.getMessage();
				link = Link.ERROR;
				retryAt = now + (ex.status == 403 || ex.status == 429 ? 60_000 : nextBackoff());
			} catch (Exception ex) {
				lastError = "Couldn't reach voice: " + ex.getMessage();
				link = Link.ERROR;
				retryAt = now + nextBackoff();
			}
		}
		if (!want && link != Link.ERROR) {
			link = Link.OFF;
		}
		if (!want && !leaveSent && e != null && e.token() != null) {
			leaveSent = true;
			String base = e.apiBase();
			String token = e.token();
			String kind = e.kind();
			Thread.ofVirtual().start(() -> postLeave(base, token, kind));
		}
		if (c != null) {
			if (now - lastKeepalive >= c.keepaliveMillis) {
				lastKeepalive = now;
				c.keepalive(flags());
			}
			if (c.healthy()) {
				link = Link.CONNECTED;
				backoff = 2000;
			} else if (now - c.createdAt > 8000) {
				// no answers: the UDP path is blocked or the session expired
				lastError = c.everAnswered() ? "Lost the voice connection" : "Voice can't get through (UDP 25600 blocked?)";
				disconnect(c, c.everAnswered() ? Link.CONNECTING : Link.NO_UDP);
				retryAt = now + nextBackoff();
				c = null;
			}
		}

		// devices follow the settings
		boolean playbackWanted = c != null || micTest;
		if (playbackWanted && !java.util.Objects.equals(openedOutput, config.outputDevice)) {
			openedOutput = config.outputDevice;
			PLAYBACK.restart(config.outputDevice);
		} else if (playbackWanted) {
			PLAYBACK.start(config.outputDevice);
		} else {
			PLAYBACK.stop();
			openedOutput = null;
		}
		boolean micWanted = (c != null && !config.muted && !config.deafened) || micTest || now < meterUntil;
		if (micWanted && captureRunning && !java.util.Objects.equals(openedInput, config.inputDevice)) {
			stopCapture();
		}
		if (micWanted && !captureRunning && now >= retryMicAt) {
			startCapture(config.inputDevice);
		} else if (!micWanted && captureRunning) {
			stopCapture();
		}
	}

	private static long nextBackoff() {
		long b = backoff;
		backoff = Math.min(60_000, backoff * 2);
		return b;
	}

	private static void disconnect(VoiceConnection c, Link next) {
		connection = null;
		c.shutdown();
		link = next;
	}

	private static void postLeave(String base, String token, String kind) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/v1/voice/leave"))
					.header("Authorization", "Bearer " + token)
					.header("Content-Type", "application/json")
					.timeout(Duration.ofSeconds(8))
					.POST(HttpRequest.BodyPublishers.ofString("{\"kind\":\"" + kind + "\"}"))
					.build();
			HTTP.send(request, HttpResponse.BodyHandlers.discarding());
		} catch (Exception ignored) {
			// the session times out on its own
		}
	}

	// ---- capture ----

	private static synchronized void startCapture(String device) {
		if (captureRunning) {
			return;
		}
		captureRunning = true;
		openedInput = device;
		capture = Thread.ofPlatform().daemon().name("velo-voice-mic").start(() -> captureLoop(device));
	}

	private static synchronized void stopCapture() {
		captureRunning = false;
		Thread t = capture;
		capture = null;
		if (t != null) {
			try {
				t.join(1000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static void captureLoop(String device) {
		String test = System.getProperty("velo.voice.testInput");
		AudioIo.MicInput mic = test != null && !test.isBlank() ? new AudioIo.WavMic(Path.of(test)) : new AudioIo.OpenAlMic(device);
		if (!mic.open()) {
			noMic = true;
			micName = "";
			lastKeepalive = 0;
			captureRunning = false;
			// try again a bit later (a headset plugged in)
			retryMicAt = System.currentTimeMillis() + 5000;
			return;
		}
		noMic = false;
		micOpen = true;
		micName = mic.name();
		PROCESSOR.reset();
		short[] frame = new short[VoiceProcessor.FRAME];
		byte[] packet = new byte[1275];
		OpusEncoder encoder;
		try {
			encoder = new OpusEncoder(AudioIo.RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
			encoder.setBitrate(32_000);
			encoder.setComplexity(5);
			encoder.setUseInbandFEC(true);
			encoder.setPacketLossPercent(8);
			encoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
		} catch (Exception e) {
			LOG.warn("Velo voice: no encoder", e);
			mic.shutdown();
			micOpen = false;
			captureRunning = false;
			return;
		}
		int seq = (int) (System.nanoTime() & 0xFFFF);
		boolean wasSending = false;
		try {
			while (captureRunning) {
				long recorded = mic.read(frame);
				if (recorded < 0) {
					Thread.sleep(4);
					continue;
				}
				VoiceConfig config = VoiceConfig.get();
				boolean voice = PROCESSOR.process(frame, recorded, config);
				boolean talking = config.pushToTalk ? pushToTalkHeld : voice;
				VoiceConnection c = connection;
				boolean send = talking && !config.muted && !config.deafened && (c != null || micTest);
				if (send) {
					int length = encoder.encode(frame, 0, VoiceProcessor.FRAME, packet, 0, packet.length);
					seq++;
					if (c != null) {
						c.sendAudio(seq, false, packet, length);
					}
					if (micTest) {
						PLAYBACK.speaker("self").offer(seq, java.util.Arrays.copyOf(packet, length), false, false);
					}
					selfSpeakingNanos = System.nanoTime();
					selfLevel = Math.max(0f, Math.min(1f, (PROCESSOR.levelDb() + 60f) / 50f));
					wasSending = true;
				} else if (wasSending) {
					seq++;
					if (c != null) {
						c.sendAudio(seq, true, packet, 0);
					}
					if (micTest) {
						PLAYBACK.speaker("self").offer(seq, new byte[0], true, false);
					}
					wasSending = false;
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			LOG.warn("Velo voice: microphone stopped", e);
		} finally {
			mic.shutdown();
			micOpen = false;
			captureRunning = false;
		}
	}

	private static volatile long retryMicAt;

	/** Clean shutdown (game closing). */
	public static void shutdown() {
		VoiceConnection c = connection;
		if (c != null) {
			disconnect(c, Link.OFF);
		}
		stopCapture();
		PLAYBACK.stop();
	}
}
