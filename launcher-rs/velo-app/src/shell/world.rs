//! The place behind Home: one still picture under the page and the top bar.

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::world::{self, World};

struct Inner {
    canvas: NodeId,
    world: Cell<&'static World>,
    frame: RefCell<Option<Image>>,
    shown: Cell<bool>,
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
        let inner = Rc::new(Inner { canvas, world: Cell::new(&world::ALL[0]), frame: RefCell::new(None), shown: Cell::new(false) });
        let i = inner.clone();
        ui.set_painter(canvas, move |c, w, h| {
            if let Some(frame) = &*i.frame.borrow() {
                world::paint_cover(c, frame.skia(), w, h, world::HOME_FOCUS);
            }
        });
        let size = move |ui: &mut Ui, n: NodeId| {
            let (w, h) = (ui.width(n), ui.height(n));
            ui.set_shape_size(canvas, w, h);
            ui.repaint(canvas);
        };
        ui.listen(node, Prop::Width, size);
        ui.listen(node, Prop::Height, size);
        WorldView { node, inner }
    }

    pub fn set_world(&self, ui: &mut Ui, world: &'static World) {
        if self.inner.world.replace(world).id != world.id && self.inner.shown.get() {
            self.inner.load(ui);
        }
    }

    pub fn set_shown(&self, ui: &mut Ui, on: bool) {
        if self.inner.shown.replace(on) == on {
            return;
        }
        ui.set_visible(self.node, on);
        if on {
            self.inner.load(ui);
        } else {
            // Home is gone: the picture is not needed
            *self.inner.frame.borrow_mut() = None;
            world::forget_picture();
        }
    }
}

impl Inner {
    fn load(&self, ui: &mut Ui) {
        *self.frame.borrow_mut() = world::picture(self.world.get());
        ui.repaint(self.canvas);
    }
}

/// The place a profile lives in: always the same one, picked from its id.
pub fn of_profile(id: &str) -> &'static World {
    let hash = id.bytes().fold(0x811c_9dc5u32, |h, b| (h ^ u32::from(b)).wrapping_mul(0x0100_0193));
    &world::ALL[(hash >> 8) as usize % world::ALL.len()]
}

/// The picked background: a place, one of the older scene names (its nearest place), or None = every profile has its own.
pub fn picked(backdrop: &str) -> Option<&'static World> {
    let id = match backdrop {
        "sunset" | "crimson" | "ember" | "nether" => "meadow-dusk",
        "space" | "ocean" | "night" => "snow-dusk",
        "sakura" => "cherry",
        "verdant" => "meadow",
        "amethyst" | "end" => "lake-dusk",
        "aurora" | "snow" | "frost" => "snow",
        other => other,
    };
    world::ALL.iter().find(|w| w.id == id)
}
