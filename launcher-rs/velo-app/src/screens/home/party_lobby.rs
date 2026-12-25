//! `ui/glass/PartyLobby`: your party stands beside you on Home, in 3D with what they wear, waving hello and goodbye and
//! doing the emotes they do on their Home. Without a skin to be had, a member shows as their face.

use crate::app::app;
use crate::shell::cast;
use crate::screens::{cosmetic_ui, player_entrance};
use crate::widgets;
use serde_json::Value;
use std::cell::RefCell;
use std::rc::Rc;
use velo_core::data::{auras, store_items, wings};
use velo_ui::prelude::*;
use velo_ui::skin3d;

const SHOWN_3D: usize = 3;
const STEPS: [f64; 3] = [1.0, -1.0, 1.75];

#[derive(Clone)]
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

/// `refresh`'s key: uuid + online + leader of everyone, in order. A changed name alone rebuilds nothing.
fn same_party(a: &[Member], b: &[Member]) -> bool {
    a.len() == b.len() && a.iter().zip(b).all(|(x, y)| x.uuid == y.uuid && x.online == y.online && x.leader == y.leader)
}

fn others() -> Vec<Member> {
    // dev (screenshot tour, signed out): -Dvelo.tourParty=Name:uuid,Name:uuid stands a party next to you
    if let Some(tour) = velo_system::flags::get("velo.tourParty") {
        return tour
            .split(',')
            .filter_map(|part| part.split_once(':'))
            .enumerate()
            .map(|(i, (name, uuid))| Member { uuid: uuid.into(), name: name.into(), online: true, leader: i == 0 })
            .collect();
    }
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

/// Whoever left the party leaves the place too, on whatever page you are.
fn keep_present() {
    cast::set_party(&others().into_iter().map(|m| m.uuid).collect::<Vec<_>>());
}

/// The party changed while Home (and with it the lobby) is not built: newcomers still take their place beside you.
pub fn offstage(ui: &mut Ui) {
    keep_present();
    if !app().shell().place.has_place() {
        return;
    }
    for (index, member) in others().into_iter().take(SHOWN_3D).enumerate() {
        if cast::has_member(&member.uuid) {
            continue;
        }
        if let Some(viewer) = built(&member.uuid).filter(|n| ui.exists(*n)) {
            cast::join_member(ui, viewer, index + 1, None, &member.uuid);
            continue;
        }
        let uuid = member.uuid.clone();
        fetch(ui, &uuid, move |ui, viewer| {
            let Some(viewer) = viewer else { return };
            ready(ui, &member.uuid, viewer);
            // Home may have been built meanwhile, or they may be gone again
            if ui.parent(viewer).is_none() && others().iter().any(|m| m.uuid == member.uuid) {
                cast::join_member(ui, viewer, index + 1, None, &member.uuid);
            }
        });
    }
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
    keep_present();
    app().watch_party(root, Rc::new(move |ui| refresh(ui, root, behind, &s)));
    listen_for_emotes(ui, root);
    refresh(ui, root, behind, &state);
    root
}

fn refresh(ui: &mut Ui, root: NodeId, behind: NodeId, state: &Rc<RefCell<State>>) {
    let others = others();
    if same_party(&others, &state.borrow().last) {
        return;
    }
    keep_present();
    let before = std::mem::take(&mut state.borrow_mut().holders);
    let shown = &others[..others.len().min(SHOWN_3D)];
    let mut holders = Vec::new();
    let step = step(ui, root);
    for (uuid, holder) in &before {
        if !shown.iter().any(|m| &m.uuid == uuid) {
            GREETED.with(|g| g.borrow_mut().remove(uuid));
            if let Some(viewer) = built(uuid) {
                player_entrance::wave(ui, viewer);
            }
            leave(ui, *holder);
        }
    }
    for (i, member) in shown.iter().enumerate() {
        let old = before.iter().find(|(u, _)| *u == member.uuid).map(|(_, h)| *h);
        let unchanged = state.borrow().last.iter().any(|m| m.uuid == member.uuid && m.online == member.online && m.leader == member.leader);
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
    let tag = widgets::name_tag(ui, &member.name, &["velo"]);
    let tag = crate::shell::party_presence::tag(ui, tag, &member.uuid);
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
    fill_model(ui, model, member);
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
        if let Some(viewer) = built(&member.uuid) {
            let uuid = member.uuid.clone();
            widgets::later(ui, 500.0, move |ui| greet(ui, &uuid, viewer));
        }
    }
    column
}

thread_local! {
    /// Built players by uuid, reused when Home is shown again (a 3D player costs a few ms to build).
    static BUILT: RefCell<std::collections::HashMap<String, NodeId>> = RefCell::default();
    /// Members who already waved hello: coming back to Home doesn't make the whole party wave again.
    static GREETED: RefCell<std::collections::HashSet<String>> = RefCell::default();
}

static SKINS: std::sync::LazyLock<velo_net::sandbox::RemoteSkins> = std::sync::LazyLock::new(Default::default);

fn built(uuid: &str) -> Option<NodeId> {
    BUILT.with(|b| b.borrow().get(uuid).copied())
}

fn greet(ui: &mut Ui, uuid: &str, viewer: NodeId) {
    if ui.exists(viewer) && GREETED.with(|g| g.borrow_mut().insert(uuid.to_string())) {
        player_entrance::wave(ui, viewer);
    }
}

/// A party member emoted on their Home: they do it here too.
fn listen_for_emotes(ui: &mut Ui, root: NodeId) {
    let handle = std::sync::Mutex::new(ui.handle());
    let id = app().net.social.add_party_listener(move |event| {
        if event.kind != "party_emote" {
            return;
        }
        let text = |key: &str| event.data.get(key).and_then(Value::as_str).map(str::to_string);
        let (Some(from), Some(name)) = (text("from"), text("name")) else { return };
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
            let from = from.replace('-', "").to_lowercase();
            let viewers: Vec<NodeId> = BUILT.with(|b| b.borrow().iter().filter(|(u, _)| u.replace('-', "").to_lowercase() == from).map(|(_, n)| *n).collect());
            for viewer in viewers {
                crate::screens::emote_wheel::play(ui, viewer, &name);
            }
        });
    });
    ui.listen(root, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_none() {
            app().net.social.remove_party_listener(id);
        }
    });
}

