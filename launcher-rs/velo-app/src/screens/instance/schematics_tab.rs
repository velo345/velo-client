//! The profile's schematics as picture cards, in three places: the files in this profile (Velo, Litematica, WorldEdit),
//! what players shared on Velo, and PhantomMarket's catalogue.

use super::install::{self, InstallPlan, Refresh};
use super::packs::{card_flow, format_count, grid_view, set_grid_view};
use super::schem_preview;
use crate::screens::kit;
use crate::screens::parts::{self, Kind as Button};
use crate::{data, widgets};
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::data::installed_assets::{self, Kind};
use velo_core::instance::{paths, Instance};
use velo_core::modrinth;
use velo_core::schematic::{self, SearchHit, Shared};
use velo_system::server::Server;
use velo_ui::prelude::*;

const CARD_MIN: f64 = 250.0;
const PICTURE: f64 = 150.0;
const LITEMATICA: &str = "bEpr0Arc";

#[derive(Clone, Copy, PartialEq)]
enum View {
    Mine,
    Community,
    Market,
}

struct Tab {
    instance: Instance,
    host: NodeId,
    view: Cell<View>,
    /// the cards of the open view
    list: NodeId,
    note: NodeId,
    search: NodeId,
    generation: Cell<u64>,
}

thread_local! {
    /// Drawn pictures by file and date: drawing a big build again on every visit would be waste.
    static PICTURES: RefCell<HashMap<(PathBuf, u64), Option<Image>>> = RefCell::default();
}

fn folders(instance: &Instance) -> [(PathBuf, &'static str, &'static str); 3] {
    let env = &crate::app::app().env;
    let id = data::id_of(instance);
    let litematica = paths::schematics_litematica_dir(env, id);
    [
        (litematica.join("velo"), ".veloschem", "Velo"),
        (litematica, ".litematic", "Litematica"),
        (paths::schematics_world_edit_dir(env, id), ".schem", "WorldEdit"),
    ]
}

