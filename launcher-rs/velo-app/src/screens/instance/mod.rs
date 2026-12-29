//! `LauncherApp.showInstanceDetail` and `ui/InstanceDetailView`: the profile page - the list of profiles on the left
//! (`library::side`), and beside it the open profile: name, folder, settings and Play, a row of tabs and the section.
//! Sections are built the first time they are opened. The tabs are in the sibling modules.

mod addons_card;
mod changelog;
pub mod chips;
pub mod datapacks_tab;
pub mod install;
mod modpacks_tab;
pub mod paging;
pub mod packs;
pub mod project_detail;
mod schem_preview;
mod schematics_tab;
mod selection;
pub mod worlds_tab;

use crate::app::App;
use crate::{data, skeleton, widgets};
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use velo_core::data::installed_assets::Kind;
use velo_core::instance::Instance;
use velo_ui::prelude::*;
use velo_ui::ui_motion::EASE_OUT;

thread_local! {
    /// Which section was open last, per profile (kept while the launcher runs).
    static LAST_SECTION: RefCell<HashMap<String, String>> = RefCell::default();
}

/// `showInstanceDetail(instance)`.
pub fn show(app: &Rc<App>, ui: &mut Ui, instance: &Instance) {
    // the saved profile, not an older copy: a rebuild after a rename or a settings change shows what is there now
    let instance = velo_core::instance::store::load_all(&app.env).into_iter().find(|i| i.id == instance.id).unwrap_or_else(|| instance.clone());
    let shown = instance.clone();
    app.set_current_page_with(Rc::new(move |ui| {
        let app = crate::app::app();
        let there = velo_core::instance::store::load_all(&app.env).iter().any(|i| i.id == shown.id);
        if there {
            show(&app, ui, &shown);
        } else {
            crate::screens::library::show(&app, ui);
        }
    }));
    app.focus_launch_target(ui, &instance);
    // page state (grey backdrop, glass tint) first, then the page: the other order restyled the whole window
    if app.active_page() != "library" {
        app.set_active_page(ui, "library");
    }
    let main = build(ui, &instance);
    crate::screens::library::present(app, ui, Some(data::id_of(&instance)), main);
}

/// The profile page with the Doctor open.
pub fn show_doctor(ui: &mut Ui, instance: &Instance) {
    LAST_SECTION.with(|l| l.borrow_mut().insert(data::id_of(instance).to_string(), "Doctor".to_string()));
    show(&crate::app::app(), ui, instance);
}

/// Where the Play button of the header sends the profile (`InstanceDetailView.play`).
fn play(ui: &mut Ui, instance: &Instance) {
    let app = crate::app::app();
    app.focus_launch_target(ui, instance);
    app.set_launch_override(None);
    app.navigate(ui, "home");
    if let Some(bar) = app.launch_bar() {
        crate::launch::play_current(&app, ui, bar.play_button(), bar.progress(), bar.status_label());
    }
}

/// As many as the section lists, so the tab and the list agree.
fn user_file_count(folder: &std::path::Path) -> usize {
    std::fs::read_dir(folder).map_or(0, |d| d.flatten().filter(|e| e.path().is_file()).count())
}

fn folder_count(folder: &std::path::Path) -> usize {
    std::fs::read_dir(folder).map_or(0, |d| d.flatten().filter(|e| e.path().is_dir()).count())
}

fn tool_button(ui: &mut Ui, icon: &str, tip: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 19.0, Rgba::web("#F5F3EE"));
    let button = ui.button("");
    ui.set_graphic(button, Some(glyph));
    ui.add_class(button, "pf-tool");
    ui.set_max_height(button, USE_PREF_SIZE);
    widgets::tooltip(ui, button, tip);
    button
}

