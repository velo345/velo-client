package net.veloclient.velo.client.voice;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

/**
 * Party voice packet crypto (the server has the same class in {@code server/VoiceCrypto}; the Rust launcher in
 * {@code velo-net/src/voice}).
 *
 * <p>Key exchange: the client posts an ephemeral X25519 public key to {@code /v1/voice/join} over HTTPS (TLS
 * authenticates the server, the bearer session authenticates the player); the server answers with its own ephemeral
 * key. Both sides run HKDF-SHA256 over the shared secret (salt = the 8-byte session id) into two AES-256 keys, one per
 * direction, so the two directions never share a nonce space.
 *
 * <p>Every UDP datagram: {@code [0x56 'V'][version 1][type][reserved][sessionId 8][counter 8]} (20 bytes, the GCM
 * associated data) then AES-256-GCM ciphertext and its 16-byte tag. Nonce = 4-byte direction salt + the 8-byte
 * counter, which the sender increments for every packet and the receiver checks against a 128-packet sliding replay
 * window, so a captured packet can't be played again and nothing is ever encrypted twice under one nonce.
 */
public final class VoiceCrypto {

	public static final byte MAGIC = 0x56;
	public static final byte VERSION = 1;
	public static final int HEADER = 20;
	public static final int TAG = 16;
	public static final int OVERHEAD = HEADER + TAG;

	// client -> server
	public static final byte AUDIO = 1;
	public static final byte PING = 2;
	public static final byte BYE = 3;
	// server -> client
	public static final byte S_AUDIO = (byte) 0x81;
	public static final byte S_PONG = (byte) 0x82;
	public static final byte S_KICK = (byte) 0x83;

	public static final int SALT_C2S = 0x56430001;
	public static final int SALT_S2C = 0x56430002;