/// Every schematic in the profile, newest first.
fn files(instance: &Instance) -> Vec<(PathBuf, &'static str)> {
    let mut found: Vec<(PathBuf, &'static str, std::time::SystemTime)> = Vec::new();
    for (folder, extension, kind) in folders(instance) {
        let Ok(dir) = std::fs::read_dir(folder) else { continue };
        for entry in dir.flatten() {
            let path = entry.path();
            if path.is_file() && entry.file_name().to_string_lossy().to_lowercase().ends_with(extension) {
                let when = entry.metadata().and_then(|m| m.modified()).unwrap_or(std::time::UNIX_EPOCH);
                found.push((path, kind, when));
            }
        }
    }
    found.sort_by(|a, b| b.2.cmp(&a.2));
    found.into_iter().map(|(p, k, _)| (p, k)).collect()
}

/// How many the tab's "My schematics" lists.
pub fn count(instance: &Instance) -> usize {
    files(instance).len()
}

fn size_of(file: &Path) -> String {
    let bytes = std::fs::metadata(file).map_or(0, |m| m.len());
    if bytes >= 1024 * 1024 {
        format!("{} MB", velo_core::files::java_fixed(bytes as f64 / (1024.0 * 1024.0), 1))
    } else {
        format!("{} KB", velo_core::files::java_fixed((bytes as f64 / 1024.0).max(1.0), 0))
    }
}

/// Empties the list and gives what the entries go into: columns of cards, or rows.
fn entries(ui: &mut Ui, tab: &Tab) -> NodeId {
    let holder = if grid_view() { card_flow(ui, tab.list, CARD_MIN) } else { ui.vbox(6.0, &[]) };
    ui.rebuild(tab.list, &[holder]);
    holder
}

/// A card or a row (the list view): the picture, the name, one line under it, and its buttons. Returns it and the
/// picture's view.
fn tile(ui: &mut Ui, title: &str, line: &str, actions: &[NodeId]) -> (NodeId, NodeId) {
    let grid = grid_view();
    let picture = ui.image_view(None);
    ui.set_preserve_ratio(picture, true);
    ui.set_fit_height(picture, if grid { PICTURE - 10.0 } else { 42.0 });
    ui.set_fit_width(picture, if grid { CARD_MIN - 30.0 } else { 54.0 });
    let glyph = icons::icon(ui, "cube", if grid { 34.0 } else { 20.0 }, Rgba::web("#5d5963"));
    let frame = ui.stack(&[glyph, picture]);
    ui.add_class(frame, "schem-picture");
    let height = if grid { PICTURE } else { 48.0 };
    ui.set_min_height(frame, height);
    ui.set_pref_height(frame, height);
    ui.set_max_height(frame, height);
    if !grid {
        ui.set_min_width(frame, 62.0);
        ui.set_pref_width(frame, 62.0);
    }
    let name = widgets::label(ui, title, &["mod-card-title"]);
    ui.set_min_width(name, 0.0);
    ui.set_text_overrun(name, Overrun::Ellipsis);
    let under = widgets::label(ui, line, &["mod-stat"]);
    ui.set_min_width(under, 0.0);
    ui.set_text_overrun(under, Overrun::Ellipsis);
    let text = ui.vbox(2.0, &[name, under]);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    ui.set_alignment(text, Pos::CenterLeft);
    let foot = ui.hbox(if grid { 6.0 } else { 12.0 }, &[text]);
    ui.add_all(foot, actions);
    ui.set_alignment(foot, Pos::CenterLeft);
    let card = if grid {
        ui.vbox(10.0, &[frame, foot])
    } else {
        ui.set_hgrow(foot, Priority::Always);
        let row = ui.hbox(12.0, &[frame, foot]);
        ui.set_alignment(row, Pos::CenterLeft);
        row
    };
    ui.add_class(card, "mod-card");
    ui.set_style(card, if grid { "-fx-padding: 10;" } else { "-fx-padding: 6 12 6 6;" });
    (card, picture)
}

fn empty(ui: &mut Ui, tab: &Tab, text: &str) {
    let label = widgets::label(ui, text, &["empty-state"]);
    ui.set_wrap_text(label, true);
    ui.rebuild(tab.list, &[label]);
}

fn show(ui: &mut Ui, tab: &Rc<Tab>) {
    tab.generation.set(tab.generation.get() + 1);
    match tab.view.get() {
        View::Mine => show_mine(ui, tab),
        View::Community => show_community(ui, tab),
        View::Market => show_market(ui, tab),
    }
}

// ---- this profile's files ----

fn show_mine(ui: &mut Ui, tab: &Rc<Tab>) {
    ui.rebuild(tab.note, &[]);
    let needle = ui.get_text(tab.search).trim().to_lowercase();
    let all = files(&tab.instance);
    let litematics = all.iter().any(|(_, kind)| *kind == "Litematica");
    let has_litematica = installed_assets::load_all(&crate::app::app().env, data::id_of(&tab.instance), Kind::Mod).iter().any(|a| a.project_id.as_deref() == Some(LITEMATICA));
    if litematics && !has_litematica {
        let banner = litematica_banner(ui, tab);
        ui.add(tab.note, banner);
    }
    let shown: Vec<_> = all.into_iter().filter(|(f, _)| needle.is_empty() || f.file_name().is_some_and(|n| n.to_string_lossy().to_lowercase().contains(&needle))).collect();
    if shown.is_empty() {
        empty(
            ui,
            tab,
            if needle.is_empty() {
                "No schematics yet. Save one in Redstone Mode, add a file, or get one from Community."
            } else {
                "Nothing with that name."
            },
        );
        return;
    }
    let flow = entries(ui, tab);
    for (file, kind) in shown {
        let title = file.file_stem().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let glyph = icons::icon(ui, "trash", 15.0, Rgba::web("#A9A9B3"));
        let remove = ui.button("");
        ui.set_graphic(remove, Some(glyph));
        ui.add_classes(remove, &["icon-button", "icon-button-flat", "row-remove"]);
        widgets::tooltip(ui, remove, "Delete");
        {
            let (tab, file, title) = (tab.clone(), file.clone(), title.clone());
            ui.on_action(remove, move |ui, _| confirm_delete(ui, &tab, &file, &title));
        }
        let (card, picture) = tile(ui, &title, &format!("{kind}  \u{b7}  {}", size_of(&file)), &[remove]);
        ui.add(flow, card);
        {
            let (tab, file, title) = (tab.clone(), file.clone(), title.clone());
            super::project_detail::opens_page(ui, card, Rc::new(move |ui| file_page(ui, &tab, &file, &title, kind)));
        }
        draw_into(ui, picture, file);
    }
}

fn draw_into(ui: &mut Ui, picture: NodeId, file: PathBuf) {
    let stamp = std::fs::metadata(&file).and_then(|m| m.modified()).ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok()).map_or(0, |d| d.as_millis() as u64);
    let key = (file.clone(), stamp);
    if let Some(known) = PICTURES.with(|p| p.borrow().get(&key).cloned()) {
        ui.set_image(picture, known);
        return;
    }
    widgets::art_task(
        ui,
        move || schem_preview::of(&file),
        move |ui, image| {
            PICTURES.with(|p| p.borrow_mut().insert(key, image.clone()));
            if ui.exists(picture) {
                ui.set_image(picture, image);
            }
        },
    );
}

