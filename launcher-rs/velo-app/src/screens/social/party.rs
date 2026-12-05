//! `ui/PartyView`: who's in (heads, online status, the leader's crown), invites both ways, party chat, and the
//! leader's tools - make someone else leader, remove a member, share your mod profile and launch together.

use crate::app::app;
use crate::screens::kit;
use crate::{data, widgets};
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::rc::Rc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use velo_core::instance::Instance;
use velo_net::social::Friend;
use velo_ui::prelude::*;

struct View {
    root: NodeId,
    feedback: NodeId,
    /// The width arranger of the current columns.
    arrange: RefCell<Option<Rc<dyn Fn(&mut Ui)>>>,
    /// Voice rings of the shown members (uuid without dashes -> ring, colour), lit while they speak.
    rings: RefCell<HashMap<String, (NodeId, String)>>,
    /// Who speaks right now, from `GET /v1/voice/party` (uuids without dashes).
    speaking: RefCell<HashSet<String>>,
    /// Your own voice line ("In voice - 2 others - 38 ms"), kept across rebuilds and refreshed by the voice poll.
    voice_status: NodeId,
}

type Handle = Rc<View>;

pub fn build(ui: &mut Ui) -> NodeId {
    let root = ui.vbox(14.0, &[]);
    let feedback = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(feedback, true);
    let voice_status = widgets::label(ui, &voice_status_text(), &["settings-row-hint"]);
    ui.set_wrap_text(voice_status, true);
    let view: Handle = Rc::new(View {
        root,
        feedback,
        voice_status,
        arrange: RefCell::new(None),
        rings: RefCell::new(HashMap::new()),
        speaking: RefCell::new(HashSet::new()),
    });
    ui.set_data(root, view.clone());
    let handle = std::sync::Mutex::new(ui.handle());
    let listener = app().net.social.add_party_listener(move |_| {
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
            if let Some(view) = ui.data::<Handle>(root) {
                let view = (*view).clone();
                rebuild(ui, &view);
            }
        });
    });
    let alive = Arc::new(AtomicBool::new(true));
    poll_voice(ui, root, alive.clone());
    let seen = Cell::new(false);
    ui.listen(root, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            seen.set(true);
        } else if seen.get() {
            app().net.social.remove_party_listener(listener);
            alive.store(false, Ordering::Relaxed);
        }
    });
    let v = view.clone();
    ui.listen(root, Prop::Width, move |ui, _| {
        let arrange = v.arrange.borrow().clone();
        if let Some(arrange) = arrange {
            arrange(ui);
        }
    });
    rebuild(ui, &view);
    root
}

fn str_of(v: &Value, key: &str) -> String {
    v.get(key).and_then(Value::as_str).unwrap_or("").to_string()
}

fn num(v: &Value, key: &str) -> i64 {
    v.get(key).and_then(Value::as_i64).unwrap_or(0)
}

fn array(v: &Value, key: &str) -> Vec<Value> {
    v.get(key).and_then(Value::as_array).cloned().unwrap_or_default()
}

