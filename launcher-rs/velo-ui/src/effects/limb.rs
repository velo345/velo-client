//! `cosmetics/aura/LimbEffects`: the hand and foot effects (bodywear `wear_fx_<id>`), ported by hand - small voxel
//! effects built in a limb's own space (skin pixels from the limb's middle line, x to the side, y DOWN from the shoulder /
//! hip pivot) and handed to [`Out::quad`] in blocks (pixels / 16) as little one-sided shaded boxes of the atlas' block face.

use super::aura::{self, BLOCK, ONE_SIDED};
use super::java::{Arr, Out};

pub const HANDS: [&str; 3] = ["shards", "sparks", "runes"];
pub const FEET: [&str; 3] = ["dust", "anklet", "heelwings"];

const TAU: f32 = std::f32::consts::TAU;

/// The effect id of a bodywear id ("fx_shards" -> "shards"), or None for ordinary bodywear.
pub fn effect(wear_id: &str) -> Option<&'static str> {
    let id = wear_id.strip_prefix("fx_")?;
    HANDS.iter().chain(FEET.iter()).find(|e| **e == id).copied()
}

pub fn is_hand(id: &str) -> bool {
    HANDS.contains(&id)
}

/// An effect's two own colours.
pub fn defaults(id: &str) -> [i32; 2] {
    match id {
        "shards" => [0x7FE3FF, 0xF2FBFF],
        "sparks" => [0xFFE85C, 0xFFFFFF],
        "runes" => [0xB06BFF, 0xFF7AD9],
        "dust" => [0xD8CDB8, 0xA89880],
        "anklet" => [0x5CFF9A, 0xE8FFF1],
        _ => [0xFFFFFF, 0xBFE3FF],
    }
}

