//! Mirrors `BossArt`: pixel art for the three bosses, painted part by part (bodies, weapons, arms, hands) so they can
//! still swing, slam and flicker between phases. Cached per frame.

use crate::mob_art::Painter;
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_canvas::Image;

thread_local! {
    static CACHE: RefCell<HashMap<String, Rc<Image>>> = RefCell::new(HashMap::new());
}

pub fn clear() {
    CACHE.with(|c| c.borrow_mut().clear());
}

pub fn get(part: &str, frame: i32, white: bool) -> Rc<Image> {
    let key = format!("{part}{frame}{white}");
    if let Some(i) = CACHE.with(|c| c.borrow().get(&key).cloned()) {
        return i;
    }
    let p = match part {
        "warden" => warden(frame % 10, frame >= 10),
        "warden_sword" => warden_sword(),
        "golem" => golem(frame % 10, frame >= 10),
        "golem_arm" => golem_arm(),
        "herald" => herald(frame % 10, frame >= 10),
        _ => herald_hand(),
    };
    let image = Rc::new(if white { p.white() } else { p.image() });
    CACHE.with(|c| c.borrow_mut().insert(key, image.clone()));
    image
}

const STEEL: [u32; 4] = [0xFF221E28, 0xFF423C4A, 0xFF6E6678, 0xFFB0A8BA];
const DARK_STEEL: [u32; 4] = [0xFF141218, 0xFF26222C, 0xFF3A3542, 0xFF5A5466];
const CRIMSON: [u32; 4] = [0xFF2E080C, 0xFF5A0E18, 0xFF8E1A26, 0xFFC42E3A];
const BONE: [u32; 4] = [0xFF6E6656, 0xFF9A8E78, 0xFFCFC4AE, 0xFFF4EBDA];
const ROCK: [u32; 4] = [0xFF221A1C, 0xFF3E302E, 0xFF5E4A42, 0xFF8A725E];
const LAVA: [u32; 4] = [0xFF8A2A0A, 0xFFE0501E, 0xFFFFA040, 0xFFFFE6A0];
const ROBE: [u32; 4] = [0xFF0C0618, 0xFF1C1034, 0xFF2E1A54, 0xFF4A2E80];
const TRIM: [u32; 4] = [0xFF5B3BA8, 0xFF8A5AE0, 0xFFC9A8FF, 0xFFF0E6FF];
const GOLD: [u32; 4] = [0xFF6A4A10, 0xFFA87A20, 0xFFE0B040, 0xFFFFE8A0];

// ------------------------------------------------------------------ Crypt Warden

