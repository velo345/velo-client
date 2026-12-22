//! Home: `LauncherApp.showHome` and what it builds (the glass Home of 2026-11-25). The 3D player, its entrance and the
//! emote wheel are in `home_player`; the Home arcade's host is `arcade`.

pub mod arcade;
pub mod flow_card;
pub mod news;
pub mod panels;
pub mod party_chat;
pub mod party_lobby;

use crate::app::App;
use crate::shell::popover;
use crate::{data, widgets};
use std::rc::Rc;
use velo_system::running::RunningInstance;
use velo_ui::prelude::*;
use velo_ui::render_gate;

/// The parts of the Home on screen that an account change swaps without rebuilding the page.
#[derive(Clone, Copy)]
pub struct HomeNodes {
    pub hero: NodeId,
    /// `homeHeroText` (the layout the arcade slides away) and `homeHeroFade`.
    pub layout: NodeId,
    pub fade: NodeId,
    center: NodeId,
    top_row: NodeId,
    lobby: NodeId,
    footer: NodeId,
    right: NodeId,
    tag_column: NodeId,
    party_chat: Option<(NodeId, NodeId)>,
}

thread_local! {
    /// `homeTagName`: the name on the tag above Home's player.
    static TAG_NAME: std::cell::RefCell<Option<String>> = const { std::cell::RefCell::new(None) };
}

fn christmas_home(app: &App) -> bool {
    use chrono::Datelike;
    if app.env.dev {
        return true;
    }
    // Berlin's date: UTC+1 all December
    let today = (chrono::Utc::now() + chrono::Duration::hours(1)).date_naive();
    today.month() == 12 && today.day() <= 26
}

fn advent_button(ui: &mut Ui) -> NodeId {
    let button = ui.button("Advent calendar");
    let gift = icons::icon(ui, "gift", 15.0, Rgba::web("#f3b73b"));
    ui.set_graphic(button, Some(gift));
    ui.add_class(button, "home-advent");
    ui.set_cursor(button, Cursor::Hand);
    ui.set_child_alignment(button, Pos::TopRight);
    // level with the news card next to it
    ui.set_margin(button, (2.0, 0.0, 0.0, 0.0));
    ui.on_action(button, |ui, _| show_advent(ui));
    button
}

/// Home's corner button: opens the calendar any time (`LauncherApp.showAdvent(true)`).
fn show_advent(ui: &mut Ui) {
    crate::screens::advent::show_from_home(ui, true);
}

/// `session != null || System.getProperty("velo.tourParty") != null`: the party lobby and chat belong on Home.
fn party_shown(signed_in: bool) -> bool {
    signed_in || velo_system::flags::get("velo.tourParty").is_some()
}

