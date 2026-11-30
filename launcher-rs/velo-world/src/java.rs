//! The pieces of the JDK the game's behaviour depends on: java.util.Random, java.util.SplittableRandom, the
//! `Math` functions that differ from Rust's, and String / Long hash codes.

use std::cell::Cell;
use std::sync::atomic::{AtomicU64, Ordering};

const GOLDEN_GAMMA: u64 = 0x9e37_79b9_7f4a_7c15;

fn now_nanos() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos() as u64).unwrap_or(0)
}

fn mix64(z: u64) -> u64 {
    let z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    let z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}

fn mix32(z: u64) -> i32 {
    let z = (z ^ (z >> 33)).wrapping_mul(0x62a9_d9ed_7997_05f5);
    (((z ^ (z >> 28)).wrapping_mul(0xcb24_d0a5_c88c_35b3)) >> 32) as i32
}

fn mix_gamma(z: u64) -> u64 {
    let z = (z ^ (z >> 33)).wrapping_mul(0xff51_afd7_ed55_8ccd);
    let z = (z ^ (z >> 33)).wrapping_mul(0xc4ce_b9fe_1a85_ec53);
    let z = (z ^ (z >> 33)) | 1;
    if (z ^ (z >> 1)).count_ones() < 24 {
        z ^ 0xaaaa_aaaa_aaaa_aaaa
    } else {
        z
    }
}

fn defaulter() -> &'static AtomicU64 {
    static DEFAULTER: std::sync::OnceLock<AtomicU64> = std::sync::OnceLock::new();
    DEFAULTER.get_or_init(|| AtomicU64::new(mix64(now_nanos() / 1_000_000) ^ mix64(now_nanos())))
}

/// For the determinism gate: what `new SplittableRandom()` derives from (the same static the JDK keeps).
pub fn set_splittable_defaulter(value: u64) {
    defaulter().store(value, Ordering::SeqCst);
}

#[derive(Debug, Clone)]
pub struct SplittableRandom {
    seed: u64,
    gamma: u64,
}

impl SplittableRandom {
    /// `new SplittableRandom(seed)`
    pub fn new(seed: i64) -> Self {
        SplittableRandom { seed: seed as u64, gamma: GOLDEN_GAMMA }
    }

    /// `new SplittableRandom()`
    pub fn unseeded() -> Self {
        let s = defaulter().fetch_add(GOLDEN_GAMMA.wrapping_mul(2), Ordering::SeqCst);
        SplittableRandom { seed: mix64(s), gamma: mix_gamma(s.wrapping_add(GOLDEN_GAMMA)) }
    }

    fn next_seed(&mut self) -> u64 {
        self.seed = self.seed.wrapping_add(self.gamma);
        self.seed
    }

    /// For the determinism gate: "seed,gamma".
    pub fn state(&self) -> String {
        format!("{:x},{:x}", self.seed, self.gamma)
    }

    pub fn next_raw_int(&mut self) -> i32 {
        mix32(self.next_seed())
    }

    pub fn next_long(&mut self) -> i64 {
        mix64(self.next_seed()) as i64
    }

    pub fn next_double(&mut self) -> f64 {
        ((self.next_long() as u64) >> 11) as f64 * (1.0 / (1u64 << 53) as f64)
    }

    pub fn next_boolean(&mut self) -> bool {
        self.next_raw_int() < 0
    }

    /// `nextInt(bound)`
    pub fn next_int(&mut self, bound: i32) -> i32 {
        self.next_int_range(0, bound)
    }

    /// `nextInt(origin, bound)`
    pub fn next_int_range(&mut self, origin: i32, bound: i32) -> i32 {
        assert!(origin < bound, "bound must be greater than origin");
        let mut r = self.next_raw_int();
        let n = bound.wrapping_sub(origin);
        let m = n.wrapping_sub(1);
        if n & m == 0 {
            r = (r & m).wrapping_add(origin);
        } else if n > 0 {
            let mut u = ((r as u32) >> 1) as i32;
            loop {
                r = u % n;
                if u.wrapping_add(m).wrapping_sub(r) >= 0 {
                    break;
                }
                u = ((self.next_raw_int() as u32) >> 1) as i32;
            }
            r = r.wrapping_add(origin);
        } else {
            while r < origin || r >= bound {
                r = self.next_raw_int();
            }
        }
        r
    }
}

