//! `ui/DatapacksTabView`: pick a world on the left, manage its datapacks there; Modrinth datapacks to add on the right.

use super::packs::{format_count, icon_view, text_color};
use super::project_detail;
use super::worlds_tab::{message_label, world_icon};
use crate::screens::{kit, skeleton_more};
use crate::{data, skeleton, widgets};
use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::data::datapacks::{self, DatapackAsset};
use velo_core::instance::Instance;
use velo_core::modrinth::{self, ProjectVersion, SearchHit};
use velo_core::world::{scanner, WorldInfo};
use velo_ui::glass::glass;
use velo_ui::prelude::*;

type Done = Rc<dyn Fn(&mut Ui)>;

struct Tab {
    instance: Instance,
    container: NodeId,
    world: RefCell<Option<WorldInfo>>,
    add: RefCell<Option<Rc<AddPanel>>>,
}

struct AddPanel {
    instance: Instance,
    results: NodeId,
    search: NodeId,
    hint: NodeId,
    generation: Cell<u64>,
    world: RefCell<Option<WorldInfo>>,
    installed: Done,
    open: RefCell<Option<Rc<dyn Fn(&mut Ui, String)>>>,
}

fn datapacks_dir(instance: &Instance, world: &WorldInfo) -> PathBuf {
    let saves = velo_core::instance::paths::saves_dir(&crate::app::app().env, data::id_of(instance));
    scanner::datapacks_dir(&saves.join(&world.folder_name))
}

/// `Stream.max(comparing(datePublished))`: the first of equal dates wins (`Iterator::max_by` would take the last).
fn newest(versions: Vec<ProjectVersion>) -> Option<ProjectVersion> {
    versions.into_iter().reduce(|best, next| if next.date_published > best.date_published { next } else { best })
}

fn download_datapack_file(env: &velo_core::env::Env, dir: &Path, version: &ProjectVersion) {
    let Some(file) = version.primary_file() else { return };
    // best-effort: the file just won't show up if this fails
    if std::fs::create_dir_all(dir).is_err() {
        return;
    }
    let dest = dir.join(&file.filename);
    if velo_core::download::ensure(env, &file.url, &dest, file.sha1(), file.size, &|_| {}).is_err() {
        return;
    }
    if let Some(project) = modrinth::project(&version.project_id) {
        let _ = datapacks::record(
            dir,
            DatapackAsset {
                project_id: Some(project.id.clone()),
                version_id: Some(version.id.clone()),
                filename: Some(file.filename.clone()),
                title: Some(project.title.clone()),
                description: Some(project.description.clone()),
                icon_url: project.icon_url.clone(),
                version_number: version.version_number.clone(),
                ..Default::default()
            },
        );
    }
}

/// `installDatapackVersion`: the version and its required datapack dependencies, into the same world.
fn install_datapack_version(ui: &mut Ui, instance: &Instance, dir: PathBuf, version: ProjectVersion, progress: NodeId, done: Done) {
    ui.set_shown(progress, true);
    let env = crate::app::app().env.clone();
    let mc = data::version_of(instance).to_string();
    widgets::background(
        ui,
        move || {
            download_datapack_file(&env, &dir, &version);
            for dep in version.required_dependencies() {
                let found = match (&dep.version_id, &dep.project_id) {
                    (Some(v), _) => modrinth::version(v),
                    (None, Some(p)) => modrinth::versions(p, Some(&mc), "datapack", "fabric").ok().and_then(newest),
                    _ => None,
                };
                if let Some(dep) = found {
                    download_datapack_file(&env, &dir, &dep);
                }
            }
        },
        move |ui, ()| {
            if ui.exists(progress) {
                ui.set_shown(progress, false);
            }
            done(ui);
        },
    );
}

fn load_add(ui: &mut Ui, add: &Rc<AddPanel>) {
    let mine = add.generation.get() + 1;
    add.generation.set(mine);
    let loading = skeleton::list(ui, 4);
    ui.rebuild(add.results, &[loading]);
    let text = ui.get_text(add.search).trim().to_string();
    let mc = data::version_of(&add.instance).to_string();
    let add = add.clone();
    widgets::background(
        ui,
        move || {
            let sort = if text.is_empty() { "downloads" } else { "relevance" };
            modrinth::search(&text, "datapack", Some(&mc), sort, 0, 20).ok().map(|r| r.hits)
        },
        move |ui, hits| {
            if mine != add.generation.get() || !ui.exists(add.results) {
                return;
            }
            ui.rebuild(add.results, &[]);
            let Some(hits) = hits else {
                let m = message_label(ui, "Modrinth can't be reached right now.");
                ui.add(add.results, m);
                return;
            };
            for hit in &hits {
                let row = add_row(ui, &add, hit);
                ui.add(add.results, row);
            }
        },
    );
}

