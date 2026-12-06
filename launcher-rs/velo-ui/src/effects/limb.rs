//! `cosmetics/aura/LimbEffects`: the hand and foot effects (bodywear `wear_fx_<id>`), ported by hand - pixel-art flames,
//! ice, lightning, void fire and wind built from upright cards in a limb's own space (skin pixels from the limb's middle
//! line, x to the side, y DOWN from the shoulder / hip pivot) and handed to [`Out::quad`] in blocks (pixels / 16),
//! textured with the 16 x 16 sprites of the aura atlas. Keep it in step with the Java file: same cards, same numbers.

use super::aura::{self, BLOCK, PIXEL_SHAPES};
use super::java::{Arr, Out};

pub const HANDS: [&str; 3] = ["flamegloves", "frostgloves", "voltgloves"];
pub const FEET: [&str; 3] = ["flameboots", "voidboots", "galeboots"];

const TAU: f32 = std::f32::consts::TAU;
const PX: f32 = 1.0 / 16.0;

// The sprites (atlas sub-cells 21..52, see tools/cosmetics/limb_fx_art.py).
const FIRE: i32 = PIXEL_SHAPES + 21; // 4 layers x 4 frames
const SPIKE: i32 = PIXEL_SHAPES + 37; // 3 shapes
const SPIKE_HI: i32 = PIXEL_SHAPES + 40;
const SNOWFLAKE: i32 = PIXEL_SHAPES + 41;
const BOLT: i32 = PIXEL_SHAPES + 42; // 3 shapes
const BOLT_CORE: i32 = PIXEL_SHAPES + 45;
const PUFF: i32 = PIXEL_SHAPES + 48; // 2 shapes
const LEAF: i32 = PIXEL_SHAPES + 50;
const SWIRL: i32 = PIXEL_SHAPES + 51;
const SWOOSH: i32 = PIXEL_SHAPES + 52;

type V3 = [f32; 3];

/// The effect id of a bodywear id ("fx_flamegloves" -> "flamegloves"), or None for ordinary bodywear.
pub fn effect(wear_id: &str) -> Option<&'static str> {
    let id = wear_id.strip_prefix("fx_")?;
    HANDS.iter().chain(FEET.iter()).find(|e| **e == id).copied()
}

pub fn is_hand(id: &str) -> bool {
    HANDS.contains(&id)
}

/// An effect's own main colour (catalog accents).
pub fn accent(id: &str) -> i32 {
    match id {
        "flamegloves" | "flameboots" => 0xFF7A14,
        "frostgloves" => 0x8FDCFF,
        "voltgloves" => 0x62B6FF,
        "voidboots" => 0x8E4BFF,
        _ => 0x5CE070,
    }
}

/// Draws effect `id` on one limb with a wide limb, world up = the limb's up, full detail.
pub fn draw(id: &str, left: bool, time: f32, swing: f32, amount: f32, rgb: i32, out: &dyn Out) {
    draw_with(id, left, time, swing, amount, rgb, 2.0, [0.0, -1.0, 0.0], 1.0, out);
}

/// Draws effect `id` on one limb (`left`: the left limb; `time` seconds; `swing` the walk cycle; `amount` how much the
/// wearer walks, 0..1; `rgb` a picked colour or -1 for the effect's own; `half` half the limb's width in pixels; `up` the
/// world's up in the limb's space; `detail` 1 = everything, less for far away wearers).
#[allow(clippy::too_many_arguments)]
pub fn draw_with(id: &str, left: bool, time: f32, swing: f32, amount: f32, rgb: i32, half: f32, up: V3, detail: f32, out: &dyn Out) {
    let len = (up[0] * up[0] + up[1] * up[1] + up[2] * up[2]).sqrt();
    let u: V3 = if len < 1e-3 { [0.0, -1.0, 0.0] } else { [up[0] / len, up[1] / len, up[2] / len] };
    let mv = amount.clamp(0.0, 1.0);
    match id {
        "flamegloves" => fire(out, false, left, time, 0.0, half, u, detail, &fire_palette(rgb), 1.3, 1.2, 8, true),
        "flameboots" => fire(out, true, left, time, mv, half, u, detail, &fire_palette(rgb), 1.12, 1.0, 8, true),
        "frostgloves" => frost(out, left, time, half, u, detail, rgb),
        "voltgloves" => volt(out, left, time, half, u, detail, rgb),
        "voidboots" => void_flames(out, left, time, mv, half, u, detail, rgb),
        _ => gale(out, left, time, swing, mv, half, u, detail, rgb),
    }
}

