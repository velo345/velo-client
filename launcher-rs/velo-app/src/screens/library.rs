//! `LauncherApp.showLibrary` / `profileCard` / `installModpackProfile` and `ui/glass/ProfilesPanels`.

use crate::app::App;
use crate::shell::toasts;
use crate::{data, profiles, skeleton, widgets};
use std::cell::RefCell;
use std::rc::Rc;
use velo_core::instance::{builtin_icons, store, Icon, Instance};
use velo_core::modrinth::{self, SearchHit};
use velo_core::version::GameVersion;
use velo_doctor::diagnosis::Severity;
use velo_system::running;
use velo_ui::glass::glass;
use velo_ui::prelude::*;

thread_local! {
    /// `librarySearch`: kept between visits.
    static SEARCH: RefCell<String> = const { RefCell::new(String::new()) };
}

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    app.set_active_page(ui, "library");
    let mut all = data::instances(&app.env);
    let quick = data::quick_launch(&app.env);
    let last_played = |i: &Instance| data::last_launched(&quick, data::id_of(i));
    all.sort_by_key(|i| std::cmp::Reverse((last_played(i).unwrap_or(0), i.created_at_epoch_millis)));

    let title = widgets::label(ui, "Profiles", &["page-title"]);
    let spacer = widgets::hspacer(ui);
    let search = ui.text_field(&SEARCH.with(|s| s.borrow().clone()));
    ui.set_prompt_text(search, "Search profiles");
    ui.add_class(search, "topbar-search-field");
    ui.set_pref_width(search, 220.0);
    let import = ui.menu_button(
        "Import",
        vec![
            MenuItem::new("From a profile code (VELO-...)").action(|ui| crate::app::app().navigate(ui, "join-code")),
            MenuItem::new("From another client (Lunar, Modrinth...)").action(|ui| crate::app::app().navigate(ui, "client-import")),
            MenuItem::new("From a profile .zip").action(profiles::import),
        ],
    );
    let glyph = icons::icon(ui, "download", 15.0, Rgba::web("#E4E4E8"));
    // a MenuButton's graphic sits on its label
    if let Some(words) = ui.menu_label(import) {
        ui.set_graphic(words, Some(glyph));
    }
    ui.add_class(import, "glass-button");
    let create = ui.button("New profile");
    let plus = icons::icon_width(ui, "plus", 15.0, Rgba::WHITE, 2.4);
    ui.set_graphic(create, Some(plus));
    ui.add_class(create, "accent-pill");
    ui.on_action(create, |ui, _| crate::app::app().navigate(ui, "new-profile"));
    let header = ui.hbox(10.0, &[title, spacer, search, import, create]);
    ui.set_alignment(header, Pos::CenterLeft);

    let grid = ui.grid();
    ui.set_hgap(grid, 14.0);
    ui.set_vgap(grid, 14.0);
    let cards: Rc<Vec<(NodeId, String)>> = Rc::new(
        all.iter()
            .map(|instance| {
                let card = profile_card(app, ui, instance, last_played(instance));
                (card, format!("{} {}", data::name_of(instance).to_lowercase(), data::version_of(instance)))
            })
            .collect(),
    );
    let columns_for = |w: f64| (((w + 14.0) / 270.0) as usize).clamp(2, 4);
    let layout_grid: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        let query = SEARCH.with(|s| s.borrow().to_lowercase().trim().to_string());
        ui.set_children(grid, &[]);
        let columns = columns_for(ui.width(grid).max(600.0));
        let constraint = ColumnConstraints { percent_width: 100.0 / columns as f64, ..Default::default() };
        ui.set_column_constraints(grid, vec![constraint; columns]);
        let mut i = 0;
        for (card, key) in cards.iter() {
            if !query.is_empty() && !key.contains(&query) {
                continue;
            }
            ui.grid_add(grid, *card, i % columns, i / columns, 1, 1);
            i += 1;
        }
    });
    let again = layout_grid.clone();
    ui.listen(search, Prop::Text, move |ui, s| {
        let typed = ui.get_text(s);
        SEARCH.with(|v| *v.borrow_mut() = typed);
        again(ui);
    });
    let again = layout_grid.clone();
    let last_columns = std::cell::Cell::new(0);
    ui.listen(grid, Prop::Width, move |ui, g| {
        let columns = columns_for(ui.width(g));
        if columns != last_columns.replace(columns) {
            again(ui);
        }
    });
    layout_grid(ui);

    let modpacks = modpacks(ui);
    let imports = imports(app, ui);
    let lower = ui.hbox(14.0, &[modpacks, imports]);
    ui.set_hgrow(modpacks, Priority::Always);
    ui.set_min_width(imports, 340.0);
    ui.set_pref_width(imports, 380.0);
    ui.set_max_width(imports, 400.0);

    let page = ui.vbox(18.0, &[header, grid, lower]);
    ui.add_class(page, "page");
    ui.set_padding(page, (0.0, 4.0, 12.0, 0.0));
    let scroll = ui.scroll_pane(Some(page));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    app.set_content(ui, scroll);
}

