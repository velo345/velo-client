package net.veloclient.server;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Fixed party-voice crypto vectors. The Rust launcher (velo-net/src/voice/crypto.rs) checks the same ones, so the
 * game, the server and the launcher stay byte-compatible: X25519 (RFC 7748 6.1), HKDF keys, AES-GCM packets, replay.
 */
class VoiceCryptoVectorsTest {

	private static final HexFormat HEX = HexFormat.of();
	static final String SHARED = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742";
	static final long SESSION = 0x0123456789abcdefL;
	static final String C2S = "f347eae3217281559f4c63835191d71b895b7ada65bf0a85af02097d8badea81";
	static final String S2C = "878c2d296980bc1de130369b50fd9ff168f3970191d034a384b66ba30f5af5c6";
	static final String C2S_1 = "560101000123456789abcdef000000000000000110283c9588694dcfc135721e5e4c6f3852f7ec1e676ce5577743";
	static final String C2S_2 = "560101000123456789abcdef00000000000000027cc8c1d75e743835a49ed86536b1963c07c9dfea281a694da645";
	static final String S2C_1 = "560181000123456789abcdef0000000000000001f157304c85d42a070ffaed194d06f6d392e2a439b874f341267e2c3672a76f22269121f4cbe1e42f55";
	static final String PONG = "560182000123456789abcdef0000000000000002971a6d968a638453f1670b65619d4951";

	@Test
	void x25519MatchesRfc7748() throws Exception {
		PrivateKey alice = KeyFactory.getInstance("XDH").generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519,
				HEX.parseHex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")));
		byte[] shared = VoiceCrypto.sharedSecret(alice, VoiceCrypto.publicFromRaw(
				HEX.parseHex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")));
		assertEquals(SHARED, HEX.formatHex(shared));
	}

	@Test
	void sessionKeysAndPacketsMatchTheVectors() throws Exception {
		byte[][] keys = VoiceCrypto.sessionKeys(HEX.parseHex(SHARED), SESSION);
		assertEquals(C2S, HEX.formatHex(keys[0]));
		assertEquals(S2C, HEX.formatHex(keys[1]));
		VoiceCrypto.Sealer c2s = new VoiceCrypto.Sealer(keys[0], VoiceCrypto.SALT_C2S, SESSION);
		byte[] plain = "velo voice".getBytes(StandardCharsets.UTF_8);
		assertEquals(C2S_1, HEX.formatHex(c2s.seal(VoiceCrypto.AUDIO, plain, 0, plain.length)));
		assertEquals(C2S_2, HEX.formatHex(c2s.seal(VoiceCrypto.AUDIO, plain, 0, plain.length)));
		VoiceCrypto.Sealer s2c = new VoiceCrypto.Sealer(keys[1], VoiceCrypto.SALT_S2C, SESSION);
		byte[] audio = new byte[25];
		for (int i = 0; i < audio.length; i++) {
			audio[i] = (byte) i;
		}
		assertEquals(S2C_1, HEX.formatHex(s2c.seal(VoiceCrypto.S_AUDIO, audio, 0, audio.length)));
		assertEquals(PONG, HEX.formatHex(s2c.seal(VoiceCrypto.S_PONG, new byte[0], 0, 0)));
	}

	@Test
	void opensTheVectorsOnceInAnyOrder() throws Exception {
		byte[][] keys = VoiceCrypto.sessionKeys(HEX.parseHex(SHARED), SESSION);
		VoiceCrypto.Opener server = new VoiceCrypto.Opener(keys[0], VoiceCrypto.SALT_C2S);
		byte[] second = HEX.parseHex(C2S_2);
		byte[] first = HEX.parseHex(C2S_1);
		assertArrayEquals("velo voice".getBytes(StandardCharsets.UTF_8), server.open(second, second.length));
		assertNotNull(server.open(first, first.length));
		assertNull(server.open(first, first.length), "replay");
		byte[] tampered = HEX.parseHex(PONG);
		tampered[5] ^= 1;
		assertNull(new VoiceCrypto.Opener(keys[1], VoiceCrypto.SALT_S2C).open(tampered, tampered.length), "header is authenticated");
		assertNull(new VoiceCrypto.Opener(keys[1], VoiceCrypto.SALT_S2C).open(first, first.length), "other direction");
	}
}
