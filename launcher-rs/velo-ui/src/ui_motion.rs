//! Port of `ui/UiMotion`: buttons ease up on hover and dip on press, pages and their panels fade and rise in.
//! Opt out per node with the `no-motion` style class.

use std::collections::HashSet;
use std::rc::Rc;

use crate::anim::{AnimationId, Interpolator, EASE_OUT_VELO};
use crate::event::{Event, EventType};
use crate::node::{Kind, NodeId};
use crate::ui::{Ui, WindowId};

pub const EASE_OUT: Interpolator = EASE_OUT_VELO;

/// Ease-out that overshoots a little and settles - for things that pop in.
pub fn back_out() -> Interpolator {
    back(1.70158)
}

/// A softer overshoot, for things that slide.
pub fn back_out_soft() -> Interpolator {
    back(0.9)
}

fn back(s: f64) -> Interpolator {
    Interpolator::Curve(Rc::new(move |t| {
        let u = t - 1.0;
        1.0 + u * u * ((s + 1.0) * u + s)
    }))
}

const KEY: &str = "velo.motion";

/// `install(scene)`: the scene-wide hover and press motion.
pub fn install(ui: &mut Ui, win: WindowId) {
    let root = ui.window_root(win);
    ui.add_event_filter(root, EventType::MouseEnteredTarget, |ui, e: &Event| {
        if motion_target(ui, e.target) == Some(e.target) {
            let s = hover_scale(ui, e.target);
            scale_to(ui, e.target, s, 140.0);
        }
    });
    ui.add_event_filter(root, EventType::MouseExitedTarget, |ui, e| {
        if motion_target(ui, e.target) == Some(e.target) {
            scale_to(ui, e.target, 1.0, 180.0);
        }
    });
    ui.add_event_filter(root, EventType::MousePressed, |ui, e| {
        if let Some(t) = motion_target(ui, e.target).filter(|t| !ui.is_disabled(*t)) {
            scale_to(ui, t, 0.955, 70.0);
        }
    });
    ui.add_event_filter(root, EventType::MouseReleased, |ui, e| {
        if let Some(t) = motion_target(ui, e.target) {
            let s = if ui.is_hover(t) { hover_scale(ui, t) } else { 1.0 };
            scale_to(ui, t, s, 160.0);
        }
    });
}

/// Small elements lift a bit more than wide ones, so the motion reads the same everywhere.
fn hover_scale(ui: &Ui, node: NodeId) -> f64 {
    let width = ui.layout_bounds(node).w;
    if ui.has_class(node, "motion-card") {
        return 1.012;
    }
    if width > 260.0 {
        1.012
    } else if width > 120.0 {
        1.025
    } else {
        1.05
    }
}

/// `ButtonBase` or `ComboBoxBase`
fn is_button_like(ui: &Ui, n: NodeId) -> bool {
    match ui.get(n).map(|x| &x.kind) {
        Some(Kind::Labeled(l)) => l.kind != crate::node::LabeledKind::Label && l.kind != crate::node::LabeledKind::Cell,
        Some(Kind::Combo(_)) | Some(Kind::Menu(_)) => true,
        _ => ui.has_property(n, crate::pickers::COMBO_BASE),
    }
}

fn motion_target(ui: &Ui, target: NodeId) -> Option<NodeId> {
    let mut at = Some(target);
    while let Some(n) = at {
        if matches!(ui.get(n)?.kind, Kind::ScrollBar(_)) || ui.has_class(n, "no-motion") {
            return None;
        }
        if is_button_like(ui, n) || ui.has_class(n, "motion-card") {
            return (!ui.is_disabled(n)).then_some(n);
        }
        at = ui.parent(n);
    }
    None
}

fn scale_to(ui: &mut Ui, node: NodeId, scale: f64, millis: f64) {
    if let Some(running) = ui.property::<AnimationId>(node, KEY) {
        ui.dispose_animation(*running);
    }
    let t = ui.scale_transition(millis, node, (None, None), (Some(scale), Some(scale)));
    ui.set_interpolator(t, EASE_OUT);
    ui.put_property(node, KEY, t);
    ui.set_on_finished(t, move |ui| {
        ui.remove_property(node, KEY);
        ui.dispose_animation(t);
    });
    ui.play(t);
}