fn rebuild(ui: &mut Ui, view: &Handle) {
    if !ui.exists(view.root) {
        return;
    }
    let social = app().net.social.clone();
    let party = social.party();
    *view.arrange.borrow_mut() = None;
    view.rings.borrow_mut().clear();
    // one header row: the title on the left, Leave on the same line at the right
    let top = ui.hbox(10.0, &[]);
    ui.set_alignment(top, Pos::CenterLeft);
    if let Some(p) = &party {
        let count = array(p, "members").len();
        let title = widgets::label(ui, &format!("Your party \u{b7} {count}/8"), &["settings-card-title"]);
        ui.set_min_width(title, 0.0);
        let spacer = widgets::hspacer(ui);
        let leave = widgets::button(ui, "Leave party", &["danger-ghost-button"]);
        ui.set_min_width(leave, USE_PREF_SIZE);
        let glyph = icons::icon_width(ui, "logout", 12.0, Rgba::web("#FF8A8F"), 2.2);
        ui.set_graphic(leave, Some(glyph));
        let v = view.clone();
        ui.on_action(leave, move |ui, _| act(ui, &v, |s| s.party_leave(), "You left the party".into()));
        ui.add_all(top, &[title, spacer, leave]);
    } else {
        ui.set_shown(top, false);
        ui.set_managed(top, false);
    }

    let content = ui.vbox(14.0, &[]);
    for invite in social.party_invites() {
        let card = invite_card(ui, view, &invite);
        ui.add(content, card);
    }
    if social.session_token().is_none() && !social.is_demo() {
        let h = hint(ui, &format!("Sign in and connect to the Velo server to use parties. {}", social.status()));
        ui.add(content, h);
    } else if let Some(party) = &party {
        // side by side when there's room; in a narrow panel the chat goes under the members with the full width
        let members = members_column(ui, view, party);
        let chat = chat_column(ui, view, party);
        let columns = ui.stack(&[]);
        let narrow_now = Rc::new(Cell::new(false));
        let root = view.root;
        let arrange: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
            if !ui.exists(columns) {
                return;
            }
            let width = ui.width(root);
            let narrow = width > 0.0 && width < 760.0;
            if narrow == narrow_now.get() && !ui.children(columns).is_empty() {
                return;
            }
            narrow_now.set(narrow);
            for node in [members, chat] {
                if let Some(parent) = ui.parent(node) {
                    ui.remove(parent, node);
                }
            }
            let boxed = if narrow {
                ui.set_min_width(members, 0.0);
                ui.set_pref_width(members, USE_COMPUTED_SIZE);
                ui.set_max_height(members, 300.0);
                let stack = ui.vbox(12.0, &[members, chat]);
                ui.set_vgrow(chat, Priority::Always);
                stack
            } else {
                ui.set_min_width(members, 320.0);
                ui.set_pref_width(members, 360.0);
                ui.set_max_height(members, MAX);
                let row = ui.hbox(16.0, &[members, chat]);
                ui.set_hgrow(chat, Priority::Always);
                row
            };
            ui.rebuild(columns, &[boxed]);
        });
        arrange(ui);
        *view.arrange.borrow_mut() = Some(arrange);
        ui.set_vgrow(columns, Priority::Always);
        ui.add(content, columns);
        ui.set_vgrow(content, Priority::Always);
    } else {
        let empty = empty_state(ui, view);
        ui.add(content, empty);
    }
    // the feedback line lives across rebuilds
    if let Some(parent) = ui.parent(view.feedback) {
        ui.remove(parent, view.feedback);
    }
    ui.add(content, view.feedback);
    ui.set_vgrow(content, Priority::Always);
    ui.rebuild(view.root, &[top, content]);
}

fn empty_state(ui: &mut Ui, view: &Handle) -> NodeId {
    let card = ui.vbox(10.0, &[]);
    ui.add_class(card, "settings-card");
    let heading = widgets::label(ui, "Play together", &["settings-card-title"]);
    let text = widgets::label(
        ui,
        "Start a party and invite friends: chat from the launcher, play with the leader's mods and launch together. In game, ping spots for your party (Party Ping module) and share waypoints from the world map.",
        &["settings-row-hint"],
    );
    ui.set_wrap_text(text, true);
    let start = widgets::button(ui, "Start a party", &["primary-button"]);
    let v = view.clone();
    ui.on_action(start, move |ui, _| act(ui, &v, |s| s.party_create(), "Party started - invite your friends".into()));
    let invites = invite_row(ui, view);
    ui.add_all(card, &[heading, text, invites, start]);
    card
}

fn invite_card(ui: &mut Ui, view: &Handle, invite: &Value) -> NodeId {
    let from = str_of(invite, "fromName");
    let title = ui.label(&format!("{from} invited you to a party"));
    ui.set_style(title, "-fx-font-size: 15px; -fx-font-weight: bold;");
    let members = num(invite, "members");
    let sub = widgets::label(
        ui,
        &format!("{}'s party \u{b7} {members}{}", str_of(invite, "leaderName"), if members == 1 { " player" } else { " players" }),
        &["settings-row-hint"],
    );
    let text = ui.vbox(3.0, &[title, sub]);
    let join = widgets::button(ui, "Join party", &["primary-button"]);
    let decline = widgets::button(ui, "Decline", &["glass-button"]);
    for (button, yes) in [(join, true), (decline, false)] {
        let (v, party) = (view.clone(), str_of(invite, "party"));
        ui.on_action(button, move |ui, _| {
            let party = party.clone();
            let words = if yes { "You joined the party" } else { "Invite declined" };
            act(ui, &v, move |s| s.party_respond(&party, yes), words.into());
        });
    }
    let spacer = widgets::hspacer(ui);
    let head = widgets::head(ui, &str_of(invite, "from"), &from, 44.0);
    let row = ui.hbox(14.0, &[head, text, spacer, decline, join]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, 14.0);
    ui.set_style(
        row,
        "-fx-background-color: linear-gradient(to right, rgba(120,140,255,0.22), rgba(120,140,255,0.06)); -fx-background-radius: 14; -fx-border-color: rgba(140,160,255,0.45); -fx-border-radius: 14;",
    );
    row
}