// ---- flames ----

/// Dark rim, body, bright inside, white core: a fire's own colours, or one hue shaded for a picked colour.
fn fire_palette(rgb: i32) -> [i32; 4] {
    if rgb < 0 {
        return [0xD1300F, 0xFF7A14, 0xFFC22E, 0xFFF6C0];
    }
    [mix(rgb, 0x000000, 0.42), rgb, mix(rgb, 0xFFFFFF, 0.5), mix(rgb, 0xFFFFFF, 0.86)]
}

/// A ring of flame tongues wrapped round the limb's end, licking upwards, with sparks rising off them.
#[allow(clippy::too_many_arguments)]
fn fire(out: &dyn Out, feet: bool, left: bool, time: f32, mv: f32, half: f32, u: V3, detail: f32, pal: &[i32; 4], scale: f32, tall: f32, count: i32, sparks: bool) {
    let tongues = if detail >= 0.75 { count } else if detail >= 0.4 { count - 2 } else { count - 3 };
    let layers = if detail >= 0.4 { 4 } else { 3 };
    let yb = if feet { 11.9 } else { 10.4 };
    let ring = half + 0.55;
    let size = (if feet { 6.6 } else { 5.4 }) * scale;
    let salt = if left { 41 } else { 7 };
    if detail >= 0.75 {
        // a soft glow behind the flames, breathing
        let glow_size = size * 3.0;
        let (cx, cy, cz) = (u[0] * size * 0.5, yb + u[1] * size * 0.5, u[2] * size * 0.5);
        let alpha = 0.6 + 0.1 * (time * 9.0 + salt as f32).sin() + 0.07 * (time * 5.3).sin();
        for axis in [[1.0, 0.0, 0.0], [0.0, 0.0, 1.0]] {
            let t = across(u, axis);
            card(out, [cx - u[0] * glow_size / 2.0, cy - u[1] * glow_size / 2.0, cz - u[2] * glow_size / 2.0], u, t, glow_size, glow_size, [0.0; 3], false, 0, pal[1], alpha);
        }
    }
    for k in 0..tongues {
        let h0 = hash(k, salt);
        let h1 = hash(k, salt + 1);
        let h2 = hash(k, salt + 2);
        let a = (k as f32 + 0.5 + 0.22 * (h0 - 0.5)) * TAU / tongues as f32 + if feet { 0.3 } else { 0.0 };
        let (cs, sn) = (a.cos(), a.sin());
        let m = cs.abs().max(sn.abs());
        let ph = h1 * TAU;
        let grow = 0.86 + 0.2 * noise(time * (2.6 + h2 * 1.5) + k as f32 * 3.1, salt) + 0.06 * (time * 11.0 + ph).sin();
        let h = size * tall * (1.0 + 0.3 * h0) * grow * if feet { 1.0 + 0.4 * mv } else { 1.0 };
        let w = size * (0.95 + 0.3 * h2) / (0.6 + 0.4 * tall);
        let lat = (0.9 + 0.7 * h2) * (time * (1.9 + 1.4 * h0) + ph).sin();
        let push = 0.25 + 0.5 * (time * 1.6 + ph * 2.0).sin();
        let t = across(u, [-sn, 0.0, cs]);
        let back = if feet { mv * 1.8 } else { 0.0 };
        let sway = [t[0] * lat + cs * push, t[1] * lat, t[2] * lat + sn * push + back];
        // the picture changes a few times a second, on its own beat for every tongue
        let step = (time * (6.2 + 2.4 * h1) + h0 * 9.0).floor() as i32;
        let frame = ((hash(step.wrapping_mul(5).wrapping_add(k), salt + 3) * 4.0) as i32) & 3;
        let mirror = hash(step.wrapping_mul(7).wrapping_add(k), salt + 4) < 0.5;
        for l in 0..layers {
            card(out, [cs * ring / m, yb, sn * ring / m], u, t, w, h, sway, mirror, aura::cell(FIRE + l * 4 + frame), pal[l as usize], if l == 0 { 0.95 } else { 1.0 });
        }
    }
    let embers = if !sparks { 0 } else if detail >= 0.75 { 8 } else if detail >= 0.4 { 3 } else { 0 };
    let block = aura::cell(aura::PIXEL);
    for e in 0..embers {
        let life = 0.8 + 0.8 * hash(e, salt + 5);
        let cyc = time / life + hash(e, salt + 6) * 7.0;
        let n = cyc.floor() as i32;
        let tau = cyc - n as f32;
        let seed = n.wrapping_mul(13).wrapping_add(e);
        let ang = hash(seed, 1) * TAU;
        let r0 = ring * (0.5 + 0.5 * hash(seed, 2));
        let rise = 1.5 + 10.0 * tau.powf(0.85) * (1.0 + 0.35 * mv);
        let drift = (tau * 5.0 + seed as f32).sin() * 0.9 * tau;
        let px = ang.cos() * r0 + drift;
        let pz = ang.sin() * r0 + if feet { mv * 1.5 * tau } else { 0.0 };
        let alpha = if tau < 0.06 { tau / 0.06 } else { (1.0 - tau).powf(0.6) };
        let col = if tau < 0.33 { pal[3] } else if tau < 0.66 { pal[2] } else { pal[1] };
        dot(out, [px + u[0] * rise, yb + u[1] * rise, pz + u[2] * rise], 0.5 * (1.0 - 0.5 * tau) + 0.2, block, col, alpha);
    }
}

