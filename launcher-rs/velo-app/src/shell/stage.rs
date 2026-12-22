//! The open middle of the Locker and the Store: you stand in the place wearing the selection, the camera frames you
//! between the floating panels, and dragging beside them turns it around you.

use super::cast;
use crate::app::app;
use crate::screens::store::kill_fx_sound;
use crate::screens::locker::name_preview;
use crate::screens::{cosmetic_ui, emote_wheel, home_player};
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::hash::{Hash, Hasher};
use std::rc::Rc;
use velo_core::data::cape_library::{self, CapeEntry};
use velo_core::data::store_items::StoreItem;
use velo_core::data::{auras, shields, wings};
use velo_core::shared::fx_colors;
use velo_ui::place::{Shot, HOME};
use velo_ui::skin3d::IdleControl;
use velo_ui::prelude::*;
use velo_ui::wings3d::{Motion, Wings3D};
use velo_ui::{aura_fx, skin3d};

/// Settings an effect reads every frame.
pub type Live = Rc<Cell<fx_colors::Settings>>;

#[derive(Clone, Copy, PartialEq)]
pub enum Kind {
    Locker,
    Store,
}

impl Kind {
    /// How far the camera stands, its height and the height it looks at.
    fn camera(self) -> (f32, f32, f32) {
        match self {
            Kind::Locker => (5.3, 1.0, 0.88),
            Kind::Store => (6.6, 0.72, 0.1),
        }
    }
}

#[derive(Clone)]
pub enum Cloak {
    Library(CapeEntry),
    Item(StoreItem),
}

/// A kill effect playing at the figure.
#[derive(Clone)]
pub struct Kill {
    pub id: String,
    pub settings: Rc<dyn Fn() -> fx_colors::Settings>,
    /// the next play has its sound
    pub sound: Rc<Cell<bool>>,
}

/// What the figure wears.
#[derive(Clone, Default)]
pub struct Look {
    pub cloak: Option<Cloak>,
    pub wings: Option<String>,
    pub motion: Option<Motion>,
    pub aura: Option<String>,
    /// colours and so on of the aura, else the saved ones
    pub aura_settings: Option<fx_colors::Settings>,
    pub shield: Option<String>,
    /// hand and foot effects (id, colour)
    pub limbs: Vec<(String, i32)>,
    /// another skin than the account's: (png, slim)
    pub skin: Option<(Vec<u8>, bool)>,
    /// None = the pet you have out, Some(None) = no pet
    pub pet: Option<Option<String>>,
    pub emote: Option<String>,
    pub kill: Option<Kill>,
    /// the back is what matters: the camera goes round
    pub back: bool,
}

impl Look {
    /// What you have equipped.
    pub fn equipped() -> Look {
        let env = app().env.clone();
        let cloak = cape_library::equipped_cape_id(&env).and_then(|id| cape_library::list_all(&env).into_iter().find(|c| c.id == id));
        Look {
            cloak: cloak.map(Cloak::Library),
            wings: wings::equipped(&env).filter(|w| wings::by_id(&env, w).is_some()),
            aura: auras::equipped(&env).filter(|a| auras::by_id(&env, a).is_some()),
            shield: shields::equipped(&env),
            limbs: crate::screens::locker::view::worn_limb_fx(&env),
            ..Look::default()
        }
    }
}

struct Built {
    key: String,
    node: NodeId,
    wings: Option<Wings3D>,
}

