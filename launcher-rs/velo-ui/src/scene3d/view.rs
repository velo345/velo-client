//! `SubScene` as the launcher uses it: a `StackPane` whose only child is a canvas of the same size, showing a
//! [`Scene3D`] rendered at the window's device scale. Also the shared "animate only while shown" timer.

use std::cell::{Cell, RefCell};
use std::rc::Rc;

use super::{RenderParams, Scene3D, N3};
use crate::color::Rgba;
use crate::node::{NodeId, Prop};
use crate::ui::Ui;

/// A scene and the camera looking at it.
pub struct SceneState {
    pub scene: Scene3D,
    pub root: N3,
    pub camera: N3,
    pub fill: Rgba,
    wrapper: NodeId,
    canvas: NodeId,
    queued: bool,
    /// a frame is being drawn on the 3D thread / the scene changed meanwhile
    drawing: bool,
    again: bool,
    /// How often the things animating this scene ask for a frame (ms): above 20 = a quiet scene, drawn at about 30 fps
    pace: Rc<Cell<f64>>,
    last_render: Option<std::time::Instant>,
    /// Not drawn here: something else shows the figure and says where its points are (see [`SubScene::stand_in`]).
    elsewhere: Option<Elsewhere>,
    cover: Option<Cover>,
}

/// World point of the scene to a point on the viewer's own box: `(x, y, distance)`.
pub type Elsewhere = Rc<dyn Fn(&Ui, [f64; 3]) -> Option<(f64, f64, f64)>>;

/// The faces that stand before a figure drawn elsewhere, in the same coordinates as [`Elsewhere`] answers; the flag
/// says the face also hides what is in front of the figure's middle.
pub type Cover = Rc<dyn Fn(&Ui) -> Vec<(Vec<(f64, f64)>, bool)>>;

#[derive(Clone)]
pub struct SubScene {
    pub state: Rc<RefCell<SceneState>>,
}

impl SubScene {
    pub fn wrapper(&self) -> NodeId {
        self.state.borrow().wrapper
    }
    pub fn canvas(&self) -> NodeId {
        self.state.borrow().canvas
    }
    /// What the scene's own timers pace themselves by (see [`while_shown_paced`]).
    pub fn pace(&self) -> Rc<Cell<f64>> {
        self.state.borrow().pace.clone()
    }

    /// Changes the scene and redraws it on the next pulse.
    pub fn update<R>(&self, ui: &mut Ui, f: impl FnOnce(&mut Scene3D) -> R) -> R {
        let r = f(&mut self.state.borrow_mut().scene);
        self.invalidate(ui);
        r
    }

    /// The viewer stops drawing and `elsewhere` answers where its points are (None = draws itself again).
    pub fn stand_in(&self, ui: &mut Ui, elsewhere: Option<Elsewhere>) {
        let (canvas, was) = {
            let mut s = self.state.borrow_mut();
            let was = s.elsewhere.is_some();
            s.elsewhere = elsewhere;
            (s.canvas, was)
        };
        if self.state.borrow().elsewhere.is_some() {
            if !was {
                ui.set_canvas_image(canvas, None);
            }
        } else if was {
            self.invalidate(ui);
        }
    }

    /// What can tell which parts of the node's surroundings stand before the figure (see [`SubScene::cover`]).
    pub fn set_cover(&self, cover: Option<Cover>) {
        self.state.borrow_mut().cover = cover;
    }

    /// The faces (convex outlines, as [`SubScene::stood_in`] counts) that hide part of the figure drawn elsewhere.
    pub fn cover(&self, ui: &Ui) -> Option<Vec<(Vec<(f64, f64)>, bool)>> {
        let cover = self.state.borrow().cover.clone()?;
        Some(cover(ui))
    }

    /// Where a point of the scene is while something else draws it ([`SubScene::stand_in`]); None when it draws itself.
    pub fn stood_in(&self, ui: &Ui, world: [f64; 3]) -> Option<(f64, f64, f64)> {
        let elsewhere = self.state.borrow().elsewhere.clone()?;
        elsewhere(ui, world)
    }