/// Puts the member's built player into `model`, or builds it: their skin and what they wear, both fetched off the UI
/// thread.
fn fill_model(ui: &mut Ui, model: NodeId, member: &Member) {
    if let Some(cached) = built(&member.uuid).filter(|n| ui.exists(*n)) {
        if let Some(old) = ui.parent(cached) {
            ui.remove(old, cached);
        }
        ui.rebuild(model, &[cached]);
        // the slot is not in its holder yet: it takes its place on the stage once it is
        widgets::later(ui, 1.0, move |ui| {
            if ui.exists(model) && ui.exists(cached) {
                stand(ui, model, cached);
            }
        });
        return;
    }
    let placeholder = crate::screens::skeleton_more::player(ui);
    ui.add(model, placeholder);
    let member = member.clone();
    let uuid = member.uuid.clone();
    fetch(ui, &uuid, move |ui, viewer| {
        if ui.exists(model) {
            show_viewer(ui, model, &member, viewer);
        }
    });
}

/// Fetches their skin and what they wear off the UI thread and builds their player (None: no skin to be had).
fn fetch(ui: &mut Ui, uuid: &str, then: impl FnOnce(&mut Ui, Option<NodeId>) + 'static) {
    let uuid = uuid.to_string();
    let cosmetics = app().net.cosmetics.clone();
    widgets::background(
        ui,
        move || {
            std::thread::scope(|scope| {
                let look = scope.spawn(|| cosmetics.of(&uuid));
                // Mojang's skin server turns quick repeats away for a moment: one more try
                let skin = SKINS.fetch(&uuid).or_else(|| {
                    std::thread::sleep(std::time::Duration::from_secs(2));
                    SKINS.fetch(&uuid)
                });
                (skin, look.join().ok().flatten())
            })
        },
        move |ui, (skin, look)| {
            // dev (screenshot tour): members without a skin to fetch wear the tour skin
            let skin = skin.or_else(|| {
                let tour = crate::screens::home_player::tour_skin()?;
                Some(velo_net::sandbox::RemoteSkin { png: tour.png_bytes.into(), slim: tour.slim })
            });
            let Some(skin) = skin else { return then(ui, None) };
            let worn = |key: &str| look.as_ref().and_then(|l| l.get(key)).and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string);
            build_other(ui, skin, worn("capeId"), worn("wingsId"), worn("auraId"), then);
        },
    );
}

/// A player just built: fitted to the narrow slot and kept for later visits of Home.
fn ready(ui: &mut Ui, uuid: &str, viewer: NodeId) {
    ui.set_min_size(viewer, 0.0, 0.0);
    // the camera a step back: the slot is narrow, and a waving hand ran out of it
    if let Some(v) = skin3d::viewer(ui, viewer) {
        let z = v.camera_z();
        v.set_camera_z(ui, z * 1.2);
    }
    BUILT.with(|b| b.borrow_mut().insert(uuid.to_string(), viewer));
}

