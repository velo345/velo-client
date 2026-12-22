//! `LauncherApp.showLibrary` / `profileCard` / `installModpackProfile` and `ui/glass/ProfilesPanels`: the list of
//! profiles beside the open one, and the "add a profile" page.

use super::parts::{self, Item, Kind};
use crate::app::App;
use crate::shell::popover::Side;
use crate::shell::toasts;
use crate::{data, profiles, skeleton, widgets};
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_core::instance::{builtin_icons, store, Icon, Instance};
use velo_core::modrinth::{self, SearchHit};
use velo_core::version::GameVersion;
use velo_doctor::diagnosis::Severity;
use velo_system::running;
use velo_ui::prelude::*;

thread_local! {
    /// `librarySearch`: kept between visits.
    static SEARCH: RefCell<String> = const { RefCell::new(String::new()) };
    /// Home's quick "+" asks for the New profile dialog on the next visit.
    static OPEN_NEW: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
    /// The profile the page shows next time.
    static SELECTED: RefCell<Option<String>> = const { RefCell::new(None) };
    static PROBLEMS: RefCell<HashMap<String, (u64, usize, String)>> = RefCell::default();
}

/// The next `show` also opens the New profile dialog (call before `navigate("library")`).
pub fn open_new_next() {
    OPEN_NEW.with(|f| f.set(true));
}

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    app.set_active_page(ui, "library");
    let all = sorted(app);
    let last = SELECTED.with(|s| s.borrow().clone());
    let pick = all.iter().find(|i| last.as_deref() == Some(data::id_of(i))).or_else(|| all.first());
    match pick {
        Some(instance) => crate::screens::instance::show(app, ui, instance),
        None => show_start(app, ui),
    }
    if OPEN_NEW.with(|f| f.replace(false)) {
        crate::screens::instance_edit::create_new(ui);
    }
}

/// Last played first, then newest.
fn sorted(app: &Rc<App>) -> Vec<Instance> {
    let mut all = data::instances(&app.env);
    let quick = data::quick_launch(&app.env);
    all.sort_by_key(|i| std::cmp::Reverse((data::last_launched(&quick, data::id_of(i)).unwrap_or(0), i.created_at_epoch_millis)));
    all
}

/// New profiles: from a modpack, from another setup, or from scratch.
pub fn show_start(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(|app, ui| {
        app.set_active_page(ui, "library");
        show_start(app, ui);
    });
    if app.active_page() != "library" {
        app.set_active_page(ui, "library");
    }
    let title = widgets::label(ui, "Add a profile", &["pf-title"]);
    let push = widgets::hspacer(ui);
    let import = parts::button_icon(ui, "download", "Import", Kind::Plain, |_| {});
    ui.on_action(import, move |ui, _| import_menu(ui, import));
    let create = parts::button_icon(ui, "plus", "New profile", Kind::White, |ui| crate::app::app().navigate(ui, "new-profile"));
    let head = ui.hbox(8.0, &[title, push, import, create]);
    ui.set_alignment(head, Pos::CenterLeft);
    let modpacks = modpacks(ui);
    let imports = imports(app, ui);
    let page = ui.vbox(16.0, &[modpacks, imports]);
    ui.set_padding(page, (0.0, 0.0, 20.0, 0.0));
    let scroll = ui.scroll_pane(Some(page));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let main = ui.vbox(16.0, &[head, scroll]);
    ui.add_class(main, "pf-main");
    present(app, ui, None, main);
}

/// Puts the list of profiles and `main` beside it on screen; `selected` is the open profile.
pub fn present(app: &Rc<App>, ui: &mut Ui, selected: Option<&str>, main: NodeId) {
    if let Some(id) = selected {
        SELECTED.with(|s| *s.borrow_mut() = Some(id.to_string()));
    }
    let list = side(app, ui, selected);
    ui.set_hgrow(main, Priority::Always);
    ui.set_min_width(main, 0.0);
    let page = ui.hbox(0.0, &[list, main]);
    app.set_content(ui, page);
    app.shell().top_bar.set_title(ui, "");
    ui.set_padding(app.content(), (0.0, 0.0, 0.0, 0.0));
}

fn import_menu(ui: &mut Ui, anchor: NodeId) {
    let items = vec![
        Item::new("From a profile code").on(|ui| crate::app::app().navigate(ui, "join-code")),
        Item::new("From another client").on(|ui| crate::app::app().navigate(ui, "client-import")),
        Item::new("From a profile .zip").on(profiles::import),
    ];
    parts::menu(ui, anchor, Side::BelowRight, items);
}

fn side_action(ui: &mut Ui, icon: &str, text: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 17.0, Rgba::web("#b4b1aa"));
    let button = ui.button(text);
    ui.set_graphic(button, Some(glyph));
    ui.set_graphic_text_gap(button, 12.0);
    ui.set_classes(button, &["button", "pl-action", "no-motion"]);
    ui.set_max_width(button, MAX);
    button
}

