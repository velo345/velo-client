//! Port of `ui/glass/PixelScenes`: the eight pixel backdrops, same arithmetic as the Java so the pixels match.

use std::collections::HashMap;

include!("scene_data.rs");

pub const W: usize = 1280;
pub const H: usize = 800;
const WI: i32 = W as i32;
const HI: i32 = H as i32;

/// Straight ARGB layers; the animated ones are transparent where empty.
pub struct Scene {
    pub base: Vec<u32>,
    pub twinkle_a: Option<Vec<u32>>,
    pub twinkle_b: Option<Vec<u32>>,
    pub shooting: Option<Vec<u32>>,
    pub drift: Option<Vec<u32>>,
}

#[derive(Clone, Copy, Debug)]
pub struct Info {
    pub id: &'static str,
    pub name: &'static str,
    pub swatch: u32,
}

pub const ALL: [Info; 8] = [
    Info { id: "space", name: "Red space", swatch: 0xFFE0473C },
    Info { id: "nether", name: "Crimson Nether", swatch: 0xFFB01C2C },
    Info { id: "sunset", name: "Pixel sunset", swatch: 0xFFD95A34 },
    Info { id: "ocean", name: "Blue nebula", swatch: 0xFF3C8CE0 },
    Info { id: "aurora", name: "Aurora pines", swatch: 0xFF3CE08C },
    Info { id: "sakura", name: "Sakura dusk", swatch: 0xFFFF7EB6 },
    Info { id: "amethyst", name: "Amethyst depths", swatch: 0xFF9A5CFF },
    Info { id: "snow", name: "Moonlit snow", swatch: 0xFFE8E8F0 },
];

pub const DEFAULT: &str = "sunset";

pub fn info(id: &str) -> Info {
    ALL.iter().copied().find(|i| i.id == id).unwrap_or(ALL[0])
}

pub fn render(id: Option<&str>) -> Scene {
    match id.unwrap_or(DEFAULT) {
        "nether" => nether(&NETHER_CRIMSON),
        "amethyst" => nether(&NETHER_AMETHYST),
        "sunset" => ridge(&RIDGE_SUNSET),
        "sakura" => ridge(&RIDGE_SAKURA),
        "aurora" => ridge(&RIDGE_AURORA),
        "snow" => ridge(&RIDGE_SNOW),
        "ocean" => space(&SPACE_OCEAN),
        _ => space(&SPACE_RED),
    }
}

// ------------------------------------------------------------------ painting helpers

const BAYER: [[i32; 4]; 4] = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]];

fn bayer(x: i32, y: i32, p: i32) -> f64 {
    BAYER[((y / p) & 3) as usize][((x / p) & 3) as usize] as f64 / 16.0 - 0.47
}

/// Java's `Math.round`.
fn jround(v: f64) -> i32 {
    let f = v.floor();
    (if v - f >= 0.5 { f + 1.0 } else { f }) as i32
}

fn floor(v: f64) -> i32 {
    v.floor() as i32
}

struct Rng {
    s: i64,
}

impl Rng {
    fn new(seed: i64) -> Rng {
        Rng { s: seed }
    }
    fn next(&mut self) -> f64 {
        self.s = self.s.wrapping_mul(1103515245).wrapping_add(12345) & 0x7fffffff;
        self.s as f64 / 0x7fffffff_i64 as f64
    }
}

struct Noise {
    t: Vec<f64>,
}

impl Noise {
    fn new(r: &mut Rng) -> Noise {
        Noise { t: (0..4096).map(|_| r.next()).collect() }
    }
    fn at(&self, i: i32, j: i32) -> f64 {
        self.t[(((j & 63) << 6) | (i & 63)) as usize]
    }
    fn noise(&self, x: f64, y: f64) -> f64 {
        let (i, j) = (floor(x), floor(y));
        let (fx, fy) = (x - i as f64, y - j as f64);
        let (sx, sy) = (fx * fx * (3.0 - 2.0 * fx), fy * fy * (3.0 - 2.0 * fy));
        let a = self.at(i, j) + (self.at(i + 1, j) - self.at(i, j)) * sx;
        let b = self.at(i, j + 1) + (self.at(i + 1, j + 1) - self.at(i, j + 1)) * sx;
        a + (b - a) * sy
    }
    fn fbm4(&self, x: f64, y: f64) -> f64 {
        (self.noise(x, y) + 0.5 * self.noise(x * 2.1 + 17.0, y * 2.1 + 9.0) + 0.25 * self.noise(x * 4.3 + 5.0, y * 4.3 + 31.0) + 0.125 * self.noise(x * 8.7, y * 8.7))
            / 1.875
    }
    fn fbm3(&self, x: f64, y: f64) -> f64 {
        (self.noise(x, y) + 0.5 * self.noise(x * 2.1 + 17.0, y * 2.1 + 9.0) + 0.25 * self.noise(x * 4.3 + 5.0, y * 4.3 + 31.0)) / 1.75
    }
}

#[derive(Clone, Copy, PartialEq)]
enum Kind {
    Static,
    TwinkleA,
    TwinkleB,
    Shooting,
    Drift,
}

struct Canvas {
    base: Vec<u32>,
    cells: HashMap<String, Vec<[i32; 4]>>,
    order: Vec<(String, i32, f64, Kind)>,
}

impl Canvas {
    fn new() -> Canvas {
        Canvas { base: vec![0; W * H], cells: HashMap::new(), order: Vec::new() }
    }
    fn rect(&mut self, key: &str, x: i32, y: i32, w: i32, h: i32) {
        match self.cells.get_mut(key) {
            Some(list) => list.push([x, y, w, h]),
            None => {
                self.cells.insert(key.to_string(), vec![[x, y, w, h]]);
            }
        }
    }
    fn put(&mut self, key: &str, x: i32, y: i32, p: i32) {
        self.rect(key, x, y, p, p);
    }
    fn layer(&mut self, key: &str, rgb: i32, alpha: f64) {
        self.layer_kind(key, rgb, alpha, Kind::Static);
    }
    fn layer_kind(&mut self, key: &str, rgb: i32, alpha: f64, kind: Kind) {
        match self.order.iter_mut().find(|o| o.0 == key) {
            Some(o) => *o = (key.to_string(), rgb, alpha, kind),
            None => self.order.push((key.to_string(), rgb, alpha, kind)),
        }
    }

