//! `ui/ModpacksTabView`: browsing Modrinth for modpacks and adding them to the profile - as many as wanted, each adds
//! its mods next to what is there.

use super::install::{self, InstallPlan};
use super::packs::{format_count, icon_view, text_color};
use super::worlds_tab::message_label;
use crate::screens::kit;
use crate::{data, widgets};
use std::cell::Cell;
use std::rc::Rc;
use velo_core::data::applied_modpack;
use velo_core::instance::Instance;
use velo_core::modrinth::{self, ProjectVersion, SearchHit};
use velo_ui::prelude::*;

struct Tab {
    instance: Instance,
    container: NodeId,
    host: NodeId,
}

const CARD_MIN: f64 = 300.0;

/// The pack this profile has (if any) over the catalogue.
fn show_status(ui: &mut Ui, tab: &Rc<Tab>) {
    let view = browse_view(ui, tab);
    super::keep_scroll(ui, tab.container, view);
}

/// The places the .mrpack format allows downloads from.
const PACK_HOSTS: [&str; 4] = ["cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com"];

/// The packs added to a profile, oldest first (with the one an earlier launcher applied).
fn added_packs(instance: &Instance) -> Vec<String> {
    let env = &crate::app::app().env;
    let id = data::id_of(instance);
    let file = env.instance_dir(id).join("velo-modpacks.json");
    let mut names: Vec<String> = std::fs::read_to_string(file).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default();
    if let Some(first) = applied_modpack::load(env, id).and_then(|p| p.title) {
        if !names.contains(&first) {
            names.insert(0, first);
        }
    }
    names
}

fn remember_pack(env: &velo_core::env::Env, id: &str, name: &str) {
    let file = env.instance_dir(id).join("velo-modpacks.json");
    let mut names: Vec<String> = std::fs::read_to_string(&file).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default();
    if !names.iter().any(|n| n == name) {
        names.push(name.to_string());
        if let Ok(text) = serde_json::to_string(&names) {
            let _ = std::fs::write(file, text);
        }
    }
}

enum Source {
    Version(ProjectVersion),
    File(std::path::PathBuf),
}

/// Adds a pack's mods to the profile with a progress screen, then says what happened.
fn add_pack(ui: &mut Ui, tab: &Rc<Tab>, name: String, source: Source) {
    let label = widgets::label(ui, &format!("Adding {name}"), &["ps-label"]);
    let progress = ui.progress_bar(0.0);
    ui.set_pref_width(progress, 320.0);
    let waiting = ui.vbox(12.0, &[label, progress]);
    ui.set_alignment(waiting, Pos::Center);
    ui.rebuild(tab.container, &[waiting]);
    let env = crate::app::app().env.clone();
    let id = data::id_of(&tab.instance).to_string();
    let handle = std::sync::Mutex::new(ui.handle());
    let tab = tab.clone();
    widgets::background(
        ui,
        move || {
            let sink = |fraction: f64| handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_progress(progress, fraction));
            let added = match source {
                Source::Version(version) => velo_core::modpack::add_version(&env, &id, &version, &sink),
                Source::File(file) => velo_core::modpack::add(&env, &id, &file, &sink),
            }
            .map_err(|e| e.to_string())?;
            remember_pack(&env, &id, &name);
            Ok((name, added.added, added.skipped))
        },
        move |ui, result: Result<(String, usize, usize), String>| {
            if !ui.exists(tab.container) {
                return;
            }
            show_status(ui, &tab);
            match result {
                Ok((name, added, skipped)) => {
                    let already = if skipped == 0 { String::new() } else { format!(", {skipped} you already had") };
                    crate::shell::toasts::show(ui, tab.container, "check", "#3DDC97", &format!("{name}: added {added}{already}"));
                }
                Err(e) => kit::inform(ui, AlertType::Error, "Couldn't add the modpack", Some("Couldn't add the modpack"), &e),
            }
        },
    );
}

