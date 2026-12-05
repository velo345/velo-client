//! `ui/glass/PartyChat`: the chat at the bottom of Home's right column, shown only while in a party.

use crate::app::app;
use crate::shell::toasts;
use crate::widgets;
use serde_json::Value;
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::glass::glass;
use velo_ui::prelude::*;

const KEEP: usize = 40;

struct State {
    count: Option<usize>,
    party: String,
}

#[derive(Clone, Copy)]
struct Nodes {
    card: NodeId,
    lines: NodeId,
    title: NodeId,
}

fn field<'a>(m: &'a Value, key: &str) -> &'a str {
    m.get(key).and_then(Value::as_str).unwrap_or("")
}

pub fn create(ui: &mut Ui) -> NodeId {
    let title = widgets::label(ui, "Party chat", &["panel-title"]);
    let leave = ui.button("Leave");
    let glyph = icons::icon_width(ui, "logout", 12.0, Rgba::web("#FF8A8F"), 2.2);
    ui.set_graphic(leave, Some(glyph));
    ui.add_classes(leave, &["danger-ghost-button", "party-chat-leave"]);
    ui.set_min_width(leave, USE_PREF_SIZE);
    ui.on_action(leave, move |ui, _| {
        ui.set_disable(leave, true);
        let social = app().net.social.clone();
        widgets::background(
            ui,
            move || social.party_leave(),
            move |ui, error| {
                if !ui.exists(leave) {
                    return;
                }
                ui.set_disable(leave, false);
                if let Some(error) = error {
                    toasts::show(ui, leave, "warning", "#FF6B6F", &error);
                }
            },
        );
    });
    let push = widgets::hspacer(ui);
    let top = ui.hbox(8.0, &[title, push, leave]);
    ui.set_alignment(top, Pos::CenterLeft);

    let lines = ui.vbox(6.0, &[]);
    ui.set_padding(lines, 2.0);
    ui.set_fill(lines, true);
    let scroll = ui.scroll_pane(Some(lines));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "edge-to-edge");
    ui.set_pref_height(scroll, 150.0);
    ui.set_min_height(scroll, 54.0);
    ui.set_vgrow(scroll, Priority::Always);
    ui.listen(lines, Prop::Height, move |ui, _| ui.set_vvalue(scroll, 1.0));

    let input = ui.text_field("");
    ui.set_prompt_text(input, "Message your party...");
    ui.add_class(input, "party-chat-input");
    ui.set_hgrow(input, Priority::Always);
    let send = ui.button("");
    let glyph = icons::icon_width(ui, "send", 14.0, Rgba::WHITE, 2.2);
    ui.set_graphic(send, Some(glyph));
    ui.set_classes(send, &["button", "party-chat-send"]);
    let send_now = move |ui: &mut Ui| {
        let text = ui.get_text(input).trim().to_string();
        if text.is_empty() {
            return;
        }
        ui.set_text(input, "");
        let social = app().net.social.clone();
        widgets::background(
            ui,
            move || social.party_chat(&text),
            move |ui, error| {
                if let Some(error) = error.filter(|_| ui.exists(input)) {
                    ui.set_prompt_text(input, &error);
                }
            },
        );
    };
    ui.on_action(send, move |ui, _| send_now(ui));
    ui.on_action(input, move |ui, _| send_now(ui));
    ui.set_min_height(input, 34.0);
    ui.set_pref_height(input, 34.0);
    ui.set_max_height(input, 34.0);
    let input_row = ui.hbox(6.0, &[input, send]);
    ui.set_alignment(input_row, Pos::Center);
    ui.set_min_height(input_row, 34.0);
    ui.set_fill(input_row, false);

    let card = ui.vbox(8.0, &[top, scroll, input_row]);
    ui.set_padding(card, 16.0);
    ui.add_classes(card, &["glass-panel", "party-chat"]);
    ui.set_min_height(card, 150.0);
    ui.set_max_height(card, 270.0);
    ui.set_vgrow(card, Priority::Always);
    glass::install(ui, card, 24.0);

    let state = Rc::new(RefCell::new(State { count: None, party: String::new() }));
    let nodes = Nodes { card, lines, title };
    let s = state.clone();
    app().watch_party(card, Rc::new(move |ui| refresh(ui, nodes, &s)));
    refresh(ui, nodes, &state);
    card
}

/// Dev (screenshot tour, `-Dvelo.tourParty`): a short sample conversation.
fn tour_party() -> Option<Value> {
    velo_system::flags::get("velo.tourParty")?;
    let sample = [
        ("Notch", "069a79f444e94726a5befca90e38aaf5", "ready when you are"),
        ("jeb_", "853c80ef3c3749fdaa49938b674adae6", "bring the sheep"),
        ("", "me", "launching LuckySMP in 10s"),
        ("Notch", "069a79f444e94726a5befca90e38aaf5", "gg let's go"),
    ];
    let chat: Vec<Value> = sample.iter().map(|(name, from, text)| serde_json::json!({"kind": "chat", "name": name, "from": from, "text": text})).collect();
    Some(serde_json::json!({"id": "tour", "chat": chat}))
}

