//! `data/GifFrames`: an animated GIF as fully composited frames with their delays, scaling down the way Java2D's
//! bilinear drawImage does.

use anyhow::{Context, Result};
use image::RgbaImage;

#[derive(Clone, Debug)]
pub struct Frame {
    pub image: RgbaImage,
    pub delay_millis: i32,
}

#[derive(Clone, Debug)]
pub struct Decoded {
    pub frames: Vec<Frame>,
    pub width: u32,
    pub height: u32,
}

/// The part of the 64 x 32 cape layout a cape uses (cape pixels from the top left).
pub const CAPE_REGION_WIDTH: u32 = 22;
pub const CAPE_REGION_HEIGHT: u32 = 17;

pub fn decode(bytes: &[u8]) -> Result<Decoded> {
    decode_scaled(bytes, u32::MAX)
}

/// Every frame scaled down to at most `max_width` wide (composited at full size first).
pub fn decode_scaled(bytes: &[u8], max_width: u32) -> Result<Decoded> {
    decode_with(bytes, |canvas| scaled(canvas, max_width))
}

/// A cape GIF's frames cropped to the used region, at most `max_scale` texture pixels per cape pixel.
pub fn decode_cape(bytes: &[u8], max_scale: u32) -> Result<Decoded> {
    decode_with(bytes, |canvas| {
        let scale = (canvas.width() / 64).max(1);
        let region = image::imageops::crop_imm(
            canvas,
            0,
            0,
            canvas.width().min(CAPE_REGION_WIDTH * scale),
            canvas.height().min(CAPE_REGION_HEIGHT * scale),
        )
        .to_image();
        if scale <= max_scale {
            region
        } else {
            scaled(&region, CAPE_REGION_WIDTH * max_scale)
        }
    })
}

/// Only the first frame of [`decode_cape`] (a card's still picture: the other frames are decoded when it plays).
pub fn decode_cape_first(bytes: &[u8], max_scale: u32) -> Result<Decoded> {
    FIRST_ONLY.with(|f| f.set(true));
    let out = decode_cape(bytes, max_scale);
    FIRST_ONLY.with(|f| f.set(false));
    out
}

thread_local! {
    static FIRST_ONLY: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
}

/// Whether `image` is a `decode_cape` crop rather than a whole 64 x 32 layout.
pub fn is_cape_region(image: &RgbaImage) -> bool {
    image.width() * CAPE_REGION_HEIGHT == image.height() * CAPE_REGION_WIDTH
}

fn decode_with(bytes: &[u8], output: impl Fn(&RgbaImage) -> RgbaImage) -> Result<Decoded> {
    let mut options = gif::DecodeOptions::new();
    options.set_color_output(gif::ColorOutput::RGBA);
    let mut reader = options.read_info(bytes).context("not a GIF")?;
    let (screen_width, screen_height) = (reader.width() as u32, reader.height() as u32);
    let mut canvas: Option<RgbaImage> = None;
    let mut snapshot: Option<RgbaImage> = None;
    let mut clear: Option<(u32, u32, u32, u32)> = None;
    let mut restore_previous = false;
    let mut frames = Vec::new();
    while let Some(frame) = reader.read_next_frame().context("broken GIF")? {
        let (left, top) = (frame.left as u32, frame.top as u32);
        let (width, height) = (frame.width as u32, frame.height as u32);
        let canvas = canvas.get_or_insert_with(|| {
            RgbaImage::new(
                if screen_width > 0 { screen_width } else { width },
                if screen_height > 0 { screen_height } else { height },
            )
        });
        if restore_previous && snapshot.is_some() {
            if let Some(s) = &snapshot {
                canvas.clone_from(s);
            }
            restore_previous = false;
        } else if let Some((x, y, w, h)) = clear {
            for py in y..(y + h).min(canvas.height()) {
                for px in x..(x + w).min(canvas.width()) {
                    canvas.put_pixel(px, py, image::Rgba([0; 4]));
                }
            }
        }
        clear = None;
        if frame.dispose == gif::DisposalMethod::Previous {
            snapshot = Some(canvas.clone());
        }
        for y in 0..height.min(canvas.height().saturating_sub(top)) {
            for x in 0..width.min(canvas.width().saturating_sub(left)) {
                let i = ((y * width + x) * 4) as usize;
                // a transparent pixel leaves what's there
                if let Some([r, g, b, a]) = frame.buffer.get(i..i + 4) {
                    if *a != 0 {
                        canvas.put_pixel(left + x, top + y, image::Rgba([*r, *g, *b, *a]));
                    }
                }
            }
        }
        // a missing delay counts as 10 cs, and anything under 20 ms plays at 100 ms
        let millis = frame.delay as i32 * 10;
        frames.push(Frame { image: output(canvas), delay_millis: if millis < 20 { 100 } else { millis } });
        if FIRST_ONLY.with(|f| f.get()) {
            break;
        }
        match frame.dispose {
            gif::DisposalMethod::Background => clear = Some((left, top, width, height)),
            gif::DisposalMethod::Previous => restore_previous = true,
            _ => {}
        }
    }
    let (width, height) = frames.first().map_or((0, 0), |f| f.image.dimensions());
    Ok(Decoded { frames, width, height })
}