fn footer_text(app: &App) -> String {
    let state = if app.session().is_none() { "SIGNED OUT" } else { "READY" };
    format!("VELO {}  ·  {state}", app.env.app_version.to_uppercase())
}

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    let returning = app.home().is_some_and(|h| !ui.exists(h.hero) || ui.window_of(h.hero).is_none());
    app.set_current_page(show);
    app.set_active_page(ui, "home");
    crate::screens::store::sale::home_cached(app, ui);
    let target = app.current_target();

    // greeting top left, your player in the middle, the play card under it, a column on the right
    let hero = ui.stack(&[]);
    ui.add_class(hero, "home-glass");
    ui.set_min_size(hero, 0.0, 0.0);
    // the words at the bottom stay readable over a bright place
    let fade = widgets::region(ui, &["home-shade"]);
    ui.set_mouse_transparent(fade, true);

    let top_row = ui.hbox(0.0, &[]);
    ui.set_alignment(top_row, Pos::TopRight);
    let session = app.session();
    if christmas_home(app) && session.is_some() {
        let advent = advent_button(ui);
        ui.add(top_row, advent);
    }

    let (stage, tag_column) = player_stage(app, ui);
    // your party stands beside you
    let lobby = if party_shown(session.is_some()) { party_lobby::wrap(ui, stage) } else { stage };
    ui.set_vgrow(lobby, Priority::Always);
    clear_of_bar(ui, lobby);
    look_around(ui, lobby);

    let below = match &target {
        None => {
            let import = ui.button("Switch from another client");
            let swap = icons::icon(ui, "swap", 15.0, Rgba::web("#E4E4E8"));
            ui.set_graphic(import, Some(swap));
            ui.add_class(import, "home-chip");
            ui.on_action(import, |ui, _| crate::app::app().navigate(ui, "client-import"));
            let row = ui.hbox(0.0, &[import]);
            ui.set_alignment(row, Pos::Center);
            row
        }
        // where Play leads (title screen or a server) sits in Play's arrow menu: one clean row, not a second one of chips
        Some(_) => ui.region(),
    };
    let Some(bar) = app.launch_bar() else { return };
    let play_card = bar.home_card(ui, below);
    ui.set_max_width(play_card, 560.0);
    ui.set_pref_width(play_card, 560.0);
    let footer = widgets::label(ui, &footer_text(app), &["home-footer"]);
    // no version line under the dock; the dock sits a little up (the player's box ends above it: `clear_of_dock`)
    ui.set_shown(footer, false);
    let play_column = ui.vbox(10.0, &[play_card, footer]);
    ui.set_alignment(play_column, Pos::TopLeft);
    ui.set_max_size(play_column, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_child_alignment(play_column, Pos::BottomLeft);
    ui.set_margin(play_column, (0.0, 0.0, BAR_ROOM + 22.0, 64.0));
    ui.set_pick_on_bounds(play_column, false);

    let center = ui.vbox(0.0, &[top_row, lobby]);
    ui.set_min_width(center, 0.0);
    ui.set_pick_on_bounds(center, false);

    let right = ui.vbox(12.0, &[]);
    #[cfg(target_os = "linux")]
    { let song = music(ui); ui.add(right, song); }
    ui.set_min_width(right, 300.0);
    ui.set_pref_width(right, 300.0);
    ui.set_max_width(right, 300.0);
    let host = panels::RunningHost {
        show: |ui, running| show_running_window(ui, running),
        logs: |ui, running| crate::app::app().show_running_instance(ui, running),
        relaunch: |ui, running| crate::app::app().relaunch_running(ui, running),
    };
    let starting = target.as_ref().map(|t| (data::name_of(&t.instance).to_string(), bar.progress(), bar.preparing_node()));
    let running = panels::running(ui, host, starting);
    ui.add(right, running);
    // party chat at the bottom of the column while you're in a party (hides itself otherwise)
    let chat = party_shown(session.is_some()).then(|| add_party_chat(ui, right));

    let right_scroll = ui.scroll_pane(Some(right));
    ui.set_fit_to_height(right_scroll, true);
    ui.set_fit_to_width(right_scroll, true);
    ui.set_hbar_policy(right_scroll, ScrollPolicy::Never);
    ui.set_vbar_policy(right_scroll, ScrollPolicy::Never);
    ui.add_class(right_scroll, "home-right");
    ui.set_min_width(right_scroll, 304.0);
    ui.set_pref_width(right_scroll, 304.0);
    ui.set_max_width(right_scroll, 304.0);

    let columns = ui.hbox(24.0, &[center, right_scroll]);
    ui.set_hgrow(center, Priority::Always);
    ui.set_margin(right_scroll, (0.0, 16.0, BAR_ROOM, 0.0));
    ui.set_pick_on_bounds(columns, false);
    let layout = ui.stack(&[columns, play_column]);
    ui.set_pick_on_bounds(layout, false);
    ui.set_min_size(layout, 0.0, 0.0);
    ui.add_all(hero, &[fade, layout]);
    if let Some(holder) = arcade::card_holder(ui) {
        // a playing arcade (not fullscreen) rides along into the rebuilt Home
        ui.insert(hero, 0, holder);
        ui.set_opacity(layout, 0.0);
        ui.set_mouse_transparent(layout, true);
    }
    app.set_home(Some(HomeNodes { hero, layout, fade, center, top_row, lobby, footer, right, tag_column, party_chat: chat }));
    app.set_content(ui, hero);
    app.refresh_launch_bar(ui);
    if returning && !app.tour {
        crate::shell::splash::arrive(ui);
    }
    crate::screens::onboarding::maybe_start_pending_tour(ui);
}

