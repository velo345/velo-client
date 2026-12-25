package net.veloclient.velo.client.voice;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.util.Base64;

/**
 * One encrypted voice session with the Velo relay: the HTTPS key exchange ({@code /v1/voice/join}), then a UDP
 * socket with its own receive thread. Audio and keepalives go out sealed with the client->server key; everything
 * that arrives must open with the server->client key and pass the replay window, or it's ignored.
 */
final class VoiceConnection {

	interface Listener {
		void audio(String speaker, int seq, boolean end, boolean launcher, byte[] opus);

		void kicked(String reason);
	}

	/** Thrown by {@link #open} with the server's message (e.g. a voice ban) so the UI can show it. */
	static final class JoinException extends IOException {
		final int status;

		JoinException(int status, String message) {
			super(message);
			this.status = status;
		}
	}

	private final DatagramSocket socket;
	private final InetSocketAddress relay;
	private final VoiceCrypto.Sealer sealer;
	private final VoiceCrypto.Opener opener;
	private final Listener listener;
	private final Thread receiver;
	private volatile boolean open = true;
	private volatile long lastPong;
	private volatile long rttMillis = -1;
	private volatile int mates;
	final long createdAt = System.currentTimeMillis();
	final long keepaliveMillis;

	private VoiceConnection(DatagramSocket socket, InetSocketAddress relay, VoiceCrypto.Sealer sealer, VoiceCrypto.Opener opener,
			long keepaliveMillis, Listener listener) {
		this.socket = socket;
		this.relay = relay;
		this.sealer = sealer;
		this.opener = opener;
		this.keepaliveMillis = keepaliveMillis;
		this.listener = listener;
		this.receiver = Thread.ofPlatform().daemon().name("velo-voice-net").start(this::receive);
	}

	/**
	 * Key exchange over HTTPS, then the UDP socket. {@code base}/{@code token}: the Velo API and the player's session
	 * (TLS authenticates the server, the token the player).
	 */
	static VoiceConnection open(HttpClient http, String base, String token, String kind, int flags, Listener listener) throws IOException {
		KeyPair mine;
		try {
			mine = VoiceCrypto.newKeyPair();
		} catch (GeneralSecurityException e) {
			throw new IOException("No X25519 on this Java", e);
		}
		JsonObject body = new JsonObject();
		body.addProperty("key", Base64.getEncoder().encodeToString(VoiceCrypto.rawPublic(mine.getPublic())));
		body.addProperty("kind", kind);
		body.addProperty("flags", flags);
		HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/v1/voice/join"))
				.header("Authorization", "Bearer " + token)
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.timeout(Duration.ofSeconds(10))
				.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response;
		try {
			response = http.send(request, HttpResponse.BodyHandlers.ofString());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted");
		}
		if (response.statusCode() / 100 != 2) {
			String message = "Voice unavailable (HTTP " + response.statusCode() + ")";
			try {
				JsonObject error = JsonParser.parseString(response.body()).getAsJsonObject();
				if (error.has("error")) {
					message = error.get("error").getAsString();
				}
			} catch (RuntimeException ignored) {
				// not JSON
			}
			throw new JoinException(response.statusCode(), message);
		}
		JsonObject r = JsonParser.parseString(response.body()).getAsJsonObject();
		long id = Long.parseUnsignedLong(r.get("session").getAsString(), 16);
		try {
			byte[] shared = VoiceCrypto.sharedSecret(mine.getPrivate(), VoiceCrypto.publicFromRaw(Base64.getDecoder().decode(r.get("key").getAsString())));
			byte[][] keys = VoiceCrypto.sessionKeys(shared, id);
			String host = r.get("host").getAsString();
			int port = r.get("port").getAsInt();
			InetSocketAddress relay = new InetSocketAddress(InetAddress.getByName(host), port);
			DatagramSocket socket = new DatagramSocket();
			socket.setSoTimeout(1000);
			socket.connect(relay);
			return new VoiceConnection(socket, relay, new VoiceCrypto.Sealer(keys[0], VoiceCrypto.SALT_C2S, id),
					new VoiceCrypto.Opener(keys[1], VoiceCrypto.SALT_S2C), r.has("keepalive") ? r.get("keepalive").getAsLong() : 2000, listener);
		} catch (GeneralSecurityException | RuntimeException e) {
			throw new IOException("Bad voice handshake", e);
		}
	}

