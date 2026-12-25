//! `ui/FriendsView` and `LauncherApp.showFriends` / `showParty`: the same friends, requests, blocks and messages as
//! the in-game Friends menu. Add friends by username or UUID, see who's online and where they play, chat, join a
//! friend's server in one click, and hide your own status. The party sits next to it.

use super::{party, report_dialog};
#[path = "friends_stage.rs"]
mod stage;
use crate::shell::motion;
use crate::shell::popover::{self, Side};
use crate::app::{app, App};
use crate::screens::{kit, parts};
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use std::rc::Rc;
use velo_net::social::{Friend, FriendRequest, Message, State};
use velo_ui::prelude::*;

const WIDTH: f64 = 460.0;

thread_local! {
    static BLOCKED_OPEN: Cell<bool> = const { Cell::new(false) };
    /// `friendsTabParty`: show the party column even on a narrow window (`showParty`).
    static PARTY_TAB: Cell<bool> = const { Cell::new(false) };
}

/// `LauncherApp.showFriends`.
pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    app.set_active_page(ui, "friends");
    let friends = build(ui);
    ui.add_class(friends, "page");
    parts::side_page(app, ui, friends, WIDTH);
    if PARTY_TAB.with(|p| p.replace(false)) {
        ui.run_later(|ui| party_panel(ui));
    }
}

/// The party (members, voice chat, party chat) as a sheet; the page itself only shows the stage and the friends.
pub fn party_panel(ui: &mut Ui) {
    open_party(ui);
}

/// The sheet, already dropping the friends list when it was opened to invite.
pub fn party_invite(ui: &mut Ui) {
    let party = open_party(ui);
    party::invite_now(ui, party);
}

fn open_party(ui: &mut Ui) -> NodeId {
    let party = party::build(ui);
    ui.set_padding(party, (0.0, 12.0, 0.0, 0.0));
    let scroll = kit::page_scroll(ui, party);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_max_height(scroll, 640.0);
    parts::dialog(ui, "Party", scroll, 540.0);
    party
}

/// `LauncherApp.showParty`.
pub fn show_party(app: &Rc<App>, ui: &mut Ui) {
    PARTY_TAB.with(|p| p.set(true));
    show(app, ui);
}

#[derive(Default)]
struct View {
    chat_open: bool,
    /// Which way the next rebuild slides in: a chat opening, or the list coming back.
    arrive: Option<f64>,
    closing: bool,
    selected: Option<String>,
    draft: String,
    add_draft: String,
    add_focused: bool,
    add_field: Option<NodeId>,
    feedback: String,
    feedback_error: bool,
    loaded: HashSet<String>,
    current_split: Option<NodeId>,
    rebuild_queued: bool,
    chat_refresh_queued: bool,
    /// What the list page shows now: an event that changes none of it leaves the nodes alone (no flashing heads).
    shown: String,
    list_scroll: Option<NodeId>,
    visibility: Option<NodeId>,
}

/// Everything the page draws, as one string.
fn signature(view: &View, state: &State) -> String {
    use std::fmt::Write;
    let mut s = format!("{}|{}|{}|{:?}|{}|", view.chat_open, view.feedback, view.feedback_error, view.selected.as_ref().filter(|_| view.chat_open), BLOCKED_OPEN.with(Cell::get));
    for f in &state.friends {
        let _ = write!(s, "{},{},{},{},{},{:?};", f.uuid, f.username, f.online, f.unread, describe(f), joinable(f));
    }
    for r in state.incoming.iter().chain(&state.outgoing) {
        let _ = write!(s, "r{},{};", r.uuid, ago(r.time));
    }
    for b in &state.blocked {
        let _ = write!(s, "b{};", b.uuid);
    }
    s
}

type Handle = Rc<RefCell<View>>;

fn state_of(ui: &Ui, root: NodeId) -> Option<Handle> {
    ui.data::<Handle>(root).map(|h| (*h).clone())
}

pub fn build(ui: &mut Ui) -> NodeId {
    let root = ui.stack(&[]);
    let view: Handle = Rc::default();
    ui.set_data(root, view);
    let handle = std::sync::Mutex::new(ui.handle());
    let listener = app().net.social.add_listener(move |event| {
        let kind = event.kind.clone();
        let message = event.message.as_ref().map(|m| (m.from.clone(), m.to.clone()));
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| on_event(ui, root, &kind, message));
    });
    // stop listening once the tab is navigated away from (the node leaves the scene)
    let seen = Cell::new(false);
    ui.listen(root, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            seen.set(true);
        } else if seen.get() {
            app().net.social.remove_listener(listener);
        }
    });
    rebuild(ui, root);
    root
}

fn on_event(ui: &mut Ui, root: NodeId, kind: &str, message: Option<(String, String)>) {
    if !ui.exists(root) {
        return;
    }
    let Some(view) = state_of(ui, root) else { return };
    if kind == "message" {
        let selected = view.borrow().selected.clone();
        if let (Some(selected), Some((from, to))) = (selected, message) {
            if selected == from || selected == to {
                let social = app().net.social.clone();
                std::thread::spawn(move || {
                    social.mark_read(&selected);
                });
            }
        }
    }
    app().refresh_friends_badge(ui);
    let split = view.borrow().current_split;
    if kind == "message" && view.borrow().chat_open && split.is_some() {
        // a message only changes the chat: the list (and its glass) stays as it is
        queue_chat_refresh(ui, root);
        return;
    }
    queue_rebuild(ui, root);
}

