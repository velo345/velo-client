//! `ui/EasterEggs`: the Konami code (backflip + confetti), the 3-4 a.m. moon test and the Velo birthday.

use crate::data;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::env::Env;
use velo_ui::prelude::*;
use velo_ui::skia;

const KONAMI: [KeyCode; 10] = [
    KeyCode::Up,
    KeyCode::Up,
    KeyCode::Down,
    KeyCode::Down,
    KeyCode::Left,
    KeyCode::Right,
    KeyCode::Left,
    KeyCode::Right,
    KeyCode::B,
    KeyCode::A,
];

/// `watchKonami(scene, onCode)`: listens on the window's root (never consumes a key).
pub fn watch_konami(ui: &mut Ui, root: NodeId, on_code: impl Fn(&mut Ui) + 'static) {
    let progress = Cell::new(0usize);
    ui.add_event_filter(root, EventType::KeyPressed, move |ui, e| {
        let code = e.key;
        if code == KONAMI[progress.get()] {
            progress.set(progress.get() + 1);
            if progress.get() == KONAMI.len() {
                progress.set(0);
                on_code(ui);
            }
        } else {
            progress.set(if code == KONAMI[0] { 1 } else { 0 });
        }
    });
}

/// Java's `Math.random()` stand-in: a xorshift stream seeded from the clock.
struct Random(u64);

impl Random {
    fn new() -> Random {
        let seed = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(7, |d| d.as_nanos() as u64);
        Random(seed | 1)
    }
    fn next_double(&mut self) -> f64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 >> 11) as f64 / (1u64 << 53) as f64
    }
    fn next_below(&mut self, n: usize) -> usize {
        ((self.next_double() * n as f64) as usize).min(n - 1)
    }
}

struct Bit {
    x: f64,
    y: f64,
    vx: f64,
    vy: f64,
    spin: f64,
    angle: f64,
    color: skia::Color,
}

struct Confetti {
    bits: Vec<Bit>,
    fade: f64,
}

/// `confetti(layer)`: 160 paper strips falling over `layer` for a few seconds (a canvas on top, removed when done,
/// never takes clicks).
pub fn confetti(ui: &mut Ui, layer: NodeId) {
    let w = ui.width(layer).max(1.0);
    let h = ui.height(layer).max(1.0);
    let canvas = ui.canvas(w, h);
    ui.set_mouse_transparent(canvas, true);
    ui.set_managed(canvas, false);
    ui.add(layer, canvas);
    let mut random = Random::new();
    let palette = ["#ff4d5e", "#ffd34d", "#4dd2ff", "#7dff8f", "#c47dff", "#ffffff"].map(|c| {
        let c = Rgba::web(c);
        skia::Color::from_rgb((c.r * 255.0).round() as u8, (c.g * 255.0).round() as u8, (c.b * 255.0).round() as u8)
    });
    let bits = (0..160)
        .map(|_| Bit {
            x: random.next_double() * w,
            y: -random.next_double() * h * 0.6,
            vx: (random.next_double() - 0.5) * 120.0,
            vy: 140.0 + random.next_double() * 160.0,
            spin: (random.next_double() - 0.5) * 12.0,
            angle: random.next_double() * std::f64::consts::PI,
            color: palette[random.next_below(palette.len())],
        })
        .collect();
    let state = Rc::new(RefCell::new(Confetti { bits, fade: 1.0 }));
    let painted = state.clone();
    ui.set_painter(canvas, move |canvas, _, _| {
        let state = painted.borrow();
        let mut paint = skia::Paint::default();
        for bit in &state.bits {
            canvas.save();
            canvas.translate((bit.x as f32, bit.y as f32));
            canvas.rotate(bit.angle.to_degrees() as f32, None);
            let alpha = (state.fade * 255.0).round().clamp(0.0, 255.0) as u8;
            paint.set_color(skia::Color::from_argb(alpha, bit.color.r(), bit.color.g(), bit.color.b()));
            // a flat paper strip turning in the air: its width follows the flip
            let flip = (bit.angle * 1.7).cos().abs();
            canvas.draw_rect(skia::Rect::from_xywh(-4.0, (-2.5 * flip) as f32, 8.0, (5.0 * flip + 0.6) as f32), &paint);
            canvas.restore();
        }
    });
    let started: Rc<Cell<Option<u64>>> = Rc::new(Cell::new(None));
    let last = Rc::new(Cell::new(0u64));
    let timer: Rc<Cell<Option<TimerId>>> = Rc::new(Cell::new(None));
    let handle = timer.clone();
    let id = ui.animation_timer(move |ui, now| {
        let start = match started.get() {
            Some(s) => s,
            None => {
                started.set(Some(now));
                last.set(now);
                now
            }
        };
        let dt = ((now - last.get()) as f64 / 1e9).min(0.05);
        last.set(now);
        let t = (now - start) as f64 / 1e9;
        {
            let mut s = state.borrow_mut();
            s.fade = if t < 3.2 { 1.0 } else { (1.0 - (t - 3.2) / 0.8).max(0.0) };
            for (i, bit) in s.bits.iter_mut().enumerate() {
                bit.vx += (t * 3.0 + i as f64).sin() * 20.0 * dt;
                bit.x += bit.vx * dt;
                bit.y += bit.vy * dt;
                bit.angle += bit.spin * dt;
            }
        }
        ui.repaint(canvas);
        if t > 4.0 {
            if let Some(id) = handle.get() {
                ui.stop_timer(id);
                ui.dispose_timer(id);
            }
            ui.dispose(canvas);
        }
    });
    timer.set(Some(id));
    ui.start_timer(id);
}

/// Between 3:00 and 3:59 at night (local time).
pub fn late_night() -> bool {
    // (`-Dvelo.gateLateNight=true`: the gate's way to see the moon in daylight)
    chrono::Timelike::hour(&chrono::Local::now()) == 3 || velo_system::flags::get("velo.gateLateNight").is_some_and(|v| v == "true")
}

/// Today is this player's Velo birthday (a whole number of years after their first start, at least one).
pub fn birthday(env: &Env) -> bool {
    use chrono::Datelike;
    let first = first_started_at(env);
    if first <= 0 {
        return false;
    }
    let Some(start) = chrono::DateTime::from_timestamp_millis(first).map(|t| t.with_timezone(&chrono::Local).date_naive()) else {
        return false;
    };
    let today = chrono::Local::now().date_naive();
    today.year() > start.year() && today.month() == start.month() && today.day() == start.day()
}

/// The first start, remembered once; for players from before this existed: when their Velo config folder was made.
fn first_started_at(env: &Env) -> i64 {
    let known = data::settings(env).first_started_at;
    if known > 0 {
        return known;
    }
    let mut when = chrono::Utc::now().timestamp_millis();
    if let Ok(made) = std::fs::metadata(env.config()).and_then(|m| m.created()) {
        if let Ok(since) = made.duration_since(std::time::UNIX_EPOCH) {
            let made = since.as_millis() as i64;
            if made > 0 && made < when {
                when = made;
            }
        }
    }
    data::update_settings(env, |s| s.first_started_at = when);
    when
}