	void sendAudio(int seq, boolean end, byte[] opus, int length) {
		byte[] plain = new byte[5 + length];
		VoiceCrypto.putInt(plain, 0, seq);
		plain[4] = (byte) (end ? 1 : 0);
		System.arraycopy(opus, 0, plain, 5, length);
		send(VoiceCrypto.AUDIO, plain);
	}

	void ping(int flags) {
		send(VoiceCrypto.PING, new byte[] {(byte) flags});
	}

	private void send(byte type, byte[] plain) {
		if (!open) {
			return;
		}
		byte[] packet = sealer.seal(type, plain, 0, plain.length);
		try {
			socket.send(new DatagramPacket(packet, packet.length, relay));
		} catch (IOException e) {
			// lossy by design; the keepalive notices a dead path
		}
	}

	private void receive() {
		byte[] buffer = new byte[2048];
		DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
		while (open) {
			try {
				packet.setLength(buffer.length);
				socket.receive(packet);
			} catch (SocketTimeoutException e) {
				continue;
			} catch (IOException e) {
				if (open) {
					sleepQuietly();
				}
				continue;
			}
			int length = packet.getLength();
			byte[] plain = opener.open(buffer, length);
			if (plain == null) {
				continue;
			}
			switch (buffer[2]) {
				case VoiceCrypto.S_AUDIO -> {
					if (plain.length >= 21) {
						String speaker = uuidOf(plain);
						int seq = VoiceCrypto.getInt(plain, 16);
						int flags = plain[20];
						byte[] opus = java.util.Arrays.copyOfRange(plain, 21, plain.length);
						listener.audio(speaker, seq, (flags & 1) != 0, (flags & 2) != 0, opus);
					}
				}
				case VoiceCrypto.S_PONG -> {
					long now = System.currentTimeMillis();
					if (plain.length >= 17) {
						mates = plain[16] & 0xFF;
					}
					rttMillis = lastPingAt > 0 ? now - lastPingAt : -1;
					lastPong = now;
				}
				case VoiceCrypto.S_KICK -> {
					open = false;
					listener.kicked(new String(plain, StandardCharsets.UTF_8));
				}
				default -> {
				}
			}
		}
	}

	private volatile long lastPingAt;

	void keepalive(int flags) {
		lastPingAt = System.currentTimeMillis();
		ping(flags);
	}

	/** The relay answered a keepalive within the last few seconds. */
	boolean healthy() {
		return open && System.currentTimeMillis() - lastPong < Math.max(6000, keepaliveMillis * 3);
	}

	boolean everAnswered() {
		return lastPong > 0;
	}

	boolean isOpen() {
		return open;
	}

	long rtt() {
		return rttMillis;
	}

	int mates() {
		return mates;
	}

	/** Says goodbye (best effort) and stops the socket. */
	void shutdown() {
		if (open) {
			send(VoiceCrypto.BYE, new byte[0]);
		}
		open = false;
		socket.close();
		try {
			receiver.join(1500);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static String uuidOf(byte[] b) {
		StringBuilder sb = new StringBuilder(32);
		for (int i = 0; i < 16; i++) {
			sb.append(Character.forDigit((b[i] >> 4) & 0xF, 16)).append(Character.forDigit(b[i] & 0xF, 16));
		}
		return sb.toString();
	}

	private static void sleepQuietly() {
		try {
			Thread.sleep(50);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
