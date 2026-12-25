//! `ui/glass/PlayerEntrance`: Home's player arriving - a light ring opens on the ground, pixel sparks rise from the
//! feet, the player grows up out of it, then the name tag drops in. Everything extra is removed again when it's done.

use crate::widgets;
use velo_ui::prelude::*;
use velo_ui::skin3d::IdleControl;

/// Spark jitter (Java's `new Random()`: unseeded, so any generator will do).
struct Jitter(u64);

impl Jitter {
    fn new() -> Jitter {
        Jitter(std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(7, |d| d.as_nanos() as u64))
    }

    fn next(&mut self) -> f64 {
        self.0 = self.0.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        ((z ^ (z >> 31)) >> 11) as f64 / (1u64 << 53) as f64
    }
}

pub fn play(ui: &mut Ui, stage: NodeId, player: NodeId, tag: Option<NodeId>) {
    ui.set_opacity(player, 0.0);
    ui.set_scale(player, 0.82);
    ui.set_translate_y(player, 46.0);

    let glow = widgets::region(ui, &["spawn-glow"]);
    ui.set_mouse_transparent(glow, true);
    ui.set_max_size(glow, 320.0, 120.0);
    ui.set_child_alignment(glow, Pos::BottomCenter);
    ui.set_opacity(glow, 0.0);
    let ring = widgets::region(ui, &["spawn-ring"]);
    ui.set_mouse_transparent(ring, true);
    ui.set_max_size(ring, 260.0, 52.0);
    ui.set_child_alignment(ring, Pos::BottomCenter);
    ui.set_scale(ring, 0.15);
    let sparks = ui.pane(&[]);
    ui.set_mouse_transparent(sparks, true);
    ui.set_pick_on_bounds(sparks, false);
    ui.insert(stage, 0, glow);
    ui.insert(stage, 1, ring);
    ui.add(stage, sparks);

    let spline = Interpolator::Spline(0.2, 0.8, 0.3, 1.0);
    let ring_open = ui.timeline(vec![
        KeyFrame::new(0.0, vec![KeyValue::new(Target::Opacity(ring), 1.0)]),
        KeyFrame::new(
            900.0,
            vec![
                KeyValue::eased(Target::ScaleX(ring), 1.7, spline.clone()),
                KeyValue::eased(Target::ScaleY(ring), 1.7, spline),
                KeyValue::eased(Target::Opacity(ring), 0.0, Interpolator::EaseIn),
            ],
        ),
    ]);
    let glow_pulse = ui.timeline(vec![
        KeyFrame::new(150.0, vec![KeyValue::eased(Target::Opacity(glow), 1.0, Interpolator::EaseOut)]),
        KeyFrame::new(1300.0, vec![KeyValue::eased(Target::Opacity(glow), 0.0, Interpolator::EaseIn)]),
    ]);

    let curve = Interpolator::Spline(0.2, 0.9, 0.25, 1.0);
    let fade = ui.fade(420.0, player, None, Some(1.0));
    let grow = ui.scale_transition(760.0, player, (None, None), (Some(1.0), Some(1.0)));
    // no overshoot past full size: the bounce pushed the head over the top of the stage
    ui.set_interpolator(grow, curve.clone());
    let rise = ui.translate(760.0, player, (None, None), (None, Some(0.0)));
    ui.set_interpolator(rise, curve);
    let arrive = ui.parallel(vec![fade, grow, rise]);
    ui.set_delay(arrive, 160.0);
    // ...then a wave hello
    widgets::later(ui, 950.0, move |ui| wave(ui, player));

    // pixel sparks: little squares rising from the feet and fading, in two colours
    let mut random = Jitter::new();
    ui.layout();
    let (w, h) = (ui.width(stage), ui.height(stage));
    let mut rising = Vec::new();
    for i in 0..22 {
        let spark = widgets::region(ui, &[if i % 3 == 0 { "spawn-spark-white" } else { "spawn-spark" }]);
        let size = 3.0 + (random.next() * 3.0).floor() * 2.0;
        ui.set_managed(spark, false);
        ui.add(sparks, spark);
        let x = w / 2.0 + (random.next() - 0.5) * 170.0;
        ui.resize_relocate(spark, x, h - 26.0 - random.next() * 18.0, size, size);
        ui.set_opacity(spark, 0.0);
        let up = 120.0 + random.next() * 60.0f64.max(h * 0.55);
        let end = 900.0 + (random.next() * 600.0).floor();
        let timeline = ui.timeline(vec![
            KeyFrame::new(0.0, vec![KeyValue::new(Target::Opacity(spark), 0.0)]),
            KeyFrame::new(120.0, vec![KeyValue::new(Target::Opacity(spark), 1.0)]),
            KeyFrame::new(
                end,
                vec![
                    KeyValue::eased(Target::TranslateY(spark), -up, Interpolator::EaseOut),
                    KeyValue::new(Target::TranslateX(spark), (random.next() - 0.5) * 40.0),
                    KeyValue::eased(Target::Opacity(spark), 0.0, Interpolator::EaseIn),
                ],
            ),
        ]);
        ui.set_delay(timeline, 80.0 + (random.next() * 380.0).floor());
        rising.push(timeline);
    }

    ui.play(ring_open);
    ui.play(glow_pulse);
    ui.play(arrive);
    for timeline in rising {
        ui.play(timeline);
    }
    if let Some(tag) = tag.filter(|t| ui.exists(*t)) {
        ui.set_opacity(tag, 0.0);
        ui.set_translate_y(tag, -10.0);
        let tag_fade = ui.fade(320.0, tag, None, Some(1.0));
        let tag_drop = ui.translate(420.0, tag, (None, None), (None, Some(0.0)));
        ui.set_interpolator(tag_drop, velo_ui::ui_motion::back_out_soft());
        let tag_in = ui.parallel(vec![tag_fade, tag_drop]);
        ui.set_delay(tag_in, 620.0);
        ui.play(tag_in);
    }
    widgets::later(ui, 2400.0, move |ui| {
        for node in [glow, ring, sparks] {
            if ui.exists(node) {
                ui.dispose(node);
            }
        }
    });
}

/// A wave of the right hand, if `player` is an idle viewer (otherwise nothing).
pub fn wave(ui: &mut Ui, player: NodeId) {
    if ui.exists(player) {
        if let Some(control) = IdleControl::of(ui, player) {
            control.wave();
        }
    }
}