fn add_row(ui: &mut Ui, add: &Rc<AddPanel>, hit: &SearchHit) -> NodeId {
    let icon = icon_view(ui, hit.icon_url.as_deref(), 38.0);
    let name = widgets::label(ui, &hit.title, &["t-strong"]);
    ui.set_min_width(name, 0.0);
    let author = if hit.author.trim().is_empty() { String::new() } else { format!("by {}  \u{b7}  ", hit.author) };
    let by = widgets::label(ui, &format!("{author}{}", format_count(hit.downloads)), &["mod-author"]);
    ui.set_min_width(by, 0.0);
    let text = ui.vbox(3.0, &[name, by]);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let progress = ui.progress_bar(0.0);
    ui.set_pref_width(progress, 70.0);
    ui.set_shown(progress, false);
    let install = widgets::button(ui, "Add", &["glass-button", "button-sm"]);
    let world = add.world.borrow().clone();
    ui.set_disable(install, world.is_none());
    let dir = world.map(|w| datapacks_dir(&add.instance, &w));
    if dir.as_ref().is_some_and(|d| datapacks::load_all(d).iter().any(|a| a.project_id.as_deref() == Some(hit.project_id.as_str()))) {
        ui.set_text(install, "Added");
        ui.set_disable(install, true);
    }
    {
        let (add, hit) = (add.clone(), hit.clone());
        ui.on_action(install, move |ui, _| {
            let Some(dir) = dir.clone() else { return };
            ui.set_disable(install, true);
            let (project, mc) = (hit.project_id.clone(), data::version_of(&add.instance).to_string());
            let (add, title) = (add.clone(), hit.title.clone());
            widgets::background(
                ui,
                move || modrinth::versions(&project, Some(&mc), "datapack", "fabric").ok(),
                move |ui, versions| {
                    let Some(newest) = versions.and_then(newest) else {
                        ui.set_disable(install, false);
                        let why = format!("{title} has no version for Minecraft {}.", data::version_of(&add.instance));
                        kit::inform(ui, AlertType::Error, "No compatible version", Some("No compatible version"), &why);
                        return;
                    };
                    let installed = add.installed.clone();
                    install_datapack_version(
                        ui,
                        &add.instance,
                        dir.clone(),
                        newest,
                        progress,
                        Rc::new(move |ui| {
                            if ui.exists(install) {
                                ui.set_text(install, "Added");
                            }
                            installed(ui);
                        }),
                    );
                },
            );
        });
    }
    let row = ui.hbox(12.0, &[icon, text, progress, install]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "friend-row");
    ui.install_tooltip(row, Tooltip::new(&hit.description));
    {
        let (add, id) = (add.clone(), hit.project_id.clone());
        project_detail::opens_page(
            ui,
            row,
            Rc::new(move |ui| {
                let open = add.open.borrow().clone();
                if let Some(open) = open {
                    open(ui, id.clone());
                }
            }),
        );
    }
    row
}

fn add_panel(ui: &mut Ui, instance: &Instance, installed: Done) -> (NodeId, Rc<AddPanel>) {
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Add datapacks from Modrinth");
    ui.add_class(search, "topbar-search-field");
    let hint = widgets::label(ui, "", &["t-muted"]);
    ui.set_wrap_text(hint, true);
    let results = ui.vbox(2.0, &[]);
    let scroll = ui.scroll_pane(Some(results));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let add = Rc::new(AddPanel { instance: instance.clone(), results, search, hint, generation: Cell::new(0), world: RefCell::new(None), installed, open: RefCell::default() });
    let debounce = ui.pause_transition(220.0);
    {
        let a = add.clone();
        ui.set_on_finished(debounce, move |ui| load_add(ui, &a));
        ui.listen(search, Prop::Text, move |ui, _| ui.play_from_start(debounce));
    }
    let panel = ui.vbox(10.0, &[search, hint, scroll]);
    ui.add_classes(panel, &["profile-section-panel", "add-panel"]);
    ui.set_padding(panel, (24.0, 14.0, 14.0, 14.0));
    ui.set_min_width(panel, 330.0);
    ui.set_pref_width(panel, 364.0);
    ui.set_max_width(panel, 364.0);
    glass::install(ui, panel, 24.0);
    load_add(ui, &add);
    (panel, add)
}

