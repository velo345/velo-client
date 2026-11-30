//! Port of `ui/glass/Backdrop`: the pixel scene (or the player's picture) behind the launcher with its twinkling and
//! drifting layers, the grey page sheet, and the frosted copy every glass panel looks through.

use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;

use crate::anim::{AnimationId, Interpolator, KeyFrame, KeyValue, Target, EASE_OUT_VELO, INDEFINITE};
use crate::color::Rgba;
use crate::glass::pixel_scenes::{self, mix, Scene, H, W};
use crate::image::Image;
use crate::node::{Custom, Effect, Geometry, NodeId, Prop};
use crate::ui::Ui;

const PLAIN_W: usize = 400;
const PLAIN_H: usize = 40;
const PLAIN_PAD: usize = 200;
/// Radius of the three box passes, in half-size pixels.
const RADIUS: i64 = 9;

// ---------------------------------------------------------------- the pixel work (pure, as in Java)

pub fn halve(src: &[u32], w: usize, h: usize) -> Vec<u32> {
    let (hw, hh) = (w / 2, h / 2);
    let mut out = vec![0u32; hw * hh];
    for y in 0..hh {
        for x in 0..hw {
            let p = [src[y * 2 * w + x * 2], src[y * 2 * w + x * 2 + 1], src[(y * 2 + 1) * w + x * 2], src[(y * 2 + 1) * w + x * 2 + 1]];
            let channel = |shift: u32| p.iter().map(|c| (c >> shift) & 255).sum::<u32>() / 4;
            out[y * hw + x] = 0xFF00_0000 | (channel(16) << 16) | (channel(8) << 8) | channel(0);
        }
    }
    out
}

/// The scene's average colour pulled most of the way to black: same hue, saturation x1.1 (max .75), brightness .1.
/// Returned as JavaFX's `Color` keeps it (floats).
pub fn average_tint(pixels: &[u32]) -> [f32; 3] {
    let n = pixels.len().max(1) as i64;
    let channel = |shift: u32| (pixels.iter().map(|c| ((c >> shift) & 255) as i64).sum::<i64>() / n) as f64 / 255.0;
    let (r, g, b) = (channel(16) as f32, channel(8) as f32, channel(0) as f32);
    // Color.getHue / getSaturation
    let (r, g, b) = (r as f64, g as f64, b as f64);
    let (max, min) = (r.max(g).max(b), r.min(g).min(b));
    let saturation = if max == 0.0 { 0.0 } else { (max - min) / max };
    let hue = if saturation == 0.0 {
        0.0
    } else {
        let (rc, gc, bc) = ((max - r) / (max - min), (max - g) / (max - min), (max - b) / (max - min));
        let mut h = if r == max {
            bc - gc
        } else if g == max {
            2.0 + rc - bc
        } else {
            4.0 + gc - rc
        } / 6.0;
        if h < 0.0 {
            h += 1.0;
        }
        h * 360.0
    };
    hsb(hue, (saturation * 1.1).min(0.75), 0.1)
}

/// `Color.hsb`
fn hsb(hue: f64, s: f64, v: f64) -> [f32; 3] {
    let hue = ((hue % 360.0) + 360.0) % 360.0 / 360.0;
    if s == 0.0 {
        return [v as f32; 3];
    }
    let h = (hue - hue.floor()) * 6.0;
    let f = h - h.floor();
    let (p, q, t) = (v * (1.0 - s), v * (1.0 - s * f), v * (1.0 - s * (1.0 - f)));
    let (r, g, b) = match h as i32 {
        0 => (v, t, p),
        1 => (q, v, p),
        2 => (p, v, t),
        3 => (p, q, v),
        4 => (t, p, v),
        _ => (v, p, q),
    };
    [r as f32, g as f32, b as f32]
}

/// One box pass along lines of `len` pixels; `step` walks a line, `line` jumps to the next one.
fn box_pass(src: &[u32], dst: &mut [u32], lines: usize, len: usize, line: usize, step: usize) {
    let div = (2 * RADIUS + 1) as u32;
    let last = len as i64 - 1;
    for l in 0..lines {
        let at = |i: i64| l * line + i.clamp(0, last) as usize * step;
        let mut sum = [0u32; 3];
        for i in -RADIUS..=RADIUS {
            let c = src[at(i)];
            sum[0] += (c >> 16) & 255;
            sum[1] += (c >> 8) & 255;
            sum[2] += c & 255;
        }
        for i in 0..len as i64 {
            dst[at(i)] = 0xFF00_0000 | ((sum[0] / div) << 16) | ((sum[1] / div) << 8) | (sum[2] / div);
            let (out, new) = (src[at(i - RADIUS)], src[at(i + RADIUS + 1)]);
            sum[0] = sum[0] + ((new >> 16) & 255) - ((out >> 16) & 255);
            sum[1] = sum[1] + ((new >> 8) & 255) - ((out >> 8) & 255);
            sum[2] = sum[2] + (new & 255) - (out & 255);
        }
    }
}