// Java2D's tables for going to premultiplied alpha and back.
fn mul8(a: u32, b: u32) -> u32 {
    (b * a * 0x10101 + (1 << 23)) >> 24
}

fn div8(c: u32, a: u32) -> u32 {
    if c >= a {
        return 255;
    }
    let inc = ((0xffu32 << 24).wrapping_add(a / 2)) / a;
    (c.wrapping_mul(inc).wrapping_add(1 << 23)) >> 24
}

/// `g.drawImage(src, 0, 0, w, h)` with bilinear interpolation onto a transparent ARGB image.
fn draw_bilinear(source: &RgbaImage, w: u32, h: u32) -> RgbaImage {
    let (sw, sh) = (source.width() as i64, source.height() as i64);
    let pre: Vec<[u32; 4]> = source
        .pixels()
        .map(|p| {
            let a = p[3] as u32;
            [mul8(a, p[0] as u32), mul8(a, p[1] as u32), mul8(a, p[2] as u32), a]
        })
        .collect();
    let at = |x: i64, y: i64| pre[(y.clamp(0, sh - 1) * sw + x.clamp(0, sw - 1)) as usize];
    let interp = |v1: i64, v2: i64, f: i64| (v1 << 8) + (v2 - v1) * f;
    // Java steps through the source in 32.32 fixed point, from the first pixel centre through the inverse transform
    let fixed = |v: f64| (v * (1u64 << 32) as f64) as i64;
    let (ix, iy) = (1.0 / (w as f64 / sw as f64), 1.0 / (h as f64 / sh as f64));
    RgbaImage::from_fn(w, h, |x, y| {
        let xlong = fixed(0.5 * ix) + x as i64 * fixed(ix) - (1i64 << 31);
        let ylong = fixed(0.5 * iy) + y as i64 * fixed(iy) - (1i64 << 31);
        let (x0, y0) = (xlong >> 32, ylong >> 32);
        let (fx, fy) = ((xlong >> 24) & 0xff, (ylong >> 24) & 0xff);
        let corners = [at(x0, y0), at(x0 + 1, y0), at(x0, y0 + 1), at(x0 + 1, y0 + 1)];
        let mut c = [0u32; 4];
        for (i, out) in c.iter_mut().enumerate() {
            let top = interp(corners[0][i] as i64, corners[1][i] as i64, fx);
            let bottom = interp(corners[2][i] as i64, corners[3][i] as i64, fx);
            *out = ((interp(top, bottom, fy) + (1 << 15)) >> 16) as u32;
        }
        let a = c[3];
        if a == 0 {
            image::Rgba([0; 4])
        } else if a == 255 {
            image::Rgba([c[0] as u8, c[1] as u8, c[2] as u8, 255])
        } else {
            image::Rgba([div8(c[0], a) as u8, div8(c[1], a) as u8, div8(c[2], a) as u8, a as u8])
        }
    })
}

/// A copy of `source`, scaled down (smoothly) to `max_width` wide if it's wider.
pub fn scaled(source: &RgbaImage, max_width: u32) -> RgbaImage {
    if source.width() <= max_width {
        return source.clone();
    }
    let w = max_width;
    let h = ((source.height() as f32 * (w as f32 / source.width() as f32) + 0.5).floor() as u32).max(1);
    // step down in halves so large reductions stay smooth
    let mut step = source.clone();
    let (mut sw, mut sh) = source.dimensions();
    while sw / 2 >= w && w > 0 {
        sw /= 2;
        sh = (sh / 2).max(1);
        step = draw_bilinear(&step, sw, sh);
    }
    draw_bilinear(&step, w.max(1), h)
}