/// Online friends first, as clickable heads - one click invites.
fn invite_row(ui: &mut Ui, view: &Handle) -> NodeId {
    let label = widgets::label(ui, "Invite friends", &["settings-row-hint"]);
    let mut chips = Vec::new();
    let social = app().net.social.clone();
    let state = social.snapshot();
    let mut taken = std::collections::HashSet::new();
    if let Some(party) = social.party() {
        for key in ["members", "invited"] {
            for e in array(&party, key) {
                taken.insert(str_of(&e, "uuid"));
            }
        }
    }
    if let Some(state) = &state {
        let mut friends: Vec<&Friend> = state.friends.iter().filter(|f| !taken.contains(&f.uuid)).collect();
        friends.sort_by_key(|f| (!f.online, f.username.to_lowercase()));
        for friend in friends.into_iter().take(24) {
            chips.push(invite_chip(ui, view, friend));
        }
    }
    if chips.is_empty() {
        let none = state.as_ref().is_none_or(|s| s.friends.is_empty());
        ui.set_text(label, if none { "Add friends on the Friends tab to invite them" } else { "Everyone's already invited" });
    }
    let grid = ui.vbox(8.0, &[]);
    for row in chips.chunks(INVITE_COLUMNS) {
        let line = ui.hbox(8.0, row);
        ui.set_alignment(line, Pos::TopLeft);
        ui.set_min_height(line, USE_PREF_SIZE);
        ui.add(grid, line);
    }
    ui.vbox(8.0, &[label, grid])
}

/// Invite chips per row: four fit the narrowest members column (300 px).
const INVITE_COLUMNS: usize = 4;
const CHIP_W: f64 = 68.0;

fn status_dot(ui: &mut Ui, online: bool) -> NodeId {
    let dot = ui.circle(5.0);
    ui.set_shape_fill(dot, Some(Rgba::web(if online { "#3ecf6e" } else { "#7a7a80" }).into()));
    ui.set_stroke(dot, Some(Rgba::web("#14141a").into()));
    ui.set_stroke_width(dot, 2.0);
    ui.set_child_alignment(dot, Pos::BottomRight);
    dot
}

fn invite_chip(ui: &mut Ui, view: &Handle, friend: &Friend) -> NodeId {
    let face = widgets::head(ui, &friend.uuid, &friend.username, 34.0);
    let head = ui.stack(&[face]);
    let dot = status_dot(ui, friend.online);
    ui.add(head, dot);
    let name = ui.label(&friend.username);
    // a real colour: without one the label fell back to JavaFX's dark default
    let color = if friend.online { "#f2eeee" } else { "#b9b3b6" };
    ui.set_style(name, &format!("-fx-font-size: 11px; -fx-text-fill: {color};"));
    // the chip's full width, ellipsized past it (the tooltip names them in full)
    ui.set_max_width(name, CHIP_W - 8.0);
    ui.set_text_overrun(name, Overrun::Ellipsis);
    let chip = ui.vbox(4.0, &[head, name]);
    ui.set_alignment(chip, Pos::TopCenter);
    ui.set_padding(chip, (6.0, 4.0, 6.0, 4.0));
    ui.set_min_width(chip, CHIP_W);
    ui.set_pref_width(chip, CHIP_W);
    ui.set_max_width(chip, CHIP_W);
    ui.set_min_height(chip, USE_PREF_SIZE);
    let idle = "-fx-background-radius: 10; -fx-cursor: hand;";
    ui.set_style(chip, idle);
    ui.on_mouse_entered(chip, move |ui, _| {
        ui.set_style(chip, "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 10; -fx-cursor: hand;")
    });
    ui.on_mouse_exited(chip, move |ui, _| ui.set_style(chip, idle));
    widgets::tooltip(ui, chip, &format!("Invite {}", friend.username));
    let (v, uuid, username) = (view.clone(), friend.uuid.clone(), friend.username.clone());
    ui.on_mouse_clicked(chip, move |ui, _| {
        let uuid = uuid.clone();
        act(ui, &v, move |s| s.party_invite(&uuid), format!("Invited {username}"));
    });
    ui.set_opacity(head, if friend.online { 1.0 } else { 0.7 });
    chip
}