// ---- ice ----

fn frost(out: &dyn Out, left: bool, time: f32, half: f32, u: V3, detail: f32, rgb: i32) {
    let body = if rgb < 0 { 0xBFE9FF } else { mix(rgb, 0xFFFFFF, 0.35) };
    let hi = mix(body, 0xFFFFFF, 0.7);
    let mist = mix(body, 0x70C8FF, 0.35);
    let ring = half + 0.45;
    let salt = if left { 53 } else { 11 };
    if detail >= 0.75 {
        glow(out, [0.0, 7.5, 0.0], 14.0, u, mix(body, 0x40A8FF, 0.4), 0.45 + 0.07 * (time * 2.0 + salt as f32).sin());
    }
    // three tiers of crystals: a crown up the wrist, a second row of smaller ones between them lower down, icicles hanging off the fist
    for pass in 0..3 {
        let down = pass == 2;
        let count = match pass {
            0 => if detail >= 0.75 { 8 } else if detail >= 0.4 { 6 } else { 5 },
            1 => if detail >= 0.75 { 8 } else if detail >= 0.4 { 4 } else { 0 },
            _ => if detail >= 0.4 { 5 } else { 0 },
        };
        for k in 0..count {
            let h0 = hash(k + pass * 20, salt);
            let h1 = hash(k + pass * 20, salt + 1);
            let a = (k as f32 + 0.5 + 0.3 * (h0 - 0.5) + if pass == 1 { 0.5 } else { 0.0 }) * TAU / count as f32;
            let (cs, sn) = (a.cos(), a.sin());
            let tilt = (if down { 0.42 } else if pass == 1 { 0.5 } else { 0.34 }) + 0.07 * (time * 1.3 + h1 * TAU).sin();
            let size = (if down { 4.0 } else if pass == 1 { 3.2 } else { 5.2 }) * (0.8 + 0.5 * h0) * (0.94 + 0.06 * (time * 1.4 + h1 * TAU).sin());
            // the spike leans out of the limb: its up is the limb's up (or down) tipped away along the radius
            let su = if down { -1.0 } else { 1.0 };
            let d = [su * u[0] * tilt.cos() + cs * tilt.sin(), su * u[1] * tilt.cos(), su * u[2] * tilt.cos() + sn * tilt.sin()];
            let t = across(d, [-sn, 0.0, cs]);
            let by = if down { 10.2 } else if pass == 1 { 8.4 + 0.4 * h1 } else { 6.2 + 0.8 * h1 };
            let glint = (((time * 2.1 + h1 * TAU * 3.0).sin() - 0.85).max(0.0) * 24.0) as i32;
            let tone = mix(body, 0xFFFFFF, glint as f32 / 4.0);
            let w = size * 0.8;
            card(out, [cs * ring, by, sn * ring], d, t, w, size, [0.0; 3], h0 < 0.5, aura::cell(SPIKE + (k + pass) % 3), tone, 1.0);
            if !down {
                card(out, [cs * ring, by, sn * ring], d, t, w, size, [0.0; 3], h0 < 0.5, aura::cell(SPIKE_HI), hi, 0.9);
            }
        }
    }
    let puffs = if detail >= 0.75 { 6 } else if detail >= 0.4 { 3 } else { 0 };
    for m in 0..puffs {
        let life = 1.6 + 1.0 * hash(m, salt + 7);
        let cyc = time / life + hash(m, salt + 8) * 5.0;
        let n = cyc.floor() as i32;
        let tau = cyc - n as f32;
        let seed = n.wrapping_mul(11).wrapping_add(m);
        let ang = hash(seed, 3) * TAU;
        let r = ring + 0.3 + 2.6 * tau;
        let sink = 0.5 + 4.5 * tau;
        let alpha = 0.42 * (std::f32::consts::PI * tau).sin();
        dot(out, [ang.cos() * r - u[0] * sink, 9.5 - u[1] * sink, ang.sin() * r - u[2] * sink], 1.3 + 2.0 * tau, aura::cell(PUFF + (seed & 1)), mist, alpha);
    }
    if detail >= 0.4 {
        for s in 0..3 {
            let sf = s as f32;
            let tw = 0.5 + 0.5 * (time * (2.6 + sf * 0.7) + sf * 2.1 + salt as f32).sin();
            let ang = time * 0.5 * if left { -1.0 } else { 1.0 } + sf * TAU / 3.0;
            let r = ring + 1.4 + 0.5 * sf;
            dot(out, [ang.cos() * r, 6.5 + 1.6 * sf + 0.5 * (time * 1.3 + sf).sin(), ang.sin() * r], 0.8 + 0.6 * tw, aura::cell(SNOWFLAKE), 0xFFFFFF, tw * tw);
        }
    }
}

