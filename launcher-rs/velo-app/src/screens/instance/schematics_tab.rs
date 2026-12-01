//! `ui/SchematicsTabView`: local Litematica / WorldEdit schematics, matched on PhantomMarket, and browsing the site.

use super::install::{self, InstallPlan, Refresh};
use super::packs::{format_count, icon_view, text_color};
use super::worlds_tab::message_label;
use crate::screens::kit;
use crate::{data, widgets};
use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::data::installed_assets::{self, Kind};
use velo_core::instance::Instance;
use velo_core::modrinth;
use velo_core::schematic::{self, SchematicMatch, SearchHit};
use velo_ui::prelude::*;

#[derive(Clone, Copy, PartialEq)]
enum Format {
    Litematica,
    WorldEdit,
}

impl Format {
    fn label(self) -> &'static str {
        match self {
            Format::Litematica => "Litematica",
            Format::WorldEdit => "WorldEdit",
        }
    }

    fn extension(self) -> &'static str {
        match self {
            Format::Litematica => ".litematic",
            Format::WorldEdit => ".schem",
        }
    }

    fn project(self) -> &'static str {
        match self {
            Format::Litematica => "bEpr0Arc",
            Format::WorldEdit => "1u6JkXh5",
        }
    }

    fn folder(self, instance_id: &str) -> PathBuf {
        let env = &crate::app::app().env;
        match self {
            Format::Litematica => velo_core::instance::paths::schematics_litematica_dir(env, instance_id),
            Format::WorldEdit => velo_core::instance::paths::schematics_world_edit_dir(env, instance_id),
        }
    }
}

struct Tab {
    instance: Instance,
    container: NodeId,
    host: NodeId,
    selected: Cell<Format>,
    attempted: RefCell<HashSet<String>>,
}

fn installed(instance: &Instance, format: Format) -> bool {
    installed_assets::load_all(&crate::app::app().env, data::id_of(instance), Kind::Mod).iter().any(|a| a.project_id.as_deref() == Some(format.project()))
}

fn show_local(ui: &mut Ui, tab: &Rc<Tab>) {
    let view = local_view(ui, tab);
    super::keep_scroll(ui, tab.container, view);
}

fn show_browse(ui: &mut Ui, tab: &Rc<Tab>) {
    let view = browse_view(ui, tab);
    super::keep_scroll(ui, tab.container, view);
}

fn local_view(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let format_row = ui.hbox(6.0, &[]);
    ui.set_alignment(format_row, Pos::CenterLeft);
    for format in [Format::Litematica, Format::WorldEdit] {
        let toggle = widgets::button(ui, format.label(), &["button-compact"]);
        if format == tab.selected.get() {
            ui.add_class(toggle, "title-menu-button-primary");
        }
        let t = tab.clone();
        ui.on_action(toggle, move |ui, _| {
            t.selected.set(format);
            show_local(ui, &t);
        });
        ui.add(format_row, toggle);
    }
    let root = ui.vbox(14.0, &[format_row]);
    let format = tab.selected.get();
    if !installed(&tab.instance, format) {
        let banner = dependency_banner(ui, tab, format);
        ui.add(root, banner);
    }
    let folder = format.folder(data::id_of(&tab.instance));
    let list = ui.vbox(8.0, &[]);
    let add = ui.button("Add from file...");
    {
        let (t, folder) = (tab.clone(), folder.clone());
        ui.on_action(add, move |ui, _| {
            let chooser = FileChooser::new("Choose schematic files to add").filter(&format!("{} files", format.label()), &[&format!("*{}", format.extension())]);
            let (t, folder) = (t.clone(), folder.clone());
            ui.show_open_multiple_dialog(chooser, move |ui, files| {
                if files.is_empty() {
                    return;
                }
                for file in &files {
                    copy_in(ui, file, &folder, "Failed to add ");
                }
                refresh_list(ui, &t, list, format, &folder);
            });
        });
    }
    let open = ui.button("Open folder");
    {
        let folder = folder.clone();
        ui.on_action(open, move |ui, _| {
            if let Err(e) = std::fs::create_dir_all(&folder).and_then(|()| velo_system::open::open(&folder.to_string_lossy())) {
                kit::inform(ui, AlertType::Error, "Couldn't open folder", Some("Couldn't open folder"), &e.to_string());
            }
        });
    }
    let browse = widgets::button(ui, "Browse online", &["title-menu-button", "title-menu-button-primary", "button-compact"]);
    {
        let t = tab.clone();
        ui.on_action(browse, move |ui, _| show_browse(ui, &t));
    }
    let actions = ui.hbox(8.0, &[add, open, browse]);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    ui.add_all(root, &[actions, scroll]);
    refresh_list(ui, tab, list, format, &folder);
    root
}

