//! Port of `ui/ChristmasScene`: Home's Christmas backdrop - a snowy village at night as real pixel art, drawn into a
//! small int buffer (`S` screen pixels per art pixel) and shown with nearest-neighbour scaling. [`Scene`] is the
//! picture (checked pixel for pixel against Java by `gate/ui/christmas.sh`); [`winter`] makes the node for
//! `RidgelineView::set_winter_scene`.

use std::cell::RefCell;
use std::rc::Rc;

use crate::anim::{KeyFrame, INDEFINITE};
use crate::image::Image;
use crate::ridgeline_view::Winter;
use crate::ui::Ui;

/// Screen pixels per art pixel.
pub const S: i32 = 3;
/// Where the player stands (fraction of the width) - the snow bank is flat around it.
pub const PLAYER_X: f64 = 0.735;

const LIGHTS: [i32; 5] = [0xFFFF4A4Au32 as i32, 0xFF46F08Au32 as i32, 0xFFFFD24Au32 as i32, 0xFF55B8FFu32 as i32, 0xFFFF7AD9u32 as i32];
const BAYER: [i32; 16] = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5];

const fn argb(c: u32) -> i32 {
    c as i32
}

/// `java.util.SplittableRandom`
pub struct SplittableRandom {
    seed: i64,
}

const GOLDEN_GAMMA: i64 = 0x9e37_79b9_7f4a_7c15u64 as i64;

impl SplittableRandom {
    pub fn new(seed: i64) -> Self {
        SplittableRandom { seed }
    }
    fn next_seed(&mut self) -> i64 {
        self.seed = self.seed.wrapping_add(GOLDEN_GAMMA);
        self.seed
    }
    fn mix32(z: i64) -> i32 {
        let z = (z ^ ((z as u64) >> 33) as i64).wrapping_mul(0x62a9_d9ed_7997_05f5u64 as i64);
        (((z ^ ((z as u64) >> 28) as i64).wrapping_mul(0xcb24_d0a5_c88c_35b3u64 as i64) as u64) >> 32) as i32
    }
    fn mix64(z: i64) -> i64 {
        let z = (z ^ ((z as u64) >> 30) as i64).wrapping_mul(0xbf58_476d_1ce4_e5b9u64 as i64);
        let z = (z ^ ((z as u64) >> 27) as i64).wrapping_mul(0x94d0_49bb_1331_11ebu64 as i64);
        z ^ ((z as u64) >> 31) as i64
    }
    pub fn next_int(&mut self) -> i32 {
        let s = self.next_seed();
        Self::mix32(s)
    }
    pub fn next_double(&mut self) -> f64 {
        let s = self.next_seed();
        ((Self::mix64(s) as u64) >> 11) as f64 * (1.0 / (1u64 << 53) as f64)
    }
    /// `nextInt(bound)` (`RandomSupport.boundedNextInt`)
    pub fn next_int_bound(&mut self, bound: i32) -> i32 {
        let mut r = self.next_int();
        let m = bound - 1;
        if bound & m == 0 {
            r &= m;
        } else {
            let mut u = ((r as u32) >> 1) as i32;
            loop {
                r = u % bound;
                if u.wrapping_add(m).wrapping_sub(r) >= 0 {
                    break;
                }
                u = ((self.next_int() as u32) >> 1) as i32;
            }
        }
        r
    }
}

fn round(v: f64) -> i64 {
    (v + 0.5).floor() as i64
}

pub fn mix(a: i32, b: i32, t: f64) -> i32 {
    let t = t.clamp(0.0, 1.0);
    let ch = |shift: i32| round(((a >> shift) & 0xFF) as f64 * (1.0 - t) + ((b >> shift) & 0xFF) as f64 * t) as i32;
    argb(0xFF00_0000) | ch(16) << 16 | ch(8) << 8 | ch(0)
}

fn shade(c: i32, f: f64) -> i32 {
    mix(argb(0xFF00_0000), c, f)
}

fn band(c: i32, step: i32) -> i32 {
    let r = ((c >> 16) & 0xFF) / step * step;
    let g = ((c >> 8) & 0xFF) / step * step;
    let b = (c & 0xFF) / step * step;
    argb(0xFF00_0000) | r << 16 | g << 8 | b
}

fn hypot(a: f64, b: f64) -> f64 {
    a.hypot(b)
}

struct Flake([f64; 5]);

/// The picture and what moves in it.
pub struct Scene {
    pub w: i32,
    pub h: i32,
    sky: Vec<i32>,
    front: Vec<i32>,
    pub frame: Vec<i32>,
    far_mountain: Vec<i32>,
    near_mountain: Vec<i32>,
    windows: Vec<[i32; 4]>,
    tree_lights: Vec<[i32; 4]>,
    garland: Vec<[i32; 3]>,
    chimneys: Vec<[i32; 2]>,
    smoke: Vec<[f64; 4]>,
    flakes: Vec<Flake>,
    stars: Vec<[i32; 5]>,
    lamp_x: i32,
    lamp_y: i32,
    star_x: i32,
    star_y: i32,
    pub t: f64,
    next_smoke: f64,
    sleigh_at: f64,
    first_tick: bool,
}