/// `rebuildFrost`: three box passes, saturate x1.5, then the tint on top at `alpha`.
pub fn frost(source: &[u32], w: usize, h: usize, tint: [f32; 3], alpha: f64) -> Vec<u32> {
    let mut blurred = source.to_vec();
    let mut tmp = blurred.clone();
    for _ in 0..3 {
        box_pass(&blurred, &mut tmp, h, w, w, 1);
        box_pass(&tmp, &mut blurred, w, h, 1, w);
    }
    let t = tint.map(|v| (v as f64 * 255.0 + 0.5).floor() as i32);
    for pixel in &mut blurred {
        let c = *pixel;
        let rgb = [((c >> 16) & 255) as i32, ((c >> 8) & 255) as i32, (c & 255) as i32];
        let lum = (rgb[0] * 3 + rgb[1] * 6 + rgb[2]) / 10;
        let mut out = 0xFF00_0000u32;
        for (k, value) in rgb.iter().enumerate() {
            let saturated = (lum + (value - lum) * 3 / 2).clamp(0, 255);
            let tinted = (saturated as f64 * (1.0 - alpha) + t[k] as f64 * alpha) as u32;
            out |= tinted << (16 - 8 * k);
        }
        *pixel = out;
    }
    blurred
}

/// The grey pages' frost: its own small vertical gradient.
pub fn plain_frost_pixels(alpha: f64) -> (usize, usize, Vec<u32>) {
    let (w, h) = (PLAIN_W, PLAIN_H + 2 * PLAIN_PAD);
    // darker glass = closer to the page grey, clearer glass = lighter
    let top = mix(0xFF35313A, 0xFF1A181D, alpha);
    let bottom = mix(0xFF2A272E, 0xFF151418, alpha);
    let mut px = vec![0u32; w * h];
    for y in 0..h {
        let t = ((y as i64 - PLAIN_PAD as i64) as f64 / (PLAIN_H - 1) as f64).clamp(0.0, 1.0);
        let c = mix(top, bottom, t);
        px[y * w..(y + 1) * w].fill(c);
    }
    (w, h, px)
}

/// An animated layer cut to the box that has pixels: (x, y, w, h) and the picture.
fn crop(layer: &[u32]) -> ([usize; 4], Option<Image>) {
    let (mut min_x, mut min_y, mut max_x, mut max_y) = (W, H, 0usize, 0usize);
    let mut any = false;
    for y in 0..H {
        for x in 0..W {
            if layer[y * W + x] >> 24 != 0 {
                any = true;
                min_x = min_x.min(x);
                max_x = max_x.max(x);
                min_y = min_y.min(y);
                max_y = max_y.max(y);
            }
        }
    }
    if !any {
        return ([0, 0, 1, 1], None);
    }
    let (w, h) = (max_x - min_x + 1, max_y - min_y + 1);
    let mut cut = Vec::with_capacity(w * h);
    for y in min_y..=max_y {
        cut.extend_from_slice(&layer[y * W + min_x..y * W + min_x + w]);
    }
    ([min_x, min_y, w, h], Image::from_argb(w, h, &cut))
}

/// A scene turned into pictures (made off the UI thread).
struct Prepared {
    base: Option<Image>,
    layers: [([usize; 4], Option<Image>); 4],
    frost_source: Vec<u32>,
}

fn prepare(scene: &Scene) -> Prepared {
    let layer = |l: &Option<Vec<u32>>| match l {
        Some(l) => crop(l),
        None => ([0, 0, W, H], None),
    };
    Prepared {
        base: Image::from_argb(W, H, &scene.base),
        layers: [layer(&scene.twinkle_a), layer(&scene.twinkle_b), layer(&scene.shooting), layer(&scene.drift)],
        frost_source: halve(&scene.base, W, H),
    }
}

// ---------------------------------------------------------------- what glass panels read

/// The frost picture and how window coordinates map into it.
#[derive(Clone)]
pub struct FrostView {
    pub image: Image,
    /// [scale, offsetX, offsetY, frost pixels per source pixel] (`Backdrop.mapping()`).
    pub mapping: [f64; 4],
}

#[derive(Default)]
pub(crate) struct Shared {
    pub node: Option<NodeId>,
    pub frosted: Option<Image>,
    pub mapping: [f64; 4],
    /// The frost being faded away after a Home <-> grey page switch: (view, opacity, when the switch happened).
    pub ghost: Option<(FrostView, f64, std::time::Instant)>,
    pub generation: u64,
}

