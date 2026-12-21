//! The layered pixel worlds (`assets/worlds`, 400 x 267 shown of 424): parallax layers with their small animations. The same drawing
//! as `scene()` in `design/launcher-redesign/base.js`.

use crate::color::Rgba;
use crate::image::Image;
use skia_safe::{surfaces, Canvas, Color, FilterMode, MipmapMode, Paint, PathBuilder, Rect, SamplingOptions, Surface};
use std::cell::RefCell;
use std::collections::HashMap;

pub const W: f64 = 400.0;
pub const H: f64 = 267.0;
/// The share of the free space left / above when the picture covers a box (`object-position`).
pub const HOME_FOCUS: (f64, f64) = (0.5, 0.46);
pub const THUMB_FOCUS: (f64, f64) = (0.24, 0.6);

#[derive(Clone, Copy, PartialEq)]
enum Mote {
    None,
    Leaf,
    Ember,
    Snow,
}

pub struct World {
    pub id: &'static str,
    pub name: &'static str,
    /// A light sky: the window buttons need a plate behind them.
    pub bright: bool,
    layers: [&'static [u8]; 6],
    /// x, y, width, height of the glittering water, and its colour.
    shimmer: Option<([f64; 4], &'static str)>,
    fall: Option<([f64; 4], &'static str)>,
    stars: Option<&'static str>,
    shooting: bool,
    mote: Mote,
    mote_color: &'static str,
}

macro_rules! layers {
    ($id:literal) => {
        [
            include_bytes!(concat!("../assets/worlds/w_", $id, "_sky.png")),
            include_bytes!(concat!("../assets/worlds/w_", $id, "_cloud.png")),
            include_bytes!(concat!("../assets/worlds/w_", $id, "_far.png")),
            include_bytes!(concat!("../assets/worlds/w_", $id, "_mid.png")),
            include_bytes!(concat!("../assets/worlds/w_", $id, "_near.png")),
            include_bytes!(concat!("../assets/worlds/w_", $id, "_ground.png")),
        ]
    };
}

pub static ALL: [World; 6] = [
    World {
        id: "crimson",
        name: "Crimson",
        bright: false,
        layers: layers!("crimson"),
        shimmer: Some(([70.0, 174.0, 90.0, 12.0], "#ffe3ae")),
        fall: None,
        stars: Some("#ffd9b8"),
        shooting: false,
        mote: Mote::None,
        mote_color: "#ffffff",
    },
    World {
        id: "night",
        name: "Night",
        bright: false,
        layers: layers!("night"),
        shimmer: Some(([92.0, 168.0, 60.0, 20.0], "#f2fbff")),
        fall: None,
        stars: Some("#d8ecf6"),
        shooting: true,
        mote: Mote::None,
        mote_color: "#ffffff",
    },
    World {
        id: "verdant",
        name: "Verdant",
        bright: true,
        layers: layers!("verdant"),
        shimmer: Some(([146.0, 177.0, 160.0, 11.0], "#dbe3c4")),
        fall: Some(([262.0, 99.0, 14.0, 76.0], "#f4faea")),
        stars: None,
        shooting: false,
        mote: Mote::Leaf,
        mote_color: "#8fb765",
    },
    World {
        id: "end",
        name: "End",
        bright: false,
        layers: layers!("end"),
        shimmer: None,
        fall: None,
        stars: Some("#e6d6ff"),
        shooting: false,
        mote: Mote::None,
        mote_color: "#ffffff",
    },
    World {
        id: "ember",
        name: "Ember",
        bright: true,
        layers: layers!("ember"),
        shimmer: None,
        fall: None,
        stars: None,
        shooting: false,
        mote: Mote::Ember,
        mote_color: "#f6d398",
    },
    World {
        id: "frost",
        name: "Frost",
        bright: true,
        layers: layers!("frost"),
        shimmer: Some(([66.0, 166.0, 58.0, 20.0], "#fdf3ea")),
        fall: None,
        stars: None,
        shooting: false,
        mote: Mote::Snow,
        mote_color: "#e9f1f8",
    },
];

/// The world called `id`; the first one for a name nobody knows.
pub fn by_id(id: &str) -> &'static World {
    ALL.iter().find(|w| w.id == id).unwrap_or(&ALL[0])
}

type Layers = [Option<Image>; 6];

thread_local! {
    /// Decoded layers of the worlds shown last (about 2.5 MB each): at most two stay.
    static DECODED: RefCell<Vec<(&'static str, std::rc::Rc<Layers>)>> = const { RefCell::new(Vec::new()) };
    static THUMBS: RefCell<HashMap<(&'static str, i32, i32), Image>> = RefCell::default();
}

fn decoded(world: &World) -> std::rc::Rc<Layers> {
    DECODED.with(|d| {
        let mut d = d.borrow_mut();
        if let Some(i) = d.iter().position(|(id, _)| *id == world.id) {
            return d[i].1.clone();
        }
        let layers = std::rc::Rc::new(world.layers.map(Image::from_bytes));
        if d.len() >= 2 {
            d.remove(0);
        }
        d.push((world.id, layers.clone()));
        layers
    })
}

fn fill(canvas: &Canvas, color: &str, alpha: f64, x: f64, y: f64, w: f64, h: f64) {
    let [r, g, b, _] = Rgba::web(color).bytes();
    let mut paint = Paint::default();
    paint.set_anti_alias(false);
    paint.set_color(Color::from_argb((alpha.clamp(0.0, 1.0) * 255.0) as u8, r, g, b));
    canvas.draw_rect(Rect::from_xywh(x as f32, y as f32, w as f32, h as f32), &paint);
}

/// One frame at `t` seconds into a 400 x 267 canvas; `mx`, `my` = the pointer, -0.5 to 0.5.
pub fn draw(canvas: &Canvas, world: &World, t: f64, mx: f64, my: f64) {
    const DEPTH: [f64; 6] = [0.0, 3.0, 4.0, 9.0, 15.0, 20.0];
    let layers = decoded(world);
    for (n, layer) in layers.iter().enumerate() {
        let Some(image) = layer else { continue };
        let ox = -12.0 - (mx * DEPTH[n]).round();
        let oy = if n == 5 { 0.0 } else { (my * DEPTH[n] * 0.25).round() };
        let x = if n == 1 { (-((t * 1.4 + 12.0 + mx * 3.0).rem_euclid(424.0))).trunc() } else { ox };
        canvas.draw_image(image.skia(), (x as f32, oy as f32), None);
        match n {
            0 => sky(canvas, world, t),
            3 => water(canvas, world, t, ox, oy),
            _ => {}
        }
    }
    motes(canvas, world, t);
}

fn sky(canvas: &Canvas, world: &World, t: f64) {
    if let Some(color) = world.stars {
        for q in 0..14 {
            let k = f64::from(q);
            let a = (t * (0.5 + f64::from(q % 4) * 0.2) + k * 2.1).sin();
            if a > 0.3 {
                fill(canvas, color, a, f64::from((q * 149 + 31) % 400), f64::from((q * 53 + 7) % 84), 1.0, 1.0);
            }
        }
    }
    let c = t % 11.0;
    if world.shooting && c < 0.7 {
        for q in 0..9 {
            let k = f64::from(q);
            let (x, y) = ((60.0 + c * 150.0 - k * 2.0).trunc(), (20.0 + c * 50.0 - k * 0.7).trunc());
            fill(canvas, "#ffffff", 1.0 - c / 0.7, x, y, if q < 3 { 2.0 } else { 1.0 }, 1.0);
        }
    }
}

fn water(canvas: &Canvas, world: &World, t: f64, ox: f64, oy: f64) {
    if let Some(([x, y, across, down], color)) = world.shimmer {
        for q in 0..9 {
            let k = f64::from(q);
            let c = (t * 1.1 + k * 1.9).sin();
            if c > 0.0 {
                let w = (c * (8.0 + f64::from(q % 3) * 7.0)).trunc();
                let at = ((k * 37.0 + t * 2.0) % (across - w).max(1.0)).trunc();
                fill(canvas, color, 1.0, x + ox + at, y + oy + (k * 5.0) % down, w, 1.0);
            }
        }
    }
    if let Some(([x, y, across, down], color)) = world.fall {
        for q in 0..(across * 1.6) as i32 {
            let k = f64::from(q);
            let c = (t * 34.0 + k * 23.0) % down;
            fill(canvas, color, 0.7, x + ox + (k * 5.0) % across, y + oy + c.trunc(), 1.0, (down - c).min(5.0));
        }
    }
}

fn motes(canvas: &Canvas, world: &World, t: f64) {
    if world.mote == Mote::None {
        return;
    }
    let up = world.mote == Mote::Ember;
    for i in 0..if world.mote == Mote::Snow { 70 } else { 26 } {
        let k = f64::from(i);
        let speed = 5.0 + f64::from(i % 6) * 2.4;
        let y = (k * 47.0 + if up { -1.0 } else { 1.0 } * t * speed).rem_euclid(H);
        let x = (k * 83.0 + (t * 0.7 + k).sin() * 7.0 + t * if up { 2.0 } else { 4.0 }).rem_euclid(W);
        let size = if i % 6 == 0 { 2.0 } else { 1.0 };
        fill(canvas, world.mote_color, 0.3 + f64::from(i % 3) * 0.3, x.trunc(), y.trunc(), size, size);
    }
}

/// The part of the new world that is open `q` (0 to 1) into the change: 12 px blocks from the left.
pub fn clip_wipe(canvas: &Canvas, q: f64) {
    let mut path = PathBuilder::new();
    let mut y = 0;
    while f64::from(y) < H {
        let blocks = ((q * 1.35 - f64::from((y * 7) % 5) * 0.07) * W / 12.0).ceil();
        if blocks > 0.0 {
            path.add_rect(Rect::from_xywh(0.0, y as f32, (blocks * 12.0) as f32, 12.0), None, None);
        }
        y += 12;
    }
    canvas.clip_path(&path.detach(), None, false);
}

/// The 400 x 267 surface the frames are drawn into.
pub fn surface() -> Option<Surface> {
    surfaces::raster_n32_premul((W as i32, H as i32))
}

/// Where the picture lies in a box it covers: scale, left, top.
pub fn cover(width: f64, height: f64, focus: (f64, f64)) -> (f64, f64, f64) {
    let scale = (width / W).max(height / H);
    (scale, (width - W * scale) * focus.0, (height - H * scale) * focus.1)
}

/// Draws a finished frame over the whole box, pixel by pixel.
pub fn paint_cover(canvas: &Canvas, frame: &skia_safe::Image, width: f64, height: f64, focus: (f64, f64)) {
    let (scale, x, y) = cover(width, height, focus);
    canvas.save();
    canvas.clip_rect(Rect::from_wh(width as f32, height as f32), None, false);
    let to = Rect::from_xywh(x as f32, y as f32, (W * scale) as f32, (H * scale) as f32);
    canvas.draw_image_rect_with_sampling_options(frame, None, to, SamplingOptions::new(FilterMode::Nearest, MipmapMode::None), &Paint::default());
    canvas.restore();
}

/// A still picture of a world, cropped to `width` x `height` (made once per size).
pub fn thumbnail(world: &World, width: i32, height: i32, focus: (f64, f64)) -> Option<Image> {
    if let Some(image) = THUMBS.with(|t| t.borrow().get(&(world.id, width, height)).cloned()) {
        return Some(image);
    }
    let mut full = surface()?;
    draw(full.canvas(), world, 12.0, 0.0, 0.0);
    let mut out = surfaces::raster_n32_premul((width, height))?;
    paint_cover(out.canvas(), &full.image_snapshot(), f64::from(width), f64::from(height), focus);
    let image = Image::from_skia(out.image_snapshot());
    THUMBS.with(|t| t.borrow_mut().insert((world.id, width, height), image.clone()));
    Some(image)
}