/// Panel-like pieces of a page that get the staggered entrance.
const STAGGERED: &[&str] = &[
    "card", "card-2", "server-card", "friend-group", "partner-card", "aside-card", "store-cat", "tile", "locker-cell", "locker-cell-worn",
    "mod-table", "settings-card", "search-card", "news-card", "update-point", "skeleton-card", "locker-slot", "locker-slot-active",
    "profile-banner", "dashed-tile", "srv-row", "mod-row", "mod-card", "v-clip-tile", "v-card", "st-row",
];

/// Panels and the pieces inside them that take part in the entrance cascade.
const PANELS: &[&str] = &[
    "glass-on", "home-card", "profile-card", "glass-panel", "profile-section-panel", "home-play-card", "locker-kinds", "locker-catalog",
    "profile-rail", "rewards-strip", "badge-card", "page-title", "panel-title", "home-greet-name", "home-greet-over", "stagger",
];

/// A node property the 3D views set: nothing holding one is faded (as in Java with `SubScene`).
pub const HOLDS_3D: &str = "velo.3d";

/// After a page switch its panels slide up a little and fade in one after another.
pub fn stagger(ui: &mut Ui, page: NodeId) {
    ui.after_first_frame(move |ui| cascade(ui, page));
}

fn is_control(ui: &Ui, n: NodeId) -> bool {
    matches!(
        ui.get(n).map(|x| &x.kind),
        Some(
            Kind::Labeled(_)
                | Kind::Scroll(_)
                | Kind::ScrollBar(_)
                | Kind::Slider(_)
                | Kind::Progress(_)
                | Kind::TextInput(_)
                | Kind::Combo(_)
                | Kind::Menu(_)
                | Kind::List(_)
                | Kind::Tabs(_)
                | Kind::Titled(_)
        )
    )
}

fn is_parent(ui: &Ui, n: NodeId) -> bool {
    !matches!(ui.get(n).map(|x| &x.kind), None | Some(Kind::Image(_) | Kind::Shape(_) | Kind::Text(_) | Kind::Canvas(_) | Kind::Frost(_)))
}