fn members_column(ui: &mut Ui, view: &Handle, party: &Value) -> NodeId {
    let social = app().net.social.clone();
    let leader = social.is_party_leader();
    let me = social.my_uuid().unwrap_or_default();
    let column = ui.vbox(8.0, &[]);
    ui.set_pref_width(column, 340.0);
    ui.set_min_width(column, 300.0);
    let heading = widgets::label(ui, "Members", &["settings-card-title"]);
    ui.add(column, heading);
    let voice = voice_card(ui, view);
    ui.add(column, voice);
    for member in array(party, "members") {
        let row = member_row(ui, view, &member, leader, &me, false);
        ui.add(column, row);
    }
    for member in array(party, "invited") {
        let row = member_row(ui, view, &member, leader, &me, true);
        ui.add(column, row);
    }
    let invites = invite_row(ui, view);
    ui.add(column, invites);
    let tools = leader_tools(ui, view, party, leader);
    ui.add(column, tools);
    let scroll = kit::page_scroll(ui, column);
    ui.set_pref_width(scroll, 360.0);
    ui.set_min_width(scroll, 320.0);
    scroll
}

fn member_row(ui: &mut Ui, view: &Handle, member: &Value, i_am_leader: bool, me: &str, invited: bool) -> NodeId {
    let uuid = str_of(member, "uuid");
    let name = str_of(member, "name");
    let online = member.get("online").and_then(Value::as_bool).unwrap_or(false);
    let is_leader = member.get("leader").and_then(Value::as_bool).unwrap_or(false);
    let name_label = widgets::label(ui, &format!("{name}{}", if uuid == me { " (you)" } else { "" }), &["settings-row-label"]);
    let activity = if invited {
        "Invited".to_string()
    } else if !online {
        "Offline".to_string()
    } else {
        activity_text(member.get("activity").and_then(Value::as_str), member.get("detail").and_then(Value::as_str))
    };
    let sub = widgets::label(ui, &activity, &["settings-row-hint"]);
    ui.set_wrap_text(sub, true);
    ui.set_min_width(sub, 0.0);
    widgets::tooltip(ui, sub, &activity);
    ui.set_min_width(name_label, 0.0);
    ui.set_text_overrun(name_label, Overrun::Ellipsis);
    let text = ui.vbox(2.0, &[name_label, sub]);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let face = widgets::head(ui, &uuid, &name, 34.0);
    let head = ui.stack(&[face]);
    if let Some(ring) = voice_ring(ui, view, member) {
        ui.add(head, ring);
    }
    if !invited {
        let dot = status_dot(ui, online);
        ui.add(head, dot);
    }
    ui.set_min_size(head, 34.0, 34.0);
    if is_leader {
        // the leader's crown sits on the head (the row's text keeps its width)
        let crown = icons::icon(ui, "crown", 13.0, Rgba::web("#FFC53D"));
        ui.set_child_alignment(crown, Pos::TopLeft);
        ui.set_translate_x(crown, -4.0);
        ui.set_translate_y(crown, -7.0);
        ui.add(head, crown);
        widgets::tooltip(ui, head, &format!("{name} leads the party"));
    }
    let row = ui.hbox(10.0, &[head, text]);
    ui.set_alignment(row, Pos::CenterLeft);
    if i_am_leader && uuid != me {
        if !invited {
            let promote = icon_button(ui, "crown", "#FFC53D", &format!("Make {name} the party leader"));
            let (v, uuid, name) = (view.clone(), uuid.clone(), name.clone());
            ui.on_action(promote, move |ui, _| {
                let uuid = uuid.clone();
                act(ui, &v, move |s| s.party_transfer(&uuid), format!("{name} leads the party now"));
            });
            ui.add(row, promote);
        }
        let tip = if invited { format!("Cancel {name}'s invite") } else { format!("Remove {name} from the party") };
        let kick = icon_button(ui, "close", "#FF8A8F", &tip);
        let (v, uuid, name) = (view.clone(), uuid.clone(), name.clone());
        ui.on_action(kick, move |ui, _| {
            let uuid = uuid.clone();
            let words = if invited { "Invite cancelled".to_string() } else { format!("{name} was removed") };
            act(ui, &v, move |s| s.party_kick(&uuid), words);
        });
        ui.add(row, kick);
    }
    ui.add_class(row, "settings-row");
    ui.set_opacity(row, if invited { 0.65 } else { 1.0 });
    row
}

