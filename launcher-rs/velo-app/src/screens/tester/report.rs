//! `TesterWindow.reportPage` / `openReportDialog`: the report form - a test item's "broken" or a free bug report /
//! suggestion, with files (picked, dropped or pasted); the launcher, game and update logs always go with it.

use super::window::{self, game_log, launcher_log, muted, tail, title};
use crate::app::app;
use crate::widgets;
use serde_json::{json, Map, Value};
use std::cell::RefCell;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::sync::{Arc, Mutex};
use velo_ui::prelude::*;

/// What can be attached (the server takes the same list).
const ATTACHABLE: [&str; 19] =
    ["png", "jpg", "jpeg", "gif", "webp", "bmp", "mp4", "webm", "mov", "mkv", "txt", "log", "json", "zip", "csv", "md", "toml", "cfg", "properties"];

/// The areas a report can be about (YouTrack's Subsystem values).
const AREAS: [&str; 12] = [
    "Launcher",
    "Game",
    "Title Screen",
    "HUD & Modules",
    "Cosmetics",
    "Velo+",
    "Performance",
    "Clips & Rewind",
    "Friends & Party",
    "Store",
    "Velo World",
    "Installer & Updates",
];

fn size(f: &Path) -> String {
    match std::fs::metadata(f) {
        Ok(m) if m.len() > 1 << 20 => velo_core::files::java_fixed(m.len() as f64 / 1_048_576.0, 1) + " MB",
        Ok(m) => format!("{} KB", m.len() >> 10),
        Err(_) => String::new(),
    }
}

/// A modal-looking window around the form (Java: a window-modal Stage, 640 x 600).
pub fn open_dialog(ui: &mut Ui, item: &str, item_title: &str, on_sent: Option<Rc<dyn Fn(&mut Ui)>>) {
    let win: Rc<std::cell::Cell<Option<WindowId>>> = Rc::default();
    let closing = win.clone();
    let form = page(
        ui,
        Some((item, item_title)),
        Rc::new(move |ui| {
            if let Some(w) = closing.get() {
                ui.window_request(w, WindowRequest::Close);
            }
            if let Some(f) = &on_sent {
                f(ui);
            }
        }),
    );
    let root = ui.stack(&[form]);
    ui.set_style(root, &window::theme());
    ui.set_padding(root, (20.0, 22.0, 20.0, 22.0));
    ui.add_class(root, "root");
    let spec = WindowSpec { title: format!("Report: {item_title}"), width: 640.0, height: 600.0, ..Default::default() };
    win.set(Some(ui.create_window(spec, root)));
}