// ---- one build in 3D ----

/// "< place" over the view.
fn back_link(ui: &mut Ui, tab: &Rc<Tab>, place: &str) -> NodeId {
    let glyph = icons::icon(ui, "chevron-left", 14.0, Rgba::web("#d8d5d0"));
    let back = ui.button(place);
    ui.set_graphic(back, Some(glyph));
    ui.set_graphic_text_gap(back, 8.0);
    ui.set_classes(back, &["button", "v-btn", "v-btn-small", "v-ghost", "no-motion"]);
    ui.add_class(back, "v-escape");
    ui.set_min_width(back, USE_PREF_SIZE);
    let tab = tab.clone();
    ui.on_action(back, move |ui, _| {
        // the toolbar comes back with the list
        set_toolbar(ui, &tab, true);
        show(ui, &tab);
    });
    back
}

fn set_toolbar(ui: &mut Ui, tab: &Tab, on: bool) {
    if let Some(toolbar) = ui.parent(tab.search) {
        ui.set_shown(toolbar, on);
    }
}

fn fact(ui: &mut Ui, name: &str, value: &str) -> NodeId {
    let name = widgets::label(ui, name, &["mod-stat"]);
    ui.set_min_width(name, 0.0);
    let push = widgets::hspacer(ui);
    let value = widgets::label(ui, value, &["st-name"]);
    ui.set_min_width(value, USE_PREF_SIZE);
    let row = ui.hbox(8.0, &[name, push, value]);
    ui.add_class(row, "st-line");
    row
}

/// The page of one build: the 3D view with the way back on it, and what is known about the build beside it.
/// `head` is the column's top (title, author, the add button); returns the holder the view goes into.
fn build_page(ui: &mut Ui, tab: &Rc<Tab>, place: &str, head: &[NodeId]) -> (NodeId, NodeId) {
    // stop a late answer from the list replacing the page
    tab.generation.set(tab.generation.get() + 1);
    set_toolbar(ui, tab, false);
    ui.rebuild(tab.note, &[]);
    let back = back_link(ui, tab, place);
    let holder = ui.stack(&[]);
    ui.set_vgrow(holder, Priority::Always);
    ui.set_min_height(holder, 0.0);
    let frame = ui.vbox(4.0, &[back, holder]);
    ui.add_class(frame, "schem-picture");
    ui.set_style(frame, "-fx-padding: 10;");
    ui.set_min_height(frame, 540.0);
    ui.set_min_width(frame, 0.0);
    ui.set_hgrow(frame, Priority::Always);
    let info = ui.vbox(10.0, head);
    let facts = ui.vbox(0.0, &[]);
    ui.add(info, facts);
    ui.set_min_width(info, 280.0);
    ui.set_pref_width(info, 280.0);
    ui.set_max_width(info, 280.0);
    let page = ui.hbox(22.0, &[frame, info]);
    ui.rebuild(tab.list, &[page]);
    (holder, facts)
}

