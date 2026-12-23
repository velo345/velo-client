//! `ui/glass/HomePanels`: the glass cards of Home's right column (running games, friends).

use crate::app::app;
use crate::widgets;
use std::sync::Arc;
use velo_net::social::launcher_social::Friend;
use velo_system::running::{self, RunningInstance};
use velo_ui::prelude::*;
use velo_ui::render_gate;

pub fn card(ui: &mut Ui, title: &str, note: Option<NodeId>) -> NodeId {
    let heading = widgets::label(ui, title, &["home-card-title"]);
    let push = widgets::hspacer(ui);
    let top = ui.hbox(0.0, &[heading, push]);
    ui.set_alignment(top, Pos::CenterLeft);
    if let Some(note) = note {
        ui.add_class(note, "home-card-note");
        ui.add(top, note);
    }
    let card = ui.vbox(12.0, &[top]);
    ui.add_class(card, "home-card");
    ui.set_padding(card, 16.0);
    card
}

/// `HomePanels.RunningHost`.
#[derive(Clone, Copy)]
pub struct RunningHost {
    pub show: fn(&mut Ui, Arc<RunningInstance>),
    pub logs: fn(&mut Ui, Arc<RunningInstance>),
    pub relaunch: fn(&mut Ui, Arc<RunningInstance>),
}