/// A .mrpack from disk (picked or dropped). It only asks first when something about it is unusual.
fn import_file(ui: &mut Ui, tab: &Rc<Tab>, file: std::path::PathBuf) {
    let index = match velo_core::modpack::read_index(&file) {
        Ok(index) => index,
        Err(e) => {
            kit::inform(ui, AlertType::Error, "Couldn't read the modpack", None, &e.to_string());
            return;
        }
    };
    let name = index.name.clone().unwrap_or_else(|| file.file_stem().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default());
    let mut warnings = Vec::new();
    let profile = data::version_of(&tab.instance);
    if let Some(wanted) = index.minecraft_version().filter(|v| *v != profile) {
        warnings.push(format!("The pack is made for Minecraft {wanted}, this profile is {profile}: its mods may not start."));
    }
    let mut strangers: Vec<String> = index
        .files
        .iter()
        .flat_map(|f| f.downloads.clone().unwrap_or_default())
        .filter_map(|url| url.split("://").nth(1).and_then(|rest| rest.split(['/', '?', '#']).next()).map(str::to_string))
        .filter(|host| !PACK_HOSTS.contains(&host.as_str()))
        .collect();
    strangers.sort();
    strangers.dedup();
    if !strangers.is_empty() {
        strangers.truncate(4);
        warnings.push(format!("It downloads from sites modpacks don't normally use ({}). Only continue if you trust this file.", strangers.join(", ")));
    }
    if warnings.is_empty() {
        add_pack(ui, tab, name, Source::File(file));
        return;
    }
    let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
    dialog.title = format!("Add {name}?");
    dialog.header_text = Some(format!("Add \"{name}\" anyway?"));
    dialog.content_text = Some(warnings.join("\n\n"));
    let tab = tab.clone();
    ui.show_alert(crate::app::app().shell().win, dialog, move |ui, result| {
        if result.is_some_and(|b| b == ButtonType::ok()) && ui.exists(tab.container) {
            add_pack(ui, &tab, name.clone(), Source::File(file.clone()));
        }
    });
}

fn applied_banner(ui: &mut Ui, tab: &Rc<Tab>) -> Option<NodeId> {
    let names = added_packs(&tab.instance);
    if names.is_empty() {
        return None;
    }
    let line = widgets::label(ui, &format!("In this profile:  {}", names.join("  \u{b7}  ")), &["mod-stat"]);
    ui.set_min_width(line, 0.0);
    ui.set_text_overrun(line, Overrun::Ellipsis);
    Some(line)
}