// ---- lightning ----

fn volt(out: &dyn Out, left: bool, time: f32, half: f32, u: V3, detail: f32, rgb: i32) {
    let glow_col = if rgb < 0 { 0x62B6FF } else { rgb };
    let core = mix(glow_col, 0xFFFFFF, 0.88);
    let mid = mix(glow_col, 0xFFFFFF, 0.45);
    let ring = half + 0.45;
    let salt = if left { 61 } else { 19 };
    let flick = 0.5 + 0.5 * hash((time * 24.0).floor() as i32, salt);
    if detail >= 0.75 {
        glow(out, [0.0, 8.0, 0.0], 15.0, u, glow_col, 0.28 + 0.24 * flick);
    }
    // short arcs crawling over the fist and long ones thrown clear of it, each thrown anew several times a second
    let crawl = if detail >= 0.75 { 8 } else if detail >= 0.4 { 5 } else { 2 };
    let far = if detail >= 0.75 { 3 } else if detail >= 0.4 { 2 } else { 1 };
    for b in 0..crawl + far {
        let longer = b >= crawl;
        let frame = (time * if longer { 9.5 } else { 13.0 } + b as f32 * 0.37).floor() as i32;
        if hash(frame, salt + 10 + b) < if longer { 0.25 } else { 0.15 } {
            continue;
        }
        let ang = hash(frame, salt + 20 + b) * TAU;
        let elev = if longer { (hash(frame, salt + 30 + b) - 0.35) * 1.5 } else { (hash(frame, salt + 30 + b) - 0.5) * 3.0 };
        let (cs, sn) = (ang.cos(), ang.sin());
        // a long arc leaves the limb; a short one runs along its surface, up or down
        let oc = if longer { elev.cos() } else { 0.18 };
        let d = [cs * oc + u[0] * elev.sin(), u[1] * elev.sin(), sn * oc + u[2] * elev.sin()];
        let t = across(d, [-sn, 0.0, cs]);
        let len = if longer { 4.4 + 4.4 * hash(frame, salt + 40 + b) } else { 3.2 + 2.8 * hash(frame, salt + 40 + b) };
        let by = if longer { 7.2 + 2.8 * hash(frame, salt + 50 + b) } else { 5.4 + 4.6 * hash(frame, salt + 50 + b) };
        let shape = ((hash(frame, salt + 60 + b) * 3.0) as i32) % 3;
        let mirror = hash(frame, salt + 70 + b) < 0.5;
        let w = len * 0.9;
        let (ox, oz) = (cs * ring, sn * ring);
        card(out, [ox, by, oz], d, t, w, len, [0.0; 3], mirror, aura::cell(BOLT + shape), glow_col, 0.85);
        card(out, [ox, by, oz], d, t, w, len, [0.0; 3], mirror, aura::cell(BOLT_CORE + shape), core, 1.0);
        if longer && detail >= 0.75 {
            dot(out, [ox + d[0] * len, by + d[1] * len, oz + d[2] * len], 1.0, aura::cell(aura::SPARKLE), mid, 0.95);
        }
    }
    if detail >= 0.75 {
        // static: glints popping round the fist
        let step = (time * 12.0).floor() as i32;
        for i in 0..5 {
            if hash(step, salt + 100 + i) < 0.4 {
                continue;
            }
            let ang = hash(step, salt + 80 + i) * TAU;
            let r = ring + 0.4 + 2.0 * hash(step, salt + 90 + i);
            dot(out, [ang.cos() * r, 5.5 + 4.5 * hash(step, salt + 110 + i), ang.sin() * r], 0.55, aura::cell(aura::PSPARK), if i % 2 == 0 { core } else { mid }, 1.0);
        }
    }
}

