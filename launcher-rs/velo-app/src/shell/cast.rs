//! Who stands in the place behind Home: the viewers the Home page builds (you, your party) are not drawn in their own
//! boxes but handed to the place, which stands them on its ground. Their idle moves, waves and emotes come along.

use crate::app::app;
use std::cell::{Cell, RefCell};
use std::hash::{Hash, Hasher};
use std::rc::Rc;
use std::time::Instant;
use velo_core::data::pets;
use velo_ui::pet3d;
use velo_ui::place::{Actor, Figure, PlaceView};
use velo_ui::prelude::*;
use velo_ui::skin3d;

/// Right and forward of the spot, and a turn towards the middle: you, then up to three of the party.
const SPOTS: [(f32, f32, f32); 4] = [(0.0, 0.0, 0.0), (-1.75, 0.7, 0.3), (1.6, 0.5, -0.2), (-0.65, 2.4, 0.1)];
/// Where your pet may stand, best first: beside you and a step nearer the camera, else level with you or behind.
const PET_SPOTS: [(f32, f32, f32); 4] = [(1.05, -0.5, -0.35), (1.15, 0.35, -0.35), (-1.15, -0.3, 0.35), (-1.15, 0.5, 0.35)];
const PET_STAGE_SPOT: (f32, f32, f32) = (0.85, -0.9, -0.35);
/// A name tag's height over the feet, in blocks.
const TAG_UP: f64 = 2.15;

#[derive(Clone)]
struct Member {
    id: u64,
    viewer: NodeId,
    slot: usize,
    tag: Option<NodeId>,
    floor: Rc<Cell<Option<f64>>>,
    /// a party member's uuid; None for you
    uuid: Option<String>,
}

/// A party member as the place keeps them while no page shows their viewer.
struct Standin {
    actor: Actor,
    understudy: skin3d::Understudy,
    floor: Rc<Cell<Option<f64>>>,
}

thread_local! {
    /// the party's figures by uuid, kept for every page as long as they are in the party
    static STANDINS: RefCell<std::collections::BTreeMap<String, Standin>> = const { RefCell::new(std::collections::BTreeMap::new()) };
    static CAST: RefCell<Vec<Member>> = const { RefCell::new(Vec::new()) };
    static NEXT: Cell<u64> = const { Cell::new(1) };
    static AWAY: Cell<bool> = const { Cell::new(false) };
    static STAGED: Cell<bool> = const { Cell::new(false) };
    static PET: RefCell<Option<(Instant, Option<String>)>> = const { RefCell::new(None) };
    /// the entry of `PET_SPOTS` in use
    static PET_AT: Cell<usize> = const { Cell::new(0) };
    /// a pet tried on instead of the equipped one (Some(None) = none at all)
    static PET_TRY: RefCell<Option<Option<String>>> = const { RefCell::new(None) };
    /// you as last seen, kept on stage while the next page builds its own viewer
    static LAST: RefCell<Option<Actor>> = const { RefCell::new(None) };
    /// keeps that last figure of you moving while no page builds a viewer
    static DOUBLE: RefCell<Option<(skin3d::Understudy, Rc<Cell<Option<f64>>>)>> = const { RefCell::new(None) };
}

/// The Locker and the Store show another pet (or none) than the equipped one; `None` = the equipped one again.
pub fn try_pet(id: Option<Option<String>>) {
    PET_TRY.set(id);
}

/// Between the panels of the Locker and the Store the pet stands closer to you, so neither panel hides it.
pub fn set_staged(on: bool) {
    STAGED.set(on);
}

/// Whether the figures are gone from the place: a game starts or runs, and no Locker or Store page needs you to try
/// things on (BUG-265: the Locker showed no player while the game was running).
pub fn away() -> bool {
    AWAY.get() && !STAGED.get()
}

