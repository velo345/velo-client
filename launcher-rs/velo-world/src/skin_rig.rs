//! Mirrors `SkinRig`: the player's Minecraft skin cut into flat side-view parts (head, body, arm, leg - with the
//! overlay layer), the front view for when the player turns to face you, and the face/shirt/leg tiles the Snake
//! game's skin-snake is made of.

use crate::items;
use std::rc::Rc;
use velo_canvas::{GraphicsContext, Image};

pub struct SkinRig {
    /// [0] = facing right, [1] = facing left.
    pub head: [Rc<Image>; 2],
    pub body: [Rc<Image>; 2],
    pub arm: [Rc<Image>; 2],
    pub leg: [Rc<Image>; 2],
    pub arm_far: [Rc<Image>; 2],
    pub leg_far: [Rc<Image>; 2],
    pub front: Rc<Image>,
    /// 8x8 face, 8x8 torso, 8x8 legs (Snake).
    pub face: Rc<Image>,
    pub shirt: Rc<Image>,
    pub pants: Rc<Image>,
}

fn rc(i: Image) -> Rc<Image> {
    Rc::new(i)
}

impl SkinRig {
    fn build(r: &Image, legacy: bool, slim: bool) -> SkinRig {
        let aw = if slim { 3 } else { 4 };
        let o = |v: i32| if legacy { -1 } else { v };
        let head = [rc(part(r, 0, 8, 8, 8, 32, 8, false)), rc(part(r, 16, 8, 8, 8, 48, 8, false))];
        let body = [rc(part(r, 16, 20, 4, 12, o(16), 36, false)), rc(part(r, 28, 20, 4, 12, o(28), 36, false))];
        let arm0 = rc(part(r, 40, 20, 4, 12, o(40), 36, false));
        let leg0 = rc(part(r, 0, 20, 4, 12, o(0), 36, false));
        let (arm1, leg1) = if legacy {
            (rc(part(r, 40, 20, 4, 12, -1, 0, true)), rc(part(r, 0, 20, 4, 12, -1, 0, true)))
        } else {
            (rc(part(r, 36 + aw, 52, 4, 12, 52 + aw, 52, false)), rc(part(r, 24, 52, 4, 12, 8, 52, false)))
        };
        let arm = [arm0, arm1];
        let leg = [leg0, leg1];
        let arm_far = [rc(darker(&arm[1])), rc(darker(&arm[0]))];
        let leg_far = [rc(darker(&leg[1])), rc(darker(&leg[0]))];
        let mut composed = Image::new(16, 32);
        blit(&mut composed, &part(r, 8, 8, 8, 8, 40, 8, false), 4, 0);
        blit(&mut composed, &part(r, 20, 20, 8, 12, o(20), 36, false), 4, 8);
        blit(&mut composed, &part(r, 44, 20, aw, 12, o(44), 36, false), 4 - aw, 8);
        let right_arm = if legacy { part(r, 44, 20, aw, 12, -1, 0, true) } else { part(r, 36, 52, aw, 12, 52, 52, false) };
        blit(&mut composed, &right_arm, 12, 8);
        blit(&mut composed, &part(r, 4, 20, 4, 12, o(4), 36, false), 4, 20);
        let right_leg = if legacy { part(r, 4, 20, 4, 12, -1, 0, true) } else { part(r, 20, 52, 4, 12, 4, 52, false) };
        blit(&mut composed, &right_leg, 8, 20);
        let face = rc(part(r, 8, 8, 8, 8, 40, 8, false));
        let shirt = rc(part(r, 20, 20, 8, 8, o(20), 36, false));
        let mut legs = Image::new(8, 8);
        blit(&mut legs, &part(r, 4, 24, 4, 8, o(4), 40, false), 0, 0);
        let leg_b = if legacy { part(r, 4, 24, 4, 8, -1, 0, true) } else { part(r, 20, 56, 4, 8, 4, 56, false) };
        blit(&mut legs, &leg_b, 4, 0);
        SkinRig { head, body, arm, leg, arm_far, leg_far, front: rc(composed), face, shirt, pants: rc(legs) }
    }

    /// `SkinRig.from(png, slim)`: a 64x64 (or legacy 64x32) skin, else the stand-in.
    pub fn from(png: Option<&[u8]>, slim: bool) -> SkinRig {
        if let Some(bytes) = png {
            if let Some(image) = Image::decode(bytes) {
                if image.pixel_width() == 64 && (image.pixel_height() == 64 || image.pixel_height() == 32) {
                    return SkinRig::build(&image, image.pixel_height() == 32, slim);
                }
            }
        }
        SkinRig::build(&fallback(), false, false)
    }

    // ------------------------------------------------------------------ drawing