/// Many events in a row (read receipts, presence, the conversation arriving) = one rebuild.
fn queue_rebuild(ui: &mut Ui, root: NodeId) {
    let Some(view) = state_of(ui, root) else { return };
    if std::mem::replace(&mut view.borrow_mut().rebuild_queued, true) {
        return;
    }
    ui.run_later(move |ui| {
        if let Some(view) = state_of(ui, root) {
            view.borrow_mut().rebuild_queued = false;
            rebuild(ui, root);
        }
    });
}

fn queue_chat_refresh(ui: &mut Ui, root: NodeId) {
    let Some(view) = state_of(ui, root) else { return };
    if std::mem::replace(&mut view.borrow_mut().chat_refresh_queued, true) {
        return;
    }
    ui.run_later(move |ui| {
        let Some(view) = state_of(ui, root) else { return };
        view.borrow_mut().chat_refresh_queued = false;
        let state = app().net.social.snapshot();
        let (queued, split, open) = {
            let v = view.borrow();
            (v.rebuild_queued, v.current_split, v.chat_open)
        };
        match (state, split) {
            (Some(state), Some(split)) if !queued && open && ui.window_of(split).is_some() && ui.children(split).len() >= 2 => {
                let drawer = chat_drawer(ui, root, &state);
                replace_drawer(ui, split, drawer);
            }
            _ => queue_rebuild(ui, root),
        }
    });
}

fn replace_drawer(ui: &mut Ui, split: NodeId, drawer: NodeId) {
    let kids = ui.children(split);
    ui.set_vgrow(drawer, Priority::Always);
    ui.set_children(split, &[kids[0], drawer]);
    ui.dispose(kids[1]);
}

fn rebuild(ui: &mut Ui, root: NodeId) {
    if !ui.exists(root) {
        return;
    }
    let Some(view) = state_of(ui, root) else { return };
    let add_field = view.borrow().add_field;
    if let Some(field) = add_field.filter(|f| ui.exists(*f)) {
        if ui.is_focused(field) {
            view.borrow_mut().add_focused = true;
        } else if ui.window_of(field).is_some() {
            view.borrow_mut().add_focused = false;
        }
    }
    let app = app();
    // the same page again (a presence heartbeat, your own status): only the status button changes
    if let Some(state) = app.net.social.snapshot() {
        let (same, button) = {
            let v = view.borrow();
            (v.shown == signature(&v, &state), v.visibility)
        };
        if let Some(button) = button.filter(|b| same && ui.exists(*b)) {
            let invisible = state.me.as_ref().is_some_and(|m| m.invisible);
            ui.set_text(button, if invisible { "Appearing offline" } else { "Online" });
            return;
        }
    }
    let scrolled = view.borrow().list_scroll.filter(|n| ui.exists(*n)).map(|n| ui.vvalue(n));
    view.borrow_mut().shown.clear();
    view.borrow_mut().visibility = None;
    if app.session().is_none() && !app.net.social.is_demo() {
        let node = centered(
            ui,
            "Sign in to use Friends",
            None,
            Some(("Sign In", Rc::new(|ui: &mut Ui| crate::app::app().begin_sign_in(ui)))),
        );
        ui.rebuild(root, &[node]);
        return;
    }
    let Some(state) = app.net.social.snapshot() else {
        let node = centered(ui, "Connecting to Velo Network...", Some(&app.net.social.status()), None);
        ui.rebuild(root, &[node]);
        return;
    };
    let [search, add, visibility] = me_and_add(ui, root, &state);
    let header = parts::page_header(ui, "Friends", &[visibility]);
    ui.set_hgrow(search, Priority::Always);
    let add_row = ui.hbox(8.0, &[search, add]);
    ui.set_alignment(add_row, Pos::CenterLeft);

    // the list, or the open conversation in its place
    let list = build_left(ui, root, &state);
    ui.set_vgrow(list, Priority::Always);
    let list_card = ui.vbox(0.0, &[list]);
    ui.set_vgrow(list_card, Priority::Always);
    let low = ui.vbox(0.0, &[list_card]);
    if view.borrow().chat_open {
        ui.set_shown(list_card, false);
        let chat = chat_drawer(ui, root, &state);
        ui.set_vgrow(chat, Priority::Always);
        ui.add(low, chat);
    }
    ui.set_vgrow(low, Priority::Always);
    let stage = stage::build(ui, Rc::new(party_panel), Rc::new(party_invite));
    let listing = !view.borrow().chat_open;
    // an open chat brings its own header
    ui.set_shown(header, listing);
    ui.set_shown(stage, listing);
    ui.set_shown(add_row, listing);
    let wrapper = ui.vbox(12.0, &[header, add_row, stage, low]);
    ui.set_min_width(wrapper, 0.0);
    {
        let mut v = view.borrow_mut();
        v.current_split = Some(low);
    }
    ui.rebuild(root, &[wrapper]);
    let scroll = view.borrow().list_scroll;
    if let (Some(at), Some(scroll)) = (scrolled, scroll) {
        ui.set_vvalue(scroll, at);
        ui.run_later(move |ui| {
            if ui.exists(scroll) {
                ui.set_vvalue(scroll, at);
            }
        });
    }
    let arrive = view.borrow_mut().arrive.take();
    if let Some(dx) = arrive {
        // the box that stays when the chat inside is refreshed
        if view.borrow().chat_open {
            motion::slide_in(ui, low, dx);
        } else {
            for node in [add_row, stage, low] {
                motion::slide_in(ui, node, dx);
            }
        }
    }
    let mut v = view.borrow_mut();
    v.visibility = Some(visibility);
    v.shown = signature(&v, &state);
}

