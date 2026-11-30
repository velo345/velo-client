//! Text helpers of the determinism gate (mirrored by gate/world/GameGate.java).

/// A double as its raw bits.
pub fn d(v: f64) -> String {
    format!("{:016x}", if v.is_nan() { 0x7ff8_0000_0000_0000 } else { v.to_bits() })
}

pub fn b(v: bool) -> u8 {
    v as u8
}

pub fn list(items: impl Iterator<Item = String>) -> String {
    items.collect::<Vec<_>>().join(";")
}

/// FNV-1a over the UTF-8 bytes.
pub fn fnv(s: &str) -> u64 {
    s.bytes().fold(0xcbf29ce484222325u64, |h, c| (h ^ c as u64).wrapping_mul(0x100000001b3))
}