/// 0 idle, 1-2 walking, 3 crouched (wind-up).
fn warden(frame: i32, rage: bool) -> Painter {
    let mut p = Painter::new(44, 74);
    let crouch = if frame == 3 { 3 } else { 0 };
    let step = if frame == 1 { 2 } else if frame == 2 { -2 } else { 0 };
    // tattered cape behind
    for y in 18 + crouch..66 {
        let w = 9 + (y - 18) / 6;
        for x in 22 - w..=22 + w {
            if y > 60 && ((x * 7 + y * 3) % 5 == 0) {
                continue; // ragged hem
            }
            let t = (x - (22 - w)) as f64 / (2 * w) as f64;
            p.px(x, y, CRIMSON[if t < 0.25 { 2 } else if t < 0.7 { 1 } else { 0 }]);
        }
    }
    // legs: greaves with knee plates and heavy sabatons
    p.limb(14 + step, 50, 6, 20, &STEEL);
    p.limb(24 - step, 50, 6, 20, &STEEL);
    p.blob((17 + step) as f64, 56.0, 3.4, 2.6, &STEEL, 1.0);
    p.blob((27 - step) as f64, 56.0, 3.4, 2.6, &STEEL, 1.0);
    p.rect(12 + step, 69, 9, 4, DARK_STEEL[2]);
    p.rect(12 + step, 69, 9, 1, DARK_STEEL[3]);
    p.rect(23 - step, 69, 9, 4, DARK_STEEL[2]);
    p.rect(23 - step, 69, 9, 1, DARK_STEEL[3]);
    // tabard hanging between the legs
    for y in 46 + crouch..62 {
        for x in 18..27 {
            p.px(x, y, CRIMSON[if x < 20 { 3 } else if x < 24 { 2 } else { 1 }]);
        }
    }
    p.rect(21, 48 + crouch, 3, 10, GOLD[2]);
    // breastplate
    p.blob(22.0, (36 + crouch) as f64, 11.0, 12.0, &STEEL, 1.0);
    p.line(22, 27 + crouch, 22, 46 + crouch, STEEL[0]);
    p.rect(13, 45 + crouch, 19, 3, DARK_STEEL[1]);
    p.rect(19, 44 + crouch, 7, 5, BONE[2]); // skull buckle
    p.px(20, 45 + crouch, BONE[0]);
    p.px(23, 45 + crouch, BONE[0]);
    p.rect(21, 47 + crouch, 3, 1, BONE[0]);
    // pauldrons with spikes
    p.blob(10.0, (28 + crouch) as f64, 7.0, 5.5, &STEEL, 1.0);
    p.blob(34.0, (28 + crouch) as f64, 7.0, 5.5, &STEEL, 1.0);
    for i in 0..3 {
        p.line(6 + i * 3, 24 + crouch, 5 + i * 3, 19 + crouch, BONE[2 + (i % 2) as usize]);
        p.line(32 + i * 3, 24 + crouch, 33 + i * 3, 19 + crouch, BONE[2 + (i % 2) as usize]);
    }
    // great helm with a visor slit and horns
    p.blob(22.0, (17 + crouch) as f64, 8.0, 9.0, &STEEL, 1.0);
    p.rect(15, 18 + crouch, 15, 8, STEEL[2]);
    p.rect(15, 18 + crouch, 1, 8, STEEL[3]);
    p.rect(29, 18 + crouch, 1, 8, STEEL[1]);
    p.rect(16, 18 + crouch, 13, 3, 0xFF0A0608);
    p.rect(21, 21 + crouch, 3, 5, 0xFF0A0608);
    for i in 0..9 {
        p.px(13 - i / 2, 12 + crouch - i, BONE[if i < 5 { 2 } else { 3 }]);
        p.px(14 - i / 2, 12 + crouch - i, BONE[1]);
        p.px(31 + i / 2, 12 + crouch - i, BONE[if i < 5 { 2 } else { 3 }]);
        p.px(30 + i / 2, 12 + crouch - i, BONE[1]);
    }
    if rage {
        // burning hem, red-hot horn tips and spikes, the cape scorched
        for x in 6..39 {
            for y in 58..66 {
                if p.p[(y * p.w + x) as usize] != 0 && ((x * 13 + y * 7) % 6 == 0) {
                    p.px(x, y, LAVA[((x + y) % 3 + 1) as usize]);
                }
            }
        }
        for i in 5..9 {
            p.px(13 - i / 2, 12 + crouch - i, LAVA[2]);
            p.px(31 + i / 2, 12 + crouch - i, LAVA[2]);
        }
        for i in 0..3 {
            p.px(5 + i * 3, 19 + crouch, LAVA[3]);
            p.px(33 + i * 3, 19 + crouch, LAVA[3]);
        }
    }
    p.outline(0xFF060406);
    p
}

fn warden_sword() -> Painter {
    let mut p = Painter::new(12, 46);
    p.limb(5, 0, 3, 9, &DARK_STEEL); // grip
    p.rect(4, 0, 5, 2, GOLD[2]);
    p.rect(0, 9, 13, 3, GOLD[1]); // cross-guard
    p.rect(0, 9, 13, 1, GOLD[3]);
    for y in 12..44 {
        let w = if y > 38 { 44 - y } else { 5 };
        for x in 6 - w / 2..6 - w / 2 + w {
            p.px(x, y, if x == 6 { BONE[1] } else if x < 6 { BONE[3] } else { BONE[2] });
        }
    }
    let mut y = 14;
    while y < 36 {
        p.px(6, y, CRIMSON[3]); // runes down the fuller
        y += 4;
    }
    p.outline(0xFF060406);
    p
}

// ------------------------------------------------------------------ Furnace Golem

fn golem(frame: i32, rage: bool) -> Painter {
    let mut p = Painter::new(56, 84);
    let step = if frame == 1 { 2 } else if frame == 2 { -2 } else { 0 };
    // stumpy legs
    p.blob((18 + step) as f64, 72.0, 8.0, 10.0, &ROCK, 1.0);
    p.blob((38 - step) as f64, 72.0, 8.0, 10.0, &ROCK, 1.0);
    // massive body
    p.blob(28.0, 46.0, 22.0, 24.0, &ROCK, 1.0);
    // molten veins running through the stone
    let veins = [[12, 38, 18, 48], [18, 48, 16, 60], [40, 34, 44, 44], [44, 44, 38, 58], [24, 62, 30, 68], [34, 26, 30, 32]];
    for v in veins {
        p.line(v[0], v[1], v[2], v[3], LAVA[if rage { 2 } else { 1 }]);
        p.line(v[0] + 1, v[1], v[2] + 1, v[3], LAVA[if rage { 3 } else { 2 }]);
    }
    if rage {
        // split open: more cracks, bright magma showing through everywhere
        let more = [[8, 52, 14, 64], [46, 50, 42, 66], [20, 30, 26, 36], [36, 60, 40, 70], [10, 44, 6, 50], [48, 40, 52, 46]];
        for v in more {
            p.line(v[0], v[1], v[2], v[3], LAVA[2]);
            p.line(v[0], v[1] + 1, v[2], v[3] + 1, LAVA[3]);
        }
    }
    // the furnace mouth in its chest (the core glows over it at runtime)
    p.blob(28.0, 44.0, 8.0, 7.0, &[0xFF1A0A06, 0xFF2A1208, 0xFF3A1A0A, 0xFF4A220E], 1.0);
    p.rect(21, 37, 15, 2, DARK_STEEL[2]);
    p.rect(21, 51, 15, 2, DARK_STEEL[2]);
    let mut x = 22;
    while x < 36 {
        p.rect(x, 39, 1, 12, DARK_STEEL[1]); // grate
        x += 3;
    }
    // head sunk between the shoulders
    p.blob(28.0, 18.0, 9.0, 8.0, &ROCK, 1.0);
    p.rect(20, 14, 17, 3, ROCK[0]); // heavy brow
    p.rect(22, 18, 4, 2, LAVA[3]);
    p.rect(31, 18, 4, 2, LAVA[3]);
    p.rect(24, 23, 9, 1, LAVA[if rage { 3 } else { 1 }]);
    if rage {
        p.line(22, 10, 26, 16, LAVA[2]);
        p.line(34, 10, 31, 15, LAVA[2]);
    }
    // shoulder boulders
    p.blob(8.0, 30.0, 8.0, 7.0, &ROCK, 1.0);
    p.blob(48.0, 30.0, 8.0, 7.0, &ROCK, 1.0);
    p.outline(0xFF0A0606);
    p
}

