//! `velo.client.cosmetics.capeart.CapeArt` (shared with the game): custom cloak uploads - [`detect`] tells a real
//! cloak texture from an ordinary picture, [`convert`] turns any picture into one.
//!
//! Pixels are the same as Java's (tested against it). GIF files are written by another encoder than ImageIO's, so
//! their bytes (palette) differ.

use std::collections::HashMap;
use std::sync::Arc;

pub const LAYOUT_WIDTH: usize = 64;
pub const LAYOUT_HEIGHT: usize = 32;
/// Largest still cloak texture the game and the server take.
pub const MAX_WIDTH: usize = 2048;
/// Largest animated cloak (Velo+).
pub const MAX_ANIMATED_WIDTH: usize = 1024;
/// The server's limits for animated cloaks.
pub const MAX_FRAMES: usize = 128;
pub const MAX_ANIMATED_REGION_PIXELS: u64 = 24 * 1024 * 1024;
/// The server's upload limit, with a little room.
pub const MAX_UPLOAD_BYTES: usize = 15 * 1024 * 1024 - 64 * 1024;

/// How many frames of a `width`-wide animated cloak fit the server's budget.
pub fn max_frames(width: usize) -> usize {
    let region = (width * 22 / LAYOUT_WIDTH) as u64 * (width / 2 * 17 / LAYOUT_HEIGHT) as u64;
    (MAX_ANIMATED_REGION_PIXELS / region.max(1)).min(MAX_FRAMES as u64).max(1) as usize
}

/// One ARGB frame.
#[derive(Clone, Debug, PartialEq)]
pub struct Picture {
    pub argb: Arc<Vec<u32>>,
    pub width: usize,
    pub height: usize,
}

impl Picture {
    pub fn new(argb: Vec<u32>, width: usize, height: usize) -> Picture {
        Picture { argb: Arc::new(argb), width, height }
    }

    pub fn at(&self, x: usize, y: usize) -> u32 {
        self.argb[y * self.width + x]
    }

    pub fn of(image: &image::RgbaImage) -> Picture {
        let argb = image.pixels().map(|p| u32::from(p[3]) << 24 | u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])).collect();
        Picture::new(argb, image.width() as usize, image.height() as usize)
    }

    pub fn to_image(&self) -> image::RgbaImage {
        let mut out = image::RgbaImage::new(self.width as u32, self.height as u32);
        for (pixel, c) in out.pixels_mut().zip(self.argb.iter()) {
            *pixel = image::Rgba([(c >> 16) as u8, (c >> 8) as u8, *c as u8, (c >> 24) as u8]);
        }
        out
    }
}

// ---- detection ----

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    /// A cloak texture in the 64 x 32 layout (any 2:1 size).
    Template,
    /// A cloak texture on top and an elytra texture below (1:1).
    Combined,
    /// OptiFine's 46 x 22 cloak layout.
    Optifine,
    /// Just the used 22 x 17 corner of the layout.
    Region,
    /// An ordinary picture: needs converting.
    Image,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Detection {
    pub kind: Kind,
    pub title: String,
    pub detail: String,
    pub pixel_art: bool,
}

impl Detection {
    pub fn is_cape(&self) -> bool {
        self.kind != Kind::Image
    }
}

/// Template pixels of the 64 x 32 layout nothing ever draws.
const UNUSED: [[usize; 4]; 3] = [[46, 0, 18, 32], [0, 17, 22, 15], [22, 22, 24, 10]];
/// The outside of the cloak.
const OUTSIDE: [usize; 4] = [1, 1, 10, 16];

pub fn detect(p: &Picture) -> Detection {
    let pixel_art = is_pixel_art(p);
    let (w, h) = (p.width, p.height);
    let found = |kind, title: &str, detail: String| Detection { kind, title: title.into(), detail, pixel_art };
    if w < 22 || h < 17 {
        return Detection {
            kind: Kind::Image,
            title: "Tiny picture".into(),
            detail: format!("{w} x {h} is too small to be a cloak texture - it will be scaled up."),
            pixel_art: true,
        };
    }
    let template = looks_like_template(p, w as f64 / LAYOUT_WIDTH as f64);
    if w == h * 2 && template {
        return found(Kind::Template, "Cloak texture", format!("{} cloak in the standard layout - ready to use, elytra included.", size_name(w)));
    }
    if w == h && template {
        return found(Kind::Combined, "Cloak + elytra texture", format!("{} cloak with its own elytra texture below - ready to use.", size_name(w)));
    }
    let near_ratio = |a: usize, b: usize, divisor: usize| (w as i64 * a as i64 - h as i64 * b as i64).unsigned_abs() <= (w / divisor).max(2) as u64;
    if near_ratio(22, 46, 23) && outside_covered(p, w as f64 / 46.0) {
        return found(Kind::Optifine, "OptiFine cloak", format!("An OptiFine-style cloak ({w} x {h}) - it will be fitted into the standard layout."));
    }
    if near_ratio(17, 22, 22) && outside_covered(p, w as f64 / 22.0) {
        return found(Kind::Region, "Cloak texture", format!("A cropped cloak texture ({w} x {h}) - it will be fitted into the standard layout."));
    }
    let why = if w == h * 2 { "It has a cloak's 2:1 shape, but its layout isn't a cloak's" } else { "Not a cloak texture" };
    found(Kind::Image, "Picture", format!("{why} - pick how it should sit on your cloak."))
}

