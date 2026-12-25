//! Mirrors `MobArt`: shaded pixel art for the monsters - lit volumes (light from the top left, four-tone ramps with
//! an ordered dither), outlined, with glinting eyes - painted once per animation frame and cached, plus a white
//! silhouette of each frame for the hit flash. Also the `Painter` the boss art uses.

use crate::actors;
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_canvas::Image;

thread_local! {
    static CACHE: RefCell<HashMap<String, Rc<Image>>> = RefCell::new(HashMap::new());
}

const BAYER: [[i32; 4]; 4] = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]];

pub fn clear() {
    CACHE.with(|c| c.borrow_mut().clear());
}

/// A frame of `kind`; white = the hit-flash silhouette. Feet sit on the bottom row, centred.
pub fn frame(kind: i32, frame: i32, white: bool) -> Rc<Image> {
    let key = format!("{kind}:{frame}:{white}");
    if let Some(i) = CACHE.with(|c| c.borrow().get(&key).cloned()) {
        return i;
    }
    let p = paint(kind, frame);
    let image = Rc::new(if white { p.white() } else { p.image() });
    CACHE.with(|c| c.borrow_mut().insert(key, image.clone()));
    image
}

pub fn frames(kind: i32) -> i32 {
    match kind {
        actors::SLIME | actors::CRYPT_SLIME | actors::MAGMA_SLIME => 3,
        actors::REVENANT | actors::SKELETON | actors::STALKER | actors::VILLAGER | actors::BANDIT | actors::BANDIT_ARCHER => 3,
        _ => 2,
    }
}

// ------------------------------------------------------------------ ramps (dark -> light)

const SLIME: [u32; 4] = [0xFF4A0E14, 0xFF8A1A22, 0xFFC42A33, 0xFFFF6B70];
const BONE_SLIME: [u32; 4] = [0xFF5A5246, 0xFF9A8E78, 0xFFD8CCB4, 0xFFF4EBDA];
const MAGMA: [u32; 4] = [0xFF5A1A0A, 0xFFA8320E, 0xFFFF6A2A, 0xFFFFC27A];
const FUR: [u32; 4] = [0xFF140E18, 0xFF2A1E30, 0xFF3E2E48, 0xFF5E4870];
const MEMBRANE: [u32; 4] = [0xFF1E1424, 0xFF3A2844, 0xFF56405E, 0xFF74587E];
const FROST: [u32; 4] = [0xFF2E5266, 0xFF4E7A92, 0xFF86AFC4, 0xFFE4F0F6];
const VOID: [u32; 4] = [0xFF1E1036, 0xFF3A1E6A, 0xFF6E3FD0, 0xFFB48CFF];
const IMP: [u32; 4] = [0xFF3A0E06, 0xFF7A2410, 0xFFC8401A, 0xFFFF7A40];
const SAND: [u32; 4] = [0xFF4A3A22, 0xFF7E6238, 0xFFB0905A, 0xFFE2C08A];
const ROT: [u32; 4] = [0xFF2E3A26, 0xFF4E5E3A, 0xFF6E8A5A, 0xFF9AB07E];
const RAGS: [u32; 4] = [0xFF16121A, 0xFF26222C, 0xFF3A3540, 0xFF52495A];
const BONE: [u32; 4] = [0xFF6E6656, 0xFF9A8E78, 0xFFCFC4AE, 0xFFF4EBDA];
const SHADE: [u32; 4] = [0xFF0A0614, 0xFF1E1036, 0xFF2E1A52, 0xFF4A2E80];
const CLOAK: [u32; 4] = [0xFF1E140E, 0xFF3A2A20, 0xFF5A3E2A, 0xFF7A5A3E];

fn paint(kind: i32, f: i32) -> Painter {
    match kind {
        actors::SLIME | actors::CRYPT_SLIME | actors::MAGMA_SLIME => slime(kind, f),
        actors::BAT => bat(f),
        actors::FROST_WISP | actors::VOID_WISP => wisp(kind == actors::VOID_WISP, f),
        actors::IMP => imp(f),
        actors::SCUTTLER => scuttler(f),
        actors::REVENANT | actors::SKELETON | actors::STALKER => humanoid(kind, f),
        actors::VILLAGER => villager(f % 10, f / 10),
        actors::BANDIT | actors::BANDIT_ARCHER => bandit(kind == actors::BANDIT_ARCHER, f),
        _ => trader(f),
    }
}