/// The voice-chat ring around a member's head, from the party's `voiceState` (absent: no voice, no ring): green when
/// connected, glowing while they speak, red when muted / deafened, grey without a microphone.
fn voice_ring(ui: &mut Ui, view: &Handle, member: &Value) -> Option<NodeId> {
    let voice = member.get("voiceState").filter(|v| v.is_object())?;
    let flag = |key: &str| voice.get(key).and_then(Value::as_bool).unwrap_or(false);
    if !flag("connected") {
        return None;
    }
    let color = if flag("muted") || flag("deafened") {
        "#FF6B6F"
    } else if flag("noMic") {
        "#8A8486"
    } else {
        "#3ECF6E"
    };
    let ring = widgets::region(ui, &[]);
    ui.set_min_size(ring, 38.0, 38.0);
    ui.set_max_size(ring, 38.0, 38.0);
    ui.set_style(ring, &format!("-fx-border-color: {color}; -fx-border-width: 2; -fx-border-radius: 9; -fx-background-color: transparent;"));
    ui.set_mouse_transparent(ring, true);
    let key = voice_key(&str_of(member, "uuid"));
    let speaking = flag("speaking") || view.speaking.borrow().contains(&key);
    set_glow(ui, ring, color, speaking);
    view.rings.borrow_mut().insert(key, (ring, color.to_string()));
    Some(ring)
}

fn set_glow(ui: &mut Ui, ring: NodeId, color: &str, on: bool) {
    let effect = on.then(|| {
        Effect::Shadow(velo_ui::value::Shadow { inner: false, color: Rgba::web(color), radius: 8.0, spread: 0.35, dx: 0.0, dy: 0.0 })
    });
    ui.set_effect(ring, effect);
}

fn voice_key(uuid: &str) -> String {
    uuid.replace('-', "").to_lowercase()
}

/// While the party page is open: who speaks, from `GET /v1/voice/party` every 400 ms when someone in the party is in
/// voice (the party view itself only changes when someone joins, mutes or deafens). Only the rings' glow changes.
fn poll_voice(ui: &mut Ui, root: NodeId, alive: Arc<AtomicBool>) {
    let handle = ui.handle();
    let social = app().net.social.clone();
    let spawned = std::thread::Builder::new().name("party-voice-poll".into()).spawn(move || {
        let mut last: Option<HashSet<String>> = None;
        let mut last_status = String::new();
        while alive.load(Ordering::Relaxed) {
            let status = voice_status_text();
            if status != last_status {
                last_status = status.clone();
                handle.run_later(move |ui| {
                    let Some(view) = ui.data::<Handle>(root) else { return };
                    if ui.exists(view.voice_status) {
                        ui.set_text(view.voice_status, &status);
                    }
                });
            }
            let anyone = social.party().is_some_and(|p| {
                array(&p, "members").iter().any(|m| m.get("voiceState").and_then(|v| v.get("connected")).and_then(Value::as_bool) == Some(true))
            });
            let now: HashSet<String> = if anyone {
                social
                    .voice_party()
                    .and_then(|v| v.get("speaking").and_then(Value::as_array).cloned())
                    .unwrap_or_default()
                    .iter()
                    .filter_map(Value::as_str)
                    .map(voice_key)
                    .collect()
            } else {
                HashSet::new()
            };
            if last.as_ref() != Some(&now) {
                last = Some(now.clone());
                handle.run_later(move |ui| {
                    let Some(view) = ui.data::<Handle>(root) else { return };
                    let view = (*view).clone();
                    *view.speaking.borrow_mut() = now;
                    let rings: Vec<(String, NodeId, String)> =
                        view.rings.borrow().iter().map(|(k, (n, c))| (k.clone(), *n, c.clone())).collect();
                    for (key, ring, color) in rings {
                        if ui.exists(ring) {
                            let on = view.speaking.borrow().contains(&key);
                            set_glow(ui, ring, &color, on);
                        }
                    }
                });
            }
            let fast = anyone || crate::voice::engine().is_some_and(|e| e.connected());
            std::thread::sleep(std::time::Duration::from_millis(if fast { 400 } else { 1000 }));
        }
    });
    if let Err(e) = spawned {
        eprintln!("party voice poll: {e}");
    }
}

fn voice_status_text() -> String {
    crate::voice::engine().map(|e| e.status()).unwrap_or_else(|| "Voice chat isn't running".into())
}

