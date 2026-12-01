//! The page and popover entrances (`UiMotion`). One door to the engine's functions: the headless gate turns them off,
//! as its pictures are taken long after they ended.

use crate::app::app;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

/// Off in the headless gate (its pictures are taken long after the entrances ended); `-Dvelo.motion=true` keeps them
/// on there too, for the smoke run.
fn off() -> bool {
    app().tour && !velo_system::flags::get("velo.motion").is_some_and(|v| v == "true")
}

pub fn page(ui: &mut Ui, node: NodeId, direction: i32) {
    if off() {
        return;
    }
    ui_motion::enter_from(ui, node, direction);
    ui_motion::stagger(ui, node);
}

pub fn popover(ui: &mut Ui, card: NodeId) {
    if off() {
        return;
    }
    ui_motion::enter(ui, card);
}