// ---- left: me, add, list ----

fn group_header(ui: &mut Ui, title: &str, count: &str) -> NodeId {
    let title = widgets::label(ui, title, &["friend-group-title"]);
    let count = widgets::label(ui, count, &["friend-group-count"]);
    let header = ui.hbox(9.0, &[title, count]);
    ui.set_alignment(header, Pos::CenterLeft);
    ui.add_class(header, "friend-group-header");
    header
}

fn build_left(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let view = state_of(ui, root).expect("view");
    let left = ui.vbox(12.0, &[]);
    ui.set_max_width(left, MAX);
    if !state.incoming.is_empty() || !state.outgoing.is_empty() {
        let panel = requests_panel(ui, root, state);
        ui.add(left, panel);
    }
    let (feedback, error) = {
        let v = view.borrow();
        (v.feedback.clone(), v.feedback_error)
    };
    if !feedback.is_empty() {
        let info = ui.label(&feedback);
        ui.set_wrap_text(info, true);
        ui.set_text_fill(info, Rgba::web(if error { "#ff7070" } else { "#6fe39a" }));
        ui.set_font(info, FontSpec::new("System", 12.0));
        ui.add(left, info);
    }

    let list = ui.vbox(2.0, &[]);
    if state.friends.is_empty() {
        let empty = widgets::label(ui, "No friends yet", &["t-muted"]);
        ui.set_wrap_text(empty, true);
        ui.add(list, empty);
    }
    // online first, then offline - each under its own small header
    let online: Vec<&Friend> = state.friends.iter().filter(|f| f.online).collect();
    let offline: Vec<&Friend> = state.friends.iter().filter(|f| !f.online).collect();
    for (name, friends) in [("Online", online), ("Offline", offline)] {
        if friends.is_empty() {
            continue;
        }
        let header = group_header(ui, name, &friends.len().to_string());
        let group = ui.vbox(0.0, &[header]);
        ui.add_class(group, "friend-group");
        for (i, friend) in friends.iter().enumerate() {
            let row = friend_row(ui, root, friend);
            ui.add_class(row, if i + 1 < friends.len() { "friend-row-split" } else { "friend-row-last" });
            ui.add(group, row);
        }
        let spaced = !ui.children(list).is_empty();
        ui.set_margin(group, (if spaced { 12.0 } else { 0.0 }, 0.0, 0.0, 0.0));
        ui.add(list, group);
    }
    if !state.blocked.is_empty() {
        let spaced = !ui.children(list).is_empty();
        let blocked = blocked_group(ui, root, state, spaced);
        ui.add(list, blocked);
    }
    let scroll = kit::page_scroll(ui, list);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    ui.add(left, scroll);
    view.borrow_mut().list_scroll = Some(scroll);
    left
}

/// "Blocked" as a group you can fold open at the end of the list.
fn blocked_group(ui: &mut Ui, root: NodeId, state: &State, spaced: bool) -> NodeId {
    let open = BLOCKED_OPEN.with(Cell::get);
    let header = group_header(ui, "Blocked", &state.blocked.len().to_string());
    let push = widgets::hspacer(ui);
    let chevron = icons::icon_width(ui, if open { "chevron-up" } else { "chevron-down" }, 14.0, Rgba::web("#8A8486"), 2.2);
    ui.add_all(header, &[push, chevron]);
    ui.set_style(header, if open { "" } else { "-fx-background-radius: 22; -fx-border-width: 0;" });
    ui.set_cursor(header, Cursor::Hand);
    ui.on_mouse_clicked(header, move |ui, _| {
        BLOCKED_OPEN.with(|b| b.set(!b.get()));
        rebuild(ui, root);
    });
    let group = ui.vbox(0.0, &[header]);
    ui.add_class(group, "friend-group");
    if open {
        for (i, player) in state.blocked.iter().enumerate() {
            let name = widgets::label(ui, &player.username, &["t-strong"]);
            ui.set_opacity(name, 0.75);
            ui.set_hgrow(name, Priority::Always);
            ui.set_max_width(name, MAX);
            let unblock = widgets::button(ui, "Unblock", &["v-btn", "v-btn-small"]);
            ui.set_min_width(unblock, USE_PREF_SIZE);
            let (uuid, username) = (player.uuid.clone(), player.username.clone());
            ui.on_action(unblock, move |ui, _| {
                let uuid = uuid.clone();
                act(ui, root, move |s| s.unblock(&uuid), format!("Unblocked {username}"));
            });
            let head = widgets::head(ui, &player.uuid, &player.username, 30.0);
            let row = ui.hbox(12.0, &[head, name, unblock]);
            ui.set_alignment(row, Pos::CenterLeft);
            ui.add_class(row, "friend-row");
            ui.add_class(row, if i + 1 < state.blocked.len() { "friend-row-split" } else { "friend-row-last" });
            ui.add(group, row);
        }
    }
    if spaced {
        ui.set_margin(group, (12.0, 0.0, 0.0, 0.0));
    }
    group
}