fn cascade(ui: &mut Ui, page: NodeId) {
    let Some(win) = ui.window_of(page) else { return };
    let mut found = Vec::new();
    collect(ui, page, &mut found);
    for panel in found.clone() {
        if is_parent(ui, panel) && !is_control(ui, panel) {
            collect_items(ui, panel, &mut found, 0);
        }
    }
    let bottom = ui.window_size(win).1;
    let mut shown: Vec<(f64, NodeId)> = Vec::new();
    let mut seen = HashSet::new();
    for node in found {
        if !seen.insert(node) || !ui.is_visible(node) || holds_3d(ui, node, 0) {
            continue;
        }
        let b = ui.bounds_in_scene(node);
        if b.y > bottom || b.h <= 0.0 {
            continue;
        }
        shown.push((b.y * 4.0 + b.x / 400.0, node));
    }
    shown.sort_by(|a, b| a.0.total_cmp(&b.0));
    for (i, (_, node)) in shown.into_iter().take(80).enumerate() {
        let from_y = if is_parent(ui, node) && !is_control(ui, node) { 28.0 } else { 16.0 };
        ui.set_opacity(node, 0.0);
        ui.set_translate_y(node, from_y);
        ui.set_scale(node, 0.985);
        let fade = ui.fade(260.0, node, None, Some(1.0));
        let rise = ui.translate(380.0, node, (None, None), (None, Some(0.0)));
        ui.set_interpolator(rise, EASE_OUT);
        let settle = ui.scale_transition(380.0, node, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(settle, EASE_OUT);
        let all = ui.parallel(vec![fade, rise, settle]);
        ui.set_delay(all, (40.0 + i as f64 * 34.0).min(900.0));
        play_once(ui, all, vec![fade, rise, settle]);
    }
}

/// Plays a fire-and-forget animation and frees it afterwards.
fn play_once(ui: &mut Ui, all: AnimationId, parts: Vec<AnimationId>) {
    ui.set_on_finished(all, move |ui| {
        for p in &parts {
            ui.dispose_animation(*p);
        }
        ui.dispose_animation(all);
    });
    ui.play(all);
}

/// Inside a panel: the pieces of the first list-like container (rows, tiles, chips), else its own children.
fn collect_items(ui: &Ui, parent: NodeId, out: &mut Vec<NodeId>, depth: u32) {
    if depth > 4 {
        return;
    }
    let glass = ui.has_class(parent, "glass-on");
    let children: Vec<NodeId> = ui
        .children(parent)
        .into_iter()
        .filter(|c| ui.is_managed(*c) && ui.is_visible(*c) && !(matches!(ui.get(*c).map(|x| &x.kind), Some(Kind::Image(_))) && depth == 0 && glass))
        .collect();
    if children.len() >= 3 && depth > 0 {
        out.extend(children);
        return;
    }
    for child in children {
        if depth == 0 {
            out.push(child);
        }
        if is_parent(ui, child) && !is_control(ui, child) {
            collect_items(ui, child, out, depth + 1);
        }
    }
}

fn collect(ui: &Ui, node: NodeId, out: &mut Vec<NodeId>) {
    if out.len() >= 60 || ui.has_property(node, HOLDS_3D) {
        return;
    }
    let matched = ui.classes(node).iter().any(|c| STAGGERED.contains(&c.as_str()) || PANELS.contains(&c.as_str()));
    if matched && !ui.has_class(node, "run-card") && !holds_3d(ui, node, 0) && ui.is_visible(node) && ui.opacity(node) > 0.99 {
        out.push(node);
        return;
    }
    for child in ui.children(node) {
        collect(ui, child, out);
    }
}

fn holds_3d(ui: &Ui, node: NodeId, depth: u32) -> bool {
    if ui.has_property(node, HOLDS_3D) {
        return true;
    }
    depth <= 12 && ui.children(node).into_iter().any(|c| holds_3d(ui, c, depth + 1))
}

/// Page change: the new page slides in from the side its place in the bottom row is on (1 = from the right, -1 = left).
pub fn enter_from(ui: &mut Ui, node: NodeId, direction: i32) {
    if direction == 0 {
        enter(ui, node);
        return;
    }
    ui.set_opacity(node, 0.0);
    ui.set_translate_x(node, 64.0 * direction as f64);
    ui.set_translate_y(node, 0.0);
    ui.set_scale(node, 0.992);
    let fade = ui.fade(220.0, node, None, Some(1.0));
    let slide = ui.translate(380.0, node, (None, None), (Some(0.0), None));
    ui.set_interpolator(slide, EASE_OUT);
    let settle = ui.scale_transition(300.0, node, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(settle, EASE_OUT);
    let all = ui.parallel(vec![fade, slide, settle]);
    ui.after_first_frame(move |ui| play_once(ui, all, vec![fade, slide, settle]));
}

pub fn enter(ui: &mut Ui, node: NodeId) {
    ui.set_opacity(node, 0.0);
    ui.set_translate_y(node, 10.0);
    let fade = ui.fade(200.0, node, None, Some(1.0));
    let rise = ui.translate(260.0, node, (None, None), (None, Some(0.0)));
    ui.set_interpolator(rise, EASE_OUT);
    let all = ui.parallel(vec![fade, rise]);
    ui.after_first_frame(move |ui| play_once(ui, all, vec![fade, rise]));
}

/// `stagger(parent, maxItems)`: each child of a list fades and rises slightly after the previous one.
pub fn stagger_children(ui: &mut Ui, parent: NodeId, max_items: usize) {
    for (index, child) in ui.content_children(parent).into_iter().take(max_items).enumerate() {
        stagger_child(ui, child, 25.0 * index as f64);
    }
}

/// One item of [`stagger_children`]: fades and rises in after `delay` ms (items built over several pulses come in at
/// the same moments as if they had all been there at once).
pub fn stagger_child(ui: &mut Ui, child: NodeId, delay: f64) {
    ui.set_opacity(child, 0.0);
    ui.set_translate_y(child, 8.0);
    let fade = ui.fade(180.0, child, None, Some(1.0));
    ui.set_delay(fade, delay.max(0.0));
    let rise = ui.translate(240.0, child, (None, None), (None, Some(0.0)));
    ui.set_delay(rise, delay.max(0.0));
    ui.set_interpolator(rise, EASE_OUT);
    let all = ui.parallel(vec![fade, rise]);
    play_once(ui, all, vec![fade, rise]);
}