fn add_party_chat(ui: &mut Ui, right: NodeId) -> (NodeId, NodeId) {
    let push = ui.region();
    ui.set_vgrow(push, Priority::Sometimes);
    let chat = party_chat::create(ui);
    ui.add_all(right, &[push, chat]);
    (push, chat)
}

/// The height the bar at the bottom takes.
const BAR_ROOM: f64 = 88.0;

/// The player's stage ends where the bar begins: the player, its aura ring and shadow are never cut off.
fn clear_of_bar(ui: &mut Ui, lobby: NodeId) {
    ui.set_margin(lobby, (0.0, 0.0, BAR_ROOM, 0.0));
}

/// Dragging across the stage turns the camera around you; a click ends a looping emote.
fn look_around(ui: &mut Ui, lobby: NodeId) {
    ui.set_pick_on_bounds(lobby, true);
    let last = Rc::new(std::cell::Cell::new((0.0, 0.0)));
    let from = last.clone();
    ui.on_mouse_pressed(lobby, move |ui, e| {
        from.set((e.scene_x, e.scene_y));
        if let Some(idle) = crate::screens::home_player::node(ui).and_then(|n| velo_ui::skin3d::IdleControl::of(ui, n)) {
            idle.press();
        }
    });
    ui.on_mouse_dragged(lobby, move |ui, e| {
        let (x, y) = last.replace((e.scene_x, e.scene_y));
        crate::app::app().shell().place.orbit_by(ui, e.scene_x - x, e.scene_y - y);
    });
}

/// Home's player: your name tag above the place of the 3D model, a soft shadow under it.
fn player_stage(app: &Rc<App>, ui: &mut Ui) -> (NodeId, NodeId) {
    let stage = ui.stack(&[]);
    ui.add_class(stage, "home-stage");
    ui.set_min_height(stage, 0.0);
    let shadow = widgets::region(ui, &["home-player-shadow"]);
    ui.set_mouse_transparent(shadow, true);
    ui.set_max_size(shadow, 240.0, 30.0);
    ui.set_child_alignment(shadow, Pos::BottomCenter);
    ui.set_margin(shadow, (0.0, 0.0, 8.0, 0.0));
    let slot = ui.stack(&[]);
    ui.set_max_width(slot, 820.0);
    ui.set_min_size(slot, 0.0, 0.0);
    let column = ui.vbox(4.0, &[]);
    ui.set_alignment(column, Pos::BottomCenter);
    ui.set_min_height(column, 0.0);
    let tag_name = app.session().map(|s| s.username).or_else(crate::screens::home_player::tour_name);
    TAG_NAME.with(|t| *t.borrow_mut() = tag_name.clone());
    let tag = tag_name.map(|name| {
        let badges = widgets::worn_badges(app.net.store.is_plus_cached());
        let tag = widgets::name_tag(ui, &name, &badges);
        ui.add(column, tag);
        tag
    });
    ui.set_vgrow(slot, Priority::Always);
    ui.add(column, slot);
    ui.add_all(stage, &[shadow, column]);
    if crate::easter_eggs::late_night() {
        // 3 AM: a sleepy moon in the corner (easter egg): Circle(9, 9, 9) minus Circle(14, 5, 8)
        let moon = ui.svg_path("M 7.678 0.098 A 9 9 0 1 0 17.394 12.244 A 8 8 0 0 1 7.678 0.098 Z");
        ui.set_shape_fill(moon, Some(Rgba::web("#ffe9a8").into()));
        ui.set_effect(
            moon,
            Some(Effect::Shadow(Shadow { inner: false, color: Rgba::web_a("#ffe9a8", 136.0 / 255.0), radius: 12.0, spread: 0.0, dx: 0.0, dy: 0.0 })),
        );
        let sleepy = widgets::label(ui, "Go to bed... one more game?", &["t-muted"]);
        let late = ui.hbox(8.0, &[moon, sleepy]);
        ui.set_alignment(late, Pos::CenterLeft);
        ui.set_mouse_transparent(late, true);
        ui.set_max_size(late, USE_PREF_SIZE, USE_PREF_SIZE);
        ui.set_opacity(late, 0.85);
        ui.set_child_alignment(late, Pos::TopLeft);
        ui.set_margin(late, (14.0, 0.0, 0.0, 16.0));
        ui.add(stage, late);
    }
    let key = |ms: f64, scale: f64, opacity: f64| {
        KeyFrame::new(
            ms,
            vec![
                KeyValue::eased(Target::ScaleX(shadow), scale, Interpolator::EaseBoth),
                KeyValue::eased(Target::Opacity(shadow), opacity, Interpolator::EaseBoth),
            ],
        )
    };
    let bob = ui.timeline(vec![key(0.0, 1.0, 0.7), key(2500.0, 0.92, 0.55)]);
    ui.set_auto_reverse(bob, true);
    ui.set_cycle_count(bob, INDEFINITE);
    render_gate::gate(ui, bob);
    ui.listen(stage, Prop::Scene, move |ui, s| {
        if ui.window_of(s).is_none() {
            ui.stop_animation(bob);
        } else {
            ui.play(bob);
        }
    });
    ui.run_later(move |ui| {
        if ui.exists(stage) && ui.window_of(stage).is_some() {
            ui.play(bob);
        }
    });
    // your 3D player (the skin fetch also refreshes the heads)
    crate::screens::home_player::attach(app, ui, stage, slot, tag);
    (stage, column)
}

