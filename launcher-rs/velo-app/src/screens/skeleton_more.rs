//! The rest of `ui/Skeleton` (`grid`, `detail`, `under`, `shimmer`, `player`); `Skeleton.list` and the breathing /
//! sheen live in `crate::skeleton`.

use crate::skeleton::{block, pulse};
use crate::widgets;
use velo_ui::prelude::*;
use velo_ui::render_gate;

/// `Skeleton.grid(count, w, h)`: cards of `w` x `h` in a wrapping grid (store, cosmetics, worlds...).
pub fn grid(ui: &mut Ui, count: usize, w: f64, h: f64) -> NodeId {
    let pane = ui.flow(14.0, 14.0, &[]);
    ui.set_padding(pane, (6.0, 2.0, 6.0, 2.0));
    for i in 0..count {
        let a = block(ui, w - 24.0, h - 66.0, 8.0);
        let b = block(ui, (w - 24.0) * if i % 2 == 0 { 0.7 } else { 0.5 }, 12.0, 6.0);
        let c = block(ui, (w - 24.0) * 0.35, 10.0, 5.0);
        let card = ui.vbox(8.0, &[a, b, c]);
        ui.set_padding(card, 12.0);
        widgets::fixed(ui, card, w, h);
        ui.add_class(card, "skeleton-card");
        ui.add(pane, card);
    }
    pulse(ui, pane)
}

/// `Skeleton.detail()`: a hero block and a few paragraphs.
pub fn detail(ui: &mut Ui) -> NodeId {
    let blocks = [(-1.0, 160.0, 12.0), (260.0, 22.0, 8.0), (-1.0, 12.0, 6.0), (-1.0, 12.0, 6.0), (420.0, 12.0, 6.0), (140.0, 34.0, 10.0)];
    let nodes: Vec<NodeId> = blocks.iter().map(|(w, h, r)| block(ui, *w, *h, *r)).collect();
    let boxed = ui.vbox(12.0, &nodes);
    ui.set_padding(boxed, (6.0, 2.0, 6.0, 2.0));
    pulse(ui, boxed)
}

/// `Skeleton.shimmer(w, h, radius)`: one breathing placeholder block (a tile's picture that is still being made).
pub fn shimmer(ui: &mut Ui, w: f64, h: f64, radius: f64) -> NodeId {
    let b = block(ui, w, h, radius);
    ui.add_class(b, "skeleton-under");
    ui.set_mouse_transparent(b, true);
    let breathe = ui.fade(900.0, b, Some(1.0), Some(0.55));
    ui.set_auto_reverse(breathe, true);
    ui.set_cycle_count(breathe, INDEFINITE);
    render_gate::gate(ui, breathe);
    ui.listen(b, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            ui.play(breathe);
        } else {
            ui.stop_animation(breathe);
        }
    });
    b
}

/// `Skeleton.under(view, w, h, radius)`: put it under the `ImageView` in the same StackPane; call [`finish`] when the
/// picture arrived (JavaFX watched the image's progress; here pictures are decoded before they are set).
pub fn under(ui: &mut Ui, view: NodeId, w: f64, h: f64, radius: f64) -> NodeId {
    let b = shimmer(ui, w, h, radius);
    if ui.image(view).is_some() {
        ui.set_visible(b, false);
    }
    b
}

/// The fade-out `Skeleton.under` runs once the picture has loaded (or failed).
pub fn finish(ui: &mut Ui, block: NodeId) {
    let out = ui.fade(220.0, block, None, Some(0.0));
    ui.set_on_finished(out, move |ui| ui.set_visible(block, false));
    ui.play(out);
}

/// `Skeleton.player()`: a player's outline (head over body) for a 3D preview that is still being built.
pub fn player(ui: &mut Ui) -> NodeId {
    let head = shimmer(ui, 64.0, 64.0, 14.0);
    let body = shimmer(ui, 96.0, 150.0, 18.0);
    let figure = ui.vbox(8.0, &[head, body]);
    ui.set_alignment(figure, Pos::Center);
    ui.set_mouse_transparent(figure, true);
    figure
}