fn side(app: &Rc<App>, ui: &mut Ui, selected: Option<&str>) -> NodeId {
    let heading = widgets::label(ui, "Profiles", &["pl-heading"]);
    let (search_box, search) = parts::search(ui, "Search profiles", |_, _| {});
    ui.set_text(search, &SEARCH.with(|s| s.borrow().clone()));
    let quick = data::quick_launch(&app.env);
    let rows: Rc<Vec<(NodeId, String)>> = Rc::new(
        sorted(app)
            .iter()
            .map(|i| {
                let on = selected == Some(data::id_of(i));
                let row = profile_row(ui, i, on, data::last_launched(&quick, data::id_of(i)));
                (row, format!("{} {}", data::name_of(i).to_lowercase(), data::version_of(i)))
            })
            .collect(),
    );
    let list = ui.vbox(3.0, &[]);
    let filter: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        let query = SEARCH.with(|s| s.borrow().to_lowercase().trim().to_string());
        for (row, key) in rows.iter() {
            ui.set_shown(*row, query.is_empty() || key.contains(&query));
        }
        let nodes: Vec<NodeId> = rows.iter().map(|(n, _)| *n).collect();
        ui.set_children(list, &nodes);
    });
    let again = filter.clone();
    ui.listen(search, Prop::Text, move |ui, s| {
        let typed = ui.get_text(s);
        SEARCH.with(|v| *v.borrow_mut() = typed);
        again(ui);
    });
    filter(ui);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);

    let create = side_action(ui, "plus", "New profile");
    ui.on_action(create, |ui, _| crate::app::app().navigate(ui, "new-profile"));
    let import = side_action(ui, "download", "Import");
    ui.on_action(import, move |ui, _| import_menu(ui, import));
    let packs = side_action(ui, "package", "Modpacks");
    ui.on_action(packs, |ui, _| show_start(&crate::app::app(), ui));
    ui.toggle_class(packs, "pl-action-on", selected.is_none());
    let side = ui.vbox(6.0, &[heading, search_box, scroll, create, import, packs]);
    ui.add_class(side, "pl-side");
    ui.set_min_width(side, 246.0);
    ui.set_pref_width(side, 246.0);
    ui.set_max_width(side, 246.0);
    side
}

fn profile_row(ui: &mut Ui, instance: &Instance, on: bool, last_played: Option<i64>) -> NodeId {
    let id = data::id_of(instance).to_string();
    let icon = widgets::instance_icon(ui, instance, 40.0);
    let name = widgets::label(ui, data::name_of(instance), &["pl-name"]);
    ui.set_min_width(name, 0.0);
    ui.set_text_overrun(name, Overrun::Ellipsis);
    let playing = running::count_running(&id);
    let version = data::version_of(instance);
    let meta = widgets::label(ui, &if playing > 0 { format!("{version}, {playing} running") } else { version.to_string() }, &["pl-meta"]);
    let words = ui.vbox(1.0, &[name, meta]);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let badge = widgets::label(ui, "", &["pl-badge"]);
    ui.set_min_width(badge, USE_PREF_SIZE);
    ui.set_shown(badge, false);
    let row = ui.hbox(12.0, &[icon, words, badge]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "pl-row");
    ui.toggle_class(row, "pl-row-on", on);
    ui.set_cursor(row, Cursor::Hand);
    ui.set_focus_traversable(row, true);
    let played = last_played.map_or_else(|| "Not played yet".to_string(), |at| format!("Played {}", relative_time(at)));
    ui.install_tooltip(row, Tooltip::new(&played).show_delay(500));
    if playing == 0 {
        problems(ui, instance, move |ui, serious, _| {
            if serious > 0 && ui.exists(badge) {
                ui.set_text(badge, &serious.to_string());
                ui.set_shown(badge, true);
            }
        });
    }
    let i = instance.clone();
    ui.on_mouse_clicked(row, move |ui, e| {
        if e.button == MouseButton::Primary && e.click_count == 1 {
            crate::screens::instance::show(&crate::app::app(), ui, &i);
        }
    });
    let i = instance.clone();
    ui.on_key_pressed(row, move |ui, e| {
        if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
            e.consume();
            crate::screens::instance::show(&crate::app::app(), ui, &i);
        }
    });
    let i = instance.clone();
    ui.add_event_handler(row, EventType::ContextMenuRequested, move |ui, e| {
        let items = profiles::menu_items(&i);
        ui.show_context_menu(e.window, &items, e.scene_x, e.scene_y);
        e.consume();
    });
    row
}

/// The findings that would matter (not tips), and the first one's title.
pub fn serious(d: &velo_doctor::diagnosis::Diagnosis) -> (usize, String) {
    let mut found = d.issues.iter().filter(|i| i.severity != Severity::Tip);
    let first = found.next().map(|i| i.title.clone());
    (usize::from(first.is_some()) + found.count(), first.unwrap_or_default())
}