fn refresh(ui: &mut Ui, n: Nodes, state: &Rc<RefCell<State>>) {
    let party = tour_party().or_else(|| app().net.social.party());
    ui.set_shown(n.card, party.is_some());
    let Some(party) = party else {
        ui.rebuild(n.lines, &[]);
        state.borrow_mut().count = None;
        return;
    };
    let id = field(&party, "id").to_string();
    let mut messages = party.get("chat").and_then(Value::as_array).cloned().unwrap_or_default();
    if messages.len() > KEEP {
        messages.drain(..messages.len() - KEEP);
    }
    let (fresh, from) = {
        let mut s = state.borrow_mut();
        let fresh = id != s.party || s.count.is_none_or(|c| messages.len() < c);
        if fresh {
            s.party = id;
            s.count = Some(0);
        }
        (fresh, s.count.unwrap_or(0))
    };
    if fresh {
        ui.rebuild(n.lines, &[]);
    }
    for message in &messages[from.min(messages.len())..] {
        let line = line(ui, message);
        ui.add(n.lines, line);
        if !fresh {
            ui.set_opacity(line, 0.0);
            ui.set_translate_y(line, 10.0);
            let fade = ui.fade(220.0, line, None, Some(1.0));
            let rise = ui.translate(260.0, line, (None, None), (None, Some(0.0)));
            ui.play(fade);
            ui.play(rise);
        }
    }
    let mut count = messages.len();
    let first_is_empty = |ui: &Ui| ui.children(n.lines).first().is_some_and(|f| ui.has_class(*f, "home-card-empty"));
    if ui.children(n.lines).is_empty() {
        let empty = widgets::label(ui, "Say hi to your party.", &["home-card-empty"]);
        ui.add(n.lines, empty);
        count = 0;
    } else if first_is_empty(ui) && ui.children(n.lines).len() > 1 {
        let first = ui.children(n.lines)[0];
        ui.dispose(first);
    }
    state.borrow_mut().count = Some(count);
    let members = party.get("members").and_then(Value::as_array).map_or(4, Vec::len);
    ui.set_text(n.title, &format!("Party chat · {members}"));
}

fn line(ui: &mut Ui, m: &Value) -> NodeId {
    let text = field(m, "text");
    if field(m, "kind") == "system" {
        let system = widgets::label(ui, text, &["party-chat-system"]);
        ui.set_style(system, "-fx-text-fill: rgba(255,255,255,0.62);");
        ui.set_wrap_text(system, true);
        return system;
    }
    let from = field(m, "from");
    let mine = from == "me" || app().net.social.my_uuid().as_deref() == Some(from);
    let body = ui.label(text);
    ui.set_wrap_text(body, true);
    ui.add_class(body, if mine { "party-bubble-mine" } else { "party-bubble" });
    ui.set_max_width(body, 200.0);
    // readable in every theme: the same bright text as everyone else's (the accent fill under on-accent text came out
    // as dim grey on grey), the accent only as a tint and edge
    let tint = {
        let a = app().theme().accent_start;
        format!("rgba({},{},{},", (a >> 16) & 0xFF, (a >> 8) & 0xFF, a & 0xFF)
    };
    let text_style = "-fx-text-fill: #F4F1F1; -fx-font-size: 12.5px; -fx-background-radius: 12; -fx-padding: 6 10 6 10;";
    if mine {
        ui.set_style(body, &format!("{text_style} -fx-background-color: {tint}0.30); -fx-border-color: {tint}0.55); -fx-border-radius: 12;"));
        let you = widgets::label(ui, "You", &["party-chat-name"]);
        ui.set_style(you, "-fx-text-fill: rgba(255,255,255,0.78);");
        let words = ui.vbox(2.0, &[you, body]);
        ui.set_alignment(words, Pos::TopRight);
        ui.set_min_width(words, 0.0);
        let row = ui.hbox(0.0, &[words]);
        ui.set_alignment(row, Pos::CenterRight);
        return row;
    }
    ui.set_style(body, &format!("{text_style} -fx-background-color: rgba(255,255,255,0.10);"));
    let name = field(m, "name");
    let who = widgets::label(ui, name, &["party-chat-name"]);
    ui.set_style(who, "-fx-text-fill: rgba(255,255,255,0.78);");
    let words = ui.vbox(2.0, &[who, body]);
    ui.set_min_width(words, 0.0);
    let head = widgets::head(ui, from, name, 22.0);
    let row = ui.hbox(8.0, &[head, words]);
    ui.set_alignment(row, Pos::TopLeft);
    row
}