// ---- void flames ----

/// Dark flames with a glowing rim, taller and thinner than a fire's, over a vortex turning on the ground, shedding violet sparks.
#[allow(clippy::too_many_arguments)]
fn void_flames(out: &dyn Out, left: bool, time: f32, mv: f32, half: f32, u: V3, detail: f32, rgb: i32) {
    let rim = if rgb < 0 { 0xB45BFF } else { mix(rgb, 0xFFFFFF, 0.12) };
    let pal = if rgb < 0 { [rim, 0x5A1FB0, 0x120628, 0x3A1580] } else { [rim, mix(rgb, 0x000000, 0.5), mix(rgb, 0x000000, 0.9), mix(rgb, 0x000000, 0.7)] };
    let spin = if left { -1.0 } else { 1.0 } * time;
    if detail >= 0.4 {
        flat(out, [0.0, 11.92, 0.0], 11.0, spin * 1.6, aura::cell(SWIRL), rim, 0.85);
        flat(out, [0.0, 11.9, 0.0], 7.4, -spin * 2.3, aura::cell(SWIRL), mix(rim, 0xFFFFFF, 0.4), 0.65);
    }
    fire(out, true, left, time + 3.7, mv, half, u, detail, &pal, 0.95, 1.45, 6, false);
    let sparks = if detail >= 0.75 { 7 } else if detail >= 0.4 { 3 } else { 0 };
    let spark = mix(rim, 0xFFFFFF, 0.5);
    let salt = if left { 71 } else { 29 };
    for e in 0..sparks {
        let life = 0.9 + 0.9 * hash(e, salt + 6);
        let cyc = time / life + hash(e, salt + 7) * 7.0;
        let n = cyc.floor() as i32;
        let tau = cyc - n as f32;
        let seed = n.wrapping_mul(13).wrapping_add(e);
        let ang = hash(seed, 8) * TAU + tau * 2.0 * if left { -1.0 } else { 1.0 };
        let r = half + 0.7 + 0.9 * hash(seed, 9);
        let rise = 1.0 + 10.0 * tau;
        let alpha = if tau < 0.08 { tau / 0.08 } else { 1.0 - tau };
        dot(out, [ang.cos() * r + u[0] * rise, 11.5 + u[1] * rise, ang.sin() * r + u[2] * rise + mv * 1.5 * tau], 0.5, aura::cell(aura::PSPARK), spark, alpha);
    }
}