impl Scene {
    pub fn new(view_w: f64, view_h: f64) -> Scene {
        let w = 40.max((view_w / S as f64).ceil() as i32);
        let h = 40.max((view_h / S as f64).ceil() as i32);
        let n = (w * h) as usize;
        let mut me = Scene {
            w,
            h,
            sky: vec![0; n],
            front: vec![0; n],
            frame: vec![0; n],
            far_mountain: vec![0; w as usize],
            near_mountain: vec![0; w as usize],
            windows: Vec::new(),
            tree_lights: Vec::new(),
            garland: Vec::new(),
            chimneys: Vec::new(),
            smoke: Vec::new(),
            flakes: Vec::new(),
            stars: Vec::new(),
            lamp_x: 0,
            lamp_y: 0,
            star_x: 0,
            star_y: 0,
            t: 0.0,
            next_smoke: 0.0,
            sleigh_at: 9.0,
            first_tick: true,
        };
        let mut random = SplittableRandom::new(1224);
        me.build_sky();
        me.build_mountains();
        me.build_front(&mut random);
        let star_count = 30.max(w * h / 260);
        for _ in 0..star_count {
            let sx = random.next_int_bound(w);
            let sy = random.next_int_bound(1.max((h as f64 * 0.55) as i32));
            let a = 25 + random.next_int_bound(60);
            let b = random.next_int_bound(628);
            let big = if random.next_double() < 0.12 { 1 } else { 0 };
            me.stars.push([sx, sy, a, b, big]);
        }
        let flake_count = 60.max(w * h / 110);
        for _ in 0..flake_count {
            let layer = if random.next_double() < 0.5 { 0 } else if random.next_double() < 0.7 { 1 } else { 2 };
            let x = random.next_double() * w as f64;
            let y = random.next_double() * h as f64;
            let speed = (4 + layer * 5) as f64 * (0.75 + random.next_double() * 0.5);
            let phase = random.next_double() * std::f64::consts::PI * 2.0;
            me.flakes.push(Flake([x, y, speed, layer as f64, phase]));
        }
        me.draw();
        me
    }

    /// Screen y of the snow surface where the player stands.
    pub fn player_ground_y(&self) -> f64 {
        (self.front_ground((self.w as f64 * PLAYER_X) as i32) * S) as f64
    }

    // ---- pixels ----

    fn index(&self, x: i32, y: i32) -> Option<usize> {
        (x >= 0 && y >= 0 && x < self.w && y < self.h).then(|| (y * self.w + x) as usize)
    }

    fn set(&mut self, front: bool, x: i32, y: i32, c: i32) {
        if let Some(i) = self.index(x, y) {
            if front {
                self.front[i] = c;
            } else {
                self.sky[i] = c;
            }
        }
    }

    fn setf(&mut self, x: i32, y: i32, c: i32) {
        self.set(true, x, y, c);
    }

    fn getf(&self, x: i32, y: i32) -> i32 {
        self.index(x, y).map_or(0, |i| self.front[i])
    }

    fn put(&mut self, x: i32, y: i32, c: i32) {
        if let Some(i) = self.index(x, y) {
            self.frame[i] = c;
        }
    }

    fn blend(&mut self, x: i32, y: i32, c: i32, a: f64) {
        if let Some(i) = self.index(x, y) {
            self.frame[i] = mix(self.frame[i], c, a);
        }
    }

    fn bayer(x: i32, y: i32) -> i32 {
        BAYER[((y & 3) * 4 + (x & 3)) as usize]
    }

    // ---- static layers ----

    fn build_sky(&mut self) {
        let (w, h) = (self.w, self.h);
        let (top, mid, low, horizon) = (argb(0xFF06_0A1C), argb(0xFF11_1A42), argb(0xFF2A_2F66), argb(0xFF4A_3F78));
        for y in 0..h {
            let v = y as f64 / h as f64;
            for x in 0..w {
                let d = (Self::bayer(x, y) as f64 + 0.5) / 16.0 - 0.5;
                let q = v + d * 0.07;
                let c = if q < 0.35 {
                    mix(top, mid, q / 0.35)
                } else if q < 0.62 {
                    mix(mid, low, (q - 0.35) / 0.27)
                } else {
                    mix(low, horizon, ((q - 0.62) / 0.2).min(1.0))
                };
                self.sky[(y * w + x) as usize] = band(c, 10);
            }
        }
        // The moon: a dithered halo, then the disc with craters and a shaded edge.
        let mx = (w as f64 * 0.83) as i32;
        let my = (h as f64 * 0.2) as i32;
        let r = 6.max(h / 13);
        for y in my - r * 4..=my + r * 4 {
            for x in mx - r * 4..=mx + r * 4 {
                if x < 0 || y < 0 || x >= w || y >= h {
                    continue;
                }
                let dist = hypot((x - mx) as f64, (y - my) as f64);
                let i = (y * w + x) as usize;
                if dist <= r as f64 {
                    let shade = ((x - mx) as f64 + (y - my) as f64 * 0.4) / r as f64;
                    self.sky[i] = if shade > 0.55 { argb(0xFFD8_D3B8) } else { argb(0xFFF5_F1DC) };
                } else if dist < (r * 4) as f64 {
                    let glow = (1.0 - (dist - r as f64) / (r as f64 * 3.0)).powf(2.2) * 0.38;
                    let d = (Self::bayer(x, y) as f64 + 0.5) / 16.0;
                    let stepped = ((glow + d * 0.08) * 8.0).floor() / 8.0;
                    self.sky[i] = mix(self.sky[i], argb(0xFFBF_C8FF), stepped);
                }
            }
        }
        for c in [[-2, -1, 2], [2, 2, 1], [1, -3, 1], [-3, 3, 1]] {
            let cx = mx + c[0] * r / 6;
            let cy = my + c[1] * r / 6;
            let cr = 1.max(c[2] * r / 6);
            for y in -cr..=cr {
                for x in -cr..=cr {
                    if x * x + y * y <= cr * cr {
                        self.set(false, cx + x, cy + y, argb(0xFFCF_C9AC));
                    }
                }
            }
        }
    }