/// Reads `file` in the background and puts its 3D view and facts on the page; `temporary` files are removed after.
fn show_model(ui: &mut Ui, holder: NodeId, facts: NodeId, format: &'static str, load: impl FnOnce() -> Option<schem_preview::Model> + Send + 'static) {
    let loading = widgets::label(ui, "Loading...", &["mod-stat"]);
    ui.add(holder, loading);
    widgets::background(ui, load, move |ui, model| {
        if !ui.exists(holder) {
            return;
        }
        let Some(model) = model else {
            ui.set_text(loading, "No 3D view for this file.");
            return;
        };
        let (x, y, z) = model.size;
        let mut rows = vec![fact(ui, "Size", &format!("{x} x {y} x {z}")), fact(ui, "Blocks", &format_count(model.blocks as i64)), fact(ui, "Format", format)];
        let materials = widgets::label(ui, "Materials", &["mod-card-title"]);
        ui.set_margin(materials, (10.0, 0.0, 0.0, 10.0));
        rows.push(materials);
        for (name, count) in model.materials.iter().take(8) {
            rows.push(fact(ui, name, &count.to_string()));
        }
        ui.rebuild(facts, &rows);
        let view = schem_preview::viewer(ui, model);
        // the 3D view has no picture until it has been laid out once: "Loading..." stays up for that frame
        ui.rebuild(holder, &[view, loading]);
        ui.after_first_frame(move |ui| {
            if ui.exists(holder) && ui.exists(view) {
                ui.rebuild(holder, &[view]);
            }
        });
    });
}

fn file_page(ui: &mut Ui, tab: &Rc<Tab>, file: &Path, title: &str, kind: &'static str) {
    let name = widgets::label(ui, title, &["md-title"]);
    ui.set_wrap_text(name, true);
    let size = widgets::label(ui, &size_of(file), &["mod-stat"]);
    let (holder, facts) = build_page(ui, tab, "My schematics", &[name, size]);
    let file = file.to_path_buf();
    show_model(ui, holder, facts, kind, move || schem_preview::model(&file));
}

/// A shared build's file, fetched into a folder of its own just long enough to read it.
fn shared_model(base: &str, item: &Shared) -> Option<schem_preview::Model> {
    let folder = std::env::temp_dir().join(format!("velo-schem-view-{}-{:?}", std::process::id(), std::thread::current().id()));
    std::fs::create_dir_all(&folder).ok()?;
    let model = schematic::community_download(base, item, &folder)
        .ok()
        .and_then(|()| std::fs::read_dir(&folder).ok()?.flatten().next())
        .and_then(|f| schem_preview::model(&f.path()));
    let _ = std::fs::remove_dir_all(&folder);
    model
}

fn confirm_delete(ui: &mut Ui, tab: &Rc<Tab>, file: &Path, title: &str) {
    let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
    dialog.title = "Delete schematic?".into();
    dialog.header_text = Some(format!("Delete \"{title}\"?"));
    dialog.content_text = Some("The file is removed from this profile.".into());
    let (tab, file) = (tab.clone(), file.to_path_buf());
    ui.show_alert(crate::app::app().shell().win, dialog, move |ui, result| {
        if result.is_some_and(|b| b == ButtonType::ok()) {
            if let Err(e) = std::fs::remove_file(&file) {
                kit::inform(ui, AlertType::Error, "Couldn't delete it", None, &e.to_string());
            }
            if ui.exists(tab.list) {
                show(ui, &tab);
            }
        }
    });
}