fn profile_card(app: &Rc<App>, ui: &mut Ui, instance: &Instance, last_played: Option<i64>) -> NodeId {
    let id = data::id_of(instance).to_string();
    let icon = widgets::instance_icon(ui, instance, 48.0);
    let name = widgets::label(ui, data::name_of(instance), &["profile-card-name"]);
    ui.set_min_width(name, 0.0);
    let mods = data::mod_count(&app.env, &id);
    let count = if mods == 1 { "1 mod".to_string() } else { format!("{mods} mods") };
    let meta = widgets::label(ui, &format!("{} · {count}", data::version_of(instance)), &["profile-card-meta"]);
    let words = ui.vbox(3.0, &[name, meta]);
    ui.set_min_width(words, 0.0);
    let top = ui.hbox(12.0, &[icon, words]);
    ui.set_alignment(top, Pos::CenterLeft);

    let playing = running::count_running(&id);
    let dot = widgets::region(ui, &["profile-card-dot"]);
    let line = if playing > 0 {
        format!("{playing} running")
    } else {
        last_played.map_or_else(|| "Not played yet".to_string(), |at| format!("Played {}", relative_time(at)))
    };
    let status = widgets::label(ui, &line, &["profile-card-status"]);
    if playing > 0 {
        ui.add_class(status, "profile-card-status-run");
        ui.add_class(dot, "profile-card-dot-run");
    }
    let status_line = ui.hbox(7.0, &[dot, status]);
    ui.set_alignment(status_line, Pos::CenterLeft);
    ui.set_min_height(status_line, 16.0);
    if playing == 0 {
        let env = app.env.clone();
        let instance = instance.clone();
        widgets::background(
            ui,
            move || {
                let ctx = velo_doctor::context::Context::new(env);
                velo_doctor::doctor::check(&ctx, &instance).ok().map_or(0, |d| d.issues.iter().filter(|i| i.severity != Severity::Tip).count())
            },
            move |ui, serious| {
                if serious == 0 || !ui.exists(status) {
                    return;
                }
                let words = if serious == 1 { "1 thing to fix".to_string() } else { format!("{serious} things to fix") };
                ui.set_text(status, &words);
                ui.add_class(status, "profile-card-status-fix");
                ui.add_class(dot, "profile-card-dot-fix");
            },
        );
    }

    let play = ui.button("Play");
    let glyph = icons::icon(ui, "play", 12.0, Rgba::WHITE);
    ui.set_graphic(play, Some(glyph));
    ui.add_class(play, "profile-card-play");
    ui.set_max_width(play, MAX);
    ui.set_hgrow(play, Priority::Always);
    let (a, i) = (app.clone(), instance.clone());
    ui.on_action(play, move |ui, e| {
        e.consume();
        a.focus_launch_target(ui, &i);
        a.set_launch_override(None);
        a.navigate(ui, "home");
        if let Some(bar) = a.launch_bar() {
            crate::launch::play_current(&a, ui, bar.play_button(), bar.progress(), bar.status_label());
        }
    });
    let manage = widgets::button(ui, "Manage", &["profile-card-manage"]);
    let i = instance.clone();
    ui.on_action(manage, move |ui, e| {
        e.consume();
        crate::screens::instance::show(&crate::app::app(), ui, &i);
    });
    let actions = ui.hbox(8.0, &[play, manage]);

    let card = ui.vbox(14.0, &[top, status_line, actions]);
    ui.add_class(card, "profile-card");
    ui.set_padding(card, 16.0);
    ui.set_min_width(card, 0.0);
    glass::install(ui, card, 22.0);
    let i = instance.clone();
    ui.on_mouse_clicked(card, move |ui, e| {
        if e.button == MouseButton::Primary && e.click_count == 1 {
            crate::screens::instance::show(&crate::app::app(), ui, &i);
        }
    });
    let i = instance.clone();
    ui.add_event_handler(card, EventType::ContextMenuRequested, move |ui, e| {
        let items = profiles::menu_items(&i);
        ui.show_context_menu(e.window, &items, e.scene_x, e.scene_y);
        e.consume();
    });
    card
}