// ---- wind and leaves ----

/// Streaks of wind spiralling up the leg with leaves caught in them, a ring of wind on the ground.
#[allow(clippy::too_many_arguments)]
fn gale(out: &dyn Out, left: bool, time: f32, swing: f32, mv: f32, half: f32, u: V3, detail: f32, rgb: i32) {
    let leaf = if rgb < 0 { 0x5CE070 } else { rgb };
    let wind = if rgb < 0 { 0xE8FFF0 } else { mix(rgb, 0xFFFFFF, 0.75) };
    let ring = half + 0.7;
    let side: f32 = if left { -1.0 } else { 1.0 };
    let salt = if left { 83 } else { 37 };
    let turn = side * (time * 2.4 + swing * 0.5);
    let _ = mv;
    // streaks of wind spiralling up the leg, a ring of wind on the ground
    flat(out, [0.0, 11.85, 0.0], 11.0, turn * 0.8, aura::cell(SWIRL), wind, 0.8);
    let streaks = if detail >= 0.75 { 12 } else if detail >= 0.4 { 7 } else { 3 };
    for k in 0..streaks {
        let h0 = hash(k, salt);
        let cyc = time / (1.5 + 0.7 * h0) + k as f32 / streaks as f32;
        let tau = cyc - cyc.floor();
        let ang = turn * (1.0 + 0.3 * h0) + k as f32 * TAU / streaks as f32 + tau * 2.4 * side;
        let (cs, sn) = (ang.cos(), ang.sin());
        let t = across(u, [-sn, 0.0, cs]);
        let size = 3.8 + 1.4 * h0;
        let rise = 0.4 + 8.4 * tau;
        card(
            out,
            [cs * ring - t[0] * size * 0.5 * side, 11.6 + u[1] * rise, sn * ring - t[2] * size * 0.5 * side + u[2] * rise],
            u,
            t,
            size,
            size * 0.75,
            [0.0; 3],
            side < 0.0,
            aura::cell(SWOOSH),
            wind,
            0.85 * (std::f32::consts::PI * tau).sin(),
        );
    }
    let leaves = if detail >= 0.75 { 11 } else if detail >= 0.4 { 6 } else { 2 };
    for k in 0..leaves {
        let h0 = hash(k, salt + 9);
        let life = 2.2 + 1.2 * h0;
        let cyc = time / life + k as f32 / leaves as f32;
        let tau = cyc - cyc.floor();
        let ang = turn * (1.1 + 0.4 * h0) + k as f32 * TAU / leaves as f32 + tau * 3.0 * side;
        let r = ring + 0.9 * (tau * 7.0 + k as f32).sin() + 0.5;
        let rise = 0.8 + 9.5 * tau;
        let fade = (std::f32::consts::PI * (tau * 1.1).min(1.0)).sin();
        let spin_a = time * (2.2 + 1.5 * h0) + k as f32 * 2.1;
        let (cs, sn) = (ang.cos(), ang.sin());
        // a card facing along the radius whose up turns round as the leaf tumbles
        let (cu, su) = (spin_a.cos(), spin_a.sin());
        let t = across(u, [-sn, 0.0, cs]);
        let l = [u[0] * cu + t[0] * su, u[1] * cu + t[1] * su, u[2] * cu + t[2] * su];
        let m = [t[0] * cu - u[0] * su, t[1] * cu - u[1] * su, t[2] * cu - u[2] * su];
        let size = 2.8 * (0.85 + 0.3 * h0);
        let tone = mix(leaf, 0x000000, 0.25 * hash(k, salt + 4));
        card(
            out,
            [cs * r - l[0] * size / 2.0, 11.6 + u[1] * rise - l[1] * size / 2.0, sn * r + u[2] * rise - l[2] * size / 2.0],
            l,
            m,
            size,
            size,
            [0.0; 3],
            false,
            aura::cell(LEAF),
            tone,
            fade,
        );
    }
    if detail >= 0.75 {
        for d in 0..5 {
            let tau = frac(time * 0.8 + d as f32 * 0.2);
            let ang = -turn * 1.7 + d as f32 * TAU / 5.0;
            dot(
                out,
                [ang.cos() * (ring + 0.4), 11.4 + u[1] * 8.0 * tau, ang.sin() * (ring + 0.4) + u[2] * 8.0 * tau],
                0.4,
                aura::cell(aura::PSPARK),
                wind,
                (1.0 - tau) * 0.9,
            );
        }
    }
}