/// While a game starts or runs you are over there: the figures leave the place, and arrive again afterwards.
pub fn set_away(ui: &mut Ui, on: bool) {
    if AWAY.replace(on) == on || STAGED.get() {
        return;
    }
    // what floats around a figure (aura, name tag) goes and comes with it, not left hanging in the air
    for m in CAST.with(|c| c.borrow().clone()) {
        for node in [Some(m.viewer), m.tag].into_iter().flatten() {
            if !ui.exists(node) {
                continue;
            }
            let fade = ui.fade(if on { 260.0 } else { 420.0 }, node, None, Some(if on { 0.0 } else { 1.0 }));
            // back only once the figure has come together
            ui.set_delay(fade, if on { 0.0 } else { 1400.0 });
            ui.play(fade);
        }
    }
}

/// Where a model point of `member` is, from the top left of its viewer's box.
fn on_viewer(ui: &Ui, place: &PlaceView, member: &Member, point: [f64; 3]) -> Option<(f64, f64, f64)> {
    let floor = member.floor.get()?;
    let (x, y, depth) = place.project_figure(ui, member.id, floor, point)?;
    let there = ui.local_to_scene(place.node, x, y);
    let here = ui.local_to_scene(member.viewer, 0.0, 0.0);
    Some((there.x - here.x, there.y - here.y, depth))
}

/// Who is in the party now: whoever is not leaves the place on every page.
pub fn set_party(present: &[String]) {
    STANDINS.with(|s| s.borrow_mut().retain(|uuid, _| present.contains(uuid)));
}

/// Whether this party member already has a figure that stays.
pub fn has_member(uuid: &str) -> bool {
    STANDINS.with(|s| s.borrow().contains_key(uuid))
}

/// Puts your `viewer` (a node made by `skin3d`) on the stage; `tag` then floats above its head.
pub fn join(ui: &mut Ui, viewer: NodeId, slot: usize, tag: Option<NodeId>) {
    enter(ui, viewer, slot, tag, None);
}

/// The same for a party member: their figure stays on every page until [`set_party`] drops them. The viewer need not be
/// on screen.
pub fn join_member(ui: &mut Ui, viewer: NodeId, slot: usize, tag: Option<NodeId>, uuid: &str) {
    enter(ui, viewer, slot, tag, Some(uuid.to_string()));
}

fn enter(ui: &mut Ui, viewer: NodeId, slot: usize, tag: Option<NodeId>, uuid: Option<String>) {
    let Some(handle) = skin3d::viewer(ui, viewer) else { return };
    let member = CAST.with(|cast| {
        let mut cast = cast.borrow_mut();
        cast.retain(|m| ui.exists(m.viewer));
        match cast.iter_mut().find(|m| m.viewer == viewer) {
            Some(m) => {
                m.slot = slot;
                m.tag = tag;
                m.uuid = uuid;
                m.clone()
            }
            None => {
                // another viewer in the same place is the same figure: it changes, it does not leave and arrive
                // and it keeps its footing: measured again with another look on, you would hop by a few pixels
                // a party member is known by uuid: whoever takes over a slot is someone else
                let kept = uuid.as_ref().and_then(|u| STANDINS.with(|s| s.borrow().get(u).map(|s| (s.actor.id, s.floor.clone()))));
                let same = match &uuid {
                    Some(_) => cast.iter().position(|m| m.uuid == uuid),
                    None => cast.iter().position(|m| m.slot == slot && m.uuid.is_none()),
                };
                let old = same.map(|at| cast.remove(at)).map(|old| (old.id, old.floor));
                let (id, floor) = match old.or(kept) {
                    Some(kept) => kept,
                    None => {
                        let id = LAST.with(|last| last.borrow().as_ref().filter(|_| slot == 0).map(|a| a.id));
                        (id.unwrap_or_else(|| NEXT.with(|n| n.replace(n.get() + 1))), Rc::default())
                    }
                };
                let m = Member { id, viewer, slot, tag, floor, uuid };
                cast.push(m.clone());
                m
            }
        }
    });
    ui.set_mouse_transparent(viewer, true);
    // before the first frame: a viewer that is never on screen (they joined while you were on another page) counts too
    if let (Some(uuid), Some(understudy)) = (member.uuid.clone(), skin3d::understudy(ui, viewer)) {
        let (right, forward, turn) = SPOTS[member.slot.min(SPOTS.len() - 1)];
        let actor = Actor { id: member.id, figure: understudy.figure(&member.floor), right, forward, turn };
        let floor = member.floor.clone();
        STANDINS.with(|s| s.borrow_mut().insert(uuid, Standin { actor, understudy, floor }));
    }
    let place = app().shell().place.clone();
    let p = place.clone();
    let (covered, own, id) = (place.clone(), member.viewer, member.id);
    handle.view.set_cover(Some(Rc::new(move |ui: &Ui| {
        let here = ui.local_to_scene(own, 0.0, 0.0);
        let from = |(x, y): (f64, f64)| {
            let there = ui.local_to_scene(covered.node, x, y);
            (there.x - here.x, there.y - here.y)
        };
        covered.cover(ui, id).into_iter().map(|(face, before)| (face.into_iter().map(from).collect(), before)).collect()
    })));
    handle.view.stand_in(ui, Some(Rc::new(move |ui: &Ui, world| on_viewer(ui, &p, &member, world))));
    start(ui, &place);
}