fn slime(kind: i32, f: i32) -> Painter {
    let ramp = if kind == actors::MAGMA_SLIME {
        MAGMA
    } else if kind == actors::CRYPT_SLIME {
        BONE_SLIME
    } else {
        SLIME
    };
    let mut p = Painter::new(22, 18);
    let rx = if f == 0 { 10.0 } else if f == 1 { 8.5 } else { 7.0 };
    let ry = if f == 0 { 5.5 } else if f == 1 { 7.0 } else { 8.5 };
    let cy = 17.5 - ry;
    p.blob(11.0, cy, rx, ry, &ramp, 0.75);
    p.flat_bottom(17, ramp[0]);
    // a darker core inside the jelly
    p.blob(11.5, cy + ry * 0.25, rx * 0.45, ry * 0.4, &[ramp[0], ramp[0], ramp[1], ramp[1]], 1.0);
    if kind == actors::CRYPT_SLIME {
        // a skull floating inside
        p.rect(9, (cy + 1.0) as i32, 5, 4, 0xFF6E6656);
        p.px(10, (cy + 2.0) as i32, 0xFF2A2420);
        p.px(12, (cy + 2.0) as i32, 0xFF2A2420);
        p.rect(10, (cy + 5.0) as i32, 3, 1, 0xFF6E6656);
    }
    if kind == actors::MAGMA_SLIME {
        p.line(6, cy as i32 + 2, 9, cy as i32 + 4, 0xFFFFE08A);
        p.line(13, cy as i32 + 1, 15, cy as i32 + 4, 0xFFFFE08A);
    }
    let ey = crate::java::round(cy - ry * 0.15) as i32;
    eye(&mut p, 8, ey, 0xFF1A0608);
    eye(&mut p, 13, ey, 0xFF1A0608);
    p.px(7, (cy - ry * 0.55) as i32, 0xFFFFFFFF);
    p.px(8, (cy - ry * 0.6) as i32, ramp[3]);
    p.outline(0xFF120708);
    p
}

fn eye(p: &mut Painter, x: i32, y: i32, pupil: u32) {
    p.rect(x, y, 2, 2, 0xFFF4EFEE);
    p.px(x + 1, y + 1, pupil);
    p.px(x, y + 1, pupil);
}

fn bat(f: i32) -> Painter {
    let mut p = Painter::new(26, 14);
    let up = f == 0;
    // wings: membrane with finger bones
    for side in [-1, 1] {
        for i in 0..10 {
            let x = 13 + side * (3 + i);
            let top = if up { 1 + i / 3 } else { 6 + i / 4 };
            let bottom = if up { 6 + if i % 3 == 0 { 2 } else { 0 } } else { 10 + if i % 3 == 0 { 1 } else { 0 } };
            for y in top..=bottom {
                p.px(x, y, MEMBRANE[3.min(1 + (y - top) * 3 / 1.max(bottom - top)) as usize]);
            }
            if i % 3 == 0 {
                p.line(13 + side * 3, if up { 3 } else { 7 }, x, top, FUR[0]);
            }
        }
    }
    p.blob(13.0, 7.0, 4.0, 4.2, &FUR, 1.0);
    p.px(10, 2, FUR[2]);
    p.px(11, 3, FUR[2]);
    p.px(16, 2, FUR[2]);
    p.px(15, 3, FUR[2]);
    p.px(11, 6, 0xFFFF4A52);
    p.px(15, 6, 0xFFFF4A52);
    p.px(12, 9, 0xFFF4EFEE);
    p.px(14, 9, 0xFFF4EFEE);
    p.outline(0xFF08050A);
    p
}

