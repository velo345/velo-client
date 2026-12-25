//! `ui/SkinsSection` (the parts the Locker uses): a library skin's bytes in the 64x64 layout, its flat front view and
//! its 3D viewer. Java's card list (`build`) is no longer reached from any page.

use crate::app::app;
use velo_core::data::skin_library::{self, Skin};
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::skin3d;

/// Interactive 3D model; old 64x32 skins are converted to the 64x64 layout first.
pub fn viewer(ui: &mut Ui, skin: &Skin) -> Option<NodeId> {
    let png = png_bytes(skin)?;
    let options = skin3d::Options { cape: None, interactive: true, initial_yaw: 25.0, auto_spin: false, decorate: None };
    skin3d::create_viewer_with(ui, &png, skin.slim, options)
}

/// A library skin's texture in the 64x64 layout (legacy 64x32 skins converted), or None.
pub fn png_bytes(skin: &Skin) -> Option<Vec<u8>> {
    let png = std::fs::read(skin_library::png(&app().env, skin)).ok()?;
    match image::load_from_memory(&png) {
        Ok(source) if source.height() == 32 => modernize(&source.to_rgba8()),
        _ => Some(png),
    }
}

/// The same conversion vanilla does for legacy skins: mirrored left limbs, see-through hat if fully opaque.
pub fn modernize(source: &image::RgbaImage) -> Option<Vec<u8>> {
    let mut out = image::RgbaImage::new(64, 64);
    for y in 0..32 {
        for x in 0..64 {
            if x < source.width() {
                out.put_pixel(x, y, *source.get_pixel(x, y));
            }
        }
    }
    const MOVES: [[i32; 6]; 12] = [
        [4, 16, 16, 32, 4, 4],
        [8, 16, 16, 32, 4, 4],
        [0, 20, 24, 32, 4, 12],
        [4, 20, 16, 32, 4, 12],
        [8, 20, 8, 32, 4, 12],
        [12, 20, 16, 32, 4, 12],
        [44, 16, -8, 32, 4, 4],
        [48, 16, -8, 32, 4, 4],
        [40, 20, 0, 32, 4, 12],
        [44, 20, -8, 32, 4, 12],
        [48, 20, -16, 32, 4, 12],
        [52, 20, -8, 32, 4, 12],
    ];
    for m in MOVES {
        for j in 0..m[5] {
            for i in 0..m[4] {
                let from = *out.get_pixel((m[0] + i) as u32, (m[1] + j) as u32);
                out.put_pixel((m[0] + m[2] + (m[4] - 1 - i)) as u32, (m[1] + m[3] + j) as u32, from);
            }
        }
    }
    let hat_has_alpha = (0..16).any(|y| (32..64).any(|x| out.get_pixel(x, y)[3] < 128));
    if !hat_has_alpha {
        for y in 0..16 {
            for x in 32..64 {
                out.put_pixel(x, y, image::Rgba([0, 0, 0, 0]));
            }
        }
    }
    let mut bytes = Vec::new();
    out.write_to(&mut std::io::Cursor::new(&mut bytes), image::ImageFormat::Png).ok()?;
    Some(bytes)
}

/// Flat front view of a skin (head, body, arms, legs and overlay layers), scaled up crisply.
pub fn front(skin: &Skin) -> Option<Image> {
    let bytes = std::fs::read(skin_library::png(&app().env, skin)).ok()?;
    front_of(&image::load_from_memory(&bytes).ok()?.to_rgba8(), skin.slim)
}

pub fn front_of(source: &image::RgbaImage, slim: bool) -> Option<Image> {
    let legacy = source.height() == 32;
    let arm = if slim { 3 } else { 4 };
    if source.width() < 64 || source.height() < if legacy { 32 } else { 64 } {
        return None;
    }
    let mut out = [0u32; 16 * 32];
    let argb = |x: u32, y: u32| {
        let p = source.get_pixel(x, y).0;
        u32::from(p[3]) << 24 | u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])
    };
    let mut part = |sx: u32, sy: u32, w: u32, h: u32, dx: u32, dy: u32, overlay: bool| {
        for y in 0..h {
            for x in 0..w {
                let c = argb(sx + x, sy + y);
                if !overlay || (c >> 24) > 0 {
                    out[((dy + y) * 16 + dx + x) as usize] = c;
                }
            }
        }
    };
    // base layer
    part(8, 8, 8, 8, 4, 0, false); // head
    part(20, 20, 8, 12, 4, 8, false); // body
    part(44, 20, arm, 12, 4 - arm, 8, false); // right arm (viewer's left)
    if legacy {
        part(44, 20, arm, 12, 12, 8, false);
        part(4, 20, 4, 12, 8, 20, false);
    } else {
        part(36, 52, arm, 12, 12, 8, false); // left arm
        part(20, 52, 4, 12, 8, 20, false); // left leg
    }
    part(4, 20, 4, 12, 4, 20, false); // right leg
    // overlay layer (old 64x32 skins have none - their hat area is often solid black)
    if !legacy {
        part(40, 8, 8, 8, 4, 0, true);
        part(20, 36, 8, 12, 4, 8, true);
        part(44, 36, arm, 12, 4 - arm, 8, true);
        part(52, 52, arm, 12, 12, 8, true);
        part(4, 36, 4, 12, 4, 20, true);
        part(4, 52, 4, 12, 8, 20, true);
    }
    const SCALE: usize = 4;
    let mut scaled = vec![0u32; 16 * SCALE * 32 * SCALE];
    for y in 0..32 * SCALE {
        for x in 0..16 * SCALE {
            scaled[y * 16 * SCALE + x] = out[(y / SCALE) * 16 + x / SCALE];
        }
    }
    Image::from_argb(16 * SCALE, 32 * SCALE, &scaled)
}
