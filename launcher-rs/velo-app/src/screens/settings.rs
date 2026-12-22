//! `LauncherApp.showSettings` with `ui/SettingsUi`, `ui/PerformanceSettingsView`, the AI Access and Sound & guides cards,
//! the theme picker and the background picker: title and search on top, the sections as glass cards in two columns.

use super::backdrop_picker;
use super::parts;
use super::spinner::Spinner;
use crate::app::App;
use crate::{data, widgets};
use std::cell::Cell;
use std::rc::Rc;
use velo_core::settings::{GcMode, MemoryMode, Settings};
use velo_core::theme::{self, LauncherTheme};
use velo_core::{memory, theme::store as theme_store};
use velo_system::game;
use velo_ui::prelude::*;

/// `SettingsUi.card`.
pub fn card(ui: &mut Ui, title: &str) -> NodeId {
    let heading = widgets::label(ui, title, &["settings-card-title"]);
    let card = ui.vbox(2.0, &[heading]);
    ui.add_class(card, "settings-card");
    card
}

/// `SettingsUi.row`: label, hint and controls; `details` becomes the row's tooltip.
pub fn row(ui: &mut Ui, card: NodeId, label: &str, hint: Option<&str>, details: Option<&str>, controls: &[NodeId]) -> NodeId {
    let name = widgets::label(ui, label, &["settings-row-label"]);
    let text = ui.vbox(1.0, &[name]);
    if let Some(hint) = hint.filter(|h| !h.trim().is_empty()) {
        let hint = widgets::label(ui, hint, &["settings-row-hint"]);
        ui.set_wrap_text(hint, true);
        ui.add(text, hint);
    }
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let right = ui.hbox(8.0, controls);
    ui.set_alignment(right, Pos::CenterRight);
    ui.set_min_width(right, USE_PREF_SIZE);
    let row = ui.hbox(16.0, &[text, right]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "settings-row");
    if let Some(details) = details {
        let mut tip = Tooltip::new(details);
        tip.wrap_text = true;
        tip.style = Some("-fx-max-width: 360px;".into());
        ui.install_tooltip(row, tip);
    }
    ui.add(card, row);
    row
}

fn save(change: impl FnOnce(&mut Settings)) {
    let env = crate::app::app().env.clone();
    data::update_settings(&env, change);
}

fn toggle(ui: &mut Ui, on: bool, change: impl Fn(&mut Ui, bool) + 'static) -> NodeId {
    parts::toggle(ui, on, change)
}

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    let settings = data::settings(&app.env);

    let updates = updates_card(app, ui, &settings);
    let appearance = appearance_card(app, ui, &settings);
    let sound = sound_card(app, ui);
    let voice = super::voice_settings::voice_card(ui);
    let memory = memory_card(ui, &settings);
    let controls = controls_card(app, ui);
    let ai = ai_card(app, ui, &settings);
    let account = account_card(app, ui);
    let files = files_card(app, ui);
    let about = card(ui, "About");
    let version = widgets::label(ui, &format!("v{}", app.env.app_version), &["settings-value"]);
    row(ui, about, "Velo Client Launcher", Some("Made by players, for players"), None, &[version]);
    let cards = [updates, appearance, sound, voice, memory, controls, ai, account, files, about];

    // which tab each card belongs to, in the order of `cards`
    let tab_of = ["general", "look", "sound", "sound", "memory", "controls", "controls", "account", "general", "general"];
    let query: Rc<std::cell::RefCell<String>> = Rc::default();
    let filter: Rc<dyn Fn(&mut Ui)> = {
        let query = query.clone();
        Rc::new(move |ui| {
            let q = query.borrow().clone();
            let tab = TAB.with(Cell::get);
            for (i, card) in cards.into_iter().enumerate() {
                let mut any = false;
                let children = ui.children(card);
                for child in &children {
                    if ui.has_class(*child, "settings-row") {
                        let matches = q.is_empty() || row_text(ui, *child).contains(&q);
                        ui.set_shown(*child, matches);
                        any |= matches;
                    }
                }
                let title = children.first().filter(|c| ui.type_name(**c) == "Label").is_some_and(|c| ui.get_text(*c).to_lowercase().contains(&q));
                if title {
                    for c in &children {
                        ui.set_shown(*c, true);
                    }
                }
                // a search looks through every tab
                ui.set_shown(card, if q.is_empty() { tab_of[i] == tab } else { any || title });
            }
        })
    };
    let (search_box, _) = parts::search(ui, "Search settings", {
        let (query, filter) = (query.clone(), filter.clone());
        move |ui, text| {
            *query.borrow_mut() = text.trim().to_lowercase();
            filter(ui);
        }
    });
    ui.set_pref_width(search_box, 240.0);
    let columns = ui.vbox(18.0, &cards);
    ui.set_padding(columns, (0.0, 10.0, 16.0, 0.0));
    let column_scroll = ui.scroll_pane(Some(columns));
    ui.set_fit_to_width(column_scroll, true);
    ui.set_hbar_policy(column_scroll, ScrollPolicy::Never);
    ui.add_class(column_scroll, "scroll-pane");
    ui.set_vgrow(column_scroll, Priority::Always);
    let tabs = parts::segmented(
        ui,
        &[("general", "General"), ("look", "Look"), ("sound", "Sound"), ("memory", "Memory"), ("controls", "Controls"), ("account", "Account")],
        TAB.with(Cell::get),
        {
            let filter = filter.clone();
            move |ui, id| {
                let id = ["general", "look", "sound", "memory", "controls", "account"].into_iter().find(|t| *t == id).unwrap_or("general");
                TAB.with(|t| t.set(id));
                ui.set_vvalue(column_scroll, 0.0);
                filter(ui);
            }
        },
    );
    ui.add_class(tabs, "pg-tabs");
    filter(ui);
    let reset = reset_all_button(ui);
    let close = parts::close_button(ui);
    let header = parts::page_header(ui, "Settings", &[reset, search_box, close]);
    let page = ui.vbox(16.0, &[header, tabs, column_scroll]);
    ui.add_class(page, "page");
    app.set_active_page(ui, "settings");
    parts::side_page(app, ui, page, 760.0);
    app.shell().top_bar.set_own_search(ui, true);
}