/// `Math.round(float)`.
fn round_f(v: f32) -> i64 {
    f64::from(v + 0.5).floor() as i64
}

/// `Math.round(double)`.
fn round(v: f64) -> i64 {
    (v + 0.5).floor() as i64
}

fn size_name(width: usize) -> String {
    let scale = round_f(width as f32 / LAYOUT_WIDTH as f32).max(1) as usize;
    if scale > MAX_WIDTH / LAYOUT_WIDTH {
        return format!("HD ({width} x {}, used at {MAX_WIDTH} x {})", width / 2, MAX_WIDTH / 2);
    }
    if scale <= 1 {
        "Classic (64 x 32)".into()
    } else {
        format!("HD {scale}x ({width} x {})", width / 2)
    }
}

fn outside_covered(p: &Picture, unit: f64) -> bool {
    opaque_fraction(p, unit, OUTSIDE) > 0.6
}

/// Counts in the order Java's `HashMap<Integer, Integer>` iterates, so equal counts pick the same colour.
fn most_common(counts: &[(i32, usize)]) -> Option<(i32, usize)> {
    let mut capacity = 16usize;
    while counts.len() * 4 > capacity * 3 {
        capacity *= 2;
    }
    let bucket = |key: i32| ((key as u32) ^ ((key as u32) >> 16)) as usize & (capacity - 1);
    let mut ordered: Vec<(i32, usize)> = counts.to_vec();
    ordered.sort_by_key(|(k, _)| bucket(*k)); // stable: insertion order within a bucket
    ordered.into_iter().fold(None, |best: Option<(i32, usize)>, next| match best {
        Some(b) if b.1 >= next.1 => Some(b),
        _ => Some(next),
    })
}

#[derive(Default)]
struct Counts {
    order: Vec<(i32, usize)>,
    at: HashMap<i32, usize>,
}

impl Counts {
    fn add(&mut self, key: i32) {
        match self.at.get(&key) {
            Some(i) => self.order[*i].1 += 1,
            None => {
                self.at.insert(key, self.order.len());
                self.order.push((key, 1));
            }
        }
    }
}

fn looks_like_template(p: &Picture, unit: f64) -> bool {
    if opaque_fraction(p, unit, OUTSIDE) < 0.6 {
        return false;
    }
    let mut unused = Vec::new();
    for r in UNUSED {
        sample_region(p, unit, r, &mut unused);
    }
    let mut transparent = 0;
    let mut counts = Counts::default();
    for c in &unused {
        if (c >> 24) < 16 {
            transparent += 1;
        } else {
            counts.add(quantize(*c));
        }
    }
    if unused.is_empty() {
        return false;
    }
    if f64::from(transparent) >= unused.len() as f64 * 0.92 {
        return true;
    }
    // filled with one flat colour: that colour must not also be all over the art
    let dominant = most_common(&counts.order).map_or(0, |c| c.0);
    let mut flat = transparent;
    for c in &unused {
        if (c >> 24) >= 16 && near(quantize(*c), dominant) {
            flat += 1;
        }
    }
    if f64::from(flat) < unused.len() as f64 * 0.92 {
        return false;
    }
    let mut outside = Vec::new();
    sample_region(p, unit, OUTSIDE, &mut outside);
    let same = outside.iter().filter(|c| (**c >> 24) >= 16 && near(quantize(**c), dominant)).count();
    (same as f64) < outside.len() as f64 * 0.7
}

