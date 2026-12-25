//! `ui/ErrorDialog`: what went wrong, with a scrollable details area and quick access to the files.

use crate::widgets;
use std::path::PathBuf;
use velo_ui::prelude::*;

pub fn show(ui: &mut Ui, title: &str, message: &str, details: Option<String>, folder: Option<PathBuf>) {
    let icon = widgets::label(ui, "\u{26a0}", &["error-dialog-icon"]);
    let headline = widgets::label(ui, title, &["error-dialog-title"]);
    ui.set_wrap_text(headline, true);
    let header = ui.hbox(10.0, &[icon, headline]);
    let text = widgets::label(ui, message, &["error-dialog-message"]);
    ui.set_wrap_text(text, true);
    let root = ui.vbox(12.0, &[header, text]);
    ui.set_padding(root, 4.0);
    ui.set_pref_size(root, 520.0, 380.0);
    if let Some(details) = details.filter(|d| !d.trim().is_empty()) {
        let area = ui.text_area(&details);
        ui.add_class(area, "error-details-area");
        ui.set_editable(area, false);
        ui.set_wrap_text(area, false);
        ui.set_vgrow(area, Priority::Always);
        ui.add(root, area);
        let copy = ui.button("Copy Details");
        let all = details.clone();
        ui.on_action(copy, move |ui, _| ui.set_clipboard_text(&all));
        let actions = ui.hbox(8.0, &[copy]);
        if let Some(folder) = folder {
            let open = ui.button("Open Folder");
            ui.on_action(open, move |_, _| {
                // best-effort
                if std::fs::create_dir_all(&folder).is_ok() {
                    widgets::open_external(&folder.to_string_lossy());
                }
            });
            ui.add(actions, open);
        }
        ui.add(root, actions);
    }
    let dialog = Dialog { title: title.into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    ui.show_dialog(crate::app::app().shell().win, &handle);
}