#[derive(Default)]
struct State {
    /// the last few viewers, so going back to a look is instant
    built: Vec<Built>,
    /// which `wear` call is the newest one
    wanted: u64,
    wings: Option<Wings3D>,
    /// page and side the camera was last turned for
    turned: Option<(Kind, bool)>,
    kind: Option<Kind>,
    kill: Option<NodeId>,
    /// the viewer on show
    node: Option<NodeId>,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
    static AURA: Live = Rc::new(Cell::new(fx_colors::Settings::default()));
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

/// Whether there is a place to stand in; without one the pages keep their boxed previews.
pub fn world() -> bool {
    app().shell().place.has_place()
}

/// The settings the figure's aura reads: a slider writes here.
pub fn aura_live() -> Live {
    AURA.with(Clone::clone)
}

/// The wings on the figure, once built.
pub fn wings() -> Option<Wings3D> {
    with(|s| s.wings.clone())
}

/// The session's skin, or the one a screenshot tour brings.
pub fn signed_in() -> bool {
    app().session().is_some() || home_player::tour_skin().is_some()
}

/// The middle of a page: `(the stage, where the figure's viewer goes)`.
pub fn new(ui: &mut Ui, kind: Kind) -> (NodeId, NodeId) {
    with(|s| s.kind = Some(kind));
    cast::set_staged(true);
    let holder = ui.stack(&[]);
    ui.set_min_size(holder, 0.0, 0.0);
    let stage = ui.stack(&[holder]);
    ui.set_min_width(stage, 0.0);
    ui.set_min_height(stage, 0.0);
    ui.set_hgrow(stage, Priority::Always);
    ui.set_pick_on_bounds(stage, true);
    let last = Rc::new(Cell::new((0.0, 0.0)));
    let from = last.clone();
    ui.on_mouse_pressed(stage, move |ui, e| {
        from.set((e.scene_x, e.scene_y));
        for child in ui.children(holder) {
            if let Some(idle) = skin3d::IdleControl::of(ui, child) {
                idle.press();
            }
        }
    });
    ui.on_mouse_dragged(stage, move |ui, e| {
        let (x, y) = last.replace((e.scene_x, e.scene_y));
        app().shell().place.orbit_by(ui, e.scene_x - x, e.scene_y - y);
    });
    ui.listen(stage, Prop::Width, move |ui, s| {
        ui.run_later(move |ui| frame(ui, s, kind));
    });
    widgets::later(ui, 30.0, move |ui| frame(ui, stage, kind));
    (stage, holder)
}

/// The camera that puts you in the middle of `stage`.
fn frame(ui: &mut Ui, stage: NodeId, kind: Kind) {
    if with(|s| s.kind) != Some(kind) || !ui.exists(stage) || ui.window_of(stage).is_none() {
        return;
    }
    let place = app().shell().place.clone();
    let (w, h) = (ui.width(place.node), ui.height(place.node));
    let width = ui.width(stage);
    if w < 2.0 || h < 2.0 || width < 2.0 {
        return;
    }
    let middle = ui.local_to_scene(stage, width / 2.0, 0.0).x - ui.local_to_scene(place.node, 0.0, 0.0).x;
    let (far, eye, to) = kind.camera();
    let aside = -((2.0 * middle / w - 1.0) as f32) * far * 21f32.to_radians().tan() * (w / h) as f32;
    place.set_shot(ui, Shot { eye: [aside + 0.18, -far, eye], to: [aside, 0.0, to], fov: 42.0 });
}

/// A page whose panel stands on the right (Settings, Friends): you move over into what it leaves free, instead of
/// standing behind it. Home, and pages over the whole width, keep the first view.
pub fn beside(ui: &mut Ui, panel: Option<NodeId>) {
    widgets::later(ui, 30.0, move |ui| {
        if with(|s| s.kind).is_some() {
            return;
        }
        let place = app().shell().place.clone();
        let (w, h) = (ui.width(place.node), ui.height(place.node));
        // the page's own panel sits somewhere inside: tall, not too wide, against the right edge
        let edge = ui.local_to_scene(place.node, 0.0, 0.0).x;
        let mut open: Vec<NodeId> = panel.filter(|p| ui.exists(*p) && ui.window_of(*p).is_some()).into_iter().collect();
        let mut left = None;
        let mut at = 0;
        while at < open.len() && left.is_none() && w > 2.0 && h > 2.0 {
            let node = open[at];
            at += 1;
            if !ui.is_visible(node) {
                continue;
            }
            let (x, width) = (ui.local_to_scene(node, 0.0, 0.0).x - edge, ui.width(node));
            if x > w * 0.3 && x + width > w * 0.9 && width > 280.0 && ui.height(node) > h * 0.5 {
                left = Some(x);
            }
            open.extend(ui.children(node));
        }
        let shot = left.map_or(HOME, |left| {
            let (far, eye, to) = (-HOME.eye[1], HOME.eye[2], HOME.to[2]);
            let aside = -((left / w - 1.0) as f32) * far * 21f32.to_radians().tan() * (w / h) as f32;
            Shot { eye: [aside + 0.18, -far, eye], to: [aside, 0.0, to], fov: 42.0 }
        });
        place.set_shot(ui, shot);
    });
}

/// Another page took over: the camera goes home.
pub fn leave(ui: &mut Ui) {
    if with(|s| s.kind.take()).is_none() {
        return;
    }
    with(|s| {
        s.turned = None;
        s.kill = None;
        s.wanted += 1;
    });
    cast::try_pet(None);
    cast::set_staged(false);
    velo_core::data::wear::clear_preview();
    let place = app().shell().place.clone();
    place.set_shot(ui, HOME);
    place.set_orbit(ui, 0.0, 0.0);
}

/// Dresses the figure on `holder`; `tag` floats above its head.
pub fn wear(ui: &mut Ui, holder: NodeId, tag: Option<NodeId>, look: Look) {
    let wanted = with(|s| {
        s.wanted += 1;
        s.wanted
    });
    cast::try_pet(look.pet.clone());
    let turn = with(|s| {
        let now = s.kind.map(|k| (k, look.back));
        (std::mem::replace(&mut s.turned, now) != now).then_some(look.back)
    });
    if let Some(back) = turn {
        app().shell().place.set_orbit(ui, if back { 2.7 } else { 0.0 }, 0.0);
    }
    AURA.with(|live| {
        if let Some(id) = &look.aura {
            live.set(look.aura_settings.unwrap_or_else(|| auras::settings(&app().env, id)));
        }
    });
    kill(ui, holder, look.kill.clone());
    if !signed_in() {
        return;
    }
    let current = move || with(|s| s.wanted == wanted);
    let own = look.skin.clone();
    let go = move |ui: &mut Ui, png: Vec<u8>, slim: bool| {
        if !ui.exists(holder) || !current() {
            return;
        }
        let mut hash = std::collections::hash_map::DefaultHasher::new();
        png.hash(&mut hash);
        let cloak = match &look.cloak {
            Some(Cloak::Library(c)) => format!("lib:{}:{}", c.id, cosmetic_ui::version(c)),
            Some(Cloak::Item(i)) => format!("item:{}", i.id),
            None => String::new(),
        };
        let key = format!("{}:{slim}:{cloak}:{:?}:{:?}:{:?}:{:?}", hash.finish(), look.wings, look.aura, look.shield, look.limbs);
        let cached = with(|s| s.built.iter().find(|b| b.key == key).map(|b| (b.node, b.wings.clone())));
        if let Some((node, wings)) = cached.filter(|c| ui.exists(c.0)) {
            with(|s| s.wings = wings);
            put(ui, holder, tag, node, &look);
            return;
        }
        build(ui, png, slim, key, holder, tag, look.clone(), wanted);
    };
    let tour = home_player::tour_skin();
    match own.or_else(|| tour.map(|t| (t.png_bytes, t.slim))) {
        Some((png, slim)) => go(ui, png, slim),
        None => cosmetic_ui::skin(ui, app().session(), move |ui, data| {
            if let Some(data) = data {
                go(ui, data.png_bytes, data.slim);
            }
        }),
    }
}

#[derive(Default)]
struct Parts {
    frames: Option<Option<cosmetic_ui::Frames>>,
    wings: bool,
}

#[allow(clippy::too_many_arguments)]
fn build(ui: &mut Ui, png: Vec<u8>, slim: bool, key: String, holder: NodeId, tag: Option<NodeId>, look: Look, wanted: u64) {
    let env = app().env.clone();
    let parts: Rc<RefCell<Parts>> = Rc::new(RefCell::new(Parts { frames: None, wings: look.wings.is_none() }));
    let ready: Rc<dyn Fn(&mut Ui)> = {
        let (parts, look) = (parts.clone(), look.clone());
        Rc::new(move |ui| {
            let frames = {
                let p = parts.borrow();
                match (&p.frames, p.wings) {
                    (Some(f), true) => f.clone(),
                    _ => return,
                }
            };
            if !ui.exists(holder) || with(|s| s.wanted != wanted) {
                return;
            }
            let env = app().env.clone();
            let made: Rc<RefCell<Option<Wings3D>>> = Rc::default();
            let decorate = look.wings.clone().map(|id| -> skin3d::Decorate {
                let (env, made) = (env.clone(), made.clone());
                Box::new(move |ui, view, model| {
                    let w = Wings3D::new(ui, &env, view, model);
                    w.settings(Some(wings::settings(&env, &id)));
                    w.show(ui, Some(&id));
                    *made.borrow_mut() = Some(w);
                })
            });
            let cape = frames.as_ref().filter(|f| !f.is_empty()).map(|f| f.as_slice());
            let Some(node) = skin3d::create_idle_viewer(ui, &png, slim, cape, decorate) else { return };
            ui.set_min_size(node, 0.0, 0.0);
            if let Some(id) = look.aura.clone() {
                let live = aura_live();
                aura_fx::attach(ui, &env, node, move || aura_fx::Shown { id: Some(id.clone()), settings: live.get() });
            }
            if !look.limbs.is_empty() {
                let limbs = look.limbs.clone();
                aura_fx::attach_limbs(ui, &env, node, slim, move || limbs.clone());
            }
            if let Some(kind) = look.shield.as_deref().and_then(|id| shields::by_id(&env, id)) {
                hold_shield(ui, node, &kind);
            }
            let made = made.borrow().clone();
            let dropped = with(|s| {
                s.wings = made.clone();
                s.built.retain(|b| b.key != key);
                s.built.push(Built { key: key.clone(), node, wings: made });
                (s.built.len() > 3).then(|| s.built.remove(0).node)
            });
            put(ui, holder, tag, node, &look);
            if let Some(old) = dropped.filter(|o| ui.exists(*o) && ui.parent(*o).is_none()) {
                ui.dispose(old);
            }
        })
    };
    if let Some(id) = look.wings.clone() {
        let (parts, ready, env) = (parts.clone(), ready.clone(), env.clone());
        widgets::art_task(ui, move || velo_ui::wings3d::prewarm(&env, &id), move |ui, ()| {
            parts.borrow_mut().wings = true;
            ready(ui);
        });
    }
    let got = {
        let (parts, ready) = (parts.clone(), ready.clone());
        move |ui: &mut Ui, frames: Option<cosmetic_ui::Frames>| {
            parts.borrow_mut().frames = Some(frames);
            ready(ui);
        }
    };
    match &look.cloak {
        Some(Cloak::Library(cape)) => cosmetic_ui::viewer_frames_async(ui, cape, move |ui, f| got(ui, Some(f))),
        Some(Cloak::Item(item)) => cosmetic_ui::item_viewer_frames_async(ui, item, move |ui, f| got(ui, Some(f))),
        None => got(ui, None),
    }
}

pub fn hold_shield(ui: &mut Ui, viewer: NodeId, kind: &shields::ShieldType) {
    let Some(model) = kind.model.clone() else { return };
    let env = app().env.clone();
    let (texture, glow) = (kind.file("texture"), kind.file("glow"));
    widgets::background(
        ui,
        move || {
            let texture = wings::file_or_preview(&env, texture.as_deref())?;
            let glow = glow.and_then(|sha| wings::file_or_preview(&env, Some(&sha)));
            velo_ui::shield3d::load(&model, &texture, glow.as_deref())
        },
        move |ui, art| {
            if let Some(art) = art.filter(|_| ui.exists(viewer)) {
                velo_ui::shield3d::hold(ui, viewer, art);
            }
        },
    );
}

/// The pose of the figure on show and of its wings (the Locker's pose buttons).
pub fn set_motion(ui: &mut Ui, motion: Motion) {
    if let Some(figure) = with(|s| s.node).filter(|n| ui.exists(*n)).and_then(|n| IdleControl::of(ui, n)) {
        figure.motion(motion);
    }
    if let Some(wings) = wings() {
        wings.motion(motion);
    }
}

/// Puts the viewer on the stage and into the place.
fn put(ui: &mut Ui, holder: NodeId, tag: Option<NodeId>, node: NodeId, look: &Look) {
    if ui.parent(node) != Some(holder) {
        if let Some(parent) = ui.parent(node) {
            ui.remove(parent, node);
        }
        for child in ui.children(holder) {
            ui.remove(holder, child);
        }
        ui.add(holder, node);
    }
    cast::join(ui, node, 0, tag);
    with(|s| s.node = Some(node));
    // no pose asked for (the Store): standing again, also a viewer kept from the Locker
    set_motion(ui, look.motion.unwrap_or(Motion::Idle));
    if let Some(id) = &look.emote {
        emote_wheel::play(ui, node, id);
    }
}

/// The emote again.
pub fn play_emote(ui: &mut Ui, holder: NodeId, id: &str) {
    for child in ui.children(holder) {
        emote_wheel::play(ui, child, id);
    }
}

/// Starts the kill effect over.
pub fn replay_kill(ui: &mut Ui) {
    if let Some(card) = with(|s| s.kill).filter(|c| ui.exists(*c)) {
        aura_fx::restart_kill_fx(ui, card);
    }
}

/// The kill effect over the figure, following the camera.
fn kill(ui: &mut Ui, holder: NodeId, kill: Option<Kill>) {
    let Some(stage) = ui.parent(holder) else { return };
    if let Some(old) = with(|s| s.kill.take()).filter(|c| ui.exists(*c)) {
        if let Some(parent) = ui.parent(old) {
            ui.remove(parent, old);
        }
        ui.dispose(old);
    }
    let Some(kill) = kill else { return };
    let Some(kind) = velo_ui::effects::killfx::kind(&kill.id) else { return };
    let env = app().env.clone();
    let settings = kill.settings.clone();
    let (id, sound) = (kill.id.clone(), kill.sound.clone());
    // the card is made for a figure 420 px high and scaled to the one on screen
    const TALL: f64 = 420.0;
    let on_start = move |_: &mut Ui| {
        if sound.replace(false) {
            kill_fx_sound::play(&id);
        }
    };
    let (card, (width, height, feet)) = aura_fx::kill_fx_over(ui, &env, kind, move || settings(), TALL, on_start, |_| kill_fx_sound::stop());
    ui.set_managed(card, false);
    ui.resize(card, width, height);
    ui.set_opacity(card, 0.0);
    ui.add(stage, card);
    with(|s| s.kill = Some(card));
    let place = app().shell().place.clone();
    let follow = ui.timeline(vec![KeyFrame::new(33.0, vec![]).with_action(move |ui| {
        if !ui.exists(card) {
            return;
        }
        let (r, f, y) = cast::player_spot(&place);
        let (Some(feet_at), Some(head)) = (place.project(ui, r, f, y), place.project(ui, r, f, y + 1.875)) else { return };
        let k = (feet_at.1 - head.1).abs() / TALL;
        let at = ui.local_to_scene(place.node, feet_at.0, feet_at.1);
        let origin = ui.local_to_scene(stage, 0.0, 0.0);
        ui.set_scale(card, k);
        // scaled about its middle
        ui.set_translate_x(card, at.x - origin.x - width / 2.0);
        ui.set_translate_y(card, at.y - origin.y - height / 2.0 - (feet - height / 2.0) * k);
        ui.set_opacity(card, 1.0);
    })]);
    ui.set_cycle_count(follow, INDEFINITE);
    ui.listen(card, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            ui.play(follow);
        } else {
            ui.stop_animation(follow);
        }
    });
    ui.play(follow);
}

/// Your name over your head, as others see it.
pub fn tag(ui: &mut Ui, stage: NodeId) -> Option<NodeId> {
    let name = app().session().map(|s| s.username).or_else(home_player::tour_name)?;
    let tag = name_preview::name_tag(ui, &name, app().net.store.is_plus_cached());
    ui.set_child_alignment(tag, Pos::TopCenter);
    ui.set_margin(tag, (64.0, 0.0, 0.0, 0.0));
    ui.add(stage, tag);
    Some(tag)
}
