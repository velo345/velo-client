//! Port of `ui/AuraFx`: auras and kill effects in the launcher, drawn from the same [`crate::effects`] code the game
//! runs - around a live 3D player (a canvas behind and one in front, projected with the viewer's camera and turn),
//! as Store cards around a dim player shape, and as stills.

use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::{Arc, Mutex, OnceLock};

use velo_canvas::{BlendMode, Canvas, Color, Font, GraphicsContext, Image as Picture, TextAlignment};
use velo_core::env::EnvRef;

use crate::effects::java::{Arr, Out, Settings};
use crate::effects::{aura, killfx};
use crate::image::Image;
use crate::node::NodeId;
use crate::scene3d::view::while_shown;
use crate::ui::Ui;

/// What to show: an aura id (`None` = nothing) and how it's worn.
#[derive(Clone, Debug, Default)]
pub struct Shown {
    pub id: Option<String>,
    pub settings: Settings,
}

/// Model units per block, and where the feet are.
const UNIT: f64 = 16.0;
const FEET_Y: f64 = 10.0;
/// Where the feet really are on a 3D player: its boxes hang down from their top edge.
const VIEWER_FEET_Y: f64 = 16.0;
/// A little air (model units) between an aura's ground circle and the bottom of the viewer's box.
const GROUND_ROOM: f64 = 2.0;
/// Code-rain characters the default font surely has.
const GLYPHS: &str = "0123457ABCDEFHXZ";
const MAX_SPRITES: usize = 700;
const FRAME_NANOS: u64 = 25_000_000;
/// How far back the camera stands for kill effects.
const KILL_DISTANCE: f64 = 190.0;
const CELL_PX: usize = 64;

#[derive(Clone, Copy, PartialEq)]
enum Shape {
    /// a glow / star / disc / heart / leaf
    Dot(i32),
    /// a beam from (x, y) to (x2, y2)
    Line,
    /// an upright card `radius` wide and `x2` tall showing atlas cell `y2`
    Panel,
    /// a free quad (wings, ribbons)
    Quad,
    /// a newer atlas shape turned by `x2`
    Atlas(i32),
}

/// A ground piece that reaches in front of and behind the player: drawn twice, clipped to its half.
#[derive(Clone)]
enum Halves {
    No,
    /// split at its own middle line (flat sprites, ground glows)
    Flat,
    /// {near, far} polygons on screen
    Split(Vec<f64>, Vec<f64>),
}

struct Sprite {
    x: f64,
    y: f64,
    depth: f64,
    radius: f64,
    rgb: i32,
    alpha: f64,
    shape: Shape,
    x2: f64,
    y2: f64,
    corners: [f64; 8],
    halves: Halves,
}

impl Sprite {
    fn new(x: f64, y: f64, depth: f64, radius: f64, rgb: i32, alpha: f32, shape: Shape) -> Sprite {
        Sprite { x, y, depth, radius, rgb, alpha: alpha as f64, shape, x2: 0.0, y2: 0.0, corners: [0.0; 8], halves: Halves::No }
    }
}

/// A point of the viewer's scene seen by the 3D place it stands in: x and y on the two layers, and its distance.
type Stage<'a> = &'a dyn Fn([f64; 3]) -> Option<(f64, f64, f64)>;

struct Projector<'a> {
    /// Set while the player stands in a place: its camera (which orbits and looks down) places every point.
    stage: Option<Stage<'a>>,
    clearance: Cell<bool>,
    cos: f64,
    sin: f64,
    cx: f64,
    cy: f64,
    focal: f64,
    distance: f64,
    feet_y: f64,
    out: RefCell<Vec<Sprite>>,
    /// The camera distance at which every point drawn below the camera stays inside the box (`|y| / tan(fov / 2) - rz`).
    ground_need: Cell<f64>,
}

impl Projector<'_> {
    /// [`Projector::point`] through the place's camera; `rz` is how much farther than the player's middle it is.
    fn staged(&self, stage: Stage, rx: f64, up: f64, rz: f64) -> Option<[f64; 4]> {
        let height = VIEWER_FEET_Y - up;
        let p = stage([rx, height, rz])?;
        let middle = stage([0.0, height, 0.0])?;
        (p.2 >= 5.0).then_some([p.0, p.1, p.2 - middle.2, p.2])
    }

    /// How much a flat circle of `size` blocks around a point is squashed by the view onto the ground.
    fn squash(&self, x: f32, y: f32, z: f32, size: f32) -> Option<f64> {
        let stage = self.stage?;
        let (mx, mz, up, r) = (x as f64 * UNIT, z as f64 * UNIT, y as f64 * UNIT, size as f64 * UNIT);
        let (rx, rz) = (mx * self.cos + mz * self.sin, -mx * self.sin + mz * self.cos);
        let at = |dx: f64, dz: f64| self.staged(stage, rx + dx, up, rz + dz);
        let (a, b, c, d) = (at(-r, 0.0)?, at(r, 0.0)?, at(0.0, -r)?, at(0.0, r)?);
        let wide = (b[0] - a[0]).hypot(b[1] - a[1]).max(1.0);
        let deep = (d[0] - c[0]).hypot(d[1] - c[1]);
        Some((deep / wide).clamp(0.05, 1.0))
    }

    // Keep strand endpoints and their lights on the same cylinder. The
    // shoulders extend eight units from centre, plus sleeves and idle sway.
    fn strand(&self, x: f32, z: f32) -> (f32, f32) {
        if self.clearance.get() {
            let r = x.hypot(z);
            if r > 0.0 && r < 0.74 {
                return (x * 0.74 / r, z * 0.74 / r);
            }
        }
        (x, z)
    }

    /// `[x on screen, y on screen, rz, distance]`
    fn point(&self, x: f32, y: f32, z: f32) -> Option<[f64; 4]> {
        let (x, z) = self.strand(x, z);
        let mx = x as f64 * UNIT;
        let my = self.feet_y - y as f64 * UNIT;
        let mz = z as f64 * UNIT;
        let rx = mx * self.cos + mz * self.sin;
        let rz = -mx * self.sin + mz * self.cos;
        if let Some(stage) = self.stage {
            return self.staged(stage, rx, y as f64 * UNIT, rz);
        }
        let d = rz + self.distance;
        if my > 0.0 {
            // below the camera (the ground circle, things at the feet): its nearest points must stay above the box's edge
            // and not out of its sides either (a wide ring on a narrow box was cut off at the left and right)
            let sideways = rx.abs() * self.focal / self.cx.max(1.0) - rz;
            self.ground_need.set(self.ground_need.get().max(my * self.focal / self.cy - rz).max(sideways));
        }
        (d >= 5.0).then(|| [self.cx + rx * self.focal / d, self.cy + my * self.focal / d, rz, d])
    }
    fn push(&self, s: Sprite) {
        self.out.borrow_mut().push(s);
    }
}

/// A quad whose corners lie on both sides of the player (depth plane rz = 0): its {near, far} polygons.
fn halves(screen: &[f64; 8], rz: &[f64; 4]) -> Halves {
    if !rz.iter().any(|&z| z < 0.0) || !rz.iter().any(|&z| z >= 0.0) {
        return Halves::No;
    }
    let (mut near, mut far) = (Vec::new(), Vec::new());
    for i in 0..4 {
        let j = (i + 1) % 4;
        let (xi, yi) = (screen[i * 2], screen[i * 2 + 1]);
        if rz[i] < 0.0 {
            near.extend([xi, yi]);
        } else {
            far.extend([xi, yi]);
        }
        if (rz[i] < 0.0) != (rz[j] < 0.0) {
            let t = rz[i] / (rz[i] - rz[j]);
            let x = xi + (screen[j * 2] - xi) * t;
            let y = yi + (screen[j * 2 + 1] - yi) * t;
            near.extend([x, y]);
            far.extend([x, y]);
        }
    }
    Halves::Split(near, far)
}