struct State {
    scene_id: String,
    custom_file: Option<PathBuf>,
    glass_alpha: f64,
    custom_blur: f64,
    custom_dim: f64,
    frost_source: Vec<u32>,
    frost_w: usize,
    frost_h: usize,
    scene_frost: Option<Image>,
    plain_frost: Option<Image>,
    plain_mode: bool,
    plain_top: f64,
    plain_top_anim: Option<AnimationId>,
    plain_fade: Option<AnimationId>,
    switched_at: Option<std::time::Instant>,
    scale: f64,
    offset_x: f64,
    offset_y: f64,
    source_w: f64,
    source_h: f64,
    offsets: [[usize; 4]; 4],
    tint: Rgba,
    tint_listeners: Vec<Rc<dyn Fn(&mut Ui, Rgba)>>,
}

struct Nodes {
    pane: NodeId,
    base: NodeId,
    twinkle_a: NodeId,
    twinkle_b: NodeId,
    shooting: NodeId,
    drift_a: NodeId,
    drift_b: NodeId,
    custom: NodeId,
    dim: NodeId,
    plain: NodeId,
    plain_edge: NodeId,
    fade_out: NodeId,
}

struct Inner {
    nodes: Nodes,
    state: RefCell<State>,
    shoot_t: Cell<f64>,
    drift_t: Cell<f64>,
    timelines: Cell<Option<[AnimationId; 4]>>,
}

#[derive(Clone)]
pub struct Backdrop(Rc<Inner>);

struct PaneLayout;
impl Custom for PaneLayout {
    // children are placed by relayout(); nothing is managed
    fn layout_children(&self, _ui: &mut Ui, _id: NodeId) {}
}

thread_local! {
    static CURRENT: RefCell<Option<Backdrop>> = const { RefCell::new(None) };
}

/// `Backdrop.current()`
pub fn current() -> Option<Backdrop> {
    CURRENT.with(|c| c.borrow().clone())
}

impl Backdrop {
    pub fn new(ui: &mut Ui) -> Backdrop {
        let pixel = |ui: &mut Ui| {
            let v = ui.image_view(None);
            ui.set_smooth(v, false);
            ui.set_managed(v, false);
            v
        };
        let base = pixel(ui);
        let twinkle_a = pixel(ui);
        let twinkle_b = pixel(ui);
        let shooting = pixel(ui);
        let drift_a = pixel(ui);
        let drift_b = pixel(ui);
        let custom = ui.image_view(None);
        ui.set_visible(custom, false);
        let dim = ui.region();
        ui.set_mouse_transparent(dim, true);
        ui.set_visible(dim, false);
        let plain = ui.region();
        ui.add_class(plain, "backdrop-plain");
        ui.set_opacity(plain, 0.0);
        ui.set_mouse_transparent(plain, true);
        let plain_edge = ui.svg_path("");
        ui.set_shape_fill(plain_edge, Some(Rgba::TRANSPARENT.into()));
        ui.set_stroke(plain_edge, Some(Rgba::rgba(255, 255, 255, 0.13).into()));
        ui.set_stroke_width(plain_edge, 1.0);
        ui.set_managed(plain_edge, false);
        ui.set_mouse_transparent(plain_edge, true);
        ui.set_visible(plain_edge, false);
        ui.set_opacity(plain_edge, 0.0);
        let fade_out = pixel(ui);
        let children = [base, twinkle_a, twinkle_b, shooting, drift_a, drift_b, custom, dim, plain, plain_edge, fade_out];
        let pane = ui.custom("Backdrop", PaneLayout, &children);
        ui.add_class(pane, "backdrop");
        ui.set_mouse_transparent(pane, true);
        ui.set_min_size(pane, 0.0, 0.0);
        let clip = ui.rectangle(0.0, 0.0);
        ui.set_clip(pane, Some(clip));
        let nodes = Nodes { pane, base, twinkle_a, twinkle_b, shooting, drift_a, drift_b, custom, dim, plain, plain_edge, fade_out };
        let plain_frost = {
            let (w, h, px) = plain_frost_pixels(0.45);
            Image::from_argb(w, h, &px)
        };
        let state = State {
            scene_id: String::new(),
            custom_file: None,
            glass_alpha: 0.45,
            custom_blur: 0.3,
            custom_dim: 0.35,
            frost_source: Vec::new(),
            frost_w: 0,
            frost_h: 0,
            scene_frost: None,
            plain_frost,
            plain_mode: false,
            plain_top: 0.0,
            plain_top_anim: None,
            plain_fade: None,
            switched_at: None,
            scale: 1.0,
            offset_x: 0.0,
            offset_y: 0.0,
            source_w: W as f64,
            source_h: H as f64,
            offsets: [[0; 4]; 4],
            tint: Rgba::rgb(24, 10, 16),
            tint_listeners: Vec::new(),
        };
        let backdrop = Backdrop(Rc::new(Inner { nodes, state: RefCell::new(state), shoot_t: Cell::new(0.0), drift_t: Cell::new(0.0), timelines: Cell::new(None) }));
        ui.backdrop.node = Some(pane);
        backdrop.make_timelines(ui);
        let b = backdrop.clone();
        ui.listen(pane, Prop::Width, move |ui, _| b.relayout(ui));
        let b = backdrop.clone();
        ui.listen(pane, Prop::Height, move |ui, _| b.relayout(ui));
        CURRENT.with(|c| *c.borrow_mut() = Some(backdrop.clone()));
        backdrop
    }

