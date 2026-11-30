//! Colors as JavaFX sees them, including `derive()` (OpenJFX `Utils.deriveColor`).

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Rgba {
    pub r: f64,
    pub g: f64,
    pub b: f64,
    pub a: f64,
}

impl Rgba {
    pub const TRANSPARENT: Rgba = Rgba { r: 0.0, g: 0.0, b: 0.0, a: 0.0 };
    pub const WHITE: Rgba = Rgba { r: 1.0, g: 1.0, b: 1.0, a: 1.0 };
    pub const BLACK: Rgba = Rgba { r: 0.0, g: 0.0, b: 0.0, a: 1.0 };

    pub fn rgb(r: u8, g: u8, b: u8) -> Rgba {
        Rgba { r: r as f64 / 255.0, g: g as f64 / 255.0, b: b as f64 / 255.0, a: 1.0 }
    }

    pub fn with_alpha(self, a: f64) -> Rgba {
        Rgba { a: a.clamp(0.0, 1.0), ..self }
    }

    /// `#rrggbbaa` as bytes, for comparisons.
    pub fn bytes(self) -> [u8; 4] {
        let byte = |v: f64| (v * 255.0 + 0.5).floor().clamp(0.0, 255.0) as u8;
        [byte(self.r), byte(self.g), byte(self.b), byte(self.a)]
    }

    pub fn hsb(hue: f64, s: f64, v: f64, a: f64) -> Rgba {
        let h = ((hue % 360.0) + 360.0) % 360.0 / 60.0;
        let i = h.floor();
        let f = h - i;
        let (p, q, t) = (v * (1.0 - s), v * (1.0 - s * f), v * (1.0 - s * (1.0 - f)));
        let (r, g, b) = match i as i32 % 6 {
            0 => (v, t, p),
            1 => (q, v, p),
            2 => (p, v, t),
            3 => (p, q, v),
            4 => (t, p, v),
            _ => (v, p, q),
        };
        Rgba { r, g, b, a }
    }

    fn to_hsb(self) -> (f64, f64, f64) {
        let max = self.r.max(self.g).max(self.b);
        let min = self.r.min(self.g).min(self.b);
        let delta = max - min;
        let hue = if delta == 0.0 {
            0.0
        } else if max == self.r {
            60.0 * ((self.g - self.b) / delta).rem_euclid(6.0)
        } else if max == self.g {
            60.0 * ((self.b - self.r) / delta + 2.0)
        } else {
            60.0 * ((self.r - self.g) / delta + 4.0)
        };
        (hue, if max == 0.0 { 0.0 } else { delta / max }, max)
    }

    /// CSS `derive(color, amount)`, amount in -1..1.
    pub fn derive(self, amount: f64) -> Rgba {
        let base = 0.3 * self.r + 0.59 * self.g + 0.11 * self.b;
        let mut change = amount;
        if amount > 0.0 {
            change *= if base > 0.85 {
                1.6
            } else if base > 0.6 {
                1.0
            } else if base > 0.5 {
                0.9
            } else if base > 0.4 {
                0.8
            } else if base > 0.3 {
                0.7
            } else {
                0.6
            };
        } else if base < 0.2 {
            change *= 0.6;
        }
        let change = change.clamp(-1.0, 1.0);
        let (h, mut s, mut v) = self.to_hsb();
        if change > 0.0 {
            s *= 1.0 - change;
            v += (1.0 - v) * change;
        } else {
            v *= change + 1.0;
        }
        Rgba::hsb(h, s.clamp(0.0, 1.0), v.clamp(0.0, 1.0), self.a)
    }

    pub fn named(name: &str) -> Option<Rgba> {
        Some(match name {
            "transparent" => Rgba::TRANSPARENT,
            "white" => Rgba::WHITE,
            "black" => Rgba::BLACK,
            "red" => Rgba::rgb(255, 0, 0),
            "green" => Rgba::rgb(0, 128, 0),
            "blue" => Rgba::rgb(0, 0, 255),
            "yellow" => Rgba::rgb(255, 255, 0),
            "orange" => Rgba::rgb(255, 165, 0),
            "gray" | "grey" => Rgba::rgb(128, 128, 128),
            "lightgray" | "lightgrey" => Rgba::rgb(211, 211, 211),
            "darkgray" | "darkgrey" => Rgba::rgb(169, 169, 169),
            "gold" => Rgba::rgb(255, 215, 0),
            _ => return None,
        })
    }

    pub fn hex(text: &str) -> Option<Rgba> {
        let hex = text.strip_prefix('#')?;
        if !hex.bytes().all(|b| b.is_ascii_hexdigit()) {
            return None;
        }
        let n = |i: usize, len: usize| -> Option<f64> {
            let part = &hex[i * len..(i + 1) * len];
            let v = u32::from_str_radix(part, 16).ok()?;
            Some(if len == 1 { (v * 17) as f64 } else { v as f64 } / 255.0)
        };
        match hex.len() {
            3 => Some(Rgba { r: n(0, 1)?, g: n(1, 1)?, b: n(2, 1)?, a: 1.0 }),
            4 => Some(Rgba { r: n(0, 1)?, g: n(1, 1)?, b: n(2, 1)?, a: n(3, 1)? }),
            6 => Some(Rgba { r: n(0, 2)?, g: n(1, 2)?, b: n(2, 2)?, a: 1.0 }),
            8 => Some(Rgba { r: n(0, 2)?, g: n(1, 2)?, b: n(2, 2)?, a: n(3, 2)? }),
            _ => None,
        }
    }
}
