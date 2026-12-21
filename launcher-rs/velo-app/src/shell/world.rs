//! The pixel world behind Home: one canvas under the page and the top bar. It draws 15 to 25 frames a second while Home is on screen
//! and the window is in use, and nothing at all otherwise.

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::world::{self, World};
use velo_ui::{render_gate, skia};

/// A quiet world: the water, the stars and the snow need no more.
const CALM_MS: f64 = 66.0;
/// While the pointer moves the layers or one world replaces another.
const BUSY_MS: f64 = 40.0;
const WIPE_MS: f64 = 650.0;

struct State {
    world: &'static World,
    /// The world that is being replaced and when that began.
    from: Option<(&'static World, u64)>,
    surface: Option<skia::Surface>,
    frame: Option<skia::Image>,
    pointer: (f64, f64),
    began: Option<u64>,
    last: u64,
}

struct Inner {
    canvas: NodeId,
    state: RefCell<State>,
    timer: Cell<Option<TimerId>>,
    pace: Rc<Cell<f64>>,
    shown: Cell<bool>,
    animated: Cell<bool>,
}

#[derive(Clone)]
pub struct WorldView {
    pub node: NodeId,
    inner: Rc<Inner>,
}

impl WorldView {
    pub fn new(ui: &mut Ui) -> WorldView {
        let canvas = ui.canvas(1.0, 1.0);
        ui.set_managed(canvas, false);
        let node = ui.pane(&[canvas]);
        ui.set_min_size(node, 0.0, 0.0);
        ui.set_mouse_transparent(node, true);
        ui.set_visible(node, false);
        let state = State { world: &world::ALL[0], from: None, surface: None, frame: None, pointer: (0.0, 0.0), began: None, last: 0 };
        let inner = Rc::new(Inner {
            canvas,
            state: RefCell::new(state),
            timer: Cell::new(None),
            pace: Rc::new(Cell::new(CALM_MS)),
            shown: Cell::new(false),
            animated: Cell::new(true),
        });
        let i = inner.clone();
        ui.set_painter(canvas, move |c, w, h| {
            if let Some(frame) = &i.state.borrow().frame {
                world::paint_cover(c, frame, w, h, world::HOME_FOCUS);
            }
        });
        let size = move |ui: &mut Ui, n: NodeId| {
            let (w, h) = (ui.width(n), ui.height(n));
            ui.set_shape_size(canvas, w, h);
            ui.repaint(canvas);
        };
        ui.listen(node, Prop::Width, size);
        ui.listen(node, Prop::Height, size);
        let i = inner.clone();
        let timer = ui.animation_timer(move |ui, now| i.tick(ui, now));
        ui.set_timer_gated(timer);
        ui.set_timer_pace(timer, inner.pace.clone());
        inner.timer.set(Some(timer));
        WorldView { node, inner }
    }

    pub fn world(&self) -> &'static World {
        self.inner.state.borrow().world
    }

    /// Shows another world; it opens in blocks from the left while Home is on screen.
    pub fn set_world(&self, ui: &mut Ui, world: &'static World) {
        {
            let mut s = self.inner.state.borrow_mut();
            if s.world.id == world.id {
                return;
            }
            let old = std::mem::replace(&mut s.world, world);
            s.from = (self.inner.running() && render_gate::active()).then_some((old, s.last));
        }
        self.inner.pace.set(BUSY_MS);
        if self.inner.shown.get() {
            self.inner.render(ui, None);
        }
    }

    /// "Animate the background" of the settings.
    pub fn set_animated(&self, ui: &mut Ui, on: bool) {
        self.inner.animated.set(on);
        self.inner.sync(ui);
    }

    pub fn set_shown(&self, ui: &mut Ui, on: bool) {
        if self.inner.shown.replace(on) != on {
            ui.set_visible(self.node, on);
            if !on {
                // Home is gone: its frames are not needed
                let mut s = self.inner.state.borrow_mut();
                s.from = None;
                s.frame = None;
                s.surface = None;
            }
        }
        if on && self.inner.state.borrow().frame.is_none() {
            self.inner.render(ui, None);
        }
        self.inner.sync(ui);
    }

