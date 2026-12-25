//! Port of `ui/glass/Backdrop`: halve, tint from the average colour, three box passes, saturate, tint.

const RADIUS: i64 = 9;

pub fn halve(src: &[u32], w: usize, h: usize) -> Vec<u32> {
    let (hw, hh) = (w / 2, h / 2);
    let mut out = vec![0u32; hw * hh];
    for y in 0..hh {
        for x in 0..hw {
            let p = [src[y * 2 * w + x * 2], src[y * 2 * w + x * 2 + 1], src[(y * 2 + 1) * w + x * 2], src[(y * 2 + 1) * w + x * 2 + 1]];
            let channel = |shift: u32| p.iter().map(|c| (c >> shift) & 255).sum::<u32>() / 4;
            out[y * hw + x] = 0xFF00_0000 | (channel(16) << 16) | (channel(8) << 8) | channel(0);
        }
    }
    out
}

/// The scene's average colour pulled most of the way to black: same hue, saturation x1.1 (max .75), brightness .1.
pub fn average_tint(pixels: &[u32]) -> [i32; 3] {
    let n = pixels.len().max(1) as u64;
    let channel = |shift: u32| (pixels.iter().map(|c| ((c >> shift) & 255) as u64).sum::<u64>() / n) as f64 / 255.0;
    let (r, g, b) = (channel(16), channel(8), channel(0));
    let (max, min) = (r.max(g).max(b), r.min(g).min(b));
    let delta = max - min;
    let hue = if delta == 0.0 {
        0.0
    } else if max == r {
        60.0 * ((g - b) / delta).rem_euclid(6.0)
    } else if max == g {
        60.0 * ((b - r) / delta + 2.0)
    } else {
        60.0 * ((r - g) / delta + 4.0)
    };
    let s = if max == 0.0 { 0.0 } else { delta / max };
    hsb(hue, (s * 1.1).min(0.75), 0.1)
}

fn hsb(hue: f64, s: f64, v: f64) -> [i32; 3] {
    let h = hue / 60.0;
    let i = h.floor() as i64 % 6;
    let f = h - h.floor();
    let (p, q, t) = (v * (1.0 - s), v * (1.0 - s * f), v * (1.0 - s * (1.0 - f)));
    let (r, g, b) = match i {
        0 => (v, t, p),
        1 => (q, v, p),
        2 => (p, v, t),
        3 => (p, q, v),
        4 => (t, p, v),
        _ => (v, p, q),
    };
    [(r * 255.0).round() as i32, (g * 255.0).round() as i32, (b * 255.0).round() as i32]
}

/// One box pass along lines of `len` pixels; `step` walks a line, `line` jumps to the next one.
fn box_pass(src: &[u32], dst: &mut [u32], lines: usize, len: usize, line: usize, step: usize) {
    let div = (2 * RADIUS + 1) as u32;
    let last = len as i64 - 1;
    for l in 0..lines {
        let at = |i: i64| l * line + i.clamp(0, last) as usize * step;
        let mut sum = [0u32; 3];
        for i in -RADIUS..=RADIUS {
            let c = src[at(i)];
            sum[0] += (c >> 16) & 255;
            sum[1] += (c >> 8) & 255;
            sum[2] += c & 255;
        }
        for i in 0..len as i64 {
            dst[at(i)] = 0xFF00_0000 | ((sum[0] / div) << 16) | ((sum[1] / div) << 8) | (sum[2] / div);
            let (out, new) = (src[at(i - RADIUS)], src[at(i + RADIUS + 1)]);
            sum[0] = sum[0] + ((new >> 16) & 255) - ((out >> 16) & 255);
            sum[1] = sum[1] + ((new >> 8) & 255) - ((out >> 8) & 255);
            sum[2] = sum[2] + (new & 255) - (out & 255);
        }
    }
}

pub fn frost(half: &[u32], w: usize, h: usize, tint: [i32; 3], alpha: f64) -> Vec<u32> {
    let mut blurred = half.to_vec();
    let mut tmp = blurred.clone();
    for _ in 0..3 {
        box_pass(&blurred, &mut tmp, h, w, w, 1);
        box_pass(&tmp, &mut blurred, w, h, 1, w);
    }
    for pixel in &mut blurred {
        let c = *pixel;
        let rgb = [((c >> 16) & 255) as i32, ((c >> 8) & 255) as i32, (c & 255) as i32];
        let lum = (rgb[0] * 3 + rgb[1] * 6 + rgb[2]) / 10;
        let mut out = 0xFF00_0000u32;
        for (k, value) in rgb.iter().enumerate() {
            let saturated = (lum + (value - lum) * 3 / 2).clamp(0, 255);
            let tinted = (saturated as f64 * (1.0 - alpha) + tint[k] as f64 * alpha) as u32;
            out |= tinted << (16 - 8 * k);
        }
        *pixel = out;
    }
    blurred
}