fn browse_view(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let query = ui.text_field("");
    ui.set_prompt_text(query, &format!("Search modpacks for {}", data::version_of(&tab.instance)));
    ui.set_hgrow(query, Priority::Always);
    const SORTS: [(&str, &str); 5] = [("Most downloaded", "downloads"), ("Relevance", "relevance"), ("Most followed", "follows"), ("Newest", "newest"), ("Recently updated", "updated")];
    let sorted: Rc<Cell<usize>> = Rc::default();
    let sort = widgets::button(ui, SORTS[0].0, &["glass-button"]);
    let chevron = icons::icon_width(ui, "chevron-down", 12.0, Rgba::web("#A9A9B3"), 2.2);
    ui.set_graphic(sort, Some(chevron));
    ui.set_content_display(sort, ContentDisplay::Right);
    ui.set_graphic_text_gap(sort, 8.0);
    ui.set_min_width(sort, 160.0);
    let import = widgets::button(ui, "Import .mrpack", &["glass-button"]);
    ui.set_min_width(import, USE_PREF_SIZE);
    {
        let tab = tab.clone();
        ui.on_action(import, move |ui, _| {
            let chooser = FileChooser::new("Choose a modpack").filter("Modrinth modpack", &["*.mrpack"]);
            let tab = tab.clone();
            ui.show_open_dialog(chooser, move |ui, picked| {
                if let Some(file) = picked {
                    import_file(ui, &tab, file);
                }
            });
        });
    }
    let search_row = ui.hbox(8.0, &[query, sort, import]);
    ui.set_alignment(search_row, Pos::CenterLeft);
    let results = ui.vbox(0.0, &[]);
    let load_more = widgets::button(ui, "Load more", &["glass-button"]);
    ui.set_max_width(load_more, MAX);
    ui.set_shown(load_more, false);
    let column = ui.vbox(12.0, &[results, load_more]);
    let scroll = ui.scroll_pane(Some(column));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let root = ui.vbox(10.0, &[search_row, scroll]);
    if let Some(banner) = applied_banner(ui, tab) {
        ui.insert(root, 0, banner);
    }
    ui.set_vgrow(root, Priority::Always);

    let offset = Rc::new(Cell::new(0usize));
    // older searches' answers are dropped
    let generation = Rc::new(Cell::new(0u64));
    let cards: Rc<Cell<Option<NodeId>>> = Rc::default();
    let seen: Rc<std::cell::RefCell<std::collections::HashSet<String>>> = Rc::default();
    let load_page: Rc<dyn Fn(&mut Ui)> = {
        let (tab, offset, generation, cards, sorted) = (tab.clone(), offset.clone(), generation.clone(), cards.clone(), sorted.clone());
        Rc::new(move |ui| {
            let first = offset.get() == 0;
            let (request, request_offset) = (generation.get(), offset.get());
            let text = ui.get_text(query);
            ui.set_disable(load_more, true);
            let sort_index = SORTS[sorted.get()].1;
            let mc = data::version_of(&tab.instance).to_string();
            let (tab, offset, generation, cards, seen) = (tab.clone(), offset.clone(), generation.clone(), cards.clone(), seen.clone());
            let tour = crate::app::app().tour && !crate::gate_flow::network();
            widgets::background(
                ui,
                move || {
                    if tour {
                        return Ok((Vec::new(), 0));
                    }
                    modrinth::search(&text, "modpack", Some(&mc), sort_index, request_offset, 30).map(|r| (r.hits, r.total)).map_err(|e| e.to_string())
                },
                move |ui, result| {
                    if request != generation.get() || request_offset != offset.get() || !ui.exists(results) {
                        return;
                    }
                    ui.set_disable(load_more, false);
                    let (hits, total) = match result {
                        Ok(r) => r,
                        Err(e) => {
                            if first {
                                let l = message_label(ui, &format!("Search failed: {e}"));
                                ui.rebuild(results, &[l]);
                            }
                            ui.set_shown(load_more, false);
                            return;
                        }
                    };
                    if first {
                        if hits.is_empty() {
                            let l = message_label(ui, "No results.");
                            ui.rebuild(results, &[l]);
                            ui.set_shown(load_more, false);
                            return;
                        }
                        let flow = super::packs::card_flow(ui, results, CARD_MIN);
                        ui.rebuild(results, &[flow]);
                        cards.set(Some(flow));
                    }
                    let Some(flow) = cards.get().filter(|f| ui.exists(*f)) else { return };
                    if first {
                        seen.borrow_mut().clear();
                    }
                    for hit in &hits {
                        // Modrinth's order shifts between two pages: nothing is listed twice
                        if seen.borrow_mut().insert(hit.project_id.clone()) {
                            let card = card(ui, &tab, hit);
                            ui.add(flow, card);
                        }
                    }
                    offset.set(offset.get() + hits.len());
                    let more = !hits.is_empty() && (offset.get() as i64) < total;
                    ui.set_shown(load_more, more);
                },
            );
        })
    };
    let run: Rc<dyn Fn(&mut Ui)> = {
        let (offset, generation, load_page) = (offset.clone(), generation.clone(), load_page.clone());
        Rc::new(move |ui| {
            generation.set(generation.get() + 1);
            offset.set(0);
            let loading = crate::screens::skeleton_more::grid(ui, 6, CARD_MIN, 150.0);
            ui.rebuild(results, &[loading]);
            ui.set_shown(load_more, false);
            load_page(ui);
        })
    };
    {
        let load_page = load_page.clone();
        ui.on_action(load_more, move |ui, _| load_page(ui));
    }
    // shortly after the last keystroke
    let debounce = ui.pause_transition(220.0);
    {
        let run = run.clone();
        ui.set_on_finished(debounce, move |ui| run(ui));
        ui.listen(query, Prop::Text, move |ui, _| ui.play_from_start(debounce));
    }
    {
        let items: Vec<MenuItem> = SORTS
            .iter()
            .enumerate()
            .map(|(i, (name, _))| {
                let (run, sorted) = (run.clone(), sorted.clone());
                MenuItem::new(name).action(move |ui| {
                    sorted.set(i);
                    ui.set_text(sort, SORTS[i].0);
                    run(ui);
                })
            })
            .collect();
        ui.on_action(sort, move |ui, _| {
            let b = ui.bounds_in_scene(sort);
            if let Some(win) = ui.window_of(sort) {
                ui.show_context_menu(win, &items, b.x, b.y + b.h + 4.0);
            }
        });
    }
    run(ui);
    root
}

