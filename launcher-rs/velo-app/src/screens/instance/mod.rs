//! `LauncherApp.showInstanceDetail` and `ui/InstanceDetailView`: the profile page - icon, name and versions in the top
//! bar, a row of tabs (Mods ... Modpacks) with the Doctor's state at its end, and the open section below.
//! Sections are built the first time they are opened. The tabs are in the sibling modules.

mod addons_card;
mod changelog;
pub mod chips;
pub mod datapacks_tab;
pub mod install;
mod modpacks_tab;
pub mod packs;
pub mod project_detail;
mod schematics_tab;
mod selection;
pub mod worlds_tab;

use crate::app::App;
use crate::{data, skeleton, widgets};
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_core::data::installed_assets::Kind;
use velo_core::instance::Instance;
use velo_ui::glass::glass;
use velo_ui::prelude::*;

thread_local! {
    /// Which section was open last, per profile (kept while the launcher runs).
    static LAST_SECTION: RefCell<HashMap<String, String>> = RefCell::default();
}

/// `showInstanceDetail(instance)`.
pub fn show(app: &Rc<App>, ui: &mut Ui, instance: &Instance) {
    let back_to_library = app.active_page() == "library";
    let back: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        let app = crate::app::app();
        if back_to_library {
            crate::screens::library::show(&app, ui);
        } else {
            crate::screens::home::show(&app, ui);
        }
    });
    let shown = instance.clone();
    app.set_current_page_with(Rc::new(move |ui| show(&crate::app::app(), ui, &shown)));
    app.focus_launch_target(ui, instance);
    // page state (grey backdrop, glass tint) first, then the page: the other order restyled the whole window
    if app.active_page() != "library" {
        app.set_active_page(ui, "library");
    }
    let (page, header) = build(ui, instance, back);
    app.set_content(ui, page);
    // the profile's row sits high up, in the top bar's line, on a slim banner of the Home scene
    app.shell().top_bar.set_page(ui, Some(header));
    ui.set_padding(app.content(), (10.0, 32.0, 22.0, 32.0));
    app.shell().backdrop.set_plain_top(ui, 68.0);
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

fn user_file_count(folder: &std::path::Path) -> usize {
    let Ok(dir) = std::fs::read_dir(folder) else { return 0 };
    dir.flatten()
        .filter(|e| e.path().is_file())
        .map(|e| packs::enabled_name(&e.file_name().to_string_lossy()))
        .filter(|n| !n.starts_with("velo-client-") && !n.starts_with("fabric-api-") && !n.starts_with("velo-addons-"))
        .count()
}

fn folder_count(folder: &std::path::Path) -> usize {
    std::fs::read_dir(folder).map_or(0, |d| d.flatten().filter(|e| e.path().is_dir()).count())
}