thread_local! {
    /// The open tab, kept while the page is rebuilt (theme, background).
    static TAB: Cell<&'static str> = const { Cell::new("general") };
}

/// "Reset all": asks first, then puts the launcher settings back to their defaults. Bookkeeping that isn't a setting
/// (seen news, handled crashes, first start, the AI token and its hidden flag, silenced checks) stays.
fn reset_all_button(ui: &mut Ui) -> NodeId {
    parts::button(ui, "Reset all", parts::Kind::Ghost, |ui| {
        parts::ask(ui, "Reset all settings?", "Every launcher setting goes back to its default. Your profiles, accounts and cosmetics are not touched.", "Reset all", true, |ui| {
            let env = crate::app::app().env.clone();
            data::update_settings(&env, |s| {
                let keep = Settings {
                    news_seen_at: s.news_seen_at,
                    handled_crashes: std::mem::take(&mut s.handled_crashes),
                    first_started_at: s.first_started_at,
                    ai_token: std::mem::take(&mut s.ai_token),
                    ai_hidden: s.ai_hidden,
                    silenced_checks: std::mem::take(&mut s.silenced_checks),
                    unknown: std::mem::take(&mut s.unknown),
                    ..Settings::default()
                };
                *s = keep;
            });
            let app = crate::app::app();
            app.apply_backdrop(ui);
            app.apply_theme(ui);
            app.rerun_current_page(ui);
            parts::toast(ui, "Settings reset");
        });
    })
}

/// Every label text inside a settings row (lower case), for the settings search.
fn row_text(ui: &Ui, node: NodeId) -> String {
    let mut text = String::new();
    if ui.type_name(node) == "Label" {
        text.push_str(&ui.get_text(node));
        text.push(' ');
    }
    for child in ui.children(node) {
        text.push_str(&row_text(ui, child));
    }
    text.to_lowercase()
}

// ---- updates & system ----

