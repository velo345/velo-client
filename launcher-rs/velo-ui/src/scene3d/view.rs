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
}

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

    /// Changes the scene and redraws it on the next pulse.
    pub fn update<R>(&self, ui: &mut Ui, f: impl FnOnce(&mut Scene3D) -> R) -> R {
        let r = f(&mut self.state.borrow_mut().scene);
        self.invalidate(ui);
        r
    }

    /// Redraw on the next pulse (several calls draw once).
    pub fn invalidate(&self, ui: &mut Ui) {
        if std::mem::replace(&mut self.state.borrow_mut().queued, true) {
            return;
        }
        let me = self.clone();
        ui.run_later(move |ui| me.render_now(ui));
    }

    pub fn render_now(&self, ui: &mut Ui) {
        let (wrapper, canvas) = {
            let mut s = self.state.borrow_mut();
            s.queued = false;
            (s.wrapper, s.canvas)
        };
        if !ui.exists(canvas) {
            return;
        }
        let (w, h) = (ui.width(canvas), ui.height(canvas));
        if w < 1.0 || h < 1.0 {
            return;
        }
        let scale = ui.window_of(wrapper).map(|win| ui.window_scale(win)).unwrap_or(1.0);
        let image = {
            let s = self.state.borrow();
            s.scene.render(s.root, &RenderParams { width: w, height: h, scale, camera: s.camera, fill: s.fill, antialiasing: true }).to_image()
        };
        ui.set_canvas_image(canvas, image);
    }

    /// A model-space point of node `of` on the viewer, in the wrapper's coordinates (for overlays: auras, tags).
    pub fn project(&self, ui: &Ui, of: N3, point: [f64; 3]) -> Option<(f64, f64, f64)> {
        let s = self.state.borrow();
        let world = s.scene.world(of).apply(point);
        s.scene.project(s.camera, ui.width(s.canvas), ui.height(s.canvas), world)
    }
}

/// `new SubScene(root, ..)` bound to a new `StackPane`'s size.
pub fn sub_scene(ui: &mut Ui, scene: Scene3D, root: N3, camera: N3) -> SubScene {
    // SubScene(root, 10, 10, ...) until the wrapper is sized
    let canvas = ui.canvas(10.0, 10.0);
    let wrapper = ui.stack(&[canvas]);
    let view = SubScene { state: Rc::new(RefCell::new(SceneState { scene, root, camera, fill: Rgba::TRANSPARENT, wrapper, canvas, queued: false })) };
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