    pub fn node(&self) -> NodeId {
        self.0.nodes.pane
    }

    fn make_timelines(&self, ui: &mut Ui) {
        let n = &self.0.nodes;
        // Stars blink in two groups (hard steps, like pixel art), a shooting star crosses every 9 s, drift falls slowly.
        let blink = |ui: &mut Ui, view: NodeId, seconds: f64, delay: f64| {
            let at = |t: f64, v: f64| KeyFrame::new(t * 1000.0, vec![KeyValue::eased(Target::Opacity(view), v, Interpolator::Discrete)]);
            let a = ui.timeline(vec![at(0.0, 1.0), at(seconds / 2.0, 0.2), at(seconds, 1.0)]);
            ui.set_cycle_count(a, INDEFINITE);
            ui.set_delay(a, delay * 1000.0);
            a
        };
        let a = blink(ui, n.twinkle_a, 3.4, 0.0);
        let b = blink(ui, n.twinkle_b, 4.6, 1.7);
        let me = Rc::downgrade(&self.0);
        let shoot_t = {
            let (set, get) = (me.clone(), me.clone());
            Target::Double(
                Rc::new(move |ui: &mut Ui, v: f64| {
                    if let Some(i) = set.upgrade() {
                        if i.shoot_t.replace(v) != v {
                            Backdrop(i).place_shooting(ui);
                        }
                    }
                }),
                Rc::new(move |_: &Ui| get.upgrade().map_or(0.0, |i| i.shoot_t.get())),
            )
        };
        let opacity = |v: f64| KeyValue::new(Target::Opacity(n.shooting), v);
        let shooting = ui.timeline(vec![
            KeyFrame::new(0.0, vec![opacity(0.0), KeyValue::new(shoot_t.clone(), 0.0)]),
            KeyFrame::new(7000.0, vec![opacity(0.0), KeyValue::new(shoot_t.clone(), 0.0)]),
            KeyFrame::new(7200.0, vec![opacity(1.0)]),
            KeyFrame::new(8300.0, vec![KeyValue::eased(Target::Opacity(n.shooting), 0.0, Interpolator::EaseIn), KeyValue::new(shoot_t, 1.0)]),
            KeyFrame::new(9000.0, vec![]),
        ]);
        ui.set_cycle_count(shooting, INDEFINITE);
        let drift_t = {
            let (set, get) = (me.clone(), me);
            Target::Double(
                Rc::new(move |ui: &mut Ui, v: f64| {
                    if let Some(i) = set.upgrade() {
                        if i.drift_t.replace(v) != v {
                            Backdrop(i).place_drift(ui);
                        }
                    }
                }),
                Rc::new(move |_: &Ui| get.upgrade().map_or(0.0, |i| i.drift_t.get())),
            )
        };
        let drift = ui.timeline(vec![KeyFrame::new(0.0, vec![KeyValue::new(drift_t.clone(), 0.0)]), KeyFrame::new(48000.0, vec![KeyValue::new(drift_t, 1.0)])]);
        ui.set_cycle_count(drift, INDEFINITE);
        for t in [a, b, shooting, drift] {
            crate::render_gate::gate(ui, t);
        }
        self.0.timelines.set(Some([a, b, shooting, drift]));
    }

    /// The animation timelines, for the render gate to pause them while the window is hidden.
    pub fn timelines(&self) -> Vec<AnimationId> {
        self.0.timelines.get().map(|t| t.to_vec()).unwrap_or_default()
    }

    pub fn tint(&self) -> Rgba {
        self.0.state.borrow().tint
    }

    /// `tintProperty().addListener`
    pub fn on_tint(&self, f: impl Fn(&mut Ui, Rgba) + 'static) {
        self.0.state.borrow_mut().tint_listeners.push(Rc::new(f));
    }

    fn set_tint(&self, ui: &mut Ui, tint: [f32; 3]) {
        let color = Rgba { r: tint[0] as f64, g: tint[1] as f64, b: tint[2] as f64, a: 1.0 };
        let listeners = {
            let mut s = self.0.state.borrow_mut();
            if s.tint == color {
                return;
            }
            s.tint = color;
            s.tint_listeners.clone()
        };
        for l in listeners {
            l(ui, color);
        }
    }

    pub fn scene_id(&self) -> String {
        self.0.state.borrow().scene_id.clone()
    }