fn set_world(ui: &mut Ui, tab: &Rc<Tab>, world: Option<WorldInfo>) {
    let add = tab.add.borrow().clone();
    let Some(add) = add else { return };
    ui.set_text(add.hint, &match &world {
        None => "Datapacks are installed per world.".to_string(),
        Some(w) => format!("Installs into {}", super::worlds_tab::plain_name(&w.level_name)),
    });
    *add.world.borrow_mut() = world;
    load_add(ui, &add);
}

fn show_manage(ui: &mut Ui, tab: &Rc<Tab>) {
    let world = tab.world.borrow().clone();
    let Some(world) = world else { return };
    set_world(ui, tab, Some(world.clone()));
    let view = manage_view(ui, tab, &world);
    super::keep_scroll(ui, tab.container, view);
}

fn show_world_picker(ui: &mut Ui, tab: &Rc<Tab>) {
    set_world(ui, tab, None);
    let view = world_picker(ui, tab);
    ui.rebuild(tab.container, &[view]);
}

/// The worlds as cards (like the Worlds tab); a click opens that world's datapacks.
fn world_picker(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let title = widgets::label(ui, "Pick a world", &["panel-title"]);
    let saves = velo_core::instance::paths::saves_dir(&crate::app::app().env, data::id_of(&tab.instance));
    let worlds = scanner::list(&saves);
    let list = ui.vbox(0.0, &[]);
    if worlds.is_empty() {
        let none = widgets::label(ui, "No worlds yet. Play this profile in singleplayer once, then add datapacks here.", &["empty-state"]);
        ui.set_wrap_text(none, true);
        ui.add(list, none);
    } else {
        let flow = super::packs::card_flow(ui, list, 280.0);
        ui.add(list, flow);
        for world in worlds {
            let icon = world_icon(ui, &world);
            let name = widgets::label(ui, &super::worlds_tab::plain_name(&world.level_name), &["mod-card-title"]);
            ui.set_min_width(name, 0.0);
            ui.set_text_overrun(name, Overrun::Ellipsis);
            let dir = datapacks_dir(&tab.instance, &world);
            let packs = std::fs::read_dir(&dir).map_or(0, |d| d.flatten().filter(|e| e.file_name().to_string_lossy().ends_with(".zip")).count());
            let under = widgets::label(ui, &format!("{}  \u{b7}  {packs} datapack{}", super::worlds_tab::describe(&world), if packs == 1 { "" } else { "s" }), &["mod-stat"]);
            let text = ui.vbox(5.0, &[name, under]);
            ui.set_alignment(text, Pos::CenterLeft);
            ui.set_min_width(text, 0.0);
            ui.set_hgrow(text, Priority::Always);
            let chevron = icons::icon_width(ui, "chevron-right", 15.0, Rgba::web("#8F8B93"), 2.4);
            let card = ui.hbox(14.0, &[icon, text, chevron]);
            ui.set_alignment(card, Pos::CenterLeft);
            ui.add_class(card, "mod-card");
            ui.set_style(card, "-fx-padding: 12; -fx-cursor: hand;");
            ui.add(flow, card);
            let t = tab.clone();
            ui.on_mouse_clicked(card, move |ui, _| {
                *t.world.borrow_mut() = Some(world.clone());
                show_manage(ui, &t);
            });
        }
    }
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    ui.vbox(12.0, &[title, scroll])
}

