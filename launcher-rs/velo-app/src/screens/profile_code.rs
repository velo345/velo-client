//! `ui/ProfileCodeDialog`: sharing a profile as a VELO-... code, and adding one from a code.

use crate::{data, widgets};
use serde_json::Value;
use std::rc::Rc;
use velo_core::data::profile_share;
use velo_core::instance::Instance;
use velo_ui::prelude::*;

pub fn show_share(ui: &mut Ui, instance: Instance) {
    let title = widgets::label(ui, &format!("Share \"{}\"", data::name_of(&instance)), &["error-dialog-title"]);
    let sub = widgets::label(ui, "Friends type the code in Library \u{2192} Import \u{2192} From a code and get the same mods, packs and shaders.", &["t-muted"]);
    ui.set_wrap_text(sub, true);
    let settings = ui.check_box("Include my settings and keybinds");
    ui.set_selected(settings, true);
    let make = widgets::button(ui, "Make code", &["primary-button"]);
    let code = widgets::label(ui, "", &["share-code"]);
    ui.set_shown(code, false);
    let note = widgets::label(ui, "", &["t-muted"]);
    ui.set_wrap_text(note, true);
    let copy = ui.button("Copy");
    ui.set_shown(copy, false);
    ui.on_action(make, move |ui, _| {
        ui.set_disable(make, true);
        ui.set_text(make, "Making...");
        let env = crate::app::app().env.clone();
        let instance = instance.clone();
        let with_settings = ui.is_selected(settings);
        widgets::background(ui, move || profile_share::share(&env, &instance, with_settings).map_err(|e| e.to_string()), move |ui, result| {
            if !ui.exists(make) {
                return;
            }
            let shared = match result {
                Ok(s) => s,
                Err(e) => {
                    ui.set_disable(make, false);
                    ui.set_text(make, "Make code");
                    ui.set_text(note, &format!("Couldn't make a code: {e}"));
                    return;
                }
            };
            ui.set_shown(make, false);
            ui.set_disable(settings, true);
            ui.set_text(code, &shared.code);
            ui.set_shown(code, true);
            ui.set_shown(copy, true);
            let copied = crate::screens::store::web_code::copy(ui, &shared.code);
            ui.set_text(copy, if copied { "Copied" } else { "Copy" });
            let value = shared.code.clone();
            ui.on_action(copy, move |ui, _| {
                let ok = crate::screens::store::web_code::copy(ui, &value);
                ui.set_text(copy, if ok { "Copied" } else { "Copy failed" });
            });
            let skipped = match shared.skipped {
                0 => String::new(),
                1 => "1 file isn't on Modrinth, so it's not in the code. ".to_string(),
                n => format!("{n} files aren't on Modrinth, so they're not in the code. "),
            };
            ui.set_text(note, &format!("{skipped}The code works for 180 days."));
            if !crate::app::app().tour {
                ui.set_scale(code, 0.6);
                let pop = ui.scale_transition(380.0, code, (None, None), (Some(1.0), Some(1.0)));
                ui.set_interpolator(pop, velo_ui::ui_motion::back_out());
                ui.play(pop);
            }
        });
    });
    let code_row = ui.hbox(12.0, &[code, copy]);
    ui.set_alignment(code_row, Pos::CenterLeft);
    let root = ui.vbox(12.0, &[title, sub, settings, make, code_row, note]);
    ui.set_padding(root, 6.0);
    ui.set_pref_width(root, 460.0);
    let dialog = Dialog { title: "Share profile".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    ui.show_dialog(crate::app::app().shell().win, &handle);
}

type Created = Rc<dyn Fn(&mut Ui, Instance)>;

/// `showJoin(stage, onCreated)`.
pub fn show_join(ui: &mut Ui, on_created: Created) {
    let title = widgets::label(ui, "Add a profile from a code", &["error-dialog-title"]);
    let field = ui.text_field("");
    ui.set_prompt_text(field, "VELO-7XK2Q9");
    ui.add_class(field, "share-code-field");
    let look = widgets::button(ui, "Look up", &["primary-button"]);
    let row = ui.hbox(8.0, &[field, look]);
    ui.set_hgrow(field, Priority::Always);
    let preview = ui.vbox(6.0, &[]);
    let status = widgets::label(ui, "", &["t-muted"]);
    ui.set_wrap_text(status, true);
    let root = ui.vbox(12.0, &[title, row, preview, status]);
    ui.set_padding(root, 6.0);
    ui.set_pref_width(root, 480.0);
    let dialog = Dialog { title: "Add a profile from a code".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    let h = handle.clone();
    ui.on_action(look, move |ui, _| {
        ui.set_disable(look, true);
        ui.set_text(status, "Looking it up...");
        ui.rebuild(preview, &[]);
        let env = crate::app::app().env.clone();
        let code = ui.get_text(field);
        let (h, on_created) = (h.clone(), on_created.clone());
        widgets::background(ui, move || profile_share::fetch(&env, &code).map_err(|e| e.to_string()), move |ui, result| {
            if !ui.exists(look) {
                return;
            }
            ui.set_disable(look, false);
            match result {
                Err(e) => ui.set_text(status, &e),
                Ok(shared) => {
                    ui.set_text(status, "");
                    show_preview(ui, h, preview, status, shared, on_created);
                }
            }
        });
    });
    ui.on_action(field, move |ui, _| ui.fire(look));
    ui.show_dialog(crate::app::app().shell().win, &handle);
    ui.request_focus(field);
}

fn size(v: &Value, key: &str) -> usize {
    v.get(key).and_then(Value::as_array).map_or(0, Vec::len)
}

fn show_preview(ui: &mut Ui, dialog: DialogHandle, preview: NodeId, status: NodeId, shared: Value, on_created: Created) {
    let s = |k: &str| shared.get(k).and_then(Value::as_str).unwrap_or("").to_string();
    let (mods, packs, shaders) = (size(&shared, "mods"), size(&shared, "resourcepacks"), size(&shared, "shaders"));
    let name = widgets::label(ui, &s("name"), &["share-preview-name"]);
    let mut meta = format!("Minecraft {}  \u{b7}  {mods} mods", s("minecraft"));
    if packs > 0 {
        meta.push_str(&format!(", {packs} packs"));
    }
    if shaders > 0 {
        meta.push_str(&format!(", {shaders} shaders"));
    }
    if shared.get("options").is_some() {
        meta.push_str("  \u{b7}  with settings");
    }
    if shared.get("by").is_some() {
        meta.push_str(&format!("  \u{b7}  by {}", s("by")));
    }
    let meta = widgets::label(ui, &meta, &["t-muted"]);
    let new_name = ui.text_field(&s("name"));
    let add = widgets::button(ui, "Add profile", &["primary-button"]);
    let bar = ui.progress_bar(0.0);
    ui.set_max_width(bar, MAX);
    ui.set_shown(bar, false);
    let actions = ui.hbox(8.0, &[new_name, add]);
    ui.set_hgrow(new_name, Priority::Always);
    let card = ui.vbox(6.0, &[name, meta, actions, bar]);
    ui.add_class(card, "share-preview");
    ui.rebuild(preview, &[card]);
    crate::shell::motion::popover(ui, card);
    ui.on_action(add, move |ui, _| {
        ui.set_disable(add, true);
        ui.set_disable(new_name, true);
        ui.set_shown(bar, true);
        let typed = ui.get_text(new_name);
        let chosen = if typed.trim().is_empty() { shared.get("name").and_then(Value::as_str).unwrap_or("").to_string() } else { typed.trim().to_string() };
        let env = crate::app::app().env.clone();
        let shared = shared.clone();
        let handle = std::sync::Mutex::new(ui.handle());
        let (dialog, on_created) = (dialog.clone(), on_created.clone());
        widgets::background(
            ui,
            move || {
                let progress = |text: String, fraction: f64| {
                    handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                        if ui.exists(status) {
                            ui.set_text(status, &text);
                            ui.set_progress(bar, fraction);
                        }
                    });
                };
                profile_share::install(&env, &shared, &chosen, &progress).map_err(|e| e.to_string())
            },
            move |ui, result| match result {
                Err(e) => {
                    if ui.exists(add) {
                        ui.set_disable(add, false);
                        ui.set_text(status, &format!("Couldn't add it: {e}"));
                    }
                }
                Ok(instance) => {
                    dialog.close(ui);
                    let content = crate::app::app().content();
                    crate::shell::toasts::show(ui, content, "check", "#7dd3a0", &format!("\"{}\" added", data::name_of(&instance)));
                    on_created(ui, instance);
                }
            },
        );
    });
}

/// "Import > From a profile code": the new profile opens.
pub fn join_and_open(ui: &mut Ui) {
    show_join(ui, Rc::new(|ui, instance| crate::screens::instance::show(&crate::app::app(), ui, &instance)));
}
