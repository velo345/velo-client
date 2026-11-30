//! `ui/Toasts`: short confirmations that slide in at the bottom of the window and fade away.

use crate::widgets;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

pub fn show(ui: &mut Ui, any_node: NodeId, icon: &str, color: &str, message: &str) {
    let i = icon.to_lowercase();
    if i.contains("warn") || i.contains("alert") || i.contains("error") || i == "close" || i == "x" {
        velo_ui::ui_sounds::error();
    } else if i.contains("check") || i.contains("done") {
        velo_ui::ui_sounds::confirm();
    } else {
        velo_ui::ui_sounds::notify_soft();
    }
    let Some(win) = ui.window_of(any_node) else { return };
    let layers = ui.window_root(win);
    let glyph = icons::icon_width(ui, icon, 15.0, Rgba::web(color), 2.4);
    let badge = ui.stack(&[glyph]);
    ui.set_min_size(badge, 28.0, 28.0);
    ui.set_max_size(badge, 28.0, 28.0);
    ui.set_style(badge, &format!("-fx-background-color: {color}24; -fx-background-radius: 8;"));
    let text = widgets::label(ui, message, &["t-strong"]);
    let toast = ui.hbox(10.0, &[badge, text]);
    ui.add_class(toast, "toast");
    ui.set_alignment(toast, Pos::CenterLeft);
    ui.set_max_size(toast, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_mouse_transparent(toast, true);
    ui.set_child_alignment(toast, Pos::BottomCenter);
    ui.set_margin(toast, (0.0, 0.0, 100.0, 0.0));
    ui.add(layers, toast);
    ui.set_opacity(toast, 0.0);
    ui.set_translate_y(toast, 16.0);
    let fade_in = ui.fade(220.0, toast, None, Some(1.0));
    let up = ui.translate(260.0, toast, (None, None), (None, Some(0.0)));
    ui.set_interpolator(up, ui_motion::EASE_OUT);
    let out = ui.fade(260.0, toast, None, Some(0.0));
    let enter = ui.parallel(vec![fade_in, up]);
    let stay = ui.pause_transition(2600.0);
    let all = ui.sequential(vec![enter, stay, out]);
    ui.set_on_finished(all, move |ui| ui.dispose(toast));
    ui.play(all);
}