fn manage_view(ui: &mut Ui, tab: &Rc<Tab>, world: &WorldInfo) -> NodeId {
    let back = {
        let t = tab.clone();
        kit::back_button(ui, "worlds", Some(Rc::new(move |ui| show_world_picker(ui, &t))))
    };
    let heading = widgets::label(ui, &super::worlds_tab::plain_name(&world.level_name), &["panel-title"]);
    ui.set_min_width(heading, 0.0);
    ui.set_text_overrun(heading, Overrun::Ellipsis);
    let dir = datapacks_dir(&tab.instance, world);
    let add = widgets::button(ui, "Add file", &["glass-button", "button-sm"]);
    {
        let (t, dir) = (tab.clone(), dir.clone());
        ui.on_action(add, move |ui, _| {
            let chooser = FileChooser::new("Choose datapack .zip files to add").filter("Datapack zip files", &["*.zip"]);
            let (t, dir) = (t.clone(), dir.clone());
            ui.show_open_multiple_dialog(chooser, move |ui, files| {
                if files.is_empty() {
                    return;
                }
                for file in &files {
                    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
                    if let Err(e) = std::fs::create_dir_all(&dir).and_then(|()| std::fs::copy(file, dir.join(&name)).map(|_| ())) {
                        let title = format!("Failed to add {name}");
                        kit::inform(ui, AlertType::Error, &title, Some(&title), &e.to_string());
                    }
                }
                show_manage(ui, &t);
            });
        });
    }
    let open = widgets::button(ui, "Folder", &["glass-button", "button-sm"]);
    {
        let dir = dir.clone();
        ui.on_action(open, move |ui, _| {
            // `openInFileManager` throws when the program can't be started: the dialog shows why
            if let Err(e) = std::fs::create_dir_all(&dir).and_then(|()| velo_system::open::open(&dir.to_string_lossy())) {
                kit::inform(ui, AlertType::Error, "Couldn't open folder", Some("Couldn't open folder"), &e.to_string());
            }
        });
    }
    let push = widgets::hspacer(ui);
    ui.set_min_width(add, USE_PREF_SIZE);
    ui.set_min_width(open, USE_PREF_SIZE);
    let header = ui.hbox(8.0, &[back, heading, push, add, open]);
    ui.set_alignment(header, Pos::CenterLeft);
    let list = ui.vbox(8.0, &[]);
    installed_list(ui, tab, list, &dir);
    // .zip files dropped anywhere on the world's page go into it
    ui.on_drag_over(tab.container, |_, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
        }
        e.consume();
    });
    {
        let (t, dir) = (tab.clone(), dir.clone());
        ui.on_drag_dropped(tab.container, move |ui, e| {
            let files: Vec<PathBuf> = e.files.iter().filter(|f| f.to_string_lossy().to_lowercase().ends_with(".zip")).cloned().collect();
            e.set_drop_completed(!files.is_empty());
            e.consume();
            if t.world.borrow().is_none() || files.is_empty() {
                return;
            }
            for file in &files {
                let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
                if let Err(e) = std::fs::create_dir_all(&dir).and_then(|()| std::fs::copy(file, dir.join(&name)).map(|_| ())) {
                    kit::inform(ui, AlertType::Error, &format!("Failed to add {name}"), None, &e.to_string());
                }
            }
            show_manage(ui, &t);
        });
    }
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    ui.vbox(10.0, &[header, scroll])
}

fn installed_list(ui: &mut Ui, tab: &Rc<Tab>, list: NodeId, dir: &Path) {
    ui.rebuild(list, &[]);
    let _ = std::fs::create_dir_all(dir);
    let mut files: Vec<PathBuf> = match std::fs::read_dir(dir) {
        Ok(d) => d.flatten().map(|e| e.path()).filter(|p| p.is_file() && p.to_string_lossy().ends_with(".zip")).collect(),
        Err(e) => {
            let m = message_label(ui, &format!("Couldn't read folder: {e}"));
            ui.add(list, m);
            return;
        }
    };
    files.sort_by_key(|p| p.file_name().map(|n| n.to_string_lossy().into_owned()));
    if files.is_empty() {
        let m = message_label(ui, "No datapacks in this world yet - add one from the right.");
        ui.add(list, m);
        return;
    }
    let known = datapacks::as_map(datapacks::load_all(dir));
    for file in files {
        let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let row = file_row(ui, tab, dir, &file, known.get(&name).cloned());
        ui.add(list, row);
    }
}

