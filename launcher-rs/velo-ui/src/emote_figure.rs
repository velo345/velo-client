//! Port of `ui/EmoteFigureFx`: a small shaded player figure doing an emote on a canvas, and the pose helpers the 3D
//! viewers share with it.

use std::cell::RefCell;
use std::rc::Rc;
use std::sync::{Arc, Mutex};
use std::time::Instant;

use velo_canvas::{ArcType, Canvas, Color, Font, GraphicsContext, TextAlignment};
use velo_core::data::emotes::{self, Animation, EmoteType, Event, Folds, FLOATS_PER_FRAME};
use velo_core::env::EnvRef;

use crate::image::Image;
use crate::node::NodeId;
use crate::skin3d::bend::{Fold, Limb};
use crate::ui::Ui;

const REST_SECONDS: f64 = 0.9;
const BOXES: [[f32; 6]; 6] = [
    [-4.0, -8.0, -4.0, 8.0, 8.0, 8.0],
    [-4.0, 0.0, -2.0, 8.0, 12.0, 4.0],
    [-3.0, -2.0, -2.0, 4.0, 12.0, 4.0],
    [-1.0, -2.0, -2.0, 4.0, 12.0, 4.0],
    [-2.0, 0.0, -2.0, 4.0, 12.0, 4.0],
    [-2.0, 0.0, -2.0, 4.0, 12.0, 4.0],
];
const FACES: [[usize; 4]; 6] = [[0, 1, 3, 2], [4, 5, 7, 6], [0, 1, 5, 4], [2, 3, 7, 6], [0, 2, 6, 4], [1, 3, 7, 5]];

pub const REST: [f32; FLOATS_PER_FRAME] = [
    0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -5.0, 2.0, 0.0, 0.0, 0.0, 0.0, 5.0, 2.0, 0.0, 0.0, 0.0, 0.0, -1.9, 12.0,
    0.0, 0.0, 0.0, 0.0, 1.9, 12.0, 0.0, 0.0, 0.0, 0.0,
];

/// `new Random().nextDouble()`: only used for decoration.
pub(crate) fn random() -> f64 {
    thread_local!(static STATE: std::cell::Cell<u64> = const { std::cell::Cell::new(0) });
    STATE.with(|s| {
        let mut x = s.get();
        if x == 0 {
            x = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(1, |d| d.as_nanos() as u64) | 1;
        }
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
        s.set(x);
        (x >> 11) as f64 / (1u64 << 53) as f64
    })
}

/// A point of a part's own frame into model space (rotation Z * Y * X around the pivot, like ModelPart).
pub fn transform(pose: &[f32], part: usize, lx: f64, ly: f64, lz: f64) -> [f64; 3] {
    let o = part * 6;
    let (sx, cx) = (pose[o + 3] as f64).sin_cos();
    let (y1, z1, x1) = (ly * cx - lz * sx, ly * sx + lz * cx, lx);
    let (sy, cy) = (pose[o + 4] as f64).sin_cos();
    let (x2, z2) = (x1 * cy + z1 * sy, -x1 * sy + z1 * cy);
    let (sz, cz) = (pose[o + 5] as f64).sin_cos();
    [x2 * cz - y1 * sz + pose[o] as f64, x2 * sz + y1 * cz + pose[o + 1] as f64, z2 + pose[o + 2] as f64]
}

fn corners(pose: &[f32], part: usize) -> [[f64; 3]; 8] {
    let b = BOXES[part];
    let mut out = [[0.0; 3]; 8];
    let mut k = 0;
    for i in 0..2 {
        for j in 0..2 {
            for l in 0..2 {
                out[k] = transform(pose, part, (b[0] + b[3] * i as f32) as f64, (b[1] + b[4] * j as f32) as f64, (b[2] + b[5] * l as f32) as f64);
                k += 1;
            }
        }
    }
    out
}

/// The corners of a limb's upper (`lower` false) or lower half folded by `fold`, in model space: the box's own corners
/// with the joint plane in the middle, moved by [`Limb::map`](crate::skin3d::bend::Limb::map).
fn half_corners(pose: &[f32], part: usize, fold: &Fold, lower: bool) -> [[f64; 3]; 8] {
    let b = BOXES[part];
    let limb = Limb { cx: (b[0] + b[3] / 2.0) as f64, top: b[1] as f64, cz: (b[2] + b[5] / 2.0) as f64 };
    let (y0, y1) = if lower { (limb.joint(), limb.top + 12.0) } else { (limb.top, limb.joint()) };
    let mut out = [[0.0; 3]; 8];
    let mut k = 0;
    for i in 0..2 {
        for j in 0..2 {
            for l in 0..2 {
                let p = limb.map(fold, [(b[0] + b[3] * i as f32) as f64, if j == 0 { y0 } else { y1 }, (b[2] + b[5] * l as f32) as f64]);
                out[k] = transform(pose, part, p[0], p[1], p[2]);
                k += 1;
            }
        }
    }
    out
}

