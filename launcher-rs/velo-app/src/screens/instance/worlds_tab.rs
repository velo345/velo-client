//! `ui/WorldsTabView`: the profile's singleplayer worlds (open, delete) and importing a world folder or .zip.

use super::packs::text_color;
use crate::screens::kit;
use crate::{data, res, widgets};
use chrono::TimeZone;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::instance::Instance;
use velo_core::world::{importer, scanner, WorldInfo};
use velo_ui::prelude::*;

pub fn message_label(ui: &mut Ui, text: &str) -> NodeId {
    let l = ui.label(text);
    ui.set_text_fill(l, text_color());
    l
}

/// "Played 5 Mar 2026, 14:07" / "Never played".
fn played(at: i64) -> String {
    match chrono::Local.timestamp_millis_opt(at).single().filter(|_| at > 0) {
        Some(t) => format!("Played {}", t.format("%-d %b %Y, %H:%M")),
        None => "Never played".into(),
    }
}

pub fn world_icon(ui: &mut Ui, world: &WorldInfo) -> NodeId {
    let image = match &world.icon_file {
        Some(file) => res::file(file, 64.0, 64.0),
        None => res::resource("logo.png", 64.0, 64.0),
    };
    let icon = ui.image_view(image);
    ui.set_fit_width(icon, 64.0);
    ui.set_fit_height(icon, 64.0);
    ui.set_preserve_ratio(icon, true);
    let holder = ui.stack(&[icon]);
    ui.set_min_size(holder, 64.0, 64.0);
    ui.add_class(holder, "instance-icon-custom");
    holder
}

struct Tab {
    saves: PathBuf,
    list: NodeId,
    count: NodeId,
    search: NodeId,
    status: NodeId,
}

const CARD_MIN: f64 = 340.0;

fn refresh(ui: &mut Ui, tab: &Rc<Tab>) {
    let worlds = scanner::list(&tab.saves);
    let needle = ui.get_text(tab.search).trim().to_lowercase();
    ui.set_text(tab.count, &format!("{} {}", worlds.len(), if worlds.len() == 1 { "world" } else { "worlds" }));
    let shown: Vec<&WorldInfo> = worlds.iter().filter(|w| needle.is_empty() || w.level_name.to_lowercase().contains(&needle)).collect();
    if shown.is_empty() {
        let text = if worlds.is_empty() { "No worlds yet. Import one (or drop it here), or play this profile in singleplayer." } else { "Nothing with that name." };
        let none = widgets::label(ui, text, &["empty-state"]);
        ui.set_wrap_text(none, true);
        ui.rebuild(tab.list, &[none]);
        return;
    }
    let flow = super::packs::card_flow(ui, tab.list, CARD_MIN);
    ui.rebuild(tab.list, &[flow]);
    for world in shown {
        let card = card(ui, tab, world);
        ui.add(flow, card);
    }
}

fn run_import(ui: &mut Ui, tab: &Rc<Tab>, source: PathBuf) {
    let name = source.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    ui.set_text(tab.status, &format!("Importing {name}..."));
    let saves = tab.saves.clone();
    let tab = tab.clone();
    widgets::background(
        ui,
        move || match importer::import_world(&source, &saves) {
            Ok(name) => format!("Imported \"{name}\""),
            Err(e) => format!("Import failed: {e}"),
        },
        move |ui, message| {
            if ui.exists(tab.list) {
                ui.set_text(tab.status, &message);
                refresh(ui, &tab);
            }
        },
    );
}

fn open_saves(ui: &mut Ui, tab: &Tab, dir: &Path) {
    if let Err(e) = std::fs::create_dir_all(dir).and_then(|()| velo_system::open::open(&dir.to_string_lossy())) {
        ui.set_text(tab.status, &format!("Couldn't open the folder: {e}"));
    }
}

fn icon_action(ui: &mut Ui, icon: &str, tip: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 16.0, Rgba::web("#C9C6CE"));
    let button = ui.button("");
    ui.set_graphic(button, Some(glyph));
    ui.add_classes(button, &["icon-button", "icon-button-flat"]);
    widgets::tooltip(ui, button, tip);
    button
}

/// A world's name without Minecraft's colour codes ("\u{a7}6").
pub fn plain_name(name: &str) -> String {
    let mut chars = name.chars();
    let mut out = String::new();
    while let Some(c) = chars.next() {
        if c == '\u{a7}' {
            chars.next();
        } else {
            out.push(c);
        }
    }
    out
}

/// The game mode.
pub fn describe(world: &WorldInfo) -> String {
    format!("{}{}", world.gamemode.display_name(), if world.hardcore { " (Hardcore)" } else { "" })
}