/// The open conversation, in the list's place.
fn chat_drawer(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let chat = build_chat(ui, root, state);
    ui.set_vgrow(chat, Priority::Always);
    ui.set_min_height(chat, 0.0);
    ui.set_min_width(chat, 0.0);
    ui.on_key_pressed(chat, move |ui, e| {
        if e.key == KeyCode::Escape {
            e.consume();
            back_to_list(ui, root);
        }
    });
    chat
}

fn back_to_list(ui: &mut Ui, root: NodeId) {
    let Some(view) = state_of(ui, root) else { return };
    let split = {
        let mut v = view.borrow_mut();
        if v.closing {
            return;
        }
        v.closing = true;
        v.current_split
    };
    let back = move |ui: &mut Ui| {
        if let Some(view) = state_of(ui, root) {
            let mut v = view.borrow_mut();
            v.closing = false;
            v.chat_open = false;
            v.arrive = Some(-40.0);
        }
        ui.run_later(move |ui| rebuild(ui, root));
    };
    match split.filter(|s| ui.exists(*s)) {
        Some(split) => motion::slide_out(ui, split, 56.0, back),
        None => back(ui),
    }
}

/// Top bar tools: "add a friend" (search-styled field + Add) and your status switch.
fn me_and_add(ui: &mut Ui, root: NodeId, state: &State) -> [NodeId; 3] {
    let view = state_of(ui, root).expect("view");
    let invisible = state.me.as_ref().is_some_and(|m| m.invisible);
    let visibility = widgets::button(ui, if invisible { "Appearing offline" } else { "Online" }, &["v-btn", "v-btn-small"]);
    ui.set_min_width(visibility, USE_PREF_SIZE);
    widgets::tooltip(
        ui,
        visibility,
        if invisible {
            "Let friends see you're online and where you play"
        } else {
            "Change your status: appear offline to all friends, also in game, until you switch back"
        },
    );
    ui.on_action(visibility, move |ui, _| {
        let now = ui.get_text(visibility) != "Appearing offline";
        ui.set_text(visibility, if now { "Appearing offline" } else { "Online" });
        let social = app().net.social.clone();
        widgets::background(ui, move || social.set_invisible(now), move |ui, error| {
            let words = if now { "You now appear offline" } else { "Friends can see you again" };
            parts::toast(ui, &error.unwrap_or_else(|| words.to_string()));
        });
    });
    // add friend
    let (draft, focused) = {
        let v = view.borrow();
        (v.add_draft.clone(), v.add_focused)
    };
    let v = view.clone();
    let (search, add) = parts::search(ui, "Search or add a friend", move |_, text| v.borrow_mut().add_draft = text.to_string());
    ui.set_text(add, &draft);
    ui.set_id(add, "add-friend");
    view.borrow_mut().add_field = Some(add);
    if focused {
        ui.run_later(move |ui| {
            if ui.exists(add) {
                ui.request_focus(add);
                let len = ui.get_text(add).chars().count();
                ui.position_caret(add, len);
            }
        });
    }
    ui.set_min_width(search, 0.0);
    let add_button = widgets::button(ui, "Add", &["v-btn", "v-primary"]);
    ui.set_min_width(add_button, USE_PREF_SIZE);
    let submit = move |ui: &mut Ui| {
        let target = ui.get_text(add).trim().to_string();
        if target.is_empty() {
            return;
        }
        let social = app().net.social.clone();
        let who = target.clone();
        widgets::background(
            ui,
            move || social.send_request(&who),
            move |ui, error| {
                if let Some(view) = state_of(ui, root) {
                    let mut v = view.borrow_mut();
                    if error.is_none() {
                        v.add_draft.clear();
                    }
                    v.feedback_error = error.is_some();
                    v.feedback = error.unwrap_or_else(|| format!("Friend request sent to {target}"));
                }
                rebuild(ui, root);
            },
        );
    };
    ui.on_action(add_button, move |ui, _| submit(ui));
    ui.on_action(add, move |ui, _| submit(ui));
    [search, add_button, visibility]
}

