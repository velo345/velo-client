//! `ui/FriendsView` and `LauncherApp.showFriends` / `showParty`: the same friends, requests, blocks and messages as
//! the in-game Friends menu. Add friends by username or UUID, see who's online and where they play, chat, join a
//! friend's server in one click, and hide your own status. The party sits next to it.

use super::{party, report_dialog};
use crate::app::{app, App};
use crate::screens::kit;
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use std::rc::Rc;
use velo_net::social::{Friend, FriendRequest, Message, State};
use velo_ui::glass::glass;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

const CHAT_W: f64 = 400.0;

thread_local! {
    static BLOCKED_OPEN: Cell<bool> = const { Cell::new(false) };
    /// `friendsTabParty`: show the party column even on a narrow window (`showParty`).
    static PARTY_TAB: Cell<bool> = const { Cell::new(false) };
}

/// `LauncherApp.showFriends`.
pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    let friends = build(ui);
    // friends and chat on the left, the party always next to them
    let party = party::build(ui);
    let party_scroll = kit::page_scroll(ui, party);
    ui.set_hbar_policy(party_scroll, ScrollPolicy::Never);
    ui.set_min_width(party_scroll, 320.0);
    ui.set_pref_width(party_scroll, 360.0);
    ui.set_max_width(party_scroll, 380.0);
    let party_title = widgets::label(ui, "Party", &["t-title-sm"]);
    let party_column = ui.vbox(14.0, &[party_title, party_scroll]);
    ui.set_vgrow(party_scroll, Priority::Always);
    ui.set_padding(party_column, (0.0, 0.0, 0.0, 24.0));
    ui.set_style(party_column, "-fx-border-color: transparent transparent transparent -velo-hairline; -fx-border-width: 0 0 0 1;");
    ui.set_hgrow(friends, Priority::Always);
    let page = ui.hbox(24.0, &[friends, party_column]);
    ui.add_class(page, "page");
    let forced = PARTY_TAB.with(|p| p.replace(false));
    ui.listen(page, Prop::Width, move |ui, p| {
        let wide = ui.width(p) > 980.0 || forced;
        ui.set_shown(party_column, wide);
    });
    app.set_content(ui, page);
    app.set_active_page(ui, "friends");
}

/// `LauncherApp.showParty`.
pub fn show_party(app: &Rc<App>, ui: &mut Ui) {
    PARTY_TAB.with(|p| p.set(true));
    show(app, ui);
}