fn wisp(dark: bool, f: i32) -> Painter {
    let ramp = if dark { VOID } else { FROST };
    let mut p = Painter::new(16, 20);
    p.blob(8.0, 7.0, 5.5, 5.5, &ramp, 0.9);
    // a flame-like tail that flickers between frames
    for i in 0..8 {
        let w = 0.max(4 - i / 2);
        let x = 8 + if f == 0 {
            if i % 3 == 1 {
                1
            } else {
                0
            }
        } else if i % 3 == 2 {
            -1
        } else {
            0
        };
        for dx in -w..=w {
            p.px(x + dx, 12 + i, ramp[0.max(2 - i / 3) as usize]);
        }
    }
    p.blob(8.0, 7.0, 2.5, 2.5, &[ramp[2], ramp[3], ramp[3], 0xFFFFFFFF], 1.0);
    if dark {
        p.rect(6, 6, 4, 2, 0xFFEADCFF);
        p.px(8, 6, 0xFF1A0A30);
        p.px(8, 7, 0xFF1A0A30);
    } else {
        p.px(6, 6, 0xFF1E3442);
        p.px(10, 6, 0xFF1E3442);
    }
    p.outline(if dark { 0xFF0A0418 } else { 0xFF14222C });
    p
}

fn imp(f: i32) -> Painter {
    let mut p = Painter::new(26, 24);
    let up = f == 0;
    for side in [-1, 1] {
        for i in 0..8 {
            let x = 13 + side * (4 + i);
            let top = if up { 3 + i / 2 } else { 9 + i / 3 };
            for y in top..top + 5 - i / 3 {
                p.px(x, y, IMP[if y == top { 1 } else { 0 }]);
            }
        }
    }
    p.blob(13.0, 13.0, 4.5, 6.0, &IMP, 1.0);
    p.blob(13.0, 6.0, 4.0, 3.6, &IMP, 1.0);
    p.px(10, 2, 0xFF2A0A04);
    p.px(10, 3, 0xFF3A140A);
    p.px(16, 2, 0xFF2A0A04);
    p.px(16, 3, 0xFF3A140A);
    p.px(11, 6, 0xFFFFE08A);
    p.px(15, 6, 0xFFFFE08A);
    p.rect(12, 8, 3, 1, 0xFF2A0A04);
    p.line(13, 19, 15, 23, IMP[1]);
    p.px(16, 23, 0xFFFFC27A);
    p.outline(0xFF1A0402);
    p
}

fn scuttler(f: i32) -> Painter {
    let mut p = Painter::new(30, 16);
    for i in 0..3 {
        let x = 9 + i * 5;
        let lift = if (i + f) % 2 == 0 { 0 } else { 1 };
        p.line(x, 11, x - 2, 15 - lift, SAND[0]);
        p.line(x + 1, 11, x + 3, 15 - (1 - lift), SAND[0]);
    }
    p.blob(15.0, 10.0, 8.0, 3.2, &SAND, 1.0);
    // segmented tail curling over the back, stinger glinting
    let tail = [[7, 9], [5, 7], [4, 5], [5, 3], [7, 2], [9, 2]];
    for t in tail {
        p.blob(t[0] as f64, t[1] as f64, 1.6, 1.4, &SAND, 1.0);
    }
    p.px(10, 3, 0xFFF4EBDA);
    p.px(11, 3, 0xFF2A1A10);
    // claws
    p.blob(25.0, 8.0, 2.4, 1.8, &SAND, 1.0);
    p.px(27, 7, SAND[3]);
    p.px(27, 9, SAND[0]);
    p.px(22, 9, 0xFF1A1010);
    p.px(22, 8, 0xFFF4EFEE);
    p.outline(0xFF1A120A);
    p
}

