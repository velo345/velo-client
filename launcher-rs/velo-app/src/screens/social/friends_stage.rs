//! The party on top of Friends: five places, you in the middle; an empty place invites a friend.

use crate::app::app;
use crate::screens::parts::{self, Item};
use crate::shell::popover::Side;
use crate::widgets;
use serde_json::Value;
use std::rc::Rc;
use velo_ui::prelude::*;

/// The places left to right: you are in the middle, the party fills 1, 3, 0, 4 (as the mock does).
const FILL: [usize; 4] = [1, 3, 0, 4];

struct Member {
    uuid: String,
    name: String,
    online: bool,
}

fn others() -> Vec<Member> {
    let social = &app().net.social;
    let Some(party) = social.party() else { return Vec::new() };
    let mine = social.my_uuid().unwrap_or_default();
    party
        .get("members")
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter_map(|m| {
            let uuid = m.get("uuid")?.as_str()?.to_string();
            (!uuid.is_empty() && uuid != mine).then(|| Member {
                name: m.get("name").and_then(Value::as_str).unwrap_or("").to_string(),
                online: m.get("online").and_then(Value::as_bool).unwrap_or(false),
                uuid,
            })
        })
        .collect()
}

pub fn build(ui: &mut Ui, open_party: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let app = app();
    let places = ui.hbox(4.0, &[]);
    ui.set_alignment(places, Pos::Center);
    let name = widgets::label(ui, "", &["v-h3"]);
    let room = widgets::label(ui, "", &["v-small"]);
    let words = ui.vbox(1.0, &[name, room]);
    ui.set_min_width(words, 0.0);
    let party_button = parts::button_small(ui, "Party", parts::Kind::Plain, move |ui| open_party(ui));
    widgets::tooltip(ui, party_button, "Members, voice chat, party chat and leaving");
    let space = widgets::hspacer(ui);
    let leave = parts::button_small(ui, "Leave", parts::Kind::Ghost, |ui| {
        let social = crate::app::app().net.social.clone();
        widgets::background(ui, move || social.party_leave(), |ui, error| {
            parts::toast(ui, &error.unwrap_or_else(|| "You left the party".into()));
        });
    });
    let top = ui.hbox(8.0, &[words, space, leave, party_button]);
    ui.set_alignment(top, Pos::CenterLeft);
    let strip = ui.vbox(10.0, &[top, places]);
    ui.add_class(strip, "pg-party");
    let nodes = Rc::new((places, name, room, leave));
    let n = nodes.clone();
    app.watch_party(strip, Rc::new(move |ui| fill(ui, &n)));
    fill(ui, &nodes);
    strip
}

fn fill(ui: &mut Ui, nodes: &Rc<(NodeId, NodeId, NodeId, NodeId)>) {
    let (places, name, room, leave) = **nodes;
    if !ui.exists(places) {
        return;
    }
    ui.set_shown(leave, app().net.social.party().is_some());
    let others = others();
    let mut slots: [Option<Member>; 5] = Default::default();
    let count = others.len().min(FILL.len()) + 1;
    for (i, m) in others.into_iter().take(FILL.len()).enumerate() {
        slots[FILL[i]] = Some(m);
    }
    let mut kids = Vec::new();
    for (i, slot) in slots.iter().enumerate() {
        kids.push(match (i, slot) {
            (2, _) => me(ui),
            (_, Some(m)) => member(ui, m),
            _ => gap(ui),
        });
    }
    ui.rebuild(places, &kids);
    ui.set_text(name, &if count > 1 { format!("Party of {count}") } else { "Just you".to_string() });
    ui.set_text(room, &if count == 5 { "The party is full".to_string() } else { format!("Room for {} more", 5 - count) });
}

fn column(ui: &mut Ui, body: NodeId, caption: &str) -> NodeId {
    let caption = widgets::label(ui, caption, &["v-small"]);
    ui.set_min_width(caption, 0.0);
    let col = ui.vbox(6.0, &[body, caption]);
    ui.set_alignment(col, Pos::TopCenter);
    ui.set_pref_width(col, 80.0);
    ui.set_min_width(col, 0.0);
    ui.set_hgrow(col, Priority::Always);
    col
}

fn me(ui: &mut Ui) -> NodeId {
    let (uuid, name) = app().session().map(|s| (s.uuid, s.username)).unwrap_or_default();
    let head = widgets::head(ui, &uuid, &name, 44.0);
    column(ui, head, "You")
}

fn member(ui: &mut Ui, m: &Member) -> NodeId {
    let head = widgets::head(ui, &m.uuid, &m.name, 44.0);
    let col = column(ui, head, &m.name);
    ui.set_opacity(col, if m.online { 1.0 } else { 0.55 });
    widgets::tooltip(ui, col, &format!("{}{}", m.name, if m.online { "" } else { " (offline)" }));
    col
}

/// An empty place: a plus; a click lists the friends who can be invited.
fn gap(ui: &mut Ui) -> NodeId {
    let plus = icons::icon(ui, "plus", 16.0, Rgba::web("#a59ea3"));
    let figure = ui.stack(&[plus]);
    ui.add_class(figure, "pg-gap");
    widgets::fixed(ui, figure, 44.0, 44.0);
    let col = column(ui, figure, "Invite");
    ui.set_cursor(col, Cursor::Hand);
    widgets::tooltip(ui, col, "Invite a friend");
    ui.on_mouse_clicked(col, move |ui, _| invite_menu(ui, col));
    col
}

fn invite_menu(ui: &mut Ui, anchor: NodeId) {
    let social = app().net.social.clone();
    let Some(state) = social.snapshot() else { return };
    let in_party: Vec<String> = social
        .party()
        .map(|p| ["members", "invited"].iter().flat_map(|k| p.get(*k).and_then(Value::as_array).cloned().unwrap_or_default()).filter_map(|m| m.get("uuid")?.as_str().map(str::to_string)).collect())
        .unwrap_or_default();
    let mut items: Vec<Item> = state
        .friends
        .iter()
        .filter(|f| f.online && !in_party.contains(&f.uuid))
        .map(|f| {
            let (uuid, name, s) = (f.uuid.clone(), f.username.clone(), social.clone());
            let lead = widgets::head(ui, &f.uuid, &f.username, 20.0);
            Item::new(&f.username).lead(lead).on(move |ui| {
                let (uuid, s, name) = (uuid.clone(), s.clone(), name.clone());
                widgets::background(ui, move || {
                    if s.party().is_none() {
                        if let Some(error) = s.party_create() {
                            return Some(error);
                        }
                    }
                    s.party_invite(&uuid)
                }, move |ui, error| {
                    parts::toast(ui, &error.unwrap_or_else(|| format!("Invited {name}")));
                });
            })
        })
        .collect();
    if items.is_empty() {
        items.push(Item::new("No friend to invite"));
    }
    parts::menu(ui, anchor, Side::BelowLeft, items);
}