#[derive(Default)]
struct View {
    chat_open: bool,
    drawer_animated: bool,
    selected: Option<String>,
    draft: String,
    add_draft: String,
    add_focused: bool,
    add_field: Option<NodeId>,
    feedback: String,
    feedback_error: bool,
    loaded: HashSet<String>,
    current_split: Option<NodeId>,
    current_wrapper: Option<NodeId>,
    rebuild_queued: bool,
    chat_refresh_queued: bool,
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
    ui.set_children(split, &[kids[0], drawer]);
    ui.dispose(kids[1]);
    glass::apply_now(ui, drawer);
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
    {
        let mut v = view.borrow_mut();
        v.current_split = None;
        v.current_wrapper = None;
        v.add_field = None;
    }
    let app = app();
    if app.session().is_none() && !app.net.social.is_demo() {
        let node = centered(
            ui,
            "Sign in to use Friends",
            Some("Friends, messages and \"join friend\" use your Minecraft account."),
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
    let heading = widgets::page_heading(ui, "Friends", "users");
    let online = state.friends.iter().filter(|f| f.online).count();
    let count = state.friends.len();
    let requests = state.incoming.len();
    let requests = if requests == 0 { String::new() } else { format!("  \u{b7}  {requests}{}", if requests == 1 { " request" } else { " requests" }) };
    let sub_text = format!("{online} online  \u{b7}  {count}{}{requests}", if count == 1 { " friend" } else { " friends" });
    let sub = widgets::label(ui, &sub_text, &["t-muted"]);
    let spacer = widgets::hspacer(ui);
    ui.set_min_width(heading, USE_PREF_SIZE);
    ui.set_min_width(sub, 0.0);
    ui.set_min_width(spacer, 8.0);
    let me_and_add = me_and_add(ui, root, &state);
    let title_row = ui.hbox(14.0, &[heading, spacer, me_and_add]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    // Java builds `sub` too but never adds it to the row
    ui.dispose(sub);

    let list = build_left(ui, root, &state);
    ui.set_vgrow(list, Priority::Always);
    let wrapper = ui.vbox(16.0, &[title_row, list]);
    ui.set_min_width(wrapper, 0.0);
    view.borrow_mut().current_wrapper = Some(wrapper);
    let chat = {
        let v = view.borrow();
        v.chat_open && v.selected.as_deref().is_some_and(|u| app.net.social.friend(u).is_some())
    };
    if chat {
        let drawer = chat_drawer(ui, root, &state);
        let split = ui.hbox(16.0, &[wrapper, drawer]);
        ui.set_hgrow(wrapper, Priority::Always);
        ui.rebuild(root, &[split]);
        view.borrow_mut().current_split = Some(split);
    } else {
        ui.rebuild(root, &[wrapper]);
        view.borrow_mut().current_split = None;
    }
    glass::apply_now(ui, root);
}

// ---- left: me, add, list ----

fn group_header(ui: &mut Ui, square_classes: &[&str], title: &str, count: &str) -> NodeId {
    let square = widgets::region(ui, square_classes);
    let title = widgets::label(ui, title, &["friend-group-title"]);
    let count = widgets::label(ui, count, &["friend-group-count"]);
    let header = ui.hbox(9.0, &[square, title, count]);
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
        let empty = widgets::label(ui, "No friends yet. Add one above - they get the request in the launcher or in game.", &["t-muted"]);
        ui.set_wrap_text(empty, true);
        ui.add(list, empty);
    }
    // online first, then offline - each under its own small header
    let online: Vec<&Friend> = state.friends.iter().filter(|f| f.online).collect();
    let offline: Vec<&Friend> = state.friends.iter().filter(|f| !f.online).collect();
    for (name, friends) in [("ONLINE", online), ("OFFLINE", offline)] {
        if friends.is_empty() {
            continue;
        }
        let classes: &[&str] = if name == "OFFLINE" { &["status-square", "status-square-off"] } else { &["status-square"] };
        let header = group_header(ui, classes, name, &friends.len().to_string());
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
    let spaced = !ui.children(list).is_empty();
    let blocked = blocked_group(ui, root, state, spaced);
    ui.add(list, blocked);
    let scroll = kit::page_scroll(ui, list);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    ui.add(left, scroll);
    left
}

/// "Blocked" as a group you can fold open at the end of the list.
fn blocked_group(ui: &mut Ui, root: NodeId, state: &State, spaced: bool) -> NodeId {
    let open = BLOCKED_OPEN.with(Cell::get);
    let header = group_header(ui, &["status-square", "status-square-off"], "BLOCKED", &state.blocked.len().to_string());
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
        if state.blocked.is_empty() {
            let none = widgets::label(
                ui,
                "You haven't blocked anyone. Blocked players can't message you or send requests - they're never told.",
                &["t-muted"],
            );
            ui.set_wrap_text(none, true);
            ui.set_padding(none, (12.0, 14.0, 12.0, 14.0));
            ui.add(group, none);
        }
        for (i, player) in state.blocked.iter().enumerate() {
            let name = widgets::label(ui, &player.username, &["t-strong"]);
            ui.set_opacity(name, 0.75);
            ui.set_hgrow(name, Priority::Always);
            ui.set_max_width(name, MAX);
            let unblock = widgets::button(ui, "Unblock", &["ghost-button", "button-sm"]);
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

/// The chat with the selected friend as a panel beside the list; Esc or x closes it.
fn chat_drawer(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let view = state_of(ui, root).expect("view");
    let close = ui.button("");
    let glyph = icons::icon_width(ui, "close", 14.0, Rgba::web("#F4EFEE"), 2.2);
    ui.set_graphic(close, Some(glyph));
    ui.add_classes(close, &["icon-button", "icon-button-flat"]);
    widgets::tooltip(ui, close, "Close the chat");
    let chat = build_chat(ui, root, state);
    ui.set_vgrow(chat, Priority::Always);
    let top = ui.hbox(0.0, &[close]);
    ui.set_alignment(top, Pos::CenterRight);
    let drawer = ui.vbox(4.0, &[top, chat]);
    ui.add_class(drawer, "chat-drawer");
    ui.set_min_width(drawer, 0.0);
    ui.set_max_width(drawer, CHAT_W);
    ui.set_pref_width(drawer, CHAT_W);
    // the drawer's own 22 px corners: a square clip left sharp edges around them
    widgets::follow_clip(ui, drawer, 44.0);
    let close_chat = move |ui: &mut Ui| {
        // the chat folds away and the list grows back, then the page rebuilds without it
        let out = ui.timeline(vec![KeyFrame::new(
            240.0,
            vec![KeyValue::eased(Target::PrefWidth(drawer), 0.0, ui_motion::EASE_OUT), KeyValue::new(Target::Opacity(drawer), 0.0)],
        )]);
        ui.set_on_finished(out, move |ui| {
            if let Some(view) = state_of(ui, root) {
                view.borrow_mut().chat_open = false;
                rebuild(ui, root);
            }
        });
        ui.play(out);
    };
    ui.on_action(close, move |ui, _| close_chat(ui));
    ui.on_key_pressed(drawer, move |ui, e| {
        if e.key == KeyCode::Escape {
            close_chat(ui);
        }
    });
    if !std::mem::replace(&mut view.borrow_mut().drawer_animated, true) {
        ui.set_pref_width(drawer, 0.0);
        ui.set_opacity(drawer, 0.0);
        let open = ui.timeline(vec![KeyFrame::new(
            300.0,
            vec![KeyValue::eased(Target::PrefWidth(drawer), CHAT_W, ui_motion::EASE_OUT), KeyValue::new(Target::Opacity(drawer), 1.0)],
        )]);
        ui.play(open);
    }
    drawer
}

/// Top right of the page: you (online / hidden, with the switch) and "add a friend by name".
fn me_and_add(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let view = state_of(ui, root).expect("view");
    let invisible = state.me.as_ref().is_some_and(|m| m.invisible);
    let my_status = widgets::label(ui, if invisible { "You appear offline" } else { "You're online" }, &["t-muted"]);
    ui.set_min_width(my_status, USE_PREF_SIZE);
    let my_dot = widgets::region(ui, &["status-square"]);
    if invisible {
        ui.add_class(my_dot, "status-square-off");
    }
    ui.set_graphic(my_status, Some(my_dot));
    ui.set_graphic_text_gap(my_status, 8.0);
    let visibility = widgets::button(ui, if invisible { "Go online" } else { "Hide me" }, &["ghost-button", "button-sm"]);
    let glyph = icons::icon(ui, if invisible { "eye" } else { "lock" }, 13.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(visibility, Some(glyph));
    ui.set_min_width(visibility, USE_PREF_SIZE);
    widgets::tooltip(
        ui,
        visibility,
        if invisible {
            "Let friends see you're online and where you play"
        } else {
            "Appear offline to all friends - stays that way until you switch back, also in game"
        },
    );
    ui.on_action(visibility, move |ui, _| {
        let words = if invisible { "Friends can see you again" } else { "You now appear offline" };
        act(ui, root, move |s| s.set_invisible(!invisible), words.to_string());
    });
    // add friend
    let (draft, focused) = {
        let v = view.borrow();
        (v.add_draft.clone(), v.add_focused)
    };
    let add = ui.text_field(&draft);
    ui.set_id(add, "add-friend");
    ui.set_prompt_text(add, "Add by username");
    view.borrow_mut().add_field = Some(add);
    let v = view.clone();
    ui.listen(add, Prop::Text, move |ui, a| v.borrow_mut().add_draft = ui.get_text(a));
    if focused {
        ui.run_later(move |ui| {
            if ui.exists(add) {
                ui.request_focus(add);
                let len = ui.get_text(add).chars().count();
                ui.position_caret(add, len);
            }
        });
    }
    ui.set_hgrow(add, Priority::Always);
    let add_button = widgets::button(ui, "Add", &["primary-button"]);
    let glyph = icons::icon(ui, "user-plus", 14.0, Rgba::WHITE);
    ui.set_graphic(add_button, Some(glyph));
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
    let add_row = ui.hbox(8.0, &[add, add_button]);
    ui.set_pref_width(add, 220.0);
    ui.set_min_width(add, 140.0);
    ui.set_hgrow(add, Priority::Never);
    let mine = ui.hbox(8.0, &[my_status, visibility]);
    ui.set_alignment(mine, Pos::CenterLeft);
    let boxed = ui.hbox(14.0, &[mine, add_row]);
    ui.set_alignment(boxed, Pos::CenterLeft);
    boxed
}

/// Friend requests as their own panel on top of the list (Accept / Decline right there).
fn requests_panel(ui: &mut Ui, root: NodeId, state: &State) -> NodeId {
    let sent = if state.outgoing.is_empty() { String::new() } else { format!("  \u{b7}  {} sent", state.outgoing.len()) };
    let header = group_header(ui, &["status-square", "status-square-request"], "REQUESTS", &format!("{}{sent}", state.incoming.len()));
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
        let deny = widgets::button(ui, "Decline", &["ghost-button", "button-sm"]);
        ui.set_min_width(deny, USE_PREF_SIZE);
        let accept = widgets::button(ui, "Accept", &["primary-button", "button-sm"]);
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
        let cancel = widgets::button(ui, "Cancel", &["ghost-button", "button-sm"]);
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

fn in_my_party(uuid: &str) -> bool {
    app().net.social.party().is_some_and(|p| {
        p.get("members")
            .and_then(serde_json::Value::as_array)
            .is_some_and(|m| m.iter().any(|m| m.get("uuid").and_then(serde_json::Value::as_str) == Some(uuid)))
    })
}

fn friend_row(ui: &mut Ui, root: NodeId, friend: &Friend) -> NodeId {
    let view = state_of(ui, root).expect("view");
    let row = ui.hbox(10.0, &[]);
    ui.add_class(row, "friend-row");
    ui.put_property(row, "velo.friend", friend.uuid.clone());
    if view.borrow().selected.as_deref() == Some(friend.uuid.as_str()) {
        ui.add_class(row, "friend-row-selected");
    }
    ui.set_alignment(row, Pos::CenterLeft);
    let head = widgets::head(ui, &friend.uuid, &friend.username, 34.0);
    let head_with_dot = ui.stack(&[head]);
    let dot = ui.rectangle(10.0, 10.0);
    ui.set_shape_fill(dot, Some(status_color(friend).into()));
    ui.set_arc(dot, 4.0, 4.0);
    ui.set_style(dot, "-fx-stroke: #121010;");
    ui.set_stroke_width(dot, 2.0);
    ui.set_child_alignment(dot, Pos::BottomRight);
    ui.add(head_with_dot, dot);
    let name = widgets::label(ui, &friend.username, &["t-strong"]);
    ui.set_opacity(name, if friend.online { 1.0 } else { 0.7 });
    let green = friend.online && friend.activity.is_some();
    let status = widgets::label(ui, &describe(friend), &[if green { "t-green" } else { "t-muted" }]);
    ui.set_style(status, "-fx-font-size: 12px;");
    ui.set_wrap_text(status, true);
    ui.set_wrap_text(name, true);
    let text = ui.vbox(1.0, &[name, status]);
    ui.set_hgrow(text, Priority::Always);
    ui.add_all(row, &[head_with_dot, text]);
    if !in_my_party(&friend.uuid) {
        // icon + short word, never squeezed
        let invite = widgets::button(ui, "Party", &["ghost-button", "button-sm"]);
        let glyph = icons::icon(ui, "user-plus", 13.0, Rgba::web("#E4E4E8"));
        ui.set_graphic(invite, Some(glyph));
        ui.set_min_width(invite, USE_PREF_SIZE);
        ui.set_graphic_text_gap(invite, 6.0);
        widgets::tooltip(ui, invite, &format!("Invite {} to your party", friend.username));
        ui.set_shown(invite, false);
        ui.listen(row, Prop::Hover, move |ui, r| {
            let hover = ui.is_hover(r);
            ui.set_shown(invite, hover);
        });
        let (uuid, username) = (friend.uuid.clone(), friend.username.clone());
        ui.on_action(invite, move |ui, e| {
            e.consume();
            let uuid = uuid.clone();
            act(ui, root, move |s| s.party_invite(&uuid), format!("Invited {username} to your party"));
        });
        ui.add(row, invite);
    }
    if let Some(address) = joinable(friend) {
        let join = widgets::button(ui, "Join", &["ghost-button", "button-sm"]);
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
    ui.add_classes(message, &["icon-button", "icon-button-flat"]);
    widgets::tooltip(ui, message, &format!("Message {}", friend.username));
    let open = {
        let uuid = friend.uuid.clone();
        move |ui: &mut Ui| {
            if let Some(view) = state_of(ui, root) {
                // slide the chat in only when it wasn't open yet
                let mut v = view.borrow_mut();
                v.drawer_animated = v.drawer_animated && v.chat_open;
                v.chat_open = true;
            }
            select(ui, root, &uuid);
        }
    };
    let again = open.clone();
    ui.on_action(message, move |ui, e| {
        e.consume();
        again(ui);
    });
    ui.add(row, message);
    if friend.unread > 0 {
        let words = if friend.unread > 99 { "99+".to_string() } else { friend.unread.to_string() };
        let badge = widgets::label(ui, &words, &["unread-badge"]);
        ui.add(row, badge);
    }
    ui.on_mouse_clicked(row, move |ui, _| open(ui));
    row
}

fn select(ui: &mut Ui, root: NodeId, uuid: &str) {
    let Some(view) = state_of(ui, root) else { return };
    let first = {
        let mut v = view.borrow_mut();
        v.selected = Some(uuid.to_string());
        v.draft.clear();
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
    let (chat_open, selected, wrapper, split) = {
        let v = view.borrow();
        (v.chat_open, v.selected.clone(), v.current_wrapper, v.current_split)
    };
    let (Some(state), Some(selected), Some(wrapper)) = (state, selected, wrapper) else { return false };
    if !chat_open || app().net.social.friend(&selected).is_none() || ui.window_of(wrapper).is_none() {
        return false;
    }
    for row in ui.lookup_all(root, ".friend-row") {
        let Some(uuid) = ui.property::<String>(row, "velo.friend") else { continue };
        ui.toggle_class(row, "friend-row-selected", *uuid == selected);
    }
    let drawer = chat_drawer(ui, root, &state);
    match split.filter(|s| ui.exists(*s) && ui.children(*s).first() == Some(&wrapper) && ui.children(*s).len() >= 2) {
        Some(split) => replace_drawer(ui, split, drawer),
        None => {
            let split = ui.hbox(16.0, &[]);
            ui.set_hgrow(wrapper, Priority::Always);
            if let Some(parent) = ui.parent(wrapper) {
                ui.remove(parent, wrapper);
            }
            ui.add_all(split, &[wrapper, drawer]);
            ui.rebuild(root, &[split]);
            view.borrow_mut().current_split = Some(split);
            glass::apply_now(ui, drawer);
        }
    }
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
            Some(if none { "Add friends on the left by their Minecraft username." } else { "Messages also pop up in game." }),
            None,
        );
    };
    let text_color = widgets::argb(app().theme().text);
    let chat = ui.vbox(10.0, &[]);

    // header
    let name = ui.label(&friend.username);
    ui.set_font(name, FontSpec::new("Geist", 16.0).weight(700));
    ui.set_text_fill(name, text_color);
    let where_ = widgets::label(ui, &describe(&friend), &["friend-status"]);
    ui.set_text_fill(where_, text_color);
    let dot = ui.circle(4.0);
    ui.set_shape_fill(dot, Some(status_color(&friend).into()));
    ui.set_graphic(where_, Some(dot));
    let who = ui.vbox(2.0, &[name, where_]);
    ui.set_hgrow(who, Priority::Always);
    let head = widgets::head(ui, &friend.uuid, &friend.username, 40.0);
    let header = ui.hbox(10.0, &[head, who]);
    ui.set_alignment(header, Pos::CenterLeft);

    // The actions get their own row under the name, at full size.
    let actions = ui.flow(8.0, 8.0, &[]);
    if let Some(address) = joinable(&friend) {
        let join = widgets::button(ui, &format!("Join {}", friend.username), &["button-positive", "button-compact"]);
        widgets::tooltip(ui, join, &format!("Launch your last profile straight into {address}"));
        ui.on_action(join, move |ui, _| crate::app::app().join_friend_server(ui, &address));
        ui.set_min_width(join, USE_PREF_SIZE);
        ui.add(actions, join);
    }
    let (uuid, username) = (friend.uuid.clone(), friend.username.clone());
    let unfriend = confirm_button(ui, "Unfriend", move |ui| {
        let uuid = uuid.clone();
        act(ui, root, move |s| s.unfriend(&uuid), format!("Removed {username}"));
    });
    let (uuid, username) = (friend.uuid.clone(), friend.username.clone());
    let block = confirm_button(ui, "Block", move |ui| {
        let uuid = uuid.clone();
        act(ui, root, move |s| s.block(&uuid), format!("Blocked {username}"));
    });
    let report = widgets::button(ui, "Report", &["danger-ghost-button", "button-compact"]);
    let (uuid, username) = (friend.uuid.clone(), friend.username.clone());
    ui.on_action(report, move |ui, _| report_dialog::show(ui, &uuid, &username, "dm"));
    for b in [unfriend, block, report] {
        ui.set_min_width(b, USE_PREF_SIZE);
        ui.add(actions, b);
    }
    ui.set_min_width(who, 0.0);
    ui.add_all(chat, &[header, actions]);

    // messages
    let messages = ui.vbox(6.0, &[]);
    ui.set_padding(messages, (6.0, 4.0, 6.0, 4.0));
    let conversation = social.conversation(&friend.uuid);
    let me = state.me.as_ref().map(|m| m.uuid.clone()).unwrap_or_default();
    if conversation.is_empty() {
        let hi = widgets::label(ui, &format!("Say hi to {}!", friend.username), &["section-subtitle"]);
        ui.set_text_fill(hi, text_color);
        ui.add(messages, hi);
    }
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
    let input = ui.text_field(&view.borrow().draft);
    ui.set_prompt_text(input, &format!("Message {}...", friend.username));
    let v = view.clone();
    ui.listen(input, Prop::Text, move |ui, i| v.borrow_mut().draft = ui.get_text(i));
    ui.set_hgrow(input, Priority::Always);
    let send = widgets::button(ui, "Send", &["title-menu-button-primary", "button-compact"]);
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
    let input_row = ui.hbox(6.0, &[input, send]);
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

/// Destructive buttons need a second click ("Sure?") within 3 seconds.
fn confirm_button(ui: &mut Ui, label: &'static str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let button = widgets::button(ui, label, &["button-compact"]);
    let armed = Rc::new(Cell::new(false));
    ui.on_action(button, move |ui, _| {
        if armed.get() {
            action(ui);
            return;
        }
        armed.set(true);
        ui.set_text(button, "Sure?");
        ui.add_class(button, "button-danger");
        let armed = armed.clone();
        widgets::later(ui, 3000.0, move |ui| {
            armed.set(false);
            ui.set_text(button, label);
            ui.remove_class(button, "button-danger");
        });
    });
    button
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

fn status_color(friend: &Friend) -> Rgba {
    let Some(activity) = friend.activity.as_ref().filter(|_| friend.online) else { return Rgba::web("#7a7a80") };
    match activity.kind.as_deref().unwrap_or("") {
        "server" | "singleplayer" | "realm" => Rgba::web("#43d17a"),
        _ => Rgba::web("#f2c14e"),
    }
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
    ui.set_wrap_text(sub, true);
    ui.set_max_width(sub, 420.0);
    ui.set_alignment(sub, Pos::Center);
    ui.set_style(sub, "-fx-text-alignment: center;");
    ui.add_all(boxed, &[badge, title, sub]);
    if let Some((label, action)) = button {
        let b = widgets::button(ui, label, &["primary-button"]);
        ui.on_action(b, move |ui, _| action(ui));
        ui.add(boxed, b);
    }
    boxed
}