fn card(ui: &mut Ui, tab: &Rc<Tab>, hit: &SearchHit) -> NodeId {
    let icon = icon_view(ui, hit.icon_url.as_deref(), 52.0);
    let title = widgets::label(ui, &hit.title, &["mod-card-title"]);
    ui.set_min_width(title, 0.0);
    ui.set_text_overrun(title, Overrun::Ellipsis);
    let author = widgets::label(ui, &if hit.author.trim().is_empty() { String::new() } else { format!("by {}", hit.author) }, &["mod-author"]);
    let names = ui.vbox(3.0, &[title, author]);
    ui.set_alignment(names, Pos::CenterLeft);
    ui.set_min_width(names, 0.0);
    ui.set_hgrow(names, Priority::Always);
    let head = ui.hbox(12.0, &[icon, names]);
    ui.set_alignment(head, Pos::CenterLeft);
    let about = widgets::label(ui, &hit.description, &["mod-card-text"]);
    ui.set_wrap_text(about, true);
    ui.set_text_overrun(about, Overrun::Ellipsis);
    ui.set_alignment(about, Pos::TopLeft);
    ui.set_min_height(about, 36.0);
    ui.set_pref_height(about, 36.0);
    ui.set_max_height(about, 36.0);
    let glyph = icons::icon(ui, "download", 12.0, Rgba::web("#8F8B93"));
    let downloads = widgets::label(ui, &format_count(hit.downloads), &["mod-stat"]);
    ui.set_graphic(downloads, Some(glyph));
    ui.set_graphic_text_gap(downloads, 5.0);
    let apply = widgets::button(ui, "Add", &["glass-button", "button-sm"]);
    ui.set_min_width(apply, USE_PREF_SIZE);
    let push = widgets::hspacer(ui);
    let foot = ui.hbox(8.0, &[downloads, push, apply]);
    ui.set_alignment(foot, Pos::CenterLeft);
    let page_tab = tab.clone();
    let (tab, hit2) = (tab.clone(), hit.clone());
    ui.on_action(apply, move |ui, _| {
        ui.set_disable(apply, true);
        let (project, mc) = (hit2.project_id.clone(), data::version_of(&tab.instance).to_string());
        let (tab, hit) = (tab.clone(), hit2.clone());
        widgets::background(
            ui,
            move || modrinth::versions(&project, Some(&mc), "modpack", "fabric").map_err(|e| e.to_string()),
            move |ui, result| {
                if !ui.exists(apply) {
                    return;
                }
                let versions = match result {
                    Ok(v) => v,
                    Err(e) => {
                        ui.set_disable(apply, false);
                        kit::inform(ui, AlertType::Error, "Couldn't load versions", Some("Couldn't load versions"), &e);
                        return;
                    }
                };
                if versions.is_empty() {
                    ui.set_disable(apply, false);
                    let why = format!("{} has no version published for Minecraft {} on Fabric.", hit.title, data::version_of(&tab.instance));
                    kit::inform(ui, AlertType::Error, "No compatible version", Some("No compatible version"), &why);
                    return;
                }
                ui.set_disable(apply, false);
                let (tab2, title) = (tab.clone(), hit.title.clone());
                let confirm: Rc<dyn Fn(&mut Ui, InstallPlan)> = Rc::new(move |ui, plan| {
                    add_pack(ui, &tab2, title.clone(), Source::Version(plan.version));
                });
                install::show_version_picker(ui, tab.host, &tab.instance, &hit.title, versions, None, None, confirm);
            },
        );
    });
    let card = ui.vbox(10.0, &[head, about, foot]);
    ui.add_class(card, "mod-card");
    let (tab, hit) = (page_tab, hit.clone());
    super::project_detail::opens_page(ui, card, Rc::new(move |ui| open_pack(ui, &tab, &hit)));
    card
}

fn open_pack(ui: &mut Ui, tab: &Rc<Tab>, hit: &SearchHit) {
    let Some(browse) = ui.children(tab.container).first().copied() else { return };
    let page = ui.stack(&[]);
    ui.add(tab.container, page);
    ui.set_shown(browse, false);
    let container = tab.container;
    let back: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        ui.remove(container, page);
        ui.dispose(page);
        ui.set_shown(browse, true);
    });
    let add: Rc<dyn Fn(&mut Ui, ProjectVersion)> = {
        let (tab, title) = (tab.clone(), hit.title.clone());
        Rc::new(move |ui, version| add_pack(ui, &tab, title.clone(), Source::Version(version)))
    };
    let mc = data::version_of(&tab.instance).to_string();
    super::project_detail::show_with(ui, page, hit.project_id.clone(), "modpack", mc, back, add);
}

pub fn build(ui: &mut Ui, instance: &Instance, overlay_host: NodeId) -> NodeId {
    let container = ui.stack(&[]);
    let tab = Rc::new(Tab { instance: instance.clone(), container, host: overlay_host });
    // a .mrpack dropped anywhere on the tab is imported
    ui.on_drag_over(container, |_, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
        }
        e.consume();
    });
    {
        let tab = tab.clone();
        ui.on_drag_dropped(container, move |ui, e| {
            let pack = e.files.iter().find(|f| f.to_string_lossy().to_lowercase().ends_with(".mrpack")).cloned();
            e.set_drop_completed(pack.is_some());
            e.consume();
            if let Some(file) = pack {
                import_file(ui, &tab, file);
            }
        });
    }
    show_status(ui, &tab);
    container
}