    fn build_mountains(&mut self) {
        let (w, h) = (self.w, self.h as f64);
        for x in 0..w {
            let u = x as f64 / w as f64 * std::f64::consts::PI * 2.0;
            let far = (u * 2.0 + 0.4).sin() * 0.5 + (u * 5.0 + 1.3).sin() * 0.28 + (u * 11.0).sin() * 0.12;
            let near = (u * 3.0 + 2.1).sin() * 0.5 + (u * 7.0 + 0.2).sin() * 0.25 + (u * 13.0 + 4.0).sin() * 0.1;
            self.far_mountain[x as usize] = (round((h * 0.56 - far * h * 0.1) / 2.0) * 2) as i32;
            self.near_mountain[x as usize] = (round((h * 0.64 - near * h * 0.075) / 2.0) * 2) as i32;
        }
    }

    fn mid_ground(&self, x: i32) -> i32 {
        (self.h as f64 * 0.755 + (x as f64 * 0.045).sin() * 2.0 + (x as f64 * 0.013 + 1.0).sin() * 3.0) as i32
    }

    fn front_ground(&self, x: i32) -> i32 {
        let h = self.h as f64;
        let w = self.w as f64;
        let base = h * 0.865 + (x as f64 * 0.03 + 0.5).sin() * 2.2 + (x as f64 * 0.011).sin() * 2.0;
        let px = (w * PLAYER_X) as i32;
        let flat = h * 0.865 + (px as f64 * 0.03 + 0.5).sin() * 2.2 + (px as f64 * 0.011).sin() * 2.0;
        let near = (1.0 - ((x - px) as f64).abs() / (w * 0.06)).max(0.0);
        round(base + (flat - base) * (near * 1.6).min(1.0)) as i32
    }

    fn build_front(&mut self, random: &mut SplittableRandom) {
        let (w, h) = (self.w, self.h);
        let hf = h as f64;
        // Far pines along the hill behind the village (bluish with distance).
        let mut x = -4;
        while x < w + 4 {
            let base = self.mid_ground(x) - 2;
            let height = (hf * (0.07 + random.next_double() * 0.06)) as i32;
            self.pine(x, base, height, argb(0xFF16_284A), argb(0xFF1E_3660), argb(0xFFAF_C0E8));
            x += 3 + random.next_int_bound(4);
        }
        // The hill: snow, shaded bluer to the back.
        for x in 0..w {
            for y in self.mid_ground(x)..h {
                let d = (Self::bayer(x, y) as f64 + 0.5) / 16.0;
                let v = (y - self.mid_ground(x)) as f64 / (hf * 0.15);
                let c = if y == self.mid_ground(x) {
                    argb(0xFFE6_EEFF)
                } else {
                    mix(argb(0xFFC4_D2F2), argb(0xFF8E_9ED0), ((v + d * 0.25) * 4.0).floor() / 4.0 * 0.6)
                };
                self.setf(x, y, c);
            }
        }
        // Nearer pines at the hill's edge, left and between the houses.
        let mut x = -2;
        while (x as f64) < w as f64 * 0.46 {
            let base = self.mid_ground(x) + 1;
            let height = (hf * (0.1 + random.next_double() * 0.09)) as i32;
            self.pine(x, base, height, argb(0xFF0F_2A24), argb(0xFF1B_4536), argb(0xFFE3_ECFF));
            x += 5 + random.next_int_bound(6);
        }
        // The village.
        let at = |f: f64| (w as f64 * f) as i32;
        let g = |s: &Scene, f: f64| s.mid_ground((w as f64 * f) as i32) + 1;
        let b = g(self, 0.5);
        self.house(at(0.5), b, 26, 12, argb(0xFF5A_3A2C), argb(0xFF7A_2429), random);
        let b = g(self, 0.555);
        self.pine(at(0.555), b, (hf * 0.15) as i32, argb(0xFF0F_2A24), argb(0xFF1B_4536), argb(0xFFE3_ECFF));
        let b = g(self, 0.615);
        self.house(at(0.615), b, 34, 15, argb(0xFF4A_3528), argb(0xFF2E_4A3E), random);
        let b = g(self, 0.69);
        self.house(at(0.69), b, 22, 11, argb(0xFF6A_4632), argb(0xFF7A_2429), random);
        let b = g(self, 0.79);
        self.pine(at(0.79), b, (hf * 0.13) as i32, argb(0xFF0F_2A24), argb(0xFF1B_4536), argb(0xFFE3_ECFF));
        let b = g(self, 0.97);
        self.pine(at(0.97), b, (hf * 0.17) as i32, argb(0xFF0F_2A24), argb(0xFF1B_4536), argb(0xFFE3_ECFF));

        // The front snow bank (where the player stands): bright top, bluish dithered shade, a few sparkles.
        for x in 0..w {
            let g = self.front_ground(x);
            for y in g..h {
                let d = (Self::bayer(x, y) as f64 + 0.5) / 16.0;
                let v = (y - g) as f64 / 1.max(h - g) as f64;
                let c = if y == g {
                    argb(0xFFFF_FFFF)
                } else if y == g + 1 {
                    argb(0xFFEA_F1FF)
                } else {
                    mix(argb(0xFFDC_E6FF), argb(0xFFA9_B8E2), ((v + d * 0.3) * 4.0).floor() / 4.0)
                };
                self.setf(x, y, c);
            }
        }
        // Warm light from the windows lies on the hill's snow in front of each house.
        for win in self.windows.clone() {
            let cx = win[0] + win[2] / 2;
            let gy = self.mid_ground(cx);
            for y in gy..gy + 7 {
                for x in cx - 7..=cx + 7 {
                    let fall = 1.0 - hypot((x - cx) as f64 / 7.0, (y - gy - 1) as f64 / 4.5);
                    let d = (Self::bayer(x, y) as f64 + 0.5) / 16.0;
                    if fall > 0.0 && self.getf(x, y) != 0 && fall * 0.9 > d {
                        let c = mix(self.getf(x, y), argb(0xFFFF_C77A), 0.32);
                        self.setf(x, y, c);
                    }
                }
            }
        }
        let sx = at(0.64);
        let gy = self.front_ground(sx);
        self.snowman(sx, gy);
        let lx = at(0.815);
        let gy = self.front_ground(lx);
        self.lamp(lx, gy);
        let tx = at(0.905);
        let gy = self.front_ground(tx) + 1;
        self.christmas_tree(tx, gy, (hf * 0.5) as i32, random);
        self.string_lights();
    }

