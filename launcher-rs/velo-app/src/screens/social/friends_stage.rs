//! The world stage on top of Friends (the redesign's `.stage`): your party stands in the world of your current profile.
//! You are in the middle; the others take the places beside you, and an empty place is a silhouette that invites a friend.

use crate::app::app;
use crate::screens::parts::{self, Item};
use crate::shell::popover::Side;
use crate::widgets;
use serde_json::Value;
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::world;

const HEIGHT: f64 = 292.0;
/// The places left to right: you are in the middle, the party fills 1, 3, 0, 4 (as the mock does).
const FILL: [usize; 4] = [1, 3, 0, 4];

thread_local! {
    static SCENES: RefCell<HashMap<&'static str, Option<Image>>> = RefCell::default();
}

fn scene(world: &'static world::World) -> Option<Image> {
    SCENES.with(|s| s.borrow_mut().entry(world.id).or_insert_with(|| world::thumbnail(world, world::W as i32, world::H as i32, world::HOME_FOCUS)).clone())
}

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
    let profile = app.current_profile().map(|p| crate::data::id_of(&p).to_string()).unwrap_or_default();
    let image = scene(app.world_for(&profile));
    let canvas = ui.canvas(1.0, 1.0);
    ui.set_managed(canvas, false);
    ui.set_painter(canvas, move |c, w, h| {
        if let Some(image) = &image {
            world::paint_cover(c, image.skia(), w, h, world::HOME_FOCUS);
        }
    });
    let places = ui.hbox(0.0, &[]);
    ui.set_alignment(places, Pos::BottomCenter);
    let floor_name = widgets::label(ui, "", &["fr-floor-name"]);
    let floor_room = widgets::label(ui, "", &["fr-floor-room"]);
    let floor_text = ui.vbox(1.0, &[floor_name, floor_room]);
    let push = widgets::hspacer(ui);
    let party_button = widgets::button(ui, "Party", &["v-btn", "v-primary"]);
    let glyph = icons::icon(ui, "users", 15.0, Rgba::WHITE);
    ui.set_graphic(party_button, Some(glyph));
    ui.set_graphic_text_gap(party_button, 8.0);
    ui.set_min_width(party_button, USE_PREF_SIZE);
    widgets::tooltip(ui, party_button, "Members, voice chat, party chat and leaving");
    ui.on_action(party_button, move |ui, _| open_party(ui));
    let floor = ui.hbox(10.0, &[floor_text, push, party_button]);
    ui.set_alignment(floor, Pos::CenterLeft);
    ui.set_max_width(floor, MAX);
    ui.add_class(floor, "fr-floor");
    ui.set_max_height(floor, 64.0);
    ui.set_min_height(floor, 64.0);
    let stack = ui.stack(&[canvas, places, floor]);
    ui.set_child_alignment(places, Pos::BottomCenter);
    ui.set_child_alignment(floor, Pos::BottomLeft);
    ui.set_min_height(stack, HEIGHT);
    ui.set_pref_height(stack, HEIGHT);
    ui.set_max_height(stack, HEIGHT);
    ui.add_class(stack, "fr-stage");
    widgets::follow_clip(ui, stack, 12.0);
    let size = move |ui: &mut Ui, n: NodeId| {
        let (w, h) = (ui.width(n), ui.height(n));
        ui.set_shape_size(canvas, w, h);
        ui.repaint(canvas);
    };
    ui.listen(stack, Prop::Width, size);
    ui.listen(stack, Prop::Height, size);
    let nodes = Rc::new((places, floor_name, floor_room));
    let n = nodes.clone();
    app.watch_party(stack, Rc::new(move |ui| fill(ui, &n)));
    fill(ui, &nodes);
    stack
}

fn fill(ui: &mut Ui, nodes: &Rc<(NodeId, NodeId, NodeId)>) {
    let (places, name, room) = **nodes;
    if !ui.exists(places) {
        return;
    }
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

fn column(ui: &mut Ui, tag: NodeId, body: NodeId) -> NodeId {
    let shadow = widgets::region(ui, &["fr-shadow"]);
    let feet = ui.stack(&[shadow, body]);
    ui.set_child_alignment(feet, Pos::BottomCenter);
    let col = ui.vbox(6.0, &[tag, feet]);
    ui.set_alignment(col, Pos::BottomCenter);
    ui.set_pref_width(col, 150.0);
    ui.set_min_width(col, 0.0);
    ui.set_hgrow(col, Priority::Always);
    ui.set_padding(col, (0.0, 0.0, 78.0, 0.0));
    col
}

fn me(ui: &mut Ui) -> NodeId {
    let app = app();
    let (uuid, name) = app.session().map(|s| (s.uuid, s.username)).unwrap_or_default();
    let tag = widgets::name_tag(ui, &name, "velo");
    let head = widgets::head(ui, &uuid, &name, 96.0);
    column(ui, tag, head)
}

fn member(ui: &mut Ui, m: &Member) -> NodeId {
    let tag = widgets::name_tag(ui, &m.name, "velo");
    let head = widgets::head(ui, &m.uuid, &m.name, 96.0);
    let col = column(ui, tag, head);
    ui.set_opacity(col, if m.online { 1.0 } else { 0.55 });
    widgets::tooltip(ui, col, &format!("{}{}", m.name, if m.online { "" } else { " (offline)" }));
    col
}

/// An empty place: a plus; a click lists the friends who can be invited.
fn gap(ui: &mut Ui) -> NodeId {
    let plus = widgets::label(ui, "+", &["fr-gap-plus"]);
    let figure = ui.stack(&[plus]);
    ui.add_class(figure, "fr-gap");
    widgets::fixed(ui, figure, 72.0, 96.0);
    let tag = widgets::label(ui, "Invite", &["fr-gap-tag"]);
    let col = column(ui, tag, figure);
    widgets::tooltip(ui, col, "Invite a friend");
    ui.on_mouse_clicked(col, move |ui, _| invite_menu(ui, col));
    col
}

fn invite_menu(ui: &mut Ui, anchor: NodeId) {
    let social = app().net.social.clone();
    let Some(state) = social.snapshot() else { return };
    if social.party().is_none() {
        // inviting needs a party: start one first
        let s = social.clone();
        widgets::background(ui, move || s.party_create(), |ui, error| {
            parts::toast(ui, &error.unwrap_or_else(|| "Party started. Pick a friend to invite.".into()));
        });
        return;
    }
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
                widgets::background(ui, move || s.party_invite(&uuid), move |ui, error| {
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