    /// Redraw on the next pulse (several calls draw once).
    pub fn invalidate(&self, ui: &mut Ui) {
        if self.state.borrow().elsewhere.is_some() {
            return;
        }
        if std::mem::replace(&mut self.state.borrow_mut().queued, true) {
            return;
        }
        let me = self.clone();
        if PULSED.get() {
            // at the end of this (or the next) pulse, after layout: a queued task would cost a second pulse, which moves
            // the animations again and draws a second frame (the idle Home player at 30 fps made the window draw at 60)
            DIRTY.with(|d| d.borrow_mut().push(me));
        } else {
            ui.run_later(move |ui| me.render_now(ui));
        }
    }

    pub fn render_now(&self, ui: &mut Ui) {
        let (wrapper, canvas) = {
            let mut s = self.state.borrow_mut();
            s.queued = false;
            (s.wrapper, s.canvas)
        };
        if !ui.exists(canvas) || self.state.borrow().elsewhere.is_some() {
            return;
        }
        // the canvas is as big as the pane (a Canvas is not resizable, its layout width says nothing)
        let (w, h) = (ui.width(wrapper), ui.height(wrapper));
        if w < 1.0 || h < 1.0 {
            return;
        }
        let scale = ui.window_of(wrapper).map(|win| ui.window_scale(win)).unwrap_or(1.0);
        let job = {
            let mut s = self.state.borrow_mut();
            // a quiet scene is drawn at most every 28 ms; its timers ask again
            if s.pace.get() > 20.0 && s.last_render.is_some_and(|t| t.elapsed().as_millis() < 28) {
                return;
            }
            if s.drawing {
                // draw again once the running frame is shown
                s.again = true;
                return;
            }
            s.drawing = !synchronous() && !super::gpu::ready();
            s.last_render = Some(std::time::Instant::now());
            let began = std::time::Instant::now();
            let job = s.scene.prepare(s.root, &RenderParams { width: w, height: h, scale, camera: s.camera, fill: s.fill, antialiasing: true });
            if crate::perf::enabled() {
                crate::perf::mark(format!("prepare3d {} {}x{}", began.elapsed().as_micros(), job.size().0, job.size().1));
            }
            job
        };
        if super::gpu::ready() {
            // drawn by the window's GL context right before its next frame
            super::gpu::queue(ui, canvas, job);
            return;
        }
        if synchronous() {
            let image = job.raster().to_image();
            ui.set_canvas_image(canvas, image);
            return;
        }
        let handle = ui.handle();
        draw_thread(Box::new(move || {
            let began = std::time::Instant::now();
            let image = job.raster().to_image();
            if crate::perf::enabled() {
                crate::perf::mark(format!("raster3d {}", began.elapsed().as_micros()));
            }
            handle.run_later(move |ui| {
                let Some(view) = ui.data::<SubScene>(wrapper).map(|v| (*v).clone()) else { return };
                ui.set_canvas_image(canvas, image);
                let again = {
                    let mut s = view.state.borrow_mut();
                    s.drawing = false;
                    std::mem::take(&mut s.again)
                };
                if again {
                    view.invalidate(ui);
                }
            });
        }));
    }

    /// A model-space point of node `of` on the viewer, in the wrapper's coordinates (for overlays: auras, tags).
    pub fn project(&self, ui: &Ui, of: N3, point: [f64; 3]) -> Option<(f64, f64, f64)> {
        let s = self.state.borrow();
        let world = s.scene.world(of).apply(point);
        if let Some(elsewhere) = s.elsewhere.clone() {
            drop(s);
            return elsewhere(ui, world);
        }
        s.scene.project(s.camera, ui.width(s.wrapper), ui.height(s.wrapper), world)
    }
}

thread_local! {
    static PULSED: Cell<bool> = const { Cell::new(false) };
    static DIRTY: RefCell<Vec<SubScene>> = const { RefCell::new(Vec::new()) };
}

/// The window loop runs pulses: changed scenes are drawn at the end of the pulse (see [`SubScene::invalidate`]).
pub(crate) fn draw_in_pulse() {
    PULSED.set(true);
}

/// Draws the scenes changed since the last call (`Ui::pulse`, after layout).
pub(crate) fn render_dirty(ui: &mut Ui) {
    for _ in 0..4 {
        let views = DIRTY.with(|d| std::mem::take(&mut *d.borrow_mut()));
        if views.is_empty() {
            return;
        }
        for v in views {
            v.render_now(ui);
        }
    }
}

