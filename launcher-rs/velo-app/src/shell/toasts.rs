//! `ui/Toasts`: short confirmations that slide in at the foot of the sidebar and fade away.

use velo_ui::prelude::*;

pub fn show(ui: &mut Ui, any_node: NodeId, icon: &str, _color: &str, message: &str) {
    let i = icon.to_lowercase();
    if i.contains("warn") || i.contains("alert") || i.contains("error") || i == "close" || i == "x" {
        velo_ui::ui_sounds::error();
    } else if i.contains("check") || i.contains("done") {
        velo_ui::ui_sounds::confirm();
    } else {
        velo_ui::ui_sounds::notify_soft();
    }
    if ui.window_of(any_node).is_some() {
        crate::screens::parts::toast(ui, message);
    }
}