fn humanoid(kind: i32, f: i32) -> Painter {
    let mut p = Painter::new(18, 34);
    let skin = if kind == actors::REVENANT {
        ROT
    } else if kind == actors::SKELETON {
        BONE
    } else {
        SHADE
    };
    let cloth = if kind == actors::REVENANT {
        RAGS
    } else if kind == actors::SKELETON {
        BONE
    } else {
        SHADE
    };
    let step = if f == 0 { 0 } else if f == 1 { 2 } else { -2 };
    // legs (cylinder shading)
    p.limb(6 + step, 22, 3, 12, &cloth);
    p.limb(9 - step, 22, 3, 12, &cloth);
    // torso
    if kind == actors::SKELETON {
        p.limb(8, 12, 2, 11, &BONE);
        for r in 0..4 {
            p.rect(5, 13 + r * 2, 8, 1, BONE[(2 + if r == 0 { 1 } else { 0 }) as usize]);
        }
        p.rect(5, 21, 8, 2, BONE[1]);
    } else {
        p.limb(5, 12, 8, 11, &cloth);
        if kind == actors::REVENANT {
            p.px(7, 15, ROT[2]);
            p.px(10, 18, ROT[2]);
            p.rect(5, 21, 8, 1, 0xFF3A2A20);
        }
    }
    // arms: revenants reach forward
    if kind == actors::REVENANT {
        p.rect(11, 13, 7, 2, ROT[2]);
        p.rect(11, 15, 7, 1, ROT[0]);
    } else {
        p.limb(3, 12 + if f == 1 { 1 } else { 0 }, 2, 10, &skin);
        p.limb(13, 12 + if f == 2 { 1 } else { 0 }, 2, 10, &skin);
    }
    // head
    p.blob(9.0, 6.5, 4.2, 4.6, &skin, 1.0);
    if kind == actors::SKELETON {
        p.rect(7, 6, 2, 2, 0xFF1A1410);
        p.rect(10, 6, 2, 2, 0xFF1A1410);
        p.rect(7, 9, 5, 1, 0xFF6E6656);
        p.px(8, 9, 0xFF1A1410);
        p.px(10, 9, 0xFF1A1410);
    } else if kind == actors::STALKER {
        // hood, glowing eyes, smoke trailing off the shoulders
        p.blob(9.0, 6.0, 5.2, 5.6, &SHADE, 0.9);
        p.px(7, 7, 0xFFC9A8FF);
        p.px(11, 7, 0xFFC9A8FF);
        p.px(15, 13, SHADE[2]);
        p.px(16, 11, SHADE[1]);
        p.px(2, 12, SHADE[2]);
    } else {
        p.px(7, 6, 0xFFE0333A);
        p.px(11, 6, 0xFFE0333A);
        p.rect(7, 9, 4, 1, ROT[0]);
    }
    p.outline(0xFF0A080C);
    p
}

const SKIN: [u32; 4] = [0xFF6A4030, 0xFF9A6448, 0xFFC98E6A, 0xFFE8B896];
const PANTS: [u32; 4] = [0xFF1E1610, 0xFF33261C, 0xFF4A3828, 0xFF62503A];
const TUNICS: [[u32; 4]; 3] = [
    [0xFF1E3418, 0xFF2E5226, 0xFF467A3A, 0xFF6EA05A],
    [0xFF14243A, 0xFF22406A, 0xFF3A6496, 0xFF6A92C0],
    [0xFF3A2410, 0xFF6A4218, 0xFF9A6A28, 0xFFC99A4A],
];
const LEATHER: [u32; 4] = [0xFF120E0C, 0xFF221A16, 0xFF362A22, 0xFF4E3E32];

/// Villagers: three outfits (straw hat, hood, bearded elder), walking frames.
fn villager(f: i32, variant: i32) -> Painter {
    let mut p = Painter::new(18, 34);
    let tunic = TUNICS[(variant % 3) as usize];
    let step = if f == 0 { 0 } else if f == 1 { 2 } else { -2 };
    p.limb(6 + step, 23, 3, 11, &PANTS);
    p.limb(9 - step, 23, 3, 11, &PANTS);
    p.rect(5 + step, 33, 4, 1, 0xFF120A06);
    p.rect(9 - step, 33, 4, 1, 0xFF120A06);
    p.limb(5, 12, 8, 12, &tunic);
    p.rect(5, 21, 8, 1, 0xFF3A2410); // belt
    p.px(9, 21, 0xFFE0B040);
    p.limb(3, 13 + if f == 1 { 1 } else { 0 }, 2, 9, &tunic);
    p.limb(13, 13 + if f == 2 { 1 } else { 0 }, 2, 9, &tunic);
    p.px(3, 22, SKIN[2]);
    p.px(14, 22, SKIN[2]);
    p.blob(9.0, 7.0, 4.0, 4.4, &SKIN, 1.0);
    p.px(7, 7, 0xFF1A1010);
    p.px(11, 7, 0xFF1A1010);
    p.px(9, 9, SKIN[0]);
    match variant % 3 {
        0 => {
            // straw hat
            p.rect(3, 3, 13, 1, 0xFFC9A04A);
            p.rect(5, 1, 9, 2, 0xFFE0B860);
            p.rect(5, 2, 9, 1, 0xFF8E6A2A);
        }
        1 => {
            // hood
            p.blob(9.0, 6.0, 5.0, 5.0, &tunic, 0.9);
            p.blob(9.0, 7.5, 3.2, 3.2, &SKIN, 1.0);
            p.px(8, 7, 0xFF1A1010);
            p.px(10, 7, 0xFF1A1010);
        }
        _ => {
            // bald elder with a beard
            p.rect(6, 2, 7, 1, SKIN[1]);
            p.rect(6, 9, 7, 4, 0xFFD8D0C8);
            p.rect(7, 13, 5, 1, 0xFFB8B0A8);
            p.px(8, 9, SKIN[0]);
        }
    }
    p.outline(0xFF0A0806);
    p
}

