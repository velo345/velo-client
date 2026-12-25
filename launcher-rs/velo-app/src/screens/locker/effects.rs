//! `velo.client.namestyle.NameStyleEffects` (shared with the game mod): the colour of each letter of a styled name at
//! a moment in time. Letter `index` of `length` (icon included), `seconds` since any fixed point.

use velo_core::shared::name_style::{Effect, NameStyle};

/// The RGB colour (no alpha) of a letter.
pub fn color(style: &NameStyle, index: usize, length: usize, seconds: f64) -> i32 {
    let t = seconds * f64::from(style.speed) / 10.0;
    let mut pos = if length <= 1 { 0.0 } else { index as f64 / (length - 1) as f64 };
    if style.reverse {
        pos = 1.0 - pos;
    }
    let c: &[i32] = &style.colors;
    let spread = spread_of(style);
    let last = || if c.len() > 1 { c[c.len() - 1] } else { 0xFFFFFF };
    let idx = index as f64;
    match style.effect {
        Effect::Solid => c[0],
        Effect::Gradient => gradient(c, 0.5 + (pos - 0.5) / spread),
        Effect::Wave => cyclic(c, frac(pos * 0.7 / spread - t * 0.35)),
        Effect::Rainbow => hsv(frac(pos * 0.6 / spread - t * 0.25), 0.72, 1.0),
        Effect::Chroma => hsv(frac(idx * 0.085 / spread - t * 0.9), 0.9, 1.0),
        Effect::Pulse => gradient(c, 0.5 + 0.5 * (t * 2.4 - pos * 1.3 / spread).sin()),
        Effect::Shimmer => {
            let width = 0.28 * spread;
            let center = frac(t * 0.42) * (1.0 + 3.0 * width) - 1.5 * width;
            let k = (1.0 - (pos - center).abs() / width).max(0.0);
            mix(gradient(c, pos), 0xFFFFFF, k * k * 0.9)
        }
        Effect::Neon => {
            let slot = (t * 9.0).floor() as i64;
            let mut brightness = if hash(slot, 7) < 0.07 { 0.3 } else { 1.0 };
            if hash(slot.wrapping_mul(31).wrapping_add(index as i64), 3) < 0.035 {
                brightness = f64::min(brightness, 0.45);
            }
            scale(gradient(c, pos), brightness)
        }
        Effect::Sparkle => {
            let phase = t * 2.2 + hash(index as i64, 11) * 7.0;
            let slot = phase.floor() as i64;
            let k = if hash(slot.wrapping_mul(17).wrapping_add(index as i64), 5) < 0.22 { (frac(phase) * std::f64::consts::PI).sin() } else { 0.0 };
            mix(gradient(c, pos), 0xFFFFFF, k * 0.95)
        }
        Effect::Fire => {
            let heat = noise(idx * 0.9, t * 3.1) * 0.75 + 0.25 * (0.5 + 0.5 * (t * 9.0 + idx * 1.7).sin());
            scale(gradient(c, heat.clamp(0.0, 1.0)), 0.75 + 0.25 * noise(idx * 2.3 + 40.0, t * 6.0))
        }
        Effect::Aurora => {
            let x = 0.5 + 0.3 * (pos * 2.3 / spread + t * 0.55).sin() + 0.2 * (pos * 4.1 / spread - t * 0.33).sin();
            cyclic(c, frac(x))
        }
        Effect::Stripes => {
            let band = frac(idx * 0.5 / spread - t * 0.6);
            c[((band * c.len() as f64) as usize).min(c.len() - 1)]
        }
        Effect::Scanner => {
            let head = 0.5 - 0.5 * (t * 1.6).cos();
            let k = (1.0 - (pos - head).abs() * (2.2 + 4.0 / spread)).max(0.0);
            mix(c[0], last(), k)
        }
        Effect::Heartbeat => {
            let beat = frac(t * 0.8);
            let k = (-((beat - 0.1) * 18.0).powi(2)).exp() + 0.7 * (-((beat - 0.28) * 18.0).powi(2)).exp();
            mix(c[0], last(), k.min(1.0))
        }
        Effect::Strobe => c[((t * 3.0).floor() as i64).rem_euclid(c.len() as i64) as usize],
        Effect::Lava => {
            let heat = noise(idx * 0.35 + 9.0, t * 0.8) * 0.7 + 0.3 * (0.5 + 0.5 * (t * 1.3 + pos * 2.0).sin());
            gradient(c, heat.clamp(0.0, 1.0))
        }
        Effect::Electric => {
            let base = gradient(c, pos);
            let slot = (t * 7.0).floor() as i64;
            if hash(slot, 17) < 0.14 {
                let strike = hash(slot, 23);
                return mix(base, 0xFFFFFF, (1.0 - (pos - strike).abs() * 3.0).max(0.0));
            }
            scale(base, 0.8 + 0.2 * noise(idx * 3.0, t * 12.0))
        }
        Effect::Reveal => {
            let cycle = frac(t * 0.35) * (length as f64 + 6.0);
            let dim = c[0];
            let lit = last();
            let k = (cycle - idx).clamp(0.0, 1.0);
            if cycle > length as f64 + 3.0 {
                mix(lit, dim, (cycle - length as f64 - 3.0) / 3.0)
            } else {
                mix(dim, lit, k)
            }
        }
        Effect::Matrix => {
            let drop = frac(t * 0.9 + hash(index as i64, 29));
            let bright = c[0];
            let dark = if c.len() > 1 { c[c.len() - 1] } else { scale(c[0], 0.35) };
            if drop < 0.12 {
                mix(0xFFFFFF, bright, drop / 0.12)
            } else {
                mix(bright, dark, (drop - 0.12) / 0.88)
            }
        }
        Effect::Duo => {
            let a = c[0];
            let b = if c.len() > 1 { c[1] } else { 0xFFFFFF };
            let k = 0.5 + 0.5 * (t * 2.0 + idx * std::f64::consts::PI).sin();
            mix(a, b, k)
        }
        Effect::Glitch => {
            let base = gradient(c, pos);
            if !glitching(t) {
                return base;
            }
            let roll = hash(((t * 30.0).floor() as i64).wrapping_mul(13).wrapping_add(index as i64), 9);
            if roll < 0.33 {
                c[(roll * 1000.0) as usize % c.len()]
            } else if roll < 0.45 {
                0xFFFFFF
            } else {
                base
            }
        }
    }
}