// ---- building blocks (pixels, y down) ----

/// The unit vector across a card that stands on `u`: `a` made square to it.
fn across(u: V3, a: V3) -> V3 {
    let d = a[0] * u[0] + a[1] * u[1] + a[2] * u[2];
    let (x, y, z) = (a[0] - d * u[0], a[1] - d * u[1], a[2] - d * u[2]);
    let l = (x * x + y * y + z * z).sqrt();
    if l < 1e-4 {
        return [1.0, 0.0, 0.0];
    }
    [x / l, y / l, z / l]
}

/// A card of `w` x `h` pixels standing on `b`, rising along the unit vector `u` and spreading along the unit vector `a`, its
/// top moved by `s` (sway), showing `cell`, optionally mirrored.
#[allow(clippy::too_many_arguments)]
fn card(out: &dyn Out, b: V3, u: V3, a: V3, w: f32, h: f32, s: V3, mirror: bool, cell: i32, rgb: i32, alpha: f32) {
    if alpha <= 0.02 || w <= 0.01 || h <= 0.01 {
        return;
    }
    let hw = if mirror { -w } else { w } / 2.0;
    let q: [f32; 12] = [
        (b[0] + u[0] * h - a[0] * hw + s[0]) * PX, (b[1] + u[1] * h - a[1] * hw + s[1]) * PX, (b[2] + u[2] * h - a[2] * hw + s[2]) * PX,
        (b[0] - a[0] * hw) * PX, (b[1] - a[1] * hw) * PX, (b[2] - a[2] * hw) * PX,
        (b[0] + a[0] * hw) * PX, (b[1] + a[1] * hw) * PX, (b[2] + a[2] * hw) * PX,
        (b[0] + u[0] * h + a[0] * hw + s[0]) * PX, (b[1] + u[1] * h + a[1] * hw + s[1]) * PX, (b[2] + u[2] * h + a[2] * hw + s[2]) * PX,
    ];
    out.quad(Arr::of(q.to_vec()), cell, rgb, alpha);
}