/// Friend requests as their own panel on top of the list (Accept / Decline right there).
fn requests_panel(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let sent = if state.outgoing.is_empty() { String::new() } else { format!("  \u{b7}  {} sent", state.outgoing.len()) };
    let header = group_header(ui, "Requests", &format!("{}{sent}", state.incoming.len()));
    let panel = ui.vbox(0.0, &[header]);
    ui.add_class(panel, "friend-group");
    let row_of = |ui: &mut Ui, request: &FriendRequest, line: String, buttons: &[NodeId]| {
        let name = widgets::label(ui, &request.username, &["t-strong"]);
        let when = widgets::label(ui, &line, &["t-muted"]);
        ui.set_style(when, "-fx-font-size: 12px;");
        let text = ui.vbox(2.0, &[name, when]);
        ui.set_hgrow(text, Priority::Always);
        let head = widgets::head(ui, &request.uuid, &request.username, 34.0);
        let row = ui.hbox(12.0, &[head, text]);
        ui.add_all(row, buttons);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add_class(row, "friend-row");
        row
    };
    for (i, request) in state.incoming.iter().enumerate() {
        let deny = widgets::button(ui, "Decline", &["v-btn", "v-btn-small"]);
        ui.set_min_width(deny, USE_PREF_SIZE);
        let accept = widgets::button(ui, "Accept", &["v-btn", "v-btn-small", "v-primary"]);
        ui.set_min_width(accept, USE_PREF_SIZE);
        for (button, yes) in [(deny, false), (accept, true)] {
            let (uuid, name) = (request.uuid.clone(), request.username.clone());
            ui.on_action(button, move |ui, _| {
                let uuid = uuid.clone();
                let words = if yes { format!("You're now friends with {name}") } else { format!("Declined {name}") };
                act(ui, root, move |s| s.respond(&uuid, yes), words);
            });
        }
        let row = row_of(ui, request, format!("Wants to be friends  \u{b7}  {}", ago(request.time)), &[deny, accept]);
        if i + 1 < state.incoming.len() || !state.outgoing.is_empty() {
            ui.add_class(row, "friend-row-split");
        }
        ui.add(panel, row);
    }
    for (i, request) in state.outgoing.iter().enumerate() {
        let cancel = widgets::button(ui, "Cancel", &["v-btn", "v-btn-small"]);
        ui.set_min_width(cancel, USE_PREF_SIZE);
        let (uuid, name) = (request.uuid.clone(), request.username.clone());
        ui.on_action(cancel, move |ui, _| {
            let uuid = uuid.clone();
            act(ui, root, move |s| s.cancel_request(&uuid), format!("Cancelled request to {name}"));
        });
        let row = row_of(ui, request, format!("Waiting for them  \u{b7}  sent {}", ago(request.time)), &[cancel]);
        if i + 1 < state.outgoing.len() {
            ui.add_class(row, "friend-row-split");
        }
        ui.add(panel, row);
    }
    panel
}

fn joinable(friend: &Friend) -> Option<String> {
    let activity = friend.activity.as_ref().filter(|_| friend.online)?;
    if activity.kind.as_deref() != Some("server") {
        return None;
    }
    activity.detail.clone().filter(|d| !d.trim().is_empty())
}

fn friend_row(ui: &mut Ui, root: NodeId, friend: &Friend) -> NodeId {
    let view = state_of(ui, root).expect("view");
    let row = ui.hbox(10.0, &[]);
    ui.add_class(row, "friend-row");
    ui.put_property(row, "velo.friend", friend.uuid.clone());
    if view.borrow().chat_open && view.borrow().selected.as_deref() == Some(friend.uuid.as_str()) {
        ui.add_class(row, "friend-row-selected");
    }
    ui.set_alignment(row, Pos::CenterLeft);
    let head = widgets::head(ui, &friend.uuid, &friend.username, 34.0);
    let name = widgets::label(ui, &friend.username, &["v-strong"]);
    ui.set_opacity(name, if friend.online { 1.0 } else { 0.7 });
    let status = widgets::label(ui, &describe(friend), &["v-small"]);
    ui.set_wrap_text(status, true);
    ui.set_wrap_text(name, true);
    let text = ui.vbox(1.0, &[name, status]);
    ui.set_hgrow(text, Priority::Always);
    ui.set_min_width(text, 0.0);
    ui.add_all(row, &[head, text]);
    if let Some(address) = joinable(friend) {
        let join = widgets::button(ui, "Join", &["v-btn", "v-btn-small"]);
        ui.set_min_width(join, USE_PREF_SIZE);
        widgets::tooltip(ui, join, &format!("Launch your last profile straight into {address}"));
        ui.on_action(join, move |ui, e| {
            e.consume();
            crate::app::app().join_friend_server(ui, &address);
        });
        ui.add(row, join);
    }
    let message = ui.button("");
    let glyph = icons::icon(ui, "message", 15.0, Rgba::web("#C9C2C3"));
    ui.set_graphic(message, Some(glyph));
    ui.add_classes(message, &["v-ib"]);
    widgets::tooltip(ui, message, &format!("Message {}", friend.username));
    let open = {
        let uuid = friend.uuid.clone();
        move |ui: &mut Ui| {
            if let Some(view) = state_of(ui, root) {
                let mut v = view.borrow_mut();
                v.chat_open = true;
                v.arrive = Some(56.0);
                drop(v);
            }
            select(ui, root, &uuid);
        }
    };
    let again = open.clone();
    ui.on_action(message, move |ui, e| {
        e.consume();
        again(ui);
    });
    let chat_icon = ui.stack(&[message]);
    widgets::fixed(ui, chat_icon, 34.0, 34.0);
    if friend.unread > 0 {
        let dot = ui.stack(&[]);
        widgets::fixed(ui, dot, 8.0, 8.0);
        // on the bubble's corner, not the button's
        ui.set_translate_x(dot, -6.0);
        ui.set_translate_y(dot, 7.0);
        ui.set_style(dot, "-fx-background-color: #ff4657; -fx-background-radius: 4;");
        ui.set_mouse_transparent(dot, true);
        ui.set_child_alignment(dot, Pos::TopRight);
        ui.add(chat_icon, dot);
    }
    ui.add(row, chat_icon);
    ui.on_mouse_clicked(row, move |ui, _| open(ui));
    row
}