/// Glitch only: whether this letter shows a random glyph right now.
pub fn scrambled(style: &NameStyle, index: usize, seconds: f64) -> bool {
    if style.effect != Effect::Glitch {
        return false;
    }
    let t = seconds * f64::from(style.speed) / 10.0;
    glitching(t) && hash(((t * 24.0).floor() as i64).wrapping_mul(7).wrapping_add(index as i64), 13) < 0.16
}

/// The colour of a glowing name's halo.
pub fn glow(rgb: i32) -> i32 {
    mix(rgb, 0xFFFFFF, 0.15)
}

/// Spread 1..9 as a factor: 5 = 1.0 (normal).
fn spread_of(style: &NameStyle) -> f64 {
    1.35f64.powf(f64::from(style.spread - 5))
}

fn glitching(t: f64) -> bool {
    hash((t * 5.0).floor() as i64, 21) < 0.2
}

pub fn gradient(colors: &[i32], x: f64) -> i32 {
    if colors.len() == 1 {
        return colors[0];
    }
    let scaled = x.clamp(0.0, 1.0) * (colors.len() - 1) as f64;
    let i = (scaled as usize).min(colors.len() - 2);
    mix(colors[i], colors[i + 1], scaled - i as f64)
}

/// Like [`gradient`] but the last colour flows back into the first.
pub fn cyclic(colors: &[i32], x: f64) -> i32 {
    if colors.len() == 1 {
        return colors[0];
    }
    let scaled = frac(x) * colors.len() as f64;
    let i = scaled as usize % colors.len();
    mix(colors[i], colors[(i + 1) % colors.len()], scaled - scaled.floor())
}

/// `Math.round`.
fn round(v: f64) -> i32 {
    (v + 0.5).floor() as i32
}

pub fn mix(a: i32, b: i32, k: f64) -> i32 {
    let k = k.clamp(0.0, 1.0);
    let part = |shift: i32| round(f64::from((a >> shift) & 0xFF) * (1.0 - k) + f64::from((b >> shift) & 0xFF) * k);
    part(16) << 16 | part(8) << 8 | part(0)
}

pub fn scale(rgb: i32, k: f64) -> i32 {
    let part = |shift: i32| (f64::from((rgb >> shift) & 0xFF) * k).min(255.0) as i32;
    part(16) << 16 | part(8) << 8 | part(0)
}

pub fn hsv(h: f64, s: f64, v: f64) -> i32 {
    let hh = frac(h) * 6.0;
    let sector = hh as i32;
    let f = hh - f64::from(sector);
    let p = v * (1.0 - s);
    let q = v * (1.0 - s * f);
    let u = v * (1.0 - s * (1.0 - f));
    let (r, g, b) = match sector {
        0 => (v, u, p),
        1 => (q, v, p),
        2 => (p, v, u),
        3 => (p, q, v),
        4 => (u, p, v),
        _ => (v, p, q),
    };
    round(r * 255.0) << 16 | round(g * 255.0) << 8 | round(b * 255.0)
}

fn frac(x: f64) -> f64 {
    x - x.floor()
}

/// A stable pseudo-random number in [0, 1) for an integer and a salt.
fn hash(n: i64, salt: i32) -> f64 {
    let mut x = (n as u64)
        .wrapping_mul(0x9E37_79B9_7F4A_7C15)
        .wrapping_add((i64::from(salt) as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9));
    x ^= x >> 31;
    x = x.wrapping_mul(0x94D0_49BB_1331_11EB);
    x ^= x >> 29;
    (x >> 11) as f64 * (1.0 / (1u64 << 53) as f64)
}

/// Smooth 2D value noise in [0, 1].
fn noise(x: f64, y: f64) -> f64 {
    let (xi, yi) = (x.floor() as i64, y.floor() as i64);
    let (xf, yf) = (x - xi as f64, y - yi as f64);
    let u = xf * xf * (3.0 - 2.0 * xf);
    let v = yf * yf * (3.0 - 2.0 * yf);
    let at = |x: i64, y: i64| hash(x.wrapping_mul(73856093) ^ y.wrapping_mul(19349663), 1);
    let a = at(xi, yi);
    let b = at(xi + 1, yi);
    let c = at(xi, yi + 1);
    let d = at(xi + 1, yi + 1);
    a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The colours Java's `NameStyleEffects.color` gives for every effect (letters 0, 3, 6 of 7 at 1.234 s, first preset's
    /// colours, speed 12, spread 6).
    #[test]
    fn like_java() {
        let mut got = Vec::new();
        for effect in Effect::ALL {
            let style = NameStyle { effect, speed: 12, spread: 6, colors: vec![0xFF2D3C, 0xFF7A7E, 0xFFD1D3], reverse: false, ..NameStyle::default() };
            for index in [0, 3, 6] {
                got.push(format!("{:06x}", color(&style, index, 7, 1.234)));
            }
        }
        let expected = include_str!("effects_java.txt");
        assert_eq!(got.join("\n"), expected.trim());
    }
}
