//! `ui/ErrorDialog`: what went wrong, with a scrollable details area and quick access to the files.

use crate::{data, widgets};
use std::path::{Path, PathBuf};
use velo_core::instance::Instance;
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

fn lines(file: &Path) -> Result<Vec<String>, String> {
    std::fs::read(file)
        .map(|b| String::from_utf8_lossy(&b).lines().map(str::to_string).collect())
        .map_err(|e| format!("Couldn't read {}: {e}", file.display()))
}

fn read_head(file: &Path, max: usize) -> String {
    match lines(file) {
        Ok(l) => l[..max.min(l.len())].join("\n"),
        Err(e) => e,
    }
}

fn read_tail(file: &Path, max: usize) -> String {
    match lines(file) {
        Ok(l) => l[l.len().saturating_sub(max)..].join("\n"),
        Err(e) => e,
    }
}

fn latest_crash_report(dir: &Path) -> Option<PathBuf> {
    std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.to_string_lossy().ends_with(".txt"))
        .max_by_key(|p| p.metadata().and_then(|m| m.modified()).ok())
}

/// `showLaunchFailure`: the newest crash report, else this run's launcher log tail.
pub fn show_launch_failure(ui: &mut Ui, instance: &Instance, exit_code: i32, crashed_early: bool, run_log: Option<&Path>) {
    let env = &crate::app::app().env;
    let id = data::id_of(instance);
    let crash_dir = velo_core::instance::paths::game_dir(env, id).join("crash-reports");
    let mut folder = velo_core::instance::paths::logs_dir(env, id);
    let mut details = None;
    if let Some(latest) = latest_crash_report(&crash_dir) {
        details = Some(read_head(&latest, 80));
        folder = crash_dir;
    } else if let Some(log) = run_log.filter(|l| l.exists()) {
        details = Some(read_tail(log, 80));
    }
    let name = data::name_of(instance);
    let message = if crashed_early {
        format!("{name} crashed shortly after starting (exit code {exit_code}). This is usually an incompatibility between installed mods/shaders rather than a Velo Client bug - check the details below for the actual cause.")
    } else {
        format!("{name} exited unexpectedly with code {exit_code}.")
    };
    show(ui, "Minecraft exited unexpectedly", &message, details, Some(folder));
}
