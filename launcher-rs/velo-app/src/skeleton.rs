//! `ui/Skeleton.list`: breathing placeholder rows with a sheen while something loads.

use crate::widgets;
use velo_ui::prelude::*;
use velo_ui::render_gate;

/// A rounded block.
pub(crate) fn block(ui: &mut Ui, w: f64, h: f64, radius: f64) -> NodeId {
    let r = widgets::region(ui, &["skeleton-block"]);
    ui.set_style(r, &format!("-fx-background-radius: {radius};"));
    ui.set_min_height(r, h);
    ui.set_pref_height(r, h);
    ui.set_max_height(r, h);
    ui.set_min_width(r, w);
    ui.set_pref_width(r, w);
    ui.set_max_width(r, w);
    r
}

fn lines(ui: &mut Ui, seed: usize) -> NodeId {
    let widths = [0.55, 0.42, 0.63, 0.48, 0.38, 0.58];
    let a = block(ui, 320.0 * widths[seed % widths.len()], 13.0, 6.0);
    let b = block(ui, 420.0 * widths[(seed + 3) % widths.len()], 10.0, 5.0);
    let lines = ui.vbox(7.0, &[a, b]);
    ui.set_alignment(lines, Pos::CenterLeft);
    lines
}

pub fn list(ui: &mut Ui, rows: usize) -> NodeId {
    let boxed = ui.vbox(10.0, &[]);
    ui.set_padding(boxed, (6.0, 2.0, 6.0, 2.0));
    for i in 0..rows {
        let head = block(ui, 40.0, 40.0, 10.0);
        let words = lines(ui, i);
        let grow = widgets::hspacer(ui);
        let end = block(ui, 78.0, 28.0, 8.0);
        let row = ui.hbox(12.0, &[head, words, grow, end]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.set_padding(row, (10.0, 12.0, 10.0, 12.0));
        ui.add_class(row, "skeleton-card");
        ui.add(boxed, row);
    }
    pulse(ui, boxed)
}

pub(crate) fn pulse(ui: &mut Ui, root: NodeId) -> NodeId {
    ui.set_mouse_transparent(root, true);
    let fade = ui.fade(1100.0, root, Some(1.0), Some(0.7));
    ui.set_auto_reverse(fade, true);
    ui.set_cycle_count(fade, INDEFINITE);
    render_gate::gate(ui, fade);
    let sheen = widgets::region(ui, &["skeleton-sheen"]);
    ui.set_managed(sheen, false);
    ui.set_mouse_transparent(sheen, true);
    let holder = ui.stack(&[root, sheen]);
    ui.set_mouse_transparent(holder, true);
    ui.set_alignment(holder, Pos::TopLeft);
    widgets::follow_clip(ui, holder, 0.0);
    let sweep = ui.translate(1500.0, sheen, (Some(-160.0), None), (Some(160.0), None));
    ui.set_interpolator(sweep, Interpolator::EaseBoth);
    ui.set_cycle_count(sweep, INDEFINITE);
    render_gate::gate(ui, sweep);
    let current = std::rc::Rc::new(std::cell::Cell::new(sweep));
    let size = move |ui: &mut Ui| {
        let w = (ui.width(holder) * 0.35).max(160.0);
        let h = ui.height(holder);
        ui.resize(sheen, w, h);
        // the sweep's ends depend on the width: a fresh transition for the new size
        ui.dispose_animation(current.get());
        let full = ui.width(holder);
        let next = ui.translate(1500.0, sheen, (Some(-w), None), (Some(full + w), None));
        ui.set_interpolator(next, Interpolator::EaseBoth);
        ui.set_cycle_count(next, INDEFINITE);
        render_gate::gate(ui, next);
        current.set(next);
        if ui.window_of(holder).is_some() {
            ui.play_from_start(next);
        }
    };
    ui.listen(holder, Prop::Width, move |ui, _| size(ui));
    ui.listen(holder, Prop::Scene, move |ui, h| {
        if ui.window_of(h).is_some() {
            ui.play(fade);
        } else {
            ui.stop_animation(fade);
        }
    });
    ui.run_later(move |ui| {
        if ui.exists(holder) {
            ui.play(fade);
        }
    });
    holder
}