fn select(ui: &mut Ui, root: NodeId, uuid: &str) {
    let Some(view) = state_of(ui, root) else { return };
    let first = {
        let mut v = view.borrow_mut();
        if v.selected.as_deref() != Some(uuid) {
            v.draft.clear();
            v.selected = Some(uuid.to_string());
        }
        v.loaded.insert(uuid.to_string())
    };
    let social = app().net.social.clone();
    if first {
        let (social, who) = (social.clone(), uuid.to_string());
        widgets::background(ui, move || social.load_conversation(&who), move |ui, _| {
            if ui.exists(root) {
                queue_chat_refresh(ui, root);
            }
        });
    }
    // only when there's something unread: marking an already read chat redrew the whole page on every click
    if social.friend(uuid).is_none_or(|f| f.unread > 0) {
        let (social, who) = (social.clone(), uuid.to_string());
        widgets::background(ui, move || social.mark_read(&who), |ui, _| crate::app::app().refresh_friends_badge(ui));
    }
    if !select_in_place(ui, root) {
        rebuild(ui, root);
    }
}

/// Opening or switching a chat changes two things: which row is highlighted and the chat half. Doing just that (no
/// page rebuild) keeps every panel, avatar and its glass as it is.
fn select_in_place(ui: &mut Ui, root: NodeId) -> bool {
    let Some(view) = state_of(ui, root) else { return false };
    let state = app().net.social.snapshot();
    let (selected, split) = {
        let v = view.borrow();
        (v.selected.clone(), v.current_split)
    };
    let (Some(state), Some(selected), Some(split)) = (state, selected, split) else { return false };
    if app().net.social.friend(&selected).is_none() || !ui.exists(split) || ui.window_of(split).is_none() || ui.children(split).len() < 2 {
        return false;
    }
    for row in ui.lookup_all(root, ".friend-row") {
        let Some(uuid) = ui.property::<String>(row, "velo.friend") else { continue };
        ui.toggle_class(row, "friend-row-selected", *uuid == selected);
    }
    let drawer = chat_drawer(ui, root, &state);
    replace_drawer(ui, split, drawer);
    true
}

// ---- the chat ----

fn build_chat(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let view = state_of(ui, root).expect("view");
    let social = app().net.social.clone();
    let selected = view.borrow().selected.clone();
    let Some(friend) = selected.and_then(|u| social.friend(&u)) else {
        let none = state.friends.is_empty();
        return centered(
            ui,
            if none { "No one to chat with yet" } else { "Pick a friend to chat" },
            None,
            None,
        );
    };
    let text_color = widgets::argb(app().theme().text);
    let chat = ui.vbox(10.0, &[]);

    let header = chat_header(ui, root, &friend);
    let rule = parts::line(ui);
    ui.add_all(chat, &[header, rule]);

    // messages
    let messages = ui.vbox(6.0, &[]);
    ui.set_padding(messages, (4.0, 0.0, 4.0, 0.0));
    let conversation = social.conversation(&friend.uuid);
    let me = state.me.as_ref().map(|m| m.uuid.clone()).unwrap_or_default();
    for message in &conversation {
        let mine = message.from == me;
        let bubble = if message.is_waypoint() {
            waypoint_card(ui, message)
        } else {
            let label = widgets::label(ui, message.text.as_deref().unwrap_or(""), &[if mine { "chat-bubble-mine" } else { "chat-bubble-theirs" }]);
            ui.set_wrap_text(label, true);
            ui.set_max_width(label, 420.0);
            label
        };
        let stamp = widgets::label(ui, &clock(message.time), &["chat-time"]);
        ui.set_text_fill(stamp, text_color);
        let item = ui.vbox(2.0, &[bubble, stamp]);
        let side = if mine { Pos::CenterRight } else { Pos::CenterLeft };
        ui.set_alignment(item, side);
        let line = ui.hbox(0.0, &[item]);
        ui.set_alignment(line, side);
        ui.add(messages, line);
    }
    let scroll = kit::page_scroll(ui, messages);
    ui.set_vgrow(scroll, Priority::Always);
    // at the newest message from the very first frame, and kept there while bubbles lay out
    ui.set_vvalue(scroll, 1.0);
    let pinned = Rc::new(Cell::new(true));
    let p = pinned.clone();
    ui.listen(scroll, Prop::Vvalue, move |ui, s| p.set(ui.vvalue(s) >= 0.98));
    for (node, prop) in [(messages, Prop::Height), (scroll, Prop::Height), (scroll, Prop::Width)] {
        let p = pinned.clone();
        ui.listen(node, prop, move |ui, _| {
            if p.get() {
                ui.set_vvalue(scroll, 1.0);
            }
        });
    }

    // input
    let (input_row, input, send) = party::compose(ui, &view.borrow().draft, &format!("Message {}", friend.username));
    let v = view.clone();
    ui.listen(input, Prop::Text, move |ui, i| v.borrow_mut().draft = ui.get_text(i));
    let uuid = friend.uuid.clone();
    let do_send = move |ui: &mut Ui| {
        let text = ui.get_text(input).trim().to_string();
        if text.is_empty() {
            return;
        }
        if let Some(view) = state_of(ui, root) {
            view.borrow_mut().draft.clear();
        }
        ui.clear_text(input);
        let social = app().net.social.clone();
        let (to, body) = (uuid.clone(), text.clone());
        widgets::background(
            ui,
            move || social.send_message(&to, &body),
            move |ui, error| {
                let Some(error) = error else { return };
                if let Some(view) = state_of(ui, root) {
                    let mut v = view.borrow_mut();
                    v.draft = text;
                    v.feedback = error;
                    v.feedback_error = true;
                }
                rebuild(ui, root);
            },
        );
    };
    let again = do_send.clone();
    ui.on_action(send, move |ui, _| again(ui));
    ui.on_action(input, move |ui, _| do_send(ui));
    if !view.borrow().add_focused {
        ui.run_later(move |ui| {
            if ui.exists(input) {
                ui.request_focus(input);
                let len = ui.get_text(input).chars().count();
                ui.position_caret(input, len);
            }
        });
    }
    ui.add_all(chat, &[scroll, input_row]);
    chat
}

