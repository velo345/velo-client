//! `ui/AccountProfileView` and `LauncherApp.showAccountProfile`: your skin turning in 3D, your identity and stats -
//! time played, most played profiles, what you wear, connections and totals from Minecraft's own statistics.

use crate::app::{app, App};
use crate::screens::kit;
use crate::screens::store::tiles;
use crate::screens::cosmetic_ui;
use crate::shell::toasts;
use crate::{data, res, widgets};
use serde_json::Value;
use std::path::Path;
use std::rc::Rc;
use velo_core::data::{auras, badges, cape_library, wings};
use velo_core::instance::Instance;
use velo_net::auth::session::MinecraftSession;
use velo_ui::image::Image;
use velo_ui::prelude::*;

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    let Some(session) = app.session() else {
        crate::screens::home::show(app, ui);
        return;
    };
    let page = build(app, ui, &session);
    app.set_content(ui, page);
    app.set_active_page(ui, "");
}

/// `host.reload()`: the sidebar head and the Home model show the new skin too.
fn reload(ui: &mut Ui) {
    let app = app();
    app.refresh_account_badge(ui);
    show(&app, ui);
}

fn build(_app: &Rc<App>, ui: &mut Ui, session: &MinecraftSession) -> NodeId {
    // ---- banner: who you are, with you in 3D on the right ----
    let banner = ui.stack(&[]);
    ui.set_min_height(banner, 230.0);
    ui.set_style(
        banner,
        "-fx-background-color: radial-gradient(center 78% 40%, radius 60%, -velo-accent-glow 0%, transparent 100%), linear-gradient(to bottom, -velo-surface-2, -velo-background); -fx-background-radius: 20; -fx-border-color: -velo-hairline; -fx-border-radius: 20;",
    );
    let spin = kit::spinner(ui, 30.0);
    let stage = ui.stack(&[spin]);
    ui.set_pref_size(stage, 260.0, 300.0);
    ui.set_max_size(stage, 260.0, 300.0);
    ui.set_child_alignment(stage, Pos::CenterRight);
    ui.set_margin(stage, (0.0, 36.0, 0.0, 0.0));
    cosmetic_ui::skin(ui, Some(session.clone()), move |ui, skin| {
        let Some(skin) = skin else {
            ui.rebuild(stage, &[]);
            return;
        };
        cosmetic_ui::dressed_player(ui, skin, true, 22.0, move |ui, viewer| {
            if ui.exists(stage) {
                match viewer {
                    Some(v) => ui.rebuild(stage, &[v]),
                    None => ui.rebuild(stage, &[]),
                }
            }
        });
    });
    ui.add(banner, stage);

    let head = widgets::head(ui, &session.uuid, &session.username, 112.0);
    let head_box = ui.stack(&[head]);
    ui.set_style(head_box, "-fx-border-color: -velo-accent-text; -fx-border-width: 2; -fx-border-radius: 26; -fx-background-radius: 26; -fx-padding: 4;");
    ui.set_max_size(head_box, USE_PREF_SIZE, USE_PREF_SIZE);
    let name = widgets::label(ui, &session.username, &["t-display"]);
    ui.set_style(name, "-fx-font-size: 38px;");
    let badge_row = ui.hbox(8.0, &[]);
    ui.set_alignment(badge_row, Pos::CenterLeft);
    let env = app().env.clone();
    if app().net.store.is_plus_cached() {
        let plus = ui.image_view(res::resource("velo-plus-badge.png", 54.0, 26.0));
        ui.add(badge_row, plus);
    }
    if badges::og_eligible(&env) {
        // one of the first players: the OG badge, shown to others only while switched on
        let og = ui.image_view(res::resource("badge_og.png", 52.0, 26.0));
        let use_og = ui.check_box("Show OG badge");
        ui.set_selected(use_og, badges::og_use(&env));
        ui.set_opacity(og, if badges::og_use(&env) { 1.0 } else { 0.45 });
        ui.on_action(use_og, move |ui, _| {
            let on = ui.is_selected(use_og);
            badges::og_set_use(&app().env, on);
            ui.set_opacity(og, if on { 1.0 } else { 0.45 });
            toasts::show(ui, use_og, "check", "#3DDC97", if on { "OG badge on - others see it within a minute" } else { "Normal badge again" });
        });
        widgets::tooltip(ui, og, "OG - one of the first players of Velo");
        let og_box = ui.hbox(6.0, &[og, use_og]);
        ui.set_alignment(og_box, Pos::CenterLeft);
        ui.add(badge_row, og_box);
    }
    let java = widgets::label(ui, "Java Edition", &["badge", "badge-grey"]);
    let microsoft = widgets::label(ui, "Microsoft account", &["badge", "badge-grey"]);
    ui.add_all(badge_row, &[java, microsoft]);
    let play = data::play_time(&env);
    let since = play.first_recorded_epoch_millis;
    let since_text = if since > 0 { format!("  \u{b7}  Velo player since {}", date_format(since, "%B %Y")) } else { String::new() };
    let line = widgets::label(ui, &format!("Online{since_text}"), &["t-body"]);
    let dot = widgets::region(ui, &["status-dot"]);
    ui.set_graphic(line, Some(dot));
    let locker = ui.button("Open Locker");
    let glyph = icons::icon(ui, "locker", 15.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(locker, Some(glyph));
    ui.on_action(locker, |ui, _| app().navigate(ui, "skins"));
    let invite = ui.button("Invite friends");
    let glyph = icons::icon(ui, "gift", 15.0, Rgba::web("#2A1E02"));
    ui.set_graphic(invite, Some(glyph));
    ui.add_class(invite, "buy-button");
    ui.on_action(invite, |ui, _| app().navigate(ui, "referrals"));
    let copy_uuid = widgets::button(ui, "Copy UUID", &["ghost-button"]);
    let uuid = session.uuid.clone();
    ui.on_action(copy_uuid, move |ui, _| {
        ui.set_clipboard_text(&uuid);
        toasts::show(ui, copy_uuid, "check", "#3DDC97", "UUID copied");
    });
    let actions = ui.hbox(10.0, &[locker, invite, copy_uuid]);
    let identity = ui.vbox(10.0, &[name, badge_row, line, actions]);
    ui.set_alignment(identity, Pos::CenterLeft);
    let id_row = ui.hbox(24.0, &[head_box, identity]);
    ui.set_alignment(id_row, Pos::CenterLeft);
    ui.set_padding(id_row, (28.0, 32.0, 28.0, 32.0));
    ui.set_pick_on_bounds(id_row, false);
    ui.set_child_alignment(id_row, Pos::CenterLeft);
    ui.add(banner, id_row);
    widgets::follow_clip(ui, banner, 40.0);

    // ---- numbers ----
    let instances = data::instances(&env);
    let coins = app().net.store.balance();
    let kpi_nodes = [
        kpi(ui, "Time played", &duration(play.total_millis()), false),
        kpi(ui, "Sessions", &play.total_sessions().to_string(), false),
        kpi(ui, "Longest session", &duration(play.longest_session_millis), false),
        kpi(ui, "Velo Coins", &if coins >= 0 { tiles::format(i64::from(coins)) } else { "-".into() }, true),
    ];
    let kpis = ui.hbox(14.0, &kpi_nodes);
    for n in kpi_nodes {
        ui.set_hgrow(n, Priority::Always);
    }

    // ---- most played, what you wear, connections ----
    let most = most_played(ui, &play, &instances);
    ui.set_hgrow(most, Priority::Always);
    let showcase = showcase(ui);
    let connections = connections(ui, session);
    let cards = ui.hbox(14.0, &[most, showcase, connections]);

    // ---- singleplayer ----
    let world_title = widgets::label(ui, "Singleplayer", &["t-title-sm"]);
    let world_sub = widgets::label(ui, "From your worlds' Minecraft statistics", &["t-muted"]);
    let world_head = ui.hbox(12.0, &[world_title, world_sub]);
    ui.set_alignment(world_head, Pos::BaselineLeft);
    let world = tiles::grid(ui, 150.0, 12.0);
    let scanning = widgets::label(ui, "Reading world statistics...", &["t-muted"]);
    ui.add(world, scanning);
    let saves: Vec<std::path::PathBuf> =
        instances.iter().map(|i| velo_core::instance::paths::saves_dir(&env, data::id_of(i))).collect();
    widgets::background(
        ui,
        move || WorldTotals::scan(&saves),
        move |ui, totals| {
            if !ui.exists(world) {
                return;
            }
            let tiles = [
                stat_tile(ui, "Play time", &duration(totals.play_ticks * 50), Some("In-game time across all your worlds")),
                stat_tile(ui, "Worlds", &totals.worlds.to_string(), None),
                stat_tile(ui, "Mobs killed", &compact(totals.mob_kills), None),
                stat_tile(ui, "Deaths", &compact(totals.deaths), None),
                stat_tile(ui, "Distance", &format!("{} km", velo_core::files::java_fixed(totals.distance_cm as f64 / 100_000.0, 1)), Some("Walked, sprinted, swum, flown and ridden")),
                stat_tile(ui, "Blocks mined", &compact(totals.blocks_mined), None),
                stat_tile(ui, "Jumps", &compact(totals.jumps), None),
            ];
            ui.rebuild(world, &tiles);
            kit::stagger(ui, world, 10);
        },
    );

    let root = ui.vbox(20.0, &[banner, kpis, cards, world_head, world]);
    ui.set_padding(root, (0.0, 4.0, 24.0, 0.0));
    let scroll = kit::page_scroll(ui, root);
    ui.remove_class(scroll, "scroll-pane");
    ui.add_class(scroll, "scroll-pane");
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    scroll
}

fn date_format(millis: i64, pattern: &str) -> String {
    chrono::DateTime::from_timestamp_millis(millis).map(|t| t.with_timezone(&chrono::Local).format(pattern).to_string()).unwrap_or_default()
}

fn kpi(ui: &mut Ui, label: &str, value: &str, gold: bool) -> NodeId {
    let l = widgets::label(ui, label, &["t-muted"]);
    ui.set_style(l, &format!("-fx-font-size: 13px;{}", if gold { " -fx-text-fill: #c9a657;" } else { "" }));
    let v = widgets::label(ui, value, &["t-title"]);
    if gold {
        ui.set_style(v, "-fx-text-fill: -velo-gold;");
    }
    let boxed = ui.vbox(10.0, &[l, v]);
    ui.set_padding(boxed, 18.0);
    ui.add_class(boxed, "card");
    if gold {
        ui.set_style(boxed, "-fx-background-color: rgba(247,192,74,0.06); -fx-border-color: rgba(247,192,74,0.22);");
    }
    ui.set_max_width(boxed, MAX);
    boxed
}

/// What you wear right now: cape, wings and aura.
fn showcase(ui: &mut Ui) -> NodeId {
    let env = app().env.clone();
    let title = widgets::label(ui, "Wearing", &["t-heading"]);
    let spacer = widgets::hspacer(ui);
    let edit = widgets::label(ui, "Locker", &["t-link"]);
    ui.on_mouse_clicked(edit, |ui, _| app().navigate(ui, "skins"));
    let head = ui.hbox(0.0, &[title, spacer, edit]);
    let cape = cape_library::equipped_cape_id(&env).and_then(|id| cape_library::list_all(&env).into_iter().find(|c| c.id == id));
    let wing = wings::equipped(&env).and_then(|id| wings::by_id(&env, &id));
    let aura = auras::equipped(&env).and_then(|id| auras::by_id(&env, &id));
    let cape_art = ui.stack(&[]);
    if let Some(cape) = &cape {
        let key = format!("lib:{}", cape.id);
        cosmetic_ui::frames_async(ui, cape, move |ui, frames| {
            if frames.is_empty() || !ui.exists(cape_art) {
                return;
            }
            let view = ui.image_view(cosmetic_ui::thumbnail(&key, &frames, 120.0, 120.0));
            ui.set_fit_height(view, 80.0);
            ui.set_preserve_ratio(view, true);
            ui.rebuild(cape_art, &[view]);
        });
    }
    let cape_worn = worn(ui, cape_art, cape.as_ref().map_or("No cloak", |c| c.name.as_str()));
    let wings_art = match &wing {
        None => ui.region(),
        Some(w) => {
            let image = Image::from_bytes(&wings::open_preview(&env, &w.id)).map(|i| res::scaled(&i, 10_000.0, 74.0));
            ui.image_view(image)
        }
    };
    let wings_worn = worn(ui, wings_art, wing.as_ref().map_or("No wings", |w| w.name.as_str()));
    let aura_art = match &aura {
        Some(a) => crate::screens::store::art::aura_art(ui, a, 104.0, 80.0),
        None => ui.region(),
    };
    let aura_worn = worn(ui, aura_art, aura.as_ref().map_or("No aura", |a| a.name.as_str()));
    let items = ui.hbox(10.0, &[cape_worn, wings_worn, aura_worn]);
    let boxed = ui.vbox(12.0, &[head, items]);
    ui.add_class(boxed, "card");
    ui.set_padding(boxed, 18.0);
    ui.set_min_width(boxed, 360.0);
    boxed
}

fn worn(ui: &mut Ui, art: NodeId, name: &str) -> NodeId {
    let art_box = ui.stack(&[art]);
    ui.set_min_size(art_box, 104.0, 90.0);
    ui.set_max_size(art_box, 104.0, 90.0);
    ui.set_style(art_box, "-fx-background-color: -velo-surface-2; -fx-background-radius: 10;");
    let label = widgets::label(ui, name, &["t-strong"]);
    ui.set_style(label, "-fx-font-size: 12px;");
    ui.set_max_width(label, 104.0);
    ui.vbox(6.0, &[art_box, label])
}

/// Microsoft session, Discord link and sign out.
fn connections(ui: &mut Ui, session: &MinecraftSession) -> NodeId {
    let title = widgets::label(ui, "Connections", &["t-heading"]);
    let expiry = date_format(session.access_token_expires_at_epoch_millis, "%b %-d, %H:%M");
    let status = if session.is_access_token_expired() { "Refreshes on next launch".to_string() } else { format!("Session valid until {expiry}") };
    let microsoft = connection(ui, "MS", "#2F6FD6", "Microsoft", &status, true);
    let discord_status = widgets::label(ui, "Checking...", &["t-muted"]);
    let discord = connection(ui, "D", "#5865F2", "Discord", "", false);
    if let Some(words) = ui.children(discord).get(1).copied() {
        let kids = ui.children(words);
        if let Some(first) = kids.first().copied() {
            ui.set_children(words, &[first, discord_status]);
            if let Some(old) = kids.get(1) {
                ui.dispose(*old);
            }
        }
    }
    let store = app().net.store.clone();
    widgets::background(
        ui,
        move || store.discord_status().ok(),
        move |ui, result| {
            let linked = result.as_ref().and_then(|r| r.get("linked")).and_then(Value::as_bool).unwrap_or(false);
            if linked {
                let name = result.as_ref().and_then(|r| r.get("discordName")).and_then(Value::as_str).unwrap_or("");
                ui.set_text(discord_status, &format!("Linked as {name}"));
                ui.set_style(discord_status, "-fx-text-fill: -velo-green;");
            } else {
                ui.set_text(discord_status, if result.is_none() { "Not available" } else { "Not linked - link it in the Store" });
            }
        },
    );
    // team members: their staff panel sign-in, and signing out of it
    let staff_box = ui.vbox(8.0, &[]);
    ui.set_shown(staff_box, false);
    let social = app().net.social.clone();
    widgets::background(ui, move || social.staff_panel_status(), move |ui, status| fill_staff_panel(ui, staff_box, status));
    let grow = widgets::vspacer(ui);
    let sign_out = widgets::button(ui, "Sign out", &["danger-button", "button-sm"]);
    ui.set_max_width(sign_out, MAX);
    let username = session.username.clone();
    ui.on_action(sign_out, move |ui, _| {
        let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
        dialog.title = "Sign out".into();
        dialog.header_text = Some(format!("Sign out of {username}?"));
        ui.show_alert(app().shell().win, dialog, |ui, result| {
            if result.is_some_and(|b| b == ButtonType::ok()) {
                app().sign_out(ui);
            }
        });
    });
    let boxed = ui.vbox(14.0, &[title, microsoft, discord, staff_box, grow, sign_out]);
    ui.add_class(boxed, "card");
    ui.set_padding(boxed, 18.0);
    ui.set_min_width(boxed, 260.0);
    ui.set_pref_width(boxed, 280.0);
    boxed
}

fn fill_staff_panel(ui: &mut Ui, boxed: NodeId, status: Option<Value>) {
    let Some(status) = status.filter(|s| s.get("team").is_some_and(|t| !t.is_null())) else { return };
    if !ui.exists(boxed) {
        return;
    }
    let flag = |k: &str| status.get(k).and_then(Value::as_bool).unwrap_or(false);
    let enrolled = flag("enrolled");
    let signed_in = flag("signedIn");
    let line = if !enrolled {
        "Not set up - open staff.velo-client.com".to_string()
    } else {
        let at = status.get("lastSignInAt").and_then(Value::as_i64).unwrap_or(0);
        let when = if at == 0 { "never".to_string() } else { date_format(at, "%b %-d, %H:%M") };
        format!("{} \u{b7} last sign-in {when}", if signed_in { "Signed in" } else { "Set up" })
    };
    let row = connection(ui, "ST", "#E0262E", "Staff panel", &line, enrolled);
    ui.rebuild(boxed, &[row]);
    if enrolled {
        let out = widgets::button(ui, "Sign out of staff panel", &["glass-button", "button-sm"]);
        ui.set_max_width(out, MAX);
        ui.on_action(out, move |ui, _| {
            let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
            dialog.title = "Staff panel".into();
            dialog.header_text = Some("Sign out of the staff panel?".into());
            dialog.content_text = Some("Your session ends and your passkeys, password, pattern and authenticator for the panel are removed. Next time you open staff.velo-client.com you get a new code here and set it up again - on any device.".into());
            ui.show_alert(app().shell().win, dialog, move |ui, result| {
                if !result.is_some_and(|b| b == ButtonType::ok()) {
                    return;
                }
                ui.set_disable(out, true);
                let social = app().net.social.clone();
                widgets::background(
                    ui,
                    move || social.staff_panel_sign_out().map(|_| social.staff_panel_status()),
                    move |ui, result| match result {
                        Ok(status) => fill_staff_panel(ui, boxed, status),
                        Err(_) => {
                            ui.set_disable(out, false);
                            ui.set_text(out, "Couldn't sign out - try again");
                        }
                    },
                );
            });
        });
        ui.add(boxed, out);
    }
    ui.set_shown(boxed, true);
}

fn connection(ui: &mut Ui, letters: &str, color: &str, name: &str, status: &str, ok: bool) -> NodeId {
    let badge = ui.label(letters);
    ui.set_min_size(badge, 32.0, 32.0);
    ui.set_alignment(badge, Pos::Center);
    ui.set_style(badge, &format!("-fx-background-color: {color}; -fx-background-radius: 8; -fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;"));
    let title = widgets::label(ui, name, &["t-strong"]);
    let sub = ui.label(status);
    ui.set_style(sub, if ok { "-fx-text-fill: -velo-green; -fx-font-size: 12px;" } else { "-fx-text-fill: -velo-text-3; -fx-font-size: 12px;" });
    let words = ui.vbox(2.0, &[title, sub]);
    let row = ui.hbox(10.0, &[badge, words]);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

fn most_played(ui: &mut Ui, play: &velo_core::store::PlayTime, instances: &[Instance]) -> NodeId {
    let title = widgets::label(ui, "Most played", &["t-heading"]);
    let boxed = ui.vbox(12.0, &[title]);
    ui.add_class(boxed, "card");
    ui.set_padding(boxed, 18.0);
    ui.set_min_width(boxed, 240.0);
    let millis = |i: &Instance| play.millis_by_profile.get(data::id_of(i)).copied().unwrap_or(0);
    let mut ranked: Vec<&Instance> = instances.iter().filter(|i| millis(i) > 0).collect();
    ranked.sort_by_key(|i| std::cmp::Reverse(millis(i)));
    ranked.truncate(4);
    if ranked.is_empty() {
        let empty = widgets::label(ui, "Play a profile and it shows up here.", &["page-subtitle"]);
        ui.set_wrap_text(empty, true);
        ui.add(boxed, empty);
        return boxed;
    }
    let top = millis(ranked[0]).max(1);
    for instance in ranked {
        let ms = millis(instance);
        let name = widgets::label(ui, data::name_of(instance), &["settings-row-label"]);
        let time = widgets::label(ui, &duration(ms), &["settings-row-hint"]);
        let spacer = widgets::hspacer(ui);
        let line = ui.hbox(0.0, &[name, spacer, time]);
        let bar = ui.region();
        ui.set_style(bar, "-fx-background-color: -velo-accent; -fx-background-radius: 3;");
        ui.set_min_height(bar, 5.0);
        ui.set_pref_height(bar, 5.0);
        ui.set_pref_width(bar, (260.0 * ms as f64 / top as f64).max(8.0));
        ui.set_max_width(bar, USE_PREF_SIZE);
        let track = ui.stack(&[bar]);
        ui.set_alignment(track, Pos::CenterLeft);
        ui.set_style(track, "-fx-background-color: -velo-surface-3; -fx-background-radius: 3;");
        ui.set_max_height(track, 5.0);
        let item = ui.vbox(6.0, &[line, track]);
        ui.add(boxed, item);
    }
    boxed
}

fn stat_tile(ui: &mut Ui, label: &str, value: &str, tooltip: Option<&str>) -> NodeId {
    let value = widgets::label(ui, value, &["stat-value"]);
    let label = widgets::label(ui, label, &["stat-label"]);
    let tile = ui.vbox(2.0, &[value, label]);
    ui.add_classes(tile, &["stat-tile", "motion-card"]);
    ui.set_pref_width(tile, 150.0);
    if let Some(tip) = tooltip {
        widgets::tooltip(ui, tile, tip);
    }
    tile
}

/// `AccountProfileView.duration`.
pub fn duration(millis: i64) -> String {
    let minutes = millis / 60_000;
    if minutes < 60 {
        return format!("{minutes}m");
    }
    let hours = minutes / 60;
    if hours < 100 {
        format!("{hours}h {}m", minutes % 60)
    } else {
        format!("{hours}h")
    }
}

fn compact(n: i64) -> String {
    if n >= 1_000_000 {
        format!("{}M", velo_core::files::java_fixed(n as f64 / 1_000_000.0, 1))
    } else if n >= 10_000 {
        format!("{}K", velo_core::files::java_fixed(n as f64 / 1000.0, 1))
    } else {
        n.to_string()
    }
}

/// Sums Minecraft's per-world statistics files (saves/<world>/stats/*.json) over every profile.
#[derive(Default, Debug, PartialEq)]
struct WorldTotals {
    play_ticks: i64,
    deaths: i64,
    mob_kills: i64,
    distance_cm: i64,
    blocks_mined: i64,
    jumps: i64,
    worlds: i64,
}

impl WorldTotals {
    fn scan(saves: &[std::path::PathBuf]) -> WorldTotals {
        let mut totals = WorldTotals::default();
        for dir in saves {
            let Ok(worlds) = std::fs::read_dir(dir) else { continue };
            for world in worlds.flatten().map(|e| e.path()).filter(|p| p.is_dir()) {
                totals.worlds += 1;
                // a world never played long enough has no stats
                let Ok(stats) = std::fs::read_dir(world.join("stats")) else { continue };
                for file in stats.flatten().map(|e| e.path()).filter(|p| p.extension().is_some_and(|x| x == "json")) {
                    totals.add(&file);
                }
            }
        }
        totals
    }

    fn add(&mut self, file: &Path) {
        let Ok(text) = std::fs::read_to_string(file) else { return };
        let Ok(root) = serde_json::from_str::<Value>(&text) else { return };
        let Some(stats) = root.get("stats").and_then(Value::as_object) else { return };
        let empty = serde_json::Map::new();
        let custom = stats.get("minecraft:custom").and_then(Value::as_object).unwrap_or(&empty);
        let get = |k: &str| custom.get(k).and_then(Value::as_i64).unwrap_or(0);
        self.play_ticks += get("minecraft:play_time") + get("minecraft:play_one_minute");
        self.deaths += get("minecraft:deaths");
        self.mob_kills += get("minecraft:mob_kills");
        self.jumps += get("minecraft:jump");
        for (key, value) in custom {
            if key.ends_with("_one_cm") && !key.contains("fall") {
                self.distance_cm += value.as_i64().unwrap_or(0);
            }
        }
        if let Some(mined) = stats.get("minecraft:mined").and_then(Value::as_object) {
            self.blocks_mined += mined.values().filter_map(Value::as_i64).sum::<i64>();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn durations_and_counts() {
        assert_eq!(duration(59 * 60_000), "59m");
        assert_eq!(duration(14 * 3_600_000 + 4 * 60_000), "14h 4m");
        assert_eq!(duration(101 * 3_600_000), "101h");
        assert_eq!(compact(9_999), "9999");
        assert_eq!(compact(12_300), "12.3K");
        assert_eq!(compact(2_500_000), "2.5M");
    }
}