/// `failure` ends with a space when the file name follows ("Failed to add x"); "Import failed" stands alone.
fn copy_in(ui: &mut Ui, file: &Path, folder: &Path, failure: &str) {
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    if let Err(e) = std::fs::create_dir_all(folder).and_then(|()| std::fs::copy(file, folder.join(&name)).map(|_| ())) {
        let title = if failure.ends_with(' ') { format!("{failure}{name}") } else { failure.to_string() };
        kit::inform(ui, AlertType::Error, &title, Some(&title), &e.to_string());
    }
}

fn refresh_list(ui: &mut Ui, tab: &Rc<Tab>, list: NodeId, format: Format, folder: &Path) {
    if !ui.exists(list) {
        return;
    }
    ui.rebuild(list, &[]);
    let _ = std::fs::create_dir_all(folder);
    let mut files: Vec<PathBuf> = match std::fs::read_dir(folder) {
        Ok(d) => d
            .flatten()
            .map(|e| e.path())
            .filter(|p| p.is_file() && p.file_name().is_some_and(|n| n.to_string_lossy().to_lowercase().ends_with(format.extension())))
            .collect(),
        Err(e) => {
            let l = message_label(ui, &format!("Couldn't read folder: {e}"));
            ui.add(list, l);
            return;
        }
    };
    files.sort_by_key(|p| p.file_name().map(|n| n.to_string_lossy().into_owned()));
    if files.is_empty() {
        let empty = widgets::label(ui, &format!("No {} schematics here yet - add a file, or browse online below.", format.label()), &["section-subtitle"]);
        ui.set_text_fill(empty, text_color());
        ui.add(list, empty);
        return;
    }
    let matches = schematic::load(folder);
    for file in files {
        let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let found = matches.entries.get(&name).cloned();
        let row = file_row(ui, tab, list, format, folder, &file, found.clone());
        ui.add(list, row);
        if found.is_none() && !crate::app::app().tour && tab.attempted.borrow_mut().insert(name.clone()) {
            identify_async(ui, tab, list, format, folder.to_path_buf(), name);
        }
    }
}

/// Best-effort, once per filename: a network failure is left uncached so it is tried again next time.
fn identify_async(ui: &mut Ui, tab: &Rc<Tab>, list: NodeId, format: Format, folder: PathBuf, name: String) {
    let (t, dir) = (tab.clone(), folder.clone());
    widgets::background(
        ui,
        move || match schematic::identify(&name) {
            Ok(found) => {
                let mut matches = schematic::load(&folder);
                matches.entries.insert(name, found);
                schematic::save(&folder, &matches);
                true
            }
            Err(_) => false,
        },
        move |ui, saved| {
            if saved {
                refresh_list(ui, &t, list, format, &dir);
            }
        },
    );
}

fn size_of(file: &Path) -> String {
    std::fs::metadata(file)
        .map(|m| {
            let bytes = m.len();
            if bytes >= 1024 * 1024 {
                format!("{} MB", velo_core::files::java_fixed(bytes as f64 / (1024.0 * 1024.0), 1))
            } else {
                format!("{} KB", velo_core::files::java_fixed((bytes as f64 / 1024.0).max(1.0), 0))
            }
        })
        .unwrap_or_default()
}