/// Copies picked or dropped files into the folder their kind belongs to; other files are left out.
fn take_files(ui: &mut Ui, tab: &Rc<Tab>, picked: &[PathBuf]) {
    for file in picked {
        let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let lower = name.to_lowercase();
        let Some((folder, ..)) = folders(&tab.instance).into_iter().find(|(_, extension, _)| lower.ends_with(extension)) else { continue };
        if let Err(e) = std::fs::create_dir_all(&folder).and_then(|()| std::fs::copy(file, folder.join(&name)).map(|_| ())) {
            kit::inform(ui, AlertType::Error, &format!("Couldn't add {name}"), None, &e.to_string());
        }
    }
    if !picked.is_empty() && ui.exists(tab.list) {
        show(ui, tab);
    }
}

fn add_files(ui: &mut Ui, tab: &Rc<Tab>) {
    let chooser = FileChooser::new("Choose schematic files to add").filter("Schematics", &["*.veloschem", "*.litematic", "*.schem"]);
    let tab = tab.clone();
    ui.show_open_multiple_dialog(chooser, move |ui, picked| take_files(ui, &tab, &picked));
}

/// "These need Litematica", with the same version picker the Mods tab uses.
fn litematica_banner(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let text = widgets::label(ui, "Litematica isn't in this profile yet, so the game can't place these .litematic files.", &["mod-card-text"]);
    ui.set_wrap_text(text, true);
    ui.set_hgrow(text, Priority::Always);
    ui.set_max_width(text, MAX);
    let add = widgets::button(ui, "Add Litematica", &["glass-button", "button-sm"]);
    ui.set_min_width(add, USE_PREF_SIZE);
    let banner = ui.hbox(10.0, &[text, add]);
    ui.set_alignment(banner, Pos::CenterLeft);
    ui.add_class(banner, "mod-card");
    ui.set_style(banner, "-fx-padding: 8 10 8 12;");
    let tab = tab.clone();
    ui.on_action(add, move |ui, _| {
        ui.set_disable(add, true);
        let mc = data::version_of(&tab.instance).to_string();
        let tab = tab.clone();
        widgets::background(
            ui,
            move || modrinth::versions(LITEMATICA, Some(&mc), "mod", "fabric").unwrap_or_default(),
            move |ui, versions| {
                if !ui.exists(add) {
                    return;
                }
                ui.set_disable(add, false);
                if versions.is_empty() {
                    let why = format!("Litematica has no version published for Minecraft {} on Fabric.", data::version_of(&tab.instance));
                    kit::inform(ui, AlertType::Error, "No compatible version", Some("No compatible version"), &why);
                    return;
                }
                let t = tab.clone();
                let confirm: Rc<dyn Fn(&mut Ui, InstallPlan)> = Rc::new(move |ui, plan| {
                    let mods = crate::app::app().env.mods_dir(data::id_of(&t.instance));
                    let bar = ui.progress_bar(0.0);
                    let t2 = t.clone();
                    let refresh: Refresh = Rc::new(move |ui| show(ui, &t2));
                    install::install_with_dependencies(ui, &t.instance, Kind::Mod, mods, plan, None, bar, refresh);
                });
                install::show_version_picker(ui, tab.host, &tab.instance, "Litematica", versions, None, None, confirm);
            },
        );
    });
    banner
}

// ---- shared on Velo ----

fn loading(ui: &mut Ui, tab: &Tab) {
    ui.rebuild(tab.note, &[]);
    let skeleton = crate::screens::skeleton_more::grid(ui, 8, CARD_MIN, PICTURE + 60.0);
    ui.rebuild(tab.list, &[skeleton]);
}

fn offline_tour() -> bool {
    crate::app::app().tour && !crate::gate_flow::network()
}