/// `refreshHomeForAccount`: sign-in, sign-out or switch while Home is open - only what belongs to the account
/// changes. False when Home isn't on screen (the caller re-shows the page then).
pub fn refresh_for_account(app: &Rc<App>, ui: &mut Ui, had_account: bool) -> bool {
    let Some(mut home) = app.home() else { return false };
    if app.active_page() != "home" || ui.window_of(home.center).is_none() || ui.parent(home.lobby) != Some(home.center) {
        return false;
    }
    let now = app.session();
    ui.set_text(home.footer, &footer_text(app));
    ui.rebuild(home.top_row, &[]);
    if christmas_home(app) && now.is_some() {
        let advent = advent_button(ui);
        ui.add(home.top_row, advent);
    }
    let party = party_shown(now.is_some());
    match home.party_chat {
        None if party => {
            let (push, chat) = add_party_chat(ui, home.right);
            for n in [push, chat] {
                fade_in(ui, n, 260.0);
            }
            home.party_chat = Some((push, chat));
        }
        Some((push, chat)) if !party => {
            ui.dispose(push);
            ui.dispose(chat);
            home.party_chat = None;
        }
        _ => {}
    }
    if let (true, Some(session)) = (had_account, now.as_ref()) {
        // another account: same stage, new name tag (only when the name differs: `homeTagName`)
        if TAG_NAME.with(|t| t.borrow().as_deref() != Some(session.username.as_str())) {
            TAG_NAME.with(|t| *t.borrow_mut() = Some(session.username.clone()));
            let badges = widgets::worn_badges(app.net.store.is_plus_cached());
            let tag = widgets::name_tag(ui, &session.username, &badges);
            let children = ui.children(home.tag_column);
            if children.len() > 1 {
                ui.dispose(children[0]);
            }
            ui.insert(home.tag_column, 0, tag);
            fade_in(ui, tag, 260.0);
        }
        app.set_home(Some(home));
        crate::screens::home_player::account_changed(ui);
        return true;
    }
    // signed in for the first time / signed out: swap only the stage in the middle
    let (stage, column) = player_stage(app, ui);
    let lobby = if party { party_lobby::wrap(ui, stage) } else { stage };
    ui.set_vgrow(lobby, Priority::Always);
    clear_of_bar(ui, lobby);
    look_around(ui, lobby);
    let at = ui.index_of(home.center, home.lobby).unwrap_or(1);
    ui.dispose(home.lobby);
    ui.insert(home.center, at, lobby);
    fade_in(ui, lobby, 320.0);
    home.lobby = lobby;
    home.tag_column = column;
    app.set_home(Some(home));
    true
}