/// `InstanceDetailView.build(owner, instance, theme, onBack)`: the open profile, without the list beside it.
fn build(ui: &mut Ui, instance: &Instance) -> NodeId {
    let app = crate::app::app();
    let overlay_host = ui.stack(&[]);
    ui.set_pick_on_bounds(overlay_host, false);
    let id = data::id_of(instance).to_string();

    // ---- header ----
    let title = widgets::label(ui, data::name_of(instance), &["pf-title"]);
    ui.set_min_width(title, 0.0);
    ui.set_text_overrun(title, Overrun::Ellipsis);
    let version = widgets::label(ui, data::version_of(instance), &["pf-version"]);
    ui.set_min_width(version, USE_PREF_SIZE);
    widgets::tooltip(ui, version, "Minecraft version");
    let folder = tool_button(ui, "folder", "Open the profile's folder");
    {
        let id = id.clone();
        ui.on_action(folder, move |ui, _| {
            let dir = velo_core::instance::paths::game_dir(&crate::app::app().env, &id);
            match std::fs::create_dir_all(&dir) {
                Ok(()) => widgets::open_external(&dir.to_string_lossy()),
                Err(e) => crate::screens::kit::inform(ui, AlertType::Error, "Couldn't open folder", None, &e.to_string()),
            }
        });
    }
    let settings = tool_button(ui, "settings", "Profile settings");
    {
        let instance = instance.clone();
        ui.on_action(settings, move |ui, _| {
            let changed: Rc<dyn Fn(&mut Ui)> = {
                let instance = instance.clone();
                Rc::new(move |ui| show(&crate::app::app(), ui, &instance))
            };
            crate::screens::instance_settings::show_in(ui, instance.clone(), changed);
        });
    }
    let play_glyph = icons::icon(ui, "play", 15.0, Rgba::WHITE);
    let play_button = ui.button("Play");
    ui.set_graphic(play_button, Some(play_glyph));
    ui.add_class(play_button, "pf-play");
    ui.set_min_width(play_button, USE_PREF_SIZE);
    ui.set_max_height(play_button, USE_PREF_SIZE);
    {
        let instance = instance.clone();
        ui.on_action(play_button, move |ui, _| play(ui, &instance));
    }
    let push = widgets::hspacer(ui);
    let head = ui.hbox(8.0, &[title, version, push, folder, settings, play_button]);
    ui.set_alignment(head, Pos::CenterLeft);
    ui.set_margin(version, (8.0, 0.0, 0.0, 6.0));

    // ---- sections ----
    let section_host = ui.stack(&[]);
    ui.set_hgrow(section_host, Priority::Always);
    let built: Rc<RefCell<HashMap<String, NodeId>>> = Rc::default();
    let names = ["Mods", "Resource packs", "Shaders", "Schematics", "Worlds", "Datapacks", "Modpacks", "Doctor"];
    let counts: HashMap<&str, usize> = HashMap::from([
        ("Mods", user_file_count(&velo_core::instance::paths::mods_dir(&app.env, &id))),
        ("Resource packs", user_file_count(&velo_core::instance::paths::resource_packs_dir(&app.env, &id))),
        ("Shaders", user_file_count(&velo_core::instance::paths::shader_packs_dir(&app.env, &id))),
        ("Schematics", schematics_tab::count(instance)),
        ("Worlds", folder_count(&velo_core::instance::paths::saves_dir(&app.env, &id))),
        ("Doctor", 0),
    ]);
    let tabs = ui.hbox(4.0, &[]);
    ui.set_alignment(tabs, Pos::CenterLeft);
    ui.add_class(tabs, "pf-tabs");
    let mut nav_buttons: Vec<(String, NodeId, Option<NodeId>)> = Vec::new();
    for name in names {
        let (button, badge) = nav_button(ui, name, counts.get(name).copied());
        ui.add(tabs, button);
        nav_buttons.push((name.to_string(), button, badge));
    }
    let nav_buttons = Rc::new(nav_buttons);
    let rust = crate::screens::rust_note::RustNote::new(ui, show_doctor);
    rust.set(ui, Some(instance));
    // the counts stay live: every list refresh recounts, and a watch catches what changes the folders from elsewhere
    let watched: Vec<(std::path::PathBuf, NodeId, bool)> = {
        let badge = |name: &str| nav_buttons.iter().find(|(n, ..)| n == name).and_then(|(.., b)| *b);
        let mut w = Vec::new();
        for (name, folder, pack) in [
            ("Mods", velo_core::instance::paths::mods_dir(&app.env, &id), true),
            ("Resource packs", velo_core::instance::paths::resource_packs_dir(&app.env, &id), true),
            ("Shaders", velo_core::instance::paths::shader_packs_dir(&app.env, &id), true),
            ("Worlds", velo_core::instance::paths::saves_dir(&app.env, &id), false),
        ] {
            if let Some(b) = badge(name) {
                w.push((folder, b, pack));
            }
        }
        w
    };
    for (folder, badge, pack) in &watched {
        if *pack {
            let (folder2, badge) = (folder.clone(), *badge);
            packs::on_folder_count(folder.clone(), Rc::new(move |ui| set_count_badge(ui, badge, user_file_count(&folder2))));
        }
    }
    {
        let stamps: Vec<std::cell::Cell<u64>> = watched.iter().map(|(f, ..)| std::cell::Cell::new(packs::folder_stamp(f))).collect();
        let (rust, shown) = (rust.clone(), instance.clone());
        let watch = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| {
            for ((folder, badge, pack), last) in watched.iter().zip(&stamps) {
                let now = packs::folder_stamp(folder);
                if now == last.replace(now) {
                    continue;
                }
                rust.set(ui, Some(&shown));
                set_count_badge(ui, *badge, if *pack { user_file_count(folder) } else { folder_count(folder) });
                if *pack {
                    packs::folder_changed(ui, folder, now);
                }
            }
        })]);
        ui.set_cycle_count(watch, INDEFINITE);
        ui.listen(tabs, Prop::Scene, move |ui, s| {
            if ui.window_of(s).is_some() {
                ui.play(watch);
            } else {
                ui.stop_animation(watch);
            }
        });
    }

    // ---- what the Doctor found: a number on its tab, and one line above the mods ----
    let note_title = widgets::label(ui, "", &["pf-note-title"]);
    ui.set_min_width(note_title, USE_PREF_SIZE);
    let note_text = widgets::label(ui, "", &["pf-note-text"]);
    ui.set_min_width(note_text, 0.0);
    ui.set_text_overrun(note_text, Overrun::Ellipsis);
        let note_show = widgets::button(ui, "Show", &["pf-note-show"]);
    ui.set_min_width(note_show, USE_PREF_SIZE);
    let note_icon = icons::icon_width(ui, "warning", 14.0, Rgba::web("#ffb84d"), 2.2);
    let note = ui.hbox(9.0, &[note_icon, note_title, note_text, note_show]);
    ui.set_alignment(note, Pos::CenterLeft);
    ui.add_class(note, "pf-note");
    ui.set_shown(note, false);
    let found: Rc<std::cell::Cell<usize>> = Rc::default();
    let apply: Rc<dyn Fn(&mut Ui, usize, String)> = {
        let badge = nav_buttons.iter().find(|(n, ..)| n == "Doctor").and_then(|(.., b)| *b);
        let (found, id) = (found.clone(), id.clone());
        Rc::new(move |ui, serious, first| {
            found.set(serious);
            if let Some(badge) = badge.filter(|b| ui.exists(*b)) {
                set_count_badge(ui, badge, serious);
                ui.set_shown(badge, serious > 0);
            }
            if ui.exists(note) {
                ui.set_text(note_title, &if serious == 1 { "Doctor found 1 problem".to_string() } else { format!("Doctor found {serious} problems") });
                ui.set_text(note_text, &first);
                let on_mods = LAST_SECTION.with(|l| l.borrow().get(&id).is_none_or(|n| n == "Mods"));
                ui.set_shown(note, serious > 0 && on_mods);
            }
        })
    };

    // the section builders
    let build_section: Rc<dyn Fn(&mut Ui, &str) -> NodeId> = {
        let (instance, built, host, apply) = (instance.clone(), built.clone(), overlay_host, apply.clone());
        Rc::new(move |ui, name| {
            let instance = &instance;
            match name {
                "Mods" => packs::build(ui, instance, Kind::Mod, host),
                "Resource packs" => packs::build(ui, instance, Kind::ResourcePack, host),
                "Shaders" => packs::build(ui, instance, Kind::ShaderPack, host),
                "Worlds" => worlds_tab::build(ui, instance),
                "Datapacks" => datapacks_tab::build(ui, instance),
                "Schematics" => schematics_tab::build(ui, instance, host),
                "Modpacks" => modpacks_tab::build(ui, instance, host),
                _ => {
                    let built = built.clone();
                    let reported = instance.clone();
                    let (apply, id) = (apply.clone(), data::id_of(instance).to_string());
                    let host = crate::screens::doctor_panel::Host {
                        shown: Rc::new(move |ui, d| {
                            let (serious, first) = crate::screens::library::serious(d);
                            crate::screens::library::remember_problems(&id, serious, &first);
                            apply(ui, serious, first);
                        }),
                        // the other sections were built before the fixes: they're rebuilt when opened next
                        fixed: Rc::new(move |_, _| built.borrow_mut().retain(|k, _| k == "Doctor")),
                        report: Rc::new(move |ui, d| {
                            let ctx = velo_doctor::context::Context::new(crate::app::app().env.clone());
                            let data = velo_doctor::doctor::report_data(&ctx, &reported, Some(d));
                            let subject = d.issues.first().map_or_else(|| data::name_of(&reported).to_string(), |i| i.title.clone());
                            crate::screens::bug_report::show_for(ui, Some(reported.clone()), Some(&format!("Doctor couldn't fix: {subject}")), None, Some(data));
                        }),
                    };
                    crate::screens::doctor_panel::section(ui, instance, host)
                }
            }
        })
    };
    // the line under the open tab: its own node, so it can travel from one tab to the next
    let line = ui.region();
    ui.add_class(line, "pf-underline");
    ui.set_managed(line, false);
    ui.set_mouse_transparent(line, true);
    let strip = ui.stack(&[tabs, line]);
    let underline = underline(tabs, line, nav_buttons.clone(), id.clone());
    for (_, button, _) in nav_buttons.iter() {
        // a count changing moves the tabs behind it
        let underline = underline.clone();
        ui.listen(*button, Prop::Width, move |ui, _| {
            let underline = underline.clone();
            ui.run_later(move |ui| underline(ui, false));
        });
    }
    let open: Rc<dyn Fn(&mut Ui, &str)> = {
        let underline = underline.clone();
        let (id, nav_buttons, built, host, build_section, found) = (id.clone(), nav_buttons.clone(), built.clone(), section_host, build_section.clone(), found.clone());
        Rc::new(move |ui, name| {
            let before = LAST_SECTION.with(|l| l.borrow_mut().insert(id.clone(), name.to_string()));
            // the new section comes from the side its tab is on
            let at = |n: &str| nav_buttons.iter().position(|(t, ..)| t == n);
            let way = match (before.as_deref().and_then(at), at(name)) {
                (Some(a), Some(b)) if a != b => Some(if b > a { 1.0 } else { -1.0 }),
                _ => None,
            };
            for (n, b, _) in nav_buttons.iter() {
                ui.toggle_class(*b, "snav-active", n == name);
            }
            ui.set_shown(note, name == "Mods" && found.get() > 0);
            let known = built.borrow().get(name).copied().filter(|n| ui.exists(*n));
            match known {
                Some(node) => {
                    ui.set_children(host, &[node]);
                    underline(ui, way.is_some());
                    if let Some(way) = way {
                        crate::shell::motion::slide_in(ui, node, SECTION_SLIDE * way);
                    }
                }
                None => {
                    // built at once: a skeleton in between stood still while the page moved, then the section popped in
                    let made = build_section(ui, name);
                    built.borrow_mut().insert(name.to_string(), made);
                    ui.rebuild(host, &[made]);
                    let underline = underline.clone();
                    match way {
                        // building took one long frame: both move once the section has been painted
                        Some(way) => crate::shell::motion::slide_in_painted(ui, made, SECTION_SLIDE * way, move |ui| underline(ui, true)),
                        None => ui.run_later(move |ui| underline(ui, false)),
                    }
                }
            }
        })
    };
    for (name, button, _) in nav_buttons.iter() {
        let (open, name) = (open.clone(), name.clone());
        ui.on_action(*button, move |ui, _| open(ui, &name));
    }
    {
        let open = open.clone();
        ui.on_action(note_show, move |ui, _| open(ui, "Doctor"));
    }

    ui.set_vgrow(section_host, Priority::Always);
    // glass for the chrome (name and tabs), a solid sheet for the content
    let chrome = ui.vbox(10.0, &[head, strip]);
    ui.add_class(chrome, "pf-chrome");
    let body = ui.vbox(12.0, &[rust.node, note, section_host]);
    ui.add_class(body, "pf-body");
    ui.set_vgrow(body, Priority::Always);
    let root = ui.vbox(0.0, &[chrome, body]);
    ui.add_class(root, "pf-main");
    let first = LAST_SECTION.with(|l| l.borrow().get(&id).cloned()).unwrap_or_else(|| "Mods".into());
    let badge = nav_buttons.iter().find(|(n, ..)| n == "Doctor").and_then(|(.., b)| *b);
    if let Some(badge) = badge {
        ui.set_shown(badge, false);
    }
    let arriving = crate::app::app().page_body(ui, "pf-main").is_none() && !crate::shell::motion::off();
    if arriving {
        // coming to the page: it shows at once, the list is built when it has been painted
        for (name, button, _) in nav_buttons.iter() {
            ui.toggle_class(*button, "snav-active", *name == first);
        }
        let waiting = crate::screens::skeleton_more::grid(ui, 6, 260.0, 96.0);
        ui.set_children(section_host, &[waiting]);
        let (open, built) = (open.clone(), built.clone());
        ui.after_first_frame(move |ui| {
            // (unless a tab was picked in the meantime)
            if ui.exists(section_host) && built.borrow().is_empty() {
                open(ui, &first);
                if let Some(section) = ui.children(section_host).first().copied() {
                    crate::shell::motion::popover(ui, section);
                }
            }
        });
    } else {
        open(ui, &first);
    }
    crate::screens::library::problems(ui, instance, move |ui, serious, first| apply(ui, serious, first));
    ui.stack(&[root, overlay_host])
}

