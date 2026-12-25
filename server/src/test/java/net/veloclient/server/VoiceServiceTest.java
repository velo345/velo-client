package net.veloclient.server;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VoiceServiceTest {

	private static final String ALICE = "a".repeat(32);
	private static final String BOB = "b".repeat(32);
	private static final String CAROL = "c".repeat(32);

	@TempDir
	Path dir;

	private SocialService social;
	private PartyService parties;
	private StaffService staff;
	private VoiceService voice;
	private VoiceRelay relay;
	private int port;

	/** A member's side of the protocol, as the game does it. */
	private final class Client implements AutoCloseable {
		final DatagramSocket socket = new DatagramSocket();
		final VoiceCrypto.Sealer sealer;
		final VoiceCrypto.Opener opener;
		int seq;

		Client(String uuid, String kind, int flags) throws Exception {
			KeyPair mine = VoiceCrypto.newKeyPair();
			VoiceService.JoinResult r = voice.join(uuid, kind, Base64.getEncoder().encodeToString(VoiceCrypto.rawPublic(mine.getPublic())), flags);
			long id = Long.parseUnsignedLong(r.session(), 16);
			byte[] shared = VoiceCrypto.sharedSecret(mine.getPrivate(), VoiceCrypto.publicFromRaw(Base64.getDecoder().decode(r.key())));
			byte[][] keys = VoiceCrypto.sessionKeys(shared, id);
			sealer = new VoiceCrypto.Sealer(keys[0], VoiceCrypto.SALT_C2S, id);
			opener = new VoiceCrypto.Opener(keys[1], VoiceCrypto.SALT_S2C);
			socket.setSoTimeout(400);
		}

		void send(byte type, byte[] plain) throws Exception {
			byte[] p = sealer.seal(type, plain, 0, plain.length);
			socket.send(new DatagramPacket(p, p.length, new InetSocketAddress("127.0.0.1", port)));
		}

		void ping(int flags) throws Exception {
			send(VoiceCrypto.PING, new byte[] {(byte) flags});
		}

		void talk(byte[] opus) throws Exception {
			byte[] plain = new byte[5 + opus.length];
			VoiceCrypto.putInt(plain, 0, ++seq);
			System.arraycopy(opus, 0, plain, 5, opus.length);
			send(VoiceCrypto.AUDIO, plain);
		}

		/** Next decrypted packet {type, plain...}, or null after the timeout. */
		byte[] receive() throws Exception {
			byte[] buf = new byte[2048];
			DatagramPacket packet = new DatagramPacket(buf, buf.length);
			try {
				socket.receive(packet);
			} catch (SocketTimeoutException e) {
				return null;
			}
			byte[] plain = opener.open(buf, packet.getLength());
			assertNotNull(plain, "server packets authenticate");
			byte[] out = new byte[plain.length + 1];
			out[0] = buf[2];
			System.arraycopy(plain, 0, out, 1, plain.length);
			return out;
		}

		/** Skips pongs until an audio packet (or nothing). */
		byte[] receiveAudio() throws Exception {
			for (int i = 0; i < 10; i++) {
				byte[] p = receive();
				if (p == null || p[0] == VoiceCrypto.S_AUDIO) {
					return p;
				}
			}
			return null;
		}

		@Override
		public void close() {
			socket.close();
		}
	}

	@BeforeEach
	void setUp() throws Exception {
		social = new SocialService(dir, new SessionRegistry());
		social.onAuthenticated(ALICE, "Alice");
		social.onAuthenticated(BOB, "Bob");
		social.onAuthenticated(CAROL, "Carol");
		social.sendRequest(ALICE, BOB);
		social.respond(BOB, ALICE, true);
		parties = new PartyService(social);
		staff = new StaffService(dir);
		voice = new VoiceService(social, parties, staff, dir, "127.0.0.1", 0);
		relay = new VoiceRelay(voice, 0);
		port = relay.start();
		PartyService.PartyView party = parties.invite(ALICE, BOB);
		parties.respond(BOB, party.id(), true);
	}

	@AfterEach
	void tearDown() {
		relay.stop();
	}

	@Test
	void cryptoRejectsTamperingAndReplays() throws Exception {
		byte[] key = new byte[32];
		Arrays.fill(key, (byte) 7);
		VoiceCrypto.Sealer sealer = new VoiceCrypto.Sealer(key, VoiceCrypto.SALT_C2S, 42);
		VoiceCrypto.Opener opener = new VoiceCrypto.Opener(key, VoiceCrypto.SALT_C2S);
		byte[] hello = "hello".getBytes();
		byte[] p1 = sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		byte[] p2 = sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		assertEquals(42, VoiceCrypto.sessionOf(p1, p1.length));
		assertArrayEquals(hello, opener.open(p2, p2.length));
		assertArrayEquals(hello, opener.open(p1, p1.length), "late but inside the window");
		assertNull(opener.open(p1, p1.length), "replay");
		byte[] p3 = sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		byte[] bad = p3.clone();
		bad[VoiceCrypto.HEADER + 1] ^= 1;
		assertNull(opener.open(bad, bad.length), "tampered body");
		byte[] badHeader = p3.clone();
		badHeader[2] = VoiceCrypto.PING;
		assertNull(opener.open(badHeader, badHeader.length), "tampered header (AAD)");
		assertArrayEquals(hello, opener.open(p3, p3.length));
		// the other direction's salt can't open it
		VoiceCrypto.Opener wrong = new VoiceCrypto.Opener(key, VoiceCrypto.SALT_S2C);
		byte[] p4 = sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		assertNull(wrong.open(p4, p4.length));
		// far behind the window
		VoiceCrypto.Opener fresh = new VoiceCrypto.Opener(key, VoiceCrypto.SALT_C2S);
		byte[] old = sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		for (int i = 0; i < 200; i++) {
			sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		}
		byte[] newest = sealer.seal(VoiceCrypto.AUDIO, hello, 0, hello.length);
		assertNotNull(fresh.open(newest, newest.length));
		assertNull(fresh.open(old, old.length), "outside the replay window");
	}

	@Test
	void partyMembersHearEachOther() throws Exception {
		try (Client alice = new Client(ALICE, VoiceService.GAME, VoiceService.F_MODE_3D); Client bob = new Client(BOB, VoiceService.GAME, 0)) {
			alice.ping(VoiceService.F_MODE_3D);
			byte[] pong = alice.receive();
			assertNotNull(pong);
			assertEquals(VoiceCrypto.S_PONG, pong[0]);
			bob.ping(0);
			assertEquals(VoiceCrypto.S_PONG, bob.receive()[0]);

			alice.talk(new byte[] {1, 2, 3});
			byte[] heard = bob.receiveAudio();
			assertNotNull(heard, "Bob hears Alice");
			assertEquals(ALICE, VoiceService.getUuid(heard, 1));
			assertEquals(1, VoiceCrypto.getInt(heard, 17));
			assertArrayEquals(new byte[] {1, 2, 3}, Arrays.copyOfRange(heard, 22, heard.length));
			VoiceService.StateView state = voice.stateOf(ALICE);
			assertTrue(state.connected());
			assertTrue(state.speaking());
			assertEquals("3d", state.mode());
			assertEquals(List.of(ALICE), voice.partyView(BOB).speaking());
			assertNull(alice.receiveAudio(), "nobody hears themselves from the relay");
			assertEquals(1, voice.lastMinute(BOB).size(), "the report ring has the frame");

			// Bob mutes Alice: nothing reaches him; Alice still hears Bob
			voice.setMuted(BOB, ALICE, true);
			alice.talk(new byte[] {4});
			assertNull(bob.receiveAudio());
			bob.talk(new byte[] {5});
			assertNotNull(alice.receiveAudio());
			voice.setMuted(BOB, ALICE, false);

			// deafened listeners get nothing
			bob.ping(VoiceService.F_DEAFENED);
			bob.receive();
			alice.talk(new byte[] {6});
			assertNull(bob.receiveAudio());
			bob.ping(0);
			bob.receive();

			// a blocked player is never routed, either way
			social.block(BOB, "Alice");
			voice.invalidate();
			alice.talk(new byte[] {7});
			assertNull(bob.receiveAudio());
		}
	}

	@Test
	void outsidersAndForgeriesGetNothing() throws Exception {
		try (Client alice = new Client(ALICE, VoiceService.GAME, 0); Client carol = new Client(CAROL, VoiceService.GAME, 0)) {
			alice.ping(0);
			alice.receive();
			carol.ping(0);
			carol.receive();
			alice.talk(new byte[] {1});
			assertNull(carol.receiveAudio(), "not in the party");

			// garbage and packets for unknown sessions are never answered
			byte[] junk = new byte[60];
			junk[0] = VoiceCrypto.MAGIC;
			junk[1] = VoiceCrypto.VERSION;
			junk[2] = VoiceCrypto.PING;
			VoiceCrypto.putLong(junk, 4, 12345);
			carol.socket.send(new DatagramPacket(junk, junk.length, new InetSocketAddress("127.0.0.1", port)));
			assertNull(carol.receive());
		}
	}

	@Test
	void launcherOnlyReceivesWithoutGame() throws Exception {
		try (Client alice = new Client(ALICE, VoiceService.GAME, 0); Client bobLauncher = new Client(BOB, VoiceService.LAUNCHER, 0)) {
			alice.ping(0);
			alice.receive();
			bobLauncher.ping(0);
			bobLauncher.receive();
			bobLauncher.talk(new byte[] {9});
			byte[] heard = alice.receiveAudio();
			assertNotNull(heard);
			assertEquals(2, heard[21] & 2, "launcher speakers are flagged (always 2D)");
			alice.talk(new byte[] {1});
			assertNotNull(bobLauncher.receiveAudio());
			try (Client bobGame = new Client(BOB, VoiceService.GAME, 0)) {
				bobGame.ping(0);
				bobGame.receive();
				alice.talk(new byte[] {2});
				assertNotNull(bobGame.receiveAudio());
				assertNull(bobLauncher.receiveAudio(), "the game plays it, not the launcher too");
			}
		}
	}

	@Test
	void voiceBanRefusesAndKicks() throws Exception {
		try (Client alice = new Client(ALICE, VoiceService.GAME, 0)) {
			alice.ping(0);
			alice.receive();
			staff.setBan(ALICE, List.of("voice"), 1, "Shouting", "staff");
			voice.checkBans();
			byte[] kick = alice.receive();
			assertNotNull(kick);
			assertEquals(VoiceCrypto.S_KICK, kick[0]);
			assertNull(voice.stateOf(ALICE));
			assertThrows(SocialService.SocialException.class, () -> new Client(ALICE, VoiceService.GAME, 0));
		}
	}

	@Test
	void partyViewCarriesVoiceState() throws Exception {
		try (Client alice = new Client(ALICE, VoiceService.GAME, VoiceService.F_MUTED)) {
			alice.ping(VoiceService.F_MUTED);
			alice.receive();
			PartyService.MemberView me = parties.state(BOB).party().members().stream().filter(m -> m.uuid().equals(ALICE)).findFirst().orElseThrow();
			VoiceService.StateView state = (VoiceService.StateView) me.voiceState();
			assertTrue(state.muted());
			alice.talk(new byte[] {1});
			assertFalse(voice.stateOf(ALICE).speaking(), "muted members aren't relayed");
		}
	}

	@Test
	void reportClipKeepsTheMinuteAndPlaysAsWav() throws Exception {
		io.github.jaredmdobson.concentus.OpusEncoder encoder = new io.github.jaredmdobson.concentus.OpusEncoder(48000, 1,
				io.github.jaredmdobson.concentus.OpusApplication.OPUS_APPLICATION_VOIP);
		short[] pcm = new short[960];
		byte[] packet = new byte[1275];
		try (Client alice = new Client(ALICE, VoiceService.GAME, 0); Client bob = new Client(BOB, VoiceService.GAME, 0)) {
			alice.ping(0);
			alice.receive();
			bob.ping(0);
			bob.receive();
			for (int f = 0; f < 50; f++) {
				for (int i = 0; i < pcm.length; i++) {
					pcm[i] = (short) (8000 * Math.sin(2 * Math.PI * 440 * (f * 960 + i) / 48000.0));
				}
				int n = encoder.encode(pcm, 0, 960, packet, 0, packet.length);
				alice.talk(Arrays.copyOf(packet, n));
			}
			for (int i = 0; i < 50 && voice.lastMinute(BOB).size() < 50; i++) {
				Thread.sleep(20);
			}
			List<VoiceService.Frame> minute = voice.lastMinute(BOB);
			assertEquals(50, minute.size());
			VoiceClips clips = voice.clips();
			assertTrue(clips.save("r1", minute) >= 1);
			List<VoiceService.Frame> loaded = clips.load("r1");
			assertEquals(50, loaded.size());
			assertEquals(ALICE, loaded.get(0).speaker());
			byte[] wav = VoiceClips.wav(loaded, null);
			assertTrue(wav.length > 44 + 50 * 960 * 2 - 4000, "about a second of audio");
			long energy = 0;
			for (int i = 44 + 9600; i + 1 < wav.length; i += 2) {
				short s = (short) ((wav[i] & 0xFF) | (wav[i + 1] << 8));
				energy += Math.abs(s);
			}
			assertTrue(energy > 1_000_000, "the tone decodes");
			byte[] bobOnly = VoiceClips.wav(loaded, BOB);
			for (int i = 44; i < bobOnly.length; i++) {
				assertEquals(0, bobOnly[i], "Bob never spoke: his track is silent");
			}
			clips.delete("r1");
			assertTrue(clips.load("r1").isEmpty());
			assertNull(clips.load("../etc/passwd").isEmpty() ? null : "x", "ids can't escape the folder");
		}
	}
}
