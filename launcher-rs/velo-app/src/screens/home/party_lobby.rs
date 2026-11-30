//! `ui/glass/PartyLobby`: your party stands beside you on Home. The engine has no 3D yet, so members show as Java
//! shows a member without a skin model (their face); party emotes are not played.

use crate::app::app;
use crate::widgets;
use serde_json::Value;
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::prelude::*;

const SHOWN_3D: usize = 3;
const STEPS: [f64; 3] = [1.0, -1.0, 1.75];

#[derive(Clone, PartialEq)]
struct Member {
    uuid: String,
    name: String,
    online: bool,
    leader: bool,
}

#[derive(Default)]
struct State {
    last: Vec<Member>,
    holders: Vec<(String, NodeId)>,
}

fn others() -> Vec<Member> {
    let social = &app().net.social;
    let Some(party) = social.party() else { return Vec::new() };
    let mine = social.my_uuid().unwrap_or_default();
    let leader = party.get("leader").and_then(Value::as_str).unwrap_or("").to_string();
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
                leader: uuid == leader,
                uuid,
            })
        })
        .collect()
}

fn step(ui: &Ui, root: NodeId) -> f64 {
    let half = ui.width(root) / 2.0;
    if half <= 0.0 {
        180.0
    } else {
        ((half - 100.0) / 1.75).clamp(120.0, 200.0)
    }
}

pub fn wrap(ui: &mut Ui, me: NodeId) -> NodeId {
    let behind = ui.stack(&[]);
    ui.set_min_size(behind, 0.0, 0.0);
    ui.set_pick_on_bounds(behind, false);
    let root = ui.stack(&[behind, me]);
    let state = Rc::new(RefCell::new(State::default()));
    ui.listen(root, Prop::Width, move |ui, root| {
        let step = step(ui, root);
        for (i, child) in ui.children(behind).into_iter().enumerate().take(STEPS.len()) {
            ui.set_translate_x(child, STEPS[i] * step);
        }
    });
    ui.set_min_height(root, 0.0);
    ui.set_vgrow(root, Priority::Always);
    let s = state.clone();
    app().watch_party(root, Rc::new(move |ui| refresh(ui, root, behind, &s)));
    refresh(ui, root, behind, &state);
    root
}

fn refresh(ui: &mut Ui, root: NodeId, behind: NodeId, state: &Rc<RefCell<State>>) {
    let others = others();
    if others == state.borrow().last {
        return;
    }
    let before = std::mem::take(&mut state.borrow_mut().holders);
    let shown = &others[..others.len().min(SHOWN_3D)];
    let mut holders = Vec::new();
    let step = step(ui, root);
    for (uuid, holder) in &before {
        if !shown.iter().any(|m| &m.uuid == uuid) {
            leave(ui, *holder);
        }
    }
    for (i, member) in shown.iter().enumerate() {
        let old = before.iter().find(|(u, _)| *u == member.uuid).map(|(_, h)| *h);
        let unchanged = state.borrow().last.iter().any(|m| m == member);
        if let Some(holder) = old.filter(|_| unchanged) {
            let glide = ui.translate(420.0, holder, (None, None), (Some(STEPS[i] * step), None));
            ui.set_interpolator(glide, Interpolator::Spline(0.2, 0.9, 0.25, 1.0));
            ui.play(glide);
            holders.push((member.uuid.clone(), holder));
            continue;
        }
        let holder = old.unwrap_or_else(|| {
            let h = ui.stack(&[]);
            ui.set_max_width(h, 220.0);
            ui.set_min_size(h, 0.0, 0.0);
            ui.set_pick_on_bounds(h, false);
            ui.set_child_alignment(h, Pos::BottomCenter);
            ui.add(behind, h);
            h
        });
        ui.set_translate_x(holder, STEPS[i] * step);
        let slot = member_slot(ui, member, i, old.is_none());
        ui.rebuild(holder, &[slot]);
        holders.push((member.uuid.clone(), holder));
    }
    let mut s = state.borrow_mut();
    s.holders = holders;
    s.last = others;
}

fn leave(ui: &mut Ui, holder: NodeId) {
    let dir = if ui.translate_x(holder) >= 0.0 { 1.0 } else { -1.0 };
    let fade = ui.fade(420.0, holder, None, Some(0.0));
    let x = ui.translate_x(holder);
    let away = ui.translate(520.0, holder, (None, None), (Some(x + 60.0 * dir), None));
    ui.set_interpolator(away, Interpolator::EaseIn);
    let out = ui.parallel(vec![fade, away]);
    ui.set_delay(out, 1500.0);
    ui.set_on_finished(out, move |ui| ui.dispose(holder));
    ui.play(out);
}

fn member_slot(ui: &mut Ui, member: &Member, index: usize, arriving: bool) -> NodeId {
    let model = ui.stack(&[]);
    ui.set_min_size(model, 0.0, 0.0);
    ui.set_vgrow(model, Priority::Always);
    let tag = widgets::name_tag(ui, &member.name, "velo");
    let words = if member.leader { "LEADER" } else if member.online { "READY" } else { "OFFLINE" };
    let status = widgets::label(ui, words, &["lobby-status"]);
    if member.leader {
        ui.add_class(status, "lobby-status-leader");
    }
    let column = ui.vbox(4.0, &[tag, status, model]);
    ui.set_alignment(column, Pos::BottomCenter);
    ui.set_min_width(column, 0.0);
    ui.set_pref_width(column, 220.0);
    ui.set_max_width(column, 240.0);
    ui.set_min_height(column, 0.0);
    ui.set_scale(column, if index == 0 { 0.84 } else { 0.76 });
    ui.set_translate_y(column, 18.0 + index as f64 * 6.0);
    ui.set_opacity(column, if member.online { 1.0 } else { 0.55 });
    ui.set_view_order(column, 1.0 + index as f64);
    let face = widgets::head(ui, &member.uuid, &member.name, 96.0);
    let face = ui.stack(&[face]);
    ui.set_alignment(face, Pos::BottomCenter);
    ui.set_padding(face, (0.0, 0.0, 60.0, 0.0));
    ui.add(model, face);
    if arriving {
        ui.set_opacity(column, 0.0);
        ui.set_translate_x(column, if index % 2 == 0 { 40.0 } else { -40.0 });
        let fade = ui.fade(320.0, column, None, Some(if member.online { 1.0 } else { 0.55 }));
        let slide = ui.translate(480.0, column, (None, None), (Some(0.0), None));
        ui.set_interpolator(slide, Interpolator::Spline(0.2, 0.9, 0.2, 1.0));
        let enter = ui.parallel(vec![fade, slide]);
        ui.set_delay(enter, 80.0 * index as f64);
        ui.play(enter);
        let offline = if member.online { "" } else { " (offline)" };
        widgets::tooltip(ui, column, &format!("{}{offline}", member.name));
    }
    column
}