/// Bandits: dark leather, a red mask over the face; archers carry a bow and a quiver.
fn bandit(archer: bool, f: i32) -> Painter {
    let mut p = Painter::new(20, 34);
    let step = if f == 0 { 0 } else if f == 1 { 2 } else { -2 };
    if archer {
        p.rect(2, 12, 3, 9, 0xFF5A3A28); // quiver
        p.px(2, 11, 0xFFE8E0D0);
        p.px(4, 10, 0xFFE8E0D0);
    }
    p.limb(7 + step, 23, 3, 11, &LEATHER);
    p.limb(10 - step, 23, 3, 11, &LEATHER);
    p.limb(6, 12, 8, 12, &LEATHER);
    p.line(6, 13, 13, 21, 0xFF8E1A26); // sash
    p.limb(4, 13 + if f == 1 { 1 } else { 0 }, 2, 9, &LEATHER);
    p.limb(14, 13 + if f == 2 { 1 } else { 0 }, 2, 9, &LEATHER);
    p.blob(10.0, 7.0, 4.2, 4.5, &SKIN, 1.0);
    p.blob(10.0, 5.5, 4.8, 4.0, &LEATHER, 0.9); // hood
    p.rect(6, 8, 9, 3, 0xFF8E1A26); // mask
    p.rect(6, 8, 9, 1, 0xFFC42E3A);
    p.px(8, 6, 0xFFFFE08A);
    p.px(12, 6, 0xFFFFE08A);
    if archer {
        for y in 10..26 {
            let x = 17 + crate::java::round(((y - 10) as f64 / 15.0 * std::f64::consts::PI).sin() * 2.0) as i32;
            p.px(x, y, 0xFF8A5A3A);
        }
        p.line(16, 10, 16, 25, 0xFFE8E0D0);
    } else {
        p.line(16, 20, 19, 10, 0xFFC9C0B8); // a short blade
        p.px(16, 21, 0xFF5A3A28);
    }
    p.outline(0xFF060404);
    p
}

fn trader(f: i32) -> Painter {
    let mut p = Painter::new(20, 36);
    p.limb(4, 12, 12, 23, &CLOAK);
    for y in 26..35 {
        p.px(3, y, CLOAK[1]);
        p.px(16, y, CLOAK[0]);
    }
    // hood
    p.blob(10.0, 7.0, 5.5, 6.0, &CLOAK, 0.9);
    p.rect(7, 7, 6, 4, 0xFF120A08);
    p.px(9, 8, 0xFFFFD27A);
    p.px(11, 8, 0xFFFFD27A);
    // satchel full of maps
    p.rect(2, 18, 6, 7, 0xFFB08A55);
    p.rect(2, 18, 6, 1, 0xFFC9A46A);
    p.rect(3, 16, 2, 2, 0xFFE6D6B4);
    p.rect(5, 15, 2, 3, 0xFFE6D6B4);
    // lantern on a hook
    p.line(15, 14, 17, 17, 0xFF8A8590);
    p.rect(16, 18, 3, 4, if f == 0 { 0xFFFFC04A } else { 0xFFFFD27A });
    p.px(17, 19, 0xFFFFF4D0);
    p.rect(16, 17, 3, 1, 0xFF5C5560);
    p.outline(0xFF0E0806);
    p
}

