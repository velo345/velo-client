//! `ui/LauncherSplash`: covers the window while Home is built at startup, then reveals it. The mark stands alone while
//! a row of blocks fills; then the veil lifts off the place (which builds itself up) and everything slides into its spot.

use velo_core::theme::LauncherTheme;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

const LOGO: f64 = 64.0;
const BLOCKS: usize = 12;

fn ease_in() -> Interpolator {
    Interpolator::Spline(0.55, 0.0, 0.75, 0.2)
}

fn back_out() -> Interpolator {
    Interpolator::Curve(std::rc::Rc::new(|t| {
        let c = 1.5;
        let u = t - 1.0;
        1.0 + (c + 1.0) * u * u * u + c * u * u
    }))
}

/// The server icons of Home's row pop up one after the other.
fn pop_icons(ui: &mut Ui, pieces: &[NodeId], delay: f64, all: &mut Vec<AnimationId>) {
    let Some(row) = pieces.get(2).copied() else { return };
    for (i, icon) in ui.children(row).into_iter().enumerate() {
        ui.set_scale(icon, 0.3);
        all.push(scale(ui, icon, 1.0, 340.0, delay + i as f64 * 55.0, back_out()));
    }
}

/// Coming back to Home: its lower left slides in again, piece by piece.
pub fn arrive(ui: &mut Ui) {
    let pieces = hero_pieces(ui);
    let (mut all, mut moved) = (Vec::new(), Vec::new());
    for (i, piece) in pieces.iter().enumerate() {
        enter(ui, *piece, (-60.0, 0.0), i as f64 * 70.0, &mut all, &mut moved);
    }
    pop_icons(ui, &pieces, 180.0, &mut all);
    let together = ui.parallel(all);
    ui.set_on_finished(together, move |ui| {
        for (node, opacity) in &moved {
            if ui.exists(*node) {
                ui.set_translate_x(*node, 0.0);
                ui.set_translate_y(*node, 0.0);
                ui.set_opacity(*node, *opacity);
            }
        }
    });
    ui.play(together);
}

pub struct Splash {
    pub node: NodeId,
    mark: NodeId,
    blocks: NodeId,
    version: NodeId,
    idle: Vec<AnimationId>,
}

fn fade(ui: &mut Ui, node: NodeId, to: f64, millis: f64, delay: f64) -> AnimationId {
    let f = ui.fade(millis, node, None, Some(to));
    ui.set_delay(f, delay);
    f
}

fn scale(ui: &mut Ui, node: NodeId, to: f64, millis: f64, delay: f64, ip: Interpolator) -> AnimationId {
    let s = ui.scale_transition(millis, node, (None, None), (Some(to), Some(to)));
    ui.set_delay(s, delay);
    ui.set_interpolator(s, ip);
    s
}

fn glide(ui: &mut Ui, node: NodeId, to: (f64, f64), millis: f64, delay: f64, ip: Interpolator) -> AnimationId {
    let g = ui.translate(millis, node, (None, None), (Some(to.0), Some(to.1)));
    ui.set_delay(g, delay);
    ui.set_interpolator(g, ip);
    g
}

/// `node` comes in from `from` (offset in pixels) after `delay`; it is put back exactly by the caller's cleanup.
fn enter(ui: &mut Ui, node: NodeId, from: (f64, f64), delay: f64, all: &mut Vec<AnimationId>, moved: &mut Vec<(NodeId, f64)>) {
    moved.push((node, ui.opacity(node)));
    let to = ui.opacity(node);
    ui.set_opacity(node, 0.0);
    ui.set_translate_x(node, from.0);
    ui.set_translate_y(node, from.1);
    all.push(glide(ui, node, (0.0, 0.0), 620.0, delay, back_out()));
    all.push(fade(ui, node, to, 300.0, delay));
}

/// The pieces of Home's lower left, top to bottom: the line, the name, the servers, Play.
fn hero_pieces(ui: &Ui) -> Vec<NodeId> {
    let Some(home) = crate::app::app().home() else { return Vec::new() };
    let Some(column) = ui.children(home.layout).get(1).copied() else { return Vec::new() };
    let Some(card) = ui.children(column).first().copied() else { return Vec::new() };
    let Some(block) = ui.children(card).first().copied() else { return Vec::new() };
    ui.children(block)
}

impl Splash {
    pub fn new(ui: &mut Ui, theme: &LauncherTheme, logo_image: Option<Image>, version_text: &str) -> Splash {
        let node = ui.stack(&[]);
        ui.add_class(node, "no-motion");
        let _ = theme;
        ui.set_style(node, "-fx-background-color: #0f1011;");

        let logo = ui.image_view(logo_image);
        ui.set_fit_width(logo, LOGO);
        ui.set_fit_height(logo, LOGO);
        ui.set_smooth(logo, true);
        let word = ui.text("Velo");
        ui.set_font(word, FontSpec::new("Gabarito ExtraBold", 58.0));
        ui.set_shape_fill(word, Some(Rgba::web("#f5f3ee").into()));
        let mark = ui.hbox(16.0, &[logo, word]);
        ui.set_alignment(mark, Pos::Center);

        let blocks = ui.hbox(5.0, &[]);
        ui.set_alignment(blocks, Pos::Center);
        for _ in 0..BLOCKS {
            let block = ui.region();
            ui.set_style(block, "-fx-background-color: #f5f3ee; -fx-background-radius: 2;");
            crate::widgets::fixed(ui, block, 11.0, 11.0);
            ui.add(blocks, block);
        }

        let version = ui.text(version_text);
        ui.set_font(version, FontSpec::new("Onest", 12.0));
        ui.set_shape_fill(version, Some(Rgba::WHITE.with_alpha(0.38).into()));

        let column = ui.vbox(26.0, &[mark, blocks, version]);
        ui.set_alignment(column, Pos::Center);
        ui.set_mouse_transparent(column, true);
        ui.add(node, column);
        Splash { node, mark, blocks, version, idle: Vec::new() }
    }