impl Out for Projector<'_> {
    fn sprite(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32) {
        if (shape & 0xFF) >= aura::HALO {
            self.sprite_rot(x, y, z, size, rgb, alpha, shape, 0.0);
            return;
        }
        if alpha <= 0.02 {
            return;
        }
        let (at, rz, d) = match self.stage {
            Some(_) => {
                let Some(c) = self.point(x, y, z) else { return };
                ((c[0], c[1]), c[2], c[3])
            }
            None => {
                let (x, z) = self.strand(x, z);
                let mx = x as f64 * UNIT;
                let my = self.feet_y - y as f64 * UNIT;
                let mz = z as f64 * UNIT;
                let rx = mx * self.cos + mz * self.sin;
                let rz = -mx * self.sin + mz * self.cos;
                let d = rz + self.distance;
                if d < 5.0 {
                    return;
                }
                ((self.cx + rx * self.focal / d, self.cy + my * self.focal / d), rz, d)
            }
        };
        let k = self.focal / d;
        // a soft ground glow wider than its distance to the player's middle lies under the feet: all of it behind them
        let ground = shape == aura::DISC && rz.abs() < size as f64 * UNIT * 0.9;
        let depth = if ground { rz.abs().max(0.001) } else { rz };
        let mut s = Sprite::new(at.0, at.1, depth, size as f64 * UNIT * k, rgb, alpha, Shape::Dot(shape));
        if shape == aura::DISC {
            s.x2 = self.squash(x, y, z, size).unwrap_or(0.0);
        }
        self.push(s);
    }

    fn sprite_rot(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32, rot: f32) {
        if (shape & 0xFF) < aura::HALO {
            self.sprite(x, y, z, size, rgb, alpha, shape);
            return;
        }
        if alpha <= 0.02 {
            return;
        }
        let Some(c) = self.point(x, y, z) else { return };
        // a plate lying on the ground around the player: its near half goes in front of the feet
        let ground = !aura::upright(shape & 0xFF) && c[2].abs() < size as f64 * UNIT * 0.9;
        if ground && self.stage.is_some() {
            // a real square on the ground, turned as the plate is: it keeps its shape whatever way the camera looks
            let (sin, cos) = rot.sin_cos();
            let corner = |u: f32, v: f32| (x + (u * cos - v * sin) * size, z + (u * sin + v * cos) * size);
            let mut q = [0.0; 8];
            let mut rz = [0.0; 4];
            for (i, (u, v)) in [(-1.0, 1.0), (-1.0, -1.0), (1.0, -1.0), (1.0, 1.0)].into_iter().enumerate() {
                let (px, pz) = corner(u, v);
                let Some(p) = self.point(px, y, pz) else { return };
                (q[i * 2], q[i * 2 + 1], rz[i]) = (p[0], p[1], p[2]);
            }
            let mut s = Sprite::new(q[0], q[1], c[2], 0.0, rgb, alpha, Shape::Quad);
            s.y2 = aura::cell(shape) as f64;
            s.corners = q;
            s.halves = halves(&q, &rz);
            self.push(s);
            return;
        }
        let mut s = Sprite::new(c[0], c[1], c[2], size as f64 * UNIT * self.focal / c[3], rgb, alpha, Shape::Atlas(shape));
        s.x2 = rot as f64;
        if ground {
            s.halves = Halves::Flat;
        }
        self.push(s);
    }

    fn quad(&self, q: Arr<f32>, cell: i32, rgb: i32, alpha: f32) {
        if alpha <= 0.02 {
            return;
        }
        if cell & aura::ONE_SIDED != 0 && self.stage.is_none() {
            // a side of a box (the voxel auras): only when the camera is in front of it
            let p = |i: i32| q.get(i) as f64;
            let (e, f) = ([p(3) - p(0), p(4) - p(1), p(5) - p(2)], [p(9) - p(0), p(10) - p(1), p(11) - p(2)]);
            let n = [e[1] * f[2] - e[2] * f[1], e[2] * f[0] - e[0] * f[2], e[0] * f[1] - e[1] * f[0]];
            let camera = [self.distance * self.sin / UNIT, self.feet_y / UNIT, -self.distance * self.cos / UNIT];
            let towards: f64 = (0..3).map(|k| n[k] * (camera[k] - (p(k as i32) + p(6 + k as i32)) / 2.0)).sum();
            if towards <= 0.0 {
                return;
            }
        }
        let one_sided = cell & aura::ONE_SIDED != 0;
        let cell = cell & 0xFFFF;
        let mut screen = [0.0; 8];
        let mut rz = [0.0; 4];
        let mut depth = 0.0;
        for i in 0..4 {
            let k = i as i32 * 3;
            let Some(c) = self.point(q.get(k), q.get(k + 1), q.get(k + 2)) else { return };
            screen[i * 2] = c[0];
            screen[i * 2 + 1] = c[1];
            rz[i] = c[2];
            depth += c[2] / 4.0;
        }
        // in a place the screen tells which side is seen
        let turned_away = |s: &[f64; 8]| (s[2] - s[0]) * (s[7] - s[1]) - (s[3] - s[1]) * (s[6] - s[0]) <= 0.0;
        if one_sided && self.stage.is_some() && turned_away(&screen) {
            return;
        }
        let mut s = Sprite::new(screen[0], screen[1], depth, 0.0, rgb, alpha, Shape::Quad);
        s.y2 = cell as f64;
        s.corners = screen;
        s.halves = halves(&screen, &rz);
        self.push(s);
    }

    fn beam(&self, x1: f32, y1: f32, z1: f32, x2: f32, y2: f32, z2: f32, width: f32, rgb: i32, alpha: f32) {
        if alpha <= 0.02 {
            return;
        }
        let (Some(a), Some(b)) = (self.point(x1, y1, z1), self.point(x2, y2, z2)) else { return };
        // Split at the depth plane so the strand changes layers exactly
        // where it wraps around the player, even while rotating.
        if self.clearance.get() && a[2] * b[2] < 0.0 {
            let t = a[2] / (a[2] - b[2]);
            let mid = [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, 0.0, self.distance];
            for (p, q) in [(a, mid), (mid, b)] {
                let k = self.focal / ((p[3] + q[3]) / 2.0);
                let mut line = Sprite::new(p[0], p[1], (p[2] + q[2]) / 2.0, width as f64 * UNIT * k, rgb, alpha, Shape::Line);
                line.x2 = q[0];
                line.y2 = q[1];
                self.push(line);
            }
            return;
        }
        let k = self.focal / ((a[3] + b[3]) / 2.0);
        let mut s = Sprite::new(a[0], a[1], (a[2] + b[2]) / 2.0, width as f64 * UNIT * k, rgb, alpha, Shape::Line);
        s.x2 = b[0];
        s.y2 = b[1];
        self.push(s);
    }

    fn panel(&self, x: f32, y: f32, z: f32, w: f32, h: f32, nx: f32, nz: f32, cell: i32, rgb: i32, alpha: f32) {
        if alpha <= 0.02 {
            return;
        }
        let Some(c) = self.point(x, y, z) else { return };
        let k = self.focal / c[3];
        // turned away from the camera it gets narrow (its normal, turned like the model)
        let facing = (-(nx as f64) * self.sin + nz as f64 * self.cos).abs();
        let mut s = Sprite::new(c[0], c[1], c[2], w as f64 * UNIT * k * facing.max(0.15), rgb, alpha, Shape::Panel);
        s.x2 = h as f64 * UNIT * k;
        s.y2 = cell as f64;
        self.push(s);
    }
}