/// How far a section travels when its tab is picked.
const SECTION_SLIDE: f64 = 44.0;

/// Puts `line` under the open tab, travelling there when `travel` is set.
fn underline(tabs: NodeId, line: NodeId, buttons: Rc<Vec<(String, NodeId, Option<NodeId>)>>, id: String) -> Rc<dyn Fn(&mut Ui, bool)> {
    let running: Rc<Cell<Option<AnimationId>>> = Rc::default();
    Rc::new(move |ui, travel| {
        if !ui.exists(line) {
            return;
        }
        let name = LAST_SECTION.with(|l| l.borrow().get(&id).cloned());
        let Some(&(_, button, _)) = name.and_then(|name| buttons.iter().find(|(n, ..)| *n == name)) else { return };
        let to = (ui.layout_x(tabs) + ui.layout_x(button), ui.width(button));
        let y = ui.layout_y(tabs) + ui.layout_y(button) + ui.height(button) - 2.0;
        if let Some(old) = running.take() {
            ui.stop_animation(old);
            ui.dispose_animation(old);
        }
        let from = (ui.layout_x(line), ui.width(line));
        if !travel || from.1 <= 0.0 || crate::shell::motion::off() {
            ui.resize_relocate(line, to.0, y, to.1, 2.0);
            return;
        }
        let at = Rc::new(Cell::new(0.0));
        let got = at.clone();
        let set = move |ui: &mut Ui, t: f64| {
            got.set(t);
            ui.resize_relocate(line, from.0 + (to.0 - from.0) * t, y, from.1 + (to.1 - from.1) * t, 2.0);
        };
        let target = Target::Double(Rc::new(set), Rc::new(move |_: &Ui| at.get()));
        let slide = ui.timeline(vec![KeyFrame::new(320.0, vec![KeyValue::eased(target, 1.0, EASE_OUT)])]);
        running.set(Some(slide));
        ui.play(slide);
    })
}

/// One tab of the profile page: the name, and how many there are.
fn nav_button(ui: &mut Ui, name: &str, count: Option<usize>) -> (NodeId, Option<NodeId>) {
    let button = ui.button(name);
    ui.set_classes(button, &["button", "snav", "no-motion"]);
    ui.set_min_width(button, USE_PREF_SIZE);
    let badge = count.map(|c| {
        let badge = widgets::label(ui, &c.to_string(), &["snav-count"]);
        if name == "Doctor" {
            ui.add_class(badge, "pf-warn");
        }
        ui.set_graphic(button, Some(badge));
        ui.set_content_display(button, ContentDisplay::Right);
        ui.set_graphic_text_gap(button, 7.0);
        badge
    });
    (button, badge)
}

fn set_count_badge(ui: &mut Ui, badge: NodeId, count: usize) {
    if ui.exists(badge) {
        ui.set_text(badge, &count.to_string());
    }
}

/// `ScrollKeeper.setAll(container, view)`: the new view takes the old one's scroll positions.
pub fn keep_scroll(ui: &mut Ui, container: NodeId, view: NodeId) {
    crate::shell::scroll_keeper::set_all(ui, container, view);
}