    pub fn is_plain(&self) -> bool {
        self.0.state.borrow().plain_mode
    }

    pub fn switching_mode(&self) -> bool {
        self.0.state.borrow().switched_at.is_some_and(|t| t.elapsed().as_millis() < 150)
    }

    /// `mapping()`
    pub fn mapping(&self, ui: &Ui) -> [f64; 4] {
        let s = self.0.state.borrow();
        if s.plain_mode {
            // the grey pages' frost maps the window's height onto its 40 middle rows, with extra rows above and below
            let k = ui.height(self.0.nodes.pane).max(1.0) / PLAIN_H as f64;
            return [k, 0.0, -(PLAIN_PAD as f64) * k, 1.0];
        }
        let per = if s.source_w == 0.0 { 1.0 } else { s.frost_w as f64 / s.source_w };
        [s.scale, s.offset_x, s.offset_y, per]
    }

    /// `frostedProperty().get()`
    pub fn frosted(&self) -> Option<Image> {
        let s = self.0.state.borrow();
        if s.plain_mode {
            s.plain_frost.clone()
        } else {
            s.scene_frost.clone()
        }
    }

    /// Hands the current frost to the glass panels.
    fn publish(&self, ui: &mut Ui) {
        ui.backdrop.frosted = self.frosted();
        ui.backdrop.mapping = self.mapping(ui);
        ui.backdrop.generation += 1;
        let pane = self.0.nodes.pane;
        ui.request_paint(pane);
    }

    pub fn set_glass_alpha(&self, ui: &mut Ui, alpha: f64) {
        {
            let mut s = self.0.state.borrow_mut();
            s.glass_alpha = alpha.clamp(0.15, 0.85);
            let (w, h, px) = plain_frost_pixels(s.glass_alpha);
            s.plain_frost = Image::from_argb(w, h, &px);
        }
        self.rebuild_frost(ui);
        self.publish(ui);
    }

    /// `show(id, customFile, customBlur, customDim, animate)`
    pub fn show(&self, ui: &mut Ui, id: &str, custom_file: Option<&Path>, custom_blur: f64, custom_dim: f64, animate: bool) {
        let same = {
            let mut s = self.0.state.borrow_mut();
            s.custom_blur = custom_blur;
            s.custom_dim = custom_dim;
            let same = custom_file.is_none() && s.custom_file.is_none() && id == s.scene_id;
            s.custom_file = custom_file.map(Path::to_path_buf);
            same
        };
        self.set_animated(ui, animate);
        if same && ui.image(self.0.nodes.base).is_some() {
            return;
        }
        self.0.state.borrow_mut().scene_id = id.to_string();
        let handle = ui.handle();
        let id = id.to_string();
        if let Some(file) = custom_file.map(Path::to_path_buf) {
            std::thread::spawn(move || {
                let picture = Image::from_path(&file);
                handle.run_later(move |ui| {
                    if let Some(b) = current() {
                        if b.0.state.borrow().custom_file.as_deref() == Some(file.as_path()) {
                            b.show_custom(ui, picture);
                        }
                    }
                });
            });
            return;
        }
        std::thread::spawn(move || {
            // not kept: the pictures made from it are all that's needed (re-rendering a scene takes ~50 ms)
            let scene = pixel_scenes::render(Some(&id));
            let ready = prepare(&scene);
            handle.run_later(move |ui| {
                if let Some(b) = current() {
                    let wanted = {
                        let s = b.0.state.borrow();
                        s.scene_id == id && s.custom_file.is_none()
                    };
                    if wanted {
                        b.apply(ui, ready);
                    }
                }
            });
        });
    }

    /// Renders and applies a scene on this thread (tests, snapshots).
    pub fn show_now(&self, ui: &mut Ui, id: &str) {
        self.0.state.borrow_mut().scene_id = id.to_string();
        let ready = prepare(&pixel_scenes::render(Some(id)));
        self.apply(ui, ready);
    }

    pub fn set_animated(&self, ui: &mut Ui, animate: bool) {
        for t in self.timelines() {
            if animate {
                if ui.animation_status(t) != crate::anim::Status::Running {
                    ui.play(t);
                }
                crate::render_gate::gate(ui, t);
            } else {
                ui.stop_animation(t);
            }
        }
        if !animate {
            ui.set_opacity(self.0.nodes.twinkle_a, 1.0);
            ui.set_opacity(self.0.nodes.twinkle_b, 1.0);
            ui.set_opacity(self.0.nodes.shooting, 0.0);
        }
    }