fn updates_card(app: &Rc<App>, ui: &mut Ui, settings: &Settings) -> NodeId {
    let updates = card(ui, "Updates & system");
    let available = app.available_update();
    let status_text = match &available {
        Some(r) => format!("Version {} is available", r.version),
        None => format!("Installed: v{}", app.env.app_version),
    };
    let status = widgets::label(ui, &status_text, &["settings-row-hint"]);
    let check = widgets::button(ui, if available.is_some() { "Update" } else { "Check for updates" }, &["v-btn", "v-btn-small", "v-primary"]);
    // Shift + click: the update test channel; updates/test-channel.txt turns it on without any key
    let shift = Rc::new(Cell::new(false));
    {
        let shift = shift.clone();
        ui.add_event_filter(check, EventType::MousePressed, move |_, e| shift.set(e.mods.shift));
    }
    ui.on_action(check, move |ui, _| {
        let app = crate::app::app();
        if shift.replace(false) || app.updater.test_channel_file() {
            app.updater.test_channel.store(true, std::sync::atomic::Ordering::SeqCst);
            app.clear_available_update();
            ui.set_text(status, "Update test channel on - checking...");
            manual_check(ui, status);
            return;
        }
        match app.available_update() {
            Some(release) => crate::screens::update_dialog::show(ui, release, None),
            None => manual_check(ui, status),
        }
    });
    row(
        ui,
        updates,
        "Velo Client",
        Some("Launcher and mod - updated right here, no website needed"),
        Some("Downloads the latest GitHub release. New mod builds apply to every profile on its next launch; a new launcher version installs itself and restarts the launcher."),
        &[status, check],
    );
    let repair = widgets::button(ui, "Repair", &["v-btn", "v-btn-small"]);
    ui.on_action(repair, |ui, _| crate::screens::update_dialog::repair(ui));
    row(
        ui,
        updates,
        "Repair Velo Client",
        Some("Something broken? Reinstalls the current mod and launcher"),
        Some("Puts the current Velo mod back into every profile, clears Fabric's cache and downloads the current build again - optionally reinstalls the launcher too. Worlds, settings and other mods stay as they are."),
        &[repair],
    );
    let auto_update = toggle(ui, settings.auto_update, |_, on| save(|s| s.auto_update = on));
    row(
        ui,
        updates,
        "Automatic updates",
        Some("Downloads updates in the background - you just restart"),
        Some("New Velo mod builds install right away and apply on each profile's next launch. A new launcher version downloads in the background; then a small card offers Restart to update. Off: updates wait for the bell."),
        &[auto_update],
    );
    let minimize = toggle(ui, settings.minimize_on_launch, |_, on| save(|s| s.minimize_on_launch = on));
    let instant = toggle(ui, settings.instant_play, |_, on| {
        save(|s| s.instant_play = on);
        let app = crate::app::app();
        let instant = app.games.instant_play.clone();
        if on {
            // `InstantPlay.parkLater(session, 1_000)`
            instant.park_later(app.session().map(|s| crate::launch::account(&s)), std::time::Duration::from_millis(1000));
        } else {
            std::thread::spawn(velo_system::instant_play::shutdown);
        }
    });
    let performance = toggle(ui, settings.performance_mode, |_, on| save(|s| s.performance_mode = on));
    row(
        ui,
        updates,
        "Performance mode",
        Some("For weaker PCs - fewer animations, less GPU"),
        Some("The launcher draws at 30 frames a second (after a restart), wings show without their extra effects (moving parts, glow, shine, particles) and previews without auras. In the game, the same is Performance Boost > Light Cosmetics."),
        &[performance],
    );
    let boost = toggle(ui, settings.process_boost, |_, on| save(|s| s.process_boost = on));
    row(
        ui,
        updates,
        "Game priority boost (Windows)",
        Some("Shorter loading, steadier frames next to other programs - uses a bit more of your PC"),
        Some("Starts the game one priority step above normal and asks Windows not to slow it down (power saving, timer precision), also while it loads behind other windows. It then takes a little more processor time from other programs - a browser, Discord, a stream - and on a laptop it can mean slightly more power use and heat. Off: Windows decides, as before. Takes effect from the next game start. Windows only; does nothing elsewhere."),
        &[boost],
    );
    if velo_core::os::Os::current().is_mac() {
        let mac_log = toggle(ui, settings.mac_present_log, |_, on| save(|s| s.mac_present_log = on));
        row(
            ui,
            updates,
            "Frame timing log (macOS test)",
            Some("Writes how long the game waits for the screen each frame - for tester feedback"),
            Some("The game writes logs/velo-present-wait.log in the profile folder: frames per second, the 1 % and 0.1 % lows and how long the render thread waits for the display, per ten seconds. It changes nothing about how frames are shown. Send the file back when asked. Takes effect from the next game start."),
            &[mac_log],
        );
        let mac_boost = toggle(ui, settings.mac_present_boost, |_, on| save(|s| s.mac_present_boost = on));
        row(
            ui,
            updates,
            "Async frame submit (macOS test, Vulkan only)",
            Some("Experiment - may be faster, may be worse; turn on the timing log to compare"),
            Some("Lets the graphics layer under Vulkan (MoltenVK) send each frame to the GPU from its own thread instead of the game's render thread (MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS=0). Whether that helps is not measured yet: compare two runs with the timing log on, one with this off and one on. Does nothing on OpenGL. A variable you set yourself wins. Takes effect from the next game start."),
            &[mac_boost],
        );
    }
    row(
        ui,
        updates,
        "Instant Play",
        Some("Play opens the game in a blink - it waits hidden in the background"),
        Some("The game of the profile you played last starts quietly after the launcher opens (and after each game) and rests at its title screen; Play then just shows its window. It uses about 1.5 GB of RAM while it waits, runs at low priority, only starts when plenty of memory is free, and is closed with the launcher. Playing another profile, joining a server straight from the launcher, or changing mods or options starts the game the ordinary way. Minecraft 1.21.1 to 26.2. Off by default."),
        &[instant],
    );
    row(
        ui,
        updates,
        "Minimize when the game starts",
        Some("The launcher frees its memory while it's in the background"),
        Some("While minimized (or in the background with a game running) the launcher drops the page you were on, stops all animations and empties its image caches, so it uses as little RAM and CPU as possible while you play."),
        &[minimize],
    );
    let system_check = widgets::button(ui, "Run check", &["v-btn", "v-btn-small"]);
    ui.on_action(system_check, |ui, _| {
        let env = crate::app::app().env.clone();
        widgets::background(ui, move || velo_system::system_health::check(&env, None), crate::screens::system_check::show_all);
    });
    row(
        ui,
        updates,
        "System check",
        Some("Memory, swap, disk space and other games - also runs before every launch"),
        Some("Checks the usual causes of freezes and crashes on start. Before a launch only real problems interrupt you."),
        &[system_check],
    );
    let telemetry = toggle(ui, settings.crash_telemetry, |_, on| save(|s| s.crash_telemetry = on));
    row(
        ui,
        updates,
        "Automatic crash reports",
        Some("Off by default - helps us find the crashes hitting the most players"),
        Some("When the game crashes, the crash report, game log, mod list and system info (OS, RAM, GPU, versions) are sent to the Velo team without you pressing Send. Reports of the same crash are grouped so we fix the biggest ones first. No worlds, screenshots or chat beyond what's in the log."),
        &[telemetry],
    );
    updates
}

/// `checkForUpdates(updateStatus)`.
fn manual_check(ui: &mut Ui, status: NodeId) {
    let app = crate::app::app();
    if app.tour {
        return;
    }
    if app.env.dev {
        ui.set_text(status, &format!("Tester build {} - updates come through the Testing page", app.env.app_version));
        return;
    }
    ui.set_text(status, "Checking...");
    let updater = app.updater.clone();
    widgets::background(ui, move || velo_system::update_flow::check_for_updates(&updater, true), move |ui, checked| {
        if let Some(problem) = &checked.didnt_install {
            let folder = crate::app::app().updater.log_file().parent().map(std::path::Path::to_path_buf);
            crate::screens::error_dialog::show(ui, "Update didn't install", problem, None, folder);
        }
        // Java sets availableUpdate / requiredUpdate and redraws the bell on a manual check too - but not when GitHub was
        // unreachable (the exception path leaves them alone)
        if checked.available.is_some() || checked.status.starts_with("You're up to date") {
            crate::app::app().apply_update_check(ui, &checked);
        }
        if ui.exists(status) {
            ui.set_text(status, &checked.status);
        }
        if let Some(release) = checked.available {
            crate::screens::update_dialog::show(ui, release, None);
        }
    });
}

// ---- appearance ----

fn css_color(argb: i32) -> String {
    theme::to_css_rgba(argb)
}

