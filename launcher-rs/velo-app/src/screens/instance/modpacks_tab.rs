//! `ui/ModpacksTabView`: the modpack applied to the profile, and browsing Modrinth to apply another one.

use super::install::{self, InstallPlan};
use super::packs::{format_count, icon_view, text_color};
use super::worlds_tab::message_label;
use crate::screens::kit;
use crate::{data, widgets};
use std::cell::Cell;
use std::rc::Rc;
use velo_core::data::applied_modpack::{self, AppliedModpack};
use velo_core::instance::Instance;
use velo_core::modrinth::{self, ProjectVersion, SearchHit};
use velo_ui::prelude::*;

struct Tab {
    instance: Instance,
    container: NodeId,
    host: NodeId,
}

fn show_status(ui: &mut Ui, tab: &Rc<Tab>) {
    let view = status_view(ui, tab);
    super::keep_scroll(ui, tab.container, view);
}

fn show_browse(ui: &mut Ui, tab: &Rc<Tab>) {
    let view = browse_view(ui, tab);
    super::keep_scroll(ui, tab.container, view);
}

fn subtitle_like(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["section-subtitle"]);
    ui.set_text_fill(l, text_color());
    ui.set_wrap_text(l, true);
    l
}

fn status_view(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let root = ui.vbox(14.0, &[]);
    match applied_modpack::load(&crate::app::app().env, data::id_of(&tab.instance)) {
        Some(modpack) => {
            let icon = icon_view(ui, modpack.icon_url.as_deref(), 56.0);
            let title = ui.label(modpack.title.as_deref().unwrap_or(""));
            ui.set_font(title, FontSpec::new("Geist", 15.0).weight(700));
            ui.set_text_fill(title, text_color());
            let version = widgets::label(ui, &format!("Currently applied - v{}", modpack.version_number.clone().unwrap_or_default()), &["version-tag"]);
            ui.set_text_fill(version, text_color());
            let info = ui.vbox(4.0, &[title, version]);
            ui.set_hgrow(info, Priority::Always);
            let change = widgets::button(ui, "Change Modpack...", &["title-menu-button", "title-menu-button-primary", "button-compact"]);
            let t = tab.clone();
            ui.on_action(change, move |ui, _| show_browse(ui, &t));
            let card = ui.hbox(14.0, &[icon, info, change]);
            ui.add_class(card, "mod-row");
            ui.set_alignment(card, Pos::CenterLeft);
            let note = subtitle_like(ui, "Installing a different modpack (or updating this one) overwrites this profile's mods and config with the new pack's own.");
            ui.add_all(root, &[card, note]);
        }
        None => {
            let note = subtitle_like(
                ui,
                "No modpack applied to this profile yet. Browsing below installs one - it fully replaces this profile's current mods and config with the pack's own, so this is best done on a fresh profile.",
            );
            let browse = widgets::button(ui, "Browse Modpacks", &["title-menu-button", "title-menu-button-primary"]);
            let t = tab.clone();
            ui.on_action(browse, move |ui, _| show_browse(ui, &t));
            ui.add_all(root, &[note, browse]);
        }
    }
    root
}

fn browse_view(ui: &mut Ui, tab: &Rc<Tab>) -> NodeId {
    let back = {
        let t = tab.clone();
        kit::back_button(ui, "", Some(Rc::new(move |ui| show_status(ui, &t))))
    };
    let heading = ui.label(&format!("Browse modpacks for Minecraft {}", data::version_of(&tab.instance)));
    ui.set_font(heading, FontSpec::new("Geist", 15.0).weight(700));
    ui.set_text_fill(heading, text_color());
    let top = ui.hbox(10.0, &[back, heading]);
    ui.set_alignment(top, Pos::CenterLeft);
    let query = ui.text_field("");
    ui.set_prompt_text(query, "Search modpacks...");
    ui.set_hgrow(query, Priority::Always);
    let sort = ui.combo_box(&["Relevance", "Downloads", "Follows", "Newest", "Recently updated"]);
    ui.select_index(sort, Some(0));
    let search = ui.button("Search");
    let search_row = ui.hbox(8.0, &[query, sort, search]);
    let results = ui.flow(14.0, 14.0, &[]);
    let load_more = widgets::button(ui, "Load More", &["button-compact"]);
    ui.set_max_width(load_more, MAX);
    ui.set_shown(load_more, false);
    let column = ui.vbox(14.0, &[results, load_more]);
    let scroll = ui.scroll_pane(Some(column));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let root = ui.vbox(14.0, &[top, search_row, scroll]);
    ui.set_vgrow(root, Priority::Always);

    let offset = Rc::new(Cell::new(0usize));
    // older searches' answers are dropped
    let generation = Rc::new(Cell::new(0u64));
    let load_page: Rc<dyn Fn(&mut Ui)> = {
        let (tab, offset, generation) = (tab.clone(), offset.clone(), generation.clone());
        Rc::new(move |ui| {
            let first = offset.get() == 0;
            let (request, request_offset) = (generation.get(), offset.get());
            let text = ui.get_text(query);
            ui.set_disable(load_more, true);
            let sort_index = match ui.selected_index(sort) {
                Some(1) => "downloads",
                Some(2) => "follows",
                Some(3) => "newest",
                Some(4) => "updated",
                _ => "relevance",
            };
            let mc = data::version_of(&tab.instance).to_string();
            let (tab, offset, generation) = (tab.clone(), offset.clone(), generation.clone());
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
                        ui.rebuild(results, &[]);
                        if hits.is_empty() {
                            let l = message_label(ui, "No results.");
                            ui.add(results, l);
                            ui.set_shown(load_more, false);
                            return;
                        }
                    }
                    for hit in &hits {
                        let card = card(ui, &tab, hit);
                        ui.add(results, card);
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
            // `InstanceDetailView.loadingLabel`: skeleton cards in the shape of the result cards
            let loading = crate::screens::skeleton_more::grid(ui, 8, 190.0, 230.0);
            ui.rebuild(results, &[loading]);
            ui.set_shown(load_more, false);
            load_page(ui);
        })
    };
    {
        let load_page = load_page.clone();
        ui.on_action(load_more, move |ui, _| load_page(ui));
    }
    for node in [search, query] {
        let run = run.clone();
        ui.on_action(node, move |ui, _| run(ui));
    }
    {
        let run = run.clone();
        ui.listen(sort, Prop::Value, move |ui, _| run(ui));
    }
    run(ui);
    root
}