    pub fn intro(&mut self, ui: &mut Ui, build: impl Fn(&mut Ui) + 'static) {
        let mut all = Vec::new();
        for (i, part) in ui.children(self.mark).into_iter().enumerate() {
            ui.set_opacity(part, 0.0);
            ui.set_translate_y(part, 22.0);
            let delay = i as f64 * 90.0;
            all.push(glide(ui, part, (0.0, 0.0), 420.0, delay, back_out()));
            all.push(fade(ui, part, 1.0, 220.0, delay));
        }
        ui.set_opacity(self.version, 0.0);
        all.push(fade(ui, self.version, 1.0, 260.0, 160.0));
        // block by block
        for (i, block) in ui.children(self.blocks).into_iter().enumerate() {
            ui.set_opacity(block, 0.0);
            ui.set_translate_y(block, -26.0);
            let delay = 120.0 + i as f64 * 34.0;
            all.push(glide(ui, block, (0.0, 0.0), 260.0, delay, back_out()));
            all.push(fade(ui, block, 1.0, 120.0, delay));
        }
        let together = ui.parallel(all);
        ui.set_on_finished(together, build);
        ui.play(together);
        // and they keep breathing while Home is built
        self.idle = ui
            .children(self.blocks)
            .into_iter()
            .enumerate()
            .map(|(i, block)| {
                let pulse = ui.scale_transition(420.0, block, (Some(1.0), Some(1.0)), (Some(0.55), Some(0.55)));
                ui.set_delay(pulse, 620.0 + i as f64 * 60.0);
                ui.set_auto_reverse(pulse, true);
                ui.set_cycle_count(pulse, INDEFINITE);
                ui.set_interpolator(pulse, Interpolator::EaseBoth);
                ui.play(pulse);
                pulse
            })
            .collect();
    }

    /// The mark flies off, the veil lifts and the window's parts arrive; `done` removes the splash.
    pub fn reveal(&self, ui: &mut Ui, content: NodeId, center: NodeId, done: impl Fn(&mut Ui) + 'static) {
        ui.set_mouse_transparent(self.node, true);
        for a in &self.idle {
            ui.stop_animation(*a);
        }
        let mut all = vec![
            glide(ui, self.mark, (0.0, -60.0), 300.0, 0.0, ease_in()),
            fade(ui, self.mark, 0.0, 240.0, 40.0),
            fade(ui, self.version, 0.0, 160.0, 0.0),
            fade(ui, self.node, 0.0, 420.0, 180.0),
        ];
        // the blocks burst apart
        for (i, block) in ui.children(self.blocks).into_iter().enumerate() {
            let side = i as f64 - (BLOCKS as f64 - 1.0) / 2.0;
            let up = if i % 2 == 0 { -70.0 - (i % 3) as f64 * 30.0 } else { 40.0 + (i % 5) as f64 * 22.0 };
            all.push(glide(ui, block, (side * 34.0, up), 420.0, 0.0, ui_motion::EASE_OUT));
            all.push(scale(ui, block, 0.2, 420.0, 0.0, ease_in()));
            all.push(fade(ui, block, 0.0, 300.0, 120.0));
        }
        ui.set_opacity(content, 1.0);
        ui.set_opacity(center, 1.0);
        let mut moved = Vec::new();
        let shell = crate::app::app().shell();
        shell.place.rebuild(ui);
        enter(ui, shell.top_bar.node, (0.0, -70.0), 320.0, &mut all, &mut moved);
        enter(ui, shell.nav_rail.node, (0.0, 110.0), 420.0, &mut all, &mut moved);
        let pieces = hero_pieces(ui);
        if pieces.is_empty() {
            enter(ui, content, (0.0, 34.0), 300.0, &mut all, &mut moved);
        }
        pop_icons(ui, &pieces, 700.0, &mut all);
        for (i, piece) in pieces.into_iter().enumerate() {
            enter(ui, piece, (-90.0, 0.0), 480.0 + i as f64 * 110.0, &mut all, &mut moved);
        }
        let together = ui.parallel(all);
        ui.set_on_finished(together, move |ui| {
            for (node, opacity) in &moved {
                if ui.exists(*node) {
                    ui.set_translate_x(*node, 0.0);
                    ui.set_translate_y(*node, 0.0);
                    ui.set_opacity(*node, *opacity);
                }
            }
            done(ui);
        });
        ui.play(together);
    }
}