fn file_row(ui: &mut Ui, tab: &Rc<Tab>, list: NodeId, format: Format, folder: &Path, file: &Path, found: Option<SchematicMatch>) -> NodeId {
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let identified = found.as_ref().filter(|m| m.found).cloned();
    let lead = match &identified {
        Some(m) => {
            let icon = icon_view(ui, m.thumbnail_url.as_deref(), 40.0);
            ui.set_cursor(icon, Cursor::Hand);
            let url = m.post_url.clone();
            ui.on_mouse_clicked(icon, move |_, _| kit::open_url(url.as_deref()));
            icon
        }
        None => {
            let glyph = ui.label("\u{25a6}");
            ui.set_font(glyph, FontSpec::new("Geist", 20.0).weight(700));
            ui.set_text_fill(glyph, text_color());
            ui.set_min_width(glyph, 32.0);
            ui.set_alignment(glyph, Pos::Center);
            glyph
        }
    };
    let display = match &identified {
        Some(m) => m.title.clone().unwrap_or_default(),
        None => name.rfind('.').filter(|i| *i > 0).map_or(name.clone(), |i| name[..i].to_string()),
    };
    let title = ui.label(&display);
    ui.set_font(title, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(title, text_color());
    if let Some(m) = &identified {
        ui.set_cursor(title, Cursor::Hand);
        let url = m.post_url.clone();
        ui.on_mouse_clicked(title, move |_, _| kit::open_url(url.as_deref()));
    }
    let meta = if identified.is_some() { format!("{}  \u{b7}  matched on PhantomMarket", size_of(file)) } else { size_of(file) };
    let meta = widgets::label(ui, &meta, &["version-tag"]);
    ui.set_text_fill(meta, text_color());
    let info = ui.vbox(2.0, &[title, meta]);
    ui.set_hgrow(info, Priority::Always);
    let remove = ui.button("Remove");
    {
        let (t, folder, file) = (tab.clone(), folder.to_path_buf(), file.to_path_buf());
        ui.on_action(remove, move |ui, _| {
            // best-effort
            let _ = std::fs::remove_file(&file);
            refresh_list(ui, &t, list, format, &folder);
        });
    }
    let row = ui.hbox(12.0, &[lead, info, remove]);
    ui.add_class(row, "mod-row");
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

/// "X isn't installed in this profile", with "Add X" through the same version picker the Mods tab uses.
fn dependency_banner(ui: &mut Ui, tab: &Rc<Tab>, format: Format) -> NodeId {
    let label = format.label();
    let text = ui.label(&format!("{label} isn't installed in this profile - schematics will still be saved to the right folder for when you add it."));
    ui.set_wrap_text(text, true);
    ui.set_text_fill(text, text_color());
    ui.set_hgrow(text, Priority::Always);
    let add = widgets::button(ui, &format!("Add {label}"), &["title-menu-button", "title-menu-button-primary", "button-compact"]);
    let banner = ui.hbox(10.0, &[text, add]);
    ui.add_class(banner, "mod-row");
    ui.set_alignment(banner, Pos::CenterLeft);
    let t = tab.clone();
    ui.on_action(add, move |ui, _| {
        ui.set_disable(add, true);
        ui.set_text(add, "Loading versions...");
        let mc = data::version_of(&t.instance).to_string();
        let t = t.clone();
        widgets::background(
            ui,
            move || modrinth::versions(format.project(), Some(&mc), "mod", "fabric").unwrap_or_default(),
            move |ui, versions| {
                if !ui.exists(add) {
                    return;
                }
                ui.set_disable(add, false);
                ui.set_text(add, &format!("Add {label}"));
                if versions.is_empty() {
                    let why = format!("{label} has no version published for Minecraft {} on Fabric.", data::version_of(&t.instance));
                    kit::inform(ui, AlertType::Error, "No compatible version", Some("No compatible version"), &why);
                    return;
                }
                let t2 = t.clone();
                let confirm: Rc<dyn Fn(&mut Ui, InstallPlan)> = Rc::new(move |ui, plan| {
                    let mods = crate::app::app().env.mods_dir(data::id_of(&t2.instance));
                    let bar = ui.progress_bar(0.0);
                    let t3 = t2.clone();
                    let refresh: Refresh = Rc::new(move |ui| show_local(ui, &t3));
                    install::install_with_dependencies(ui, &t2.instance, Kind::Mod, mods, plan, None, bar, refresh);
                });
                install::show_version_picker(ui, t.host, &t.instance, label, versions, None, None, confirm);
            },
        );
    });
    banner
}

// ---- browse online (PhantomMarket) ----

fn browse_view(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let back = {
        let t = tab.clone();
        kit::back_button(ui, "installed", Some(Rc::new(move |ui| show_local(ui, &t))))
    };
    let heading = ui.label("Browse schematics on market.phantom-node.com");
    ui.set_font(heading, FontSpec::new("Geist", 15.0).weight(700));
    ui.set_text_fill(heading, text_color());
    let top = ui.hbox(10.0, &[back, heading]);
    ui.set_alignment(top, Pos::CenterLeft);
    let notice = widgets::label(
        ui,
        &format!(
            "Previews load in-app; click a result to finish downloading on the real site (it's ad-supported - that's how it stays free), then use \"I downloaded it\" to file it into your {} folder.",
            tab.selected.get().label()
        ),
        &["section-subtitle"],
    );
    ui.set_wrap_text(notice, true);
    ui.set_text_fill(notice, text_color());
    let query = ui.text_field("");
    ui.set_prompt_text(query, "Search schematics...");
    ui.set_hgrow(query, Priority::Always);
    let search = ui.button("Search");
    let import = widgets::button(ui, "I downloaded it - Import...", &["button-compact"]);
    {
        let t = tab.clone();
        ui.on_action(import, move |ui, _| import_downloaded(ui, &t));
    }
    let search_row = ui.hbox(8.0, &[query, search, import]);
    let results = ui.flow(14.0, 14.0, &[]);
    let column = ui.vbox(14.0, &[results]);
    let scroll = ui.scroll_pane(Some(column));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let root = ui.vbox(14.0, &[top, notice, search_row, scroll]);
    ui.set_vgrow(root, Priority::Always);
    let run: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        // `InstanceDetailView.loadingLabel`: skeleton cards in the shape of the result cards
        let loading = crate::screens::skeleton_more::grid(ui, 8, 190.0, 230.0);
        ui.rebuild(results, &[loading]);
        let text = ui.get_text(query);
        let tour = crate::app::app().tour && !crate::gate_flow::network();
        widgets::background(
            ui,
            move || if tour { Ok(Vec::new()) } else { schematic::search(&text).map_err(|e| e.to_string()) },
            move |ui, result| {
                if !ui.exists(results) {
                    return;
                }
                ui.rebuild(results, &[]);
                match result {
                    Err(e) => {
                        let l = message_label(ui, &format!("Search failed: {e}"));
                        ui.add(results, l);
                    }
                    Ok(hits) if hits.is_empty() => {
                        let l = message_label(ui, "No results.");
                        ui.add(results, l);
                    }
                    Ok(hits) => {
                        for hit in &hits {
                            let card = card(ui, hit);
                            ui.add(results, card);
                        }
                    }
                }
            },
        );
    });
    {
        let run = run.clone();
        ui.on_action(search, move |ui, _| run(ui));
    }
    {
        let run = run.clone();
        ui.on_action(query, move |ui, _| run(ui));
    }
    run(ui);
    root
}

