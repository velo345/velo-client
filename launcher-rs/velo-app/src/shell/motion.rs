//! The page and popover entrances (`UiMotion`). One door to the engine's functions: the headless gate turns them off,
//! as its pictures are taken long after they ended.

use crate::app::app;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

/// Off in the headless gate (its pictures are taken long after the entrances ended); `-Dvelo.motion=true` keeps them
/// on there too, for the smoke run.
pub fn off() -> bool {
    app().tour && !velo_system::flags::get("velo.motion").is_some_and(|v| v == "true")
}

pub fn page(ui: &mut Ui, node: NodeId, direction: i32) {
    if off() {
        return;
    }
    ui_motion::enter_from(ui, node, direction);
    ui_motion::stagger(ui, node);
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
    ui.set_opacity(node, 0.0);
    ui.after_first_frame(move |ui| {
        if ui.exists(node) {
            slide_in(ui, node, dx);
        }
        then(ui);
    });
}

/// What belongs to a picked in-page tab comes in from that tab's side (`direction` 1 = it is further right), one piece
/// shortly after the other.
pub fn swap(ui: &mut Ui, pieces: &[NodeId], direction: i32) {
    if off() {
        return;
    }
    let dx = 26.0 * f64::from(direction.signum());
    let pieces: Vec<NodeId> = pieces.iter().copied().filter(|n| ui.is_visible(*n)).collect();
    for &node in &pieces {
        ui.set_opacity(node, 0.0);
        ui.set_translate_x(node, dx);
    }
    // a freshly built list waits for its first painted frame, so that long frame doesn't eat the move
    ui.after_first_frame(move |ui| {
        for (i, node) in pieces.into_iter().enumerate() {
            if !ui.exists(node) {
                continue;
            }
            let fade = ui.fade(150.0, node, Some(0.0), Some(1.0));
            let slide = ui.translate(190.0, node, (Some(dx), None), (Some(0.0), None));
            ui.set_interpolator(slide, ui_motion::EASE_OUT);
            let all = ui.parallel(vec![fade, slide]);
            ui.set_delay(all, (i as f64 * 18.0).min(90.0));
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
    ui.set_opacity(node, 0.0);
    ui.set_translate_x(node, dx);
    let fade = ui.fade(240.0, node, Some(0.0), Some(1.0));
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