fn clock(millis: i64) -> String {
    chrono::DateTime::from_timestamp_millis(millis).map(|t| t.with_timezone(&chrono::Local).format("%H:%M").to_string()).unwrap_or_default()
}

fn waypoint_card(ui: &mut Ui, message: &Message) -> NodeId {
    let empty = serde_json::Map::new();
    let waypoint = message.waypoint.as_ref().unwrap_or(&empty);
    let words = |v: Option<&serde_json::Value>| match v {
        Some(serde_json::Value::String(s)) => s.clone(),
        Some(serde_json::Value::Null) | None => "null".to_string(),
        Some(other) => other.to_string(),
    };
    let text_color = widgets::argb(app().theme().text);
    let title = ui.label(&words(waypoint.get("name")));
    ui.set_font(title, FontSpec::new("Geist", 13.0).weight(700));
    let color = waypoint.get("color").and_then(serde_json::Value::as_f64).map(|n| n as i64);
    ui.set_text_fill(title, color.map_or(text_color, |n| Rgba::rgb((n >> 16) as u8, (n >> 8) as u8, n as u8)));
    let num = |k: &str| waypoint.get(k).and_then(serde_json::Value::as_f64).map_or(0, |n| n.floor() as i64);
    let place = waypoint.get("worldName").or_else(|| waypoint.get("dimension")).map(|v| words(Some(v))).unwrap_or_default();
    let coords = widgets::label(ui, &format!("{}, {}, {}  -  {place}", num("x"), num("y"), num("z")), &["friend-status"]);
    ui.set_text_fill(coords, text_color);
    let hint = widgets::label(ui, "Shared waypoint - add it from the Friends menu in game", &["chat-time"]);
    ui.set_text_fill(hint, text_color);
    let card = ui.vbox(2.0, &[title, coords, hint]);
    ui.add_class(card, "waypoint-card");
    card
}

/// Back, who it is, and everything you can do about them behind one button.
fn chat_header(ui: &mut Ui, root: NodeId, friend: &Friend) -> NodeId {
    let text_color = widgets::argb(app().theme().text);
    let back = parts::icon_button(ui, "chevron-left", "Back to friends", move |ui, _| back_to_list(ui, root));
    ui.add_class(back, "v-escape");
    ui.add_class(back, "fr-back");
    ui.set_min_width(back, USE_PREF_SIZE);

    let head = widgets::head(ui, &friend.uuid, &friend.username, 36.0);
    let avatar = ui.stack(&[head]);
    widgets::fixed(ui, avatar, 36.0, 36.0);
    if friend.online {
        let dot = ui.stack(&[]);
        widgets::fixed(ui, dot, 11.0, 11.0);
        ui.set_style(dot, "-fx-background-color: #3ddc84; -fx-background-radius: 6; -fx-border-color: -v-solid; -fx-border-width: 2; -fx-border-radius: 6;");
        ui.set_translate_x(dot, 3.0);
        ui.set_translate_y(dot, 3.0);
        ui.set_child_alignment(dot, Pos::BottomRight);
        ui.add(avatar, dot);
    }

    let name = ui.label(&friend.username);
    ui.set_font(name, FontSpec::new("Geist", 15.0).weight(700));
    ui.set_text_fill(name, text_color);
    let status = widgets::label(ui, &describe(friend), &["friend-status"]);
    ui.set_text_fill(status, text_color);
    let who = ui.vbox(1.0, &[name, status]);
    ui.set_alignment(who, Pos::CenterLeft);
    ui.set_hgrow(who, Priority::Always);
    ui.set_min_width(who, 0.0);

    let header = ui.hbox(10.0, &[back, avatar, who]);
    ui.set_alignment(header, Pos::CenterLeft);
    if let Some(address) = joinable(friend) {
        let join = widgets::button(ui, "Join", &["v-btn", "v-btn-small", "v-primary"]);
        widgets::tooltip(ui, join, &format!("Launch your last profile straight into {address}"));
        ui.on_action(join, move |ui, _| crate::app::app().join_friend_server(ui, &address));
        ui.set_min_width(join, USE_PREF_SIZE);
        ui.add(header, join);
    }
    let (uuid, username) = (friend.uuid.clone(), friend.username.clone());
    let more = parts::icon_button(ui, "more", "More", move |ui, anchor| friend_menu(ui, root, anchor, &uuid, &username));
    // the stock stroke leaves the three dots almost invisible
    let dots = icons::icon_width(ui, "more", 18.0, Rgba::web("#C9C2C3"), 3.0);
    ui.set_graphic(more, Some(dots));
    ui.set_min_width(more, USE_PREF_SIZE);
    ui.add(header, more);
    header
}

