//! The page and popover entrances (`UiMotion`). One door to the engine's functions: the headless gate turns them off,
//! as its pictures are taken long after they ended.

use crate::app::app;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

pub fn page(ui: &mut Ui, node: NodeId, direction: i32) {
    if app().tour {
        return;
    }
    ui_motion::enter_from(ui, node, direction);
    ui_motion::stagger(ui, node);
}

pub fn popover(ui: &mut Ui, card: NodeId) {
    if app().tour {
        return;
    }
    ui_motion::enter(ui, card);
}