fn card(ui: &mut Ui, tab: &Rc<Tab>, hit: &SearchHit) -> NodeId {
    let icon = icon_view(ui, hit.icon_url.as_deref(), 64.0);
    let title = ui.label(&hit.title);
    ui.set_font(title, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(title, text_color());
    ui.set_wrap_text(title, true);
    ui.set_alignment(title, Pos::Center);
    ui.set_max_width(title, 170.0);
    let author = if hit.author.trim().is_empty() { String::new() } else { format!("  \u{b7}  by {}", hit.author) };
    let downloads = widgets::label(ui, &format!("{} downloads{author}", format_count(hit.downloads)), &["version-tag"]);
    ui.set_text_fill(downloads, text_color());
    let spacer = ui.vbox(0.0, &[]);
    ui.set_vgrow(spacer, Priority::Always);
    let progress = ui.progress_bar(0.0);
    ui.set_max_width(progress, MAX);
    ui.set_shown(progress, false);
    let apply = widgets::button(ui, "Apply...", &["button-compact"]);
    ui.set_max_width(apply, MAX);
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
                let (tab2, hit3) = (tab.clone(), hit.clone());
                let confirm: Rc<dyn Fn(&mut Ui, InstallPlan)> = Rc::new(move |ui, plan| {
                    confirm_overwrite(ui, &tab2, &hit3, plan.version, apply, progress);
                });
                install::show_version_picker(ui, tab.host, &tab.instance, &hit.title, versions, None, None, confirm);
            },
        );
    });
    let card = ui.vbox(8.0, &[icon, title, downloads, spacer, progress, apply]);
    ui.add_class(card, "search-card");
    ui.set_pref_width(card, 190.0);
    ui.set_min_height(card, 230.0);
    ui.set_max_height(card, 230.0);
    ui.set_alignment(card, Pos::TopCenter);
    card
}

fn confirm_overwrite(ui: &mut Ui, tab: &Rc<Tab>, hit: &SearchHit, version: ProjectVersion, apply: NodeId, progress: NodeId) {
    let pack = hit.title.clone();
    let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
    dialog.title = format!("Apply {pack}?");
    dialog.header_text = Some("This replaces this profile's mods and config".into());
    dialog.content_text = Some(format!(
        "Applying \"{pack}\" overwrites this profile's current mods folder and any config files the pack ships with its own. This can't be undone automatically. Continue?"
    ));
    let (tab, hit) = (tab.clone(), hit.clone());
    ui.show_alert(crate::app::app().shell().win, dialog, move |ui, result| {
        if !result.is_some_and(|b| b == ButtonType::ok()) {
            ui.set_disable(apply, false);
            return;
        }
        apply_modpack(ui, &tab, &hit, version.clone(), apply, progress);
    });
}

fn apply_modpack(ui: &mut Ui, tab: &Rc<Tab>, hit: &SearchHit, version: ProjectVersion, apply: NodeId, progress: NodeId) {
    ui.set_progress(progress, 0.0);
    ui.set_shown(progress, true);
    let env = crate::app::app().env.clone();
    let id = data::id_of(&tab.instance).to_string();
    let handle = std::sync::Mutex::new(ui.handle());
    let (tab, hit) = (tab.clone(), hit.clone());
    widgets::background(
        ui,
        move || {
            let sink = |fraction: f64| handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_progress(progress, fraction));
            velo_core::modpack::apply(&env, &id, &version, &sink).map_err(|e| e.to_string())?;
            let applied = AppliedModpack {
                project_id: Some(hit.project_id.clone()),
                version_id: Some(version.id.clone()),
                title: Some(hit.title.clone()),
                version_number: version.version_number.clone(),
                icon_url: hit.icon_url.clone(),
                ..Default::default()
            };
            applied_modpack::save(&env, &id, &applied).map_err(|e| e.to_string())
        },
        move |ui, result| {
            if ui.exists(progress) {
                ui.set_shown(progress, false);
            }
            match result {
                Ok(()) => {
                    ui.set_text(apply, "Applied");
                    show_status(ui, &tab);
                }
                Err(e) => {
                    kit::inform(ui, AlertType::Error, "Couldn't apply modpack", Some("Couldn't apply modpack"), &e);
                    ui.set_disable(apply, false);
                }
            }
        },
    );
}

pub fn build(ui: &mut Ui, instance: &Instance, overlay_host: NodeId) -> NodeId {
    let container = ui.stack(&[]);
    ui.set_padding(container, (14.0, 4.0, 4.0, 4.0));
    let tab = Rc::new(Tab { instance: instance.clone(), container, host: overlay_host });
    show_status(ui, &tab);
    container
}