fn show_community(ui: &mut Ui, tab: &Rc<Tab>) {
    let Some(base) = crate::app::app().net.server().base_url() else {
        ui.rebuild(tab.note, &[]);
        empty(ui, tab, "The Velo Network is turned off, so there is nothing to show here.");
        return;
    };
    loading(ui, tab);
    let query = ui.get_text(tab.search);
    let (tab, mine, offline) = (tab.clone(), tab.generation.get(), offline_tour());
    let ask = base.clone();
    widgets::background(
        ui,
        move || if offline { Err("offline".to_string()) } else { schematic::community(&ask, &query).map_err(|e| e.to_string()) },
        move |ui, result| {
            if mine != tab.generation.get() || !ui.exists(tab.list) {
                return;
            }
            match result {
                Err(_) => empty(ui, &tab, "Velo can't be reached right now."),
                Ok(items) if items.is_empty() => empty(ui, &tab, "Nothing found."),
                Ok(items) => {
                    let flow = entries(ui, &tab);
                    for item in items {
                        let card = shared_card(ui, &tab, &base, item);
                        ui.add(flow, card);
                    }
                }
            }
        },
    );
}

fn shared_card(ui: &mut Ui, tab: &Rc<Tab>, base: &str, item: Shared) -> NodeId {
    let add = widgets::button(ui, "Add", &["glass-button", "button-sm"]);
    ui.set_min_width(add, USE_PREF_SIZE);
    let line = format!("by {}  \u{b7}  {} downloads", item.author, format_count(item.downloads));
    let (card, picture) = tile(ui, &item.title, &line, &[add]);
    if !item.description.trim().is_empty() {
        ui.install_tooltip(card, Tooltip::new(&item.description));
    }
    let folder = folders(&tab.instance).into_iter().find(|(_, extension, _)| extension.ends_with(&item.format)).map(|f| f.0);
    {
        let (base, item) = (base.to_string(), item.clone());
        ui.on_action(add, move |ui, _| {
            let Some(folder) = folder.clone() else { return };
            ui.set_disable(add, true);
            let (base, item) = (base.clone(), item.clone());
            widgets::background(
                ui,
                move || schematic::community_download(&base, &item, &folder).map_err(|e| e.to_string()),
                move |ui, result| {
                    if !ui.exists(add) {
                        return;
                    }
                    match result {
                        Ok(()) => {
                            ui.set_text(add, "Added");
                            crate::shell::toasts::show(ui, add, "check", "#3DDC97", "Added. In game: Redstone Mode, then Ctrl+L to load it");
                        }
                        Err(e) => {
                            ui.set_disable(add, false);
                            kit::inform(ui, AlertType::Error, "Couldn't add it", None, &e);
                        }
                    }
                },
            );
        });
    }
    {
        let (tab, base, item) = (tab.clone(), base.to_string(), item.clone());
        super::project_detail::opens_page(ui, card, Rc::new(move |ui| shared_page(ui, &tab, &base, &item)));
    }
    let (base, id) = (base.to_string(), item.id);
    widgets::background(
        ui,
        move || schematic::community_preview(&base, &id).and_then(|b| Image::from_bytes(&b)),
        move |ui, image| {
            if ui.exists(picture) {
                ui.set_image(picture, image);
            }
        },
    );
    card
}