/// Unfriend, Block, Report in a popover under the three dots.
fn friend_menu(ui: &mut Ui, root: NodeId, anchor: NodeId, uuid: &str, username: &str) {
    let (id, name) = (uuid.to_string(), username.to_string());
    let unfriend = confirm_row(ui, "Unfriend", move |ui| {
        let id = id.clone();
        act(ui, root, move |s| s.unfriend(&id), format!("Removed {name}"));
    });
    let (id, name) = (uuid.to_string(), username.to_string());
    let block = confirm_row(ui, "Block", move |ui| {
        let id = id.clone();
        act(ui, root, move |s| s.block(&id), format!("Blocked {name}"));
    });
    let (report, _) = menu_row(ui, "Report");
    ui.add_class(report, "v-menu-bad");
    let (id, name) = (uuid.to_string(), username.to_string());
    ui.on_mouse_clicked(report, move |ui, _| {
        popover::hide_current(ui);
        report_dialog::show(ui, &id, &name, "dm");
    });
    let list = ui.vbox(0.0, &[unfriend, block, report]);
    ui.set_min_width(list, 160.0);
    popover::show(ui, anchor, list, Side::BelowRight, 0.0);
    // the stock popover lets the messages under it show through
    if let Some(card) = ui.parent(list) {
        ui.add_class(card, "fr-menu");
    }
}

fn menu_row(ui: &mut Ui, text: &str) -> (NodeId, NodeId) {
    let label = ui.label(text);
    let row = ui.hbox(0.0, &[label]);
    ui.add_class(row, "v-menu-item");
    (row, label)
}

/// Destructive rows need a second click ("Sure?") within 3 seconds.
fn confirm_row(ui: &mut Ui, text: &'static str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let (row, label) = menu_row(ui, text);
    let armed = Rc::new(Cell::new(false));
    ui.on_mouse_clicked(row, move |ui, e| {
        if e.button != MouseButton::Primary {
            return;
        }
        if armed.get() {
            popover::hide_current(ui);
            action(ui);
            return;
        }
        armed.set(true);
        ui.set_text(label, "Sure?");
        ui.add_class(row, "v-menu-bad");
        let armed = armed.clone();
        widgets::later(ui, 3000.0, move |ui| {
            armed.set(false);
            if ui.exists(row) {
                ui.set_text(label, text);
                ui.remove_class(row, "v-menu-bad");
            }
        });
    });
    row
}

/// `act(future, success)`: the action on its own thread, then the feedback line and a rebuild.
fn act(ui: &mut Ui, root: NodeId, call: impl FnOnce(&std::sync::Arc<velo_net::social::LauncherSocial>) -> Option<String> + Send + 'static, success: String) {
    let social = app().net.social.clone();
    widgets::background(
        ui,
        move || call(&social),
        move |ui, error| {
            if let Some(view) = state_of(ui, root) {
                let mut v = view.borrow_mut();
                v.feedback_error = error.is_some();
                v.feedback = error.unwrap_or(success);
            }
            rebuild(ui, root);
        },
    );
}

/// `FriendsView.describe`.
pub fn describe(friend: &Friend) -> String {
    let Some(activity) = friend.activity.as_ref().filter(|_| friend.online) else {
        return if friend.last_seen > 0 { format!("Offline - last seen {}", ago(friend.last_seen)) } else { "Offline".into() };
    };
    let detail = activity.detail.as_deref();
    match activity.kind.as_deref().unwrap_or("") {
        "server" => detail.map_or_else(|| "Playing multiplayer".into(), |d| format!("Playing on {d}")),
        "singleplayer" => detail.map_or_else(|| "Playing singleplayer".into(), |d| format!("Singleplayer - {d}")),
        "realm" => detail.map_or_else(|| "Playing on a Realm".into(), |d| format!("On Realm {d}")),
        "launcher" => "In the launcher".into(),
        _ => "In the menus".into(),
    }
}

fn ago(epoch_millis: i64) -> String {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let seconds = ((now - epoch_millis) / 1000).max(0);
    if seconds < 60 {
        "just now".into()
    } else if seconds < 3600 {
        format!("{}m ago", seconds / 60)
    } else if seconds < 86400 {
        format!("{}h ago", seconds / 3600)
    } else {
        format!("{}d ago", seconds / 86400)
    }
}

type ButtonSpec<'a> = (&'a str, Rc<dyn Fn(&mut Ui)>);

fn centered(ui: &mut Ui, title: &str, subtitle: Option<&str>, button: Option<ButtonSpec<'_>>) -> NodeId {
    let boxed = ui.vbox(10.0, &[]);
    ui.set_alignment(boxed, Pos::Center);
    let glyph = icons::icon(ui, "message", 22.0, Rgba::web("#C9C9D1"));
    let badge = ui.stack(&[glyph]);
    widgets::fixed(ui, badge, 52.0, 52.0);
    ui.set_style(badge, "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 16;");
    let title = widgets::label(ui, title, &["t-heading"]);
    let sub = widgets::label(ui, subtitle.unwrap_or(""), &["t-muted"]);
    ui.set_shown(sub, subtitle.is_some());
    ui.set_wrap_text(sub, true);
    ui.set_max_width(sub, 420.0);
    ui.set_alignment(sub, Pos::Center);
    ui.set_style(sub, "-fx-text-alignment: center;");
    ui.add_all(boxed, &[badge, title, sub]);
    if let Some((label, action)) = button {
        let b = widgets::button(ui, label, &["v-btn", "v-primary"]);
        ui.on_action(b, move |ui, _| action(ui));
        ui.add(boxed, b);
    }
    boxed
}