/// `refreshHomeTag`: swaps Home's name tag for a fresh one (Velo+ badge / Name Style changed), cross-faded.
pub fn refresh_tag(app: &Rc<App>, ui: &mut Ui) {
    let Some(home) = app.home() else { return };
    let Some(name) = TAG_NAME.with(|t| t.borrow().clone()) else { return };
    if app.active_page() != "home" || !ui.exists(home.tag_column) {
        return;
    }
    let children = ui.children(home.tag_column);
    // the first child is the player's slot when there is no tag (children: [tag, slot])
    if children.len() < 2 {
        return;
    }
    let fresh = widgets::name_tag(ui, &name, &widgets::worn_badges(app.net.store.is_plus_cached()));
    ui.dispose(children[0]);
    ui.insert(home.tag_column, 0, fresh);
    fade_in(ui, fresh, 260.0);
}

fn fade_in(ui: &mut Ui, node: NodeId, ms: f64) {
    ui.set_opacity(node, 0.0);
    let fade = ui.fade(ms, node, None, Some(1.0));
    ui.play(fade);
}

/// `RunningHost.show`: `GameWindow.focus`, and the game's log page when nothing could bring the window up.
pub fn show_running_window(ui: &mut Ui, running: std::sync::Arc<RunningInstance>) {
    let process = running.process.clone();
    widgets::background(ui, move || crate::shell::game_window::focus(&process), move |ui, ok| {
        if !ok {
            crate::app::app().show_running_instance(ui, running);
        }
    });
}

#[allow(dead_code)]
/// "LAUNCH INTO": one row of chips - the title screen, the servers you played last, and "More".
fn launch_into(app: &Rc<App>, ui: &mut Ui, target: &data::Target) -> NodeId {
    let chosen = app.launch_override().unwrap_or_else(|| target.server_address.clone().unwrap_or_default());
    // servers in the order you last played them, then the rest of the saved ones
    let saved = data::servers(&app.env);
    let mut servers: Vec<(String, String)> = Vec::new();
    let mut put = |address: String, name: String| {
        if !servers.iter().any(|(a, _)| *a == address) {
            servers.push((address, name));
        }
    };
    let mut recent = data::quick_launch(&app.env);
    recent.retain(|e| e.server_address.as_deref().is_some_and(|a| !a.trim().is_empty()));
    recent.sort_by_key(|e| std::cmp::Reverse(e.last_launched_epoch_millis));
    for entry in recent {
        let address = entry.server_address.unwrap_or_default();
        let name = data::saved_server(&saved, &address).and_then(|s| s.name.clone()).unwrap_or_else(|| address.clone());
        put(address, name);
    }
    for server in &saved {
        put(server.address(), server.name.clone().unwrap_or_default());
    }
    let mut shown: Vec<String> = servers.iter().take(6).map(|(a, _)| a.clone()).collect();
    if !chosen.is_empty() && !shown.contains(&chosen) {
        if shown.len() >= 6 {
            shown.pop();
        }
        shown.insert(0, chosen.clone());
        if !servers.iter().any(|(a, _)| *a == chosen) {
            let name = data::server_name_for(&app.env, &chosen);
            servers.push((chosen.clone(), name));
        }
    }
    let chips = ui.hbox(6.0, &[]);
    ui.set_alignment(chips, Pos::Center);
    let pick: Rc<dyn Fn(&mut Ui, &str)> = Rc::new(move |ui, address| {
        let app = crate::app::app();
        app.set_launch_override(Some(address.to_string()));
        app.refresh_launch_bar(ui);
        let Some(holder) = ui.parent(chips).filter(|p| ui.type_name(*p) == "VBox") else { return };
        let (Some(at), Some(target)) = (ui.index_of(holder, chips), app.current_target()) else { return };
        let fresh = launch_into(&app, ui, &target);
        if let Some(row) = ui.children(fresh).first().copied() {
            ui.remove(fresh, row);
            ui.dispose(chips);
            ui.insert(holder, at, row);
        }
        ui.dispose(fresh);
    });
    let title = chip(ui, "", "Title screen", &chosen, pick.clone());
    ui.set_min_width(title, USE_PREF_SIZE);
    ui.add(chips, title);
    for address in &shown {
        let name = servers.iter().find(|(a, _)| a == address).map(|(_, n)| n.clone()).unwrap_or_default();
        let c = chip(ui, address, &name, &chosen, pick.clone());
        ui.add(chips, c);
    }
    let more = servers.len() - shown.len();
    let button = ui.button(if more > 0 { "More" } else { "" });
    ui.set_classes(button, &["button", "home-chip", "home-chip-add"]);
    let glyph = icons::icon_width(ui, if more > 0 { "chevron-down" } else { "plus" }, 14.0, Rgba::WHITE, 2.2);
    ui.set_graphic(button, Some(glyph));
    ui.set_content_display(button, ContentDisplay::Right);
    ui.set_min_width(button, USE_PREF_SIZE);
    widgets::tooltip(ui, button, if more > 0 { "All your servers" } else { "Add a server" });
    ui.on_action(button, move |ui, _| {
        if more == 0 {
            crate::app::app().navigate(ui, "servers");
            return;
        }
        server_popover(ui, button, &servers, &chosen, pick.clone());
    });
    ui.add(chips, button);
    let boxed = ui.vbox(0.0, &[chips]);
    ui.set_padding(boxed, (4.0, 0.0, 2.0, 0.0));
    boxed
}

