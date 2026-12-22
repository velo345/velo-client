//! The popovers of `LauncherApp`: profile switcher, play menu, notifications and account menu.

use crate::app::App;
use crate::search::sidebar_icon;
use crate::shell::popover::{self, Side};
use crate::{data, widgets};
use std::rc::Rc;
use velo_system::running;
use velo_ui::prelude::*;

pub fn show_profile_switcher(app: &Rc<App>, ui: &mut Ui, anchor: NodeId) {
    let targets = data::ordered_launch_targets(&app.env);
    let list = ui.vbox(2.0, &[]);
    if !targets.is_empty() {
        let header = widgets::label(ui, "Play next", &["popover-section"]);
        ui.add(list, header);
    }
    let picked = app.home_profile_index();
    for (index, target) in targets.iter().take(9).enumerate() {
        let server = target.server_address.as_deref().map(|a| data::saved_name_exact(&app.env, a));
        let name = widgets::label(ui, server.as_deref().unwrap_or_else(|| data::name_of(&target.instance)), &["t-strong"]);
        let about = match &server {
            Some(_) => format!("Server · via {}", data::name_of(&target.instance)),
            None => format!("Fabric {}", data::version_of(&target.instance)),
        };
        let meta = widgets::label(ui, &about, &["t-muted"]);
        let words = ui.vbox(2.0, &[name, meta]);
        ui.set_hgrow(words, Priority::Always);
        let icon = sidebar_icon(ui, Some(&target.instance), target.server_address.as_deref(), 34.0);
        let row = ui.hbox(12.0, &[icon, words]);
        if index == picked {
            let check = icons::icon_width(ui, "check", 16.0, Rgba::web("#3DDC97"), 2.4);
            ui.add(row, check);
            ui.add_class(row, "popover-row-active");
        }
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add_class(row, "popover-row");
        let a = app.clone();
        ui.on_mouse_clicked(row, move |ui, _| {
            popover::hide_current(ui);
            a.select_target(ui, index);
        });
        ui.add(list, row);
    }
    let footer_button = |ui: &mut Ui, text: &str, icon: &str, page: &'static str| {
        let b = ui.button(text);
        let glyph = icons::icon(ui, icon, 15.0, Rgba::web("#C9C9D1"));
        ui.set_graphic(b, Some(glyph));
        ui.add_class(b, "button-sm");
        let a = app.clone();
        ui.on_action(b, move |ui, _| {
            popover::hide_current(ui);
            a.navigate(ui, page);
        });
        b
    };
    let library = footer_button(ui, "Library", "library", "library");
    let create = footer_button(ui, "New profile", "plus", "new-profile");
    let footer = ui.hbox(8.0, &[library, create]);
    ui.set_padding(footer, (8.0, 4.0, 2.0, 4.0));
    let bounds = ui.bounds_in_scene(anchor);
    let room = if ui.window_of(anchor).is_some() { bounds.y - 90.0 } else { 420.0 };
    let max = (room - 70.0).min(440.0).max(160.0);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_max_height(scroll, max);
    // Java asks the list for its height before the popup gives its controls their skins: only the 34 px icons and the
    // gaps count then (36 per row), so longer lists scroll a little
    let height = (36.0 * targets.len().min(9) as f64).min(max);
    ui.set_pref_viewport(scroll, -1.0, height);
    ui.set_style(scroll, "-fx-background-color: transparent; -fx-background: transparent;");
    let switcher = ui.vbox(4.0, &[scroll, footer]);
    popover::show(ui, anchor, switcher, Side::AboveLeft, 340.0);
}