/// One shared build: turn it around, read what its author wrote, and Add.
fn shared_page(ui: &mut Ui, tab: &Rc<Tab>, base: &str, item: &Shared) {
    let title = widgets::label(ui, &item.title, &["md-title"]);
    ui.set_wrap_text(title, true);
    let by = widgets::label(ui, &format!("by {}  \u{b7}  {} downloads", item.author, format_count(item.downloads)), &["mod-stat"]);
    let tags = ui.flow(6.0, 6.0, &[]);
    for tag in &item.tags {
        let chip = widgets::label(ui, tag, &["mod-tag"]);
        ui.add(tags, chip);
    }
    let about = widgets::label(ui, &item.description, &["md-text"]);
    ui.set_wrap_text(about, true);
    let add = parts::button(ui, "Add to this profile", Button::White, |_| {});
    let folder = folders(&tab.instance).into_iter().find(|(_, extension, _)| extension.ends_with(&item.format)).map(|f| f.0);
    {
        let (base, item) = (base.to_string(), item.clone());
        ui.on_action(add, move |ui, _| {
            let Some(folder) = folder.clone() else { return };
            ui.set_disable(add, true);
            let (base, item) = (base.clone(), item.clone());
            widgets::background(
                ui,
                move || schematic::community_download(&base, &item, &folder).map_err(|e| e.to_string()),
                move |ui, result| {
                    if !ui.exists(add) {
                        return;
                    }
                    match result {
                        Ok(()) => {
                            ui.set_text(add, "Added");
                            crate::shell::toasts::show(ui, add, "check", "#3DDC97", "Added. In game: Redstone Mode, then Ctrl+L to load it");
                        }
                        Err(e) => {
                            ui.set_disable(add, false);
                            kit::inform(ui, AlertType::Error, "Couldn't add it", None, &e);
                        }
                    }
                },
            );
        });
    }
    let format = if item.format.ends_with("litematic") { "Litematica" } else { "Velo" };
    let (holder, facts) = build_page(ui, tab, "Community", &[title, by, about, tags, add]);
    let (base, item) = (base.to_string(), item.clone());
    show_model(ui, holder, facts, format, move || shared_model(&base, &item));
}

// ---- PhantomMarket ----

fn show_market(ui: &mut Ui, tab: &Rc<Tab>) {
    loading(ui, tab);
    let notice = widgets::label(ui, "Downloads happen on PhantomMarket's own page (it is ad supported). Then press Import to file it here.", &["mod-stat"]);
    ui.add(tab.note, notice);
    let query = ui.get_text(tab.search);
    let (tab, mine, offline) = (tab.clone(), tab.generation.get(), offline_tour());
    widgets::background(
        ui,
        move || if offline { Err("offline".to_string()) } else { schematic::search(&query).map_err(|e| e.to_string()) },
        move |ui, result| {
            if mine != tab.generation.get() || !ui.exists(tab.list) {
                return;
            }
            match result {
                Err(_) => empty(ui, &tab, "PhantomMarket can't be reached right now."),
                Ok(hits) if hits.is_empty() => empty(ui, &tab, "Nothing found."),
                Ok(hits) => {
                    let flow = entries(ui, &tab);
                    for hit in &hits {
                        let card = market_card(ui, hit);
                        ui.add(flow, card);
                    }
                }
            }
        },
    );
}

fn market_card(ui: &mut Ui, hit: &SearchHit) -> NodeId {
    let open = widgets::button(ui, "Get", &["glass-button", "button-sm"]);
    ui.set_min_width(open, USE_PREF_SIZE);
    let line = format!("by {}  \u{b7}  {} downloads", hit.author_username.clone().unwrap_or_default(), format_count(hit.download_count));
    let (card, picture) = tile(ui, hit.title.as_deref().unwrap_or(""), &line, &[open]);
    let url = schematic::post_url(hit.slug.as_deref().unwrap_or(""));
    {
        let url = url.clone();
        ui.on_action(open, move |_, _| kit::open_url(Some(&url)));
    }
    super::project_detail::opens_page(ui, card, Rc::new(move |_| kit::open_url(Some(&url))));
    if let Some(thumb) = hit.thumbnail_url() {
        let loader = crate::app::app().net.icons.clone();
        widgets::background(ui, move || loader.fetch(&thumb).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
            if ui.exists(picture) {
                ui.set_image(picture, image);
            }
        });
    }
    card
}

