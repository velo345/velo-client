//! javafx.scene.paint.Color: components are stored as f32 and the HSB math is JavaFX's, so derived colours match.

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Color {
    red: f32,
    green: f32,
    blue: f32,
    opacity: f32,
}

impl Color {
    pub const TRANSPARENT: Color = Color { red: 0.0, green: 0.0, blue: 0.0, opacity: 0.0 };
    pub const BLACK: Color = Color { red: 0.0, green: 0.0, blue: 0.0, opacity: 1.0 };
    pub const WHITE: Color = Color { red: 1.0, green: 1.0, blue: 1.0, opacity: 1.0 };
    pub const GRAY: Color = Color { red: 128.0 / 255.0, green: 128.0 / 255.0, blue: 128.0 / 255.0, opacity: 1.0 };

    /// `new Color(r, g, b, a)`. Out-of-range values are clamped (JavaFX would throw).
    pub fn new(red: f64, green: f64, blue: f64, opacity: f64) -> Color {
        Color {
            red: red.clamp(0.0, 1.0) as f32,
            green: green.clamp(0.0, 1.0) as f32,
            blue: blue.clamp(0.0, 1.0) as f32,
            opacity: opacity.clamp(0.0, 1.0) as f32,
        }
    }

    /// `Color.rgb(r, g, b)`
    pub fn rgb(r: i32, g: i32, b: i32) -> Color {
        Color::rgba(r, g, b, 1.0)
    }

    /// `Color.rgb(r, g, b, opacity)`
    pub fn rgba(r: i32, g: i32, b: i32, opacity: f64) -> Color {
        Color::new(r as f64 / 255.0, g as f64 / 255.0, b as f64 / 255.0, opacity)
    }

    /// `Color.web("#RRGGBB")` / `#RRGGBBAA`.
    pub fn web(hex: &str) -> Color {
        Color::web_a(hex, 1.0)
    }

    /// `Color.web(hex, opacity)`
    pub fn web_a(hex: &str, opacity: f64) -> Color {
        let h = hex.trim_start_matches('#');
        let byte = |i: usize| h.get(i..i + 2).and_then(|s| i32::from_str_radix(s, 16).ok()).unwrap_or(0);
        let alpha = if h.len() >= 8 { byte(6) as f64 / 255.0 } else { 1.0 };
        Color::rgba(byte(0), byte(2), byte(4), alpha * opacity)
    }

    /// An `0xAARRGGBB` value, alpha included.
    pub fn argb(argb: u32) -> Color {
        Color::rgba(((argb >> 16) & 0xFF) as i32, ((argb >> 8) & 0xFF) as i32, (argb & 0xFF) as i32, (argb >> 24) as f64 / 255.0)
    }

    pub fn get_red(&self) -> f64 {
        self.red as f64
    }

    pub fn get_green(&self) -> f64 {
        self.green as f64
    }

    pub fn get_blue(&self) -> f64 {
        self.blue as f64
    }

    pub fn get_opacity(&self) -> f64 {
        self.opacity as f64
    }

    pub fn interpolate(&self, end: Color, t: f64) -> Color {
        if t <= 0.0 {
            return *self;
        }
        if t >= 1.0 {
            return end;
        }
        let f = t as f32;
        Color {
            red: self.red + (end.red - self.red) * f,
            green: self.green + (end.green - self.green) * f,
            blue: self.blue + (end.blue - self.blue) * f,
            opacity: self.opacity + (end.opacity - self.opacity) * f,
        }
    }

    pub fn derive_color(&self, hue_shift: f64, saturation_factor: f64, brightness_factor: f64, opacity_factor: f64) -> Color {
        let hsb = rgb_to_hsb(self.get_red(), self.get_green(), self.get_blue());
        let mut b = hsb[2];
        if b == 0.0 && brightness_factor > 1.0 {
            b = 0.05;
        }
        let h = (((hsb[0] + hue_shift) % 360.0) + 360.0) % 360.0;
        let s = (hsb[1] * saturation_factor).min(1.0).max(0.0);
        b = (b * brightness_factor).min(1.0).max(0.0);
        let a = (self.get_opacity() * opacity_factor).min(1.0).max(0.0);
        let rgb = hsb_to_rgb(h, s, b);
        Color::new(rgb[0], rgb[1], rgb[2], a)
    }

    pub fn to_argb(&self) -> u32 {
        let c = |v: f32| (v as f64 * 255.0).round() as u32;
        (c(self.opacity) << 24) | (c(self.red) << 16) | (c(self.green) << 8) | c(self.blue)
    }

    pub(crate) fn color4f(&self) -> skia_safe::Color4f {
        skia_safe::Color4f::new(self.red, self.green, self.blue, self.opacity)
    }
}

/// com.sun.javafx.util.Utils.RGBtoHSB
fn rgb_to_hsb(r: f64, g: f64, b: f64) -> [f64; 3] {
    let mut cmax = if r > g { r } else { g };
    if b > cmax {
        cmax = b;
    }
    let mut cmin = if r < g { r } else { g };
    if b < cmin {
        cmin = b;
    }
    let brightness = cmax;
    let saturation = if cmax != 0.0 { (cmax - cmin) / cmax } else { 0.0 };
    let mut hue;
    if saturation == 0.0 {
        hue = 0.0;
    } else {
        let redc = (cmax - r) / (cmax - cmin);
        let greenc = (cmax - g) / (cmax - cmin);
        let bluec = (cmax - b) / (cmax - cmin);
        if r == cmax {
            hue = bluec - greenc;
        } else if g == cmax {
            hue = 2.0 + redc - bluec;
        } else {
            hue = 4.0 + greenc - redc;
        }
        hue /= 6.0;
        if hue < 0.0 {
            hue += 1.0;
        }
    }
    [hue * 360.0, saturation, brightness]
}

/// com.sun.javafx.util.Utils.HSBtoRGB
fn hsb_to_rgb(hue: f64, saturation: f64, brightness: f64) -> [f64; 3] {
    let normalized = ((hue % 360.0) + 360.0) % 360.0;
    let hue = normalized / 360.0;
    let (mut r, mut g, mut b) = (0.0, 0.0, 0.0);
    if saturation == 0.0 {
        r = brightness;
        g = brightness;
        b = brightness;
    } else {
        let h = (hue - hue.floor()) * 6.0;
        let f = h - h.floor();
        let p = brightness * (1.0 - saturation);
        let q = brightness * (1.0 - saturation * f);
        let t = brightness * (1.0 - (saturation * (1.0 - f)));
        match h as i32 {
            0 => (r, g, b) = (brightness, t, p),
            1 => (r, g, b) = (q, brightness, p),
            2 => (r, g, b) = (p, brightness, t),
            3 => (r, g, b) = (p, q, brightness),
            4 => (r, g, b) = (t, p, brightness),
            5 => (r, g, b) = (brightness, p, q),
            _ => {}
        }
    }
    [r, g, b]
}
