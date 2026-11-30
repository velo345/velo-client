//! What can be done with a profile from anywhere (`LauncherApp.profileMenuItems`, `createNewProfile` and friends).
//! The profile dialogs (`InstanceEditDialog`, `InstanceSettingsDialog`, `ProfileCodeDialog`) are not ported yet.

use crate::app::{app, App};
use crate::{data, widgets};
use std::rc::Rc;
use velo_core::instance::{archive, store, Instance};
use velo_core::version::GameVersion;
use velo_ui::prelude::*;

/// `installModLoaderJars`: Velo's jars now, the Fabric API in the background.
pub fn install_mod_loader_jars(app: &Rc<App>, ui: &mut Ui, instance: &Instance) -> bool {
    let Ok(version) = GameVersion::by_id(data::version_of(instance)) else { return false };
    let mods = app.env.mods_dir(data::id_of(instance));
    let server = app.net.server();
    let env = app.env.clone();
    let name = data::name_of(instance).to_string();
    widgets::background(
        ui,
        move || {
            if let Err(e) = velo_system::game_jars::install_into(&env, server.as_ref(), &mods, &version) {
                velo_system::log::info(format!("Couldn't install the Velo jars: {e:#}"));
            }
            velo_core::mods::install_fabric_api(&env, &mods, &version).err().map(|e| e.to_string())
        },
        move |ui, failed| {
            if let Some(why) = failed {
                crate::app::app().show_placeholder_alert(
                    ui,
                    &format!("Couldn't install Fabric API for {name}"),
                    &format!("{why}\n\nIt will be installed automatically the next time you press Play."),
                );
            }
        },
    );
    true
}

/// A `TextInputDialog`: OK with a non-blank answer runs `done`.
fn ask_text(app: &Rc<App>, ui: &mut Ui, title: &str, header: &str, content: &str, value: &str, done: impl FnOnce(&mut Ui, String) + 'static) {
    let words = ui.label(content);
    let field = ui.text_field(value);
    ui.set_hgrow(field, Priority::Always);
    let row = ui.hbox(10.0, &[words, field]);
    ui.set_alignment(row, Pos::CenterLeft);
    let dialog = Dialog {
        alert_type: AlertType::Confirmation,
        title: title.into(),
        header_text: Some(header.into()),
        content: Some(row),
        buttons: vec![ButtonType::ok(), ButtonType::cancel()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |ui, result| {
        let text = ui.get_text(field).trim().to_string();
        if result.is_some_and(|b| b == ButtonType::ok()) && !text.is_empty() {
            done(ui, text);
        }
    });
    ui.show_dialog(app.shell().win, &handle);
    ui.request_focus(field);
}

pub fn duplicate(ui: &mut Ui, instance: Instance) {
    let app = app();
    let header = format!("Duplicate \"{}\"", data::name_of(&instance));
    let suggested = format!("{} (Copy)", data::name_of(&instance));
    ask_text(&app, ui, "Duplicate Profile", &header, "New profile name:", &suggested, move |ui, name| {
        let app = crate::app::app();
        if let Err(e) = store::duplicate(&app.env, &instance, &name) {
            app.show_placeholder_alert(ui, "Duplicate Profile", &e.to_string());
        }
        app.navigate(ui, "home");
    });
}

/// `safeFileName`.
fn safe_file_name(name: &str) -> String {
    let mut out = String::new();
    let mut replaced = false;
    for c in name.chars() {
        if c.is_ascii_alphanumeric() || "._-".contains(c) {
            out.push(c);
            replaced = false;
        } else if !replaced {
            out.push('-');
            replaced = true;
        }
    }
    out
}

pub fn export(ui: &mut Ui, instance: Instance) {
    let mut chooser = FileChooser::new(&format!("Export \"{}\"", data::name_of(&instance))).filter("Velo profile archive (*.zip)", &["*.zip"]);
    chooser.initial_file_name = Some(format!("{}.zip", safe_file_name(data::name_of(&instance))));
    ui.show_save_dialog(chooser, move |ui, target| {
        let Some(target) = target else { return };
        let env = crate::app::app().env.clone();
        let instance = instance.clone();
        widgets::background(
            ui,
            move || archive::export(&env, &instance, &target).err().map(|e| e.to_string()),
            |ui, failed| {
                if let Some(why) = failed {
                    crate::app::app().show_placeholder_alert(ui, "Export failed", &why);
                }
            },
        );
    });
}

pub fn import(ui: &mut Ui) {
    let chooser = FileChooser::new("Import Profile").filter("Profile/mods archive (*.zip)", &["*.zip"]);
    ui.show_open_dialog(chooser, |ui, source| {
        let Some(source) = source else { return };
        let file = source.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let name = if file.to_lowercase().ends_with(".zip") { file[..file.len() - 4].to_string() } else { file };
        let suggested = if name.trim().is_empty() { "Imported Profile".to_string() } else { name };
        let app = crate::app::app();
        ask_text(&app, ui, "Import Profile", "Name this imported profile", "Profile name:", &suggested, move |ui, name| {
            let env = crate::app::app().env.clone();
            let source = source.clone();
            widgets::background(
                ui,
                move || {
                    let fallback = velo_core::version::ALL[velo_core::version::ALL.len() - 1].id;
                    archive::import_from(&env, &source, &name, fallback).map_err(|e| e.to_string())
                },
                |ui, imported| {
                    let app = crate::app::app();
                    match imported {
                        Ok(imported) => {
                            if !install_mod_loader_jars(&app, ui, &imported) {
                                let why = format!(
                                    "\"{}\" isn't a supported Minecraft version, so Velo Client/Fabric API weren't installed automatically. Edit the profile to set a supported version and they'll install then.",
                                    data::version_of(&imported)
                                );
                                app.show_placeholder_alert(ui, "Imported with a warning", &why);
                            }
                            app.navigate(ui, "home");
                        }
                        Err(why) => app.show_placeholder_alert(ui, "Import failed", &why),
                    }
                },
            );
        });
    });
}

pub fn confirm_delete(ui: &mut Ui, instance: Instance) {
    let app = app();
    let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
    dialog.title = "Delete Profile".into();
    dialog.header_text = Some(format!("Delete \"{}\"?", data::name_of(&instance)));
    dialog.content_text = Some("This deletes its mods, saves, and config. This can't be undone.".into());
    ui.show_alert(app.shell().win, dialog, move |ui, result| {
        if result.is_some_and(|b| b == ButtonType::ok()) {
            let app = crate::app::app();
            if let Err(e) = store::delete(&app.env, &instance) {
                app.show_placeholder_alert(ui, "Delete Profile", &e.to_string());
            }
            app.select_first_target();
            app.navigate(ui, "home");
        }
    });
}

pub fn menu_items(instance: &Instance) -> Vec<MenuItem> {
    let later = |title: &str, page: &'static str| MenuItem::new(title).action(move |ui| crate::app::app().navigate(ui, page));
    let with = |title: &str, f: fn(&mut Ui, Instance)| {
        let instance = instance.clone();
        MenuItem::new(title).action(move |ui| f(ui, instance.clone()))
    };
    let mut delete = with("Delete profile", confirm_delete);
    delete.style_classes.push("menu-item-danger".into());
    vec![
        later("Rename & change icon", "edit-profile"),
        later("Memory & Java settings", "profile-memory"),
        MenuItem::separator(),
        with("Duplicate profile", duplicate),
        later("Share as code", "share-code"),
        with("Export as .zip", export),
        MenuItem::separator(),
        delete,
    ]
}