/// Where an event's particles come from (model pixels).
pub fn anchor(pose: &[f32], at: &str) -> [f64; 3] {
    match at {
        "head" => transform(pose, 0, 0.0, -10.0, 0.0),
        "rhand" => transform(pose, 2, -1.0, 10.0, 0.0),
        "lhand" => transform(pose, 3, 1.0, 10.0, 0.0),
        "feet" => [((pose[24] + pose[30]) / 2.0) as f64, 23.0, ((pose[26] + pose[32]) / 2.0) as f64],
        "ring" => transform(pose, 1, 0.0, 10.0, 0.0),
        _ => transform(pose, 1, 0.0, 4.0, 0.0),
    }
}

/// Anchors the flat figure knows (ground-level ones are its feet, fixed spots its chest).
pub fn anchor_of(at: &str) -> &str {
    if at.starts_with('@') {
        return "chest";
    }
    match at {
        "ground" | "front" => "feet",
        "above" => "head",
        other => other,
    }
}

/// A glyph and colour standing in for an emote effect sprite.
pub fn glyph(e: &Event) -> (String, Color) {
    let shape = e.particle.as_str();
    let g = match shape {
        "heart" => "\u{2764}",
        "note" => "\u{266A}",
        "notes" => "\u{266B}",
        "smoke" | "glow" => "\u{25CF}",
        "snowflake" => "\u{2744}",
        "bat" => "\u{1D25}",
        "ghost" => "\u{2601}",
        "z" => "Z",
        "drop" => "\u{2022}",
        "flame" => "\u{25B2}",
        "square" => "\u{25A0}",
        "skull" => "\u{2620}",
        "bolt" => "\u{26A1}",
        "anger" => "\u{2716}",
        "ring" | "bubble" => "\u{25CB}",
        "candy" => "\u{271A}",
        "sparkle" => "\u{2726}",
        "star" => "\u{2727}",
        _ => "",
    };
    let g = if !g.is_empty() {
        g.to_string()
    } else if shape.encode_utf16().count() == 1 {
        shape.to_string()
    } else if let Some(c) = e.text.as_deref().filter(|t| !t.trim().is_empty()).and_then(|t| t.chars().next()) {
        c.to_string()
    } else {
        "\u{2727}".to_string()
    };
    let c = match e.color.as_deref() {
        None | Some("rainbow") => {
            let c = crate::color::Rgba::hsb(random() * 360.0, 0.6, 1.0, 1.0);
            Color::new(c.r, c.g, c.b, 1.0)
        }
        Some(web) => Color::web(web),
    };
    (g, c)
}

/// The posed boxes, shaded, back to front (model pixels: y down, the player faces the viewer).
#[allow(clippy::too_many_arguments)]
pub fn draw_pose(g: &mut GraphicsContext, pose: &[f32], folds: Option<&Folds>, cx: f64, foot_y: f64, scale: f64, yaw: f64, accent: Color) {
    let (sin, cos) = yaw.sin_cos();
    let skin = Color::web("#e3b08e");
    let pants = Color::web("#3d3f86");
    let colors = [skin, accent, skin, skin, pants, pants];
    let mut faces: Vec<(f64, [f64; 4], [f64; 4], Color)> = Vec::new();
    // every box to draw: its corners, its colour and the joint-plane face to leave out (an elbow or a knee is two boxes)
    let mut boxes: Vec<([[f64; 3]; 8], Color, Option<usize>)> = Vec::new();
    for (part, base) in colors.iter().enumerate() {
        match folds.map(|f| f[part.saturating_sub(2)]).filter(|[bx, bz]| part >= 2 && !Fold::is_straight(*bx, *bz)) {
            Some([bx, bz]) => {
                let fold = Fold::new(bx as f64, bz as f64);
                boxes.push((half_corners(pose, part, &fold, false), *base, Some(3)));
                boxes.push((half_corners(pose, part, &fold, true), *base, Some(2)));
            }
            None => boxes.push((corners(pose, part), *base, None)),
        }
    }
    for (mut c, base, skip) in boxes {
        for p in c.iter_mut() {
            let (x, z) = (p[0], p[2]);
            p[0] = x * cos + z * sin;
            p[2] = -x * sin + z * cos;
        }
        let mean = [0, 1, 2].map(|k| c.iter().map(|p| p[k] / 8.0).sum::<f64>());
        for (face, f) in FACES.into_iter().enumerate() {
            if skip == Some(face) {
                continue;
            }
            let (a, b, d, e) = (c[f[0]], c[f[1]], c[f[3]], c[f[2]]);
            let u = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
            let v = [d[0] - a[0], d[1] - a[1], d[2] - a[2]];
            let mut n = crate::scene3d::math::cross(u, v);
            let len = crate::scene3d::math::len(n);
            if len < 1e-6 {
                continue;
            }
            n = n.map(|x| x / len);
            let out = [0, 1, 2].map(|k| (a[k] + e[k]) / 2.0 - mean[k]);
            if crate::scene3d::math::dot(n, out) < 0.0 {
                n = n.map(|x| -x);
            }
            if n[2] > 0.02 {
                continue;
            }
            let light = 0.55 + 0.45 * (-0.45 * n[0] - 0.6 * n[1] - 0.65 * n[2]).max(0.0);
            let mut xs = [0.0; 4];
            let mut ys = [0.0; 4];
            let mut depth = 0.0;
            for k in 0..4 {
                let p = c[f[k]];
                xs[k] = cx + p[0] * scale;
                ys[k] = foot_y + (p[1] - 24.0) * scale;
                depth += p[2];
            }
            faces.push((depth / 4.0, xs, ys, base.derive_color(0.0, 1.0, light, 1.0)));
        }
    }
    faces.sort_by(|a, b| b.0.partial_cmp(&a.0).unwrap_or(std::cmp::Ordering::Equal));
    for (_, xs, ys, color) in faces {
        g.set_fill(color);
        g.fill_polygon(&xs, &ys, 4);
        g.set_stroke(color);
        g.set_line_width(0.6);
        g.stroke_polygon(&xs, &ys, 4);
    }
}