/// Windowless runs (tests, screenshots) draw in place; a real window draws on a thread of its own, so a heavy
/// frame never holds up the interface (it appears a pulse later).
fn synchronous() -> bool {
    static SYNC: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *SYNC.get_or_init(|| std::env::var_os("VELO_UI_HEADLESS").is_some() && std::env::var_os("VELO_3D_ASYNC").is_none())
}

type Draw = Box<dyn FnOnce() + Send>;

fn draw_thread(job: Draw) {
    static QUEUE: std::sync::OnceLock<std::sync::Mutex<std::sync::mpsc::Sender<Draw>>> = std::sync::OnceLock::new();
    let queue = QUEUE.get_or_init(|| {
        let (tx, rx) = std::sync::mpsc::channel::<Draw>();
        let _ = std::thread::Builder::new().name("velo-3d".into()).spawn(move || loop {
            match rx.recv_timeout(std::time::Duration::from_secs(3)) {
                Ok(job) => job(),
                // nothing to draw for a while: the sample buffers (32 bytes a pixel) go back
                Err(std::sync::mpsc::RecvTimeoutError::Timeout) => super::release_buffers(),
                Err(_) => break,
            }
        });
        std::sync::Mutex::new(tx)
    });
    if let Ok(q) = queue.lock() {
        let _ = q.send(job);
    }
}

/// `new SubScene(root, ..)` bound to a new `StackPane`'s size.
pub fn sub_scene(ui: &mut Ui, scene: Scene3D, root: N3, camera: N3) -> SubScene {
    // SubScene(root, 10, 10, ...) until the wrapper is sized
    let canvas = ui.canvas(10.0, 10.0);
    let wrapper = ui.stack(&[canvas]);
    let view = SubScene { state: Rc::new(RefCell::new(SceneState { scene, root, camera, fill: Rgba::TRANSPARENT, wrapper, canvas, queued: false, drawing: false, again: false, pace: Rc::new(Cell::new(16.0)), last_render: None, elsewhere: None, cover: None })) };
    for prop in [Prop::Width, Prop::Height] {
        let v = view.clone();
        ui.listen(wrapper, prop, move |ui, wrapper| {
            let (w, h) = (ui.width(wrapper), ui.height(wrapper));
            ui.set_shape_size(canvas, w, h);
            v.invalidate(ui);
        });
    }
    let v = view.clone();
    ui.listen(wrapper, Prop::Scene, move |ui, _| v.invalidate(ui));
    ui.set_data(wrapper, view.clone());
    view.invalidate(ui);
    view
}

/// An `AnimationTimer` that runs while `node` is in a window, and is freed once the node is disposed.
/// `frame` gets the time in nanoseconds; it is not called while the node can't be seen (`RenderGate.visible`).
pub fn while_shown(ui: &mut Ui, node: NodeId, frame: impl FnMut(&mut Ui, u64) + 'static) {
    while_shown_paced(ui, node, None, frame)
}

/// [`while_shown`] whose frame asks the loop for a pulse only every `pace` ms (the cell may change between frames).
pub fn while_shown_paced(ui: &mut Ui, node: NodeId, pace: Option<Rc<Cell<f64>>>, frame: impl FnMut(&mut Ui, u64) + 'static) {
    let frame = Rc::new(RefCell::new(frame));
    let id = Rc::new(Cell::new(None));
    let own = id.clone();
    let timer = ui.animation_timer(move |ui, now| {
        if !ui.exists(node) {
            if let Some(t) = own.get() {
                ui.dispose_timer(t);
            }
            return;
        }
        if !crate::render_gate::visible(ui, node) {
            return;
        }
        if let Ok(mut f) = frame.try_borrow_mut() {
            f(ui, now);
        }
    });
    id.set(Some(timer));
    ui.set_timer_gated(timer);
    if let Some(pace) = pace {
        ui.set_timer_pace(timer, pace);
    }
    ui.listen(node, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            ui.start_timer(timer);
        } else {
            ui.stop_timer(timer);
        }
    });
    if ui.window_of(node).is_some() {
        ui.start_timer(timer);
    }
}
