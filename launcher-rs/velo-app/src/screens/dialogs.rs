//! `ui/DialogStyling`'s part the screens call: an `Alert` with the launcher's own line icon instead of the OS one.

use velo_ui::prelude::*;

/// `new Alert(kind)` after `DialogStyling.apply(alert)`: the standard buttons and the icon badge.
pub fn alert(ui: &mut Ui, kind: AlertType) -> Dialog {
    let mut dialog = Dialog::alert(kind);
    let (name, color) = match kind {
        AlertType::Error => ("warning", "#FF7A7E"),
        AlertType::Warning => ("warning", "#F7C04A"),
        AlertType::Confirmation => ("info", "#A9A9B3"),
        _ => ("info", "#5AA9FF"),
    };
    let glyph = icons::icon_width(ui, name, 20.0, Rgba::web(color), 2.2);
    let badge = ui.stack(&[glyph]);
    ui.set_min_size(badge, 40.0, 40.0);
    ui.set_max_size(badge, 40.0, 40.0);
    ui.set_style(badge, &format!("-fx-background-color: {color}22; -fx-background-radius: 12;"));
    dialog.graphic = Some(badge);
    dialog
}