pub struct Sprite {
    glyph: String,
    color: Color,
    x: f64,
    y: f64,
    vx: f64,
    vy: f64,
    born: f64,
    life: f64,
}

/// The particles flying in one figure.
#[derive(Default)]
pub struct Sprites {
    list: Vec<Sprite>,
    fired: Option<f64>,
}

/// One frame of the figure at `t` seconds, drawn into a canvas of `w` x `h`.
#[allow(clippy::too_many_arguments)]
pub fn draw(g: &mut GraphicsContext, w: f64, h: f64, a: Option<&Animation>, accent: Color, t: f64, sprites: &mut Sprites) {
    g.clear_rect(0.0, 0.0, w, h);
    let scale = ((h - 12.0) / 40.0).min(w / 30.0);
    let cx = w / 2.0;
    let foot_y = h - 6.0;
    let mut pose = REST;
    let mut folds = None;
    if let Some(a) = a {
        let cycle = a.duration() + if a.looping { 0.0 } else { REST_SECONDS };
        let local = t % cycle;
        if local <= a.duration() {
            folds = a.pose_bent(local * a.fps, &mut pose);
        }
        fire(a, t, cycle, &pose, [cx, foot_y, scale], sprites);
    }
    draw_pose(g, &pose, folds.as_ref(), cx, foot_y, scale, (28.0 + (t * 0.6).sin() * 12.0).to_radians(), accent);
    sprites.list.retain(|s| t - s.born <= s.life);
    g.set_text_align(TextAlignment::Center);
    g.set_font(Font::weighted("System", true, (scale * 3.2).max(9.0)));
    for s in &sprites.list {
        let age = t - s.born;
        g.set_global_alpha((1.0 - age / s.life).max(0.0));
        g.set_fill(s.color);
        g.fill_text(&s.glyph, s.x + s.vx * age, s.y + s.vy * age);
    }
    g.set_global_alpha(1.0);
    if a.is_none() {
        g.set_stroke(Color::rgba(255, 255, 255, 0.7));
        g.set_line_width(1.5);
        g.stroke_arc(cx - 5.0, foot_y - 38.0 * scale, 10.0, 10.0, -(t * 360.0) % 360.0, 260.0, ArcType::Open);
    }
}

fn fire(a: &Animation, t: f64, cycle: f64, pose: &[f32], [cx, foot_y, scale]: [f64; 3], sprites: &mut Sprites) {
    let from = sprites.fired.unwrap_or(-1.0);
    sprites.fired = Some(t);
    let first = (from.max(0.0) / cycle).floor() as i64;
    let last = (t / cycle).floor() as i64;
    for k in first..=last {
        for e in &a.events {
            let at = k as f64 * cycle + e.t;
            if at <= from || at > t {
                continue;
            }
            let p = anchor(pose, anchor_of(&e.at));
            let (ax, ay) = (cx + p[0] * scale, foot_y + (p[1] - 24.0) * scale);
            for _ in 0..(e.count / 3).clamp(1, 6) {
                let (glyph, color) = glyph(e);
                let spread = (e.spread * 16.0 * scale).max(2.0);
                sprites.list.push(Sprite {
                    glyph,
                    color,
                    x: ax + (random() - 0.5) * spread,
                    y: ay + (random() - 0.5) * spread,
                    vx: (random() - 0.5) * 10.0,
                    vy: -12.0 - e.up * 60.0 - random() * 8.0,
                    born: t,
                    life: 0.9 + random() * 0.5,
                });
            }
        }
    }
    let len = sprites.list.len();
    if len > 40 {
        sprites.list.drain(..len - 40);
    }
}