/// `InstanceDetailView.build(owner, instance, theme, onBack)`: the page, and the header's two parts for the top bar.
pub fn build(ui: &mut Ui, instance: &Instance, back_to: Rc<dyn Fn(&mut Ui)>) -> (NodeId, (NodeId, NodeId)) {
    let app = crate::app::app();
    let overlay_host = ui.stack(&[]);
    ui.set_pick_on_bounds(overlay_host, false);
    let id = data::id_of(instance).to_string();
    let mc = data::version_of(instance).to_string();

    // ---- banner ----
    let arrow = icons::icon_width(ui, "arrow-left", 16.0, Rgba::web("#E4E4E8"), 2.2);
    let back = ui.button("");
    ui.set_graphic(back, Some(arrow));
    ui.add_class(back, "icon-button");
    ui.set_style(back, "-fx-background-radius: 999; -fx-border-radius: 999;");
    widgets::tooltip(ui, back, "Back");
    let back_cb = back_to.clone();
    ui.on_action(back, move |ui, _| back_cb(ui));
    let icon = widgets::instance_icon(ui, instance, 36.0);
    let icon_box = ui.stack(&[icon]);
    ui.set_style(icon_box, "-fx-border-color: rgba(255,255,255,0.1); -fx-border-radius: 10; -fx-background-radius: 10;");
    let title = widgets::label(ui, data::name_of(instance), &["t-title-sm"]);
    // the design chip: "MC" small, the version, a chevron - opens the version switcher
    let mc_kind = widgets::label(ui, "MC", &["chip-kind"]);
    let mc_value = widgets::label(ui, &mc, &["chip-value"]);
    let chevron = icons::icon_width(ui, "chevron-down", 12.0, Rgba::WHITE, 2.4);
    let mc_content = ui.hbox(6.0, &[mc_kind, mc_value, chevron]);
    ui.set_alignment(mc_content, Pos::CenterLeft);
    let mc_chip = ui.label("");
    ui.set_graphic(mc_chip, Some(mc_content));
    ui.add_class(mc_chip, "header-chip");
    widgets::tooltip(ui, mc_chip, "Switch Minecraft version");
    {
        let (instance, back_to, host) = (instance.clone(), back_to.clone(), overlay_host);
        ui.on_mouse_clicked(mc_chip, move |ui, _| crate::screens::version_migration::popover(ui, mc_chip, host, &instance, back_to.clone()));
    }
    let loader = chips::loader_chip(ui, instance);
    let chip_row = ui.hbox(8.0, &[mc_chip, loader]);
    ui.set_alignment(chip_row, Pos::CenterLeft);
    // one line, everything centred: name, then the version chips
    ui.set_min_width(title, 0.0);
    ui.set_margin(chip_row, (0.0, 0.0, 0.0, 4.0));
    ui.set_min_width(chip_row, USE_PREF_SIZE);
    // everything else about the profile (graphics, sandbox, memory, sharing, deleting) is in one panel
    let gear = icons::icon(ui, "settings", 18.0, Rgba::web("#E4E4E8"));
    let settings = ui.button("");
    ui.set_graphic(settings, Some(gear));
    ui.add_classes(settings, &["icon-button", "glass-button"]);
    widgets::tooltip(ui, settings, "Profile settings");
    {
        let (instance, back_to) = (instance.clone(), back_to.clone());
        ui.on_action(settings, move |ui, _| crate::screens::instance_settings::show_in(ui, instance.clone(), back_to.clone()));
    }
    let play_glyph = icons::icon(ui, "play", 15.0, Rgba::WHITE);
    let play_button = ui.button("Play");
    ui.set_graphic(play_button, Some(play_glyph));
    ui.add_class(play_button, "header-play");
    ui.set_style(play_button, "-fx-min-height: 38; -fx-pref-height: 38; -fx-background-radius: 12;");
    // the round back button and the square settings button at the same height as Play
    for node in [back, icon_box, settings] {
        ui.set_max_height(node, USE_PREF_SIZE);
    }
    ui.set_min_width(play_button, USE_PREF_SIZE);
    {
        let instance = instance.clone();
        ui.on_action(play_button, move |ui, _| play(ui, &instance));
    }
    let left = ui.hbox(12.0, &[back, icon_box, title, chip_row]);
    ui.set_alignment(left, Pos::CenterLeft);
    ui.set_min_width(left, 0.0);
    let right = ui.hbox(10.0, &[settings, play_button]);
    ui.set_alignment(right, Pos::CenterRight);
    ui.set_margin(right, (0.0, 6.0, 0.0, 0.0));

    // ---- sections ----
    let section_host = ui.stack(&[]);
    ui.set_hgrow(section_host, Priority::Always);
    let built: Rc<RefCell<HashMap<String, NodeId>>> = Rc::default();
    let names = ["Mods", "Resource packs", "Shaders", "Worlds", "Datapacks", "Schematics", "Modpacks"];
    let counts: HashMap<&str, usize> = HashMap::from([
        ("Mods", user_file_count(&velo_core::instance::paths::mods_dir(&app.env, &id))),
        ("Resource packs", user_file_count(&velo_core::instance::paths::resource_packs_dir(&app.env, &id))),
        ("Shaders", user_file_count(&velo_core::instance::paths::shader_packs_dir(&app.env, &id))),
        ("Worlds", folder_count(&velo_core::instance::paths::saves_dir(&app.env, &id))),
    ]);
    let nav = ui.hbox(4.0, &[]);
    ui.set_alignment(nav, Pos::CenterLeft);
    ui.add_class(nav, "profile-tabs");
    ui.set_style(nav, "-fx-padding: 0 0 6 0;");
    let mut nav_buttons: Vec<(String, NodeId, Option<NodeId>)> = Vec::new();
    for name in names {
        let (button, badge) = nav_button(ui, name, counts.get(name).copied());
        ui.add(nav, button);
        nav_buttons.push((name.to_string(), button, badge));
    }
    let nav_buttons = Rc::new(nav_buttons);
    // the rail counts stay live: every list refresh recounts, and a watch catches what changes the folders from elsewhere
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
        let watch = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| {
            for ((folder, badge, pack), last) in watched.iter().zip(&stamps) {
                let now = packs::folder_stamp(folder);
                if now == last.replace(now) {
                    continue;
                }
                set_count_badge(ui, *badge, if *pack { user_file_count(folder) } else { folder_count(folder) });
                if *pack {
                    packs::folder_changed(ui, folder, now);
                }
            }
        })]);
        ui.set_cycle_count(watch, INDEFINITE);
        ui.listen(nav, Prop::Scene, move |ui, s| {
            if ui.window_of(s).is_some() {
                ui.play(watch);
            } else {
                ui.stop_animation(watch);
            }
        });
    }
    // the section builders
    let status = DoctorStatus::new(ui);
    let build_section: Rc<dyn Fn(&mut Ui, &str) -> NodeId> = {
        let (instance, built, host) = (instance.clone(), built.clone(), overlay_host);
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
                    let host = crate::screens::doctor_panel::Host {
                        shown: Rc::new(move |ui, d| {
                            let serious = d.issues.iter().filter(|i| i.severity != velo_doctor::diagnosis::Severity::Tip).count();
                            status.set(ui, serious);
                        }),
                        // the other sections were built before the fixes: they're rebuilt when opened next
                        fixed: Rc::new(move |_, _| built.borrow_mut().retain(|k, _| k == "Doctor")),
                        report: Rc::new(move |ui, d| {
                            let ctx = velo_doctor::context::Context::new(crate::app::app().env.clone());
                            let data = velo_doctor::doctor::report_data(&ctx, &reported, Some(d));
                            let subject = d.issues.first().map_or_else(|| data::name_of(&reported).to_string(), |i| i.title.clone());
                            crate::screens::bug_report::show(ui, Some(&format!("Doctor couldn't fix: {subject}")), None, Some(data));
                        }),
                    };
                    crate::screens::doctor_panel::section(ui, instance, host)
                }
            }
        })
    };
    let open: Rc<dyn Fn(&mut Ui, &str)> = {
        let (id, nav_buttons, built, host, build_section) = (id.clone(), nav_buttons.clone(), built.clone(), section_host, build_section.clone());
        Rc::new(move |ui, name| {
            LAST_SECTION.with(|l| l.borrow_mut().insert(id.clone(), name.to_string()));
            for (n, b, _) in nav_buttons.iter() {
                ui.toggle_class(*b, "snav-active", n == name);
            }
            ui.toggle_class(status.button, "snav-active", name == "Doctor");
            let known = built.borrow().get(name).copied().filter(|n| ui.exists(*n));
            match known {
                Some(node) => {
                    ui.set_children(host, &[node]);
                    crate::shell::motion::popover(ui, node);
                }
                None => {
                    let loading = skeleton::list(ui, 4);
                    ui.rebuild(host, &[loading]);
                    let (id, name, built, build_section) = (id.clone(), name.to_string(), built.clone(), build_section.clone());
                    ui.run_later(move |ui| {
                        let section = build_section(ui, &name);
                        let made = glassed(ui, section);
                        built.borrow_mut().insert(name.clone(), made);
                        if LAST_SECTION.with(|l| l.borrow().get(&id).is_some_and(|n| *n == name)) {
                            ui.rebuild(host, &[made]);
                            crate::shell::motion::popover(ui, made);
                        }
                    });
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
        ui.on_action(status.button, move |ui, _| open(ui, "Doctor"));
    }
    status.check(ui, instance);
    let push = widgets::hspacer(ui);
    ui.add_all(nav, &[push, status.button]);
    let section_panel = ui.vbox(0.0, &[section_host]);
    ui.set_vgrow(section_host, Priority::Always);
    ui.set_vgrow(section_panel, Priority::Always);
    let root = ui.vbox(8.0, &[nav, section_panel]);
    let first = LAST_SECTION.with(|l| l.borrow().get(&id).cloned()).unwrap_or_else(|| "Mods".into());
    open(ui, &first);
    (ui.stack(&[root, overlay_host]), (left, right))
}

/// A section that doesn't bring its own glass panels sits in one (pack sections have two: list + Add).
fn glassed(ui: &mut Ui, section: NodeId) -> NodeId {
    if ui.has_property(section, "velo.ownGlass") {
        return section;
    }
    let panel = ui.vbox(0.0, &[section]);
    ui.set_vgrow(section, Priority::Always);
    ui.add_class(panel, "profile-section-panel");
    ui.set_padding(panel, 16.0);
    glass::install(ui, panel, 24.0);
    panel
}

/// One tab of the profile page: the name, and how many there are.
fn nav_button(ui: &mut Ui, name: &str, count: Option<usize>) -> (NodeId, Option<NodeId>) {
    let button = ui.button(name);
    ui.set_classes(button, &["button", "snav", "no-motion"]);
    ui.set_min_width(button, USE_PREF_SIZE);
    let badge = count.map(|c| {
        let badge = widgets::label(ui, &c.to_string(), &["snav-count"]);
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

/// The profile check at the end of the tab row: a dot and a few words, which open the Doctor.
#[derive(Clone, Copy)]
struct DoctorStatus {
    button: NodeId,
    square: NodeId,
}

impl DoctorStatus {
    fn new(ui: &mut Ui) -> Self {
        let square = widgets::region(ui, &["status-square", "status-square-off"]);
        let button = ui.button("Checking...");
        ui.set_classes(button, &["button", "snav", "no-motion"]);
        ui.set_graphic(button, Some(square));
        ui.set_graphic_text_gap(button, 8.0);
        ui.set_min_width(button, USE_PREF_SIZE);
        widgets::tooltip(ui, button, "Open the Doctor");
        Self { button, square }
    }

    fn set(self, ui: &mut Ui, serious: usize) {
        if !ui.exists(self.button) {
            return;
        }
        ui.remove_class(self.square, "status-square-off");
        ui.remove_class(self.square, "status-square-request");
        if serious > 0 {
            ui.add_class(self.square, "status-square-request");
        }
        ui.set_text(self.button, &match serious {
            0 => "Ready to play".to_string(),
            1 => "1 thing to fix".to_string(),
            n => format!("{n} things to fix"),
        });
    }

    fn check(self, ui: &mut Ui, instance: &Instance) {
        let env = crate::app::app().env.clone();
        let checked = instance.clone();
        widgets::background(
            ui,
            move || {
                let ctx = velo_doctor::context::Context::new(env);
                velo_doctor::doctor::check(&ctx, &checked).ok()
            },
            move |ui, diagnosis| {
                let Some(d) = diagnosis else { return };
                self.set(ui, d.issues.iter().filter(|i| i.severity != velo_doctor::diagnosis::Severity::Tip).count());
            },
        );
    }
}

/// `ScrollKeeper.setAll(container, view)`: the new view takes the old one's scroll positions.
pub fn keep_scroll(ui: &mut Ui, container: NodeId, view: NodeId) {
    crate::shell::scroll_keeper::set_all(ui, container, view);
}