fn card(ui: &mut Ui, hit: &SearchHit) -> NodeId {
    let thumb = ui.image_view(None);
    ui.set_fit_width(thumb, 170.0);
    ui.set_fit_height(thumb, 96.0);
    ui.set_preserve_ratio(thumb, true);
    if let Some(url) = hit.thumbnail_url() {
        let loader = crate::app::app().net.icons.clone();
        widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
            if ui.exists(thumb) {
                ui.set_image(thumb, image);
            }
        });
    }
    let holder = ui.stack(&[thumb]);
    ui.set_pref_size(holder, 170.0, 96.0);
    ui.set_min_size(holder, 170.0, 96.0);
    ui.add_class(holder, "instance-icon-custom");
    let title = ui.label(hit.title.as_deref().unwrap_or(""));
    ui.set_font(title, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(title, text_color());
    ui.set_wrap_text(title, true);
    ui.set_alignment(title, Pos::Center);
    ui.set_max_width(title, 170.0);
    let author = widgets::label(
        ui,
        &format!("by {}  \u{b7}  {} downloads", hit.author_username.clone().unwrap_or_default(), format_count(hit.download_count)),
        &["version-tag"],
    );
    ui.set_text_fill(author, text_color());
    ui.set_wrap_text(author, true);
    ui.set_max_width(author, 170.0);
    let spacer = ui.vbox(0.0, &[]);
    ui.set_vgrow(spacer, Priority::Always);
    let view = widgets::button(ui, "View & Download", &["button-compact"]);
    ui.set_max_width(view, MAX);
    let url = schematic::post_url(hit.slug.as_deref().unwrap_or(""));
    {
        let url = url.clone();
        ui.on_action(view, move |_, _| kit::open_url(Some(&url)));
    }
    let card = ui.vbox(8.0, &[holder, title, author, spacer, view]);
    ui.add_class(card, "search-card");
    ui.set_pref_width(card, 190.0);
    ui.set_min_height(card, 220.0);
    ui.set_max_height(card, 220.0);
    ui.set_alignment(card, Pos::TopCenter);
    ui.set_cursor(card, Cursor::Hand);
    ui.on_mouse_clicked(card, move |_, e| {
        if e.target != view {
            kit::open_url(Some(&url));
        }
    });
    card
}

fn import_downloaded(ui: &mut Ui, tab: &Rc<Tab>) {
    let format = tab.selected.get();
    let mut chooser = FileChooser::new(&format!("Choose the downloaded {} schematic", format.label()))
        .filter(&format!("{} files", format.label()), &[&format!("*{}", format.extension())]);
    if let Some(downloads) = std::env::var_os("HOME").map(|h| PathBuf::from(h).join("Downloads")).filter(|d| d.is_dir()) {
        chooser.initial_directory = Some(downloads);
    }
    let folder = format.folder(data::id_of(&tab.instance));
    ui.show_open_dialog(chooser, move |ui, file| {
        let Some(file) = file else { return };
        copy_in(ui, &file, &folder, "Import failed");
    });
}

pub fn build(ui: &mut Ui, instance: &Instance, overlay_host: NodeId) -> NodeId {
    let container = ui.stack(&[]);
    ui.set_padding(container, (14.0, 4.0, 4.0, 4.0));
    let start = if installed(instance, Format::WorldEdit) && !installed(instance, Format::Litematica) { Format::WorldEdit } else { Format::Litematica };
    let tab = Rc::new(Tab { instance: instance.clone(), container, host: overlay_host, selected: Cell::new(start), attempted: RefCell::default() });
    show_local(ui, &tab);
    container
}