/// `EmoteFigureFx.create`: a `width` x `height` canvas node looping the emote (the figure stands on the bottom
/// edge), animating at ~30 fps while on screen.
pub fn create(ui: &mut Ui, env: &EnvRef, kind: &EmoteType, width: f64, height: f64) -> NodeId {
    create_with(ui, env, kind, width, height, false)
}

/// [`create`] for a grid of many figures: a still picture of the emote, which moves only while the mouse is over the figure or the
/// tile around it (twenty figures redrawn 30 times a second were most of a Locker frame).
pub fn create_still(ui: &mut Ui, env: &EnvRef, kind: &EmoteType, width: f64, height: f64) -> NodeId {
    create_with(ui, env, kind, width, height, true)
}

fn create_with(ui: &mut Ui, env: &EnvRef, kind: &EmoteType, width: f64, height: f64, on_hover: bool) -> NodeId {
    let node = ui.canvas(width, height);
    let accent = Color::web(&kind.accent);
    let animation: Arc<Mutex<Option<Arc<Animation>>>> = Arc::new(Mutex::new(emotes::ready(kind)));
    if animation.lock().is_ok_and(|a| a.is_none()) {
        let slot = animation.clone();
        emotes::load(env, kind, move |a| {
            if let Ok(mut s) = slot.lock() {
                *s = Some(a);
            }
        });
    }
    let surface = Rc::new(RefCell::new((Canvas::new(width, height), Sprites::default())));
    let start = Instant::now();
    // whether the picture on show was drawn with the animation (the still shows 40 % into the move, where the pose says what it is)
    let still_at = Rc::new(std::cell::Cell::new(false));
    // the window's pixel density the picture was drawn for (the first one is made before the node is in a window)
    let drawn_scale = Rc::new(std::cell::Cell::new(0.0f64));
    let animation_now = animation.clone();
    let paint = {
        let surface = surface.clone();
        let still_at = still_at.clone();
        let drawn_scale = drawn_scale.clone();
        move |ui: &mut Ui, frozen: bool| {
            let scale = ui.window_of(node).map(|w| ui.window_scale(w)).unwrap_or(1.0);
            drawn_scale.set(scale);
            let mut s = surface.borrow_mut();
            let (canvas, sprites) = &mut *s;
            canvas.resize(width * scale, height * scale);
            if let Some(mut g) = canvas.graphics() {
                g.save();
                g.scale(scale, scale);
                let a = animation.lock().ok().and_then(|a| a.clone());
                let t = if frozen { a.as_ref().map_or(0.0, |a| a.duration() * 0.4) } else { start.elapsed().as_secs_f64() };
                still_at.set(a.is_some());
                draw(&mut g, width, height, a.as_deref(), accent, t, sprites);
                g.restore();
            }
            let image = canvas.image().map(Image::from_skia);
            ui.set_canvas_image(node, image);
        }
    };
    paint(ui, on_hover);
    let mut last = 0u64;
    let pace = Rc::new(std::cell::Cell::new(33.0));
    if on_hover {
        pace.set(100.0);
    }
    let was_hot = std::cell::Cell::new(false);
    let timer_pace = pace.clone();
    crate::scene3d::view::while_shown_paced(ui, node, Some(pace), move |ui, now| {
        if on_hover {
            // the tile around the figure counts (figure, its picture box, the tile)
            let mut at = Some(node);
            let mut hot = false;
            for _ in 0..3 {
                let Some(n) = at else { break };
                hot |= ui.is_hover(n);
                at = ui.parent(n);
            }
            timer_pace.set(if hot { 33.0 } else { 100.0 });
            if !hot {
                // the emote arrived after the still was drawn: draw the still again; else nothing to do
                let scale = ui.window_of(node).map(|w| ui.window_scale(w)).unwrap_or(1.0);
                if was_hot.replace(false) || scale != drawn_scale.get() || (!still_at.get() && animation_now.lock().is_ok_and(|a| a.is_some())) {
                    paint(ui, true);
                }
                return;
            }
            was_hot.set(true);
        }
        if now.saturating_sub(last) < 33_000_000 || crate::render_gate::scrolling() {
            return;
        }
        last = now;
        paint(ui, false);
    });
    node
}