pub fn show_play_menu(app: &Rc<App>, ui: &mut Ui, anchor: NodeId) {
    let Some(target) = app.current_target() else { return };
    let instance = target.instance;
    let list = ui.vbox(2.0, &[]);
    let header = widgets::label(ui, &format!("Start {} on", data::name_of(&instance)), &["popover-section"]);
    ui.add(list, header);
    let servers = data::servers(&app.env);
    let home = icons::icon(ui, "home", 17.0, Rgba::web("#C9C9D1"));
    let home = ui.stack(&[home]);
    ui.set_style(home, "-fx-background-color: rgba(255,255,255,0.06); -fx-background-radius: 8;");
    ui.set_pref_size(home, 32.0, 32.0);
    let (a, i) = (app.clone(), instance.clone());
    let row = widgets::menu_row(ui, home, "Title screen", "No server, just the game", move |ui| {
        popover::hide_current(ui);
        crate::launch::with_bar(&a, ui, i.clone(), None);
    });
    ui.add(list, row);
    for server in &servers {
        let favicon = ui.image_view(None);
        ui.set_fit_width(favicon, 32.0);
        ui.set_fit_height(favicon, 32.0);
        widgets::load_favicon(ui, favicon, &server.host, server.port);
        let (a, i, address) = (app.clone(), instance.clone(), server.address());
        let row = widgets::menu_row(ui, favicon, server.name.as_deref().unwrap_or(""), &server.address(), move |ui| {
            popover::hide_current(ui);
            crate::launch::with_bar(&a, ui, i.clone(), Some(address.clone()));
        });
        ui.add(list, row);
    }
    if servers.is_empty() {
        let hint = widgets::label(ui, "Add servers on the Servers page to join them from here.", &["t-muted"]);
        ui.set_wrap_text(hint, true);
        ui.set_padding(hint, (4.0, 10.0, 6.0, 10.0));
        ui.add(list, hint);
    }
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_max_height(scroll, 420.0);
    ui.set_pref_viewport(scroll, -1.0, (52.0 * (servers.len() + 1) as f64 + 40.0).min(420.0));
    ui.add_class(scroll, "server-menu");
    popover::show(ui, anchor, scroll, Side::AboveRight, 320.0);
}

/// "Game options" of the running profile.
pub fn show_running_menu(app: &Rc<App>, ui: &mut Ui, anchor: NodeId) {
    use crate::screens::parts::{self, Item};
    let Some(target) = app.current_target() else { return };
    let Some(game) = running::running().into_iter().find(|r| r.instance.id == target.instance.id) else { return };
    let (show, logs, again) = (game.clone(), game.clone(), game);
    let server = app.home_server_for(&target);
    let items = vec![
        Item::new("Show the game").icon("external").on(move |ui| crate::screens::home::show_running_window(ui, show.clone())),
        Item::new("Open the log").icon("terminal").on(move |ui| crate::app::app().show_running_instance(ui, logs.clone())),
        Item::line(),
        Item::new("Relaunch").icon("refresh").on(move |ui| crate::app::app().relaunch_running(ui, again.clone())),
        Item::new("Start it a second time").icon("plus").on(move |ui| crate::launch::with_bar(&crate::app::app(), ui, target.instance.clone(), server.clone())),
    ];
    parts::menu(ui, anchor, Side::AboveRight, items);
}

fn notification_row(ui: &mut Ui, icon: &str, color: &str, title: &str, subtitle: &str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let glyph = icons::icon(ui, icon, 16.0, Rgba::web(color));
    let badge = ui.stack(&[glyph]);
    ui.set_min_size(badge, 32.0, 32.0);
    ui.set_max_size(badge, 32.0, 32.0);
    ui.set_style(badge, &format!("-fx-background-color: {color}22; -fx-background-radius: 9;"));
    widgets::menu_row(ui, badge, title, subtitle, action)
}

