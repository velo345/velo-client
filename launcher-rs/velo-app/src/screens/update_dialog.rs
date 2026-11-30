//! `ui/RepairDialog` and `ui/UpdateDialog`: reinstalling the current build, and the update with its notes and progress.

use crate::widgets;
use std::sync::{Arc, Mutex};
use velo_system::update_flow::{self, Outcome};
use velo_system::update_service::{Release, Transfer, Updater};
use velo_ui::prelude::*;

/// The UI side of a worker's status and progress.
fn reporters(ui: &mut Ui, status: NodeId, detail: NodeId, progress: NodeId) -> (impl Fn(&str) + Send, impl Fn(&Transfer) + Send) {
    let a = Mutex::new(ui.handle());
    let b = Mutex::new(ui.handle());
    (
        move |text: &str| {
            let text = text.to_string();
            a.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_text(status, &text));
        },
        move |t: &Transfer| {
            let t = t.clone();
            b.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                if ui.exists(progress) {
                    ui.set_progress(progress, t.fraction());
                    ui.set_text(detail, &update_flow::describe(&t));
                }
            });
        },
    )
}

fn open_log_button(ui: &mut Ui, text: &str, status: NodeId, updater: &Arc<Updater>) -> NodeId {
    let open = ui.button(text);
    ui.set_shown(open, false);
    let updater = updater.clone();
    ui.on_action(open, move |ui, _| {
        let file = updater.log_file();
        match file.parent().map(|d| std::fs::create_dir_all(d).map(|()| d.to_path_buf())) {
            Some(Ok(dir)) => widgets::open_external(&dir.to_string_lossy()),
            _ => ui.set_text(status, &format!("The log is at {}", file.display())),
        }
    });
    open
}

/// The launcher quits once the installer took over.
fn quit_soon(ui: &mut Ui) {
    widgets::later(ui, 800.0, |ui| ui.exit());
}