    /// Draws the side view with its feet at (x, y). `s` = screen pixels per skin pixel; angles in degrees.
    /// `turn` 0..1 squashes the sprite horizontally (the quick flip when turning to face you).
    #[allow(clippy::too_many_arguments)]
    pub fn draw_side(
        &self, g: &mut GraphicsContext, x: f64, y: f64, s: f64, facing: i32, leg_swing: f64, arm_swing: f64, front_arm: f64, head_tilt: f64, turn: f64,
        held: Option<&Image>, held_angle: f64,
    ) {
        let f = if facing > 0 { 0 } else { 1 };
        g.save();
        g.translate(x, y);
        g.scale(facing as f64 * f64::max(0.05, turn), 1.0);
        // in a mirrored frame (facing left) the "left" textures are already oriented - undo the mirror for them
        let mirror = if facing > 0 { 1.0 } else { -1.0 };
        limb(g, &self.arm_far[f], 0.0, -22.0 * s, s, -arm_swing, mirror);
        limb(g, &self.leg_far[f], 0.0, -12.0 * s, s, -leg_swing, mirror);
        limb(g, &self.leg[f], 0.0, -12.0 * s, s, leg_swing, mirror);
        draw_part(g, &self.body[f], -2.0 * s, -24.0 * s, 4.0 * s, 12.0 * s, mirror);
        g.save();
        g.translate(0.0, -24.0 * s);
        g.rotate(head_tilt);
        draw_part(g, &self.head[f], -4.0 * s, -8.0 * s, 8.0 * s, 8.0 * s, mirror);
        g.restore();
        g.save();
        g.translate(0.0, -22.0 * s);
        g.rotate(if front_arm != 0.0 { front_arm } else { arm_swing });
        if let Some(held) = held {
            g.save();
            g.translate(1.0 * s, 9.0 * s);
            g.rotate(held_angle);
            g.draw_image_sized(held, -2.0 * s, -13.0 * s, 14.0 * s, 14.0 * s);
            g.restore();
        }
        draw_part(g, &self.arm[f], -2.0 * s, -2.0 * s, 4.0 * s, 12.0 * s, mirror);
        g.restore();
        g.restore();
    }

    pub fn draw_front(&self, g: &mut GraphicsContext, x: f64, y: f64, s: f64, turn: f64) {
        let w = 16.0 * s * f64::max(0.05, turn);
        g.draw_image_sized(&self.front, x - w / 2.0, y - 32.0 * s, w, 32.0 * s);
    }
}

fn limb(g: &mut GraphicsContext, image: &Image, px: f64, py: f64, s: f64, angle: f64, mirror: f64) {
    g.save();
    g.translate(px, py);
    g.rotate(angle);
    draw_part(g, image, -2.0 * s, -2.0 * s, 4.0 * s, 12.0 * s, mirror);
    g.restore();
}

fn draw_part(g: &mut GraphicsContext, image: &Image, x: f64, y: f64, w: f64, h: f64, mirror: f64) {
    if mirror > 0.0 {
        g.draw_image_sized(image, x, y, w, h);
    } else {
        // draw unmirrored inside the mirrored frame
        g.draw_image_region(image, 0.0, 0.0, image.width(), image.height(), x + w, y, -w, h);
    }
}

/// Not signed in / no skin: a dark hoodie with a red stripe.
fn fallback() -> Image {
    let mut image = Image::new(64, 64);
    let mut fill = |x: usize, y: usize, w: usize, h: usize, argb: u32| {
        for j in y..y + h {
            for i in x..x + w {
                image.set_argb(i, j, argb);
            }
        }
    };
    fill(0, 0, 64, 64, 0x00000000);
    fill(0, 0, 32, 16, 0xFF2A2224); // head (hood)
    fill(8, 8, 8, 8, 0xFFC99A7C); // face
    fill(9, 11, 2, 1, 0xFF201818);
    fill(13, 11, 2, 1, 0xFF201818);
    fill(10, 14, 4, 1, 0xFF8A5A4A);
    fill(16, 16, 24, 16, 0xFF2A2224); // body
    fill(23, 20, 2, 12, 0xFFD7262D);
    fill(40, 16, 16, 16, 0xFF2A2224); // right arm
    fill(40, 30, 16, 2, 0xFFC99A7C);
    fill(32, 48, 16, 16, 0xFF2A2224); // left arm
    fill(32, 62, 16, 2, 0xFFC99A7C);
    fill(0, 16, 16, 16, 0xFF3A3540); // legs
    fill(0, 30, 16, 2, 0xFF17131A);
    fill(16, 48, 16, 16, 0xFF3A3540);
    fill(16, 62, 16, 2, 0xFF17131A);
    image
}

#[allow(clippy::too_many_arguments)]
fn part(r: &Image, x: i32, y: i32, w: i32, h: i32, ox: i32, oy: i32, flip: bool) -> Image {
    let mut out = Image::new(w as usize, h as usize);
    for j in 0..h {
        for i in 0..w {
            let sx = if flip { x + w - 1 - i } else { x + i };
            let mut base = r.get_argb(sx as usize, (y + j) as usize) | 0xFF00_0000;
            if ox >= 0 {
                let over = r.get_argb((if flip { ox + w - 1 - i } else { ox + i }) as usize, (oy + j) as usize);
                let a = over >> 24;
                if a > 0 {
                    base = blend(base, over, a as f64 / 255.0);
                }
            }
            out.set_argb(i as usize, j as usize, base);
        }
    }
    out
}

fn blend(under: u32, over: u32, a: f64) -> u32 {
    let ch = |s: u32| (((under >> s) & 0xFF) as f64 * (1.0 - a) + ((over >> s) & 0xFF) as f64 * a) as u32;
    0xFF00_0000 | (ch(16) << 16) | (ch(8) << 8) | ch(0)
}

fn darker(source: &Image) -> Image {
    let (w, h) = (source.pixel_width(), source.pixel_height());
    let mut out = Image::new(w, h);
    for j in 0..h {
        for i in 0..w {
            out.set_argb(i, j, items::shade(source.get_argb(i, j), 0.62));
        }
    }
    out
}

fn blit(target: &mut Image, source: &Image, x: i32, y: i32) {
    for j in 0..source.pixel_height() {
        for i in 0..source.pixel_width() {
            target.set_argb((x + i as i32) as usize, (y + j as i32) as usize, source.get_argb(i, j));
        }
    }
}