/// Draws effect `id` on one limb (`left`: the left limb; `time` seconds; `swing` the walk cycle; `amount` how much the
/// wearer walks, 0..1; `rgb` a picked colour or -1 for the effect's own).
pub fn draw(id: &str, left: bool, time: f32, swing: f32, amount: f32, rgb: i32, out: &dyn Out) {
    let own = defaults(id);
    let a = if rgb < 0 { own[0] } else { rgb };
    let b = if rgb < 0 { own[1] } else { mix(rgb, 0xFFFFFF, 0.55) };
    let side: f32 = if left { -1.0 } else { 1.0 };
    let mv = amount.clamp(0.0, 1.0);
    match id {
        "shards" => {
            for i in 0..10 {
                let ring = i % 2;
                let ang = side * if ring == 0 { 1.0 } else { -1.0 } * time * 1.5 + i as f32 * TAU / 10.0;
                let r = 3.3 + 0.25 * (time * 2.1 + i as f32 * 1.7).sin();
                let y = if ring == 0 { 6.3 } else { 8.1 } + 0.3 * (time * 1.7 + i as f32 * 2.3).sin();
                cube(out, r * ang.cos(), y, r * ang.sin(), 0.42, 0.95, 0.42, -ang, 0.35 * (time * 1.3 + i as f32).sin(), mix(a, b, hash(i, 1)), 1.0);
            }
        }
        "sparks" => {
            for arc in 0..4 {
                let frame = (time * 9.0 + arc as f32 * 0.37).floor() as i32;
                if hash(frame, 10 + arc) < 0.3 {
                    continue;
                }
                let mut ang = hash(frame, 20 + arc) * TAU;
                let mut y = 7.0 + 3.2 * hash(frame, 30 + arc);
                for k in 0..6 {
                    ang += 0.3 + 0.25 * hash(frame.wrapping_mul(7).wrapping_add(k), 40 + arc);
                    y += (hash(frame.wrapping_mul(7).wrapping_add(k), 50 + arc) - 0.5) * 1.5;
                    let r = 2.95 + 0.6 * hash(frame.wrapping_mul(7).wrapping_add(k), 60 + arc);
                    cube(out, r * ang.cos(), y.clamp(5.5, 10.8), r * ang.sin(), 0.38, 0.38, 0.38, -ang, 0.0, if k % 2 == 0 { b } else { a }, 1.0);
                }
            }
            for i in 0..4 {
                let f = frac(time * 1.9 + i as f32 * 0.31);
                let n = (time * 1.9 + i as f32 * 0.31).floor() as i32;
                let ang = hash(n, 70 + i) * TAU;
                let r = 2.8 + 3.2 * f;
                let s = 0.22 * (1.0 - f);
                cube(out, r * ang.cos(), 8.6 + (hash(n, 80 + i) - 0.5) * 3.0 + 2.5 * f * f, r * ang.sin(), s, s, s, time * 6.0 + i as f32, time * 5.0, a, 1.0 - f);
            }
        }
        "runes" => {
            for i in 0..6 {
                let ang = side * time * 0.9 + i as f32 * TAU / 6.0;
                let lit = (time * 3.0 - i as f32 * TAU / 6.0).sin().max(0.0);
                cube(out, 3.25 * ang.cos(), 8.2, 3.25 * ang.sin(), 0.14, 0.72, 0.72, -ang, 0.0, mix(mix(a, 0x000000, 0.45), b, lit), 1.0);
                cube(out, 3.42 * ang.cos(), 8.2, 3.42 * ang.sin(), 0.05, 0.3, 0.3, -ang, 0.0, mix(a, 0xFFFFFF, 0.4 + 0.6 * lit), 1.0);
            }
            for i in 0..4 {
                let ang = -side * time * 1.4 + i as f32 * TAU / 4.0;
                cube(out, 2.95 * ang.cos(), 5.9 + 0.2 * (time * 2.0 + i as f32).sin(), 2.95 * ang.sin(), 0.1, 0.4, 0.4, -ang, 0.0, mix(a, b, 0.5), 1.0);
            }
        }
        "dust" => {
            let phase = swing * 0.6662 / TAU + if left { 0.5 } else { 0.0 };
            for puff in 0..2 {
                let f = frac(phase + puff as f32 * 0.5);
                let n = (phase + puff as f32 * 0.5).floor() as i32;
                for k in 0..6 {
                    let key = n.wrapping_mul(9).wrapping_add(k);
                    let ang = (hash(key, 3 + puff) - 0.5) * 2.4;
                    let out1 = (1.2 + 2.8 * hash(key, 4)) * ease(f);
                    let h = (0.4 + 0.6 * hash(key, 5)) * 0.8 * (1.0 - f) * mv;
                    let up = (1.5 + 3.5 * hash(key, 6)) * f * (1.6 - f);
                    cube(out, ang.sin() * (1.2 + out1), 11.6 - up, 1.6 + ang.cos() * out1, h, h, h, f * 5.0 + k as f32, f * 4.0, mix(a, b, hash(k, 7)), mv * (1.0 - f * f));
                }
            }
            for i in 0..3 {
                let f = frac(time * 0.45 + i as f32 / 3.0);
                let ang = i as f32 * 2.1 + time * 0.6;
                let h = 0.26 * (f * std::f32::consts::PI).sin() * (1.0 - mv);
                cube(out, 2.9 * ang.cos(), 11.4 - 2.6 * f, 2.9 * ang.sin(), h, h, h, time + i as f32, time * 0.7, mix(a, b, i as f32 / 2.0), 1.0 - mv);
            }
        }
        "anklet" => {
            for i in 0..8 {
                let ang = side * (time * 1.3 + swing * 0.35) + i as f32 * TAU / 8.0;
                let y = 10.1 + 0.45 * (time * 2.2 + i as f32 * TAU / 4.0).sin();
                cube(out, 3.2 * ang.cos(), y, 3.2 * ang.sin(), 0.36, if i % 2 == 0 { 0.62 } else { 0.4 }, 0.36, -ang + TAU / 8.0, 0.0, mix(a, b, (i % 2) as f32), 1.0);
            }
        }
        _ => {
            let beat = 0.35 * (time * (3.5 + 5.0 * mv)).sin() + 0.15;
            for k in 0..3 {
                let kf = k as f32;
                let len = 2.3 - 0.45 * kf;
                let lift = 0.45 + 0.42 * kf + beat * (0.6 + 0.3 * kf);
                let cz = 1.1 + lift.cos() * len;
                let cy = 10.2 + 0.25 * kf - lift.sin() * len;
                cube(out, side * -(2.5 + 0.3 * kf), cy, cz, 0.2, 0.42 - 0.05 * kf, len, side * -(0.25 + 0.12 * kf), lift, mix(a, b, kf / 2.0), 1.0);
            }
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn face(out: &dyn Out, x: f32, y: f32, z: f32, n: [f32; 3], u: [f32; 3], v: [f32; 3], rgb: i32, alpha: f32) {
    let len = (n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).sqrt();
    if len < 1e-5 {
        return;
    }
    // y runs down here: a side facing -y faces up
    let light = (0.72 - 0.28 * n[1] / len + 0.12 * n[0] / len).clamp(0.45, 1.0);
    let (cx, cy, cz) = (x + n[0], y + n[1], z + n[2]);
    let s = 1.0 / 16.0;
    let q = [
        (cx - u[0] + v[0]) * s, (cy - u[1] + v[1]) * s, (cz - u[2] + v[2]) * s,
        (cx - u[0] - v[0]) * s, (cy - u[1] - v[1]) * s, (cz - u[2] - v[2]) * s,
        (cx + u[0] - v[0]) * s, (cy + u[1] - v[1]) * s, (cz + u[2] - v[2]) * s,
        (cx + u[0] + v[0]) * s, (cy + u[1] + v[1]) * s, (cz + u[2] + v[2]) * s,
    ];
    out.quad(Arr::of(q.to_vec()), aura::cell(BLOCK) | ONE_SIDED, mix(0x000000, rgb, light), alpha);
}

/// A box of half sizes hx, hy, hz turned by `yaw` about the limb's length and tipped by `tilt`.
#[allow(clippy::too_many_arguments)]
fn cube(out: &dyn Out, x: f32, y: f32, z: f32, hx: f32, hy: f32, hz: f32, yaw: f32, tilt: f32, rgb: i32, alpha: f32) {
    if alpha <= 0.02 || hx <= 0.01 || hy <= 0.01 || hz <= 0.01 {
        return;
    }
    let (cy, sy, ct, st) = (yaw.cos(), yaw.sin(), tilt.cos(), tilt.sin());
    let a = [cy * hx, 0.0, -sy * hx];
    let b = [sy * st * hy, ct * hy, cy * st * hy];
    let c = [sy * ct * hz, -st * hz, cy * ct * hz];
    let neg = |v: [f32; 3]| [-v[0], -v[1], -v[2]];
    face(out, x, y, z, c, a, b, rgb, alpha);
    face(out, x, y, z, a, neg(c), b, rgb, alpha);
    face(out, x, y, z, neg(c), neg(a), b, rgb, alpha);
    face(out, x, y, z, neg(a), c, b, rgb, alpha);
    face(out, x, y, z, b, a, neg(c), rgb, alpha);
    face(out, x, y, z, neg(b), a, c, rgb, alpha);
}

fn frac(v: f32) -> f32 {
    v - v.floor()
}

fn ease(x: f32) -> f32 {
    1.0 - (1.0 - x) * (1.0 - x)
}

fn hash(i: i32, salt: i32) -> f32 {
    let mut h = (i.wrapping_mul(0x27d4eb2d) as u32).wrapping_add((salt.wrapping_mul(0x165667b1)) as u32);
    h ^= h >> 15;
    h = h.wrapping_mul(0x85ebca6b);
    h ^= h >> 13;
    (h & 0xFFFFFF) as f32 / 0x1000000 as f32
}

fn mix(a: i32, b: i32, t: f32) -> i32 {
    let t = t.clamp(0.0, 1.0);
    let ch = |sh: i32| (((a >> sh) & 255) as f32 * (1.0 - t) + ((b >> sh) & 255) as f32 * t).round() as i32;
    ch(16) << 16 | ch(8) << 8 | ch(0)
}
