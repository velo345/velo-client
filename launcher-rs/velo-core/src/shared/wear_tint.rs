//! `velo.client.cosmetics.wear.WearTint`: bodywear colours. A code is 0 for the item's own colours,
//! `RGB | 0xRRGGBB` for a picked colour, or (older) 1-360 for a hue + 1.

/// Marks a code as a picked RGB colour (keeps it clear of 0 and the old hue codes).
pub const RGB: i32 = 0x1000000;

/// The quick picks shown before the full colour picker.
pub const PRESETS: [i32; 14] = [
    0x1C1C20, 0xF2F2F2, 0x8C8C94, 0xD62E3A, 0xF07A1F, 0xF4C21A, 0x7FD13B, 0x2E9E4F, 0x1FB5A8, 0x2F6FE0, 0x8A46D8, 0xF06BB0,
    0x7A4A2A, 0xD9A83A,
];
pub const PRESET_NAMES: [&str; 14] = [
    "Black", "White", "Grey", "Red", "Orange", "Yellow", "Lime", "Green", "Teal", "Blue", "Purple", "Pink", "Brown", "Gold",
];

pub fn of_rgb(rgb: i32) -> i32 {
    RGB | (rgb & 0xFFFFFF)
}

/// Java's `Math.round(float)`.
fn round(v: f32) -> i32 {
    (v + 0.5).floor() as i32
}

/// A code's colour as 0xRRGGBB, or -1 for the item's own.
pub fn rgb(code: i32) -> i32 {
    if code <= 0 {
        return -1;
    }
    if code & RGB != 0 {
        return code & 0xFFFFFF;
    }
    // an old hue code: the same strong colour the hue slider showed
    let h = (code.min(360) - 1) as f32 / 60.0;
    let s = 0.85f32;
    let i = (h.floor() as i32) % 6;
    let f = h - h.floor();
    let p = 1.0 - s;
    let q = 1.0 - s * f;
    let u = 1.0 - s * (1.0 - f);
    let c = match i {
        0 => [1.0, u, p],
        1 => [q, 1.0, p],
        2 => [p, 1.0, u],
        3 => [p, q, 1.0],
        4 => [u, p, 1.0],
        _ => [1.0, p, q],
    };
    round(c[0] * 255.0) << 16 | round(c[1] * 255.0) << 8 | round(c[2] * 255.0)
}

/// True for codes this version understands (0, the old hues, picked colours).
pub fn valid(code: i32) -> bool {
    (0..=360).contains(&code) || (code & !0xFFFFFF) == RGB
}

/// The network form of a code: None for the item's own, else 6 hex digits.
pub fn encode(code: i32) -> Option<String> {
    let rgb = rgb(code);
    (rgb >= 0).then(|| format!("{rgb:06x}"))
}

/// Reads a network colour: 6 hex digits, or an old hue number; 0 for anything else.
pub fn decode(text: Option<&str>) -> i32 {
    let Some(text) = text else {
        return 0;
    };
    if text.encode_utf16().count() == 6 {
        return i32::from_str_radix(text, 16).map_or(0, of_rgb);
    }
    text.parse::<i32>().ok().filter(|hue| (1..=360).contains(hue)).unwrap_or(0)
}

/// Paints `rgb` into the masked pixels of `argb` (in place). `mask` holds 0-255 per pixel (the mask image's red
/// channel, already scaled to the texture's size).
pub fn colorize(argb: &mut [u32], mask: &[i32], rgb: i32) {
    let lum = |p: u32| (0.3f32 * ((p >> 16) & 0xFF) as f32 + 0.59 * ((p >> 8) & 0xFF) as f32 + 0.11 * (p & 0xFF) as f32) / 255.0;
    let channel = |v: f32| round(v * 255.0).clamp(0, 255) as u32;
    // The reference brightness is the MEDIAN of the masked pixels (weighted by the mask), not the mean: a black hat with a light
    // band then gets exactly the picked colour on the material that covers most of it.
    let mut bins = [0f64; 256];
    let mut weight = 0f64;
    for (i, &p) in argb.iter().enumerate() {
        if mask[i] > 5 {
            let w = mask[i] as f64 / 255.0;
            bins[((lum(p) * 255.0) as usize).min(255)] += w;
            weight += w;
        }
    }
    if weight <= 0.0 {
        return;
    }
    let half = weight / 2.0;
    let mut seen = 0f64;
    let mut median = 0usize;
    for (b, bin) in bins.iter().enumerate() {
        seen += bin;
        if seen >= half {
            median = b;
            break;
        }
    }
    let base = ((median as f64 + 0.5) / 255.0).max(0.006) as f32;
    let tr = ((rgb >> 16) & 0xFF) as f32 / 255.0;
    let tg = ((rgb >> 8) & 0xFF) as f32 / 255.0;
    let tb = (rgb & 0xFF) as f32 / 255.0;
    for (i, pixel) in argb.iter_mut().enumerate() {
        if mask[i] <= 5 {
            continue;
        }
        let p = *pixel;
        let ratio = lum(p) / base;
        let (mut r, mut g, mut b) = if ratio <= 1.0 {
            (tr * ratio, tg * ratio, tb * ratio)
        } else {
            // lighter than average: towards white, gently, so a highlight stays a highlight
            let lift = ((ratio - 1.0) * 0.45).min(0.6);
            (tr + (1.0 - tr) * lift, tg + (1.0 - tg) * lift, tb + (1.0 - tb) * lift)
        };
        let amount = mask[i] as f32 / 255.0;
        let or = ((p >> 16) & 0xFF) as f32 / 255.0;
        let og = ((p >> 8) & 0xFF) as f32 / 255.0;
        let ob = (p & 0xFF) as f32 / 255.0;
        r = or + (r - or) * amount;
        g = og + (g - og) * amount;
        b = ob + (b - ob) * amount;
        *pixel = (p & 0xFF00_0000) | channel(r) << 16 | channel(g) << 8 | channel(b);
    }
}