fn mods_stamp(id: &str) -> u64 {
    crate::screens::instance::packs::folder_stamp(&velo_core::instance::paths::mods_dir(&crate::app::app().env, id))
}

pub fn remember_problems(id: &str, count: usize, first: &str) {
    let stamp = mods_stamp(id);
    PROBLEMS.with(|p| p.borrow_mut().insert(id.to_string(), (stamp, count, first.to_string())));
}

/// The Doctor's count for a profile, checked in the background once per state of its mods folder.
pub fn problems(ui: &mut Ui, instance: &Instance, done: impl FnOnce(&mut Ui, usize, String) + 'static) {
    let id = data::id_of(instance).to_string();
    let stamp = mods_stamp(&id);
    if let Some((at, count, first)) = PROBLEMS.with(|p| p.borrow().get(&id).cloned()) {
        if at == stamp {
            done(ui, count, first);
            return;
        }
    }
    let env = crate::app::app().env.clone();
    let instance = instance.clone();
    widgets::background(
        ui,
        move || velo_doctor::doctor::check(&velo_doctor::context::Context::new(env), &instance).ok().map(|d| serious(&d)),
        move |ui, found| {
            if let Some((count, first)) = found {
                remember_problems(&id, count, &first);
                done(ui, count, first);
            }
        },
    );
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
    let heading = parts::heading(ui, title);
    let top = ui.hbox(0.0, &[heading]);
    ui.set_alignment(top, Pos::CenterLeft);
    let push = widgets::hspacer(ui);
    let note = parts::small(ui, note);
    ui.add_all(top, &[push, note]);
    let boxed = ui.vbox(12.0, &[top]);
    ui.set_padding(boxed, 18.0);
    ui.add_class(boxed, "v-card");
    boxed
}

/// "Start from a modpack".
fn modpacks(ui: &mut Ui) -> NodeId {
    let boxed = panel(ui, "Start from a modpack", "On Modrinth");
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Search modpacks");
    ui.add_class(search, "v-field");
    ui.add(boxed, search);
    let grid = ui.grid();
    ui.set_hgap(grid, 10.0);
    ui.set_vgap(grid, 10.0);
    let third = ColumnConstraints { percent_width: 100.0 / 3.0, ..Default::default() };
    ui.set_column_constraints(grid, vec![third; 3]);
    let status = widgets::label(ui, "", &["v-dim"]);
    ui.add_all(boxed, &[grid, status]);
    let foot = widgets::label(ui, "Each modpack becomes its own profile with Velo on top.", &["v-dim"]);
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
    let name = widgets::label(ui, &hit.title, &["v-strong"]);
    ui.set_min_width(name, 0.0);
    let sub = widgets::label(ui, &format!("{} downloads", downloads(hit.downloads)), &["v-small"]);
    let words = ui.vbox(2.0, &[name, sub]);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let add = parts::icon_button(ui, "plus", "Install as a new profile", |_, _| {});
    let hit = hit.clone();
    ui.on_action(add, move |ui, _| {
        ui.set_disable(add, true);
        let check = icons::icon_width(ui, "check", 14.0, Rgba::web("#46cf80"), 2.4);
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
    toasts::show(ui, app.content(), "info", "#5aa9ff", &format!("Getting {}", hit.title));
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
            toasts::show(ui, app.content(), "info", "#5aa9ff", &format!("Installing {title}"));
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
    let boxed = panel(ui, "Bring your setup", "Found on this PC");
    let rows = ui.vbox(8.0, &[]);
    let loading = skeleton::list(ui, 2);
    ui.add(rows, loading);
    ui.add(boxed, rows);
    let foot = widgets::label(ui, "Mods, packs, servers, keybinds and worlds come along.", &["v-dim"]);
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
                let name = widgets::label(ui, client, &["v-strong"]);
                let words = if *count == 1 { "1 setup found".to_string() } else { format!("{count} setups found") };
                let sub = widgets::label(ui, &words, &["v-small"]);
                let words = ui.vbox(2.0, &[name, sub]);
                ui.set_hgrow(words, Priority::Always);
                let go = parts::button_small(ui, "Import", Kind::White, |_| {});
                ui.on_action(go, move |ui, _| open(ui));
                let row = ui.hbox(12.0, &[letter, words, go]);
                ui.set_alignment(row, Pos::CenterLeft);
                ui.add_class(row, "import-row");
                ui.add(rows, row);
            }
            if per_client.is_empty() {
                let none = widgets::label(ui, "No other launcher found. You can still import a profile .zip or a profile code.", &["v-dim"]);
                ui.set_wrap_text(none, true);
                let button = parts::button_small(ui, "Import anyway", Kind::White, |_| {});
                ui.on_action(button, move |ui, _| open(ui));
                ui.add_all(rows, &[none, button]);
            }
        },
    );
    boxed
}