/// The places that use `new java.util.Random()` (unseeded in the JDK, so a test can pin each one).
#[derive(Debug, Clone, Copy)]
pub enum Unseeded {
    Liquids,
    BlockfallChance,
    BlockfallShuffle,
}

thread_local! {
    static PINNED: [Cell<Option<i64>>; 3] = const { [Cell::new(None), Cell::new(None), Cell::new(None)] };
}

pub fn pin_unseeded(which: Unseeded, seed: Option<i64>) {
    PINNED.with(|p| p[which as usize].set(seed));
}

const MULTIPLIER: u64 = 0x5_DEEC_E66D;
const MASK: u64 = (1 << 48) - 1;

#[derive(Debug, Clone)]
pub struct JRandom {
    seed: u64,
}

impl JRandom {
    pub fn new(seed: i64) -> Self {
        JRandom { seed: (seed as u64 ^ MULTIPLIER) & MASK }
    }

    pub fn unseeded(which: Unseeded) -> Self {
        let pinned = PINNED.with(|p| p[which as usize].get());
        static UNIQUIFIER: AtomicU64 = AtomicU64::new(8_682_522_807_148_012);
        let seed = pinned.unwrap_or_else(|| {
            (UNIQUIFIER.fetch_add(0x9e37_79b9, Ordering::SeqCst).wrapping_mul(1_181_783_497_276_652_981) ^ now_nanos()) as i64
        });
        JRandom::new(seed)
    }

    fn next(&mut self, bits: u32) -> i32 {
        self.seed = self.seed.wrapping_mul(MULTIPLIER).wrapping_add(0xB) & MASK;
        (self.seed >> (48 - bits)) as u32 as i32
    }

    pub fn next_int(&mut self, bound: i32) -> i32 {
        assert!(bound > 0);
        let mut r = self.next(31);
        let m = bound - 1;
        if bound & m == 0 {
            r = ((bound as i64 * r as i64) >> 31) as i32;
        } else {
            let mut u = r;
            loop {
                r = u % bound;
                if u.wrapping_sub(r).wrapping_add(m) >= 0 {
                    break;
                }
                u = self.next(31);
            }
        }
        r
    }

    pub fn next_boolean(&mut self) -> bool {
        self.next(1) != 0
    }

    pub fn next_double(&mut self) -> f64 {
        let hi = (self.next(26) as i64) << 27;
        (hi + self.next(27) as i64) as f64 * (1.0 / (1u64 << 53) as f64)
    }

    pub fn next_long(&mut self) -> i64 {
        let hi = (self.next(32) as i64) << 32;
        hi.wrapping_add(self.next(32) as i64)
    }

    /// `Collections.shuffle(list, this)`
    pub fn shuffle<T>(&mut self, list: &mut [T]) {
        for i in (2..=list.len()).rev() {
            let j = self.next_int(i as i32) as usize;
            list.swap(i - 1, j);
        }
    }
}

/// `System.nanoTime()` for world seeds and "last heard from" stamps.
pub fn nano_time() -> i64 {
    static START: std::sync::OnceLock<(std::time::Instant, u64)> = std::sync::OnceLock::new();
    let (start, base) = START.get_or_init(|| (std::time::Instant::now(), now_nanos()));
    (base.wrapping_add(start.elapsed().as_nanos() as u64)) as i64
}

/// `Math.round(double)`: halves go up.
pub fn round(a: f64) -> i64 {
    let f = a.floor();
    if a - f >= 0.5 {
        (f + 1.0) as i64
    } else {
        f as i64
    }
}

/// `Math.round(x)` kept as a double.
pub fn roundf(a: f64) -> f64 {
    round(a) as f64
}

/// `Math.signum`: zero stays zero (Rust's gives ±1).
pub fn signum(a: f64) -> f64 {
    if a > 0.0 {
        1.0
    } else if a < 0.0 {
        -1.0
    } else {
        a
    }
}

pub fn floor_mod(a: i64, b: i64) -> i64 {
    let r = a % b;
    if r != 0 && (r < 0) != (b < 0) {
        r + b
    } else {
        r
    }
}

pub fn floor_div(a: i64, b: i64) -> i64 {
    let q = a / b;
    if a % b != 0 && (a < 0) != (b < 0) {
        q - 1
    } else {
        q
    }
}

pub fn floor_mod_i(a: i32, b: i32) -> i32 {
    floor_mod(a as i64, b as i64) as i32
}

pub fn floor_div_i(a: i32, b: i32) -> i32 {
    floor_div(a as i64, b as i64) as i32
}