    /// Where a point of the 400 x 267 picture lies in the node, and the size of one of its pixels.
    pub fn place(&self, ui: &Ui, x: f64, y: f64) -> (f64, f64, f64) {
        let (scale, left, top) = world::cover(ui.width(self.node), ui.height(self.node), world::HOME_FOCUS);
        (left + x * scale, top + y * scale, scale)
    }
}

impl Inner {
    fn running(&self) -> bool {
        self.shown.get() && self.animated.get() && !crate::app::app().tour
    }

    fn sync(&self, ui: &mut Ui) {
        let Some(timer) = self.timer.get() else { return };
        if self.running() {
            ui.start_timer(timer);
        } else {
            ui.stop_timer(timer);
        }
    }

    fn tick(&self, ui: &mut Ui, now: u64) {
        // another animation may wake the loop more often than the world wants a frame
        if (now.saturating_sub(self.state.borrow().last)) as f64 / 1e6 < self.pace.get() - 8.0 || !render_gate::active() {
            return;
        }
        let target = ui
            .window_of(self.canvas)
            .and_then(|win| ui.pointer_position(win))
            .map_or((0.0, 0.0), |p| {
                let b = ui.bounds_in_scene(self.canvas);
                (((p.x - b.x) / b.w.max(1.0) - 0.5).clamp(-0.5, 0.5), ((p.y - b.y) / b.h.max(1.0) - 0.5).clamp(-0.5, 0.5))
            });
        let moving = {
            let mut s = self.state.borrow_mut();
            let (dx, dy) = (target.0 - s.pointer.0, target.1 - s.pointer.1);
            s.pointer.0 += dx * 0.08;
            s.pointer.1 += dy * 0.08;
            dx.abs() + dy.abs() > 0.02
        };
        self.render(ui, Some(now));
        let busy = moving || self.state.borrow().from.is_some();
        self.pace.set(if busy { BUSY_MS } else { CALM_MS });
    }

    /// Draws one frame; without a time the last one again (a new world while nothing moves).
    fn render(&self, ui: &mut Ui, now: Option<u64>) {
        {
            let mut s = self.state.borrow_mut();
            let s = &mut *s;
            if let Some(now) = now {
                s.last = now;
                s.began.get_or_insert(now);
            }
            // 12 s in: the still picture shows stars and glitter too
            let t = 12.0 + s.began.map_or(0.0, |b| s.last.saturating_sub(b) as f64 / 1e9);
            if s.surface.is_none() {
                s.surface = world::surface();
            }
            let Some(surface) = s.surface.as_mut() else { return };
            // the last frame is let go first, so the surface is not copied for it
            s.frame = None;
            let canvas = surface.canvas();
            let (mx, my) = s.pointer;
            let open = s.from.map(|(old, at)| (old, s.last.saturating_sub(at) as f64 / 1e6 / WIPE_MS));
            match open.filter(|(_, q)| *q < 1.0) {
                Some((old, q)) => {
                    world::draw(canvas, old, t, mx, my);
                    canvas.save();
                    world::clip_wipe(canvas, q);
                    world::draw(canvas, s.world, t, mx, my);
                    canvas.restore();
                }
                None => {
                    s.from = None;
                    world::draw(canvas, s.world, t, mx, my);
                }
            }
            s.frame = Some(surface.image_snapshot());
        }
        ui.repaint(self.canvas);
    }
}

/// The world a profile lives in: always the same one, picked from its id.
pub fn of_profile(id: &str) -> &'static World {
    let hash = id.bytes().fold(0x811c_9dc5u32, |h, b| (h ^ u32::from(b)).wrapping_mul(0x0100_0193));
    &world::ALL[(hash >> 8) as usize % world::ALL.len()]
}

/// The picked background: a world, one of the older scene names (its nearest world), or None = every profile has its own.
pub fn picked(backdrop: &str) -> Option<&'static World> {
    let id = match backdrop {
        "sunset" => "crimson",
        "space" | "ocean" => "night",
        "sakura" => "verdant",
        "amethyst" => "end",
        "nether" => "ember",
        "aurora" | "snow" => "frost",
        other => other,
    };
    world::ALL.iter().find(|w| w.id == id)
}