    fn cross_fade_from_current(&self, ui: &mut Ui) {
        let n = &self.0.nodes;
        let (w, h) = (ui.width(n.pane), ui.height(n.pane));
        if w <= 0.0 || (ui.image(n.base).is_none() && !ui.is_visible(n.custom)) {
            return;
        }
        ui.set_visible(n.fade_out, false);
        let shot = ui.snapshot_node(n.pane, 1.0);
        ui.set_image(n.fade_out, shot);
        ui.set_fit_width(n.fade_out, w);
        ui.set_fit_height(n.fade_out, h);
        ui.relocate(n.fade_out, 0.0, 0.0);
        ui.set_opacity(n.fade_out, 1.0);
        ui.set_visible(n.fade_out, true);
        let fade = n.fade_out;
        let out = ui.timeline(vec![KeyFrame::new(520.0, vec![KeyValue::eased(Target::Opacity(fade), 0.0, Interpolator::EaseBoth)])]);
        ui.set_on_finished(out, move |ui| {
            ui.set_image(fade, None);
            ui.set_visible(fade, false);
            ui.dispose_animation(out);
        });
        ui.play(out);
    }

    fn apply(&self, ui: &mut Ui, p: Prepared) {
        self.cross_fade_from_current(ui);
        let n = &self.0.nodes;
        ui.set_visible(n.custom, false);
        ui.set_image(n.custom, None);
        ui.set_effect(n.custom, None);
        ui.set_visible(n.dim, false);
        ui.set_image(n.base, p.base);
        let views = [n.twinkle_a, n.twinkle_b, n.shooting, n.drift_a];
        {
            let mut s = self.0.state.borrow_mut();
            s.source_w = W as f64;
            s.source_h = H as f64;
            for i in 0..4 {
                s.offsets[i] = p.layers[i].0;
            }
        }
        for (view, (_, image)) in views.into_iter().zip(p.layers) {
            ui.set_image(view, image);
        }
        let drift = ui.image(n.drift_a);
        ui.set_image(n.drift_b, drift);
        // The frosted copy: half size is plenty for a blur.
        let tint = average_tint(&p.frost_source);
        {
            let mut s = self.0.state.borrow_mut();
            s.frost_w = W / 2;
            s.frost_h = H / 2;
            s.frost_source = p.frost_source;
        }
        self.0.state.borrow_mut().tint = Rgba::TRANSPARENT;
        self.set_tint(ui, tint);
        self.rebuild_frost(ui);
        self.relayout(ui);
    }

    fn show_custom(&self, ui: &mut Ui, picture: Option<Image>) {
        self.cross_fade_from_current(ui);
        let Some(picture) = picture.filter(|p| p.width() > 0.0) else {
            // unreadable file: the default scene instead
            let (blur, dim) = {
                let mut s = self.0.state.borrow_mut();
                s.custom_file = None;
                (s.custom_blur, s.custom_dim)
            };
            self.show(ui, pixel_scenes::DEFAULT, None, blur, dim, true);
            return;
        };
        let n = &self.0.nodes;
        for v in [n.base, n.twinkle_a, n.twinkle_b, n.shooting, n.drift_a, n.drift_b] {
            ui.set_image(v, None);
        }
        let (blur, dim) = {
            let s = self.0.state.borrow();
            (s.custom_blur, s.custom_dim)
        };
        ui.set_image(n.custom, Some(picture.clone()));
        ui.set_visible(n.custom, true);
        ui.set_effect(n.custom, (blur > 0.01).then_some(Effect::GaussianBlur { radius: blur * 40.0 }));
        ui.set_style(n.dim, &format!("-fx-background-color: rgba(0,0,0,{:.3});", dim * 0.8));
        ui.set_visible(n.dim, dim > 0.01);
        let (sw, sh) = (picture.width(), picture.height());
        let (fw, fh) = (640usize, (640.0 * sh / sw).round().max(1.0) as usize);
        let mut source = scaled_pixels(&picture, fw, fh);
        // the dim darkens the frosted copy too
        let k = ((1.0 - dim * 0.8) * 255.0 + 0.5).floor() as u32;
        for c in &mut source {
            *c = 0xFF00_0000 | ((((*c >> 16) & 255) * k / 255) << 16) | ((((*c >> 8) & 255) * k / 255) << 8) | ((*c & 255) * k / 255);
        }
        let tint = average_tint(&source);
        {
            let mut s = self.0.state.borrow_mut();
            s.source_w = sw;
            s.source_h = sh;
            s.frost_w = fw;
            s.frost_h = fh;
            s.frost_source = source;
        }
        self.set_tint(ui, tint);
        self.rebuild_frost(ui);
        self.relayout(ui);
    }

    fn rebuild_frost(&self, ui: &mut Ui) {
        let image = {
            let s = self.0.state.borrow();
            if s.frost_source.is_empty() {
                return;
            }
            let tint = [s.tint.r as f32, s.tint.g as f32, s.tint.b as f32];
            let out = frost(&s.frost_source, s.frost_w, s.frost_h, tint, s.glass_alpha);
            Image::from_argb(s.frost_w, s.frost_h, &out)
        };
        self.0.state.borrow_mut().scene_frost = image;
        self.publish(ui);
    }