/// The "Running" card. `starting` = (name, the Play button's progress bar, the node that shows while preparing).
pub fn running(ui: &mut Ui, host: RunningHost, starting: Option<(String, NodeId, NodeId)>) -> NodeId {
    let count = ui.label("");
    let card = card(ui, "Running", Some(count));
    ui.add_class(card, "run-card");
    let rows = ui.vbox(8.0, &[]);
    ui.add(card, rows);
    let updates: std::rc::Rc<std::cell::RefCell<Vec<Box<dyn Fn(&mut Ui)>>>> = Default::default();
    let ticks = updates.clone();
    let rebuild: std::rc::Rc<dyn Fn(&mut Ui)> = std::rc::Rc::new(move |ui| {
        let list = running::running();
        let preparing = starting.as_ref().filter(|(_, _, shown)| ui.exists(*shown) && ui.is_visible(*shown));
        let total = list.len() + usize::from(preparing.is_some());
        let words = match total {
            0 => String::new(),
            1 => "1 game".into(),
            n => format!("{n} games"),
        };
        ui.set_text(count, &words);
        ui.set_style(count, if total == 0 { "" } else { "-fx-text-fill: #4cd07d;" });
        let mut fresh = Vec::new();
        let mut next: Vec<Box<dyn Fn(&mut Ui)>> = Vec::new();
        for ri in list {
            let (row, update) = running_row(ui, ri, host);
            fresh.push(row);
            next.push(update);
        }
        if let Some((name, progress, _)) = preparing {
            fresh.push(starting_row(ui, name, *progress));
        }
        // nothing running: no empty card
        ui.set_shown(card, total > 0);
        ui.rebuild(rows, &fresh);
        *ticks.borrow_mut() = next;
    });
    rebuild(ui);
    app().watch_running(ui, card, rebuild.clone());
    if let Some(shown) = app().launch_bar().map(|b| b.preparing_node()) {
        ui.listen(shown, Prop::Visible, move |ui, _| {
            if ui.exists(card) {
                rebuild(ui);
            }
        });
    }
    let tick = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| {
        for update in updates.borrow().iter() {
            update(ui);
        }
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    render_gate::gate(ui, tick);
    ui.listen(card, Prop::Scene, move |ui, c| {
        if ui.window_of(c).is_none() {
            ui.stop_animation(tick);
        } else {
            ui.play(tick);
        }
    });
    ui.run_later(move |ui| {
        if ui.exists(card) && ui.window_of(card).is_some() {
            ui.play(tick);
        }
    });
    card
}

fn running_row(ui: &mut Ui, ri: Arc<RunningInstance>, host: RunningHost) -> (NodeId, Box<dyn Fn(&mut Ui)>) {
    let dot = widgets::region(ui, &["run-dot"]);
    let name = widgets::label(ui, ri.instance.name.as_deref().unwrap_or(""), &["run-name"]);
    let sub = widgets::label(ui, "", &["run-sub"]);
    let words = ui.vbox(1.0, &[name, sub]);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let show = icon_button(ui, "external", "Show game", false);
    let r = ri.clone();
    ui.on_action(show, move |ui, e| {
        e.consume();
        (host.show)(ui, r.clone());
    });
    let logs = icon_button(ui, "terminal", "Open logs", false);
    let r = ri.clone();
    ui.on_action(logs, move |ui, e| {
        e.consume();
        (host.logs)(ui, r.clone());
    });
    let relaunch = icon_button(ui, "refresh", "Relaunch", false);
    let r = ri.clone();
    ui.on_action(relaunch, move |ui, e| {
        e.consume();
        // waits for the game to close: no second start meanwhile
        ui.set_disable(relaunch, true);
        (host.relaunch)(ui, r.clone());
    });
    let stop = icon_button(ui, "stop", "Stop", true);
    let r = ri.clone();
    ui.on_action(stop, move |ui, e| {
        e.consume();
        if r.was_stopped() {
            r.kill();
        } else {
            r.stop();
            widgets::tooltip(ui, stop, "Still running? Click again to end it right away");
        }
    });
    // no hover growth: the row must not shift under the pointer
    for button in [show, logs, relaunch, stop] {
        ui.add_class(button, "no-motion");
    }
    let buttons = ui.hbox(2.0, &[show, logs, relaunch, stop]);
    ui.set_alignment(buttons, Pos::CenterRight);
    let row = ui.hbox(9.0, &[dot, words, buttons]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "run-row");
    let r = ri.clone();
    ui.on_mouse_clicked(row, move |ui, _| (host.show)(ui, r.clone()));
    widgets::tooltip(ui, row, "Show the game");
    let place = ri.server_address.clone().unwrap_or_else(|| ri.instance.mc_version.clone().unwrap_or_default());
    let started = ri.started_at_epoch_millis;
    let update = move |ui: &mut Ui| {
        let s = ((velo_net::auth::session::now_millis() - started) / 1000).max(0);
        let time = if s >= 3600 {
            format!("{} h {} min", s / 3600, (s % 3600) / 60)
        } else if s >= 60 {
            format!("{} min", s / 60)
        } else {
            format!("{s} s")
        };
        ui.set_text(sub, &format!("{place} · {time}"));
    };
    update(ui);
    (row, Box::new(update))
}

fn starting_row(ui: &mut Ui, name: &str, progress: NodeId) -> NodeId {
    let dot = widgets::region(ui, &["run-dot", "run-dot-starting"]);
    let title = widgets::label(ui, name, &["run-name"]);
    let sub = widgets::label(ui, "Starting", &["run-sub"]);
    let words = ui.vbox(1.0, &[title, sub]);
    let top = ui.hbox(9.0, &[dot, words]);
    ui.set_alignment(top, Pos::CenterLeft);
    let track = widgets::region(ui, &["run-track"]);
    let fill = widgets::region(ui, &["run-fill"]);
    let bar = ui.stack(&[track, fill]);
    ui.set_child_alignment(fill, Pos::CenterLeft);
    ui.set_min_height(bar, 4.0);
    ui.set_max_height(bar, 4.0);
    let width = move |ui: &mut Ui| {
        if ui.exists(fill) {
            let w = ui.width(bar) * ui.progress(progress).clamp(0.0, 1.0);
            ui.set_max_width(fill, w);
            ui.set_pref_width(fill, w);
        }
    };
    ui.listen(bar, Prop::Width, move |ui, _| width(ui));
    ui.listen(progress, Prop::Value, move |ui, _| width(ui));
    let row = ui.vbox(8.0, &[top, bar]);
    ui.add_classes(row, &["run-row", "run-row-starting"]);
    row
}

fn icon_button(ui: &mut Ui, icon: &str, tip: &str, danger: bool) -> NodeId {
    let b = ui.button("");
    let size = if icon == "stop" { 11.0 } else { 15.0 };
    let color = if danger { Rgba::web("#ffb3b6") } else { Rgba::WHITE };
    let glyph = icons::icon_width(ui, icon, size, color, 2.1);
    ui.set_graphic(b, Some(glyph));
    ui.set_classes(b, &["button", "run-icon", if danger { "run-icon-danger" } else { "run-icon-plain" }]);
    widgets::tooltip(ui, b, tip);
    ui.add_event_handler(b, EventType::MouseClicked, |_, e| e.consume());
    b
}

fn in_party(uuid: &str) -> bool {
    let Some(party) = app().net.social.party() else { return false };
    ["members", "invited"].iter().any(|key| {
        party.get(key).and_then(|v| v.as_array()).is_some_and(|list| list.iter().any(|e| e.get("uuid").and_then(|u| u.as_str()) == Some(uuid)))
    })
}

/// `FriendsView.describe`.
pub fn describe(friend: &Friend) -> String {
    if !friend.online {
        return "Offline".into();
    }
    let Some(a) = friend.activity.as_ref() else { return "Online".into() };
    let detail = a.detail.as_deref().unwrap_or("");
    match a.kind.as_deref() {
        Some("server") if !detail.trim().is_empty() => format!("Playing on {detail}"),
        Some("server") => "Playing on a server".into(),
        Some("singleplayer") => "Playing singleplayer".into(),
        Some("menu") => "In the menus".into(),
        Some("launcher") => "In the launcher".into(),
        _ => "Online".into(),
    }
}

/// The "Friends" card.
pub fn friends(ui: &mut Ui, join: fn(&mut Ui, &str), open_friends: fn(&mut Ui)) -> NodeId {
    let count = ui.label("");
    let card = card(ui, "Friends", Some(count));
    let state = app().net.social.snapshot();
    let online: Vec<Friend> = state.as_ref().map(|s| s.friends.iter().filter(|f| f.online).take(4).cloned().collect()).unwrap_or_default();
    ui.set_text(count, "");
    for friend in &online {
        let head = widgets::head(ui, &friend.uuid, &friend.username, 28.0);
        let name = widgets::label(ui, &friend.username, &["run-name"]);
        let what = widgets::label(ui, &describe(friend), &["run-sub"]);
        let words = ui.vbox(1.0, &[name, what]);
        ui.set_min_width(words, 0.0);
        ui.set_hgrow(words, Priority::Always);
        let row = ui.hbox(10.0, &[head, words]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add_class(row, "friend-mini");
        let address = friend
            .activity
            .as_ref()
            .filter(|a| a.kind.as_deref() == Some("server"))
            .and_then(|a| a.detail.clone())
            .filter(|d| !d.trim().is_empty());
        if let Some(address) = address {
            let join_button = ui.button("Join");
            ui.set_classes(join_button, &["button", "mini-join"]);
            ui.set_min_width(join_button, USE_PREF_SIZE);
            ui.on_action(join_button, move |ui, _| join(ui, &address));
            ui.add(row, join_button);
        }
        if !in_party(&friend.uuid) {
            let invite = ui.button("");
            let glyph = icons::icon_width(ui, "user-plus", 14.0, Rgba::WHITE, 2.2);
            ui.set_graphic(invite, Some(glyph));
            ui.set_classes(invite, &["button", "mini-invite"]);
            ui.set_min_width(invite, USE_PREF_SIZE);
            widgets::tooltip(ui, invite, &format!("Invite {} to your party", friend.username));
            let uuid = friend.uuid.clone();
            ui.on_action(invite, move |ui, _| {
                ui.set_disable(invite, true);
                let check = icons::icon_width(ui, "check", 14.0, Rgba::web("#8de8ac"), 2.4);
                ui.set_graphic(invite, Some(check));
                let social = app().net.social.clone();
                let uuid = uuid.clone();
                widgets::background(
                    ui,
                    move || social.party_invite(&uuid),
                    move |ui, error| {
                        let Some(error) = error.filter(|_| ui.exists(invite)) else { return };
                        ui.set_disable(invite, false);
                        let glyph = icons::icon_width(ui, "user-plus", 14.0, Rgba::WHITE, 2.2);
                        ui.set_graphic(invite, Some(glyph));
                        widgets::tooltip(ui, invite, &error);
                    },
                );
            });
            ui.add(row, invite);
        }
        ui.add(card, row);
    }
    if online.is_empty() {
        let words = if state.is_none() { "Sign in to see your friends." } else { "No friends online right now." };
        let none = widgets::label(ui, words, &["home-card-empty"]);
        ui.add(card, none);
    }
    ui.on_mouse_clicked(card, move |ui, e| {
        let button = |ui: &Ui, n: NodeId| ui.type_name(n) == "Button";
        if !button(ui, e.target) && !ui.parent(e.target).is_some_and(|p| button(ui, p)) {
            open_friends(ui);
        }
    });
    ui.set_style(card, "-fx-cursor: hand;");
    card
}