/// `relativeTime`.
pub fn relative_time(epoch_millis: i64) -> String {
    let minutes = ((velo_net::auth::session::now_millis() - epoch_millis) / 60_000).max(0);
    if minutes < 2 {
        return "just now".into();
    }
    if minutes < 60 {
        return format!("{minutes} min ago");
    }
    let hours = minutes / 60;
    if hours < 24 {
        return format!("{hours}h ago");
    }
    let days = hours / 24;
    if days == 1 {
        return "yesterday".into();
    }
    if days < 7 {
        return format!("{days} days ago");
    }
    if days < 30 {
        format!("{}{}", days / 7, if days < 14 { " week ago" } else { " weeks ago" })
    } else {
        format!("{}{}", days / 30, if days < 60 { " month ago" } else { " months ago" })
    }
}

fn panel(ui: &mut Ui, title: &str, note: &str) -> NodeId {
    let heading = widgets::label(ui, title, &["panel-title"]);
    let top = ui.hbox(0.0, &[heading]);
    ui.set_alignment(top, Pos::CenterLeft);
    let push = widgets::hspacer(ui);
    let note = widgets::label(ui, note, &["home-card-note"]);
    ui.add_all(top, &[push, note]);
    let boxed = ui.vbox(12.0, &[top]);
    ui.set_padding(boxed, 18.0);
    ui.add_class(boxed, "glass-panel");
    glass::install(ui, boxed, 24.0);
    boxed
}

/// "Start from a modpack".
fn modpacks(ui: &mut Ui) -> NodeId {
    let boxed = panel(ui, "Start from a modpack", "MODRINTH");
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Search modpacks");
    ui.add_class(search, "topbar-search-field");
    ui.add(boxed, search);
    let grid = ui.grid();
    ui.set_hgap(grid, 10.0);
    ui.set_vgap(grid, 10.0);
    let third = ColumnConstraints { percent_width: 100.0 / 3.0, ..Default::default() };
    ui.set_column_constraints(grid, vec![third; 3]);
    let status = widgets::label(ui, "", &["home-card-empty"]);
    ui.add_all(boxed, &[grid, status]);
    let foot = widgets::label(ui, "Each modpack becomes its own profile with Velo on top.", &["home-card-empty"]);
    ui.add(boxed, foot);
    let load: Rc<dyn Fn(&mut Ui, String)> = Rc::new(move |ui, query| {
        ui.rebuild(grid, &[]);
        let loading = skeleton::list(ui, 3);
        ui.grid_add(grid, loading, 0, 0, 3, 1);
        ui.set_shown(status, false);
        let tour = crate::app::app().tour && !crate::gate_flow::network();
        widgets::background(
            ui,
            move || {
                if tour {
                    return None;
                }
                let sort = if query.trim().is_empty() { "downloads" } else { "relevance" };
                modrinth::search(&query, "modpack", None, sort, 0, 9).ok().map(|r| r.hits)
            },
            move |ui, hits| {
                if !ui.exists(grid) {
                    return;
                }
                ui.rebuild(grid, &[]);
                let Some(hits) = hits else {
                    // (the line stays hidden, as in Java)
                    ui.set_text(status, "Modrinth can't be reached right now.");
                    return;
                };
                ui.set_shown(status, hits.is_empty());
                ui.set_text(status, "Nothing found.");
                for (i, hit) in hits.iter().enumerate() {
                    let row = pack_row(ui, hit);
                    ui.grid_add(grid, row, i % 3, i / 3, 1, 1);
                }
            },
        );
    });
    let l = load.clone();
    ui.on_action(search, move |ui, _| {
        let query = ui.get_text(search).trim().to_string();
        l(ui, query);
    });
    load(ui, String::new());
    boxed
}