/// Talking from the launcher (always 2D - you have no position): on/off, mute, deafen, microphone and speakers.
fn voice_card(ui: &mut Ui, view: &Handle) -> NodeId {
    let card = ui.vbox(6.0, &[]);
    let title = widgets::label(ui, "Voice chat", &["settings-card-title"]);
    ui.add(card, title);
    if let Some(parent) = ui.parent(view.voice_status) {
        ui.remove(parent, view.voice_status);
    }
    ui.add(card, view.voice_status);
    let Some(engine) = crate::voice::engine() else {
        return card;
    };
    let c = engine.config();
    let toggles = ui.hbox(14.0, &[]);
    for (text, on, which) in [("Voice chat", c.enabled, 0), ("Mute microphone", c.muted, 1), ("Deafen", c.deafened, 2)] {
        let check = ui.check_box(text);
        ui.set_selected(check, on);
        let e = engine.clone();
        ui.on_action(check, move |ui, _| {
            let on = ui.is_selected(check);
            e.update(|c| match which {
                0 => c.enabled = on,
                1 => c.muted = on,
                _ => c.deafened = on,
            });
        });
        ui.add(toggles, check);
    }
    ui.add(card, toggles);
    let devices = ui.hbox(10.0, &[]);
    for input in [true, false] {
        let label = widgets::label(ui, if input { "Microphone" } else { "Speakers" }, &["settings-row-hint"]);
        let combo = ui.combo_box(&["System default"]);
        ui.set_pref_width(combo, 170.0);
        ui.set_min_width(combo, 0.0);
        let current = if input { c.input_device.clone() } else { c.output_device.clone() };
        ui.set_combo_value(combo, current.as_deref().unwrap_or("System default"));
        // listing devices can take a moment (ALSA): off the UI thread
        widgets::background(
            ui,
            move || if input { crate::voice::input_devices() } else { crate::voice::output_devices() },
            move |ui, names: Vec<String>| {
                if !ui.exists(combo) {
                    return;
                }
                let mut items: Vec<&str> = vec!["System default"];
                items.extend(names.iter().map(String::as_str));
                ui.set_items(combo, &items);
                ui.set_combo_value(combo, current.as_deref().unwrap_or("System default"));
            },
        );
        let e = engine.clone();
        ui.on_action(combo, move |ui, _| {
            let Some(v) = ui.combo_value(combo) else { return };
            let pick = (&*v != "System default").then(|| v.to_string());
            e.update(|c| {
                if input {
                    c.input_device = pick;
                } else {
                    c.output_device = pick;
                }
            });
        });
        let pair = ui.vbox(2.0, &[label, combo]);
        ui.set_hgrow(pair, Priority::Always);
        ui.add(devices, pair);
    }
    ui.add(card, devices);
    let note = widgets::label(
        ui,
        "In the launcher you hear the whole party (2D). Reports can include the last 60 seconds of party voice.",
        &["settings-row-hint"],
    );
    ui.set_wrap_text(note, true);
    ui.add(card, note);
    ui.add_class(card, "settings-row");
    card
}

/// A square icon-only button with a tooltip (row actions that must never be cut off).
fn icon_button(ui: &mut Ui, icon: &str, color: &str, tip: &str) -> NodeId {
    let button = ui.button("");
    let glyph = icons::icon(ui, icon, 14.0, Rgba::web(color));
    ui.set_graphic(button, Some(glyph));
    ui.add_classes(button, &["icon-button", "icon-button-flat"]);
    ui.set_min_width(button, USE_PREF_SIZE);
    widgets::tooltip(ui, button, tip);
    button
}

/// The theme's accent lifted towards white, readable as text on the dark panels.
fn accent_text() -> String {
    let a = app().theme().accent_start;
    let lift = |c: i32| (c + (255 - c) * 2 / 5).clamp(0, 255);
    format!("#{:02X}{:02X}{:02X}", lift((a >> 16) & 0xFF), lift((a >> 8) & 0xFF), lift(a & 0xFF))
}

fn activity_text(kind: Option<&str>, detail: Option<&str>) -> String {
    let Some(kind) = kind else { return "Online".into() };
    match kind {
        "launcher" => "In the launcher".into(),
        "menu" => "In the menus".into(),
        "server" => detail.map_or_else(|| "Playing online".into(), |d| format!("Playing on {d}")),
        "singleplayer" => "In singleplayer".into(),
        _ => detail.map_or_else(|| "Online".into(), str::to_string),
    }
}