// ------------------------------------------------------------------ painter

pub struct Painter {
    pub w: i32,
    pub h: i32,
    pub p: Vec<u32>,
}

impl Painter {
    pub fn new(w: i32, h: i32) -> Painter {
        Painter { w, h, p: vec![0; (w * h) as usize] }
    }

    pub fn px(&mut self, x: i32, y: i32, c: u32) {
        if x >= 0 && x < self.w && y >= 0 && y < self.h {
            self.p[(y * self.w + x) as usize] = c;
        }
    }

    pub fn rect(&mut self, x: i32, y: i32, rw: i32, rh: i32, c: u32) {
        for j in y..y + rh {
            for i in x..x + rw {
                self.px(i, j, c);
            }
        }
    }

    pub fn line(&mut self, x0: i32, y0: i32, x1: i32, y1: i32, c: u32) {
        let n = (x1 - x0).abs().max((y1 - y0).abs());
        for i in 0..=n {
            self.px(x0 + (x1 - x0) * i / n.max(1), y0 + (y1 - y0) * i / n.max(1), c);
        }
    }

    /// A lit ellipsoid: normal-based light from the top left, dithered across the ramp.
    pub fn blob(&mut self, cx: f64, cy: f64, rx: f64, ry: f64, ramp: &[u32; 4], gain: f64) {
        for y in 0..self.h {
            for x in 0..self.w {
                let nx = (x as f64 + 0.5 - cx) / rx;
                let ny = (y as f64 + 0.5 - cy) / ry;
                let d = nx * nx + ny * ny;
                if d > 1.0 {
                    continue;
                }
                let nz = (1.0 - d).sqrt();
                let light = (-0.55 * nx - 0.65 * ny + 0.55 * nz) * gain;
                let level = f64::max(0.0, f64::min(3.999, (light + 0.35) * 3.2));
                let base = level as i32;
                let index = if (level - base as f64) * 16.0 > BAYER[(y & 3) as usize][(x & 3) as usize] as f64 { base + 1 } else { base };
                self.p[(y * self.w + x) as usize] = ramp[3.min(index) as usize];
            }
        }
    }

    /// A cylinder-shaded column (limbs, torsos): light on the left, dark on the right.
    pub fn limb(&mut self, x: i32, y: i32, lw: i32, lh: i32, ramp: &[u32; 4]) {
        for i in 0..lw {
            let t = if lw == 1 { 0.5 } else { i as f64 / (lw - 1) as f64 };
            let c = ramp[if t < 0.25 {
                3
            } else if t < 0.6 {
                2
            } else if t < 0.85 {
                1
            } else {
                0
            }];
            for j in 0..lh {
                self.px(x + i, y + j, if j == lh - 1 { ramp[0] } else { c });
            }
        }
    }

    pub fn flat_bottom(&mut self, row: i32, c: u32) {
        for x in 0..self.w {
            let i = (row * self.w + x) as usize;
            if self.p[i] != 0 {
                self.p[i] = c;
            }
        }
    }

    pub fn outline(&mut self, c: u32) {
        let copy = self.p.clone();
        let (w, h) = (self.w, self.h);
        let at = |x: i32, y: i32| copy[(y * w + x) as usize] != 0;
        for y in 0..h {
            for x in 0..w {
                if at(x, y) {
                    continue;
                }
                let edge = (x > 0 && at(x - 1, y)) || (x < w - 1 && at(x + 1, y)) || (y > 0 && at(x, y - 1)) || (y < h - 1 && at(x, y + 1));
                if edge {
                    self.p[(y * w + x) as usize] = c;
                }
            }
        }
    }

    pub fn image(&self) -> Image {
        Image::from_argb(self.w as usize, self.h as usize, self.p.clone())
    }

    pub fn white(&self) -> Image {
        Image::from_argb(self.w as usize, self.h as usize, self.p.iter().map(|&v| if v == 0 { 0 } else { 0xFFFF_FFFF }).collect())
    }
}