/// Whatever `draw` draws, on screen, far to near.
#[allow(clippy::too_many_arguments)]
fn project(draw: impl FnOnce(&dyn Out), cx: f64, cy: f64, focal: f64, distance: f64, angle: f64, feet_y: f64) -> Vec<Sprite> {
    project_measured(draw, cx, cy, focal, distance, angle, feet_y).0
}

/// [`project`], plus the camera distance that keeps what is drawn below the camera inside a box of height `2 * cy`.
#[allow(clippy::too_many_arguments)]
fn project_measured(draw: impl FnOnce(&dyn Out), cx: f64, cy: f64, focal: f64, distance: f64, angle: f64, feet_y: f64) -> (Vec<Sprite>, f64) {
    project_with(|p: &Projector| draw(p), cx, cy, focal, distance, angle, feet_y)
}

#[allow(clippy::too_many_arguments)]
fn project_with(draw: impl FnOnce(&Projector), cx: f64, cy: f64, focal: f64, distance: f64, angle: f64, feet_y: f64) -> (Vec<Sprite>, f64) {
    project_on(None, draw, cx, cy, focal, distance, angle, feet_y)
}

#[allow(clippy::too_many_arguments)]
fn project_on(stage: Option<Stage>, draw: impl FnOnce(&Projector), cx: f64, cy: f64, focal: f64, distance: f64, angle: f64, feet_y: f64) -> (Vec<Sprite>, f64) {
    let (sin, cos) = angle.sin_cos();
    let projector = Projector { stage, clearance: Cell::new(false), cos, sin, cx, cy, focal, distance, feet_y, out: RefCell::new(Vec::new()), ground_need: Cell::new(0.0) };
    draw(&projector);
    let need = projector.ground_need.get();
    let mut out = projector.out.into_inner();
    let far_first = |a: &Sprite, b: &Sprite| b.depth.total_cmp(&a.depth);
    if out.len() > MAX_SPRITES {
        // very dense / fast settings: keep the brightest ones
        out.sort_by(|a, b| (b.alpha * b.radius).total_cmp(&(a.alpha * a.radius)));
        out.truncate(MAX_SPRITES);
    }
    out.sort_by(far_first);
    (out, need)
}

// ---- cached pictures ----

/// The pictures a drawing thread keeps: glows, atlas cells, curtains and glyphs.
#[derive(Default)]
struct Pictures {
    glows: HashMap<i32, Rc<Picture>>,
    cells: HashMap<(i32, i32), Rc<Picture>>,
    curtains: HashMap<i32, Rc<Picture>>,
    glyphs: HashMap<(i32, i32), Rc<Picture>>,
}

thread_local! {
    static PICTURES: RefCell<Pictures> = RefCell::default();
}

/// JavaFX's `SmoothMinifier` on one channel: what `new Image(in, w, h, false, true)` does to the atlas.
fn smooth_minify(src: &[u8], sw: usize, sh: usize, dw: usize, dh: usize) -> Vec<u8> {
    let (box_w, box_h) = ((sw + dw - 1) / dw, (sh + dh - 1) / dh);
    let (left, top) = ((box_w / 2) as i64, (box_h / 2) as i64);
    let clamp = |v: i64, n: usize| v.clamp(0, n as i64 - 1) as usize;
    let mut rows = vec![0u8; dw * sh];
    for y in 0..sh {
        for x in 0..dw {
            let at = (x as f64 * (sw as f64 / dw as f64)) as i64;
            let sum: u32 = (at - left..at - left + box_w as i64).map(|i| src[y * sw + clamp(i, sw)] as u32).sum();
            rows[y * dw + x] = (sum / box_w as u32) as u8;
        }
    }
    let mut out = vec![0u8; dw * dh];
    for y in 0..dh {
        let at = (y as f64 * (sh as f64 / dh as f64)) as i64;
        for x in 0..dw {
            let sum: u32 = (at - top..at - top + box_h as i64).map(|j| rows[clamp(j, sh) * dw + x] as u32).sum();
            out[y * dw + x] = (sum / box_h as u32) as u8;
        }
    }
    out
}

/// The atlas' alpha at 64 px a cell.
fn atlas_alpha(env: &EnvRef) -> Arc<Vec<u8>> {
    static CACHE: OnceLock<Mutex<HashMap<std::path::PathBuf, Arc<Vec<u8>>>>> = OnceLock::new();
    let mut cache = CACHE.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner());
    cache
        .entry(env.resources.clone())
        .or_insert_with(|| {
            let (w, h) = (CELL_PX * aura::ATLAS_COLUMNS as usize, CELL_PX * aura::ATLAS_ROWS as usize);
            let atlas = crate::wings3d::atlas(env);
            let (sw, pixels) = (atlas.0, &atlas.1);
            if sw == 0 {
                return Arc::new(vec![0; w * h]);
            }
            let alpha: Vec<u8> = pixels.iter().map(|p| (p >> 24) as u8).collect();
            Arc::new(smooth_minify(&alpha, sw, pixels.len() / sw, w, h))
        })
        .clone()
}

/// A soft round glow in `rgb`, 48 px (colours snapped to 16 levels).
fn glow_image(rgb: i32) -> Rc<Picture> {
    let key = ((rgb >> 20) & 15) << 8 | ((rgb >> 12) & 15) << 4 | ((rgb >> 4) & 15);
    PICTURES.with(|p| {
        let mut p = p.borrow_mut();
        if p.glows.len() > 600 {
            p.glows.clear();
        }
        p.glows
            .entry(key)
            .or_insert_with(|| {
                const SIZE: usize = 48;
                let r = ((key >> 8) & 15) as u32 * 17;
                let g = ((key >> 4) & 15) as u32 * 17;
                let b = (key & 15) as u32 * 17;
                let mut px = vec![0u32; SIZE * SIZE];
                for y in 0..SIZE {
                    for x in 0..SIZE {
                        let dx = (x as f64 + 0.5) / SIZE as f64 * 2.0 - 1.0;
                        let dy = (y as f64 + 0.5) / SIZE as f64 * 2.0 - 1.0;
                        let d = dx.hypot(dy);
                        let a = if d >= 1.0 { 0.0 } else { ((-d * d * 9.0).exp() * 0.85 + (-d * d * 2.5).exp() * 0.35) * (1.0 - d).sqrt() };
                        px[y * SIZE + x] = ((a.min(1.0) * 255.0 + 0.5).floor() as u32) << 24 | r << 16 | g << 8 | b;
                    }
                }
                Rc::new(Picture::from_argb(SIZE, SIZE, px))
            })
            .clone()
    })
}

/// Atlas cell `cell` tinted `rgb`, 64 px.
fn cell_image(env: &EnvRef, cell: i32, rgb: i32) -> Rc<Picture> {
    let key = (cell, rgb & 0xF0F0F0);
    PICTURES.with(|p| {
        let mut p = p.borrow_mut();
        if p.cells.len() > 800 {
            p.cells.clear();
        }
        p.cells
            .entry(key)
            .or_insert_with(|| {
                if cell >= aura::PIXEL_CELLS {
                    return Rc::new(pixel_cell_image(env, cell, rgb));
                }
                let atlas = atlas_alpha(env);
                let width = CELL_PX * aura::ATLAS_COLUMNS as usize;
                let ox = (cell % aura::ATLAS_COLUMNS) as usize * CELL_PX;
                let oy = (cell / aura::ATLAS_COLUMNS) as usize * CELL_PX;
                let tint = (rgb & 0xF0F0F0 | 0x080808) as u32;
                let mut px = vec![0u32; CELL_PX * CELL_PX];
                for y in 0..CELL_PX {
                    for x in 0..CELL_PX {
                        let a = atlas.get((oy + y) * width + ox + x).copied().unwrap_or(0);
                        px[y * CELL_PX + x] = (a as u32) << 24 | tint;
                    }
                }
                Rc::new(Picture::from_argb(CELL_PX, CELL_PX, px))
            })
            .clone()
    })
}