/// Up to ~32 x 32 evenly spread pixels of a layout rectangle.
fn sample_region(p: &Picture, unit: f64, r: [usize; 4], out: &mut Vec<u32>) {
    let x0 = (r[0] as f64 * unit).floor() as usize;
    let y0 = (r[1] as f64 * unit).floor() as usize;
    let x1 = p.width.min(((r[0] + r[2]) as f64 * unit).ceil() as usize);
    let y1 = p.height.min(((r[1] + r[3]) as f64 * unit).ceil() as usize);
    let step_x = (x1.saturating_sub(x0) / 32).max(1);
    let step_y = (y1.saturating_sub(y0) / 32).max(1);
    for y in (y0..y1).step_by(step_y) {
        for x in (x0..x1).step_by(step_x) {
            out.push(p.at(x, y));
        }
    }
}

fn opaque_fraction(p: &Picture, unit: f64, r: [usize; 4]) -> f64 {
    let mut px = Vec::new();
    sample_region(p, unit, r, &mut px);
    if px.is_empty() {
        return 0.0;
    }
    px.iter().filter(|c| (**c >> 24) >= 128).count() as f64 / px.len() as f64
}

fn quantize(c: u32) -> i32 {
    (c & 0xF8F8F8) as i32
}

fn near(a: i32, b: i32) -> bool {
    let d = |shift: i32| ((a >> shift) & 0xFF) - ((b >> shift) & 0xFF);
    d(16) * d(16) + d(8) * d(8) + d(0) * d(0) <= 28 * 28
}

/// Small, or only a handful of colours (sampled): scaled with hard edges so pixel art stays crisp.
pub fn is_pixel_art(p: &Picture) -> bool {
    if p.width <= 128 && p.height <= 128 {
        return true;
    }
    let mut colors = std::collections::HashSet::new();
    let step = ((((p.width as f64 * p.height as f64) / 4096.0).sqrt()) as usize).max(1);
    for y in (0..p.height).step_by(step) {
        for x in (0..p.width).step_by(step) {
            let c = p.at(x, y);
            if (c >> 24) >= 16 {
                colors.insert(c & 0xFF_FFFF);
                if colors.len() > 48 {
                    return false;
                }
            }
        }
    }
    true
}

// ---- using a detected cloak texture as it is ----

#[allow(dead_code)] // the game's entry point; checked against Java
pub fn normalize(p: &Picture, d: &Detection) -> Picture {
    normalize_within(p, d, MAX_WIDTH)
}

pub fn normalize_within(p: &Picture, d: &Detection, max_width: usize) -> Picture {
    let (w, h) = (p.width, p.height);
    let unit = match d.kind {
        Kind::Optifine => w as f64 / 46.0,
        Kind::Region => w as f64 / 22.0,
        _ => w as f64 / LAYOUT_WIDTH as f64,
    };
    let scale = (round(unit).max(0) as usize).min(max_width / LAYOUT_WIDTH).max(1);
    let out_w = LAYOUT_WIDTH * scale;
    let out_h = if d.kind == Kind::Combined { out_w } else { out_w / 2 };
    if !matches!(d.kind, Kind::Optifine | Kind::Region) && out_w == w && out_h == h {
        return p.clone();
    }
    let mut out = vec![0u32; out_w * out_h];
    let cover_w = match d.kind {
        Kind::Optifine => 46.0,
        Kind::Region => 22.0,
        _ => LAYOUT_WIDTH as f64,
    };
    let cover_h = match d.kind {
        Kind::Optifine => 22.0,
        Kind::Region => 17.0,
        Kind::Combined => LAYOUT_WIDTH as f64,
        _ => LAYOUT_HEIGHT as f64,
    };
    let dest_w = round(cover_w * scale as f64) as usize;
    let dest_h = round(cover_h * scale as f64) as usize;
    for y in 0..dest_h.min(out_h) {
        let sy = (h - 1).min((y as f64 * (h as f64 / dest_h as f64)) as usize);
        for x in 0..dest_w.min(out_w) {
            let sx = (w - 1).min((x as f64 * (w as f64 / dest_w as f64)) as usize);
            out[y * out_w + x] = p.at(sx, sy);
        }
    }
    Picture::new(out, out_w, out_h)
}

