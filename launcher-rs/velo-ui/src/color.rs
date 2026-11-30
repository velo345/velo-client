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
            "silver" => Rgba::rgb(192, 192, 192),
            "lime" => Rgba::rgb(0, 255, 0),
            "cyan" | "aqua" => Rgba::rgb(0, 255, 255),
            "magenta" | "fuchsia" => Rgba::rgb(255, 0, 255),
            "purple" => Rgba::rgb(128, 0, 128),
            "pink" => Rgba::rgb(255, 192, 203),
            "brown" => Rgba::rgb(165, 42, 42),
            "navy" => Rgba::rgb(0, 0, 128),
            "teal" => Rgba::rgb(0, 128, 128),
            "olive" => Rgba::rgb(128, 128, 0),
            "maroon" => Rgba::rgb(128, 0, 0),
            "orangered" => Rgba::rgb(255, 69, 0),
            "dodgerblue" => Rgba::rgb(30, 144, 255),
            "crimson" => Rgba::rgb(220, 20, 60),
            "tomato" => Rgba::rgb(255, 99, 71),
            "whitesmoke" => Rgba::rgb(245, 245, 245),
            "gainsboro" => Rgba::rgb(220, 220, 220),
            "dimgray" | "dimgrey" => Rgba::rgb(105, 105, 105),
            "slategray" => Rgba::rgb(112, 128, 144),
            _ => return None,
        })
    }

    /// `Color.web(...)`: hex (`#rrggbb`, `0xrrggbb`), names and rgb()/hsb() forms.
    pub fn web(text: &str) -> Rgba {
        let t = text.trim();
        let t = match t.strip_prefix("0x") {
            Some(h) => return Rgba::hex(&format!("#{h}")).unwrap_or(Rgba::BLACK),
            None => t,
        };
        crate::value::color(t, &|_| None).or_else(|| Rgba::hex(&format!("#{t}"))).unwrap_or(Rgba::BLACK)
    }

    /// `Color.web(hex, opacity)`.
    pub fn web_a(text: &str, opacity: f64) -> Rgba {
        let c = Rgba::web(text);
        c.with_alpha(c.a * opacity)
    }

    /// Packed 0xAARRGGBB.
    pub fn argb(v: u32) -> Rgba {
        Rgba { r: ((v >> 16) & 255) as f64 / 255.0, g: ((v >> 8) & 255) as f64 / 255.0, b: (v & 255) as f64 / 255.0, a: (v >> 24) as f64 / 255.0 }
    }

    /// `Color.rgb(r, g, b, opacity)`.
    pub fn rgba(r: u8, g: u8, b: u8, a: f64) -> Rgba {
        Rgba::rgb(r, g, b).with_alpha(a)
    }

    pub fn interpolate(self, o: Rgba, t: f64) -> Rgba {
        if t <= 0.0 {
            return self;
        }
        if t >= 1.0 {
            return o;
        }
        let f = |a: f64, b: f64| a + (b - a) * t;
        Rgba { r: f(self.r, o.r), g: f(self.g, o.g), b: f(self.b, o.b), a: f(self.a, o.a) }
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