fn card(ui: &mut Ui, tab: &Rc<Tab>, world: &WorldInfo) -> NodeId {
    let icon = world_icon(ui, world);
    let name = widgets::label(ui, &plain_name(&world.level_name), &["mod-card-title"]);
    ui.set_min_width(name, 0.0);
    ui.set_text_overrun(name, Overrun::Ellipsis);
    let mode = widgets::label(ui, &describe(world), &["mod-tag"]);
    ui.set_min_width(mode, USE_PREF_SIZE);
    let when = widgets::label(ui, &played(world.last_played_epoch_millis), &["mod-stat"]);
    ui.set_min_width(when, 0.0);
    ui.set_text_overrun(when, Overrun::Ellipsis);
    let meta = ui.hbox(8.0, &[mode]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let text = ui.vbox(5.0, &[name, meta, when]);
    ui.set_alignment(text, Pos::CenterLeft);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let open = icon_action(ui, "folder", "Open the world's folder");
    {
        let (tab, folder) = (tab.clone(), world.folder_name.clone());
        ui.on_action(open, move |ui, _| {
            let dir = tab.saves.join(&folder);
            if let Err(e) = velo_system::open::open(&dir.to_string_lossy()) {
                ui.set_text(tab.status, &format!("Couldn't open the folder: {e}"));
            }
        });
    }
    let delete = icon_action(ui, "trash", "Delete world");
    {
        let (tab, folder, level) = (tab.clone(), world.folder_name.clone(), world.level_name.clone());
        ui.on_action(delete, move |ui, _| {
            let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
            dialog.title = "Delete world?".into();
            dialog.header_text = Some(format!("Delete \"{level}\"?"));
            dialog.content_text = Some("The world is deleted from this profile for good. This can't be undone.".into());
            let (tab, folder, level) = (tab.clone(), folder.clone(), level.clone());
            ui.show_alert(crate::app::app().shell().win, dialog, move |ui, result| {
                if result.is_some_and(|b| b == ButtonType::ok()) {
                    match importer::delete_tree(&tab.saves.join(&folder)) {
                        Ok(()) => ui.set_text(tab.status, &format!("Deleted \"{level}\"")),
                        Err(e) => ui.set_text(tab.status, &format!("Couldn't delete it (is the game still running?): {e}")),
                    }
                    refresh(ui, &tab);
                }
            });
        });
    }
    let actions = ui.hbox(2.0, &[open, delete]);
    ui.set_alignment(actions, Pos::CenterRight);
    ui.set_min_width(actions, USE_PREF_SIZE);
    let card = ui.hbox(14.0, &[icon, text, actions]);
    ui.set_alignment(card, Pos::CenterLeft);
    ui.add_class(card, "mod-card");
    ui.set_style(card, "-fx-padding: 12;");
    card
}

pub fn build(ui: &mut Ui, instance: &Instance) -> NodeId {
    let saves = velo_core::instance::paths::saves_dir(&crate::app::app().env, data::id_of(instance));
    let status = widgets::label(ui, "", &["settings-row-hint"]);
    let list = ui.vbox(0.0, &[]);
    let count = widgets::label(ui, "", &["pack-count", "panel-title"]);
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Search worlds");
    ui.set_pref_width(search, 300.0);
    ui.set_min_width(search, 140.0);
    let tab = Rc::new(Tab { saves, list, count, search, status });
    {
        let tab = tab.clone();
        ui.listen(search, Prop::Text, move |ui, _| refresh(ui, &tab));
    }

    let import = widgets::button(ui, "+  Import world", &["glass-button"]);
    let items = {
        let (a, b) = (tab.clone(), tab.clone());
        vec![
            MenuItem::new("From a world folder...").action(move |ui| {
                let tab = a.clone();
                let chooser = FileChooser::new("Choose the world folder (the one with level.dat inside)");
                ui.show_directory_dialog(chooser, move |ui, picked| {
                    if let Some(p) = picked {
                        run_import(ui, &tab, p);
                    }
                });
            }),
            MenuItem::new("From a .zip file...").action(move |ui| {
                let tab = b.clone();
                let chooser = FileChooser::new("Choose a world .zip").filter("World zip", &["*.zip"]);
                ui.show_open_dialog(chooser, move |ui, picked| {
                    if let Some(p) = picked {
                        run_import(ui, &tab, p);
                    }
                });
            }),
        ]
    };
    ui.on_action(import, move |ui, _| {
        let b = ui.bounds_in_scene(import);
        if let Some(win) = ui.window_of(import) {
            ui.show_context_menu(win, &items, b.x, b.y + b.h + 4.0);
        }
    });
    let open_folder = widgets::button(ui, "Saves folder", &["glass-button"]);
    {
        let tab = tab.clone();
        ui.on_action(open_folder, move |ui, _| open_saves(ui, &tab, &tab.saves));
    }
    let spacer = widgets::hspacer(ui);
    let header = ui.hbox(8.0, &[count, spacer, search, open_folder, import]);
    ui.set_alignment(header, Pos::CenterLeft);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let root = ui.vbox(12.0, &[header, status, scroll]);
    ui.set_shown(status, false);
    ui.listen(status, Prop::Text, move |ui, s| {
        let any = !ui.get_text(s).is_empty();
        ui.set_shown(s, any);
    });
    // drag & drop a world folder or zip anywhere on the tab
    ui.on_drag_over(root, |_, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
        }
        e.consume();
    });
    {
        let tab = tab.clone();
        ui.on_drag_dropped(root, move |ui, e| {
            for file in e.files.clone() {
                run_import(ui, &tab, file);
            }
            let any = !e.files.is_empty();
            e.set_drop_completed(any);
            e.consume();
        });
    }
    refresh(ui, &tab);
    let _ = kit::inform as fn(&mut Ui, AlertType, &str, Option<&str>, &str);
    root
}