	private static final byte[] X25519_PREFIX = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x6e, 0x03, 0x21, 0x00};

	private VoiceCrypto() {
	}

	public static KeyPair newKeyPair() throws GeneralSecurityException {
		return KeyPairGenerator.getInstance("X25519").generateKeyPair();
	}

	/** The 32 raw bytes of an X25519 public key (RFC 7748 encoding). */
	public static byte[] rawPublic(PublicKey key) {
		byte[] encoded = key.getEncoded();
		return Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
	}

	public static PublicKey publicFromRaw(byte[] raw) throws GeneralSecurityException {
		if (raw == null || raw.length != 32) {
			throw new GeneralSecurityException("bad key length");
		}
		byte[] encoded = Arrays.copyOf(X25519_PREFIX, X25519_PREFIX.length + 32);
		System.arraycopy(raw, 0, encoded, X25519_PREFIX.length, 32);
		return KeyFactory.getInstance("X25519").generatePublic(new X509EncodedKeySpec(encoded));
	}

	/** X25519, refusing the all-zero result a low-order public key produces. */
	public static byte[] sharedSecret(PrivateKey mine, PublicKey theirs) throws GeneralSecurityException {
		KeyAgreement agreement = KeyAgreement.getInstance("X25519");
		agreement.init(mine);
		agreement.doPhase(theirs, true);
		byte[] secret = agreement.generateSecret();
		int any = 0;
		for (byte b : secret) {
			any |= b;
		}
		if (any == 0) {
			throw new GeneralSecurityException("low-order key");
		}
		return secret;
	}

	/** HKDF-SHA256 (RFC 5869), {@code length} <= 32. */
	public static byte[] hkdf(byte[] salt, byte[] ikm, String info, int length) throws GeneralSecurityException {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(salt, "HmacSHA256"));
		byte[] prk = mac.doFinal(ikm);
		mac.init(new SecretKeySpec(prk, "HmacSHA256"));
		mac.update(info.getBytes(StandardCharsets.UTF_8));
		mac.update((byte) 1);
		return Arrays.copyOf(mac.doFinal(), length);
	}

	/** {c2s key, s2c key} for one session. */
	public static byte[][] sessionKeys(byte[] shared, long sessionId) throws GeneralSecurityException {
		byte[] salt = new byte[8];
		putLong(salt, 0, sessionId);
		return new byte[][] {hkdf(salt, shared, "velo-voice v1 c2s", 32), hkdf(salt, shared, "velo-voice v1 s2c", 32)};
	}

	public static void putLong(byte[] b, int at, long v) {
		for (int i = 7; i >= 0; i--) {
			b[at + i] = (byte) v;
			v >>>= 8;
		}
	}

	public static long getLong(byte[] b, int at) {
		long v = 0;
		for (int i = 0; i < 8; i++) {
			v = (v << 8) | (b[at + i] & 0xFF);
		}
		return v;
	}

	public static void putInt(byte[] b, int at, int v) {
		b[at] = (byte) (v >>> 24);
		b[at + 1] = (byte) (v >>> 16);
		b[at + 2] = (byte) (v >>> 8);
		b[at + 3] = (byte) v;
	}

	public static int getInt(byte[] b, int at) {
		return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
	}

	/** The session id of a datagram, or 0 when it isn't one of ours (wrong magic/version/size). */
	public static long sessionOf(byte[] packet, int length) {
		if (length < OVERHEAD || packet[0] != MAGIC || packet[1] != VERSION) {
			return 0;
		}
		return getLong(packet, 4);
	}

	/** Encrypts one direction; one instance per session and direction, not thread-safe (callers synchronize). */
	public static final class Sealer {
		private final SecretKeySpec key;
		private final int salt;
		private final long session;
		private final Cipher cipher;
		private long counter;

		public Sealer(byte[] key, int salt, long session) throws GeneralSecurityException {
			this.key = new SecretKeySpec(key, "AES");
			this.salt = salt;
			this.session = session;
			this.cipher = Cipher.getInstance("AES/GCM/NoPadding");
		}

		public synchronized byte[] seal(byte type, byte[] plain, int offset, int length) {
			long n = ++counter;
			byte[] out = new byte[HEADER + length + TAG];
			out[0] = MAGIC;
			out[1] = VERSION;
			out[2] = type;
			putLong(out, 4, session);
			putLong(out, 12, n);
			byte[] nonce = new byte[12];
			putInt(nonce, 0, salt);
			putLong(nonce, 4, n);
			try {
				cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
				cipher.updateAAD(out, 0, HEADER);
				cipher.doFinal(plain, offset, length, out, HEADER);
			} catch (GeneralSecurityException e) {
				throw new IllegalStateException(e);
			}
			return out;
		}
	}

	/** Decrypts one direction with replay protection; not thread-safe (callers synchronize). */
	public static final class Opener {
		private static final int WINDOW = 128;
		private final SecretKeySpec key;
		private final int salt;
		private final Cipher cipher;
		private long highest;
		/** bit i set = counter (highest - i) was accepted. */
		private long bitsLow;
		private long bitsHigh;

		public Opener(byte[] key, int salt) throws GeneralSecurityException {
			this.key = new SecretKeySpec(key, "AES");
			this.salt = salt;
			this.cipher = Cipher.getInstance("AES/GCM/NoPadding");
		}

		/** The plaintext, or null when the packet is forged, damaged, too old or a replay. Type is {@code packet[2]}. */
		public synchronized byte[] open(byte[] packet, int length) {
			if (length < OVERHEAD || packet[0] != MAGIC || packet[1] != VERSION) {
				return null;
			}
			long n = getLong(packet, 12);
			if (n <= 0 || seen(n)) {
				return null;
			}
			byte[] nonce = new byte[12];
			putInt(nonce, 0, salt);
			putLong(nonce, 4, n);
			byte[] plain;
			try {
				cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
				cipher.updateAAD(packet, 0, HEADER);
				plain = cipher.doFinal(packet, HEADER, length - HEADER);
			} catch (GeneralSecurityException e) {
				return null;
			}
			accept(n);
			return plain;
		}

		private boolean seen(long n) {
			if (n > highest) {
				return false;
			}
			long back = highest - n;
			if (back >= WINDOW) {
				return true;
			}
			return back < 64 ? (bitsLow >>> back & 1) != 0 : (bitsHigh >>> (back - 64) & 1) != 0;
		}

		private void accept(long n) {
			if (n > highest) {
				long shift = n - highest;
				if (shift >= WINDOW) {
					bitsLow = 0;
					bitsHigh = 0;
				} else if (shift >= 64) {
					bitsHigh = bitsLow << (shift - 64);
					bitsLow = 0;
				} else {
					bitsHigh = (bitsHigh << shift) | (bitsLow >>> (64 - shift));
					bitsLow <<= shift;
				}
				bitsLow |= 1;
				highest = n;
			} else {
				long back = highest - n;
				if (back < 64) {
					bitsLow |= 1L << back;
				} else {
					bitsHigh |= 1L << (back - 64);
				}
			}
		}
	}
}