pub fn show_notifications(app: &Rc<App>, ui: &mut Ui, anchor: NodeId) {
    app.refresh_notification_dot(ui);
    let list = ui.vbox(2.0, &[]);
    let header = widgets::label(ui, "Notifications", &["popover-section"]);
    ui.add(list, header);
    let goto = |app: &Rc<App>, page: &'static str| {
        let a = app.clone();
        move |ui: &mut Ui| {
            popover::hide_current(ui);
            a.navigate(ui, page);
        }
    };
    app.set_background_nodes(None);
    if app.background_updating() {
        let row = download_notification(app, ui);
        ui.add(list, row);
    } else if let Some(ready) = app.ready_release() {
        let row = notification_row(ui, "download", "#3DDC97", &format!("Launcher {} is ready", ready.version), "Downloaded - click to restart and update", move |ui| {
            popover::hide_current(ui);
            if !crate::screens::update_popup::is_open() {
                crate::screens::update_popup::show_ready(ui, &ready);
            }
        });
        ui.add(list, row);
    } else if let Some(release) = app.available_update() {
        let sub = format!("Velo Client {} - install now", release.version);
        let row = notification_row(ui, "download", "#3DDC97", "Update ready", &sub, move |ui| {
            popover::hide_current(ui);
            crate::screens::update_dialog::show(ui, release.clone(), None);
        });
        ui.add(list, row);
    }
    let state = app.net.social.snapshot();
    if let Some(state) = &state {
        for request in &state.incoming {
            let row = notification_row(ui, "user-plus", "#5AA9FF", &format!("{} wants to be friends", request.username), "Open Friends to accept", goto(app, "friends"));
            ui.add(list, row);
        }
        for friend in state.friends.iter().filter(|f| f.unread > 0) {
            let count = if friend.unread == 1 { "a message".to_string() } else { format!("{} messages", friend.unread) };
            let row = notification_row(ui, "message", "#BCA6FF", &format!("{} sent you {count}", friend.username), "Open the chat", goto(app, "friends"));
            ui.add(list, row);
        }
    }
    for question in crate::screens::report_questions::recent_replies() {
        let title = question.get("title").and_then(|v| v.as_str()).unwrap_or("your report").to_string();
        let heading = if question.get("unread").and_then(|v| v.as_bool()) == Some(true) { "New reply to your report" } else { "Reply to your report" };
        let row = notification_row(ui, "message", "#FFB547", heading, &title, move |ui| {
            popover::hide_current(ui);
            crate::screens::report_questions::show(ui, question.clone());
        });
        ui.add(list, row);
    }
    let unread = app.unread_news();
    if unread > 0 {
        let title = if unread == 1 { "1 new post".to_string() } else { format!("{unread} new posts") };
        let row = notification_row(ui, "news", "#FF7A7E", &title, "Read what's new", goto(app, "news"));
        ui.add(list, row);
    }
    for ri in running::running() {
        let describe = match &ri.server_address {
            None => "Singleplayer".to_string(),
            Some(a) => data::saved_name_exact(&app.env, a),
        };
        let (a, r) = (app.clone(), ri.clone());
        let row = notification_row(ui, "play", "#3DDC97", &format!("{} is running", data::name_of(&ri.instance)), &format!("{describe} · view log"), move |ui| {
            popover::hide_current(ui);
            a.show_running_instance(ui, r.clone());
        });
        ui.add(list, row);
    }
    if ui.children(list).len() == 1 {
        let empty = widgets::label(ui, "You're all caught up.", &["t-muted"]);
        ui.set_padding(empty, (8.0, 10.0, 12.0, 10.0));
        ui.add(list, empty);
    }
    popover::show(ui, anchor, list, Side::BelowRight, 340.0);
}

/// `downloadNotification`: the bell's row while an update downloads in the background: title, live progress bar and speed.
fn download_notification(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let glyph = icons::icon(ui, "download", 16.0, Rgba::web("#3DDC97"));
    let badge = ui.stack(&[glyph]);
    ui.set_min_size(badge, 32.0, 32.0);
    ui.set_max_size(badge, 32.0, 32.0);
    ui.set_style(badge, "-fx-background-color: #3DDC9722; -fx-background-radius: 9;");
    let (version, progress, status) = app.background_download();
    let title = widgets::label(ui, &format!("Downloading Velo {}", version.unwrap_or_default()), &["t-strong"]);
    let bar = ui.progress_bar(progress);
    ui.set_max_width(bar, MAX);
    ui.set_pref_height(bar, 6.0);
    let detail = widgets::label(ui, &status, &["t-muted"]);
    app.set_background_nodes(Some((bar, detail)));
    let text = ui.vbox(5.0, &[title, bar, detail]);
    ui.set_hgrow(text, Priority::Always);
    let row = ui.hbox(12.0, &[badge, text]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, (8.0, 10.0, 8.0, 10.0));
    row
}