    fn finish(mut self) -> Scene {
        let mut scene = Scene { base: Vec::new(), twinkle_a: None, twinkle_b: None, shooting: None, drift: None };
        for (key, rgb, alpha, kind) in std::mem::take(&mut self.order) {
            let Some(list) = self.cells.get(&key) else { continue };
            let target: &mut Vec<u32> = match kind {
                Kind::TwinkleA => scene.twinkle_a.get_or_insert_with(|| vec![0; W * H]),
                Kind::TwinkleB => scene.twinkle_b.get_or_insert_with(|| vec![0; W * H]),
                Kind::Shooting => scene.shooting.get_or_insert_with(|| vec![0; W * H]),
                Kind::Drift => scene.drift.get_or_insert_with(|| vec![0; W * H]),
                Kind::Static => &mut self.base,
            };
            for c in list {
                fill(target, c[0], c[1], c[2], c[3], rgb, alpha, kind != Kind::Static);
            }
        }
        scene.base = self.base;
        scene
    }

    fn radial(&mut self, cx: f64, cy: f64, r: f64, stops: &[(f64, i32)]) {
        let rr = r * (W as f64).hypot(H as f64) / 2f64.sqrt();
        for y in 0..H {
            for x in 0..W {
                let t = (1f64).min((x as f64 - cx * W as f64).hypot(y as f64 - cy * H as f64) / rr);
                self.base[y * W + x] = gradient(stops, t);
            }
        }
    }