/// `DressedPlayer.buildOther`: their Store cloak, wings and aura in the default look (their own colour tweaks aren't
/// known here; custom uploaded cloaks aren't shown).
fn build_other(
    ui: &mut Ui,
    skin: velo_net::sandbox::RemoteSkin,
    cape: Option<String>,
    wing: Option<String>,
    aura: Option<String>,
    on_ready: impl FnOnce(&mut Ui, Option<NodeId>) + 'static,
) {
    let env = app().env.clone();
    let wing = wing.filter(|w| wings::by_id(&env, w).is_some());
    let aura = aura.filter(|a| auras::by_id(&env, a).is_some());
    let item = cape.and_then(|id| store_items::by_id(&env, &id));
    let create = move |ui: &mut Ui, frames: Option<cosmetic_ui::Frames>| {
        let env = app().env.clone();
        let cape = frames.as_ref().filter(|f| !f.is_empty()).map(|f| f.as_slice());
        let decorate: Option<skin3d::Decorate> = wing.clone().map(|id| -> skin3d::Decorate {
            let env = env.clone();
            Box::new(move |ui, view, parent| {
                let w = velo_ui::wings3d::Wings3D::new(ui, &env, view, parent);
                w.settings(None);
                w.show(ui, Some(&id));
            })
        });
        let viewer = skin3d::create_idle_viewer(ui, &skin.png, skin.slim, cape, decorate);
        if let (Some(viewer), Some(id)) = (viewer, aura) {
            velo_ui::aura_fx::attach(ui, &env, viewer, move || velo_ui::aura_fx::Shown { id: Some(id.clone()), settings: Default::default() });
        }
        on_ready(ui, viewer);
    };
    match item {
        Some(item) => cosmetic_ui::item_viewer_frames_async(ui, &item, move |ui, frames| create(ui, Some(frames))),
        None => create(ui, None),
    }
}

/// In a place, a party member stands beside you; their name and state float above them.
fn stand(ui: &mut Ui, model: NodeId, viewer: NodeId) -> bool {
    if !app().shell().place.has_place() {
        return false;
    }
    let Some(column) = ui.parent(model) else { return false };
    let Some(holder) = ui.parent(column) else { return false };
    let Some(behind) = ui.parent(holder) else { return false };
    let index = ui.index_of(behind, holder).unwrap_or(0);
    let parts = ui.children(column);
    let header = match parts.as_slice() {
        [tag, status, _] => {
            let (tag, status) = (*tag, *status);
            let header = ui.vbox(2.0, &[tag, status]);
            ui.set_alignment(header, Pos::Center);
            ui.set_max_size(header, USE_PREF_SIZE, USE_PREF_SIZE);
            ui.insert(column, 0, header);
            header
        }
        [header, _] => *header,
        _ => return false,
    };
    let uuid = BUILT.with(|b| b.borrow().iter().find(|(_, n)| **n == viewer).map(|(u, _)| u.clone())).unwrap_or_default();
    cast::join_member(ui, viewer, index + 1, Some(header), &uuid);
    true
}

/// Puts a built player (or, without one, their face) into its slot, rising in.
fn show_viewer(ui: &mut Ui, model: NodeId, member: &Member, viewer: Option<NodeId>) {
    if !ui.exists(model) {
        return;
    }
    let Some(viewer) = viewer else {
        // no skin to be had (offline, default skin): their face instead
        let head = widgets::head(ui, &member.uuid, &member.name, 96.0);
        let face = ui.stack(&[head]);
        ui.set_alignment(face, Pos::BottomCenter);
        ui.set_padding(face, (0.0, 0.0, 60.0, 0.0));
        return ui.rebuild(model, &[face]);
    };
    ready(ui, &member.uuid, viewer);
    ui.rebuild(model, &[viewer]);
    if stand(ui, model, viewer) {
        let uuid = member.uuid.clone();
        widgets::later(ui, 2000.0, move |ui| greet(ui, &uuid, viewer));
        return;
    }
    ui.set_opacity(viewer, 0.0);
    ui.set_translate_y(viewer, 24.0);
    let fade = ui.fade(360.0, viewer, None, Some(1.0));
    let rise = ui.translate(520.0, viewer, (None, None), (None, Some(0.0)));
    ui.set_interpolator(rise, Interpolator::Spline(0.2, 0.9, 0.2, 1.0));
    let enter = ui.parallel(vec![fade, rise]);
    let uuid = member.uuid.clone();
    // a wave hello once they're there
    ui.set_on_finished(enter, move |ui| greet(ui, &uuid, viewer));
    ui.play(enter);
}