fn menu_row(ui: &mut Ui, icon: &str, text: &str, action: impl Fn(&mut Ui) + 'static) -> (NodeId, NodeId) {
    let label = widgets::label(ui, text, &["t-strong"]);
    ui.set_style(label, "-fx-font-family: 'Geist Medium';");
    let glyph = icons::icon(ui, icon, 17.0, Rgba::web("#A9A9B3"));
    let row = ui.hbox(12.0, &[glyph, label]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "popover-row");
    ui.on_mouse_clicked(row, move |ui, _| action(ui));
    (row, label)
}

pub fn show_account_menu(app: &Rc<App>, ui: &mut Ui, anchor: NodeId) {
    let list = ui.vbox(2.0, &[]);
    let session = app.session();
    let goto = |app: &Rc<App>, page: &'static str| {
        let a = app.clone();
        move |ui: &mut Ui| {
            popover::hide_current(ui);
            a.navigate(ui, page);
        }
    };
    match &session {
        None => {
            let a = app.clone();
            let row = notification_row(ui, "user", "#FF7A7E", "Sign in with Microsoft", "Needed to play and sync cosmetics", move |ui| {
                popover::hide_current(ui);
                a.begin_sign_in(ui);
            });
            ui.add(list, row);
        }
        Some(s) => {
            let worn = widgets::badges_image(ui, &widgets::worn_badges(app.net.store.is_plus_cached()), 15.0);
            let username = widgets::label(ui, &s.username, &["t-heading"]);
            let name = ui.hbox(6.0, &[worn, username]);
            ui.set_alignment(name, Pos::CenterLeft);
            let tier = if app.net.store.is_plus_cached() { "Velo+ member" } else { "Velo Client player" };
            let tier = widgets::label(ui, tier, &["t-muted"]);
            let head = widgets::head(ui, &s.uuid, &s.username, 40.0);
            let words = ui.vbox(2.0, &[name, tier]);
            let header = ui.hbox(12.0, &[head, words]);
            ui.set_alignment(header, Pos::CenterLeft);
            ui.set_padding(header, (6.0, 8.0, 10.0, 8.0));
            ui.add(list, header);
            for (icon, text, page) in [("user", "My profile", "account"), ("gift", "Invite friends · earn coins", "referrals"), ("skin", "Skins", "skins")] {
                let (row, _) = menu_row(ui, icon, text, goto(app, page));
                ui.add(list, row);
            }
        }
    }
    let (themes, _) = menu_row(ui, "palette", "Themes", goto(app, "themes"));
    ui.add(list, themes);
    let (report, _) = menu_row(ui, "bug", "Report a problem", |ui| {
        popover::hide_current(ui);
        crate::screens::bug_report::show(ui, None, None, None);
    });
    ui.add(list, report);
    let accounts = app.net.accounts.load_all_accounts();
    if !accounts.is_empty() {
        let header = widgets::label(ui, "Accounts", &["popover-section"]);
        ui.add(list, header);
        for account in accounts {
            let active = session.as_ref().is_some_and(|s| s.uuid == account.uuid);
            let name = widgets::label(ui, &account.username, &["t-strong"]);
            ui.set_hgrow(name, Priority::Always);
            ui.set_max_width(name, MAX);
            let head = widgets::head(ui, &account.uuid, &account.username, 24.0);
            let row = ui.hbox(10.0, &[head, name]);
            if active {
                let check = icons::icon_width(ui, "check", 15.0, Rgba::web("#3DDC97"), 2.4);
                ui.add(row, check);
            }
            ui.set_alignment(row, Pos::CenterLeft);
            ui.add_class(row, "popover-row");
            let a = app.clone();
            ui.on_mouse_clicked(row, move |ui, _| {
                popover::hide_current(ui);
                if !active {
                    a.switch_account(ui, account.clone());
                }
            });
            ui.add(list, row);
        }
    }
    let a = app.clone();
    let (add, _) = menu_row(ui, "plus", "Add account", move |ui| {
        popover::hide_current(ui);
        a.begin_sign_in(ui);
    });
    ui.add(list, add);
    if session.is_some() {
        let a = app.clone();
        let (row, label) = menu_row(ui, "logout", "Sign out", move |ui| {
            popover::hide_current(ui);
            a.sign_out(ui);
        });
        ui.set_style(label, "-fx-text-fill: -velo-danger;");
        ui.add(list, row);
    }
    popover::show(ui, anchor, list, Side::AboveLeft, 290.0);
}