    fn vertical(&mut self, stops: &[(f64, i32)]) {
        for y in 0..H {
            let c = gradient(stops, y as f64 / (H - 1) as f64);
            self.base[y * W..(y + 1) * W].fill(c);
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn fill(dst: &mut [u32], x0: i32, y0: i32, w: i32, h: i32, rgb: i32, alpha: f64, over_transparent: bool) {
    let (x1, y1) = (WI.min(x0 + w), HI.min(y0 + h));
    let (sr, sg, sb) = ((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);
    let a8 = jround(alpha * 255.0);
    for y in y0.max(0)..y1 {
        let row = y as usize * W;
        for x in x0.max(0)..x1 {
            let d = dst[row + x as usize];
            let (dr, dg, db) = (((d >> 16) & 255) as i32, ((d >> 8) & 255) as i32, (d & 255) as i32);
            if over_transparent {
                // premultiplied "over" onto a possibly transparent layer
                let da = (d >> 24) as i32;
                let oa = a8 + da * (255 - a8) / 255;
                if oa == 0 {
                    continue;
                }
                let r = (sr * a8 + dr * da * (255 - a8) / 255) / oa;
                let g = (sg * a8 + dg * da * (255 - a8) / 255) / oa;
                let b = (sb * a8 + db * da * (255 - a8) / 255) / oa;
                dst[row + x as usize] = ((oa << 24) | (r << 16) | (g << 8) | b) as u32;
            } else {
                let r = (sr * a8 + dr * (255 - a8)) / 255;
                let g = (sg * a8 + dg * (255 - a8)) / 255;
                let b = (sb * a8 + db * (255 - a8)) / 255;
                dst[row + x as usize] = 0xFF00_0000 | ((r << 16) | (g << 8) | b) as u32;
            }
        }
    }
}

fn gradient(stops: &[(f64, i32)], t: f64) -> u32 {
    for i in 1..stops.len() {
        if t <= stops[i].0 {
            let span = stops[i].0 - stops[i - 1].0;
            let f = if span <= 0.0 { 1.0 } else { (t - stops[i - 1].0) / span };
            return mix(stops[i - 1].1 as u32, stops[i].1 as u32, f);
        }
    }
    0xFF00_0000 | stops[stops.len() - 1].1 as u32
}

pub fn mix(a: u32, b: u32, f: f64) -> u32 {
    let channel = |shift: u32| jround(((a >> shift) & 255) as f64 * (1.0 - f) + ((b >> shift) & 255) as f64 * f) as u32;
    0xFF00_0000 | (channel(16) << 16) | (channel(8) << 8) | channel(0)
}

// ------------------------------------------------------------------ space (red / blue)

struct Space {
    seed: i64,
    sky: &'static [(f64, i32)],
    mag1: i32,
    mag2: i32,
    neb: [i32; 5],
    dust: i32,
    star: i32,
    tw1: i32,
    tw2: i32,
    shoot: i32,
    halo: i32,
    ring_b: [i32; 3],
    planet: [i32; 6],
    ring_f: [i32; 3],
    moon: [i32; 5],
    glow1: i32,
    glow2: i32,
    ground: [i32; 4],
    cr0: i32,
    cr1: i32,
    planet_x: i32,
    planet_y: i32,
}

fn space(s: &Space) -> Scene {
    let mut c = Canvas::new();
    let mut r = Rng::new(s.seed);
    let n = Noise::new(&mut r);
    let right = s.planet_x > 640;
    c.radial(if right { 0.68 } else { 0.3 }, 0.36, 0.85, s.sky);
    let p8 = 8;
    for y in (0..HI).step_by(8) {
        for x in (0..WI).step_by(8) {
            let (xf, yf) = (x as f64, y as f64);
            let diag = if right { 60.0 + xf * 0.42 } else { 520.0 - xf * 0.36 };
            let off = (yf - diag) / 230.0;
            let band = (-off * off).exp();
            let v = n.fbm4(xf / 230.0, yf / 230.0) * (0.35 + band * 0.95) + bayer(x, y, p8) * 0.07;
            let m = n.fbm4(xf / 170.0 + 40.0, yf / 170.0 + 12.0) * (0.3 + band * 0.9) + bayer(x, y, p8) * 0.07;
            if m > 0.66 {
                c.put(if m > 0.76 { "mag2" } else { "mag1" }, x, y, p8);
            }
            if v > 0.5 {
                let key = if v > 0.83 {
                    "n5"
                } else if v > 0.75 {
                    "n4"
                } else if v > 0.67 {
                    "n3"
                } else if v > 0.59 {
                    "n2"
                } else {
                    "n1"
                };
                c.put(key, x, y, p8);
            }
        }
    }
    for _ in 0..240 {
        let x = (r.next() * 320.0) as i32 * 4;
        let y = (r.next() * 170.0) as i32 * 4;
        c.put("dust", x, y, 4);
    }
    for _ in 0..60 {
        let x = (r.next() * 320.0) as i32 * 4;
        let y = (r.next() * 160.0) as i32 * 4;
        c.put("star", x, y, 4);
    }
    for i in 0..14 {
        let x = (r.next() * 316.0) as i32 * 4 + 4;
        let y = (r.next() * 150.0) as i32 * 4 + 4;
        let k = if i % 2 == 1 { "tw1" } else { "tw2" };
        for (dx, dy) in [(0, 0), (-4, 0), (4, 0), (0, -4), (0, 4)] {
            c.put(k, x + dx, y + dy, 4);
        }
        if i % 3 == 0 {
            for (dx, dy) in [(-8, 0), (8, 0), (0, -8), (0, 8)] {
                c.put(k, x + dx, y + dy, 4);
            }
        }
    }
    for i in 0..16 {
        c.put(if i < 3 { "shootHead" } else { "shoot" }, 300 - i * 8, 70 - i * 4, 4);
    }

    let (cx, cy, big_r, p) = (s.planet_x, s.planet_y, 148.0, 4);
    let lx = if right { -0.58 } else { 0.58 };
    let (ly, lz) = (-0.42, 0.70);
    let ang: f64 = if right { -0.34 } else { 0.3 };
    let (ca, sa, k) = (ang.cos(), ang.sin(), 0.27);
    let mut y = cy - 340;
    while y < cy + 340 {
        let mut x = cx - 340;
        while x < cx + 340 {
            let (ccx, ccy) = (x as f64 + p as f64 / 2.0, y as f64 + p as f64 / 2.0);
            let (dx, dy) = ((ccx - cx as f64) / big_r, (ccy - cy as f64) / big_r);
            let d2 = dx * dx + dy * dy;
            let u = (ccx - cx as f64) * ca + (ccy - cy as f64) * sa;
            let vv = -(ccx - cx as f64) * sa + (ccy - cy as f64) * ca;
            let rr = (u * u + (vv / k) * (vv / k)).sqrt() / big_r;
            let in_ring = !(rr < 1.32 || rr > 2.15 || (rr > 1.66 && rr < 1.73));
            let front = vv > 0.0;
            let tone = if rr < 1.66 {
                if rr < 1.48 {
                    2
                } else {
                    1
                }
            } else if rr < 1.95 {
                1
            } else {
                0
            };
            if d2 <= 1.0 {
                if in_ring && front {
                    c.put(&format!("ringF{tone}"), x, y, p);
                    x += p;
                    continue;
                }
                let nz = (1.0 - d2).sqrt();
                let lam = (0f64).max(dx * lx + dy * ly + nz * lz);
                let lat = dy * 0.94 + dx * 0.34 + 0.09 * n.fbm4(ccx / 40.0, ccy / 18.0);
                let stripe = (lat * 19.0).sin() * 0.5 + 0.5;
                let su = (ccx - cx as f64 + 26.0) * ca + (ccy - cy as f64 - 18.0) * sa;
                let sv = -(ccx - cx as f64 + 26.0) * sa + (ccy - cy as f64 - 18.0) * ca;
                let sr = (su * su + (sv / k) * (sv / k)).sqrt() / big_r;
                let shadow = if sv > 0.0 && sr > 1.32 && sr < 1.66 && dy > -0.2 { 0.22 } else { 0.0 };
                let mut t = lam * 0.92 + stripe * 0.16 - shadow + bayer(x, y, p) * 0.12;
                if d2 > 0.86 && lam > 0.25 {
                    t += 0.12;
                }
                c.put(&format!("pl{}", floor(t * 6.0).clamp(0, 5)), x, y, p);
            } else if in_ring {
                c.put(&format!("{}{tone}", if front { "ringF" } else { "ringB" }), x, y, p);
            } else if d2 < 1.12 && (dx * lx + dy * ly) > 0.1 {
                c.put("halo", x, y, p);
            }
            x += p;
        }
        y += p;
    }
    let mx = if right { 238 } else { 1060 };
    let (my, mr) = (196, 42);
    let mut y = my - mr;
    while y < my + mr {
        let mut x = mx - mr;
        while x < mx + mr {
            let (dx, dy) = ((x + 2 - mx) as f64 / mr as f64, (y + 2 - my) as f64 / mr as f64);
            let d2 = dx * dx + dy * dy;
            if d2 <= 1.0 {
                let nz = (1.0 - d2).sqrt();
                let mut t = (0f64).max(dx * 0.62 + dy * -0.38 + nz * 0.68) + bayer(x, y, p) * 0.14;
                if n.fbm4(x as f64 / 14.0 + 90.0, y as f64 / 14.0) > 0.6 {
                    t -= 0.18;
                }
                c.put(&format!("mo{}", floor(t * 5.0).clamp(0, 4)), x, y, p);
            }
            x += p;
        }
        y += p;
    }
    let (hx, hy, hr) = (560.0, 3020.0, 2380.0);
    let craters: [[i32; 4]; 6] = [[180, 742, 70, 16], [470, 700, 46, 10], [820, 760, 96, 20], [1110, 716, 54, 12], [1240, 780, 70, 16], [330, 790, 40, 9]];
    for y in (560..HI).step_by(8) {
        for x in (0..WI).step_by(8) {
            let dist = (x as f64 + 4.0 - hx).hypot(y as f64 + 4.0 - hy);
            if dist > hr {
                let g = dist - hr;
                if g < 18.0 + bayer(x, y, p8) * 10.0 {
                    c.put("glow2", x, y, p8);
                } else if g < 54.0 + bayer(x, y, p8) * 24.0 {
                    c.put("glow1", x, y, p8);
                }
                continue;
            }
            let depth = hr - dist;
            let mut key = if depth < 9.0 {
                "gr3"
            } else if depth < 30.0 + bayer(x, y, p8) * 16.0 {
                "gr2"
            } else if n.fbm4(x as f64 / 60.0, y as f64 / 20.0) + bayer(x, y, p8) * 0.1 > 0.58 {
                "gr1"
            } else {
                "gr0"
            };
            for cr in &craters {
                let q = ((x - cr[0]) as f64 / cr[2] as f64).powf(2.0) + ((y - cr[1]) as f64 / cr[3] as f64).powf(2.0);
                if q < 1.0 {
                    key = if y < cr[1] { "cr0" } else { "cr1" };
                } else if q < 1.6 && y < cr[1] {
                    key = "gr2";
                }
            }
            c.put(key, x, y, p8);
        }
    }
    c.layer("mag1", s.mag1, 0.75);
    c.layer("mag2", s.mag2, 0.7);
    for i in 0..5 {
        c.layer(&format!("n{}", i + 1), s.neb[i], if i == 0 { 0.9 } else { 1.0 });
    }
    c.layer("dust", s.dust, 0.35);
    c.layer("star", s.star, 0.9);
    c.layer_kind("tw1", s.tw1, 1.0, Kind::TwinkleA);
    c.layer_kind("tw2", s.tw2, 1.0, Kind::TwinkleB);
    c.layer_kind("shoot", s.shoot, 0.55, Kind::Shooting);
    c.layer_kind("shootHead", 0xffffff, 1.0, Kind::Shooting);
    c.layer("halo", s.halo, 0.32);
    for i in 0..3 {
        c.layer(&format!("ringB{i}"), s.ring_b[i], 0.85);
    }
    for i in 0..6 {
        c.layer(&format!("pl{i}"), s.planet[i], 1.0);
    }
    for i in 0..3 {
        c.layer(&format!("ringF{i}"), s.ring_f[i], 1.0);
    }
    for i in 0..5 {
        c.layer(&format!("mo{i}"), s.moon[i], 1.0);
    }
    c.layer("glow1", s.glow1, 0.22);
    c.layer("glow2", s.glow2, 0.45);
    for i in 0..4 {
        c.layer(&format!("gr{i}"), s.ground[i], 1.0);
    }
    c.layer("cr0", s.cr0, 1.0);
    c.layer("cr1", s.cr1, 1.0);
    c.finish()
}

// ------------------------------------------------------------------ nether / cave (crimson / amethyst)

struct Nether {
    seed: i64,
    sky: &'static [(f64, i32)],
    far1: i32,
    far2: i32,
    far2hi: i32,
    haze1: i32,
    haze2: i32,
    fort: i32,
    fort_lit: i32,
    win: i32,
    rack1: i32,
    rack2: i32,
    nyl1: i32,
    nyl2: i32,
    stem: i32,
    stem_hi: i32,
    cap: i32,
    cap_hi: i32,
    shroom: i32,
    vine: i32,
    ceil: i32,
    ceil_hi: i32,
    gs_halo: i32,
    gs_halo2: i32,
    gs0: i32,
    gs1: i32,
    gs2: i32,
    edge: i32,
    crust: i32,
    lava1: i32,
    lava2: i32,
    lava3: i32,
    spark: i32,
    ember: i32,
    ember2: i32,
    ash: i32,
}

/// One value per 8 px column, snapped to the 8 px grid.
fn cols(f: impl Fn(i32) -> i32) -> Vec<i32> {
    (0..W / 8).map(|i| jround(f(i as i32 * 8) as f64 / 8.0) * 8).collect()
}

fn block(c: &mut Canvas, key: &str, x: i32, y: i32, w: i32, h: i32) {
    let mut yy = y;
    while yy < y + h {
        let mut xx = x;
        while xx < x + w {
            c.put(key, xx, yy, 8);
            xx += 8;
        }
        yy += 8;
    }
}

fn nether(s: &Nether) -> Scene {
    let mut c = Canvas::new();
    let mut r = Rng::new(s.seed);
    let n = Noise::new(&mut r);
    c.radial(0.55, 1.05, 1.05, s.sky);
    let p = 8;
    let far1 = cols(|x| (400.0 - n.fbm3(x as f64 / 160.0, 3.0) * 210.0 - n.noise(x as f64 / 26.0, 7.0) * 40.0) as i32);
    let far2 = cols(|x| (500.0 - n.fbm3(x as f64 / 120.0 + 9.0, 5.0) * 170.0 - n.noise(x as f64 / 20.0, 2.0) * 30.0) as i32);
    for i in 0..far1.len() {
        let x = i as i32 * p;
        let mut y = far1[i];
        while y < 664 {
            c.put("far1", x, y, p);
            y += p;
        }
        let mut y = far2[i];
        while y < 664 {
            c.put(if y < far2[i] + p { "far2hi" } else { "far2" }, x, y, p);
            y += p;
        }
    }
    for y in (480..664).step_by(8) {
        for x in (0..WI).step_by(8) {
            let t = (y - 480) as f64 / 184.0 + bayer(x, y, p) * 0.12;
            if t > 0.3 {
                c.put(if t > 0.68 { "haze2" } else { "haze1" }, x, y, p);
            }
        }
    }
    let (deck_y, deck_x) = (448, 560);
    block(&mut c, "fort", deck_x, deck_y, WI - deck_x, 32);
    for x in (deck_x..WI).step_by(24) {
        c.put("fort", x, deck_y - p, p);
    }
    for x in (deck_x..WI).step_by(8) {
        c.put("fortLit", x, deck_y + 24, p);
    }
    for px in (deck_x + 56..WI).step_by(136) {
        block(&mut c, "fort", px, deck_y + 32, 40, 664 - deck_y - 32);
        for y in (deck_y + 32..664).step_by(8) {
            c.put("fortLit", px, y, p);
        }
        block(&mut c, "fort", px - 16, deck_y + 32, 16, p);
        block(&mut c, "fort", px + 40, deck_y + 32, 16, p);
    }
    block(&mut c, "fort", 1040, 296, 96, deck_y - 296);
    for x in (1040..1136).step_by(24) {
        block(&mut c, "fort", x, 280, 16, 16);
    }
    block(&mut c, "win", 1064, 336, 8, 16);
    block(&mut c, "win", 1104, 336, 8, 16);
    block(&mut c, "win", 1084, 392, 8, 16);
    for y in (296..deck_y).step_by(8) {
        c.put("fortLit", 1040, y, p);
    }
    let cliff = cols(|x| if x < 420 { (360.0 + (x as f64 / 420.0).powf(2.4) * 280.0 + n.noise(x as f64 / 18.0, 11.0) * 24.0) as i32 } else { 900 });
    for i in 0..cliff.len() {
        let x = i as i32 * p;
        if cliff[i] >= 664 {
            continue;
        }
        let mut y = cliff[i];
        while y < 680 {
            let d = (y - cliff[i]) / p;
            let key = if d < 1 {
                "nyl2"
            } else if d < 2 {
                "nyl1"
            } else if n.fbm3(x as f64 / 28.0, y as f64 / 28.0) + bayer(x, y, p) * 0.15 > 0.56 {
                "rack2"
            } else {
                "rack1"
            };
            c.put(key, x, y, p);
            y += p;
        }
    }
    let fungi: [[i32; 3]; 3] = [[96, 96, 56], [240, 64, 40], [16, 48, 32]];
    for f in &fungi {
        let (fx, h, cap_w) = (f[0], f[1], f[2]);
        let base = cliff[(fx / p) as usize];
        block(&mut c, "stem", fx, base - h, 16, h);
        let mut y = base - h;
        while y < base {
            c.put("stemHi", fx, y, p);
            y += p;
        }
        let cy = base - h - 8;
        for dy in (-48..=8).step_by(8) {
            let mut dx = -cap_w;
            while dx <= cap_w + 8 {
                let q = (dx as f64 / cap_w as f64).powf(2.0) + ((dy + 16) as f64 / 40.0).powf(2.0);
                if q <= 1.0 + n.noise((fx + dx) as f64 / 12.0, (cy + dy) as f64 / 12.0) * 0.35 {
                    let k = if n.noise((fx + dx) as f64 / 9.0 + 3.0, (cy + dy) as f64 / 9.0) > 0.78 {
                        "shroom"
                    } else if dy < -24 {
                        "capHi"
                    } else {
                        "cap"
                    };
                    c.put(k, fx + dx, cy + dy, p);
                }
                dx += p;
            }
        }
        for _ in 0..4 {
            let vx = fx - cap_w + 8 + (r.next() * (cap_w * 2 / p) as f64) as i32 * p;
            let len = 3 + (r.next() * 6.0) as i32;
            for k in 0..len {
                c.put("vine", vx, cy + 16 + k * p, p);
            }
        }
    }
    let ceil = cols(|x| (36.0 + n.fbm3(x as f64 / 140.0, 1.0) * 110.0 + n.noise(x as f64 / 14.0, 4.0) * 26.0) as i32);
    for i in 0..ceil.len() {
        let x = i as i32 * p;
        let mut y = 0;
        while y < ceil[i] {
            c.put(if y > ceil[i] - 2 * p { "ceilHi" } else { "ceil" }, x, y, p);
            y += p;
        }
        if r.next() < 0.12 {
            let len = 2 + (r.next() * 7.0) as i32;
            for k in 0..len {
                c.put(if k > len - 2 { "ceilHi" } else { "ceil" }, x, ceil[i] + k * p, p);
            }
        }
    }
    let glows: [[i32; 3]; 4] = [[520, ceil[65] - 4, 34], [880, ceil[110] - 6, 26], [1180, ceil[147] - 6, 20], [700, ceil[87] - 6, 14]];
    for g in &glows {
        let (gx, gy, rad) = (g[0], g[1], g[2]);
        let mut dy = -rad * 2;
        while dy <= rad * 2 {
            let mut dx = -rad * 2;
            while dx <= rad * 2 {
                let q = (dx as f64).hypot(dy as f64) / rad as f64;
                let q2 = (dx as f64 * 1.3).hypot(dy as f64) / rad as f64;
                if q2 < 1.0 - if dy < 0 { 0.0 } else { n.noise((gx + dx) as f64 / 6.0, (gy + dy) as f64 / 6.0) * 0.5 } {
                    let k = if n.noise((gx + dx) as f64 / 5.0 + 4.0, (gy + dy) as f64 / 5.0) > 0.55 {
                        "gs2"
                    } else if q2 > 0.7 {
                        "gs0"
                    } else {
                        "gs1"
                    };
                    c.put(k, gx + dx, gy + dy, p);
                } else if q < 2.2 + bayer(gx + dx, gy + dy, p) * 0.6 {
                    c.put(if q < 1.6 { "gsHalo2" } else { "gsHalo" }, gx + dx, gy + dy, p);
                }
                dx += p;
            }
            dy += p;
        }
    }
    for y in (656..HI).step_by(8) {
        for x in (0..WI).step_by(8) {
            let wave = (x as f64 / 46.0 + y as f64 / 9.0).sin() * 0.5 + 0.5;
            let v = n.fbm3(x as f64 / 70.0, y as f64 / 24.0) * 0.75 + wave * 0.25 + bayer(x, y, p) * 0.12;
            let key = if y < 664 {
                "lavaEdge"
            } else if v > 0.74 {
                "lava3"
            } else if v > 0.58 {
                "lava2"
            } else if v < 0.36 {
                "crust"
            } else {
                "lava1"
            };
            c.put(key, x, y, p);
            if v > 0.8 && r.next() < 0.25 {
                c.put("spark", x + 2, y + 2, 4);
            }
        }
    }
    for i in 0..70 {
        let x = (r.next() * 320.0) as i32 * 4;
        let y = 200 + (r.next() * 105.0) as i32 * 4;
        c.put(if i % 3 != 0 { "ember" } else { "ember2" }, x, y, 4);
    }
    for _ in 0..50 {
        let x = (r.next() * 320.0) as i32 * 4;
        let y = (r.next() * 150.0) as i32 * 4 + 60;
        c.put("ash", x, y, 4);
    }
    c.layer("far1", s.far1, 1.0);
    c.layer("far2", s.far2, 1.0);
    c.layer("far2hi", s.far2hi, 1.0);
    c.layer("haze1", s.haze1, 0.12);
    c.layer("haze2", s.haze2, 0.22);
    c.layer("fort", s.fort, 1.0);
    c.layer("fortLit", s.fort_lit, 1.0);
    c.layer_kind("win", s.win, 1.0, Kind::TwinkleB);
    c.layer("rack1", s.rack1, 1.0);
    c.layer("rack2", s.rack2, 1.0);
    c.layer("nyl1", s.nyl1, 1.0);
    c.layer("nyl2", s.nyl2, 1.0);
    c.layer("stem", s.stem, 1.0);
    c.layer("stemHi", s.stem_hi, 1.0);
    c.layer("cap", s.cap, 1.0);
    c.layer("capHi", s.cap_hi, 1.0);
    c.layer("shroom", s.shroom, 1.0);
    c.layer("vine", s.vine, 0.9);
    c.layer("ceil", s.ceil, 1.0);
    c.layer("ceilHi", s.ceil_hi, 1.0);
    c.layer("gsHalo", s.gs_halo, 0.1);
    c.layer("gsHalo2", s.gs_halo2, 0.18);
    c.layer("gs0", s.gs0, 1.0);
    c.layer("gs1", s.gs1, 1.0);
    c.layer("gs2", s.gs2, 1.0);
    c.layer("lavaEdge", s.edge, 1.0);
    c.layer("crust", s.crust, 1.0);
    c.layer("lava1", s.lava1, 1.0);
    c.layer("lava2", s.lava2, 1.0);
    c.layer("lava3", s.lava3, 1.0);
    c.layer_kind("spark", s.spark, 1.0, Kind::TwinkleA);
    c.layer_kind("ember", s.ember, 0.9, Kind::TwinkleA);
    c.layer_kind("ember2", s.ember2, 0.9, Kind::TwinkleB);
    c.layer("ash", s.ash, 0.35);
    c.finish()
}

// ------------------------------------------------------------------ ridgelines (sunset / sakura / aurora / snow)

#[derive(Clone, Copy, PartialEq)]
enum Extra {
    None,
    Blossom,
    Aurora,
    Snow,
}

struct Ridge {
    /// The sky's colour bands (see `band_stops`).
    bands: &'static [i32],
    dither: i32,
    star: i32,
    sun_glow: i32,
    sun: i32,
    sun_core: i32,
    cloud: i32,
    cloud_light: i32,
    r1: i32,
    r1hi: i32,
    r2: i32,
    r2hi: i32,
    mist: i32,
    r3: i32,
    r4: i32,
    sun_x: i32,
    sun_y: i32,
    moon: bool,
    extra: Extra,
    extra_a: i32,
    extra_b: i32,
    extra_c: i32,
}

fn band_stops(colors: &[i32]) -> Vec<(f64, i32)> {
    let at = [0.0, 0.08, 0.16, 0.23, 0.3, 0.36, 0.41, 0.46, 0.5, 0.54, 0.58, 1.0];
    let mut stops = Vec::new();
    for (i, &c) in colors.iter().enumerate() {
        let end = if i + 1 < colors.len() { at[i + 1] } else { 1.0 };
        stops.push((at[i], c));
        stops.push((end, c));
    }
    stops
}

fn snap(v: f64) -> i32 {
    jround(v / 8.0) * 8
}

fn heights(base: f64, amp: f64, freq: f64, seed: i64) -> Vec<i32> {
    let mut r = Rng::new(seed);
    let ctrl: Vec<f64> = (0..80).map(|_| r.next()).collect();
    let fine: Vec<f64> = (0..260).map(|_| r.next()).collect();
    (0..W / 8 + 1)
        .map(|i| {
            let t = i as f64 / freq;
            let i0 = floor(t);
            let f = t - i0 as f64;
            let s = f * f * (3.0 - 2.0 * f);
            let v = ctrl[i0 as usize] + (ctrl[i0 as usize + 1] - ctrl[i0 as usize]) * s;
            let t2 = i as f64 / (freq / 3.2);
            let j0 = floor(t2);
            let g = t2 - j0 as f64;
            let s2 = g * g * (3.0 - 2.0 * g);
            let v2 = fine[j0 as usize] + (fine[j0 as usize + 1] - fine[j0 as usize]) * s2;
            snap(base - v * amp - v2 * amp * 0.28)
        })
        .collect()
}

fn disc(c: &mut Canvas, key: &str, cx: i32, cy: i32, rad: i32) {
    let mut y = -rad;
    while y < rad {
        let half = snap((0.max(rad * rad - (y + 4) * (y + 4)) as f64).sqrt());
        if half > 0 {
            c.rect(key, cx - half, cy + y, half * 2, 8);
        }
        y += 8;
    }
}

fn cloud(c: &mut Canvas, x: i32, y: i32, w: i32) {
    c.rect("cloud", x, y, w, 8);
    c.rect("cloud", x + 16, y - 8, w - 40, 8);
    c.rect("cloud", x + 32, y - 16, w - 80, 8);
}

fn ridge_fill(c: &mut Canvas, key: &str, hs: &[i32]) {
    for (i, &h) in hs.iter().enumerate() {
        c.rect(key, i as i32 * 8, h, 8, HI - h);
    }
}

fn rim(c: &mut Canvas, key: &str, hs: &[i32], sun_x: i32, snow_caps: bool) {
    for i in 0..hs.len() {
        let (x, y) = (i as i32 * 8, hs[i]);
        let prev = hs[i.saturating_sub(1)];
        let next = hs[(i + 1).min(hs.len() - 1)];
        if snow_caps {
            // a cap on the higher peaks that reaches a little down the slope, with a ragged lower edge
            let line = if key.starts_with("r1") { 420 } else { 468 };
            if y < line {
                let depth = (line - y).min(24 + ((i as i32 * 7 + y / 8) % 3) * 8);
                c.rect(key, x, y, 8, depth);
            }
        } else if (x < sun_x && next <= y) || (x >= sun_x && prev <= y) {
            c.rect(key, x, y, 8, 8);
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn trees(c: &mut Canvas, key: &str, hs: &[i32], seed: i64, count: i32, min_h: i32, max_h: i32, bloom: Option<&str>, snow: Option<&str>) {
    let mut r = Rng::new(seed);
    for _ in 0..count {
        let col = (r.next() * (hs.len() - 2) as f64) as usize;
        let base_y = hs[col];
        let h = snap(min_h as f64 + r.next() * (max_h - min_h) as f64);
        let x = col as i32 * 8;
        if let Some(bloom) = bloom {
            // a round blossom crown on a short trunk
            let trunk = snap(16f64.max(h as f64 * 0.45));
            c.rect(key, x, base_y - trunk, 8, trunk);
            let rad = snap(h as f64 * 0.4 + 10.0);
            let cy = base_y - trunk - rad / 2;
            // a cluster of round puffs: centre, two sides, a top - lit from above, deeper pink below
            let puffs = [[0.0, 0.0, 1.0], [-0.7, 0.25, 0.68], [0.7, 0.25, 0.68], [0.15, -0.65, 0.62], [-0.35, -0.45, 0.5]];
            let low = format!("{bloom}Low");
            let mut dy = -2 * rad;
            while dy <= rad {
                let mut dx = -2 * rad;
                while dx <= 2 * rad {
                    // false = the low shade, true = lit
                    let mut shade: Option<bool> = None;
                    for puff in &puffs {
                        let pr = rad as f64 * puff[2];
                        let (ox, oy) = (dx as f64 - puff[0] * rad as f64, dy as f64 - puff[1] * rad as f64);
                        if ox * ox + oy * oy < pr * pr {
                            let lit = oy < -pr * 0.15 && ox < pr * 0.5;
                            shade = Some(if lit {
                                true
                            } else if shade != Some(true) {
                                false
                            } else {
                                true
                            });
                        }
                    }
                    if let Some(lit) = shade {
                        c.rect(if lit { bloom } else { &low }, x + dx, cy + dy, 8, 8);
                    }
                    dx += 8;
                }
                dy += 8;
            }
            continue;
        }
        for row in 0..h / 8 {
            let half = 0.max(floor((h as f64 / 8.0 - row as f64) * 0.55));
            let y = base_y - (row + 1) * 8;
            c.rect(key, x - half * 8, y, (half * 2 + 1) * 8, 8);
            if let Some(snow) = snow {
                if row >= h / 8 - 2 {
                    c.rect(snow, x - half * 8, y, (half * 2 + 1) * 8, 8);
                }
            }
        }
    }
}

fn ridge(s: &Ridge) -> Scene {
    let mut c = Canvas::new();
    let p = 8;
    c.vertical(&band_stops(s.bands));
    let mut r = Rng::new(7);
    for _ in 0..if s.moon { 150 } else { 70 } {
        let x = snap(r.next() * W as f64);
        let y = snap(r.next() * if s.moon { 380.0 } else { 300.0 });
        let key = if r.next() < 0.35 {
            if r.next() < 0.5 {
                "starA"
            } else {
                "starB"
            }
        } else {
            "starDim"
        };
        c.put(key, x, y, 4);
    }
    if !s.moon {
        for y in (456..470).step_by(4) {
            let mut x = (y / 4) % 2 * 4;
            while x < WI {
                c.put("dither", x, y, 4);
                x += 8;
            }
        }
    }
    let (sun_x, sun_y) = (s.sun_x, s.sun_y);
    disc(&mut c, "sunGlow", sun_x, sun_y, if s.moon { 84 } else { 136 });
    disc(&mut c, "sun", sun_x, sun_y, if s.moon { 56 } else { 96 });
    disc(&mut c, "sunCore", sun_x, sun_y, if s.moon { 40 } else { 64 });
    if s.moon {
        let mn = Noise::new(&mut Rng::new(99));
        for y in (sun_y - 40..sun_y + 40).step_by(4) {
            for x in (sun_x - 40..sun_x + 40).step_by(4) {
                let d = ((x + 2 - sun_x) as f64).hypot((y + 2 - sun_y) as f64);
                if d < 30.0 && mn.noise(x as f64 / 7.0, y as f64 / 7.0) > 0.8 {
                    c.put("crater", x, y, 4);
                } else if d < 40.0 && d >= 34.0 && (x - sun_x) + (y - sun_y) > 10 {
                    c.put("crater", x, y, 4); // the shaded lower-right limb
                }
            }
        }
    }
    cloud(&mut c, 120, 250, 240);
    cloud(&mut c, 820, 200, 300);
    cloud(&mut c, 1040, 300, 200);
    cloud(&mut c, 360, 330, 180);
    c.rect("cloudLight", 140, 242, 120, p);
    c.rect("cloudLight", 840, 192, 160, p);
    c.rect("cloudLight", 380, 322, 90, p);
    if s.extra == Extra::Aurora {
        let an = Noise::new(&mut Rng::new(31));
        for x in (0..WI).step_by(8) {
            let xf = x as f64;
            let centre = 150.0 + an.fbm3(xf / 260.0, 2.0) * 120.0 + (xf / 140.0).sin() * 40.0;
            let height = 70.0 + an.noise(xf / 90.0, 6.0) * 140.0;
            let mut y = (centre - height) as i32;
            while (y as f64) < centre + 40.0 {
                let t = (y as f64 - (centre - height)) / (height + 40.0);
                let strength = (t * std::f64::consts::PI).sin() * (0.4 + an.noise(xf / 40.0, y as f64 / 60.0)) + bayer(x, y, p) * 0.3;
                if strength > 0.95 {
                    c.put("auroraC", x, y, p);
                } else if strength > 0.7 {
                    c.put("auroraB", x, y, p);
                } else if strength > 0.45 {
                    c.put("auroraA", x, y, p);
                } else if strength > 0.3 && t < 0.4 {
                    c.put("auroraTop", x, y, p);
                }
                y += p;
            }
        }
    }
    let h1 = heights(470.0, 150.0, 9.0, 11);
    let h2 = heights(545.0, 120.0, 7.0, 23);
    let h3 = heights(625.0, 90.0, 6.0, 37);
    let h4 = heights(708.0, 56.0, 4.0, 51);
    ridge_fill(&mut c, "r1", &h1);
    rim(&mut c, "r1hi", &h1, sun_x, s.extra == Extra::Snow);
    ridge_fill(&mut c, "r2", &h2);
    rim(&mut c, "r2hi", &h2, sun_x, s.extra == Extra::Snow);
    for y in (520..600).step_by(16) {
        c.rect("mist", 0, y, WI, p);
    }
    let blossom = s.extra == Extra::Blossom;
    let snow = (s.extra == Extra::Snow).then_some("snowTree");
    ridge_fill(&mut c, "r3", &h3);
    trees(&mut c, "r3", &h3, 61, if blossom { 16 } else { 26 }, 24, 56, blossom.then_some("bloomA"), snow);
    ridge_fill(&mut c, "r4", &h4);
    trees(&mut c, "r4", &h4, 83, if blossom { 9 } else { 18 }, 40, 88, blossom.then_some("bloomB"), snow);
    if blossom || s.extra == Extra::Snow {
        let mut d = Rng::new(if blossom { 515 } else { 616 });
        for i in 0..140 {
            let x = (d.next() * 320.0) as i32 * 4;
            let y = (d.next() * 200.0) as i32 * 4;
            c.put(if i % 4 == 0 { "driftB" } else { "driftA" }, x, y, 4);
            if blossom && i % 3 == 0 {
                c.put("driftA", x + 4, y, 4);
            }
        }
    }
    c.layer("dither", s.dither, 0.5);
    c.layer("starDim", s.star, 0.45);
    c.layer_kind("starA", s.star, 1.0, Kind::TwinkleA);
    c.layer_kind("starB", s.star, 1.0, Kind::TwinkleB);
    c.layer("auroraTop", s.extra_c, 0.18);
    c.layer("auroraA", s.extra_a, 0.16);
    c.layer("auroraB", s.extra_a, 0.32);
    c.layer("auroraC", s.extra_b, 0.5);
    c.layer("sunGlow", s.sun_glow, 0.28);
    c.layer("sun", s.sun, 1.0);
    c.layer("sunCore", s.sun_core, 1.0);
    let rgb = |v: u32| (v & 0xFFFFFF) as i32;
    let opaque = |v: i32| 0xFF00_0000 | v as u32;
    c.layer("crater", rgb(mix(opaque(s.sun), 0xFF00_0000, 0.18)), 1.0);
    c.layer("cloud", s.cloud, 0.32);
    c.layer("cloudLight", s.cloud_light, 0.28);
    c.layer("r1", s.r1, 1.0);
    c.layer("r1hi", s.r1hi, 1.0);
    c.layer("r2", s.r2, 1.0);
    c.layer("r2hi", s.r2hi, 1.0);
    c.layer("mist", s.mist, 0.16);
    c.layer("r3", s.r3, 1.0);
    c.layer("bloomALow", if s.extra_c == 0 { s.extra_a } else { rgb(mix(opaque(s.extra_a), opaque(s.extra_c), 0.45)) }, 1.0);
    c.layer("bloomA", s.extra_a, 1.0);
    c.layer("r4", s.r4, 1.0);
    c.layer("bloomBLow", rgb(mix(opaque(s.extra_a), opaque(s.extra_c), 0.25)), 1.0);
    c.layer("bloomB", s.extra_b, 1.0);
    c.layer("snowTree", s.extra_a, 0.9);
    c.layer_kind("driftA", s.extra_a, 0.85, Kind::Drift);
    c.layer_kind("driftB", s.extra_b, 0.6, Kind::Drift);
    c.finish()
}