    /// A stepped pine: tiers widen downwards, every ledge carries snow.
    fn pine(&mut self, cx: i32, base: i32, height: i32, dark: i32, light: i32, snow: i32) {
        let height = 6.max(height);
        let trunk = 1.max(height / 9);
        let top = base - height;
        let tiers = if height >= 26 { 4 } else if height >= 14 { 3 } else { 2 };
        let max_half = height as f64 * 0.36;
        let crown = height - trunk;
        let half: Vec<i32> = (0..crown)
            .map(|i| {
                let rel = i as f64 / crown as f64;
                let tier = rel * tiers as f64;
                let idx = tier as i32;
                let frac = tier - idx as f64;
                round(max_half * (idx + 1) as f64 / tiers as f64 * (0.4 + 0.6 * frac)) as i32
            })
            .collect();
        for y in base - trunk..base {
            self.setf(cx, y, argb(0xFF3A_2A22));
            if height > 22 {
                self.setf(cx + 1, y, argb(0xFF2A_1E18));
            }
        }
        for i in 0..crown {
            let y = top + i;
            let hi = half[i as usize];
            for x in -hi..=hi {
                let ledge = i == 0 || x.abs() > half[(i - 1) as usize];
                let mut c = if ledge {
                    snow
                } else if x > 0 {
                    light
                } else {
                    dark
                };
                if !ledge && i > 1 && x.abs() == hi && ((x + y) & 1) == 0 {
                    c = snow; // snow caught on the branch tips
                }
                self.setf(cx + x, y, c);
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn house(&mut self, cx: i32, base: i32, width: i32, wall_h: i32, wall: i32, roof: i32, random: &mut SplittableRandom) {
        let x0 = cx - width / 2;
        let top = base - wall_h;
        for y in top..base {
            for x in x0..x0 + width {
                let c = if (y - top) % 3 == 2 {
                    shade(wall, 0.78)
                } else if x == x0 || x == x0 + width - 1 {
                    shade(wall, 0.7)
                } else {
                    wall
                };
                self.setf(x, y, c);
            }
        }
        // Roof at 45 degrees with an overhang, shingle rows and a thick snow layer along the slopes.
        let over = 3;
        let mut k = 0;
        loop {
            let half_w = width / 2 + over - k;
            if half_w < 1 {
                break;
            }
            let y = top - 1 - k;
            for x in -half_w..=half_w {
                let slope = x.abs() >= half_w - 1;
                let c = if slope {
                    if x.abs() == half_w {
                        argb(0xFFF2_F6FF)
                    } else {
                        argb(0xFFD6_E0FA)
                    }
                } else if k % 2 == 0 {
                    roof
                } else {
                    shade(roof, 0.82)
                };
                self.setf(cx + x, y, c);
            }
            self.setf(cx, y - 1, argb(0xFFF2_F6FF));
            k += 1;
        }
        // Icicles under the eaves.
        for x in x0 - over..x0 + width + over {
            if random.next_double() < 0.4 {
                let len = 1 + random.next_int_bound(3);
                for i in 0..len {
                    self.setf(x, top + i, if i == len - 1 { argb(0xFFBF_E6FF) } else { argb(0xFFE6_F6FF) });
                }
            }
        }
        // Chimney with a snow cap.
        let chx = cx + width / 4;
        let roof_at = top - 1 - (width / 2 + over - (chx - cx).abs());
        for y in roof_at - 5..=roof_at + 1 {
            for x in chx..chx + 4 {
                self.setf(x, y, if ((x + y) & 3) == 0 { argb(0xFF5E_2A24) } else { argb(0xFF7E_3A30) });
            }
        }
        for x in chx - 1..chx + 5 {
            self.setf(x, roof_at - 6, argb(0xFFF2_F6FF));
        }
        self.chimneys.push([chx + 2, roof_at - 7]);
        // Door with a wreath, then the windows (their light flickers each frame).
        let door_x = cx - 2;
        for y in base - 7..base {
            for x in door_x..door_x + 5 {
                self.setf(x, y, if x == door_x + 3 && y == base - 4 { argb(0xFFE0_B050) } else { argb(0xFF2A_1A14) });
            }
        }
        for p in [[1, 0], [2, 0], [3, 0], [0, 1], [4, 1], [0, 2], [4, 2], [1, 3], [3, 3]] {
            self.setf(door_x + p[0], base - 11 + p[1], argb(0xFF2F_8A4A));
        }
        self.setf(door_x + 2, base - 8, argb(0xFFE0_3A3A));
        let win_y = top + 2.max(wall_h / 4);
        let win_w = 6;
        let win_h = 4.max(wall_h / 3);
        let xs: Vec<i32> = if width >= 30 {
            vec![x0 + 3, if door_x - win_w - 3 > x0 + 3 + win_w { door_x - win_w - 3 } else { x0 + 3 }, door_x + 8, x0 + width - win_w - 3]
        } else {
            vec![x0 + 3, x0 + width - win_w - 3]
        };
        let mut seen = Vec::new();
        for wx in xs {
            if seen.contains(&wx) {
                continue;
            }
            seen.push(wx);
            self.windows.push([wx, win_y, win_w, win_h]);
            for x in wx - 1..=wx + win_w {
                self.setf(x, win_y + win_h, argb(0xFFF2_F6FF)); // snow on the sill
            }
        }
    }

    fn snowman(&mut self, cx: i32, ground: i32) {
        let r1 = 5.max(self.h / 24);
        let r2 = 4.max(r1 * 3 / 4);
        let r3 = 3.max(r1 / 2 + 1);
        let c1 = ground - r1;
        let c2 = c1 - r1 - r2 + 2;
        let c3 = c2 - r2 - r3 + 2;
        self.ball(cx, c1, r1);
        self.ball(cx, c2, r2);
        self.ball(cx, c3, r3);
        let dark = argb(0xFF15_151C);
        let red = argb(0xFFC8_283A);
        self.setf(cx - 1, c3 - 1, dark);
        self.setf(cx + 1, c3 - 1, dark);
        self.setf(cx + 1, c3 + 1, argb(0xFFFF_8A2A));
        self.setf(cx + 2, c3 + 1, argb(0xFFFF_8A2A));
        self.setf(cx + 3, c3 + 1, argb(0xFFE0_661E));
        for x in cx - r3..=cx + r3 {
            self.setf(x, c3 + r3 - 1, red);
        }
        self.setf(cx + r3 - 1, c3 + r3, red);
        self.setf(cx + r3 - 1, c3 + r3 + 1, argb(0xFFA0_1E2E));
        let mut y = c2 - 2;
        while y <= c2 + 2 {
            self.setf(cx, y, dark);
            y += 2;
        }
        for i in 1..=r2 + 3 {
            self.setf(cx - r2 - i + 1, c2 - i / 2, argb(0xFF5A_3A26));
            self.setf(cx + r2 + i - 1, c2 - i / 2, argb(0xFF5A_3A26));
        }
        for x in cx - r3..=cx + r3 {
            self.setf(x, c3 - r3, dark);
        }
        for y in c3 - r3 - 4..c3 - r3 {
            for x in cx - r3 + 1..=cx + r3 - 1 {
                self.setf(x, y, if y == c3 - r3 - 2 { red } else { argb(0xFF1C_1C26) });
            }
        }
    }

    fn ball(&mut self, cx: i32, cy: i32, r: i32) {
        for y in -r..=r {
            for x in -r..=r {
                if x * x + y * y <= r * r + r / 2 {
                    let shade = (-x as f64 - y as f64 * 0.6) / r as f64;
                    let c = if shade > 0.45 {
                        argb(0xFFB8_C6EA)
                    } else if shade > 0.1 {
                        argb(0xFFE2_EAFF)
                    } else {
                        argb(0xFFFF_FFFF)
                    };
                    self.setf(cx + x, cy + y, c);
                }
            }
        }
    }

    fn lamp(&mut self, x: i32, ground: i32) {
        let height = 18.max((self.h as f64 * 0.26) as i32);
        let iron = argb(0xFF1B_1D2A);
        for y in ground - height..ground {
            self.setf(x, y, iron);
        }
        self.setf(x - 1, ground - 1, iron);
        self.setf(x + 1, ground - 1, iron);
        self.lamp_x = x;
        self.lamp_y = ground - height - 3;
        let ly = self.lamp_y;
        for y in ly - 2..=ly + 2 {
            for dx in -2i32..=2 {
                let edge = (dx as i32).abs() == 2 || y == ly - 2 || y == ly + 2;
                self.setf(x + dx, y, if edge { iron } else { argb(0xFFFF_DE8A) });
            }
        }
        self.setf(x, ly - 3, iron);
        for dx in -3i32..=3 {
            self.setf(x + dx, ly - 3 - if dx.abs() < 2 { 1 } else { 0 }, argb(0xFFF2_F6FF)); // snow on the lamp's hood
        }
        // Its pool of light on the snow.
        for y in ground..ground + 6 {
            for dx in -12..=12 {
                let fall = 1.0 - hypot(dx as f64 / 12.0, (y - ground) as f64 / 5.0);
                let d = (BAYER[((y & 3) * 4 + ((x + dx) & 3)) as usize] as f64 + 0.5) / 16.0;
                if fall > 0.0 && fall > d * 0.9 {
                    let c = mix(self.getf(x + dx, y), argb(0xFFFF_D58A), 0.35);
                    self.setf(x + dx, y, c);
                }
            }
        }
    }

    fn christmas_tree(&mut self, cx: i32, base: i32, height: i32, random: &mut SplittableRandom) {
        let top = base - height;
        self.pine(cx, base, height, argb(0xFF13_402E), argb(0xFF22_603F), argb(0xFFF2_F6FF));
        let crown = height - 1.max(height / 9);
        let tiers = 4;
        let max_half = height as f64 * 0.36;
        let half_at = |rel: f64, minus: i32| -> i32 {
            let tier = rel * tiers as f64;
            let frac = tier - (tier as i32) as f64;
            round(max_half * ((tier as i32) + 1) as f64 / tiers as f64 * (0.4 + 0.6 * frac)) as i32 - minus
        };
        // Five strands of lights wound downwards, baubles in between.
        for strand in 0..5 {
            let start_rel = 0.12 + strand as f64 * 0.17;
            for i in 0..9 {
                let rel = start_rel + i as f64 * 0.018;
                if rel >= 0.97 {
                    break;
                }
                let row = (rel * crown as f64) as i32;
                let half_w = half_at(rel, 0);
                let x = cx - half_w + 1 + round(i as f64 / 8.0 * (half_w * 2 - 2) as f64) as i32;
                let phase = random.next_int_bound(6283);
                self.tree_lights.push([x, top + row, (strand + i) % LIGHTS.len() as i32, phase]);
            }
        }
        for i in 0..9 {
            let rel = 0.25 + random.next_double() * 0.7;
            let row = (rel * crown as f64) as i32;
            let half_w = half_at(rel, 1);
            let x = cx + round((random.next_double() * 2.0 - 1.0) * 1.max(half_w - 1) as f64) as i32;
            let c = [argb(0xFFD8_283A), argb(0xFFE8_B83A), argb(0xFF3A_7AE0), argb(0xFFC0_C8D8)][i % 4];
            self.setf(x, top + row, c);
            self.setf(x + 1, top + row, c);
            self.setf(x, top + row + 1, shade(c, 0.7));
            self.setf(x + 1, top + row + 1, shade(c, 0.8));
            self.setf(x + 1, top + row, mix(c, argb(0xFFFF_FFFF), 0.5));
        }
        self.star_x = cx;
        self.star_y = top - 2;
        // Presents under the tree.
        let gifts = [
            [-10, 6, 5, argb(0xFFC8_283A), argb(0xFFF0_D060)],
            [-4, 5, 4, argb(0xFF2F_7ADF), argb(0xFFF2_F6FF)],
            [5, 7, 6, argb(0xFF2F_9A5A), argb(0xFFE8_283A)],
            [12, 5, 4, argb(0xFFE8_B83A), argb(0xFFC8_283A)],
        ];
        for g in gifts {
            let gx = cx + g[0];
            for y in base - g[2]..base {
                for x in gx..gx + g[1] {
                    let ribbon = x == gx + g[1] / 2 || y == base - g[2] / 2 - 1;
                    self.setf(x, y, if ribbon { g[4] } else if x == gx + g[1] - 1 { shade(g[3], 0.75) } else { g[3] });
                }
            }
            self.setf(gx + g[1] / 2 - 1, base - g[2] - 1, g[4]);
            self.setf(gx + g[1] / 2 + 1, base - g[2] - 1, g[4]);
        }
    }

    fn string_lights(&mut self) {
        let (w, h) = (self.w, self.h);
        let spans = 5;
        for s in 0..spans {
            let x0 = s * w / spans;
            let x1 = (s + 1) * w / spans;
            let sag = 4.max(h / 22);
            let mut index = 0;
            for x in x0..=x1 {
                let u = (x - x0) as f64 / 1.max(x1 - x0) as f64;
                let y = 2 + round(sag as f64 * 4.0 * u * (1.0 - u)) as i32;
                self.setf(x, y, argb(0xFF1A_1C26));
                if (x - x0) % 6 == 3 {
                    self.garland.push([x, y + 1, index % LIGHTS.len() as i32]);
                    index += 1;
                }
            }
        }
    }

    // ---- frames ----

    /// Advances by `dt` seconds; `spark` gives the smoke puffs their seed (Java: `Math.random() * 10`).
    pub fn tick(&mut self, dt: f64, mut spark: impl FnMut() -> f64) {
        let (w, h) = (self.w as f64, self.h as f64);
        self.t += dt;
        let t = self.t;
        for f in self.flakes.iter_mut() {
            let f = &mut f.0;
            f[1] += f[2] * dt;
            f[0] += ((t * (0.6 + f[3] * 0.2) + f[4]).sin() * (0.6 + f[3] * 0.5) + 1.1 + f[3] * 0.5) * dt;
            if f[1] >= h {
                f[1] -= h + 2.0;
            }
            if f[0] >= w {
                f[0] -= w;
            }
        }
        self.next_smoke -= dt;
        if self.next_smoke <= 0.0 {
            self.next_smoke = 0.45;
            for c in &self.chimneys {
                self.smoke.push([c[0] as f64, c[1] as f64, 0.0, spark() * 10.0]);
            }
        }
        for i in (0..self.smoke.len()).rev() {
            let p = &mut self.smoke[i];
            p[2] += dt;
            p[1] -= 3.2 * dt;
            p[0] += (1.4 + (p[2] * 1.3 + p[3]).sin() * 0.8) * dt;
            if p[2] > 6.0 {
                self.smoke.remove(i);
            }
        }
        self.draw();
    }

    /// The test hook: no smoke for the next 100 s.
    pub fn hold_smoke(&mut self) {
        self.next_smoke = 100.0;
    }

    pub fn first_tick(&mut self) -> bool {
        std::mem::replace(&mut self.first_tick, false)
    }

    pub fn draw(&mut self) {
        let (w, h, t) = (self.w, self.h, self.t);
        self.frame.copy_from_slice(&self.sky);
        self.aurora();
        for k in 0..self.stars.len() {
            let s = self.stars[k];
            let v = s[2] as f64 / 100.0 * (0.55 + 0.45 * (t * (0.8 + (s[3] % 7) as f64 * 0.25) + s[3] as f64 / 100.0).sin());
            let i = (s[1] * w + s[0]) as usize;
            self.frame[i] = mix(self.frame[i], argb(0xFFF4_F0FF), (v * 4.0).floor() / 4.0);
            if s[4] == 1 && v > 0.5 {
                let arm = mix(self.frame[i], argb(0xFFF4_F0FF), v * 0.45);
                self.put(s[0] - 1, s[1], arm);
                self.put(s[0] + 1, s[1], arm);
                self.put(s[0], s[1] - 1, arm);
                self.put(s[0], s[1] + 1, arm);
            }
        }
        self.sleigh();
        let far = self.far_mountain.clone();
        let near = self.near_mountain.clone();
        self.mountains(&far, t * 0.5, argb(0xFF2B_3470), argb(0xFF38_438A), argb(0xFFB6_C2EC));
        self.mountains(&near, t * 1.1, argb(0xFF1E_2655), argb(0xFF27_326A), argb(0xFFD2_DCF6));
        for i in 0..self.frame.len() {
            let c = self.front[i];
            if c != 0 {
                self.frame[i] = c;
            }
        }
        self.lights();
        for k in 0..self.smoke.len() {
            let p = self.smoke[k];
            let a = (1.0 - p[2] / 6.0) * 0.42;
            let size = if p[2] > 2.5 { 2 } else { 1 };
            for y in 0..size {
                for x in 0..size {
                    self.blend(p[0] as i32 + x, p[1] as i32 + y, argb(0xFFB8_C0D8), a);
                }
            }
        }
        for k in 0..self.flakes.len() {
            let f = self.flakes[k].0;
            let (x, y, layer) = (f[0] as i32, f[1] as i32, f[3] as i32);
            if layer == 0 {
                self.blend(x, y, argb(0xFFDD_E6FF), 0.45);
            } else if layer == 1 {
                self.blend(x, y, argb(0xFFFF_FFFF), 0.85);
            } else {
                self.blend(x, y, argb(0xFFFF_FFFF), 0.95);
                self.blend(x + 1, y, argb(0xFFFF_FFFF), 0.6);
                self.blend(x, y + 1, argb(0xFFFF_FFFF), 0.6);
                self.blend(x + 1, y + 1, argb(0xFFE6_EEFF), 0.4);
            }
        }
        let _ = h;
    }

    fn aurora(&mut self) {
        let (w, h, t) = (self.w, self.h as f64, self.t);
        let base_y = h * 0.2;
        for x in 0..w {
            let xf = x as f64;
            let center = base_y + (xf * 0.021 + t * 0.23).sin() * h * 0.06 + (xf * 0.053 - t * 0.15).sin() * h * 0.025;
            let mut strength = ((xf * 0.012 + t * 0.11).sin() * 0.6 + 0.4).max(0.0);
            // Soft vertical curtains that slide along slowly.
            strength *= 0.6 + 0.4 * (0.5 + 0.5 * (xf * 0.17 + t * 0.5).sin()) * (0.6 + 0.4 * (xf * 0.043 - t * 0.31).sin());
            if strength <= 0.02 {
                continue;
            }
            let height = h * (0.13 + 0.05 * (xf * 0.031 + t * 0.2).sin());
            let y0 = (center - height) as i32;
            let y1 = (center + h * 0.02) as i32;
            for y in 0.max(y0)..(self.h).min(y1) {
                let rel = (y - y0) as f64 / (y1 - y0) as f64;
                let fall = if rel < 0.85 { (rel / 0.85).powf(2.2) } else { 1.0 - (rel - 0.85) / 0.15 * 0.7 };
                let mut a = strength * fall * 0.3;
                let d = (Self::bayer(x, y) as f64 + 0.5) / 16.0;
                a = ((a + d * 0.04) * 12.0).floor() / 12.0;
                if a > 0.0 {
                    let c = if rel < 0.5 {
                        mix(argb(0xFF6A_5CFF), argb(0xFF3F_E0C8), rel / 0.5)
                    } else {
                        mix(argb(0xFF3F_E0C8), argb(0xFF5C_FFA0), (rel - 0.5) / 0.5)
                    };
                    let i = (y * w + x) as usize;
                    self.frame[i] = mix(self.frame[i], c, a);
                }
            }
        }
    }

    fn mountains(&mut self, heights: &[i32], offset: f64, body: i32, lit: i32, snow: i32) {
        let (w, h) = (self.w, self.h);
        let shift = offset as i32;
        for x in 0..w {
            let src = (x + shift).rem_euclid(w);
            let top = heights[src as usize];
            let prev = heights[(src - 1).rem_euclid(w) as usize];
            let bottom = (h as f64 * 0.8) as i32;
            for y in 0.max(top)..h.min(bottom) {
                let depth = y - top;
                let c = if depth < 2 || depth < 4 && ((x + y) & 1) == 0 {
                    snow
                } else if top < prev {
                    lit
                } else {
                    body
                };
                self.frame[(y * w + x) as usize] = c;
            }
        }
    }

    fn lights(&mut self) {
        let (w, t) = (self.w, self.t);
        for win in self.windows.clone() {
            let flicker = 0.85 + 0.15 * (t * 7.3 + win[0] as f64 * 0.7).sin() * (t * 3.1 + win[1] as f64).sin();
            let glow = mix(argb(0xFFB8_6A2A), argb(0xFFFF_D98A), flicker);
            for y in win[1]..win[1] + win[3] {
                for x in win[0]..win[0] + win[2] {
                    let frame_bar = x == win[0] + win[2] / 2 || y == win[1] + win[3] / 2;
                    let c = if frame_bar {
                        argb(0xFF3A_2418)
                    } else if y == win[1] {
                        mix(glow, argb(0xFFFF_F2C8), 0.4)
                    } else {
                        glow
                    };
                    self.put(x, y, c);
                }
            }
        }
        for l in self.tree_lights.clone() {
            let phase = l[3] as f64 / 1000.0;
            let on = (t * 2.2 + phase).sin() > -0.35;
            let c = LIGHTS[((l[2] + (t / 2.5) as i32) % LIGHTS.len() as i32) as usize];
            if on {
                self.put(l[0], l[1], c);
                self.blend(l[0] - 1, l[1], c, 0.35);
                self.blend(l[0] + 1, l[1], c, 0.35);
                self.blend(l[0], l[1] - 1, c, 0.3);
                self.blend(l[0], l[1] + 1, c, 0.3);
            } else {
                self.put(l[0], l[1], shade(c, 0.35));
            }
        }
        let chase = (t * 3.0) as i32;
        for (i, g) in self.garland.clone().into_iter().enumerate() {
            let on = (i as i32 + chase) % 4 != 0;
            let c = LIGHTS[g[2] as usize];
            self.put(g[0], g[1], if on { c } else { shade(c, 0.4) });
            self.put(g[0], g[1] + 1, if on { mix(c, argb(0xFFFF_FFFF), 0.25) } else { shade(c, 0.3) });
            if on {
                self.blend(g[0] - 1, g[1], c, 0.3);
                self.blend(g[0] + 1, g[1], c, 0.3);
                self.blend(g[0], g[1] + 2, c, 0.35);
            }
        }
        // The street lamp's halo and the tree's star.
        let lamp_glow = 0.3 + 0.04 * (t * 5.0).sin();
        self.halo(self.lamp_x, self.lamp_y, 7, argb(0xFFFF_D58A), lamp_glow);
        let twinkle = 0.55 + 0.45 * (t * 2.6).sin();
        self.halo(self.star_x, self.star_y, 6, argb(0xFFFF_E27A), 0.25 + twinkle * 0.25);
        let gold = argb(0xFFFF_D84A);
        let bright = mix(gold, argb(0xFFFF_FFFF), twinkle * 0.6);
        let (sx, sy) = (self.star_x, self.star_y);
        self.put(sx, sy, bright);
        for i in 1..=2 {
            self.put(sx - i, sy, gold);
            self.put(sx + i, sy, gold);
            self.put(sx, sy - i, gold);
            self.put(sx, sy + i, gold);
        }
        let dim = shade(gold, 0.8);
        self.put(sx - 1, sy - 1, dim);
        self.put(sx + 1, sy - 1, dim);
        self.put(sx - 1, sy + 1, dim);
        self.put(sx + 1, sy + 1, dim);
        if twinkle > 0.8 {
            let at = |s: &Scene, x: i32, y: i32| s.frame[(y * w + x) as usize];
            let c = mix(at(self, sx, 0.max(sy - 3)), argb(0xFFFF_FFFF), 0.7);
            self.put(sx, sy - 3, c);
            let c = mix(at(self, 0.max(sx - 3), sy), argb(0xFFFF_FFFF), 0.5);
            self.put(sx - 3, sy, c);
            let c = mix(at(self, (w - 1).min(sx + 3), sy), argb(0xFFFF_FFFF), 0.5);
            self.put(sx + 3, sy, c);
        }
    }

    fn halo(&mut self, cx: i32, cy: i32, r: i32, color: i32, strength: f64) {
        let (w, h) = (self.w, self.h);
        for y in cy - r..=cy + r {
            for x in cx - r..=cx + r {
                let d = hypot((x - cx) as f64, (y - cy) as f64) / r as f64;
                if d < 1.0 && x >= 0 && y >= 0 && x < w && y < h {
                    let dith = (Self::bayer(x, y) as f64 + 0.5) / 16.0;
                    let a = (((1.0 - d) * (1.0 - d) * strength + dith * 0.06) * 6.0).floor() / 6.0;
                    if a > 0.0 {
                        let i = (y * w + x) as usize;
                        self.frame[i] = mix(self.frame[i], color, a);
                    }
                }
            }
        }
    }

    /// Every ~40 s a sleigh with reindeer crosses the sky (right to left) - a silhouette with one red nose.
    fn sleigh(&mut self) {
        let (w, h, t) = (self.w as f64, self.h as f64, self.t);
        let period = 42.0;
        let phase = (t + 42.0 - self.sleigh_at) % period;
        let duration = 16.0;
        if phase > duration {
            return;
        }
        let u = phase / duration;
        let x = round(w + 30.0 - u * (w + 70.0)) as i32;
        let y = round(h * 0.12 + (u * std::f64::consts::PI * 2.0).sin() * 3.0 + u * h * 0.05) as i32;
        let c = argb(0xFF0A_0D20);
        let art = [
            "..........#.#.......#.#.......#.#.....",
            "r#.......##.##.....##.##.....##.##....",
            "####....######....######....######....",
            ".#.#....#....#....#....#....#....#.#..",
            "................................#####.",
            "................................######",
            "................................#..#..",
        ];
        for (row, line) in art.iter().enumerate() {
            for (col, ch) in line.chars().enumerate() {
                if ch == '#' {
                    self.put(x + col as i32, y + row as i32, c);
                } else if ch == 'r' {
                    self.put(x + col as i32, y + row as i32, argb(0xFFFF_3A3A));
                }
            }
        }
        // The reins: a thin line from the sleigh to the first reindeer.
        for col in (4..33).step_by(2) {
            self.put(x + col, y + 3, c);
        }
    }

    /// The frame as a picture.
    pub fn image(&self) -> Option<Image> {
        let pixels: Vec<u32> = self.frame.iter().map(|&p| p as u32).collect();
        Image::from_argb(self.w as usize, self.h as usize, &pixels)
    }
}

/// `new ChristmasScene(w, h)` as a node for `RidgelineView::set_winter_scene`: the picture, its 30 fps timeline.
pub fn winter(ui: &mut Ui, w: f64, h: f64) -> Winter {
    let scene = Rc::new(RefCell::new(Scene::new(w, h)));
    let (iw, ih) = {
        let s = scene.borrow();
        (s.w, s.h)
    };
    let view = ui.image_view(scene.borrow().image());
    ui.set_smooth(view, false);
    ui.set_fit_width(view, (iw * S) as f64);
    ui.set_fit_height(view, (ih * S) as f64);
    let node = ui.pane(&[view]);
    ui.set_mouse_transparent(node, true);
    let last = Rc::new(std::cell::Cell::new(None::<std::time::Instant>));
    let s = scene.clone();
    let tick = ui.timeline(vec![KeyFrame::new(1000.0 / 30.0, vec![]).with_action(move |ui| {
        let now = std::time::Instant::now();
        let dt = last.replace(Some(now)).map_or(1.0 / 30.0, |l| now.duration_since(l).as_secs_f64().min(0.1));
        let image = {
            let mut s = s.borrow_mut();
            s.tick(dt, rand_unit);
            s.image()
        };
        ui.set_image(view, image);
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    let ground = scene.borrow().player_ground_y();
    Winter { node, animations: vec![tick], player_x: PLAYER_X, ground_y: ground }
}

/// `Math.random()`
fn rand_unit() -> f64 {
    crate::emote_figure::random()
}