/// `RepairDialog.show`.
pub fn repair(ui: &mut Ui) {
    let updater = crate::app::app().updater.clone();
    let summary = ui.label(
        "Puts the current Velo mod back into every profile, clears Fabric's cache (it rebuilds itself on the next start) and downloads the current mod build again. Your worlds, settings and other mods aren't touched.\n\n\"Repair everything\" also reinstalls the launcher - it closes and starts again by itself.",
    );
    ui.set_wrap_text(summary, true);
    ui.set_pref_width(summary, 460.0);
    let status = ui.label("");
    ui.set_wrap_text(status, true);
    let detail = widgets::label(ui, "", &["version-tag"]);
    let progress = ui.progress_bar(-1.0);
    ui.set_max_width(progress, MAX);
    ui.set_shown(progress, false);
    let open_log = open_log_button(ui, "Open the log", status, &updater);
    let body = ui.vbox(10.0, &[summary, progress, detail, status, open_log]);
    ui.set_padding(body, (4.0, 0.0, 0.0, 0.0));
    let mods_type = ButtonType::new("Repair mods", 'U');
    let all_type = ButtonType::new("Repair everything", 'O');
    let close_type = ButtonType::new("Close", 'C');
    let dialog = Dialog {
        title: "Repair Velo Client".into(),
        header_text: Some("Repair Velo Client".into()),
        content: Some(body),
        buttons: vec![mods_type.clone(), all_type.clone(), close_type.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let (Some(mods), Some(all), Some(close)) = (handle.button(&mods_type), handle.button(&all_type), handle.button(&close_type)) else { return };
    {
        // the repair buttons keep the dialog open
        let close_type = close_type.clone();
        handle.set_button_filter(move |_, kind| *kind == close_type);
    }
    for (button, launcher_too) in [(mods, false), (all, true)] {
        let updater = updater.clone();
        ui.on_action(button, move |ui, _| {
            for b in [mods, all, close] {
                ui.set_disable(b, true);
            }
            ui.set_shown(progress, true);
            ui.set_progress(progress, -1.0);
            ui.set_shown(open_log, false);
            let (say, track) = reporters(ui, status, detail, progress);
            let updater = updater.clone();
            widgets::background(
                ui,
                move || updater.repair(launcher_too, &say, &track).map_err(|e| e.to_string()),
                move |ui, result| match result {
                    Ok(true) => quit_soon(ui),
                    Ok(false) => {
                        ui.set_shown(progress, false);
                        ui.set_text(detail, "");
                        ui.set_disable(close, false);
                        ui.set_shown(open_log, true);
                    }
                    Err(e) => {
                        velo_system::log::info(format!("Repair failed: {e}"));
                        ui.set_shown(progress, false);
                        ui.set_text(status, &format!("Repair failed: {e}"));
                        for b in [mods, all, close] {
                            ui.set_disable(b, false);
                        }
                        ui.set_shown(open_log, true);
                    }
                },
            );
        });
    }
    ui.show_dialog(crate::app::app().shell().win, &handle);
}

/// `UpdateDialog.show(owner, release, required)`: `required` says the update is needed to keep playing.
pub fn show(ui: &mut Ui, release: Release, required: Option<String>) {
    let app = crate::app::app();
    let updater = app.updater.clone();
    let launcher = release.launcher_newer && release.installer.is_some();
    let mut header = if launcher {
        format!("Velo Client {} is available", release.version)
    } else {
        format!("New Velo Client mod build ({})", release.version)
    };
    if !launcher && !release.launcher_newer && !updater.packaged() && velo_system::update_service::compare(&release.version, &app.env.app_version).is_gt() {
        // started from the source tree: there is no installed launcher to replace
        header = format!("Velo Client {} is out", release.version);
    }
    let mut summary_text = if launcher {
        format!("You have {}. Updating downloads the new launcher and mod, then restarts the launcher.", app.env.app_version)
    } else {
        let versions: Vec<&str> = release.mod_assets.iter().map(|(k, _)| k.as_str()).filter(|k| !k.ends_with("-addons")).collect();
        format!("Updated mod jars for {}. They're used from your next game launch - no restart needed.", versions.join(", "))
    };
    if let Some(required) = &required {
        header = format!("Update required: Velo Client {}", release.version);
        let why = if required.trim().is_empty() { ".".to_string() } else { format!(" - {required}") };
        summary_text = format!("This update is needed to keep playing{why}\n{summary_text}");
    }
    let summary = ui.label(&summary_text);
    ui.set_wrap_text(summary, true);
    let notes = ui.text_area(if release.notes.trim().is_empty() { "No release notes." } else { &release.notes });
    ui.set_editable(notes, false);
    ui.set_wrap_text(notes, true);
    ui.set_pref_row_count(notes, 14);
    ui.set_pref_column_count(notes, 56);
    let status = ui.label("");
    ui.set_wrap_text(status, true);
    let detail = widgets::label(ui, "", &["version-tag"]);
    let open_log = open_log_button(ui, "Open the update log", status, &updater);
    let progress = ui.progress_bar(-1.0);
    ui.set_max_width(progress, MAX);
    ui.set_shown(progress, false);
    let body = ui.vbox(10.0, &[summary, notes, progress, detail, status, open_log]);
    ui.set_padding(body, (4.0, 0.0, 0.0, 0.0));
    let update_type = ButtonType::new(if launcher { "Update & restart" } else { "Update" }, 'O');
    let later_type = ButtonType::new("Later", 'C');
    let dialog = Dialog {
        title: "Update Velo Client".into(),
        header_text: Some(header),
        content: Some(body),
        buttons: vec![update_type.clone(), later_type.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let (Some(update), Some(later)) = (handle.button(&update_type), handle.button(&later_type)) else { return };
    {
        let later_type = later_type.clone();
        handle.set_button_filter(move |_, kind| *kind == later_type);
    }
    ui.on_action(update, move |ui, _| {
        if launcher && !velo_system::running::running().is_empty() {
            ui.set_text(status, "Close your running game first - the installer replaces files it may still use.");
            return;
        }
        ui.set_disable(update, true);
        ui.set_disable(later, true);
        ui.set_shown(progress, true);
        ui.set_shown(open_log, false);
        let (say, track) = reporters(ui, status, detail, progress);
        let (updater, release) = (updater.clone(), release.clone());
        widgets::background(
            ui,
            move || update_flow::run_update(&updater, &release, &say, &track).map_err(|e| e.to_string()),
            move |ui, result| match result {
                Ok(Outcome::Quit { status: line }) => {
                    if let Some(line) = line {
                        ui.set_text(status, &line);
                    }
                    quit_soon(ui);
                }
                Ok(Outcome::Done { status: line }) => {
                    ui.set_shown(progress, false);
                    ui.set_text(status, &line);
                    ui.set_text(later, "Close");
                    ui.set_disable(later, false);
                }
                Err(e) => {
                    velo_system::log::info(format!("Update failed: {e}"));
                    ui.set_shown(progress, false);
                    ui.set_text(detail, "");
                    ui.set_text(status, &format!("Update failed: {e}\nPressing Update again continues where the download stopped."));
                    ui.set_shown(open_log, true);
                    ui.set_text(update, "Try again");
                    ui.set_disable(update, false);
                    ui.set_disable(later, false);
                }
            },
        );
    });
    ui.show_dialog(app.shell().win, &handle);
}
