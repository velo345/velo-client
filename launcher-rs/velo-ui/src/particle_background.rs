//! Port of `ui/ParticleBackground`: a glow, a drifting grid, floating cubes and twinkling embers.

use std::cell::RefCell;
use std::rc::Rc;

use skia_safe::{Canvas, PathBuilder, Point, Rect};

use crate::anim::TimerId;
use crate::color::Rgba;
use crate::node::{Custom, NodeId};
use crate::paint::paint_for;
use crate::ui::Ui;
use crate::value::{Paint, Stop};

struct Ember {
    x: f64,
    y: f64,
    vy: f64,
    size: f64,
    phase: f64,
    twinkle_speed: f64,
}

struct Cube {
    x: f64,
    y: f64,
    vx: f64,
    vy: f64,
    size: f64,
    rotation: f64,
    rotation_speed: f64,
}

struct State {
    embers: Vec<Ember>,
    cubes: Vec<Cube>,
    accent: Rgba,
    grid_offset: f64,
    last_nanos: Option<u64>,
    seed: u64,
}

impl State {
    /// A uniform number in [low, high).
    fn next(&mut self, low: f64, high: f64) -> f64 {
        self.seed ^= self.seed << 13;
        self.seed ^= self.seed >> 7;
        self.seed ^= self.seed << 17;
        low + (self.seed >> 11) as f64 / (1u64 << 53) as f64 * (high - low)
    }
}

#[derive(Clone)]
pub struct ParticleBackground {
    pub node: NodeId,
    state: Rc<RefCell<State>>,
    timer: Rc<std::cell::Cell<Option<TimerId>>>,
}

struct View {
    state: Rc<RefCell<State>>,
}

impl Custom for View {
    fn layout_children(&self, _ui: &mut Ui, _id: NodeId) {}
    // a resizable canvas that prefers its current size
    fn compute_pref_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        Some(ui.width(id))
    }
    fn compute_pref_height(&self, ui: &mut Ui, id: NodeId, _w: f64) -> Option<f64> {
        Some(ui.height(id))
    }
    fn paint(&self, canvas: &Canvas, width: f64, height: f64) {
        draw(&self.state.borrow(), canvas, width, height);
    }
}

impl ParticleBackground {
    pub fn new(ui: &mut Ui, width: f64, height: f64, ember_count: usize) -> ParticleBackground {
        let seed = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(7, |d| d.as_nanos() as u64 | 1);
        let mut s = State { embers: Vec::new(), cubes: Vec::new(), accent: Rgba::web("#FF4444"), grid_offset: 0.0, last_nanos: None, seed };
        for _ in 0..ember_count {
            let e = Ember {
                x: s.next(0.0, width),
                y: s.next(0.0, height),
                vy: s.next(-14.0, -4.0),
                size: s.next(2.0, 5.0),
                phase: s.next(0.0, std::f64::consts::PI * 2.0),
                twinkle_speed: s.next(0.8, 2.0),
            };
            s.embers.push(e);
        }
        for _ in 0..6 {
            let c = Cube {
                x: s.next(0.0, width),
                y: s.next(0.0, height),
                vx: s.next(-4.0, 4.0),
                vy: s.next(-3.0, 3.0),
                size: s.next(14.0, 30.0),
                rotation: s.next(0.0, 1.0),
                rotation_speed: s.next(-0.15, 0.15),
            };
            s.cubes.push(c);
        }
        let state = Rc::new(RefCell::new(s));
        let node = ui.custom("Canvas", View { state: state.clone() }, &[]);
        ui.resize(node, width, height);
        ParticleBackground { node, state, timer: Rc::new(std::cell::Cell::new(None)) }
    }

    pub fn set_dot_color(&self, color: Rgba) {
        self.state.borrow_mut().accent = color;
    }

    pub fn start(&self, ui: &mut Ui) {
        if self.timer.get().is_some() {
            return;
        }
        self.state.borrow_mut().last_nanos = None;
        let (state, node) = (self.state.clone(), self.node);
        let t = ui.animation_timer(move |ui, now| {
            if !crate::render_gate::active() || !ui.exists(node) {
                return;
            }
            let (w, h) = (ui.width(node), ui.height(node));
            {
                let mut s = state.borrow_mut();
                let dt = s.last_nanos.map_or(0.0, |l| ((now - l) as f64 / 1e9).min(0.05));
                s.last_nanos = Some(now);
                step(&mut s, dt, w, h);
            }
            ui.request_paint(node);
        });
        self.timer.set(Some(t));
        ui.set_timer_gated(t);
        ui.start_timer(t);
    }