/// A pixel-art cell of the voxel auras in its own colours times `rgb`, at half the atlas' size (56 px).
fn pixel_cell_image(env: &EnvRef, cell: i32, rgb: i32) -> Picture {
    let atlas = crate::wings3d::atlas(env);
    let (width, src) = (atlas.0, &atlas.1);
    if cell >= aura::MINI_CELLS {
        return mini_cell_image(src, width, cell, rgb);
    }
    let n = (aura::cell_size(cell) / 2) as usize;
    let (ox, oy) = (aura::cell_x(cell) as usize, aura::cell_y(cell) as usize);
    let tint = [((rgb >> 16) & 0xF0 | 8) as u32, ((rgb >> 8) & 0xF0 | 8) as u32, (rgb & 0xF0 | 8) as u32];
    let mut px = vec![0u32; n * n];
    for y in 0..n {
        for x in 0..n {
            // 2 x 2 texels, colours weighted by their alpha
            let (mut a, mut c) = (0u32, [0u32; 3]);
            for k in 0..4 {
                let p = src.get((oy + y * 2 + k / 2) * width + ox + x * 2 + k % 2).copied().unwrap_or(0);
                let pa = p >> 24;
                a += pa;
                for (i, shift) in [16, 8, 0].into_iter().enumerate() {
                    c[i] += ((p >> shift) & 255) * pa;
                }
            }
            if a > 0 {
                let part = |i: usize| (c[i] / a * tint[i] / 255).min(255);
                px[y * n + x] = (a / 4) << 24 | part(0) << 16 | part(1) << 8 | part(2);
            }
        }
    }
    Picture::from_argb(n, n, px)
}

/// An 8 x 8 block texture in its own colours times `rgb`, at the atlas' size: its texels are 5 px, halving would blur them.
fn mini_cell_image(src: &[u32], width: usize, cell: i32, rgb: i32) -> Picture {
    let n = aura::cell_size(cell) as usize;
    let (ox, oy) = (aura::cell_x(cell) as usize, aura::cell_y(cell) as usize);
    let mut px = vec![0u32; n * n];
    for y in 0..n {
        for x in 0..n {
            let p = src.get((oy + y) * width + ox + x).copied().unwrap_or(0);
            let part = |shift: u32| ((p >> shift) & 255) * (((rgb as u32 >> shift) & 0xF0) | 8) / 255;
            px[y * n + x] = (p & 0xFF00_0000) | part(16) << 16 | part(8) << 8 | part(0);
        }
    }
    Picture::from_argb(n, n, px)
}

/// A light curtain (bright foot, fading up).
fn curtain_image(rgb: i32) -> Rc<Picture> {
    let key = rgb & 0xF0F0F0;
    PICTURES.with(|p| {
        p.borrow_mut()
            .curtains
            .entry(key)
            .or_insert_with(|| {
                let (w, h) = (4, 64);
                let mut px = vec![0u32; w * h];
                for y in 0..h {
                    // 1 at the foot (bottom)
                    let t = 1.0 - (y as f64 + 0.5) / h as f64;
                    let a = if t > 0.88 { 1.0 } else { t * 0.62 };
                    px[y * w..(y + 1) * w].fill(((a * 255.0 + 0.5).floor() as u32) << 24 | (key as u32 & 0xFF_FFFF));
                }
                Rc::new(Picture::from_argb(w, h, px))
            })
            .clone()
    })
}

/// One code glyph, mirrored like in the game.
fn glyph_image(index: i32, rgb: i32) -> Rc<Picture> {
    let key = (index, rgb & 0xF0F0F0);
    PICTURES.with(|p| {
        p.borrow_mut()
            .glyphs
            .entry(key)
            .or_insert_with(|| {
                let mut canvas = Canvas::new(10.0, 14.0);
                if let Some(mut g) = canvas.graphics() {
                    g.translate(5.0, 7.0);
                    g.scale(-1.0, 1.0);
                    g.set_fill(Color::rgb((rgb >> 16) & 0xF0, (rgb >> 8) & 0xF0, rgb & 0xF0));
                    // the logical font "Monospaced"
                    let font = Font::weighted("Monospaced", true, 12.0);
                    let (ascent, descent) = font.metrics();
                    g.set_font(font);
                    g.set_text_align(TextAlignment::Center);
                    let c = GLYPHS.chars().nth(index.rem_euclid(GLYPHS.len() as i32) as usize).unwrap_or('0');
                    // textBaseline CENTER
                    g.fill_text(&c.to_string(), 0.0, (ascent - descent) / 2.0);
                }
                Rc::new(Picture::from_argb(10, 14, canvas.read_argb()))
            })
            .clone()
    })
}

// ---- drawing ----

