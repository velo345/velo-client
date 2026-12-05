//! Mirrors `voice/VoiceCrypto` (game client and server): the party voice packet crypto, byte for byte.
//!
//! Key exchange: an ephemeral X25519 key posted to `/v1/voice/join` over HTTPS (TLS authenticates the server, the
//! bearer session the player); HKDF-SHA256 over the shared secret (salt = the 8-byte session id) gives one AES-256
//! key per direction. Datagram: `[0x56][1][type][0][session 8][counter 8]` (20 bytes, the GCM associated data), then
//! AES-256-GCM ciphertext + 16-byte tag. Nonce = 4-byte direction salt + counter; 128-packet replay window.

use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM};
use ring::agreement::{self, EphemeralPrivateKey, UnparsedPublicKey, X25519};
use ring::hkdf;
use ring::rand::SystemRandom;

pub const MAGIC: u8 = 0x56;
pub const VERSION: u8 = 1;
pub const HEADER: usize = 20;
pub const TAG: usize = 16;
pub const OVERHEAD: usize = HEADER + TAG;

// client -> server
pub const AUDIO: u8 = 1;
pub const PING: u8 = 2;
pub const BYE: u8 = 3;
// server -> client
pub const S_AUDIO: u8 = 0x81;
pub const S_PONG: u8 = 0x82;
pub const S_KICK: u8 = 0x83;

pub const SALT_C2S: u32 = 0x5643_0001;
pub const SALT_S2C: u32 = 0x5643_0002;

/// One ephemeral X25519 key (used once, for one join).
pub struct KeyPair {
    private: EphemeralPrivateKey,
    pub public: [u8; 32],
}

pub fn new_key_pair() -> Option<KeyPair> {
    let rng = SystemRandom::new();
    let private = EphemeralPrivateKey::generate(&X25519, &rng).ok()?;
    let public: [u8; 32] = private.compute_public_key().ok()?.as_ref().try_into().ok()?;
    Some(KeyPair { private, public })
}

struct Len(usize);

impl hkdf::KeyType for Len {
    fn len(&self) -> usize {
        self.0
    }
}

/// HKDF-SHA256 (RFC 5869) to 32 bytes.
fn hkdf32(salt: &[u8], ikm: &[u8], info: &str) -> Option<[u8; 32]> {
    let prk = hkdf::Salt::new(hkdf::HKDF_SHA256, salt).extract(ikm);
    let info = [info.as_bytes()];
    let okm = prk.expand(&info, Len(32)).ok()?;
    let mut out = [0u8; 32];
    okm.fill(&mut out).ok()?;
    Some(out)
}

/// `(c2s key, s2c key)` for one session; None for a bad or low-order server key.
pub fn session_keys(mine: KeyPair, server_public: &[u8], session: u64) -> Option<([u8; 32], [u8; 32])> {
    if server_public.len() != 32 {
        return None;
    }
    let peer = UnparsedPublicKey::new(&X25519, server_public);
    let salt = session.to_be_bytes();
    agreement::agree_ephemeral(mine.private, &peer, |shared| {
        if shared.iter().all(|b| *b == 0) {
            return None;
        }
        Some((hkdf32(&salt, shared, "velo-voice v1 c2s")?, hkdf32(&salt, shared, "velo-voice v1 s2c")?))
    })
    .ok()
    .flatten()
}

fn nonce(salt: u32, counter: u64) -> Nonce {
    let mut n = [0u8; 12];
    n[..4].copy_from_slice(&salt.to_be_bytes());
    n[4..].copy_from_slice(&counter.to_be_bytes());
    Nonce::assume_unique_for_key(n)
}

/// Encrypts one direction (one per session and direction).
pub struct Sealer {
    key: LessSafeKey,
    salt: u32,
    session: u64,
    counter: u64,
}

impl Sealer {
    pub fn new(key: &[u8; 32], salt: u32, session: u64) -> Option<Sealer> {
        Some(Sealer { key: LessSafeKey::new(UnboundKey::new(&AES_256_GCM, key).ok()?), salt, session, counter: 0 })
    }

    pub fn seal(&mut self, kind: u8, plain: &[u8]) -> Vec<u8> {
        self.counter += 1;
        let n = self.counter;
        let mut out = Vec::with_capacity(OVERHEAD + plain.len());
        out.extend_from_slice(&[MAGIC, VERSION, kind, 0]);
        out.extend_from_slice(&self.session.to_be_bytes());
        out.extend_from_slice(&n.to_be_bytes());
        let mut body = plain.to_vec();
        let header: [u8; HEADER] = out[..HEADER].try_into().unwrap_or([0; HEADER]);
        let tag = self
            .key
            .seal_in_place_separate_tag(nonce(self.salt, n), Aad::from(header), &mut body)
            .expect("AES-GCM seal");
        out.extend_from_slice(&body);
        out.extend_from_slice(tag.as_ref());
        out
    }
}

/// Decrypts one direction with replay protection.
pub struct Opener {
    key: LessSafeKey,
    salt: u32,
    highest: u64,
    /// bit i set = counter (highest - i) was accepted
    bits: u128,
}

impl Opener {
    pub fn new(key: &[u8; 32], salt: u32) -> Option<Opener> {
        Some(Opener { key: LessSafeKey::new(UnboundKey::new(&AES_256_GCM, key).ok()?), salt, highest: 0, bits: 0 })
    }

    /// The plaintext, or None when the packet is forged, damaged, too old or a replay. Its type is `packet[2]`.
    pub fn open(&mut self, packet: &[u8]) -> Option<Vec<u8>> {
        if packet.len() < OVERHEAD || packet[0] != MAGIC || packet[1] != VERSION {
            return None;
        }
        let n = u64::from_be_bytes(packet[12..20].try_into().ok()?);
        if n == 0 || self.seen(n) {
            return None;
        }
        let header: [u8; HEADER] = packet[..HEADER].try_into().ok()?;
        let mut body = packet[HEADER..].to_vec();
        let plain_len = self.key.open_in_place(nonce(self.salt, n), Aad::from(header), &mut body).ok()?.len();
        body.truncate(plain_len);
        self.accept(n);
        Some(body)
    }

    fn seen(&self, n: u64) -> bool {
        if n > self.highest {
            return false;
        }
        let back = self.highest - n;
        back >= 128 || (self.bits >> back) & 1 != 0
    }

    fn accept(&mut self, n: u64) {
        if n > self.highest {
            let shift = n - self.highest;
            self.bits = if shift >= 128 { 0 } else { self.bits << shift };
            self.bits |= 1;
            self.highest = n;
        } else {
            self.bits |= 1u128 << (self.highest - n);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn seals_opens_and_refuses_replays_and_tampering() {
        let key = [7u8; 32];
        let mut sealer = Sealer::new(&key, SALT_C2S, 42).unwrap();
        let mut opener = Opener::new(&key, SALT_C2S).unwrap();
        let packet = sealer.seal(AUDIO, b"hello");
        assert_eq!(opener.open(&packet).as_deref(), Some(&b"hello"[..]));
        assert!(opener.open(&packet).is_none(), "replay");
        let mut bad = sealer.seal(AUDIO, b"x");
        bad[HEADER] ^= 1;
        assert!(opener.open(&bad).is_none(), "tampered");
        let mut wrong_dir = Opener::new(&key, SALT_S2C).unwrap();
        assert!(wrong_dir.open(&sealer.seal(AUDIO, b"y")).is_none(), "other direction's nonce space");
    }
}