fn golem_arm() -> Painter {
    let mut p = Painter::new(18, 34);
    p.limb(5, 0, 8, 20, &ROCK);
    p.line(8, 4, 9, 16, LAVA[1]);
    p.blob(9.0, 26.0, 8.5, 7.5, &ROCK, 1.0); // fist
    p.line(4, 25, 13, 25, ROCK[0]);
    p.line(4, 28, 13, 28, ROCK[0]);
    p.px(6, 22, LAVA[2]);
    p.outline(0xFF0A0606);
    p
}

// ------------------------------------------------------------------ Void Herald

/// 0/1: the robe's hem ripples.
fn herald(frame: i32, rage: bool) -> Painter {
    let mut p = Painter::new(50, 68);
    let trim: [u32; 4] = if rage { [0xFF8A1218, 0xFFD7262D, 0xFFFF6B70, 0xFFFFD0D4] } else { TRIM };
    // flowing robe widening to a ragged, rippling hem
    for y in 18..64 {
        let half = 6 + (y - 18) * 11 / 46;
        let wave = (y as f64 * 0.4 + frame as f64 * std::f64::consts::PI).sin() * 1.5;
        let from = (25.0 - half as f64 + wave) as i32;
        let to = (25.0 + half as f64 + wave) as i32;
        for x in from..=to {
            if y > 56 && ((x + frame * 2 + y) % 4 == 0) {
                continue;
            }
            let t = (x as f64 - (25.0 - half as f64 + wave)) / (2.0 * half as f64);
            let c = ROBE[if t < 0.2 { 3 } else if t < 0.5 { 2 } else if t < 0.85 { 1 } else { 0 }];
            p.px(x, y, c);
        }
    }
    // trims down the front and along the hem
    for y in 22..60 {
        p.px(24, y, trim[1]);
        p.px(26, y, trim[2]);
    }
    let mut x = 12;
    while x < 39 {
        p.px(x + if frame == 0 { 0 } else { 1 }, 55, trim[2]);
        x += 2;
    }
    // runes on the robe
    let runes = [[18, 32], [32, 36], [20, 44], [30, 48]];
    for r in runes {
        p.px(r[0], r[1], trim[3]);
        p.px(r[0] + 1, r[1] + 1, trim[1]);
        p.px(r[0] - 1, r[1] + 1, trim[1]);
    }
    // collar of shards
    for i in 0..7 {
        let x = 15 + i * 3;
        p.line(x, 20, x - 1 + (i % 2) * 2, 15 - (i % 3), trim[if i % 2 == 0 { 2 } else { 1 }]);
    }
    // deep hood, darkness inside, the eye goes in at runtime
    p.blob(25.0, 12.0, 9.0, 10.0, &ROBE, 1.0);
    p.blob(25.0, 13.0, 6.0, 7.0, &[0xFF020104, 0xFF06040C, 0xFF0A0614, 0xFF0E0A1C], 1.0);
    p.line(16, 6, 25, 1, trim[2]);
    p.line(34, 6, 25, 1, trim[1]);
    p.outline(0xFF04020A);
    p
}

fn herald_hand() -> Painter {
    let mut p = Painter::new(14, 14);
    p.blob(7.0, 7.0, 4.5, 4.0, &ROBE, 1.0);
    for i in 0..4 {
        p.line(4 + i * 2, 10, 3 + i * 2, 13, TRIM[2]); // claws
    }
    p.px(6, 5, TRIM[3]);
    p.outline(0xFF04020A);
    p
}