pub fn build(ui: &mut Ui, instance: &Instance, overlay_host: NodeId) -> NodeId {
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Search schematics");
    ui.set_pref_width(search, 280.0);
    ui.set_min_width(search, 130.0);
    let list = ui.vbox(0.0, &[]);
    let note = ui.vbox(0.0, &[]);
    let start = if files(instance).is_empty() { View::Community } else { View::Mine };
    let tab = Rc::new(Tab { instance: instance.clone(), host: overlay_host, view: Cell::new(start), list, note, search, generation: Cell::new(0) });

    let add = widgets::button(ui, "Add file", &["glass-button"]);
    let import = widgets::button(ui, "Import download", &["glass-button"]);
    for button in [add, import] {
        let tab = tab.clone();
        ui.set_min_width(button, USE_PREF_SIZE);
        ui.on_action(button, move |ui, _| add_files(ui, &tab));
    }
    let sync = move |ui: &mut Ui, view: View| {
        ui.set_shown(add, view == View::Mine);
        ui.set_shown(import, view == View::Market);
    };
    let views = [(View::Mine, "My schematics"), (View::Community, "Community"), (View::Market, "PhantomMarket")];
    let buttons = views.map(|(view, name)| {
        let button = ui.button(name);
        ui.set_classes(button, &["button", "segment", "no-motion"]);
        ui.set_min_width(button, USE_PREF_SIZE);
        ui.toggle_class(button, "segment-on", view == start);
        button
    });
    for (i, button) in buttons.into_iter().enumerate() {
        let tab = tab.clone();
        let view = views[i].0;
        ui.on_action(button, move |ui, _| {
            let old = buttons.iter().position(|b| ui.has_class(*b, "segment-on")).unwrap_or(0);
            for (j, other) in buttons.into_iter().enumerate() {
                ui.toggle_class(other, "segment-on", i == j);
            }
            tab.view.set(view);
            sync(ui, view);
            show(ui, &tab);
            if old != i {
                let mut pieces = ui.content_children(tab.note);
                pieces.extend(ui.content_children(tab.list));
                crate::shell::motion::swap(ui, &pieces, if i > old { 1 } else { -1 });
            }
        });
    }
    sync(ui, start);
    // shortly after the last keystroke
    let debounce = ui.pause_transition(220.0);
    {
        let tab = tab.clone();
        ui.set_on_finished(debounce, move |ui| show(ui, &tab));
        ui.listen(search, Prop::Text, move |ui, _| ui.play_from_start(debounce));
    }
    let looks = [("list", "List", false), ("grid", "Grid", true)].map(|(icon, tip, grid)| {
        let glyph = icons::icon(ui, icon, 16.0, Rgba::web("#E4E4E8"));
        let button = ui.button("");
        ui.set_graphic(button, Some(glyph));
        ui.set_classes(button, &["button", "view-button", "no-motion"]);
        ui.toggle_class(button, "view-on", grid_view() == grid);
        widgets::tooltip(ui, button, tip);
        button
    });
    for (i, button) in looks.into_iter().enumerate() {
        let tab = tab.clone();
        ui.on_action(button, move |ui, _| {
            set_grid_view(i == 1);
            for (j, other) in looks.into_iter().enumerate() {
                ui.toggle_class(other, "view-on", i == j);
            }
            show(ui, &tab);
        });
    }
    let look = ui.hbox(2.0, &looks);
    ui.add_class(look, "view-switch");
    ui.set_max_height(look, USE_PREF_SIZE);
    ui.set_min_width(look, USE_PREF_SIZE);
    let segments = ui.hbox(2.0, &buttons);
    ui.add_class(segments, "view-switch");
    ui.set_max_height(segments, USE_PREF_SIZE);
    ui.set_min_width(segments, USE_PREF_SIZE);
    let push = widgets::hspacer(ui);
    let toolbar = ui.hbox(8.0, &[segments, push, search, add, import, look]);
    ui.set_alignment(toolbar, Pos::CenterLeft);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let root = ui.vbox(12.0, &[toolbar, note, scroll]);
    ui.on_drag_over(root, |_, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
        }
        e.consume();
    });
    {
        let tab = tab.clone();
        ui.on_drag_dropped(root, move |ui, e| {
            let files = e.files.clone();
            e.set_drop_completed(!files.is_empty());
            e.consume();
            take_files(ui, &tab, &files);
        });
    }
    show(ui, &tab);
    root
}