/// Theme presets and your own themes as small previews; clicking one switches the whole launcher.
fn theme_picker(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let tiles = ui.flow(12.0, 12.0, &[]);
    let mut all: Vec<LauncherTheme> = theme::presets();
    for custom in theme_store::load_custom(&app.env) {
        match all.iter_mut().find(|t| t.name == custom.name) {
            Some(slot) => *slot = custom,
            None => all.push(custom),
        }
    }
    let current = app.theme().name;
    for candidate in all {
        let preview = ui.stack(&[]);
        ui.set_pref_size(preview, 150.0, 84.0);
        ui.set_min_size(preview, 150.0, 84.0);
        ui.set_style(preview, &format!("-fx-background-color: {}; -fx-background-radius: 9;", css_color(candidate.background)));
        let part = |ui: &mut Ui, w: f64, h: f64, color: i32, radius: u8, at: Pos, margin: (f64, f64, f64, f64)| {
            let r = ui.region();
            ui.set_max_size(r, w, h);
            ui.set_style(r, &format!("-fx-background-color: {}; -fx-background-radius: {radius};", css_color(color)));
            ui.set_child_alignment(r, at);
            ui.set_margin(r, margin);
            ui.add(preview, r);
        };
        part(ui, 130.0, 8.0, candidate.surface, 3, Pos::TopCenter, (10.0, 0.0, 0.0, 0.0));
        part(ui, 62.0, 40.0, candidate.surface, 6, Pos::BottomLeft, (0.0, 0.0, 10.0, 10.0));
        part(ui, 52.0, 16.0, candidate.accent_start, 5, Pos::BottomRight, (0.0, 10.0, 10.0, 0.0));
        let name = widgets::label(ui, &candidate.name, &["t-strong"]);
        ui.set_style(name, "-fx-font-size: 12px;");
        let label = ui.hbox(6.0, &[name]);
        ui.set_alignment(label, Pos::CenterLeft);
        let on = candidate.name == current;
        if on {
            let check = icons::icon_width(ui, "check", 13.0, widgets::accent_color(), 2.8);
            ui.add(label, check);
        }
        let tile = ui.vbox(8.0, &[preview, label]);
        ui.add_classes(tile, &["theme-tile", "motion-card"]);
        if on {
            ui.add_class(tile, "theme-tile-active");
        }
        ui.on_mouse_clicked(tile, move |ui, _| {
            let app = crate::app::app();
            if let Err(e) = theme_store::save(&app.env, &candidate) {
                velo_system::log::info(format!("Couldn't save the theme: {e}"));
            }
            app.set_theme(ui, candidate.clone());
            show(&app, ui);
        });
        ui.add(tiles, tile);
    }
    let glyph = icons::icon(ui, "palette", 20.0, Rgba::web("#C9C9D1"));
    let words = ui.label("Create a theme");
    let create = ui.vbox(8.0, &[glyph, words]);
    ui.add_class(create, "dashed-tile");
    ui.set_alignment(create, Pos::Center);
    ui.set_pref_size(create, 162.0, 120.0);
    ui.on_mouse_clicked(create, |ui, _| crate::app::app().navigate(ui, "themes"));
    ui.add(tiles, create);
    ui.set_padding(tiles, (10.0, 0.0, 4.0, 0.0));
    tiles
}

fn background_row(app: &Rc<App>, ui: &mut Ui, settings: &Settings) -> NodeId {
    let title = widgets::label(ui, "Background", &["t-strong"]);
    let hint = widgets::label(ui, "The place behind Home, or your own picture or GIF with Velo+", &["t-muted"]);
    let boxed = ui.vbox(4.0, &[title, hint]);
    ui.set_padding(boxed, (4.0, 0.0, 8.0, 0.0));
    let current = match crate::shell::world::picked(&settings.backdrop).filter(|_| settings.backdrop_picked) {
        Some(world) => world.id,
        None if settings.backdrop_picked && settings.backdrop == "custom" => "custom",
        None => backdrop_picker::MATCH,
    }
    .to_string();
    let pick: Rc<dyn Fn(&mut Ui, &str)> = Rc::new(|ui, id| {
        let id = id.to_string();
        save(|s| {
            s.backdrop = id;
            s.backdrop_picked = true;
        });
        let app = crate::app::app();
        app.apply_backdrop(ui);
        app.rerun_current_page(ui);
    });
    let p = pick.clone();
    let picker = backdrop_picker::build(
        ui,
        backdrop_picker::Host {
            current,
            plus: app.net.store.is_plus_cached(),
            pick,
            custom: Rc::new(move |ui| {
                let app = crate::app::app();
                if !app.net.store.is_plus_cached() {
                    app.navigate(ui, "plus");
                    return;
                }
                let chooser = FileChooser::new("Launcher background").filter("Pictures and GIFs", &["*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp", "*.bmp"]);
                let p = p.clone();
                ui.show_open_dialog(chooser, move |ui, file| {
                    let env = crate::app::app().env.clone();
                    let Some(file) = file else {
                        if velo_core::data::home_background::file(&env).is_some() {
                            p(ui, "custom");
                        }
                        return;
                    };
                    match velo_core::data::home_background::set(&env, &file) {
                        Ok(_) => p(ui, "custom"),
                        Err(e) => {
                            let content = crate::app::app().content();
                            crate::shell::toasts::show(ui, content, "check", "#f5f1f0", &e.to_string());
                        }
                    }
                });
            }),
            glass_darkness: (settings.glass_darkness - 0.15) / 0.7,
            set_glass_darkness: Rc::new(|ui, value| {
                let darkness = 0.15 + value * 0.7;
                save(|s| s.glass_darkness = darkness);
                let app = crate::app::app();
                app.shell().backdrop.set_glass_alpha(ui, darkness);
                app.apply_theme(ui);
            }),
            custom_blur: settings.custom_blur,
            custom_dim: settings.custom_dim,
            set_custom: Rc::new(|ui, blur, dim| {
                save(|s| {
                    s.custom_blur = blur;
                    s.custom_dim = dim;
                });
                // a custom picture always re-applies, with the new blur and dim
                crate::app::app().apply_backdrop(ui);
            }),
        },
    );
    ui.add(boxed, picker);
    boxed
}

