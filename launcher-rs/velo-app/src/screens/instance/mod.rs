//! `LauncherApp.showInstanceDetail` and `ui/InstanceDetailView`: the profile page - a banner with the icon, name and
//! versions, a rail of sections on the left (Mods ... Doctor) and the open section on the right. Sections are built
//! the first time they are opened. The tabs are in the sibling modules.

mod addons_card;
mod changelog;
mod chips;
pub mod datapacks_tab;
pub mod install;
mod modpacks_tab;
pub mod packs;
pub mod project_detail;
mod schematics_tab;
mod selection;
pub mod worlds_tab;

use crate::app::App;
use crate::screens::kit;
use crate::{data, profiles, skeleton, widgets};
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

const RAIL_ICONS: [(&str, &str); 8] = [
    ("Mods", "box"),
    ("Resource packs", "image"),
    ("Shaders", "sun"),
    ("Worlds", "globe"),
    ("Datapacks", "file-code"),
    ("Schematics", "cube"),
    ("Modpacks", "package"),
    ("Doctor", "pulse"),
];

/// What the launcher adds to the page header (`InstanceDetailView.Header`).
pub struct Header {
    pub icon: NodeId,
    pub menu: Vec<MenuItem>,
    pub java_settings: Rc<dyn Fn(&mut Ui)>,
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
    let icon = widgets::instance_icon(ui, instance, 64.0);
    let edit_target = instance.clone();
    let _ = edit_target;
    let header = Header {
        icon,
        menu: profiles::menu_items(instance),
        java_settings: {
            let instance = instance.clone();
            Rc::new(move |ui| crate::screens::instance_settings::show(ui, instance.clone()))
        },
    };
    let shown = instance.clone();
    app.set_current_page_with(Rc::new(move |ui| show(&crate::app::app(), ui, &shown)));
    app.focus_launch_target(ui, instance);
    // page state (grey backdrop, glass tint) first, then the page: the other order restyled the whole window
    if app.active_page() != "library" {
        app.set_active_page(ui, "library");
    }
    let page = build(ui, instance, back, Some(header));
    app.set_content(ui, page);
    // the profile header sits on the Home scene, which flows into the grey below it
    app.shell().backdrop.set_plain_top(ui, 196.0);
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

/// `InstanceDetailView.build(owner, instance, theme, onBack, header)`.
pub fn build(ui: &mut Ui, instance: &Instance, back_to: Rc<dyn Fn(&mut Ui)>, header: Option<Header>) -> NodeId {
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
    let icon = match &header {
        Some(h) => h.icon,
        None => widgets::instance_icon(ui, instance, 64.0),
    };
    let icon_box = ui.stack(&[icon]);
    ui.set_style(icon_box, "-fx-border-color: rgba(255,255,255,0.1); -fx-border-radius: 16; -fx-background-radius: 16;");
    let title = widgets::label(ui, data::name_of(instance), &["t-title"]);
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
    let graphics = chips::graphics_toggle(ui, instance);
    let graphics_box = graphics.map(|toggle| {
        let label = widgets::label(ui, "GRAPHICS \u{b7} THIS PROFILE", &["home-card-note"]);
        let b = ui.vbox(4.0, &[label, toggle]);
        ui.set_alignment(b, Pos::CenterRight);
        b
    });
    let sandbox_box = {
        let toggle = chips::sandbox_toggle(ui, instance);
        let label = widgets::label(ui, "SANDBOX \u{b7} SAFE TESTING", &["home-card-note"]);
        let b = ui.vbox(4.0, &[label, toggle]);
        ui.set_alignment(b, Pos::CenterRight);
        b
    };
    let titles = ui.vbox(8.0, &[title, chip_row]);
    let header_spacer = widgets::hspacer(ui);
    let banner = ui.hbox(16.0, &[back, icon_box, titles, header_spacer, sandbox_box]);
    if let Some(g) = graphics_box {
        ui.add(banner, g);
    }
    ui.set_alignment(banner, Pos::CenterLeft);
    // the profile's own actions (version, Java, logs, folder) join the menu behind the "..." in the banner
    let mut menu_items = header.as_ref().map(|h| h.menu.clone()).unwrap_or_default();
    let mut profile_items = Vec::new();
    {
        let (instance, back_to, host) = (instance.clone(), back_to.clone(), overlay_host);
        profile_items.push(MenuItem::new("Change version").action(move |ui| {
            crate::screens::version_migration::show(ui, host, &instance, back_to.clone());
        }));
    }
    if let Some(h) = &header {
        let java = h.java_settings.clone();
        profile_items.push(MenuItem::new("Java & memory").action(move |ui| java(ui)));
    }
    let logs_id = id.clone();
    profile_items.push(MenuItem::new("Logs & crashes").action(move |ui| {
        let dir = velo_core::instance::paths::logs_dir(&crate::app::app().env, &logs_id);
        open_folder(ui, &dir, "Couldn't open logs");
    }));
    let folder_id = id.clone();
    profile_items.push(MenuItem::new("Open profile folder").action(move |ui| {
        let dir = velo_core::instance::paths::game_dir(&crate::app::app().env, &folder_id);
        open_folder(ui, &dir, "Couldn't open folder");
    }));
    if !menu_items.is_empty() {
        let more_glyph = icons::icon_width(ui, "more", 18.0, Rgba::web("#E4E4E8"), 3.0);
        let more = ui.button("");
        ui.set_graphic(more, Some(more_glyph));
        ui.add_class(more, "icon-button");
        menu_items.push(MenuItem::separator());
        menu_items.extend(profile_items);
        ui.add_class(more, "glass-button");
        widgets::tooltip(ui, more, "Profile options");
        ui.on_action(more, move |ui, _| {
            let b = ui.bounds_in_scene(more);
            if let Some(win) = ui.window_of(more) {
                ui.show_context_menu(win, &menu_items, b.x, b.y + b.h + 6.0);
            }
        });
        ui.add(banner, more);
    } else {
        let profile = ui.menu_button("Profile", profile_items);
        let glyph = icons::icon(ui, "sliders", 15.0, Rgba::web("#E4E4E8"));
        if let Some(words) = ui.menu_label(profile) {
            ui.set_graphic(words, Some(glyph));
        }
        ui.add_classes(profile, &["profile-menu", "glass-button"]);
        ui.set_min_width(profile, USE_PREF_SIZE);
        let at = ui.index_of(banner, header_spacer).map_or(0, |i| i + 1);
        ui.insert(banner, at, profile);
    }
    {
        let play_glyph = icons::icon(ui, "play", 15.0, Rgba::WHITE);
        let play_button = ui.button("Play");
        ui.set_graphic(play_button, Some(play_glyph));
        ui.add_class(play_button, "header-play");
        ui.set_min_width(play_button, USE_PREF_SIZE);
        let instance = instance.clone();
        ui.on_action(play_button, move |ui, _| play(ui, &instance));
        ui.add(banner, play_button);
    }
    ui.set_padding(banner, (20.0, 22.0, 20.0, 18.0));
    // the banner sits on its version's art, graded dark; unmanaged so the picture never feeds back into the banner's size
    let art = ui.image_view(None);
    ui.set_preserve_ratio(art, false);
    ui.set_opacity(art, 0.0);
    ui.set_managed(art, false);
    ui.set_mouse_transparent(art, true);
    {
        let follow = move |ui: &mut Ui, b: NodeId| {
            let (w, h) = (ui.width(b), ui.height(b));
            ui.set_fit_width(art, w);
            ui.set_fit_height(art, h);
        };
        ui.listen(banner, Prop::Width, follow);
        ui.listen(banner, Prop::Height, follow);
    }
    crate::screens::version_art::load(ui, &mc, move |ui, image| {
        if !ui.exists(art) {
            return;
        }
        ui.set_image(art, Some(image.clone()));
        // crop to the banner's shape so the picture isn't squashed (Java: art stays at opacity 0 until shown)
        let ratio = ui.width(banner).max(1.0) / ui.height(banner).max(1.0);
        crate::screens::version_art::crop(ui, art, &image, ratio);
    });
    let art_shade = widgets::region(ui, &["profile-banner-shade"]);
    ui.set_mouse_transparent(art_shade, true);
    let banner_box = ui.stack(&[art, art_shade, banner]);
    ui.add_class(banner_box, "profile-banner");
    widgets::follow_clip(ui, banner_box, 28.0);

    // ---- sections ----
    let section_host = ui.stack(&[]);
    ui.set_hgrow(section_host, Priority::Always);
    let built: Rc<RefCell<HashMap<String, NodeId>>> = Rc::default();
    let names = ["Mods", "Resource packs", "Shaders", "Worlds", "Datapacks", "Schematics", "Modpacks", "Doctor"];
    let counts: HashMap<&str, usize> = HashMap::from([
        ("Mods", user_file_count(&velo_core::instance::paths::mods_dir(&app.env, &id))),
        ("Resource packs", user_file_count(&velo_core::instance::paths::resource_packs_dir(&app.env, &id))),
        ("Shaders", user_file_count(&velo_core::instance::paths::shader_packs_dir(&app.env, &id))),
        ("Worlds", folder_count(&velo_core::instance::paths::saves_dir(&app.env, &id))),
    ]);
    let nav = ui.vbox(2.0, &[]);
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
    let doctor_badge: Rc<RefCell<Option<NodeId>>> = Rc::new(RefCell::new(nav_buttons.iter().find(|(n, ..)| n == "Doctor").and_then(|(.., b)| *b)));
    let build_section: Rc<dyn Fn(&mut Ui, &str) -> NodeId> = {
        let (instance, built, host, doctor_badge) = (instance.clone(), built.clone(), overlay_host, doctor_badge.clone());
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
                    let badge = doctor_badge.clone();
                    let reported = instance.clone();
                    let host = crate::screens::doctor_panel::Host {
                        shown: Rc::new(move |ui, d| {
                            let serious = d.issues.iter().filter(|i| i.severity != velo_doctor::diagnosis::Severity::Tip).count();
                            if let Some(b) = *badge.borrow() {
                                set_doctor_badge(ui, b, serious);
                            }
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
                ui.toggle_class(*b, "rail-active", n == name);
            }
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

    // the Doctor's badge fills in once its (cached, quick) check is done: a red count, or a green tick
    let check_card = profile_check(ui, instance, open.clone(), doctor_badge.clone());
    let rail_push = widgets::vspacer(ui);
    let rail = ui.vbox(2.0, &[nav, rail_push, check_card]);
    ui.add_class(rail, "profile-rail");
    ui.set_padding(rail, (10.0, 8.0, 10.0, 8.0));
    ui.set_min_width(rail, 208.0);
    ui.set_pref_width(rail, 208.0);
    ui.set_max_width(rail, 208.0);
    glass::install(ui, rail, 24.0);
    let section_panel = ui.vbox(0.0, &[section_host]);
    ui.set_vgrow(section_host, Priority::Always);
    ui.set_hgrow(section_panel, Priority::Always);
    let body = ui.hbox(14.0, &[rail, section_panel]);
    ui.set_vgrow(body, Priority::Always);
    let root = ui.vbox(14.0, &[banner_box, body]);
    let first = LAST_SECTION.with(|l| l.borrow().get(&id).cloned()).unwrap_or_else(|| "Mods".into());
    open(ui, &first);
    ui.stack(&[root, overlay_host])
}

fn open_folder(ui: &mut Ui, dir: &std::path::Path, error: &str) {
    match std::fs::create_dir_all(dir) {
        Ok(()) => widgets::open_external(&dir.to_string_lossy()),
        Err(e) => kit::inform(ui, AlertType::Error, error, None, &e.to_string()),
    }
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

/// One row of the profile rail: icon, name, count on the right (the Doctor's fills in once its check is done).
fn nav_button(ui: &mut Ui, name: &str, count: Option<usize>) -> (NodeId, Option<NodeId>) {
    let glyph_name = RAIL_ICONS.iter().find(|(n, _)| *n == name).map_or("box", |(_, i)| *i);
    let glyph = icons::icon(ui, glyph_name, 17.0, Rgba::web("#F4EFEE"));
    let text = widgets::label(ui, name, &["rail-text"]);
    let push = widgets::hspacer(ui);
    let badge = widgets::label(ui, &count.map(|c| c.to_string()).unwrap_or_default(), &["rail-count"]);
    ui.set_visible(badge, count.is_some());
    let content = ui.hbox(11.0, &[glyph, text, push, badge]);
    ui.set_alignment(content, Pos::CenterLeft);
    let button = ui.button("");
    ui.set_graphic(button, Some(content));
    ui.set_classes(button, &["button", "rail-item", "no-motion"]);
    ui.set_max_width(button, MAX);
    ui.listen(button, Prop::Width, move |ui, b| {
        let w = ui.width(b) - 22.0;
        ui.set_pref_width(content, w);
    });
    (button, Some(badge))
}

fn set_count_badge(ui: &mut Ui, badge: NodeId, count: usize) {
    if ui.exists(badge) {
        ui.set_text(badge, &count.to_string());
    }
}

/// The Doctor's count on its rail row: a red number, or a green tick.
fn set_doctor_badge(ui: &mut Ui, badge: NodeId, serious: usize) {
    if !ui.exists(badge) {
        return;
    }
    ui.set_text(badge, &if serious == 0 { "\u{2713}".to_string() } else { serious.to_string() });
    ui.remove_class(badge, "rail-count-ok");
    ui.remove_class(badge, "rail-count-bad");
    ui.add_class(badge, if serious == 0 { "rail-count-ok" } else { "rail-count-bad" });
    ui.set_visible(badge, true);
}

/// The "PROFILE CHECK" card under the rail (`profileAside`'s first card).
fn profile_check(ui: &mut Ui, instance: &Instance, open: Rc<dyn Fn(&mut Ui, &str)>, doctor_badge: Rc<RefCell<Option<NodeId>>>) -> NodeId {
    let title = widgets::label(ui, "PROFILE CHECK", &["aside-title"]);
    let square = widgets::region(ui, &["status-square", "status-square-off"]);
    let status = widgets::label(ui, "Checking...", &["aside-status"]);
    ui.set_graphic(status, Some(square));
    ui.set_graphic_text_gap(status, 9.0);
    let detail = widgets::label(ui, &format!("Mods, Java, memory and graphics are checked against {}.", data::version_of(instance)), &["aside-text"]);
    ui.set_wrap_text(detail, true);
    let doctor = widgets::button(ui, "Open the Doctor", &["glass-button", "button-sm"]);
    ui.set_max_width(doctor, MAX);
    ui.on_action(doctor, move |ui, _| open(ui, "Doctor"));
    let card = ui.vbox(10.0, &[title, status, detail, doctor]);
    ui.add_class(card, "aside-card");
    let env = crate::app::app().env.clone();
    let (checked, mc) = (instance.clone(), data::version_of(instance).to_string());
    widgets::background(
        ui,
        move || {
            let ctx = velo_doctor::context::Context::new(env);
            velo_doctor::doctor::check(&ctx, &checked).ok()
        },
        move |ui, diagnosis| {
            let Some(d) = diagnosis else { return };
            let serious = d.issues.iter().filter(|i| i.severity != velo_doctor::diagnosis::Severity::Tip).count();
            if !ui.exists(square) {
                return;
            }
            ui.remove_class(square, "status-square-off");
            if serious > 0 {
                ui.add_class(square, "status-square-request");
            }
            ui.set_text(status, &match serious {
                0 => "Ready to play".to_string(),
                1 => "1 thing to fix".to_string(),
                n => format!("{n} things to fix"),
            });
            ui.set_text(
                detail,
                &if serious == 0 { format!("Everything in this profile fits Minecraft {mc}.") } else { "The Doctor found what's wrong and can fix it in one click.".to_string() },
            );
            if let Some(b) = *doctor_badge.borrow() {
                set_doctor_badge(ui, b, serious);
            }
        },
    );
    card
}

/// `ScrollKeeper.setAll(container, view)`: the new view takes the old one's scroll positions.
pub fn keep_scroll(ui: &mut Ui, container: NodeId, view: NodeId) {
    crate::shell::scroll_keeper::set_all(ui, container, view);
}
