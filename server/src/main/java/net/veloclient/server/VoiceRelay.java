package net.veloclient.server;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The UDP side of party voice ({@code VELO_VOICE_PORT}, default 25600/udp - the World Hosting relay uses the same
 * number over TCP). One thread reads datagrams and hands them to {@link VoiceService#onPacket}; a ticker expires
 * sessions, pushes voice state changes and applies voice bans. Never answers a packet it can't authenticate.
 */
final class VoiceRelay {

	private final VoiceService voice;
	private final int wantedPort;
	private DatagramSocket socket;
	private ScheduledExecutorService ticker;

	VoiceRelay(VoiceService voice, int port) {
		this.voice = voice;
		this.wantedPort = port;
	}

	/** Binds and starts; returns the bound port (tests pass 0). */
	int start() throws IOException {
		DatagramSocket s = new DatagramSocket(null);
		s.setReuseAddress(true);
		s.setReceiveBufferSize(1 << 20);
		s.setSendBufferSize(1 << 20);
		s.bind(new InetSocketAddress(wantedPort));
		socket = s;
		voice.setOut((to, data) -> {
			try {
				s.send(new DatagramPacket(data, data.length, to));
			} catch (IOException e) {
				// a full buffer or an unreachable peer: voice is lossy, drop it
			}
		});
		Thread.ofPlatform().daemon().name("velo-voice-relay").start(() -> {
			byte[] buffer = new byte[2048];
			DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
			while (!s.isClosed()) {
				try {
					packet.setLength(buffer.length);
					s.receive(packet);
					voice.onPacket(buffer, packet.getLength(), (InetSocketAddress) packet.getSocketAddress());
				} catch (IOException e) {
					if (!s.isClosed()) {
						System.out.println("[voice] receive failed: " + e.getMessage());
					}
				} catch (RuntimeException e) {
					System.out.println("[voice] packet failed: " + e);
				}
			}
		});
		ticker = Executors.newSingleThreadScheduledExecutor(r -> Thread.ofPlatform().daemon().name("velo-voice-tick").unstarted(r));
		ticker.scheduleWithFixedDelay(() -> {
			try {
				voice.tick();
			} catch (RuntimeException e) {
				System.out.println("[voice] tick failed: " + e);
			}
		}, 100, 100, TimeUnit.MILLISECONDS);
		ticker.scheduleWithFixedDelay(() -> {
			try {
				voice.checkBans();
			} catch (RuntimeException e) {
				System.out.println("[voice] ban check failed: " + e);
			}
		}, 1, 1, TimeUnit.SECONDS);
		System.out.println("[voice] Party voice relay on udp port " + s.getLocalPort());
		return s.getLocalPort();
	}

	void stop() {
		if (ticker != null) {
			ticker.shutdownNow();
		}
		if (socket != null) {
			socket.close();
		}
	}
}