/// The report form: a test item's "broken" (`item` set) or a free bug report / suggestion.
pub fn page(ui: &mut Ui, item: Option<(&str, &str)>, on_sent: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let page = ui.vbox(12.0, &[]);
    let heading = title(ui, if item.is_none() { "Report a bug or an idea" } else { "What's broken?" });
    ui.add(page, heading);
    if let Some((_, item_title)) = item {
        let m = muted(ui, item_title);
        ui.add(page, m);
    }
    let kind = Rc::new(RefCell::new(if item.is_none() { "bug" } else { "broken" }.to_string()));
    if item.is_none() {
        let bug = window::button(ui, "Bug", true);
        let idea = window::button(ui, "Suggestion", false);
        for (b, other, value) in [(bug, idea, "bug"), (idea, bug, "suggestion")] {
            let kind = kind.clone();
            ui.on_action(b, move |ui, _| {
                *kind.borrow_mut() = value.into();
                ui.set_classes(b, &["button", "primary-button"]);
                ui.set_classes(other, &["button", "ghost-button"]);
            });
        }
        let row = ui.hbox(8.0, &[bug, idea]);
        ui.add(page, row);
    }
    let area = ui.combo_box(&AREAS);
    ui.set_combo_prompt(area, "Where? (optional)");
    ui.set_pref_width(area, 230.0);
    let title_field = ui.text_field(&item.map_or(String::new(), |(_, t)| format!("{t} doesn't work")));
    ui.set_prompt_text(title_field, "Short title");
    let text = ui.text_area("");
    ui.set_prompt_text(text, "What happened? What did you expect? How can we make it happen again?");
    ui.set_wrap_text(text, true);
    ui.set_pref_row_count(text, 8);
    ui.set_vgrow(text, Priority::Always);

    let files: Rc<RefCell<Vec<PathBuf>>> = Rc::default();
    let chips = ui.flow(6.0, 6.0, &[]);
    ui.set_alignment(chips, Pos::Center);
    let redraw_chips: Rc<RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    {
        let (files, slot) = (files.clone(), redraw_chips.clone());
        *redraw_chips.borrow_mut() = Some(Rc::new(move |ui: &mut Ui| {
            let mut nodes = Vec::new();
            for f in files.borrow().clone() {
                let name = f.file_name().unwrap_or_default().to_string_lossy().into_owned();
                let chip = ui.button(&format!("{name}   {}   \u{2715}", size(&f)));
                ui.set_classes(chip, &["button", "tw-file-chip"]);
                let (files, slot) = (files.clone(), slot.clone());
                ui.on_action(chip, move |ui, _| {
                    files.borrow_mut().retain(|x| *x != f);
                    let again = slot.borrow().clone();
                    if let Some(again) = again {
                        again(ui);
                    }
                });
                nodes.push(chip);
            }
            ui.rebuild(chips, &nodes);
        }));
    }
    let chips_changed = {
        let slot = redraw_chips.clone();
        move |ui: &mut Ui| {
            let again = slot.borrow().clone();
            if let Some(again) = again {
                again(ui);
            }
        }
    };

    let add = window::button(ui, "Browse files...", false);
    {
        let (files, changed) = (files.clone(), chips_changed.clone());
        ui.on_action(add, move |ui, _| {
            let all: Vec<String> = ATTACHABLE.iter().map(|x| format!("*.{x}")).collect();
            let mut chooser = FileChooser::new("Screenshots, clips or log files");
            chooser.filters.push(("Pictures, videos, logs and text".into(), all));
            chooser.filters.push((
                "Pictures and videos".into(),
                ["*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp", "*.mp4", "*.webm", "*.mov", "*.mkv"].map(String::from).to_vec(),
            ));
            chooser.filters.push((
                "Logs and text".into(),
                ["*.txt", "*.log", "*.json", "*.csv", "*.md", "*.toml", "*.cfg", "*.properties", "*.zip"].map(String::from).to_vec(),
            ));
            let (files, changed) = (files.clone(), changed.clone());
            ui.show_open_multiple_dialog(chooser, move |ui, picked| {
                if picked.is_empty() {
                    return;
                }
                for f in &picked {
                    if files.borrow().len() < 10 {
                        files.borrow_mut().push(f.clone());
                    }
                }
                velo_core::log::info(format!("[tester] report: {} file(s) added", picked.len()));
                changed(ui);
            });
        });
    }
    let paste = window::button(ui, "Paste screenshot", false);
    {
        let (files, changed) = (files.clone(), chips_changed.clone());
        ui.on_action(paste, move |ui, _| {
            if let Some(file) = paste_image(ui) {
                files.borrow_mut().push(file);
                changed(ui);
            }
        });
    }
    let status = ui.label("Logs are attached automatically");
    ui.set_style(status, "-fx-text-fill: -velo-text-3; -fx-font-size: 12px;");
    ui.set_wrap_text(status, true);
    let send = window::button(ui, "Send report", true);
    {
        let (files, kind) = (files.clone(), kind.clone());
        let item = item.map(|(i, t)| (i.to_string(), t.to_string()));
        let changed = chips_changed.clone();
        ui.on_action(send, move |ui, _| {
            let body = ui.get_text(text);
            if body.trim().is_empty() && files.borrow().is_empty() {
                ui.set_text(status, "Write a few words (or add a screenshot) first.");
                return;
            }
            ui.set_disable(send, true);
            ui.set_text(status, "Sending...");
            let env = &app().env;
            let mut report = Map::new();
            report.insert("version".into(), json!(crate::VERSION));
            report.insert("type".into(), json!(kind.borrow().clone()));
            if let Some((id, _)) = &item {
                report.insert("item".into(), json!(id));
            }
            report.insert("title".into(), json!(ui.get_text(title_field).trim()));
            report.insert("text".into(), json!(body.trim()));
            report.insert("os".into(), json!(crate::screens::bug_report::os_line()));
            if let Some(a) = ui.combo_value(area) {
                report.insert("area".into(), json!(&*a));
            }
            if let Some(minecraft) = window::last_minecraft() {
                report.insert("minecraft".into(), json!(minecraft));
            }
            let attachments = files.borrow().clone();
            velo_core::log::info(format!(
                "[tester] sending {} report{} with {} file(s)",
                kind.borrow(),
                item.as_ref().map_or(String::new(), |(i, _)| format!(" for {i}")),
                attachments.len()
            ));
            let update_log = app().updater.log_file();
            let _ = env;
            let tester = app().net.tester.clone();
            let handle = Arc::new(Mutex::new(ui.handle()));
            let (files, changed) = (files.clone(), changed.clone());
            let say = handle.clone();
            let on_sent = on_sent.clone();
            widgets::background(
                ui,
                move || -> Result<String, String> {
                    let redact = velo_system::update_reports::redact_secrets;
                    report.insert("launcherLog".into(), json!(redact(&tail(Some(&launcher_log())))));
                    report.insert("gameLog".into(), json!(redact(&tail(game_log().as_deref()))));
                    report.insert("updateLog".into(), json!(redact(&tail(Some(&update_log)))));
                    let id = tester.report(&Value::Object(report)).map_err(|e| e.message)?;
                    for (k, f) in attachments.iter().enumerate() {
                        let message = format!("Uploading file {} of {}...", k + 1, attachments.len());
                        say.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                            if ui.exists(status) {
                                ui.set_text(status, &message);
                            }
                        });
                        tester.attach(&id, f).map_err(|e| e.message)?;
                    }
                    velo_core::log::info(format!("[tester] report {id} sent"));
                    Ok(id)
                },
                move |ui, result| {
                    if !ui.exists(status) {
                        return;
                    }
                    match result {
                        Ok(id) => {
                            ui.set_text(status, &format!("Sent - thank you! (report {id})"));
                            ui.clear_text(text);
                            files.borrow_mut().clear();
                            changed(ui);
                            ui.set_disable(send, false);
                            on_sent(ui);
                        }
                        Err(message) => {
                            velo_core::log::warn(format!("[tester] report failed: {message}"));
                            ui.set_text(status, &format!("Couldn't send it: {message}"));
                            ui.set_disable(send, false);
                        }
                    }
                },
            );
            let _ = handle;
        });
    }
    let clips = window::button(ui, "Add a Velo clip...", false);
    {
        let (files, changed) = (files.clone(), chips_changed.clone());
        ui.on_action(clips, move |ui, _| {
            let mut chooser = FileChooser::new("Your Velo clips");
            if let Some(dir) = window::clips_folder() {
                chooser = chooser.initial_directory(dir);
            }
            chooser.filters.push(("Clips and screenshots".into(), ["*.mp4", "*.webm", "*.png", "*.jpg"].map(String::from).to_vec()));
            let (files, changed) = (files.clone(), changed.clone());
            ui.show_open_multiple_dialog(chooser, move |ui, picked| {
                for f in &picked {
                    if files.borrow().len() < 10 {
                        files.borrow_mut().push(f.clone());
                    }
                }
                changed(ui);
            });
        });
    }
    // drop zone: drag screenshots, clips, logs or text files in (the whole page takes drops too)
    let drop_title = widgets::label(ui, "Drop screenshots, clips or logs", &["tw-drop-title"]);
    let drop_sub = widgets::label(ui, "", &["tw-drop-sub"]);
    ui.set_managed(drop_sub, false);
    ui.set_visible(drop_sub, false);
    let file_buttons = ui.hbox(8.0, &[add, clips, paste]);
    ui.set_alignment(file_buttons, Pos::Center);
    let drop = ui.vbox(6.0, &[drop_title, drop_sub, file_buttons, chips]);
    ui.set_alignment(drop, Pos::Center);
    ui.add_class(drop, "tw-drop");
    ui.on_drag_over(page, move |ui, e| {
        if !e.files.is_empty() {
            e.accepted.set(true);
            if !ui.has_class(drop, "tw-drop-hover") {
                ui.add_class(drop, "tw-drop-hover");
            }
        }
        e.consume();
    });
    ui.on_drag_exited(page, move |ui, _| ui.remove_class(drop, "tw-drop-hover"));
    {
        let (files, changed) = (files.clone(), chips_changed.clone());
        ui.on_drag_dropped(page, move |ui, e| {
            let ok = !e.files.is_empty();
            let mut skipped = 0;
            for f in &e.files {
                let name = f.file_name().unwrap_or_default().to_string_lossy().to_lowercase();
                let allowed = f.is_file()
                    && name.rfind('.').is_some_and(|dot| dot > 0 && ATTACHABLE.contains(&&name[dot + 1..]))
                    && std::fs::metadata(f).is_ok_and(|m| m.len() <= 200 * 1024 * 1024);
                if allowed && files.borrow().len() < 10 && !files.borrow().contains(f) {
                    files.borrow_mut().push(f.clone());
                } else if !allowed {
                    skipped += 1;
                }
            }
            if ok {
                let note = if skipped > 0 { format!(", {skipped} not allowed") } else { String::new() };
                velo_core::log::info(format!("[tester] report: {} file(s) dropped{note}", e.files.len()));
                changed(ui);
                if skipped > 0 {
                    ui.set_managed(drop_sub, true);
                    ui.set_visible(drop_sub, true);
                    let what = if skipped == 1 { "file wasn't added" } else { "files weren't added" };
                    ui.set_text(drop_sub, &format!("{skipped} {what} (type not allowed or over 200 MB)"));
                }
            }
            ui.remove_class(drop, "tw-drop-hover");
            e.completed.set(ok);
            e.consume();
        });
    }
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    let bottom = ui.hbox(10.0, &[status, grow, send]);
    ui.set_hgrow(status, Priority::Sometimes);
    ui.set_alignment(bottom, Pos::CenterLeft);
    let top = ui.hbox(8.0, &[title_field, area]);
    ui.set_hgrow(title_field, Priority::Always);
    ui.add_all(page, &[top, text, drop, bottom]);
    page
}

/// A picture from the clipboard as a PNG in the temp folder, or None.
fn paste_image(ui: &mut Ui) -> Option<PathBuf> {
    let image = ui.clipboard_image()?;
    let png = image.encode_png()?;
    let stamp = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_nanos());
    let file = std::env::temp_dir().join(format!("velo-screenshot-{stamp}.png"));
    std::fs::write(&file, png).ok()?;
    velo_core::log::info(format!("[tester] report: screenshot pasted ({}x{})", image.width() as i64, image.height() as i64));
    Some(file)
}