fn appearance_card(app: &Rc<App>, ui: &mut Ui, settings: &Settings) -> NodeId {
    let appearance = card(ui, "Appearance");
    let picker = theme_picker(app, ui);
    ui.add(appearance, picker);
    let editor = widgets::button(ui, "Theme editor", &["v-btn", "v-btn-small"]);
    let glyph = icons::icon(ui, "palette", 15.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(editor, Some(glyph));
    ui.on_action(editor, |ui, _| crate::app::app().navigate(ui, "themes"));
    row(ui, appearance, "Your own theme", Some("Accent, text, glass and corners - with a live preview"), Some("Make your own colors and share them as a code."), &[editor]);
    let background = background_row(app, ui, settings);
    ui.add(appearance, background);
    let animate = toggle(ui, settings.animate_home_background, |ui, on| {
        save(|s| s.animate_home_background = on);
        let shell = crate::app::app().shell();
        shell.backdrop.set_animated(ui, on);
    });
    row(
        ui,
        appearance,
        "Animate the background",
        Some("Your own GIF behind Home moves"),
        Some("Off shows a still picture and saves a little CPU. It always pauses while you use another window."),
        &[animate],
    );
    appearance
}

// ---- sound & guides ----

fn sound_card(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    use velo_core::data::interface_prefs;
    let boxed = card(ui, "Sound & guides");
    let prefs = interface_prefs::get(&app.env);
    let pref = |ui: &mut Ui, on: bool, set: fn(&mut interface_prefs::InterfacePrefs, bool)| {
        toggle(ui, on, move |_, on| {
            let env = crate::app::app().env.clone();
            let mut data = interface_prefs::get(&env);
            set(&mut data, on);
            interface_prefs::save(&env, &data);
        })
    };
    let sounds = pref(ui, prefs.sounds, |p, on| p.sounds = on);
    row(ui, boxed, "Interface sounds", Some("Soft clicks, switches and swells - here and in the game"), Some("The launcher and the Velo menus in the game play their own quiet sounds. Off: the game uses Minecraft's click again."), &[sounds]);
    let music = pref(ui, prefs.title_music, |p, on| p.title_music = on);
    row(ui, boxed, "Title screen music", Some("A calm Velo track on the title screen instead of Minecraft's menu music"), Some("Follows the game's Music volume slider and fades out when you join a world."), &[music]);
    let guides = pref(ui, prefs.guides, |p, on| p.guides = on);
    row(ui, boxed, "First-start guide", Some("New profiles walk you through the main settings once"), Some("Shows on a new profile's first title screen, with live previews - and can always be skipped. Off: no profile shows it."), &[guides]);
    let tour = widgets::button(ui, "Show me around", &["v-btn", "v-btn-small"]);
    ui.on_action(tour, |ui, _| crate::screens::launcher_tour::start(&crate::app::app(), ui, 0));
    row(ui, boxed, "Launcher tour", Some("A quick look at what's where in the launcher"), None, &[tour]);
    boxed
}

// ---- memory & performance, controls ----

fn gb(mb: i64) -> String {
    format!("{} GB", velo_core::files::java_fixed(mb as f64 / 1024.0, 1))
}

fn memory_card(ui: &mut Ui, settings: &Settings) -> NodeId {
    let boxed = card(ui, "Memory & performance");
    let pc = memory::machine();
    let (total, free) = (pc.total_mb, pc.available_mb);
    let info = if free > 0 {
        format!("This PC has {} GB, {} GB free", velo_core::files::java_fixed(total as f64 / 1024.0, 0), velo_core::files::java_fixed(free as f64 / 1024.0, 1))
    } else {
        format!("This PC has {} GB", velo_core::files::java_fixed(total as f64 / 1024.0, 0))
    };
    let mode = ui.combo_box(&["Automatic", "Fixed amount"]);
    ui.select_index(mode, Some(if settings.memory_mode == MemoryMode::Auto { 0 } else { 1 }));
    let max_slider = 4096.max(total - 2048);
    let fixed = ui.slider(2048.0, max_slider as f64, i64::from(settings.fixed_memory_mb).min(max_slider) as f64);
    ui.set_slider_ticks(fixed, 1024.0, 0, false);
    ui.set_block_increment(fixed, 512.0);
    ui.set_pref_width(fixed, 200.0);
    let fixed_label = widgets::label(ui, &gb(i64::from(settings.fixed_memory_mb)), &["settings-value"]);
    ui.set_min_width(fixed_label, 56.0);
    let gc = ui.combo_box(&["Automatic", "G1 (balanced)", "ZGC (low pauses)"]);
    ui.select_index(gc, Some(match settings.gc {
        GcMode::Auto => 0,
        GcMode::G1 => 1,
        GcMode::Zgc => 2,
    }));
    let cache_hook: Rc<std::cell::RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let driver_cache = {
        let hook = cache_hook.clone();
        parts::toggle(ui, settings.driver_shader_cache, move |ui, _| {
            let f = hook.borrow().clone();
            if let Some(f) = f {
                f(ui);
            }
        })
    };
    let fixed_row: Rc<Cell<Option<NodeId>>> = Rc::default();
    let built = Rc::new(Cell::new(false));
    let rounded = move |ui: &Ui| (ui.slider_value(fixed) / 256.0).round() as i64 * 256;
    let refresh: Rc<dyn Fn(&mut Ui)> = {
        let fixed_row = fixed_row.clone();
        Rc::new(move |ui| {
            let auto = ui.selected_index(mode) == Some(0);
            if let Some(r) = fixed_row.get() {
                ui.set_shown(r, !auto);
            }
            let fixed_mb = rounded(ui);
            ui.set_text(fixed_label, &gb(fixed_mb));
            // saved only when something changed (opening the page saves nothing)
            if built.replace(true) {
                let gc_mode = match ui.selected_index(gc) {
                    Some(1) => GcMode::G1,
                    Some(2) => GcMode::Zgc,
                    _ => GcMode::Auto,
                };
                let cache = parts::is_on(ui, driver_cache);
                save(|s| {
                    s.memory_mode = if auto { MemoryMode::Auto } else { MemoryMode::Fixed };
                    s.fixed_memory_mb = fixed_mb as i32;
                    s.gc = gc_mode;
                    s.driver_shader_cache = cache;
                });
            }
        })
    };
    for n in [mode, gc] {
        let r = refresh.clone();
        ui.listen(n, Prop::Value, move |ui, _| r(ui));
    }
    {
        let r = refresh.clone();
        // a drag saves on release
        ui.on_mouse_released(fixed, move |ui, _| r(ui));
        let r = refresh.clone();
        ui.listen(fixed, Prop::Value, move |ui, _| {
            let mb = rounded(ui);
            ui.set_text(fixed_label, &gb(mb));
            // a click on the track or the arrow keys change the value without a drag: save those too
            if !ui.is_value_changing(fixed) {
                r(ui);
            }
        });
        let r = refresh.clone();
        *cache_hook.borrow_mut() = Some(r);
    }
    let mode_choice = parts::choice(ui, "RAM", mode);
    row(
        ui,
        boxed,
        "RAM",
        Some(&info),
        Some("Automatic sizes each profile from this PC, its mods and settings, and how much the game really used last time. A profile's own setting (the profile's settings button) always wins."),
        &[mode_choice],
    );
    fixed_row.set(Some(row(ui, boxed, "Amount", Some("Given to every profile"), None, &[fixed, fixed_label])));
    let gc_choice = parts::choice(ui, "Garbage collector", gc);
    row(
        ui,
        boxed,
        "Garbage collector",
        Some("Automatic picks the best for each launch"),
        Some("G1 suits most setups. ZGC has the shortest pauses but wants 8 GB+ and 8+ CPU cores."),
        &[gc_choice],
    );
    if cfg!(target_os = "linux") {
        row(
            ui,
            boxed,
            "Bigger GPU shader cache",
            Some("Fewer stutters after driver/game updates"),
            Some("Linux, NVIDIA/Mesa: keeps a larger driver shader cache so shaders don't recompile as often."),
            &[driver_cache],
        );
        guard_rows(ui, boxed, settings);
    }
    refresh(ui);
    boxed
}

/// On/off plus the three thresholds; changes apply to running games right away.
fn guard_rows(ui: &mut Ui, boxed: NodeId, settings: &Settings) {
    let guard_hook: Rc<std::cell::RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let enabled = {
        let hook = guard_hook.clone();
        parts::toggle(ui, settings.memory_guard, move |ui, _| {
            let f = hook.borrow().clone();
            if let Some(f) = f {
                f(ui);
            }
        })
    };
    let ram = Spinner::new(ui, 64.0, 4096.0, f64::from(settings.guard_available_mb), 20.0, false);
    let swap = Spinner::new(ui, 0.0, 8192.0, f64::from(settings.guard_swap_mb), 20.0, false);
    let seconds = Spinner::new(ui, 0.5, 30.0, settings.guard_seconds, 0.5, true);
    for s in [&ram, &swap, &seconds] {
        ui.set_pref_width(s.node, 110.0);
    }
    let all: Rc<(Spinner, Spinner, Spinner)> = Rc::new((ram.clone(), swap.clone(), seconds.clone()));
    let save_guard: Rc<dyn Fn(&mut Ui)> = {
        let all = all.clone();
        Rc::new(move |ui| {
            let on = parts::is_on(ui, enabled);
            let (a, b, c) = (all.0.value() as i32, all.1.value() as i32, all.2.value());
            save(|s| {
                s.memory_guard = on;
                s.guard_available_mb = a;
                s.guard_swap_mb = b;
                s.guard_seconds = c;
            });
            for n in [all.0.node, all.1.node, all.2.node] {
                ui.set_disable(n, !on);
            }
        })
    };
    {
        let s = save_guard.clone();
        *guard_hook.borrow_mut() = Some(s);
    }
    for spinner in [&ram, &swap, &seconds] {
        let s = save_guard.clone();
        spinner.on_change(move |ui| s(ui));
    }
    let reset = widgets::button(ui, "Defaults", &["v-btn", "v-btn-small"]);
    {
        let (all, s) = (all.clone(), save_guard.clone());
        ui.on_action(reset, move |ui, _| {
            let d = Settings::default();
            parts::set_toggle(ui, enabled, d.memory_guard);
            all.0.set(ui, f64::from(d.guard_available_mb));
            all.1.set(ui, f64::from(d.guard_swap_mb));
            all.2.set(ui, d.guard_seconds);
            s(ui);
        });
    }
    let heading = widgets::label(ui, "Memory guard", &["settings-subheading"]);
    ui.add(boxed, heading);
    row(
        ui,
        boxed,
        "Stop a game before the PC freezes",
        Some("Recommended - only the most recently started game is stopped"),
        Some("When RAM and swap stay critically low, the launcher stops the newest running game so your desktop doesn't lock up. With two games open, the one you were already playing keeps running."),
        &[enabled, reset],
    );
    row(ui, boxed, "Free RAM below (MB)", Some("Default 220"), None, &[ram.node]);
    row(ui, boxed, "...and free swap below (MB)", Some("Default 160 (no swap counts as below)"), None, &[swap.node]);
    row(ui, boxed, "...for (seconds)", Some("Default 2 - short dips are ignored"), None, &[seconds.node]);
    save_guard(ui);
}

/// The in-game menu key choices, in the Java order.
fn menu_keys() -> Vec<(String, String)> {
    let mut keys: Vec<(String, String)> = [
        ("Right Shift", "key.keyboard.right.shift"),
        ("Left Shift", "key.keyboard.left.shift"),
        ("Right Ctrl", "key.keyboard.right.control"),
        ("Right Alt", "key.keyboard.right.alt"),
        ("Insert", "key.keyboard.insert"),
        ("Delete", "key.keyboard.delete"),
        ("Home", "key.keyboard.home"),
        ("End", "key.keyboard.end"),
        ("Page Up", "key.keyboard.page.up"),
        ("Page Down", "key.keyboard.page.down"),
        ("Tab", "key.keyboard.tab"),
        ("Grave (`)", "key.keyboard.grave.accent"),
    ]
    .into_iter()
    .map(|(a, b)| (a.to_string(), b.to_string()))
    .collect();
    for i in 1..=12 {
        keys.push((format!("F{i}"), format!("key.keyboard.f{i}")));
    }
    for c in 'A'..='Z' {
        keys.push((c.to_string(), format!("key.keyboard.{}", c.to_ascii_lowercase())));
    }
    keys
}

fn controls_card(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let boxed = card(ui, "Controls");
    let file = app.env.config().join("menu-key.json");
    let current = std::fs::read_to_string(&file)
        .ok()
        .and_then(|t| serde_json::from_str::<serde_json::Value>(&t).ok())
        .and_then(|j| j.get("key").and_then(|k| k.as_str()).map(str::to_string))
        .unwrap_or_else(|| "key.keyboard.right.shift".into());
    let mut keys = menu_keys();
    let selected = match keys.iter().position(|(_, v)| *v == current) {
        Some(i) => i,
        None => {
            keys.insert(0, (format!("Custom ({})", current.replace("key.keyboard.", "")), String::new()));
            0
        }
    };
    let labels: Vec<&str> = keys.iter().map(|(l, _)| l.as_str()).collect();
    let key = ui.combo_box(&labels);
    ui.select_index(key, Some(selected));
    let saved = widgets::label(ui, "", &["settings-row-hint"]);
    ui.listen(key, Prop::Value, move |ui, k| {
        let Some((_, chosen)) = ui.selected_index(k).and_then(|i| keys.get(i)) else { return };
        if chosen.is_empty() {
            return;
        }
        match std::fs::write(&file, format!("{{\n  \"key\": \"{chosen}\"\n}}\n")) {
            Ok(()) => ui.set_text(saved, "Saved"),
            Err(e) => ui.set_text(saved, &format!("Couldn't save: {e}")),
        }
    });
    let key_choice = parts::choice(ui, "Open Velo menu", key);
    row(
        ui,
        boxed,
        "Open Velo menu",
        Some("In game - also changeable there"),
        Some("Default is Right Shift. Takes effect the next time the game starts."),
        &[saved, key_choice],
    );
    boxed
}

// ---- AI access ----

fn ai_card(app: &Rc<App>, ui: &mut Ui, settings: &Settings) -> NodeId {
    let boxed = card(ui, "AI Access");
    let port = game::AI_PORT;
    let on = toggle(ui, settings.ai_access, |_, on| save(|s| s.ai_access = on));
    row(
        ui,
        boxed,
        "Allow AI launches (at your own risk)",
        Some("AI agents may start their own copy of the game with a local API"),
        Some(&format!("Only games an AI starts itself (\"Velo Client Launcher\" --launch <profile> --ai) open the API - your own Play clicks never do, so you can play normally while an AI runs its own copy. That copy opens an API on 127.0.0.1:{port} or the next free port (only this PC, token required): Velo Rewind replays and video exports, recording, joining worlds and servers, screenshots, Velo modules, resource packs, shaders and mods. Moving, chatting and inventory only work in singleplayer or on servers where you're an operator. Takes effect on the next launch.")),
        &[on],
    );
    let hidden = toggle(ui, settings.ai_hidden, |_, on| save(|s| s.ai_hidden = on));
    ui.set_disable(hidden, !game::hidden_display_available());
    row(
        ui,
        boxed,
        "AI launches start hidden",
        Some("No window for the AI's copy - it plays and records in the background"),
        Some("Only for launches with --ai (an AI can also pass --hidden or --visible itself). The AI's copy runs without a window (Linux: in an invisible display; Windows / macOS: the game hides its window once it has started) - nothing on your screen, your mouse and keyboard stay yours. Close it through the API (POST /quit) or the launcher's Stop button."),
        &[hidden],
    );
    let copy = widgets::button(ui, "Copy prompt", &["v-btn", "v-btn-small"]);
    ui.on_action(copy, move |ui, _| {
        let token = match game::ai_token(&crate::app::app().env) {
            Ok(t) => t,
            Err(e) => {
                velo_system::log::info(format!("Couldn't make the AI token: {e}"));
                return;
            }
        };
        let url = format!("<url from ai-launch.json, usually http://127.0.0.1:{port}>");
        let prompt = format!(
            "You can control Velo Client (a Minecraft client) through its local AI API.\n\
             URL: {url}  -  send 'Authorization: Bearer {token}' with every request (JSON bodies).\n\
             1. First read the full guide: GET {url}/ (markdown, every endpoint with examples, recipes, errors).\n\
             2. Start your own copy of the game from a terminal: \"Velo Client Launcher\" --launch <profile name or id> --ai (add --hidden for no window, --visible for a window). Never use the user's own running game. Then read ~/.velo-client/ai-launch.json (\"url\" - the port can differ from {port} when another AI copy runs) and wait until GET /status answers.\n\
             3. Start every session with GET /status and GET /player.\n\
             4. Replays (Velo Rewind): GET /recordings, POST /open {{\"file\": \"<name>\", \"leave\": true}}, poll GET /status until replay.ready.\n\
             5. Look before and after every change: GET /sheet?count=12&width=480. Edits save themselves; POST /undo reverts.\n\
             6. Videos: POST /export {{\"format\": \"TikTok\", \"size\": 1, \"fps\": 60, \"audio\": \"voice\"}} (frame by frame, exact), poll GET /export until DONE - output is the MP4.\n\
             Rules: 20 ticks = 1 second; the recording player is the target \"self\"; hide all names with POST /clip {{\"hideNames\": true}}; moving, chat and building only work in singleplayer or as an operator."
        );
        ui.set_clipboard_text(&prompt);
        ui.set_text(copy, "Copied");
    });
    row(
        ui,
        boxed,
        "Prompt for your AI",
        Some("Address, token and where the docs are"),
        Some("Paste it into Claude Code, Codex or another agent. The token stays the same; anyone with it can control the game while it runs, so keep it to yourself."),
        &[copy],
    );
    let _ = app;
    boxed
}

// ---- account, files ----

fn account_card(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let boxed = card(ui, "Account");
    let Some(session) = app.session() else {
        let sign_in = widgets::button(ui, "Sign in", &["v-btn", "v-btn-small", "v-primary"]);
        ui.on_action(sign_in, |ui, _| crate::app::app().begin_sign_in(ui));
        row(ui, boxed, "Not signed in", Some("Sign in to play online"), None, &[sign_in]);
        return boxed;
    };
    let sign_out = widgets::button(ui, "Sign out", &["v-btn", "v-btn-small", "v-danger"]);
    ui.on_action(sign_out, |ui, _| crate::app::app().sign_out(ui));
    row(ui, boxed, &session.username, Some("Microsoft account"), Some(&format!("UUID {}", session.uuid)), &[sign_out]);
    // velo-client.com: a short code to type on the website signs you in to the web Store
    let web_code = ui.label("");
    ui.set_style(web_code, "-fx-font-family: 'Geist Mono'; -fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: -velo-text;");
    let get = widgets::button(ui, "Get a code", &["v-btn", "v-btn-small"]);
    ui.on_action(get, move |ui, _| {
        ui.set_disable(get, true);
        let store = crate::app::app().net.store.clone();
        widgets::background(ui, move || store.web_code().map_err(|e| e.to_string()), move |ui, result| {
            if !ui.exists(get) {
                return;
            }
            ui.set_disable(get, false);
            let code = result.as_ref().ok().and_then(|r| r.get("code").and_then(|c| c.as_str()).map(str::to_string));
            let Some(code) = code.filter(|c| c.len() >= 3) else {
                ui.set_text(web_code, "");
                let why = result.as_ref().err().cloned().unwrap_or_else(|| "Couldn't get a code - check your connection and try again".into());
                crate::shell::toasts::show(ui, get, "check", "#f5f1f0", &why);
                return;
            };
            // the code is always visible, so typing it works even when the clipboard doesn't
            ui.set_text(web_code, &format!("{} {}", &code[..3], &code[3..]));
            ui.set_text(get, "New code");
            let copied = crate::screens::store::web_code::copy(ui, &code);
            crate::shell::toasts::show(
                ui,
                get,
                "check",
                "#f5f1f0",
                if copied { "Copied - works for 5 minutes" } else { "Type the code shown - works for 5 minutes" },
            );
        });
    });
    row(
        ui,
        boxed,
        "Website sign-in",
        Some("Buy in the Store on velo-client.com with this account"),
        Some("Get a code, then type it on velo-client.com. It works once, for 5 minutes. The website never sees your Microsoft login."),
        &[web_code, get],
    );
    boxed
}

fn open_folder_button(ui: &mut Ui, folder: std::path::PathBuf) -> NodeId {
    let open = widgets::button(ui, "Open", &["v-btn", "v-btn-small"]);
    widgets::tooltip(ui, open, &folder.display().to_string());
    ui.on_action(open, move |ui, _| match std::fs::create_dir_all(&folder) {
        Ok(()) => widgets::open_external(&folder.to_string_lossy()),
        Err(e) => crate::app::app().show_placeholder_alert(ui, "Couldn't open folder", &e.to_string()),
    });
    open
}

fn files_card(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let files = card(ui, "Files");
    let env = &app.env;
    let open = open_folder_button(ui, env.root.clone());
    use velo_core::data::velo_paths;
    let details = format!(
        "Profiles: {}\nCapes: {}\nManifest: {}",
        velo_paths::profiles(env).display(),
        velo_paths::capes(env).display(),
        velo_paths::manifest_file(env).display()
    );
    row(ui, files, "Launcher data", Some("Profiles, cloaks and settings"), Some(&details), &[open]);
    let logs = open_folder_button(ui, env.app_dir().join("logs"));
    row(ui, files, "Launcher logs", Some("Attach these when reporting a launcher bug"), None, &[logs]);
    files
}