fn downloads(n: i64) -> String {
    if n >= 1_000_000 {
        format!("{}M", velo_core::files::java_fixed(n as f64 / 1e6, 1))
    } else if n >= 1000 {
        format!("{}k", n / 1000)
    } else {
        n.to_string()
    }
}

fn pack_row(ui: &mut Ui, hit: &SearchHit) -> NodeId {
    let icon = ui.image_view(None);
    ui.set_fit_width(icon, 38.0);
    ui.set_fit_height(icon, 38.0);
    let icon_box = ui.stack(&[icon]);
    ui.add_class(icon_box, "pack-icon");
    ui.set_min_size(icon_box, 38.0, 38.0);
    ui.set_max_size(icon_box, 38.0, 38.0);
    widgets::round_clip(ui, icon_box, 38.0, 38.0, 20.0);
    if let Some(url) = hit.icon_url.clone().filter(|u| !u.trim().is_empty()) {
        let loader = crate::app::app().net.icons.clone();
        widgets::background(
            ui,
            move || loader.fetch(&url).and_then(|b| velo_ui::image::Image::from_bytes(&b)),
            move |ui, image| {
                if ui.exists(icon) {
                    ui.set_image(icon, image);
                }
            },
        );
    }
    let name = widgets::label(ui, &hit.title, &["run-name"]);
    ui.set_min_width(name, 0.0);
    let sub = widgets::label(ui, &format!("{} downloads", downloads(hit.downloads)), &["run-sub"]);
    let words = ui.vbox(2.0, &[name, sub]);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let add = ui.button("");
    let plus = icons::icon_width(ui, "plus", 14.0, Rgba::WHITE, 2.4);
    ui.set_graphic(add, Some(plus));
    ui.set_classes(add, &["button", "run-icon", "run-icon-plain"]);
    widgets::tooltip(ui, add, "Install as a new profile");
    let hit = hit.clone();
    ui.on_action(add, move |ui, _| {
        ui.set_disable(add, true);
        let check = icons::icon_width(ui, "check", 14.0, Rgba::web("#8de8ac"), 2.4);
        ui.set_graphic(add, Some(check));
        install_modpack_profile(ui, hit.clone());
    });
    let row = ui.hbox(11.0, &[icon_box, words, add]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "pack-row");
    ui.set_min_width(row, 0.0);
    row
}