fn color_of(rgb: i32, alpha: f64) -> Color {
    Color::rgba((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, alpha)
}

/// The sprites behind (`front` false) or in front of the player. `additive`: the one-off stills.
fn draw(env: &EnvRef, g: &mut GraphicsContext, sprites: &[Sprite], front: bool, additive: bool) {
    g.set_global_blend_mode(if additive { BlendMode::Add } else { BlendMode::SrcOver });
    let boost = if additive { 1.0 } else { 1.3 };
    for s in sprites {
        match &s.halves {
            Halves::No => {
                if (s.depth < 0.0) == front {
                    draw_one(env, g, s, boost);
                }
            }
            half => {
                // a ground plate around the feet: only this canvas's half of it
                g.save();
                let mut path = velo_canvas::skia_safe::PathBuilder::new();
                match half {
                    Halves::Split(near, far) => {
                        let polygon = if front { near } else { far };
                        for (k, p) in polygon.chunks_exact(2).enumerate() {
                            if k == 0 {
                                path.move_to((p[0] as f32, p[1] as f32));
                            } else {
                                path.line_to((p[0] as f32, p[1] as f32));
                            }
                        }
                        path.close();
                    }
                    _ => {
                        let r = s.radius.max(1.0) * 2.0;
                        // seen from above the ground, the near half of a flat ring is the lower half on screen
                        let top = if front { s.y } else { s.y - r };
                        path.add_rect(velo_canvas::skia_safe::Rect::from_xywh((s.x - r) as f32, top as f32, (r * 2.0) as f32, r as f32), None, None);
                    }
                }
                g.clip_path(&path.detach());
                draw_one(env, g, s, boost);
                g.restore();
            }
        }
    }
    g.set_global_blend_mode(BlendMode::SrcOver);
}

fn draw_one(env: &EnvRef, g: &mut GraphicsContext, s: &Sprite, boost: f64) {
    let alpha = (s.alpha * boost).min(1.0);
    let c = color_of(s.rgb, alpha);
    match s.shape {
        Shape::Panel => {
            let cell = s.y2 as i32;
            let w = s.radius.max(1.0);
            let h = s.x2.max(1.0);
            g.set_global_alpha(alpha);
            if cell >= aura::CELL_GLYPH {
                // a code glyph: the character itself
                let (gw, gh) = (w / 9.0 * 10.0, h / 12.0 * 14.0);
                let image = glyph_image(cell - aura::CELL_GLYPH, s.rgb);
                g.draw_image_sized(&image, s.x - gw / 2.0, s.y - gh / 2.0, gw, gh);
            } else {
                let image = curtain_image(s.rgb);
                g.draw_image_sized(&image, s.x - w / 2.0, s.y - h / 2.0, w, h);
            }
            g.set_global_alpha(1.0);
        }
        Shape::Quad => {
            // the cell stretched onto the quad (an affine fit through its first, second and last corner)
            let q = &s.corners;
            g.save();
            g.set_global_alpha(alpha);
            g.transform(q[6] - q[0], q[7] - q[1], q[2] - q[0], q[3] - q[1], q[0], q[1]);
            let image = cell_image(env, s.y2 as i32, s.rgb);
            g.draw_image_sized(&image, 0.0, 0.0, 1.0, 1.0);
            g.restore();
        }
        Shape::Atlas(shape) => {
            let r = s.radius.max(1.0);
            g.save();
            g.set_global_alpha(alpha);
            g.translate(s.x, s.y);
            if !aura::upright(shape) {
                // lying flat: seen from about head height, squashed
                g.scale(1.0, 0.28);
            }
            g.rotate((-s.x2).to_degrees());
            let image = cell_image(env, aura::cell(shape), s.rgb);
            g.draw_image_sized(&image, -r, -r, r * 2.0, r * 2.0);
            g.restore();
        }
        Shape::Dot(shape) if shape == aura::HEART => {
            let r = s.radius.max(1.5);
            let (x, y) = (s.x as f32, s.y as f32);
            let r = r as f32;
            let mut path = velo_canvas::skia_safe::PathBuilder::new();
            path.move_to((x, y + r * 0.9));
            path.cubic_to((x - r * 1.4, y - r * 0.1), (x - r * 0.6, y - r * 1.1), (x, y - r * 0.35));
            path.cubic_to((x + r * 0.6, y - r * 1.1), (x + r * 1.4, y - r * 0.1), (x, y + r * 0.9));
            path.close();
            g.set_fill(c);
            g.fill_path(&path.detach());
        }
        Shape::Dot(shape) if shape == aura::LEAF => {
            let r = s.radius.max(1.5);
            g.save();
            g.translate(s.x, s.y);
            g.rotate((s.rgb.wrapping_mul(37) as f64 + s.depth * 40.0) % 360.0);
            g.set_fill(c);
            g.fill_oval(-r * 0.4, -r, r * 0.8, r * 2.0);
            g.restore();
        }
        Shape::Line => {
            // a soft glow around a sharper line
            g.save();
            g.set_line_cap_round();
            g.set_stroke(c.derive_color(0.0, 1.0, 1.0, 0.35));
            g.set_line_width((s.radius * 1.1).max(1.2));
            g.stroke_line(s.x, s.y, s.x2, s.y2);
            g.set_stroke(c);
            g.set_line_width((s.radius * 0.4).max(0.6));
            g.stroke_line(s.x, s.y, s.x2, s.y2);
            g.restore();
        }
        Shape::Dot(shape) => {
            let r = s.radius.max(1.0);
            // a cached soft sprite per colour, stamped with the sprite's alpha
            let glow = glow_image(s.rgb);
            g.set_global_alpha(alpha);
            if shape == aura::DISC {
                let squash = if s.x2 > 0.0 { s.x2 } else { 0.22 };
                g.draw_image_sized(&glow, s.x - r, s.y - r * squash, r * 2.0, r * squash * 2.0);
                g.set_global_alpha(1.0);
                return;
            }
            g.draw_image_sized(&glow, s.x - r, s.y - r, r * 2.0, r * 2.0);
            g.set_global_alpha(1.0);
            if shape == aura::STAR {
                g.save();
                g.set_stroke(c);
                g.set_line_cap_round();
                g.set_line_width((r * 0.12).max(0.6));
                g.stroke_line(s.x - r * 1.1, s.y, s.x + r * 1.1, s.y);
                g.stroke_line(s.x, s.y - r * 1.1, s.x, s.y + r * 1.1);
                g.restore();
            }
        }
    }
}

/// A dim player shape (cards), `k` pixels per model unit.
fn silhouette(g: &mut GraphicsContext, cx: f64, cy: f64, k: f64) {
    g.set_global_blend_mode(BlendMode::SrcOver);
    g.set_fill(Color::rgb(42, 42, 52));
    g.fill_round_rect(cx - 4.0 * k, cy - 20.0 * k, 8.0 * k, 8.0 * k, k, k);
    g.fill_round_rect(cx - 4.0 * k, cy - 12.0 * k, 8.0 * k, 12.0 * k, k, k);
    g.set_fill(Color::rgb(36, 36, 45));
    g.fill_round_rect(cx - 8.0 * k, cy - 12.0 * k, 4.0 * k, 12.0 * k, k, k);
    g.fill_round_rect(cx + 4.0 * k, cy - 12.0 * k, 4.0 * k, 12.0 * k, k, k);
    g.set_fill(Color::rgb(38, 38, 47));
    g.fill_round_rect(cx - 4.0 * k, cy, 8.0 * k, 10.0 * k, k, k);
}

/// Pixels a picture `height` tall moves down for an aura that floats higher.
fn drop_of(kind: aura::Kind, height: f64) -> f64 {
    aura::preview_drop(kind) as f64 * UNIT * ((height / 2.0) / 15f64.to_radians().tan()) / 95.0
}

/// The voxel auras are built tiny and close to the body (a pixel is about 1/32 block): on a card they come nearer, so
/// the little cubes, bills and runes can be seen at all (the game's own preview stays on the player's real scale).
fn card_zoom(kind: aura::Kind) -> f64 {
    use aura::Kind;
    match kind {
        // (LuckySMP's blocks and the enchanter's book need the whole figure's height)
        Kind::LUCKY | Kind::LIBRARY => 1.2,
        kind if aura::voxel(kind) => 1.5,
        _ => 1.0,
    }
}

/// (camera distance, y of the feet-line pivot) of a card picture `height` tall.
fn card_framing(kind: aura::Kind, height: f64) -> (f64, f64) {
    let zoom = card_zoom(kind);
    if zoom == 1.0 {
        return (95.0, height / 2.0 - 6.0 + drop_of(kind, height));
    }
    let distance = 95.0 / zoom;
    // the figure spans -20..+10 units around the pivot: its middle sits a little above the picture's middle
    let k = focal_of(height) / distance;
    (distance, height / 2.0 - 10.0 + 5.0 * k)
}

fn focal_of(height: f64) -> f64 {
    (height / 2.0) / 15f64.to_radians().tan()
}

// ---- a canvas node ----

/// A `Canvas` node drawn with the JavaFX canvas API, at the window's scale.
struct Layer {
    node: NodeId,
    canvas: Canvas,
}

impl Layer {
    fn new(ui: &mut Ui, w: f64, h: f64) -> Layer {
        let node = ui.canvas(w, h);
        Layer { node, canvas: Canvas::new(0.0, 0.0) }
    }

    fn paint(&mut self, ui: &mut Ui, draw: impl FnOnce(&mut GraphicsContext)) {
        let (w, h) = (ui.width(self.node), ui.height(self.node));
        let scale = ui.window_of(self.node).map_or(1.0, |win| ui.window_scale(win));
        self.canvas.resize((w * scale).round(), (h * scale).round());
        let image = match self.canvas.graphics() {
            Some(mut g) => {
                g.save();
                g.clear_rect(0.0, 0.0, (w * scale).round(), (h * scale).round());
                g.scale(scale, scale);
                draw(&mut g);
                g.restore();
                self.canvas.image().map(Image::from_skia)
            }
            None => None,
        };
        ui.set_canvas_image(self.node, image);
    }
}

// ---- hand and foot effects on the 3D player ----

/// Draws the hand and foot effects `effects` (ids like "flamegloves", with a colour or -1) on both arms or both legs of the
/// 3D player of a viewer (`slim`: it has slim arms), live, turning with it (real geometry in its scene: `skin3d::limb_fx`). Does nothing in
/// performance mode.
pub fn attach_limbs(ui: &mut Ui, env: &EnvRef, viewer_node: NodeId, slim: bool, effects: impl Fn() -> Vec<(String, i32)> + 'static) {
    if velo_core::store::load_settings(&velo_core::paths::Layout::new(env.root.clone())).performance_mode {
        return;
    }
    crate::skin3d::limb_fx::attach(ui, env, viewer_node, slim, effects);
}

/// `attach`: shows `shown` (re-read every frame) around the player of a viewer made by `skin3d`. Does nothing for
/// other nodes, or in performance mode.
pub fn attach(ui: &mut Ui, env: &EnvRef, viewer_node: NodeId, shown: impl Fn() -> Shown + 'static) {
    // Performance mode: no auras on previews.
    if velo_core::store::load_settings(&velo_core::paths::Layout::new(env.root.clone())).performance_mode {
        return;
    }
    let Some(viewer) = crate::skin3d::viewer(ui, viewer_node) else { return };
    let mut back = Layer::new(ui, 0.0, 0.0);
    let mut front = Layer::new(ui, 0.0, 0.0);
    let (back_node, front_node) = (back.node, front.node);
    for node in [back_node, front_node] {
        ui.set_mouse_transparent(node, true);
        ui.set_managed(node, false);
    }
    ui.insert(viewer_node, 0, back_node);
    ui.add(viewer_node, front_node);
    let size = move |ui: &mut Ui, wrapper: NodeId| {
        let (w, h) = (ui.width(wrapper), ui.height(wrapper));
        ui.set_shape_size(back_node, w, h);
        ui.set_shape_size(front_node, w, h);
    };
    for prop in [crate::node::Prop::Width, crate::node::Prop::Height] {
        ui.listen(viewer_node, prop, size);
    }
    size(ui, viewer_node);
    let env = env.clone();
    let mut emitter: Option<Rc<aura::Emitter>> = None;
    let mut last: Option<u64> = None;
    while_shown(ui, viewer_node, move |ui, now| {
        if last.is_some_and(|l| now - l < FRAME_NANOS) {
            return;
        }
        last = Some(now);
        let s = shown();
        let Some(kind) = s.id.as_deref().and_then(aura::kind) else {
            back.paint(ui, |_| {});
            front.paint(ui, |_| {});
            emitter = None;
            return;
        };
        if emitter.as_ref().is_none_or(|e| e.kind.get() != kind) {
            emitter = Some(aura::Emitter::new(kind));
        }
        let Some(e) = &emitter else { return };
        let settings = s.settings;
        e.update(e.tick(now as i64), settings, 0.0, 0.0, 0.0);
        let (w, h) = (ui.width(viewer_node), ui.height(viewer_node));
        let (fov, camera) = viewer.camera();
        let focal = (h / 2.0) / (fov / 2.0).to_radians().tan();
        let distance = -camera[2];
        let angle = viewer.yaw().to_radians();
        // the real 3D player's feet (and the camera's own height offset)
        let feet_y = VIEWER_FEET_Y - camera[1];
        // drawn somewhere else (in a 3D place): the aura goes where the figure's feet and head are
        // there the two layers move to the figure and get room around it
        let (cx, cy, focal, lw, lh, lx, ly) = match (viewer.view.stood_in(ui, [0.0, VIEWER_FEET_Y, 0.0]), viewer.view.stood_in(ui, [0.0, VIEWER_FEET_Y - 32.0, 0.0])) {
            (Some(feet), Some(head)) => {
                let unit = (feet.1 - head.1) / 32.0;
                let side = unit * 110.0;
                let top = (feet.1 + head.1) / 2.0 - side / 2.0;
                (side / 2.0, feet.1 - feet_y * unit - top, unit * distance, side, side, feet.0 - side / 2.0, top)
            }
            _ => (w / 2.0, h / 2.0, focal, w, h, 0.0, 0.0),
        };
        for node in [back_node, front_node] {
            ui.set_shape_size(node, lw, lh);
            ui.set_translate_x(node, lx);
            ui.set_translate_y(node, ly);
        }
        let layered = |p: [f64; 3]| viewer.view.stood_in(ui, p).map(|(x, y, d)| (x - lx, y - ly, d));
        let staged = viewer.view.stood_in(ui, [0.0; 3]).is_some();
        // looking down, the ring around the feet reaches lower on screen: the same focal length, at the middle's distance
        let focal = match viewer.view.stood_in(ui, [0.0, VIEWER_FEET_Y - 16.0, 0.0]) {
            Some((.., middle)) => focal / distance * middle,
            None => focal,
        };
        let (sprites, need) = project_on(staged.then_some(&layered as Stage), |out| {
            out.clearance.set(matches!(kind, aura::Kind::FESTIVE | aura::Kind::ORBIT));
            e.draw(settings, 0.0, 0.0, 0.0, out);
        }, cx, cy, focal, distance, angle, feet_y);
        // the idle viewer (Home) pulls its camera back until the ground circle's front edge is inside its box
        if h > 1.0 {
            viewer.need_distance(need + GROUND_ROOM);
        }
        let body = viewer.view.stood_in(ui, [0.0; 3]).and_then(|_| ui.data::<crate::skin3d::BodyBones>(viewer_node));

        // In the world both canvases sit above the terrain and player.
        // Project the posed boxes, including idle arm swing and head turns.
        let mask = body.and_then(|bones| {
            let mut path = velo_canvas::skia_safe::PathBuilder::new();
            for (bone, p) in bones.0.into_iter().zip(crate::skin3d::model::parts(bones.1)) {
                let mut corners = [(0f32, 0f32); 8];
                for (i, corner) in corners.iter_mut().enumerate() {
                    let sign = |bit: usize| if i & bit == 0 { -0.5 } else { 0.5 };
                    let point = [p.cx + sign(1) * (p.w + 0.3), p.cy + p.h / 2.0 + sign(2) * (p.h + 0.3), p.cz + sign(4) * (p.d + 0.3)];
                    let (x, y, _) = viewer.view.project(ui, bone, point)?;
                    *corner = ((x - lx) as f32, (y - ly) as f32);
                }
                // Use one winding for all visible faces so overlapping limbs stay opaque.
                for [a, b, c, d] in [[0, 1, 3, 2], [4, 6, 7, 5], [0, 4, 5, 1], [2, 3, 7, 6], [0, 2, 6, 4], [1, 5, 7, 3]] {
                    let (x, y) = corners[a];
                    let (u, v) = corners[b];
                    let (r, t) = corners[c];
                    if (u - x) * (t - y) > (v - y) * (r - x) {
                        path.move_to(corners[a]).line_to(corners[b]).line_to(corners[c]).line_to(corners[d]).close();
                    }
                }
            }
            Some(path.detach())
        });
        // blocks standing before the player hide what is behind them; one beside it only hides the rear half
        let faces = staged.then(|| viewer.view.cover(ui)).flatten().unwrap_or_default();
        let outline = |front_only: bool| {
            let mut path = velo_canvas::skia_safe::PathBuilder::new();
            for (face, before) in &faces {
                if front_only && !before {
                    continue;
                }
                let mut points: Vec<(f32, f32)> = face.iter().map(|(x, y)| ((x - lx) as f32, (y - ly) as f32)).collect();
                // one winding, so that faces over each other stay solid
                let area: f32 = points.iter().zip(points.iter().cycle().skip(1)).map(|(a, b)| a.0 * b.1 - b.0 * a.1).sum();
                if area < 0.0 {
                    points.reverse();
                }
                path.move_to(points[0]);
                for p in &points[1..] {
                    path.line_to(*p);
                }
                path.close();
            }
            path.detach()
        };
        let cut = |g: &mut GraphicsContext, path: &velo_canvas::skia_safe::Path| {
            g.save();
            g.clip_path(path);
            g.clear_rect(0.0, 0.0, lw, lh);
            g.restore();
        };
        let (behind, before) = (outline(false), outline(true));
        back.paint(ui, |g| {
            draw(&env, g, &sprites, false, false);
            if !behind.is_empty() {
                cut(g, &behind);
            }
            if let Some(path) = mask {
                g.save();
                g.clip_path(&path);
                g.clear_rect(0.0, 0.0, lw, lh);
                g.restore();
            }
        });
        front.paint(ui, |g| {
            draw(&env, g, &sprites, true, false);
            if !before.is_empty() {
                cut(g, &before);
            }
        });
    });
}

fn burst_sprites(burst: &killfx::Burst, settings: Settings, width: f64, height: f64, angle: f64) -> Vec<Sprite> {
    let framing = killfx::preview_framing(burst.kind.get());
    let distance = KILL_DISTANCE * framing.get(1) as f64;
    let focal = focal_of(height);
    let k = focal / distance;
    project(|out| burst.draw(settings, out), width / 2.0, height / 2.0 + (framing.get(0) as f64 * UNIT - FEET_Y) * k, focal, distance, angle, FEET_Y)
}

fn kill_burst(kind: killfx::Kind, angle: f64) -> Rc<killfx::Burst> {
    killfx::Burst::new(kind, 7).facing(angle.sin(), -angle.cos())
}

fn still(width: f64, height: f64, draw: impl FnOnce(&mut GraphicsContext)) -> Option<Image> {
    let mut canvas = Canvas::new(width, height);
    {
        let mut g = canvas.graphics()?;
        draw(&mut g);
    }
    canvas.image().map(Image::from_skia)
}

/// Shared by every thread: the art thread draws the stills, the UI thread asks for them.
static SNAPSHOTS: std::sync::Mutex<Option<HashMap<String, Image>>> = std::sync::Mutex::new(None);

fn lookup(key: &str) -> Option<Image> {
    SNAPSHOTS.lock().unwrap_or_else(|e| e.into_inner()).as_ref().and_then(|m| m.get(key).cloned())
}

fn cached(key: String, render: impl FnOnce() -> Option<Image>) -> Option<Image> {
    if let Some(found) = lookup(&key) {
        return Some(found);
    }
    let image = render()?;
    SNAPSHOTS.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashMap::new).insert(key, image.clone());
    Some(image)
}