fn file_row(ui: &mut Ui, tab: &Rc<Tab>, dir: &Path, file: &Path, asset: Option<DatapackAsset>) -> NodeId {
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let icon = icon_view(ui, asset.as_ref().and_then(|a| a.icon_url.as_deref()), 40.0);
    let title = ui.label(&asset.as_ref().and_then(|a| a.title.clone()).unwrap_or_else(|| name.clone()));
    ui.set_font(title, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(title, text_color());
    let meta = match &asset {
        Some(a) => format!("v{}", a.version_number.clone().unwrap_or_default()),
        None => "Not from Modrinth".into(),
    };
    let meta = widgets::label(ui, &meta, &["version-tag"]);
    ui.set_text_fill(meta, text_color());
    let info = ui.vbox(2.0, &[title, meta]);
    ui.set_hgrow(info, Priority::Always);
    let remove = ui.button("Remove");
    {
        let (t, dir, file, name) = (tab.clone(), dir.to_path_buf(), file.to_path_buf(), name.clone());
        ui.on_action(remove, move |ui, _| {
            // best-effort
            let _ = std::fs::remove_file(&file);
            let _ = datapacks::forget(&dir, &name);
            show_manage(ui, &t);
        });
    }
    let row = ui.hbox(12.0, &[icon, info, remove]);
    ui.add_class(row, "mod-row");
    ui.set_alignment(row, Pos::CenterLeft);
    if let Some(project) = asset.as_ref().and_then(|a| a.project_id.clone()) {
        let t = tab.clone();
        project_detail::opens_page(ui, row, Rc::new(move |ui| show_detail(ui, &t, project.clone())));
    }
    row
}

fn show_detail(ui: &mut Ui, tab: &Rc<Tab>, project_id: String) {
    let world = tab.world.borrow().clone();
    let Some(world) = world else {
        // no world picked yet: the page is there to read, installing asks for a world
        let back: Done = {
            let t = tab.clone();
            Rc::new(move |ui| show_world_picker(ui, &t))
        };
        let mc = data::version_of(&tab.instance).to_string();
        let ask: Rc<dyn Fn(&mut Ui, ProjectVersion)> = Rc::new(|ui, _| kit::inform(ui, AlertType::Information, "Pick a world first", None, "Datapacks are installed per world: go back, open a world and add it there."));
        project_detail::show_with(ui, tab.container, project_id, "datapack", mc, back, ask);
        return;
    };
    let loading = skeleton_more::detail(ui);
    ui.rebuild(tab.container, &[loading]);
    let dir = datapacks_dir(&tab.instance, &world);
    let (p, mc) = (project_id.clone(), data::version_of(&tab.instance).to_string());
    let tour = crate::app::app().tour && !crate::gate_flow::network();
    let t = tab.clone();
    let d = dir.clone();
    widgets::background(
        ui,
        move || {
            if tour {
                return None;
            }
            let detail = modrinth::project(&p)?;
            let versions = modrinth::versions(&p, Some(&mc), "datapack", "fabric").unwrap_or_default();
            let installed: Vec<String> = datapacks::load_all(&d).into_iter().filter_map(|a| a.version_id).collect();
            Some((detail, versions, installed))
        },
        move |ui, found| {
            if !ui.exists(t.container) {
                return;
            }
            let Some((detail, versions, installed)) = found else {
                let m = message_label(ui, "Couldn't load datapack details.");
                ui.rebuild(t.container, &[m]);
                return;
            };
            let back: Done = {
                let t = t.clone();
                Rc::new(move |ui| show_manage(ui, &t))
            };
            let on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)> = {
                let (t, dir, project_id) = (t.clone(), dir.clone(), project_id.clone());
                Rc::new(move |ui, version| {
                    let progress = ui.progress_bar(0.0);
                    let (t2, id) = (t.clone(), project_id.clone());
                    install_datapack_version(ui, &t.instance, dir.clone(), version, progress, Rc::new(move |ui| show_detail(ui, &t2, id.clone())));
                })
            };
            let view = project_detail::build(ui, back, &detail, &versions, &installed, on_install);
            ui.rebuild(t.container, &[view]);
        },
    );
}

pub fn build(ui: &mut Ui, instance: &Instance) -> NodeId {
    let container = ui.stack(&[]);
    let tab = Rc::new(Tab { instance: instance.clone(), container, world: RefCell::new(None), add: RefCell::new(None) });
    let installed: Done = {
        let t = tab.clone();
        Rc::new(move |ui| show_manage(ui, &t))
    };
    let (panel, add) = add_panel(ui, instance, installed);
    {
        let t = tab.clone();
        *add.open.borrow_mut() = Some(Rc::new(move |ui, id| show_detail(ui, &t, id)));
    }
    *tab.add.borrow_mut() = Some(add);
    show_world_picker(ui, &tab);
    let main = ui.vbox(0.0, &[container]);
    ui.set_vgrow(container, Priority::Always);
    ui.add_class(main, "profile-section-panel");
    ui.set_padding(main, 14.0);
    glass::install(ui, main, 24.0);
    ui.set_hgrow(main, Priority::Always);
    ui.set_min_width(main, 0.0);
    let both = ui.hbox(14.0, &[main, panel]);
    ui.put_property(both, "velo.ownGlass", true);
    both
}