    fn relayout(&self, ui: &mut Ui) {
        let n = &self.0.nodes;
        let (w, h) = (ui.width(n.pane), ui.height(n.pane));
        if let Some(clip) = ui.clip(n.pane) {
            ui.set_shape_size(clip, w, h);
        }
        if w <= 0.0 || h <= 0.0 {
            return;
        }
        let (scale, ox, oy, dw, dh, offsets) = {
            let mut s = self.0.state.borrow_mut();
            s.scale = (w / s.source_w).max(h / s.source_h);
            let (dw, dh) = (s.source_w * s.scale, s.source_h * s.scale);
            s.offset_x = (w - dw) / 2.0;
            s.offset_y = (h - dh) / 2.0;
            (s.scale, s.offset_x, s.offset_y, dw, dh, s.offsets)
        };
        for v in [n.base, n.custom] {
            ui.set_fit_width(v, dw);
            ui.set_fit_height(v, dh);
            ui.relocate(v, ox, oy);
        }
        for (i, view) in [n.twinkle_a, n.twinkle_b, n.shooting, n.drift_a, n.drift_b].into_iter().enumerate() {
            let o = offsets[i.min(3)];
            ui.set_fit_width(view, o[2] as f64 * scale);
            ui.set_fit_height(view, o[3] as f64 * scale);
            ui.relocate(view, ox + o[0] as f64 * scale, oy + o[1] as f64 * scale);
        }
        ui.resize_relocate(n.dim, 0.0, 0.0, w, h);
        ui.resize_relocate(n.plain, 0.0, 0.0, w, h);
        self.style_plain(ui);
        self.place_shooting(ui);
        self.place_drift(ui);
        self.publish(ui);
    }

    fn place_shooting(&self, ui: &mut Ui) {
        // the star travels 220 x 110 picture pixels while it fades
        let t = self.0.shoot_t.get();
        let view = self.0.nodes.shooting;
        if ui.image(view).is_none() {
            return;
        }
        let (o, scale, ox, oy) = {
            let s = self.0.state.borrow();
            (s.offsets[2], s.scale, s.offset_x, s.offset_y)
        };
        ui.relocate(view, ox + (o[0] as f64 + 220.0 * t) * scale, oy + (o[1] as f64 + 110.0 * t) * scale);
    }

    fn place_drift(&self, ui: &mut Ui) {
        let t = self.0.drift_t.get();
        let (a, b) = (self.0.nodes.drift_a, self.0.nodes.drift_b);
        if ui.image(a).is_none() {
            return;
        }
        let (o, scale, ox, oy, sh) = {
            let s = self.0.state.borrow();
            (s.offsets[3], s.scale, s.offset_x, s.offset_y, s.source_h)
        };
        let dh = sh * scale;
        let (x, y) = (ox + o[0] as f64 * scale, oy + o[1] as f64 * scale);
        ui.relocate(a, x, y + dh * t);
        ui.relocate(b, x, y + dh * t - dh);
    }

    /// How deep the grey sheet reaches below the top (0 = the whole page).
    pub fn set_plain_top(&self, ui: &mut Ui, px: f64) {
        let target = px.max(0.0);
        let running = self.0.state.borrow_mut().plain_top_anim.take();
        if let Some(a) = running {
            ui.dispose_animation(a);
        }
        let (current_top, plain_mode) = {
            let s = self.0.state.borrow();
            (s.plain_top, s.plain_mode)
        };
        if target == current_top {
            return;
        }
        let plain = self.0.nodes.plain;
        if !plain_mode || ui.opacity(plain) < 0.05 || ui.window_of(self.0.nodes.pane).is_none() {
            // the grey isn't showing yet (coming from Home it fades in already cut) - no need to animate
            self.0.state.borrow_mut().plain_top = target;
            self.style_plain(ui);
            return;
        }
        // on a grey page the header tab opens / closes smoothly instead of snapping (profile page <-> Profiles)
        let me = Rc::downgrade(&self.0);
        let other = me.clone();
        let depth = Target::Double(
            Rc::new(move |ui: &mut Ui, v: f64| {
                if let Some(i) = me.upgrade() {
                    i.state.borrow_mut().plain_top = v;
                    Backdrop(i).style_plain(ui);
                }
            }),
            Rc::new(move |_: &Ui| other.upgrade().map_or(0.0, |i| i.state.borrow().plain_top)),
        );
        let anim = ui.timeline(vec![KeyFrame::new(340.0, vec![KeyValue::eased(depth, target, EASE_OUT_VELO)])]);
        self.0.state.borrow_mut().plain_top_anim = Some(anim);
        let b = self.clone();
        ui.after_first_frame(move |ui| {
            if b.0.state.borrow().plain_top_anim == Some(anim) {
                ui.play(anim);
            }
        });
    }