/// [`snapshot`] if it was drawn already.
pub fn snapshot_cached(kind: aura::Kind, settings: Settings, width: f64, height: f64) -> Option<Image> {
    lookup(&format!("{kind:?}@{settings:?}@{}x{}", width as i64, height as i64))
}

/// [`kill_fx_snapshot`] if it was drawn already.
pub fn kill_fx_snapshot_cached(kind: killfx::Kind, settings: Settings, width: f64, height: f64) -> Option<Image> {
    lookup(&format!("killfx:{kind:?}@{settings:?}@{}x{}", width as i64, height as i64))
}

/// One still picture of an aura (a few seconds in, around a dim player shape) for long lists; cached. (Java also
/// keeps these on disk; drawing them here takes milliseconds, so they are only kept in memory.)
pub fn snapshot(env: &EnvRef, kind: aura::Kind, settings: Settings, width: f64, height: f64) -> Option<Image> {
    cached(format!("{kind:?}@{settings:?}@{}x{}", width as i64, height as i64), || {
        let emitter = aura::Emitter::new(kind);
        for _ in 0..90 {
            emitter.update(1.0 / 30.0, settings, 0.0, 0.0, 0.0);
        }
        snapshot_of(env, &emitter, settings, width, height)
    })
}

fn snapshot_of(env: &EnvRef, emitter: &aura::Emitter, settings: Settings, width: f64, height: f64) -> Option<Image> {
    still_for_gate(env, emitter, settings, width, height, true)
}