/// The place asks for its figures every frame: the viewers that are on screen right now.
fn start(ui: &mut Ui, place: &PlaceView) {
    let p = place.clone();
    let since = std::cell::OnceCell::new();
    PET_AT.set(0);
    place.set_live(
        ui,
        Some(Rc::new(move |ui: &mut Ui| {
            let members = if away() { Vec::new() } else { CAST.with(|c| c.borrow().clone()) };
            let mut actors = Vec::new();
            let began = *since.get_or_init(Instant::now);
            for m in &members {
                if !ui.exists(m.viewer) || ui.window_of(m.viewer).is_none() {
                    continue;
                }
                let Some(figure): Option<Figure> = skin3d::place_figure(ui, m.viewer, &m.floor) else { continue };
                let (right, forward, turn) = SPOTS[m.slot.min(SPOTS.len() - 1)];
                let actor = Actor { id: m.id, figure, right, forward, turn };
                if m.slot == 0 {
                    LAST.set(Some(actor.clone()));
                    DOUBLE.set(skin3d::understudy(ui, m.viewer).map(|u| (u, m.floor.clone())));
                }
                if let Some(uuid) = &m.uuid {
                    STANDINS.with(|s| {
                        if let Some(standin) = s.borrow_mut().get_mut(uuid) {
                            standin.actor = actor.clone();
                        }
                    });
                }
                actors.push(actor);
                follow(ui, &p, m);
                // your pet comes with you, and takes its spot before the party does
                if m.slot == 0 {
                    actors.extend(pet_actor(ui, &p, began.elapsed().as_secs_f32()));
                }
            }
            // on pages without a viewer of you (and between two that have one) you stay, still breathing, your pet too
            let you = members.iter().any(|m| m.slot == 0 && actors.iter().any(|a| a.id == m.id));
            if !you && !away() {
                if let Some(mut last) = LAST.with(|l| l.borrow().clone()) {
                    if let Some(figure) = DOUBLE.with(|d| d.borrow().as_ref().map(|(u, floor)| u.figure(floor))) {
                        last.figure = figure;
                    }
                    actors.push(last);
                    actors.extend(pet_actor(ui, &p, began.elapsed().as_secs_f32()));
                }
            }
            // and so does your party
            if !away() {
                STANDINS.with(|s| {
                    for standin in s.borrow().values() {
                        if !actors.iter().any(|a| a.id == standin.actor.id) {
                            let figure = standin.understudy.figure(&standin.floor);
                            actors.push(Actor { figure, ..standin.actor.clone() });
                        }
                    }
                });
            }
            actors
        })),
    );
}

