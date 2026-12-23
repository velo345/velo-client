//! The page and popover entrances (`UiMotion`). One door to the engine's functions: the headless gate turns them off,
//! as its pictures are taken long after they ended.

use crate::app::app;
use velo_ui::prelude::*;
use velo_ui::ui_motion::{self, ENTER_OPACITY};

/// Off in the headless gate (its pictures are taken long after the entrances ended); `-Dvelo.motion=true` keeps them
/// on there too, for the smoke run.
pub fn off() -> bool {
    app().tour && !velo_system::flags::get("velo.motion").is_some_and(|v| v == "true")
}

pub fn page(ui: &mut Ui, node: NodeId, direction: i32) {
    if off() {
        return;
    }
    // the whole page as one: pieces coming in one by one left panels empty or half faded
    ui_motion::enter_from(ui, node, direction);
}

pub fn popover(ui: &mut Ui, card: NodeId) {
    if off() {
        return;
    }
    ui_motion::enter(ui, card);
}

/// [slide_in] for a node that was only just built: it waits hidden until it has been painted once, so the
/// long first frame doesn't eat the move. `then` runs as the move starts.
pub fn slide_in_painted(ui: &mut Ui, node: NodeId, dx: f64, then: impl FnOnce(&mut Ui) + 'static) {
    if off() {
        then(ui);
        return;
    }
    ui.set_opacity(node, ENTER_OPACITY);
    ui.set_translate_x(node, dx);
    ui.after_first_frame(move |ui| {
        if ui.exists(node) {
            slide_in(ui, node, dx);
        }
        then(ui);
    });
}

/// What belongs to a picked in-page tab comes in from that tab's side (`direction` 1 = it is further right), all
/// pieces together.
pub fn swap(ui: &mut Ui, pieces: &[NodeId], direction: i32) {
    if off() {
        return;
    }
    let dx = 26.0 * f64::from(direction.signum());
    let pieces: Vec<NodeId> = pieces.iter().copied().filter(|n| ui.is_visible(*n)).collect();
    for &node in &pieces {
        ui.set_opacity(node, ENTER_OPACITY);
        ui.set_translate_x(node, dx);
    }
    // a freshly built list waits for its first painted frame, so that long frame doesn't eat the move
    ui.after_first_frame(move |ui| {
        for node in pieces {
            if !ui.exists(node) {
                continue;
            }
            let fade = ui.fade(150.0, node, Some(ENTER_OPACITY), Some(1.0));
            let slide = ui.translate(190.0, node, (Some(dx), None), (Some(0.0), None));
            ui.set_interpolator(slide, ui_motion::EASE_OUT);
            let all = ui.parallel(vec![fade, slide]);
            ui.set_on_finished(all, move |ui| {
                ui.dispose_animation(fade);
                ui.dispose_animation(slide);
                ui.dispose_animation(all);
            });
            ui.play(all);
        }
    });
}

/// Fades and slides `node` in from `dx` px to the side.
pub fn slide_in(ui: &mut Ui, node: NodeId, dx: f64) {
    if off() {
        return;
    }
    ui.set_opacity(node, ENTER_OPACITY);
    ui.set_translate_x(node, dx);
    let fade = ui.fade(240.0, node, Some(ENTER_OPACITY), Some(1.0));
    let slide = ui.translate(320.0, node, (Some(dx), None), (Some(0.0), None));
    ui.set_interpolator(slide, ui_motion::EASE_OUT);
    let all = ui.parallel(vec![fade, slide]);
    ui.set_on_finished(all, move |ui| {
        ui.dispose_animation(fade);
        ui.dispose_animation(slide);
    });
    ui.play(all);
}

/// The way out: fades and slides `node` towards `dx`, then runs `then`.
pub fn slide_out(ui: &mut Ui, node: NodeId, dx: f64, then: impl Fn(&mut Ui) + 'static) {
    if off() {
        then(ui);
        return;
    }
    let fade = ui.fade(170.0, node, None, Some(0.0));
    let slide = ui.translate(170.0, node, (None, None), (Some(dx), None));
    ui.set_interpolator(slide, velo_ui::anim::Interpolator::EaseIn);
    let all = ui.parallel(vec![fade, slide]);
    ui.set_on_finished(all, move |ui| {
        ui.dispose_animation(fade);
        ui.dispose_animation(slide);
        then(ui);
    });
    ui.play(all);
}

/// A tab change inside a page that was rebuilt for it: `old` (the last tab's body, moved on top of `new` in the same
/// stack) leaves to one side, then `new` comes in from the other, each as one piece. One after the other: two lists
/// half faded over each other read as a mess.
pub fn turn(ui: &mut Ui, old: Option<NodeId>, new: NodeId, direction: i32) {
    if off() {
        if let Some(old) = old {
            ui.dispose(old);
        }
        return;
    }
    let dx = 36.0 * f64::from(direction.signum());
    ui.set_opacity(new, 0.0);
    ui.set_translate_x(new, dx);
    let come = move |ui: &mut Ui| {
        if ui.exists(new) {
            slide_in(ui, new, dx);
        }
    };
    ui.after_first_frame(move |ui| {
        let Some(old) = old.filter(|o| ui.exists(*o)) else { return come(ui) };
        let fade = ui.fade(90.0, old, None, Some(0.0));
        let slide = ui.translate(90.0, old, (None, None), (Some(-dx), None));
        let all = ui.parallel(vec![fade, slide]);
        ui.set_on_finished(all, move |ui| {
            ui.dispose_animation(fade);
            ui.dispose_animation(slide);
            ui.dispose_animation(all);
            ui.dispose(old);
            come(ui);
        });
        ui.play(all);
    });
}

/// Plays `parts` together, once, and frees them afterwards.
pub fn once(ui: &mut Ui, parts: Vec<velo_ui::anim::AnimationId>) {
    let all = ui.parallel(parts.clone());
    ui.set_on_finished(all, move |ui| {
        for &p in &parts {
            ui.dispose_animation(p);
        }
        ui.dispose_animation(all);
    });
    ui.play(all);
}

/// The Store's and Locker's entrance: the panels marked `v-from-left`, `v-from-right` and `v-from-below` slide in from
/// those sides. The figure in the middle stays put (a 3D view can't be faded).
pub fn panels(ui: &mut Ui, page: NodeId) {
    if off() {
        return;
    }
    let mut open = vec![page];
    let mut found = Vec::new();
    while let Some(node) = open.pop() {
        let from = [("v-from-left", (-140.0, 0.0)), ("v-from-right", (140.0, 0.0)), ("v-from-below", (0.0, 90.0))].into_iter().find(|(class, _)| ui.has_class(node, class));
        match from {
            Some((_, by)) => found.push((node, by)),
            None => open.extend(ui.children(node)),
        }
    }
    for &(node, (dx, dy)) in &found {
        ui.set_opacity(node, 0.0); // the page being left is still on screen, so nothing is blank
        ui.set_translate_x(node, dx);
        ui.set_translate_y(node, dy);
    }
    // the first frame of a new page is a long one: the move starts once it is painted
    ui.after_first_frame(move |ui| {
        for (node, (dx, dy)) in found {
            if !ui.exists(node) {
                continue;
            }
            let fade = ui.fade(260.0, node, Some(0.0), Some(1.0));
            let slide = ui.translate(420.0, node, (Some(dx), Some(dy)), (Some(0.0), Some(0.0)));
            ui.set_interpolator(slide, ui_motion::EASE_OUT);
            once(ui, vec![fade, slide]);
        }
    });
}