/// "More": every saved server with a search field.
fn server_popover(ui: &mut Ui, anchor: NodeId, servers: &[(String, String)], chosen: &str, pick: Rc<dyn Fn(&mut Ui, &str)>) {
    let app = crate::app::app();
    let saved = data::servers(&app.env);
    let list = ui.vbox(2.0, &[]);
    let find = ui.text_field("");
    ui.set_prompt_text(find, "Search servers");
    ui.add_class(find, "topbar-search-field");
    let header = widgets::label(ui, "LAUNCH INTO", &["popover-section"]);
    ui.add(list, header);
    let mut rows: Vec<(NodeId, String, String)> = Vec::new();
    for (address, name) in servers {
        let favicon = ui.image_view(None);
        ui.set_fit_width(favicon, 28.0);
        ui.set_fit_height(favicon, 28.0);
        ui.set_smooth(favicon, false);
        let known = data::saved_server(&saved, address);
        let (host, port) = known.map_or_else(|| (data::parse_host(address), data::parse_port(address)), |s| (s.host.clone(), s.port));
        widgets::load_favicon(ui, favicon, &host, port);
        let (p, a) = (pick.clone(), address.clone());
        let row = widgets::menu_row(ui, favicon, name, address, move |ui| {
            popover::hide_current(ui);
            p(ui, &a);
        });
        if address == chosen {
            ui.add_class(row, "popover-row-active");
        }
        rows.push((row, format!("{name} {address}").to_lowercase(), address.clone()));
        ui.add(list, row);
    }
    let searchable = rows.clone();
    ui.listen(find, Prop::Text, move |ui, f| {
        let query = ui.get_text(f).trim().to_lowercase();
        for (row, words, _) in &searchable {
            let show = query.is_empty() || words.contains(&query);
            ui.set_shown(*row, show);
        }
    });
    // Enter joins the first match
    ui.on_action(find, move |ui, _| {
        if let Some((_, _, address)) = rows.iter().find(|(r, _, _)| ui.is_visible(*r)) {
            let address = address.clone();
            popover::hide_current(ui);
            pick(ui, &address);
        }
    });
    let manage = widgets::button(ui, "Manage servers", &["button-sm"]);
    ui.on_action(manage, |ui, _| {
        popover::hide_current(ui);
        crate::app::app().navigate(ui, "servers");
    });
    ui.add(list, manage);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_max_height(scroll, 380.0);
    ui.set_pref_viewport(scroll, -1.0, (52.0 * servers.len() as f64 + 70.0).min(380.0));
    let outer = ui.vbox(8.0, &[find, scroll]);
    ui.add_class(outer, "server-menu");
    popover::show(ui, anchor, outer, popover::Side::AboveRight, 300.0);
    // the cursor goes straight into the search
    ui.run_later(move |ui| {
        if ui.exists(find) {
            ui.request_focus(find);
        }
    });
}