    fn style_plain(&self, ui: &mut Ui) {
        let n = &self.0.nodes;
        let (w, h) = (ui.width(n.pane), ui.height(n.pane));
        let depth = self.0.state.borrow().plain_top;
        let background = "-fx-scale-shape: false; -fx-position-shape: false;";
        if depth < 1.0 || w <= 0.0 || h <= 0.0 {
            ui.set_style(n.plain, "");
            ui.set_visible(n.plain_edge, false);
            return;
        }
        let (left, right, r) = (104.0, w - 16.0, depth.min(34.0));
        let sheet = format!(
            "M 0 0 H {left:.1} V {a:.1} A {r:.1} {r:.1} 0 0 0 {b:.1} {depth:.1} H {c:.1} A {r:.1} {r:.1} 0 0 0 {right:.1} {a:.1} V 0 H {w:.1} V {h:.1} H 0 Z",
            a = depth - r,
            b = left + r,
            c = right - r,
        );
        ui.set_style(n.plain, &format!("{background} -fx-shape: \"{sheet}\";"));
        let edge = format!(
            "M {left:.1} 0 V {a:.1} A {r:.1} {r:.1} 0 0 0 {b:.1} {depth:.1} H {c:.1} A {r:.1} {r:.1} 0 0 0 {right:.1} {a:.1} V 0",
            a = depth - r,
            b = left + r,
            c = right - r,
        );
        ui.edit_geometry(n.plain_edge, |g| *g = Geometry::SvgPath { content: edge.as_str().into() });
        ui.set_visible(n.plain_edge, true);
    }

    /// The grey page (true) or the scene (false).
    pub fn set_plain(&self, ui: &mut Ui, value: bool) {
        if self.is_plain() == value {
            return;
        }
        let old = self.frosted().map(|image| FrostView { image, mapping: self.mapping(ui) });
        let previous = {
            let mut s = self.0.state.borrow_mut();
            s.plain_mode = value;
            s.switched_at = Some(std::time::Instant::now());
            s.plain_fade.take()
        };
        if let Some(a) = previous {
            ui.dispose_animation(a);
        }
        let (plain, edge) = (self.0.nodes.plain, self.0.nodes.plain_edge);
        let to = if value { 1.0 } else { 0.0 };
        let fade = ui.timeline(vec![KeyFrame::new(
            380.0,
            vec![KeyValue::eased(Target::Opacity(plain), to, Interpolator::EaseBoth), KeyValue::eased(Target::Opacity(edge), to, Interpolator::EaseBoth)],
        )]);
        self.0.state.borrow_mut().plain_fade = Some(fade);
        // with the new page: after its (heavy) first frame, not inside it
        let b = self.clone();
        ui.after_first_frame(move |ui| {
            if b.0.state.borrow().plain_fade == Some(fade) {
                ui.play(fade);
            }
        });
        // the panels already on screen fade their frost along with the backdrop
        if let (Some(old), true) = (old, self.frosted().is_some()) {
            ui.backdrop.ghost = Some((old, 1.0, std::time::Instant::now()));
            let target = Target::Double(
                Rc::new(|ui: &mut Ui, v: f64| {
                    if let Some(g) = &mut ui.backdrop.ghost {
                        g.1 = v;
                    }
                    ui.request_frame();
                }),
                Rc::new(|ui: &Ui| ui.backdrop.ghost.as_ref().map_or(0.0, |g| g.1)),
            );
            let ghost = ui.timeline(vec![KeyFrame::new(380.0, vec![KeyValue::eased(target, 0.0, Interpolator::EaseBoth)])]);
            ui.set_on_finished(ghost, move |ui| {
                ui.backdrop.ghost = None;
                ui.dispose_animation(ghost);
            });
            ui.after_first_frame(move |ui| ui.play(ghost));
        }
        self.publish(ui);
    }
}

/// `new Image(url, w, h, false, true)` read back as pixels.
fn scaled_pixels(image: &Image, w: usize, h: usize) -> Vec<u32> {
    let mut surface = match skia_safe::surfaces::raster_n32_premul((w as i32, h as i32)) {
        Some(s) => s,
        None => return vec![0xFF00_0000; w * h],
    };
    let sampling = skia_safe::SamplingOptions::new(skia_safe::FilterMode::Linear, skia_safe::MipmapMode::Linear);
    let src = image.skia().with_default_mipmaps().unwrap_or_else(|| image.skia().clone());
    surface.canvas().draw_image_rect_with_sampling_options(
        &src,
        None,
        skia_safe::Rect::from_wh(w as f32, h as f32),
        sampling,
        &skia_safe::Paint::default(),
    );
    Image::from_skia(surface.image_snapshot()).argb_pixels()
}
