//! `ui/glass/EmoteWheel`: B on Home opens the same 8 slots as the game's wheel, each a little live preview of the
//! emote. Hold B, point (the direction from the centre is enough), let go to play it; a click on a segment plays it
//! too. B, Esc or a click outside closes it. Opens and closes with a soft scale.

use crate::app::app;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::data::emotes;
use velo_ui::glass::glass;
use velo_ui::prelude::*;
use velo_ui::skin3d::IdleControl;
use velo_ui::emote_figure;

const SIZE: f64 = 420.0;
const OUTER: f64 = 206.0;
const INNER: f64 = 86.0;
const GAP: f64 = 0.9;
const FIG: f64 = 72.0;

#[derive(Default)]
struct State {
    open: Option<NodeId>,
    /// The emote under the mouse while the wheel is held open (B down), and what plays it.
    hovered: Option<String>,
    player: Option<Rc<dyn Fn(&mut Ui, &str)>>,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

pub fn is_open() -> bool {
    with(|s| s.open.is_some())
}

/// Hold-to-pick, like in game: letting go of B plays what is pointed at (nothing = just closes).
pub fn release(ui: &mut Ui, layers: NodeId) {
    if !is_open() {
        return;
    }
    let (id, play) = with(|s| (s.hovered.clone(), s.player.clone()));
    close(ui, layers);
    if let (Some(id), Some(play)) = (id, play) {
        play(ui, &id);
    }
}

/// One ring segment between `a0` and `a1` degrees (0 = right, clockwise), centred in the disc.
fn segment(ui: &mut Ui, a0: f64, a1: f64) -> NodeId {
    let c = SIZE / 2.0;
    let (r0, r1) = (a0.to_radians(), a1.to_radians());
    let p = |r: f64, radius: f64| (c + r.cos() * radius, c + r.sin() * radius);
    let (a, b, d, e) = (p(r0, INNER), p(r0, OUTER), p(r1, OUTER), p(r1, INNER));
    let path = ui.svg_path(&format!(
        "M {} {} L {} {} A {OUTER} {OUTER} 0 0 1 {} {} L {} {} A {INNER} {INNER} 0 0 0 {} {} Z",
        a.0, a.1, b.0, b.1, d.0, d.1, e.0, e.1, a.0, a.1
    ));
    ui.set_pick_on_bounds(path, false);
    path
}

/// Opens the wheel over `layers` (or closes it when it's open). `play` gets the chosen emote's id.
pub fn toggle(ui: &mut Ui, layers: NodeId, play: Rc<dyn Fn(&mut Ui, &str)>) {
    if is_open() {
        return close(ui, layers);
    }
    with(|s| {
        s.hovered = None;
        s.player = Some(play.clone());
    });
    let env = app().env.clone();
    let root = ui.stack(&[]);
    ui.add_class(root, "emote-wheel-scrim");
    {
        let l = layers;
        ui.on_mouse_clicked(root, move |ui, e| {
            if e.target == root {
                close(ui, l);
            }
        });
    }
    // one frosted disc cut into 8 segments: each shows its emote moving, the hovered one lights up and its name sits
    // in the middle
    let wheel = ui.stack(&[]);
    widgets_fixed(ui, wheel, SIZE);
    ui.set_pick_on_bounds(wheel, false);
    ui.add_class(wheel, "emote-wheel-disc");
    let layer = ui.pane(&[]);
    widgets_fixed(ui, layer, SIZE);
    ui.set_pick_on_bounds(layer, false);
    let hub = ui.circle(INNER - 6.0);
    ui.edit_geometry(hub, |g| {
        if let Geometry::Circle { cx, cy, .. } = g {
            *cx = SIZE / 2.0;
            *cy = SIZE / 2.0;
        }
    });
    ui.add_class(hub, "emote-wheel-hub");
    ui.set_mouse_transparent(hub, true);
    ui.add(layer, hub);
    let name = ui.label("Emotes");
    ui.add_class(name, "emote-wheel-center");
    ui.set_max_width(name, INNER * 2.0 - 30.0);
    ui.set_text_overrun(name, Overrun::Ellipsis);
    let sub = ui.label("Point at one");
    ui.add_class(sub, "emote-wheel-sub");
    ui.set_max_width(sub, INNER * 2.0 - 30.0);
    ui.set_text_overrun(sub, Overrun::Ellipsis);
    ui.set_alignment(name, Pos::Center);
    ui.set_alignment(sub, Pos::Center);
    let centre = ui.vbox(2.0, &[name, sub]);
    ui.set_fill(centre, false);
    ui.set_alignment(centre, Pos::Center);
    ui.set_mouse_transparent(centre, true);

    let slots = emotes::SLOTS;
    let mut any = false;
    type Hook = Rc<dyn Fn(&mut Ui)>;
    let enters: Rc<RefCell<Vec<Hook>>> = Rc::default();
    let leaves: Rc<RefCell<Vec<Hook>>> = Rc::default();
    let lit = Rc::new(Cell::new(-1i32));
    for i in 0..slots {
        let id = emotes::slot(&env, i);
        let kind = id.as_deref().and_then(|id| emotes::by_id(&env, id));
        any |= kind.is_some();
        let mid = -90.0 + 360.0 * i as f64 / slots as f64;
        let seg = segment(ui, mid - 180.0 / slots as f64 + GAP, mid + 180.0 / slots as f64 - GAP);
        ui.add_class(seg, "emote-wheel-seg");
        ui.add(layer, seg);
        let rad = mid.to_radians();
        let (cx, cy) = (SIZE / 2.0 + rad.cos() * (INNER + OUTER) / 2.0, SIZE / 2.0 + rad.sin() * (INNER + OUTER) / 2.0);
        let figure = match &kind {
            None => {
                let plus = ui.label("+");
                ui.add_class(plus, "emote-wheel-empty");
                plus
            }
            Some(k) => emote_figure::create(ui, &env, k, FIG, FIG),
        };
        let holder = ui.stack(&[figure]);
        ui.set_mouse_transparent(holder, true);
        ui.set_pref_size(holder, FIG, FIG);
        ui.set_managed(holder, false);
        ui.resize_relocate(holder, cx - FIG / 2.0, cy - FIG / 2.0, FIG, FIG);
        ui.add(layer, holder);
        let label = kind.as_ref().map_or("Empty slot".to_string(), |k| k.name.clone());
        let hint = if kind.is_none() { "Equip emotes in Locker" } else { "Let go of B to play" };
        let playable = kind.is_some();
        let hovered_id = id.clone();
        let enter: Hook = Rc::new(move |ui| {
            ui.add_class(seg, "emote-wheel-seg-hover");
            ui.set_text(name, &label);
            ui.set_text(sub, hint);
            with(|s| s.hovered = if playable { hovered_id.clone() } else { None });
            ui.set_scale(holder, 1.12);
        });
        let own = id.clone();
        let leave: Hook = Rc::new(move |ui| {
            ui.remove_class(seg, "emote-wheel-seg-hover");
            ui.set_text(name, "Emotes");
            ui.set_text(sub, "Point at one");
            with(|s| {
                if own.is_some() && s.hovered == own {
                    s.hovered = None;
                }
            });
            ui.set_scale(holder, 1.0);
        });
        enters.borrow_mut().push(enter);
        leaves.borrow_mut().push(leave);
        {
            let (enters, leaves, lit) = (enters.clone(), leaves.clone(), lit.clone());
            ui.on_mouse_entered(seg, move |ui, _| {
                if lit.get() != i as i32 {
                    if lit.get() >= 0 {
                        let f = leaves.borrow()[lit.get() as usize].clone();
                        f(ui);
                    }
                    lit.set(i as i32);
                    let f = enters.borrow()[i].clone();
                    f(ui);
                }
            });
        }
        if let Some(id) = id.filter(|_| playable) {
            let (play, l) = (play.clone(), layers);
            ui.on_mouse_clicked(seg, move |ui, _| {
                close(ui, l);
                play(ui, &id);
            });
        }
    }
    if !any {
        ui.set_text(sub, "Get some in the Store");
    }
    // the direction is enough: wherever the mouse is - on the wheel or far off it - the segment in that direction from
    // the centre lights up, and letting go of B plays it; only right in the middle picks none
    {
        let (enters, leaves, lit) = (enters.clone(), leaves.clone(), lit.clone());
        ui.add_event_filter(root, EventType::MouseMoved, move |ui, e| {
            let b = ui.bounds_in_scene(wheel);
            let (dx, dy) = (e.scene_x - (b.x + b.w / 2.0), e.scene_y - (b.y + b.h / 2.0));
            let mut pick = -1i32;
            if dx * dx + dy * dy > 24.0 * 24.0 {
                let deg = dy.atan2(dx).to_degrees() + 90.0; // 0 = up, clockwise, like the slots
                pick = ((deg / (360.0 / slots as f64)).round() as i64).rem_euclid(slots as i64) as i32;
            }
            if pick != lit.get() {
                if lit.get() >= 0 {
                    let f = leaves.borrow()[lit.get() as usize].clone();
                    f(ui);
                }
                lit.set(pick);
                if pick >= 0 {
                    let f = enters.borrow()[pick as usize].clone();
                    f(ui);
                }
            }
        });
    }
    ui.add_all(wheel, &[layer, centre]);
    // real glass: the blurred backdrop behind the whole disc
    glass::install(ui, wheel, SIZE / 2.0);
    ui.add(root, wheel);
    ui.set_focus_traversable(root, true);
    {
        let l = layers;
        ui.on_key_pressed(root, move |ui, e| {
            if e.key == KeyCode::Escape {
                close(ui, l);
                e.consume();
            }
        });
    }
    ui.add(layers, root);
    with(|s| s.open = Some(root));
    ui.run_later(move |ui| {
        if ui.exists(root) {
            ui.request_focus(root);
        }
    });
    ui.set_opacity(root, 0.0);
    ui.set_scale(wheel, 0.86);
    let fade = ui.fade(180.0, root, None, Some(1.0));
    let grow = ui.scale_transition(260.0, wheel, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(grow, Interpolator::Spline(0.2, 0.9, 0.25, 1.0));
    let both = ui.parallel(vec![fade, grow]);
    ui.play(both);
}

fn widgets_fixed(ui: &mut Ui, node: NodeId, size: f64) {
    ui.set_min_size(node, size, size);
    ui.set_max_size(node, size, size);
}

pub fn close(ui: &mut Ui, layers: NodeId) {
    let root = with(|s| {
        s.hovered = None;
        s.open.take()
    });
    let _ = layers;
    let Some(root) = root else { return };
    ui.set_mouse_transparent(root, true);
    let fade = ui.fade(160.0, root, None, Some(0.0));
    ui.set_on_finished(fade, move |ui| {
        if ui.exists(root) {
            ui.dispose(root);
        }
    });
    ui.play(fade);
}

/// Plays emote `id` on a 3D player from `skin3d::create_idle_viewer` (nothing for other nodes).
pub fn play(ui: &mut Ui, player: NodeId, id: &str) {
    let env = app().env.clone();
    let Some(kind) = emotes::by_id(&env, id) else { return };
    if !ui.exists(player) || IdleControl::of(ui, player).is_none() {
        return;
    }
    let handle = std::sync::Mutex::new(ui.handle());
    emotes::load(&env, &kind, move |animation| {
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
            if let Some(control) = IdleControl::of(ui, player) {
                control.play_emote(animation);
            }
        });
    });
}