fn leader_tools(ui: &mut Ui, view: &Handle, party: &Value, leader: bool) -> NodeId {
    let card = ui.vbox(8.0, &[]);
    ui.add_class(card, "settings-card");
    let heading = widgets::label(ui, if leader { "Leader tools" } else { "Party settings" }, &["settings-card-title"]);
    ui.add(card, heading);
    let sync = party.get("sync").filter(|s| s.is_object()).cloned();
    let settings = data::settings(&app().env);
    let feedback = view.feedback;
    if leader {
        let share = ui.check_box("Everyone uses my mods");
        ui.set_selected(share, sync.is_some());
        let hint_text = match &sync {
            Some(s) => format!("Sharing \"{}\" ({} mods, {})", str_of(s, "profile"), array(s, "mods").len(), str_of(s, "mcVersion")),
            None => "Members get asked to switch their profile to your mods until the party ends.".into(),
        };
        let share_hint = widgets::label(ui, &hint_text, &["settings-row-hint"]);
        ui.set_wrap_text(share_hint, true);
        let v = view.clone();
        ui.on_action(share, move |ui, _| {
            if !ui.is_selected(share) {
                act(ui, &v, |s| s.party_sync(None), "Stopped sharing your mods".into());
                return;
            }
            let Some(profile) = app().current_profile() else {
                ui.set_selected(share, false);
                ui.set_text(feedback, "Pick a profile on Home first");
                return;
            };
            ui.set_disable(share, true);
            ui.set_text(feedback, "Preparing your mod list...");
            build_sync(ui, &v, share, profile);
        });
        let together = ui.check_box("Launch together - when I press Play, everyone launches");
        ui.set_selected(together, settings.party_launch_together);
        ui.on_action(together, move |ui, _| {
            let on = ui.is_selected(together);
            data::update_settings(&app().env, |s| s.party_launch_together = on);
        });
        ui.add_all(card, &[share, share_hint, together]);
    } else {
        let info_text = match &sync {
            Some(s) => format!("The leader shares \"{}\" - your launcher asks before switching your mods.", str_of(s, "profile")),
            None => "The leader isn't sharing their mods.".into(),
        };
        let info = widgets::label(ui, &info_text, &["settings-row-hint"]);
        ui.set_wrap_text(info, true);
        ui.add(card, info);
        let profile = app().current_profile();
        if let Some(profile) = profile.filter(|p| app().net.mod_sync.is_synced(p)) {
            let restore = widgets::button(ui, "Restore my own mods", &["glass-button"]);
            let v = view.clone();
            ui.on_action(restore, move |ui, _| {
                ui.set_disable(restore, true);
                restore_mods(ui, &v, profile.clone());
            });
            ui.add(card, restore);
        }
        let follow = ui.check_box("Launch when the leader launches");
        ui.set_selected(follow, settings.party_follow_launches);
        ui.on_action(follow, move |ui, _| {
            let on = ui.is_selected(follow);
            data::update_settings(&app().env, |s| s.party_follow_launches = on);
        });
        ui.add(card, follow);
    }
    card
}

/// Progress text from a worker thread into the feedback line.
fn status_sink(ui: &mut Ui, label: NodeId) -> impl FnMut(String) + Send + 'static {
    let mut handle = ui.handle();
    move |text: String| handle.run_later(move |ui| ui.set_text(label, &text))
}

fn build_sync(ui: &mut Ui, view: &Handle, share: NodeId, profile: Instance) {
    let sync = app().net.mod_sync.clone();
    let status = status_sink(ui, view.feedback);
    let name = data::name_of(&profile).to_string();
    let v = view.clone();
    widgets::background(
        ui,
        move || sync.build_sync(&profile, status).map_err(|e| e.to_string()),
        move |ui, payload| {
            ui.set_disable(share, false);
            match payload {
                Err(error) => {
                    ui.set_selected(share, false);
                    ui.set_text(v.feedback, &format!("Couldn't read your mods: {error}"));
                }
                Ok(payload) => act(ui, &v, move |s| s.party_sync(Some(payload)), format!("Shared \"{name}\" with the party")),
            }
        },
    );
}