fn chip(ui: &mut Ui, address: &str, name: &str, chosen: &str, pick: Rc<dyn Fn(&mut Ui, &str)>) -> NodeId {
    // servers as their icon only, the name on hover
    let b = ui.button(if address.is_empty() { name } else { "" });
    ui.set_classes(b, &["button", "home-chip"]);
    if !address.is_empty() {
        ui.add_class(b, "home-chip-icon-only");
        ui.install_tooltip(b, Tooltip::new(&format!("{name}\n{address}")).show_delay(200));
    }
    ui.set_graphic_text_gap(b, 8.0);
    ui.set_text_overrun(b, Overrun::Ellipsis);
    ui.set_max_width(b, 150.0);
    if address.is_empty() {
        let glyph = icons::icon_width(ui, "home", 13.0, Rgba::WHITE, 2.2);
        // the house is bottom-heavy: lifted a pixel for optical centring
        ui.set_translate_y(glyph, -1.0);
        let icon = ui.stack(&[glyph]);
        ui.add_class(icon, "home-chip-icon");
        ui.set_graphic(b, Some(icon));
    } else {
        let favicon = ui.image_view(None);
        ui.set_fit_width(favicon, 24.0);
        ui.set_fit_height(favicon, 24.0);
        ui.set_smooth(favicon, false);
        widgets::load_favicon(ui, favicon, &data::parse_host(address), data::parse_port(address));
        let boxed = ui.stack(&[favicon]);
        widgets::round_clip(ui, boxed, 24.0, 24.0, 24.0);
        ui.set_graphic(b, Some(boxed));
    }
    if address == chosen {
        ui.add_class(b, "home-chip-on");
    }
    let address = address.to_string();
    ui.on_action(b, move |ui, _| pick(ui, &address));
    b
}

#[cfg(target_os = "linux")]
fn music(ui: &mut Ui) -> NodeId {
    let line = widgets::label(ui, "", &["home-chip"]);
    ui.set_max_width(line, 290.0);
    ui.set_shown(line, false);
    let (tx, rx) = std::sync::mpsc::channel::<String>();
    let pending = std::cell::Cell::new(false);
    let poll = move |ui: &mut Ui| {
        if !ui.exists(line) || ui.window_of(line).is_none() { return; }
        if let Ok(song) = rx.try_recv() {
            pending.set(false);
            ui.set_text(line, &song);
            ui.set_shown(line, !song.is_empty());
        }
        if pending.replace(true) { return; }
        let tx = tx.clone();
        std::thread::spawn(move || {
            let song = std::process::Command::new("playerctl")
                .args(["--all-players", "metadata", "--format", "{{status}}|{{title}}|{{artist}}"])
                .output().ok().and_then(|out| {
                    String::from_utf8_lossy(&out.stdout).lines().find_map(|s| {
                        let (title, artist) = s.strip_prefix("Playing|")?.split_once('|')?;
                        if title.trim().is_empty() { return None; }
                        Some(if artist.is_empty() { format!("♫  {title}") } else { format!("♫  {title}  ·  {artist}") })
                    })
                }).unwrap_or_default();
            let _ = tx.send(song);
        });
    };
    let timer = ui.timeline(vec![KeyFrame::new(2000.0, vec![]).with_action(poll)]);
    ui.set_cycle_count(timer, INDEFINITE);
    render_gate::gate(ui, timer);
    ui.listen(line, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() { ui.play(timer); } else { ui.stop_animation(timer); }
    });
    line
}