/// The picture of an emitter as `snapshot` frames it; `additive` false = the live card's blending. Public for the
/// pixel gate, which seeds the emitter.
#[doc(hidden)]
pub fn still_for_gate(env: &EnvRef, emitter: &aura::Emitter, settings: Settings, width: f64, height: f64, additive: bool) -> Option<Image> {
    let kind = emitter.kind.get();
    let focal = focal_of(height);
    let (distance, cy) = card_framing(kind, height);
    let sprites = project(|out| emitter.draw(settings, 0.0, 0.0, 0.0, out), width / 2.0, cy, focal, distance, 0.5, FEET_Y);
    still(width, height, |g| {
        draw(env, g, &sprites, false, additive);
        silhouette(g, width / 2.0, cy, focal / distance);
        draw(env, g, &sprites, true, additive);
    })
}

/// The frames of a looping card picture (`previewFrames`): `layer` 0 = all, 1 = behind the body, 2 = in front.
pub fn preview_frames(env: &EnvRef, kind: aura::Kind, width: f64, height: f64, frames: usize, fps: f32, layer: u8) -> Vec<Image> {
    let settings = Settings::default();
    let emitter = aura::Emitter::new(kind);
    for _ in 0..120 {
        emitter.update(1.0 / 30.0, settings, 0.0, 0.0, 0.0);
    }
    let focal = focal_of(height);
    let (distance, cy) = card_framing(kind, height);
    (0..frames)
        .filter_map(|i| {
            emitter.update(1.0 / fps, settings, 0.0, 0.0, 0.0);
            let angle = 0.5 + 0.35 * (2.0 * std::f64::consts::PI * i as f64 / frames as f64).sin();
            let sprites = project(|out| emitter.draw(settings, 0.0, 0.0, 0.0, out), width / 2.0, cy, focal, distance, angle, FEET_Y);
            still(width, height, |g| {
                if layer != 2 {
                    draw(env, g, &sprites, false, true);
                }
                if layer == 0 {
                    silhouette(g, width / 2.0, cy, focal / distance);
                }
                if layer != 1 {
                    draw(env, g, &sprites, true, true);
                }
            })
        })
        .collect()
}

/// A Store card's picture: the aura around a dim player shape, turning slowly.
pub fn card(ui: &mut Ui, env: &EnvRef, kind: aura::Kind, settings: impl Fn() -> Settings + 'static, width: f64, height: f64) -> NodeId {
    // behind / player shape (drawn once) / in front
    let mut back = Layer::new(ui, width, height);
    let mut shape = Layer::new(ui, width, height);
    let mut front = Layer::new(ui, width, height);
    let pane = ui.stack(&[back.node, shape.node, front.node]);
    ui.set_mouse_transparent(pane, true);
    let (distance, cy) = card_framing(kind, height);
    shape.paint(ui, |g| silhouette(g, width / 2.0, cy, focal_of(height) / distance));
    let env = env.clone();
    let emitter = aura::Emitter::new(kind);
    let mut last = 0u64;
    let mut shape_scale = 1.0;
    while_shown(ui, pane, move |ui, now| {
        // ~30 fps, holding still while the page scrolls
        if now - last < 33_000_000 || crate::render_gate::scrolling() {
            return;
        }
        last = now;
        let scale = ui.window_of(pane).map_or(1.0, |w| ui.window_scale(w));
        if scale != shape_scale {
            shape_scale = scale;
            shape.paint(ui, |g| silhouette(g, width / 2.0, cy, focal_of(height) / distance));
        }
        let s = settings();
        emitter.update(emitter.tick(now as i64), s, 0.0, 0.0, 0.0);
        // a camera like the viewer's, zoomed so the whole aura fits
        let angle = now as f64 / 4e9;
        let sprites = project(|out| emitter.draw(s, 0.0, 0.0, 0.0, out), width / 2.0, cy, focal_of(height), distance, angle, FEET_Y);
        back.paint(ui, |g| draw(&env, g, &sprites, false, false));
        front.paint(ui, |g| draw(&env, g, &sprites, true, false));
    });
    pane
}

/// Asks a card to start over (`restartKillFx`).
#[derive(Clone, Default)]
struct Restart(Rc<Cell<bool>>);