fn install_modpack_profile(ui: &mut Ui, hit: SearchHit) {
    let app = crate::app::app();
    toasts::show(ui, app.content(), "info", "#5aa9ff", &format!("Getting {}...", hit.title));
    let project = hit.project_id.clone();
    widgets::background(
        ui,
        move || -> Result<Option<(modrinth::ProjectVersion, &'static str)>, String> {
            for version in modrinth::versions(&project, None, "modpack", "fabric").map_err(|e| e.to_string())? {
                if version.loaders.as_ref().is_some_and(|l| !l.iter().any(|x| x == "fabric")) {
                    continue;
                }
                for game in velo_core::version::ALL {
                    if version.game_versions.as_ref().is_some_and(|v| v.iter().any(|x| x == game.id)) {
                        return Ok(Some((version, game.id)));
                    }
                }
            }
            Ok(None)
        },
        move |ui, found| {
            let app = crate::app::app();
            let title = hit.title.clone();
            let (version, game) = match found {
                Ok(Some(found)) => found,
                Ok(None) => {
                    let why = format!("{title} has no Fabric version for a Minecraft version Velo runs.");
                    app.show_placeholder_alert(ui, "Not available", &why);
                    return;
                }
                Err(why) => {
                    app.show_placeholder_alert(ui, "Couldn't reach Modrinth", &why);
                    return;
                }
            };
            let icon = Icon::builtin(builtin_icons::DEFAULT);
            let instance = match store::create_new(&app.env, &title, game, icon) {
                Ok(i) => i,
                Err(e) => {
                    app.show_placeholder_alert(ui, &format!("Couldn't install {title}"), &e.to_string());
                    return;
                }
            };
            if GameVersion::by_id(game).is_ok() {
                profiles::install_mod_loader_jars(&app, ui, &instance);
            }
            toasts::show(ui, app.content(), "info", "#5aa9ff", &format!("Installing {title}..."));
            let env = app.env.clone();
            let id = data::id_of(&instance).to_string();
            let made = instance.clone();
            widgets::background(
                ui,
                move || velo_core::modpack::apply(&env, &id, &version, &|_| {}).err().map(|e| e.to_string()),
                move |ui, failed| {
                    let app = crate::app::app();
                    match failed {
                        None => {
                            toasts::show(ui, app.content(), "check", "#3ddc97", &format!("{title} is ready"));
                            let id = data::id_of(&made).to_string();
                            let fresh = data::instance(&app.env, &id).unwrap_or_else(|| made.clone());
                            crate::screens::instance::show(&app, ui, &fresh);
                        }
                        Some(why) => app.show_placeholder_alert(ui, &format!("Couldn't install {title}"), &why),
                    }
                },
            );
        },
    );
}

/// "Bring your setup".
fn imports(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let boxed = panel(ui, "Bring your setup", "FOUND ON THIS PC");
    let rows = ui.vbox(8.0, &[]);
    let loading = skeleton::list(ui, 2);
    ui.add(rows, loading);
    ui.add(boxed, rows);
    let foot = widgets::label(ui, "Mods, packs, servers, keybinds and worlds come along.", &["home-card-empty"]);
    ui.set_wrap_text(foot, true);
    ui.add(boxed, foot);
    let env = app.env.clone();
    widgets::background(
        ui,
        move || velo_core::data::client_import::detect(&env),
        move |ui, found| {
            if !ui.exists(rows) {
                return;
            }
            ui.rebuild(rows, &[]);
            let mut per_client: Vec<(String, usize)> = Vec::new();
            for source in found {
                match per_client.iter_mut().find(|(c, _)| *c == source.client) {
                    Some((_, n)) => *n += 1,
                    None => per_client.push((source.client, 1)),
                }
            }
            let open = |ui: &mut Ui| crate::app::app().navigate(ui, "client-import");
            for (client, count) in &per_client {
                let logo = crate::screens::client_import::brand_logo(ui, client, 30.0);
                let letter = ui.stack(&[logo]);
                ui.add_class(letter, "import-logo");
                ui.set_min_size(letter, 42.0, 42.0);
                ui.set_max_size(letter, 42.0, 42.0);
                let name = widgets::label(ui, client, &["run-name"]);
                let words = if *count == 1 { "1 setup found".to_string() } else { format!("{count} setups found") };
                let sub = widgets::label(ui, &words, &["run-sub"]);
                let words = ui.vbox(2.0, &[name, sub]);
                ui.set_hgrow(words, Priority::Always);
                let go = widgets::button(ui, "Import", &["white-pill"]);
                ui.on_action(go, move |ui, _| open(ui));
                let row = ui.hbox(12.0, &[letter, words, go]);
                ui.set_alignment(row, Pos::CenterLeft);
                ui.add_class(row, "import-row");
                ui.add(rows, row);
            }
            if per_client.is_empty() {
                let none = widgets::label(ui, "No other launcher found. You can still import a profile .zip or a profile code.", &["home-card-empty"]);
                ui.set_wrap_text(none, true);
                let button = widgets::button(ui, "Import anyway", &["white-pill"]);
                ui.on_action(button, move |ui, _| open(ui));
                ui.add_all(rows, &[none, button]);
            }
        },
    );
    boxed
}