/// Beside Play: where it leads - the title screen, then the servers (last played first). The arrow next to Play switches profiles.
pub fn quick_icons(app: &Rc<App>, ui: &mut Ui) -> Vec<NodeId> {
    let Some(target) = app.current_target() else { return Vec::new() };
    let chosen = app.launch_override().unwrap_or_else(|| target.server_address.clone().unwrap_or_default());
    let saved = data::servers(&app.env);
    let mut order: Vec<&velo_core::server::SavedServer> = Vec::new();
    let mut recent = data::quick_launch(&app.env);
    recent.retain(|e| e.server_address.as_deref().is_some_and(|a| !a.trim().is_empty()));
    recent.sort_by_key(|e| std::cmp::Reverse(e.last_launched_epoch_millis));
    for entry in &recent {
        if let Some(server) = saved.iter().find(|s| Some(s.address()) == entry.server_address) {
            if !order.iter().any(|o| o.address() == server.address()) {
                order.push(server);
            }
        }
    }
    for server in &saved {
        if !order.iter().any(|o| o.address() == server.address()) {
            order.push(server);
        }
    }
    let tile = |ui: &mut Ui, face: NodeId, name: &str, address: String| {
        let b = ui.button("");
        ui.set_graphic(b, Some(face));
        ui.add_class(b, "v-quick");
        ui.toggle_class(b, "on", address == chosen);
        widgets::tooltip(ui, b, name);
        ui.on_action(b, move |ui, _| {
            let app = crate::app::app();
            app.set_launch_override(Some(address.clone()));
            app.refresh_launch_bar(ui);
        });
        b
    };
    let mut out = Vec::new();
    let home = icons::icon(ui, "home", 22.0, Rgba::WHITE);
    let home = ui.stack(&[home]);
    ui.add_class(home, "v-quick-face");
    widgets::fixed(ui, home, 40.0, 40.0);
    let title = tile(ui, home, "Title screen", String::new());
    ui.toggle_class(title, "on-title", chosen.is_empty());
    out.push(title);
    let more = order.len().saturating_sub(5);
    for server in order.into_iter().take(5) {
        let favicon = ui.image_view(None);
        ui.set_fit_width(favicon, 40.0);
        ui.set_fit_height(favicon, 40.0);
        widgets::load_favicon(ui, favicon, &server.host, server.port);
        let face = ui.stack(&[favicon]);
        widgets::fixed(ui, face, 40.0, 40.0);
        widgets::round_clip(ui, face, 40.0, 40.0, 10.0);
        out.push(tile(ui, face, server.name.as_deref().unwrap_or(&server.host), server.address()));
    }
    let add = ui.button(&if more > 0 { format!("+{more}") } else { String::new() });
    if more == 0 {
        let plus = icons::icon(ui, "plus", 20.0, Rgba::WHITE);
        ui.set_graphic(add, Some(plus));
    }
    ui.add_class(add, "v-quick");
    ui.add_class(add, "v-quick-add");
    widgets::tooltip(ui, add, if more > 0 { "All your servers" } else { "Add a server" });
    ui.on_action(add, |ui, _| crate::app::app().navigate(ui, "servers"));
    out.push(add);
    out
}

/// "Played 5 Mar 2026, 14:07" / "Never played".
pub fn played(at: i64) -> String {
    use chrono::TimeZone;
    match chrono::Local.timestamp_millis_opt(at).single().filter(|_| at > 0) {
        Some(t) => format!("Played {}", t.format("%-d %b %Y, %H:%M")),
        None => "Never played".into(),
    }
}

/// A start is under way (or over): the side column and the news fade back so the progress is the one thing to look at.
pub fn launching(ui: &mut Ui, busy: bool) {
    crate::shell::cast::set_away(ui, busy);
    let Some(home) = crate::app::app().home() else { return };
    if !ui.exists(home.right) {
        return;
    }
    let to = if busy { 0.25 } else { 1.0 };
    if crate::app::app().tour || ui.window_of(home.right).is_none() {
        ui.set_opacity(home.right, to);
    } else {
        let fade = ui.fade(320.0, home.right, None, Some(to));
        ui.play(fade);
    }
    ui.set_mouse_transparent(home.right, busy);
}