/// Starts a card made by [`kill_fx_card`] over now.
pub fn restart_kill_fx(ui: &Ui, card: NodeId) {
    if let Some(r) = ui.data::<Restart>(card) {
        r.0.set(true);
    }
}

/// A Store card / page picture of a kill effect: it plays over and over, on a dim figure until the hit. `on_start`
/// runs with each play (the sound), `on_leave` when the card leaves the screen (stop the sound).
#[allow(clippy::too_many_arguments)]
pub fn kill_fx_card(
    ui: &mut Ui,
    env: &EnvRef,
    kind: killfx::Kind,
    settings: impl Fn() -> Settings + 'static,
    width: f64,
    height: f64,
    on_start: impl Fn(&mut Ui) + 'static,
    on_leave: impl Fn(&mut Ui) + 'static,
) -> NodeId {
    kill_fx_layers(ui, env, kind, settings, width, height, on_start, on_leave, true)
}

/// The same effect without the dim figure, to lie over a real one. The second value places it: the card is `height`
/// tall for a figure `tall` pixels high, and its feet are at `(width / 2, feet)`.
#[allow(clippy::too_many_arguments)]
pub fn kill_fx_over(
    ui: &mut Ui,
    env: &EnvRef,
    kind: killfx::Kind,
    settings: impl Fn() -> Settings + 'static,
    tall: f64,
    on_start: impl Fn(&mut Ui) + 'static,
    on_leave: impl Fn(&mut Ui) + 'static,
) -> (NodeId, (f64, f64, f64)) {
    let framing = killfx::preview_framing(kind);
    let k = tall / 30.0;
    let height = k * KILL_DISTANCE * framing.get(1) as f64 * 2.0 * 15f64.to_radians().tan();
    let width = height * 0.9;
    let feet = height / 2.0 + (framing.get(0) as f64 * UNIT - FEET_Y) * k + 10.0 * k;
    let node = kill_fx_layers(ui, env, kind, settings, width, height, on_start, on_leave, false);
    (node, (width, height, feet))
}

#[allow(clippy::too_many_arguments)]
fn kill_fx_layers(
    ui: &mut Ui,
    env: &EnvRef,
    kind: killfx::Kind,
    settings: impl Fn() -> Settings + 'static,
    width: f64,
    height: f64,
    on_start: impl Fn(&mut Ui) + 'static,
    on_leave: impl Fn(&mut Ui) + 'static,
    victim: bool,
) -> NodeId {
    let mut back = Layer::new(ui, width, height);
    let mut shape = Layer::new(ui, width, height);
    let mut front = Layer::new(ui, width, height);
    let pane = ui.stack(&[back.node, shape.node, front.node]);
    ui.set_mouse_transparent(pane, true);
    let angle = 0.45;
    let framing = killfx::preview_framing(kind);
    let k = focal_of(height) / (KILL_DISTANCE * framing.get(1) as f64);
    let cy = height / 2.0 + (framing.get(0) as f64 * UNIT - FEET_Y) * k;
    let restart = Restart::default();
    ui.set_data(pane, restart.clone());
    ui.listen(pane, crate::node::Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_none() {
            on_leave(ui);
        }
    });
    let env = env.clone();
    let mut burst: Option<Rc<killfx::Burst>> = None;
    let mut idle = 0.4f64;
    let mut last: Option<u64> = None;
    while_shown(ui, pane, move |ui, now| {
        if restart.0.replace(false) {
            burst = None;
            idle = 10.0;
        }
        if last.is_some_and(|l| now - l < 33_000_000) {
            return;
        }
        let dt = last.map_or(0.0, |l| ((now - l) as f64 / 1e9).min(0.1) as f32);
        last = Some(now);
        if burst.as_ref().is_none_or(|b| b.done()) {
            idle += dt as f64;
            if idle < if burst.is_none() { 0.4 } else { 0.8 } {
                back.paint(ui, |_| {});
                front.paint(ui, |_| {});
                return;
            }
            burst = Some(kill_burst(kind, angle));
            idle = 0.0;
            on_start(ui);
        }
        let Some(b) = &burst else { return };
        let s = settings();
        b.update(dt, s);
        let sprites = burst_sprites(b, s, width, height, angle);
        // the victim stands there until the hit
        let fade = (1.0 - b.time() as f64 * 5.0).max(0.0);
        shape.paint(ui, |g| {
            if victim && fade > 0.0 {
                g.set_global_alpha(fade);
                silhouette(g, width / 2.0, cy, k);
                g.set_global_alpha(1.0);
            }
        });
        back.paint(ui, |g| draw(&env, g, &sprites, false, false));
        front.paint(ui, |g| draw(&env, g, &sprites, true, false));
    });
    pane
}

/// A still of a kill effect at its most striking moment; cached.
pub fn kill_fx_snapshot(env: &EnvRef, kind: killfx::Kind, settings: Settings, width: f64, height: f64) -> Option<Image> {
    cached(format!("killfx:{kind:?}@{settings:?}@{}x{}", width as i64, height as i64), || {
        let burst = kill_burst(kind, 0.45);
        let steps = (killfx::highlight(kind) * 30.0 + 0.5).floor() as i32;
        for _ in 0..steps {
            burst.update(1.0 / 30.0, settings);
        }
        let sprites = burst_sprites(&burst, settings, width, height, 0.45);
        still(width, height, |g| {
            draw(env, g, &sprites, false, true);
            draw(env, g, &sprites, true, true);
        })
    })
}

/// Every frame of one play of a kill effect (`killFxFrames`, the website's previews).
pub fn kill_fx_frames(env: &EnvRef, kind: killfx::Kind, width: f64, height: f64, fps: u32) -> Vec<Image> {
    let settings = Settings::default();
    let burst = kill_burst(kind, 0.45);
    let framing = killfx::preview_framing(kind);
    let k = focal_of(height) / (KILL_DISTANCE * framing.get(1) as f64);
    let cy = height / 2.0 + (framing.get(0) as f64 * UNIT - FEET_Y) * k;
    let frames = ((killfx::duration(kind) as f64 + 0.9) * fps as f64).ceil() as u32;
    (0..frames)
        .filter_map(|i| {
            // a moment of the victim standing, then the effect
            if i >= fps / 3 {
                burst.update(1.0 / fps as f32, settings);
            }
            let fade = if i < fps / 3 { 1.0 } else { (1.0 - burst.time() as f64 * 5.0).max(0.0) };
            let sprites = burst_sprites(&burst, settings, width, height, 0.45);
            still(width, height, |g| {
                draw(env, g, &sprites, false, true);
                if fade > 0.0 {
                    g.set_global_alpha(fade);
                    silhouette(g, width / 2.0, cy, k);
                    g.set_global_alpha(1.0);
                }
                draw(env, g, &sprites, true, true);
            })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strand_clears_sleeves_and_splits_at_player_depth() {
        let (sprites, _) = project_with(|p| {
            assert_eq!(p.strand(0.3, 0.0), (0.3, 0.0));
            p.clearance.set(true);
            assert_eq!(p.strand(0.0, 0.0), (0.0, 0.0));
            assert_eq!(p.strand(0.9, 0.0), (0.9, 0.0));
            let (x, z) = p.strand(0.3, -0.4);
            assert!((x.hypot(z) - 0.74).abs() < 1e-6);
            p.beam(0.4, 1.0, 0.1, 0.4, 1.1, -0.1, 0.03, 0xffffff, 1.0);
        }, 100.0, 100.0, 200.0, 100.0, 0.0, VIEWER_FEET_Y);
        assert_eq!(sprites.len(), 2);
        assert!(sprites[0].depth > 0.0 && sprites[1].depth < 0.0);
        assert_eq!((sprites[0].x2, sprites[0].y2), (sprites[1].x, sprites[1].y));
    }
}