fn restore_mods(ui: &mut Ui, view: &Handle, profile: Instance) {
    let sync = app().net.mod_sync.clone();
    let status = status_sink(ui, view.feedback);
    let v = view.clone();
    widgets::background(
        ui,
        move || sync.restore(&profile, status).map_err(|e| e.to_string()),
        move |ui, answer| match answer {
            Ok(()) => {
                ui.set_text(v.feedback, "Your mods are back");
                rebuild(ui, &v);
            }
            Err(e) => ui.set_text(v.feedback, &format!("Restore failed: {e}")),
        },
    );
}

fn chat_column(ui: &mut Ui, view: &Handle, party: &Value) -> NodeId {
    let heading = widgets::label(ui, "Party chat", &["settings-card-title"]);
    let list = ui.vbox(6.0, &[]);
    ui.set_padding(list, 6.0);
    for line in array(party, "chat") {
        let node = chat_line(ui, &line);
        ui.add(list, node);
    }
    let scroll = kit::page_scroll(ui, list);
    ui.set_vgrow(scroll, Priority::Always);
    ui.set_vvalue(scroll, 1.0);
    ui.run_later(move |ui| ui.set_vvalue(scroll, 1.0));
    let input = ui.text_field("");
    ui.set_prompt_text(input, "Message your party...");
    ui.set_hgrow(input, Priority::Always);
    let send = widgets::button(ui, "Send", &["primary-button"]);
    let feedback = view.feedback;
    let send_now = move |ui: &mut Ui| {
        let text = ui.get_text(input).trim().to_string();
        if text.is_empty() {
            return;
        }
        ui.clear_text(input);
        let social = app().net.social.clone();
        widgets::background(ui, move || social.party_chat(&text), move |ui, error| {
            if let Some(error) = error {
                ui.set_text(feedback, &error);
            }
        });
    };
    ui.on_action(send, move |ui, _| send_now(ui));
    ui.on_action(input, move |ui, _| send_now(ui));
    let input_row = ui.hbox(8.0, &[input, send]);
    let column = ui.vbox(8.0, &[heading, scroll, input_row]);
    ui.add_class(column, "settings-card");
    column
}

fn chat_line(ui: &mut Ui, line: &Value) -> NodeId {
    let kind = str_of(line, "kind");
    let text = str_of(line, "text");
    let when = chrono::DateTime::from_timestamp_millis(num(line, "time"))
        .map(|t| t.with_timezone(&chrono::Local).format("%H:%M").to_string())
        .unwrap_or_default();
    if kind == "system" {
        let system = ui.label(&format!("{when}  {text}"));
        ui.set_style(system, "-fx-text-fill: #B4B9C6; -fx-font-style: italic;");
        ui.set_wrap_text(system, true);
        return system;
    }
    let name = str_of(line, "name");
    let from = str_of(line, "from");
    let mine = from == "me" || app().net.social.my_uuid().is_some_and(|me| me == from);
    let who = ui.label(if mine { "You" } else { &name });
    let name_color = if mine { accent_text() } else { "#F2EEEE".to_string() };
    ui.set_style(who, &format!("-fx-font-weight: bold; -fx-text-fill: {name_color};"));
    let body = ui.label(&text);
    ui.set_wrap_text(body, true);
    ui.set_min_width(body, 0.0);
    ui.set_style(body, if kind == "waypoint" { "-fx-text-fill: #8fb8ff;" } else { "-fx-text-fill: #ECE8E8;" });
    let time = widgets::label(ui, &when, &["settings-row-hint"]);
    let head_line = ui.hbox(6.0, &[who, time]);
    let text_box = ui.vbox(1.0, &[head_line, body]);
    ui.set_min_width(text_box, 0.0);
    ui.set_hgrow(text_box, Priority::Always);
    let face = widgets::head(ui, &str_of(line, "from"), &name, 22.0);
    let row = ui.hbox(8.0, &[face, text_box]);
    ui.set_alignment(row, Pos::TopLeft);
    row
}

fn act(ui: &mut Ui, view: &Handle, call: impl FnOnce(&std::sync::Arc<velo_net::social::LauncherSocial>) -> Option<String> + Send + 'static, success: String) {
    ui.set_text(view.feedback, "...");
    let social = app().net.social.clone();
    let view = view.clone();
    widgets::background(
        ui,
        move || call(&social),
        move |ui, error| {
            ui.set_text(view.feedback, &error.unwrap_or(success));
            rebuild(ui, &view);
        },
    );
}

fn hint(ui: &mut Ui, text: &str) -> NodeId {
    let label = widgets::label(ui, text, &["settings-row-hint"]);
    ui.set_wrap_text(label, true);
    label
}