    pub fn stop(&self, ui: &mut Ui) {
        if let Some(t) = self.timer.take() {
            ui.dispose_timer(t);
        }
    }
}

fn step(s: &mut State, dt: f64, width: f64, height: f64) {
    s.grid_offset = (s.grid_offset + dt * 6.0) % 48.0;
    for i in 0..s.embers.len() {
        s.embers[i].y += s.embers[i].vy * dt;
        s.embers[i].phase += s.embers[i].twinkle_speed * dt;
        if s.embers[i].y < -10.0 {
            let x = s.next(0.0, width);
            s.embers[i].y = height + 10.0;
            s.embers[i].x = x;
        }
    }
    for c in &mut s.cubes {
        c.x += c.vx * dt;
        c.y += c.vy * dt;
        c.rotation += c.rotation_speed * dt;
        if c.x < -40.0 {
            c.x = width + 40.0;
        }
        if c.x > width + 40.0 {
            c.x = -40.0;
        }
        if c.y < -40.0 {
            c.y = height + 40.0;
        }
        if c.y > height + 40.0 {
            c.y = -40.0;
        }
    }
}

fn draw(s: &State, canvas: &Canvas, width: f64, height: f64) {
    let area = Rect::from_wh(width as f32, height as f32);
    // layer 1: soft radial glow centred above the middle, where the title sits
    let glow = Paint::Radial {
        focus_angle: 0.0,
        focus_distance: 0.0,
        center: (width / 2.0, height * 0.38),
        radius: width.max(height) * 0.55,
        proportional_center: false,
        proportional_radius: false,
        stops: vec![
            Stop { offset: 0.0, color: s.accent.with_alpha(s.accent.a * 0.16) },
            Stop { offset: 1.0, color: s.accent.with_alpha(0.0) },
        ],
    };
    canvas.draw_rect(area, &paint_for(&glow, area));
    // layer 2: faint scrolling grid, like chunk borders drifting past
    let mut grid = paint_for(&Paint::Color(Rgba::WHITE.with_alpha(0.035)), area);
    grid.set_style(skia_safe::paint::Style::Stroke);
    grid.set_stroke_width(1.0);
    let mut x = -48.0 + s.grid_offset;
    while x < width {
        canvas.draw_line((x as f32, 0.0), (x as f32, height as f32), &grid);
        x += 48.0;
    }
    let mut y = -48.0 + s.grid_offset;
    while y < height {
        canvas.draw_line((0.0, y as f32), (width as f32, y as f32), &grid);
        y += 48.0;
    }
    // layer 3: floating isometric cubes (simplified 3-face blocks)
    for c in &s.cubes {
        let wobble = (c.rotation * std::f64::consts::PI * 2.0).sin() * 0.25 + 0.75;
        let (hw, hh) = (c.size * 0.5, c.size * 0.29);
        let face = |points: [(f64, f64); 4], alpha: f64| {
            let mut b = PathBuilder::new();
            let p: Vec<Point> = points.iter().map(|p| Point::new(p.0 as f32, p.1 as f32)).collect();
            b.move_to(p[0]);
            for q in &p[1..] {
                b.line_to(*q);
            }
            b.close();
            canvas.draw_path(&b.detach(), &paint_for(&Paint::Color(Rgba::WHITE.with_alpha(alpha)), area));
        };
        face([(c.x, c.y - hh * 2.0), (c.x + hw, c.y - hh), (c.x, c.y), (c.x - hw, c.y - hh)], 0.10 * wobble);
        face([(c.x - hw, c.y - hh), (c.x, c.y), (c.x, c.y + hh * 2.0), (c.x - hw, c.y + hh)], 0.07 * wobble);
        face([(c.x + hw, c.y - hh), (c.x, c.y), (c.x, c.y + hh * 2.0), (c.x + hw, c.y + hh)], 0.045 * wobble);
    }
    // layer 4: drifting twinkling pixel-square embers
    for e in &s.embers {
        let twinkle = 0.35 + 0.4 * e.phase.sin().abs();
        let r = Rect::from_xywh((e.x - e.size / 2.0) as f32, (e.y - e.size / 2.0) as f32, e.size as f32, e.size as f32);
        canvas.draw_rect(r, &paint_for(&Paint::Color(s.accent.with_alpha(s.accent.a * twinkle)), area));
    }
}