/// The pet you have out (looked up about once a second).
fn equipped_pet() -> Option<String> {
    PET.with(|held| {
        let mut held = held.borrow_mut();
        match &*held {
            Some((at, id)) if at.elapsed().as_millis() < 800 => id.clone(),
            _ => {
                // the screenshot tour has no account to own one with
                let id = velo_system::flags::get("velo.tourPet").or_else(|| pets::equipped(&app().env));
                *held = Some((Instant::now(), id.clone()));
                id
            }
        }
    })
}

/// Your equipped pet in its idle, once its model is here.
fn pet_actor(ui: &mut Ui, place: &PlaceView, time: f32) -> Option<Actor> {
    let id = match PET_TRY.with(|t| t.borrow().clone()) {
        Some(tried) => tried?,
        None => equipped_pet()?,
    };
    let wearer = if id == "mini" { Some(crate::screens::store::art::wearer(ui)?) } else { None };
    let pet = pet3d::ready(&app().env, &id, wearer.as_ref(), pets::owns(&id))?;
    // another pet leaves, the new one arrives
    let mut h = std::collections::hash_map::DefaultHasher::new();
    id.hash(&mut h);
    let actor = 1 << 63 | h.finish();
    // down a ledge it would be out of the picture: the next spot then (the place answers before it arrives)
    let mut at = PET_AT.get();
    if place.standing(actor).is_some_and(|(_, _, level)| level < -0.6) && at + 1 < PET_SPOTS.len() {
        at += 1;
        PET_AT.set(at);
    }
    let (right, forward, turn) = if STAGED.get() { PET_STAGE_SPOT } else { PET_SPOTS[at] };
    Some(Actor { id: actor, figure: pet.figure(time), right, forward, turn })
}

pub fn player_spot(place: &PlaceView) -> (f32, f32, f32) {
    LAST.with(|last| last.borrow().as_ref().and_then(|a| place.standing(a.id))).unwrap_or_default()
}

/// Moves the name tag over the head.
fn follow(ui: &mut Ui, place: &PlaceView, m: &Member) {
    // name and aura come with the figure's upper half, not before it
    let shown = f64::from(((place.arrival(m.id) - 0.5) * 2.0).clamp(0.0, 1.0));
    for node in [Some(m.viewer), m.tag].into_iter().flatten() {
        if ui.exists(node) && (ui.opacity(node) - shown).abs() > 0.01 {
            ui.set_opacity(node, shown);
        }
    }
    let Some(tag) = m.tag.filter(|t| ui.exists(*t) && ui.window_of(*t).is_some()) else { return };
    let Some(floor) = m.floor.get() else { return };
    // TAG_UP blocks, in model units above the feet
    // over the birthday hat, not across it
    let up = if velo_ui::skin3d::party_hat_on() { TAG_UP + 0.4 } else { TAG_UP };
    let Some((x, y, _)) = place.project_figure(ui, m.id, floor, [0.0, floor - up * 16.0 / 0.9375, 0.0]) else { return };
    let there = ui.local_to_scene(place.node, x, y);
    let now = ui.local_to_scene(tag, ui.width(tag) / 2.0, ui.height(tag) / 2.0);
    let (dx, dy) = (there.x - now.x, there.y - now.y);
    if dx.abs() > 0.4 || dy.abs() > 0.4 {
        ui.set_translate_x(tag, ui.translate_x(tag) + dx);
        ui.set_translate_y(tag, ui.translate_y(tag) + dy);
    }
}

/// No place to stand in (no game installed): the viewers draw themselves again.
pub fn clear(ui: &mut Ui) {
    LAST.set(None);
    DOUBLE.set(None);
    STANDINS.with(|s| s.borrow_mut().clear());
    for m in CAST.with(|c| c.borrow_mut().split_off(0)) {
        if let Some(handle) = skin3d::viewer(ui, m.viewer) {
            handle.view.stand_in(ui, None);
            handle.view.set_cover(None);
        }
    }
    app().shell().place.set_live(ui, None);
}