// ---- converting a picture ----

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Fit {
    Fill,
    Fit,
    Stretch,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Options {
    pub fit: Fit,
    pub zoom: f64,
    pub pan_x: f64,
    pub pan_y: f64,
    /// ARGB, or 0 for automatic.
    pub background: u32,
    pub scale: usize,
    pub pixel_art: bool,
    pub elytra: bool,
    pub art_inside: bool,
}

impl Options {
    pub fn defaults(detection: &Detection, picture: &Picture) -> Options {
        let scale = if detection.pixel_art && picture.width <= 64 { 4 } else { 16 };
        // a logo (plain or see-through border) is shown whole; a photo fills the cloak
        let fit = if border_color(picture).is_some() { Fit::Fit } else { Fit::Fill };
        Options { fit, zoom: 1.0, pan_x: 0.0, pan_y: 0.0, background: 0, scale, pixel_art: detection.pixel_art, elytra: true, art_inside: false }
    }

    pub fn with_scale(mut self, s: usize) -> Options {
        self.scale = s;
        self
    }
}

/// A colour for the cloak around the art.
pub fn auto_background(p: &Picture) -> u32 {
    if let Some(border) = border_color(p).filter(|b| *b != TRANSPARENT_BORDER) {
        return 0xFF00_0000 | border as u32;
    }
    let step_x = (p.width / 64).max(1);
    let step_y = (p.height / 64).max(1);
    let (mut r, mut g, mut b, mut n) = (0u64, 0u64, 0u64, 0u64);
    for y in (0..p.height).step_by(step_y) {
        for x in (0..p.width).step_by(step_x) {
            let c = p.at(x, y);
            if (c >> 24) >= 128 {
                r += u64::from((c >> 16) & 0xFF);
                g += u64::from((c >> 8) & 0xFF);
                b += u64::from(c & 0xFF);
                n += 1;
            }
        }
    }
    if n == 0 {
        return 0xFF1B_1B22;
    }
    shade(0xFF00_0000 | ((r / n) as u32) << 16 | ((g / n) as u32) << 8 | (b / n) as u32, 0.35)
}

const TRANSPARENT_BORDER: i32 = -1;

/// The picture's border colour when at least 60% of its edge is one flat colour, or None for a photo.
pub fn border_color(p: &Picture) -> Option<i32> {
    let mut counts = Counts::default();
    let mut total = 0usize;
    let step_x = (p.width / 64).max(1);
    let step_y = (p.height / 64).max(1);
    let mut edge = |x: usize, y: usize| {
        let c = p.at(x, y);
        counts.add(if (c >> 24) < 128 { TRANSPARENT_BORDER } else { quantize(c) });
        total += 1;
    };
    for x in (0..p.width).step_by(step_x) {
        edge(x, 0);
        edge(x, p.height - 1);
    }
    for y in (0..p.height).step_by(step_y) {
        edge(0, y);
        edge(p.width - 1, y);
    }
    most_common(&counts.order).filter(|best| best.1 as f64 >= total as f64 * 0.6).map(|b| b.0)
}

/// `argb` darkened or lightened, alpha kept.
pub fn shade(argb: u32, factor: f64) -> u32 {
    let part = |shift: u32| (f64::from((argb >> shift) & 0xFF) * factor).min(255.0) as u32;
    (argb & 0xFF00_0000) | part(16) << 16 | part(8) << 8 | part(0)
}

/// The picture as a cloak texture (`64 * scale` x `32 * scale`).
pub fn convert(src: &Picture, o: &Options) -> Picture {
    let s = o.scale.min(MAX_WIDTH / LAYOUT_WIDTH).max(1);
    let (w, h) = (LAYOUT_WIDTH * s, LAYOUT_HEIGHT * s);
    let mut out = vec![0u32; w * h];
    let bg = if o.background != 0 { o.background | 0xFF00_0000 } else { auto_background(src) };
    // the outside: the art itself
    let art = render(src, 10 * s, 16 * s, o, bg);
    blit(&mut out, w, &art, (10 * s, 16 * s), (s, s), false, 1.0);
    // its edges: the art's own border, a little darker
    edges(&mut out, w, &art, (10 * s, 16 * s), [0, s, 11 * s, s], s, 0.8);
    // the inside, facing your back: a dark lining, or the art mirrored and darkened
    if o.art_inside {
        blit(&mut out, w, &art, (10 * s, 16 * s), (12 * s, s), true, 0.45);
    } else {
        fill(&mut out, w, (12 * s, s), (10 * s, 16 * s), shade(bg, 0.6));
    }
    if o.elytra {
        // the wings, so the art shows when you fly: outer face, inner face mirrored and darker
        let wing = render(src, 10 * s, 20 * s, o, bg);
        blit(&mut out, w, &wing, (10 * s, 20 * s), (36 * s, 2 * s), false, 1.0);
        blit(&mut out, w, &wing, (10 * s, 20 * s), (24 * s, 2 * s), true, 0.7);
        edges(&mut out, w, &wing, (10 * s, 20 * s), [22 * s, 2 * s, 34 * s, 2 * s], 2 * s, 0.75);
    }
    Picture::new(out, w, h)
}

/// Strips beside / above / below a face, from its border pixels. `at` = [lx, ly, rx, topY].
fn edges(out: &mut [u32], w: usize, face: &[u32], (fw, fh): (usize, usize), [lx, ly, rx, top_y]: [usize; 4], thick: usize, dark: f64) {
    for y in 0..fh {
        let left = shade(face[y * fw], dark);
        let right = shade(face[y * fw + fw - 1], dark);
        for t in 0..thick {
            set(out, w, (lx + t) as i64, (ly + y) as i64, left);
            set(out, w, (rx + t) as i64, (ly + y) as i64, right);
        }
    }
    // top edge over the face, bottom edge next to it
    for x in 0..fw {
        let top = shade(face[x], dark);
        let bottom = shade(face[(fh - 1) * fw + x], dark);
        for t in 0..thick {
            let y = top_y as i64 - thick as i64 + t as i64;
            set(out, w, (lx + thick + x) as i64, y, top);
            set(out, w, (lx + thick + fw + x) as i64, y, bottom);
        }
    }
}

fn set(out: &mut [u32], w: usize, x: i64, y: i64, c: u32) {
    if x >= 0 && y >= 0 && (x as usize) < w && (y as usize) * w + (x as usize) < out.len() {
        out[y as usize * w + x as usize] = c;
    }
}

fn fill(out: &mut [u32], w: usize, (x0, y0): (usize, usize), (fw, fh): (usize, usize), c: u32) {
    for y in 0..fh {
        for x in 0..fw {
            set(out, w, (x0 + x) as i64, (y0 + y) as i64, c);
        }
    }
}

fn blit(out: &mut [u32], w: usize, face: &[u32], (fw, fh): (usize, usize), (x0, y0): (usize, usize), mirror: bool, dark: f64) {
    for y in 0..fh {
        for x in 0..fw {
            let c = face[y * fw + if mirror { fw - 1 - x } else { x }];
            set(out, w, (x0 + x) as i64, (y0 + y) as i64, if dark == 1.0 { c } else { shade(c, dark) });
        }
    }
}

/// The picture placed into a `tw` x `th` face per the options, composited on `bg` (opaque).
fn render(src: &Picture, tw: usize, th: usize, o: &Options, bg: u32) -> Vec<u32> {
    let (sw, sh) = (src.width as f64, src.height as f64);
    let zoom = o.zoom.max(1.0);
    let aspect = tw as f64 / th as f64;
    let (rw, rh) = match o.fit {
        Fit::Stretch => (sw / zoom, sh / zoom),
        Fit::Fit => {
            // the whole picture inside the face; empty margins are left out, so a logo isn't tiny
            let b = content_bounds(src);
            let pad = 1.08;
            let (bx, by, bw, bh) = (b[0] as f64, b[1] as f64, b[2] as f64, b[3] as f64);
            let k = (bw * pad / tw as f64).max(bh * pad / th as f64) / zoom;
            let (rw, rh) = (tw as f64 * k, th as f64 * k);
            let cx = bx + bw / 2.0 - o.pan_x * (rw - bw).abs() / 2.0;
            let cy = by + bh / 2.0 - o.pan_y * (rh - bh).abs() / 2.0;
            return sample_face(src, tw, th, o, bg, [cx - rw / 2.0, cy - rh / 2.0, rw, rh]);
        }
        Fit::Fill => {
            let cw = sw.min(sh * aspect);
            let rw = cw / zoom;
            (rw, rw / aspect)
        }
    };
    let rx = (sw - rw) / 2.0 + o.pan_x * (sw - rw).abs() / 2.0;
    let ry = (sh - rh) / 2.0 + o.pan_y * (sh - rh).abs() / 2.0;
    sample_face(src, tw, th, o, bg, [rx, ry, rw, rh])
}

/// [x, y, w, h] of the picture's content: everything that isn't see-through or its flat border colour.
fn content_bounds(p: &Picture) -> [usize; 4] {
    let border = border_color(p);
    let (mut min_x, mut min_y) = (p.width as i64, p.height as i64);
    let (mut max_x, mut max_y) = (-1i64, -1i64);
    for y in 0..p.height {
        for x in 0..p.width {
            let c = p.at(x, y);
            let empty = (c >> 24) < 24 || border.is_some_and(|b| b != TRANSPARENT_BORDER && near(quantize(c), b));
            if !empty {
                min_x = min_x.min(x as i64);
                max_x = max_x.max(x as i64);
                min_y = min_y.min(y as i64);
                max_y = max_y.max(y as i64);
            }
        }
    }
    if max_x < min_x || max_y < min_y {
        return [0, 0, p.width, p.height];
    }
    [min_x as usize, min_y as usize, (max_x - min_x + 1) as usize, (max_y - min_y + 1) as usize]
}

fn sample_face(src: &Picture, tw: usize, th: usize, o: &Options, bg: u32, [rx, ry, rw, rh]: [f64; 4]) -> Vec<u32> {
    let step_x = rw / tw as f64;
    let step_y = rh / th as f64;
    // shrinking: average a small grid of samples per pixel; growing: bilinear, or nearest for pixel art
    let sub = if o.pixel_art { 1 } else { step_x.max(step_y).ceil().min(4.0).max(1.0) as usize };
    let mut face = vec![0u32; tw * th];
    for y in 0..th {
        for x in 0..tw {
            let (mut a, mut r, mut g, mut b) = (0u64, 0u64, 0u64, 0u64);
            for j in 0..sub {
                for i in 0..sub {
                    let fx = rx + (x as f64 + (i as f64 + 0.5) / sub as f64) * step_x;
                    let fy = ry + (y as f64 + (j as f64 + 0.5) / sub as f64) * step_y;
                    let c = sample(src, fx, fy, o.pixel_art || sub > 1);
                    let ca = u64::from(c >> 24);
                    a += ca;
                    r += u64::from((c >> 16) & 0xFF) * ca;
                    g += u64::from((c >> 8) & 0xFF) * ca;
                    b += u64::from(c & 0xFF) * ca;
                }
            }
            let n = (sub * sub) as f64;
            let alpha = a as f64 / (255.0 * n);
            let part = |sum: u64| if a == 0 { 0.0 } else { (sum / a) as f64 };
            // over the background (a cloak is drawn solid: transparent pixels would turn black)
            let over = |c: f64, shift: u32| round(c * alpha + f64::from((bg >> shift) & 0xFF) * (1.0 - alpha)) as u32;
            face[y * tw + x] = 0xFF00_0000 | over(part(r), 16) << 16 | over(part(g), 8) << 8 | over(part(b), 0);
        }
    }
    face
}

/// The colour at source position (fx, fy) - transparent outside the picture.
fn sample(p: &Picture, fx: f64, fy: f64, nearest: bool) -> u32 {
    if fx < 0.0 || fy < 0.0 || fx >= p.width as f64 || fy >= p.height as f64 {
        return 0;
    }
    if nearest {
        return p.at(fx as usize, fy as usize);
    }
    let (x, y) = (fx - 0.5, fy - 0.5);
    let (x0, y0) = (x.floor() as i64, y.floor() as i64);
    let (tx, ty) = (x - x0 as f64, y - y0 as f64);
    let cx = |v: i64| v.clamp(0, p.width as i64 - 1) as usize;
    let cy = |v: i64| v.clamp(0, p.height as i64 - 1) as usize;
    let c00 = p.at(cx(x0), cy(y0));
    let c10 = p.at(cx(x0 + 1), cy(y0));
    let c01 = p.at(cx(x0), cy(y0 + 1));
    let c11 = p.at(cx(x0 + 1), cy(y0 + 1));
    let mut result = 0u32;
    for shift in [0u32, 8, 16, 24] {
        let at = |c: u32| f64::from((c >> shift) & 0xFF);
        let top = at(c00) * (1.0 - tx) + at(c10) * tx;
        let bottom = at(c01) * (1.0 - tx) + at(c11) * tx;
        result |= (round(top * (1.0 - ty) + bottom * ty) as u32 & 0xFF) << shift;
    }
    result
}

// ---- animated (GIF) ----

/// Which of `count` frames to keep for at most `max`: evenly spread, each kept frame showing for the time of the ones
/// dropped after it.
pub fn pick_frames(delays: &[i32], count: usize, max: usize) -> (Vec<usize>, Vec<i32>) {
    let keep = count.min(max).max(1);
    let mut picked = Vec::with_capacity(keep);
    let mut out = Vec::with_capacity(keep);
    for k in 0..keep {
        let from = k * count / keep;
        let to = (k + 1) * count / keep;
        let delay: i32 = delays[from..to].iter().sum();
        picked.push(from);
        out.push(delay.max(20));
    }
    (picked, out)
}

/// The animated cloak to upload for a GIF: a valid one is kept byte for byte; otherwise every frame is normalized
/// (`as_is`) or converted, frames are thinned to the budget, and the size steps down until the file fits.
pub fn animated_gif(original: &[u8], frames: &[Picture], delays: &[i32], d: &Detection, o: &Options, as_is: bool) -> Result<Vec<u8>, String> {
    let first = frames.first().ok_or("no frames")?;
    let w = first.width;
    if as_is && matches!(d.kind, Kind::Template | Kind::Combined) && original.len() <= MAX_UPLOAD_BYTES {
        // the frames here may have been decoded smaller: judge the file by its own header
        let [ow, oh, count] = gif_header(original);
        if ow % LAYOUT_WIDTH == 0 && ow > 0 && ow <= MAX_ANIMATED_WIDTH && (oh * 2 == ow || oh == ow) && count <= max_frames(ow) {
            return Ok(original.to_vec());
        }
    }
    let mut scale = if as_is {
        let layout = match d.kind {
            Kind::Optifine => 46.0,
            Kind::Region => 22.0,
            _ => LAYOUT_WIDTH as f32,
        };
        (round_f(w as f32 / layout).max(0) as usize).min(MAX_ANIMATED_WIDTH / LAYOUT_WIDTH).max(1)
    } else {
        (MAX_ANIMATED_WIDTH / LAYOUT_WIDTH).min(o.scale)
    };
    loop {
        let max_width = LAYOUT_WIDTH * scale;
        let gif = if as_is {
            let (picked, out_delays) = pick_frames(delays, frames.len(), max_frames(max_width));
            encode_gif(picked.iter().map(|i| normalize_within(&frames[*i], d, max_width)), &out_delays)?
        } else {
            let s = scale.min(MAX_ANIMATED_WIDTH / LAYOUT_WIDTH).max(1);
            let options = o.with_scale(s);
            let (picked, out_delays) = pick_frames(delays, frames.len(), max_frames(LAYOUT_WIDTH * s));
            encode_gif(picked.iter().map(|i| convert(&frames[*i], &options)), &out_delays)?
        };
        if gif.len() <= MAX_UPLOAD_BYTES {
            return Ok(gif);
        }
        if scale <= 1 {
            return Err("This animation is too big for an animated cloak - try a shorter GIF".into());
        }
        scale /= 2;
    }
}

/// [width, height, frames] of a GIF file (zeros when unreadable).
fn gif_header(gif: &[u8]) -> [usize; 3] {
    use image::{AnimationDecoder, ImageDecoder};
    let read = || -> Option<[usize; 3]> {
        let decoder = image::codecs::gif::GifDecoder::new(std::io::Cursor::new(gif)).ok()?;
        let (w, h) = decoder.dimensions();
        let count = decoder.into_frames().filter(Result::is_ok).count();
        Some([w as usize, h as usize, count])
    };
    read().unwrap_or([0, 0, 0])
}

/// A looping GIF of `frames` (delays in ms, written in centiseconds as ImageIO does).
pub fn encode_gif(frames: impl Iterator<Item = Picture>, delays: &[i32]) -> Result<Vec<u8>, String> {
    use image::codecs::gif::{GifEncoder, Repeat};
    let mut bytes = Vec::new();
    {
        let mut encoder = GifEncoder::new_with_speed(&mut bytes, 10);
        encoder.set_repeat(Repeat::Infinite).map_err(|e| e.to_string())?;
        for (frame, delay) in frames.zip(delays) {
            let mut image = frame.to_image();
            // opaque: the never-drawn parts of the layout become black instead of eating palette entries
            for p in image.pixels_mut() {
                p[3] = 255;
            }
            let centis = round_f(*delay as f32 / 10.0).max(2) as u32;
            let delay = image::Delay::from_numer_denom_ms(centis * 10, 1);
            encoder.encode_frame(image::Frame::from_parts(image, 0, 0, delay)).map_err(|e| e.to_string())?;
        }
    }
    Ok(bytes)
}

/// A still cloak converted (or normalized) and encoded as PNG within the upload limit.
pub fn still_png(src: &Picture, d: &Detection, o: &Options, as_is: bool) -> Result<Vec<u8>, String> {
    let mut max_width = MAX_WIDTH;
    loop {
        let texture = if as_is { normalize_within(src, d, max_width) } else { convert(src, &o.with_scale(o.scale.min(max_width / LAYOUT_WIDTH))) };
        let png = encode_png(&texture)?;
        if png.len() <= MAX_UPLOAD_BYTES || texture.width <= LAYOUT_WIDTH * 4 {
            return Ok(png);
        }
        max_width = texture.width / 2;
    }
}

pub fn encode_png(p: &Picture) -> Result<Vec<u8>, String> {
    let mut bytes = Vec::new();
    p.to_image().write_to(&mut std::io::Cursor::new(&mut bytes), image::ImageFormat::Png).map_err(|e| e.to_string())?;
    Ok(bytes)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The same made-up pictures as `gate/app/CapeArtGate.java`.
    fn input(kind: usize) -> Picture {
        let (w, h) = [(64, 32), (128, 128), (46, 22), (22, 17), (200, 100), (300, 260), (16, 16), (640, 320), (96, 96)][kind];
        let mut px = vec![0u32; w * h];
        for y in 0..h {
            for x in 0..w {
                let n = (x as u32).wrapping_mul(73_856_093) ^ (y as u32).wrapping_mul(19_349_663) ^ (kind as u32).wrapping_mul(83_492_791);
                let color = 0xFF00_0000 | (n >> 3 & 0xFF_FFFF);
                px[y * w + x] = match kind {
                    // a template: art only where the layout draws
                    0 | 7 => {
                        let u = w as f64 / 64.0;
                        let (tx, ty) = ((x as f64 / u) as usize, (y as f64 / u) as usize);
                        if tx < 46 && ty < 22 && !(tx < 22 && ty >= 17) {
                            color
                        } else {
                            0
                        }
                    }
                    1 => {
                        if x < 92 && y < 44 && !(x < 44 && y >= 34) {
                            color
                        } else {
                            0xFF10_2030
                        }
                    }
                    // a logo on a flat background
                    5 | 8 => {
                        if (x as i64 - w as i64 / 2).pow(2) + (y as i64 - h as i64 / 2).pow(2) < (h as i64 / 4).pow(2) {
                            color
                        } else {
                            0xFFF0_F0F0
                        }
                    }
                    // see-through around a shape
                    6 => {
                        if x > 3 && x < 12 && y > 2 && y < 13 {
                            color & 0x80FF_FFFF
                        } else {
                            0
                        }
                    }
                    _ => color,
                };
            }
        }
        Picture::new(px, w, h)
    }

    fn crc(p: &Picture) -> u32 {
        let mut table = [0u32; 256];
        for (n, slot) in table.iter_mut().enumerate() {
            let mut c = n as u32;
            for _ in 0..8 {
                c = if c & 1 != 0 { 0xEDB8_8320 ^ (c >> 1) } else { c >> 1 };
            }
            *slot = c;
        }
        let mut c = 0xFFFF_FFFFu32;
        for v in p.argb.iter() {
            for byte in v.to_be_bytes() {
                c = table[((c ^ u32::from(byte)) & 0xFF) as usize] ^ (c >> 8);
            }
        }
        c ^ 0xFFFF_FFFF
    }

    #[test]
    fn pixels_like_java() {
        let mut out = String::new();
        for kind in 0..9 {
            let p = input(kind);
            let d = detect(&p);
            out.push_str(&format!("{kind} input {:08x}\n", crc(&p)));
            out.push_str(&format!("{kind} {:?} {} | {} | {}\n", d.kind, d.title, d.detail, d.pixel_art).replace("Template", "TEMPLATE").replace("Combined", "COMBINED").replace("Optifine", "OPTIFINE").replace("Region ", "REGION ").replace("Image ", "IMAGE "));
            let defaults = Options::defaults(&d, &p);
            out.push_str(&format!("{kind} defaults {} {} bg {:08x}\n", defaults.fit as u8, defaults.scale, auto_background(&p)));
            let n = normalize(&p, &d);
            out.push_str(&format!("{kind} normalize {}x{} {:08x}\n", n.width, n.height, crc(&n)));
            for (i, o) in [
                defaults.with_scale(4),
                Options { fit: Fit::Fill, zoom: 1.7, pan_x: 0.4, pan_y: -0.6, pixel_art: false, art_inside: true, scale: 2, ..defaults },
                Options { fit: Fit::Fit, zoom: 1.0, pan_x: -0.3, pan_y: 0.8, background: 0xFF22_4466, pixel_art: false, scale: 3, ..defaults },
                Options { fit: Fit::Stretch, zoom: 2.0, elytra: false, scale: 1, ..defaults },
            ]
            .iter()
            .enumerate()
            {
                let c = convert(&p, o);
                out.push_str(&format!("{kind} convert{i} {}x{} {:08x}\n", c.width, c.height, crc(&c)));
            }
        }
        let (picked, delays) = pick_frames(&[10, 50, 30, 100, 5, 5, 70], 7, 3);
        out.push_str(&format!("pick {picked:?} {delays:?}\n"));
        out.push_str(&format!("max {} {} {}\n", max_frames(64), max_frames(1024), max_frames(512)));
        let expected = include_str!("cape_art_java.txt");
        assert_eq!(out.trim(), expected.trim());
    }
}