/// A square sprite of half size `r` centred on a point, as two crossed upright quads (it reads from every side).
fn dot(out: &dyn Out, p: V3, r: f32, cell: i32, rgb: i32, alpha: f32) {
    if alpha <= 0.02 || r <= 0.01 {
        return;
    }
    let (x, y, z) = (p[0], p[1], p[2]);
    let q: [f32; 12] = [(x - r) * PX, (y - r) * PX, z * PX, (x - r) * PX, (y + r) * PX, z * PX, (x + r) * PX, (y + r) * PX, z * PX, (x + r) * PX, (y - r) * PX, z * PX];
    out.quad(Arr::of(q.to_vec()), cell, rgb, alpha);
    let q: [f32; 12] = [x * PX, (y - r) * PX, (z - r) * PX, x * PX, (y + r) * PX, (z - r) * PX, x * PX, (y + r) * PX, (z + r) * PX, x * PX, (y - r) * PX, (z + r) * PX];
    out.quad(Arr::of(q.to_vec()), cell, rgb, alpha);
}

/// A soft glow as two crossed cards, `size` pixels, centred on a point.
fn glow(out: &dyn Out, p: V3, size: f32, u: V3, rgb: i32, alpha: f32) {
    let b = [p[0] - u[0] * size / 2.0, p[1] - u[1] * size / 2.0, p[2] - u[2] * size / 2.0];
    for axis in [[1.0, 0.0, 0.0], [0.0, 0.0, 1.0]] {
        card(out, b, u, across(u, axis), size, size, [0.0; 3], false, 0, rgb, alpha);
    }
}

/// A sprite lying flat (square to y) turned by `rot`, `size` pixels across.
fn flat(out: &dyn Out, p: V3, size: f32, rot: f32, cell: i32, rgb: i32, alpha: f32) {
    if alpha <= 0.02 {
        return;
    }
    let h = size / 2.0;
    let (cr, sr) = (rot.cos() * h, rot.sin() * h);
    let (x, y, z) = (p[0], p[1], p[2]);
    // the sprite's top towards -z, turned by rot
    let q: [f32; 12] = [
        (x - cr - sr) * PX, y * PX, (z + sr - cr) * PX,
        (x - cr + sr) * PX, y * PX, (z - sr - cr) * PX,
        (x + cr + sr) * PX, y * PX, (z - sr + cr) * PX,
        (x + cr - sr) * PX, y * PX, (z + sr + cr) * PX,
    ];
    out.quad(Arr::of(q.to_vec()), cell, rgb, alpha);
}

// ---- maths ----

fn frac(v: f32) -> f32 {
    v - v.floor()
}

fn hash(i: i32, salt: i32) -> f32 {
    let mut h = (i.wrapping_mul(0x27d4eb2d) as u32).wrapping_add((salt.wrapping_mul(0x165667b1)) as u32);
    h ^= h >> 15;
    h = h.wrapping_mul(0x85ebca6b);
    h ^= h >> 13;
    (h & 0xFFFFFF) as f32 / 0x1000000 as f32
}

/// Smooth value noise in 0..1: the hash at whole numbers, eased between them.
fn noise(x: f32, salt: i32) -> f32 {
    let i = x.floor() as i32;
    let mut f = x - i as f32;
    f = f * f * (3.0 - 2.0 * f);
    hash(i, salt) * (1.0 - f) + hash(i.wrapping_add(1), salt) * f
}

fn mix(a: i32, b: i32, t: f32) -> i32 {
    let t = t.clamp(0.0, 1.0);
    let ch = |sh: i32| (((a >> sh) & 255) as f32 * (1.0 - t) + ((b >> sh) & 255) as f32 * t).round() as i32;
    ch(16) << 16 | ch(8) << 8 | ch(0)
}
