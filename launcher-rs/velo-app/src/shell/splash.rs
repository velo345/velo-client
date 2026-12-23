//! `ui/LauncherSplash`: covers the window in plain dark while Home is built at startup, then reveals it: the veil lifts
//! off the chosen world (which builds itself up block by block) and everything slides into its spot.

use velo_core::theme::LauncherTheme;
use velo_ui::image::Image;
use velo_ui::prelude::*;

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

/// The longest the dark ground waits for the world before the window opens anyway.
const WAIT_FOR_WORLD: std::time::Duration = std::time::Duration::from_millis(2500);

impl Splash {
    /// Plain dark ground: nothing shows until the chosen world is there to build itself up.
    pub fn new(ui: &mut Ui, _theme: &LauncherTheme, _logo_image: Option<Image>, _version_text: &str) -> Splash {
        let node = ui.stack(&[]);
        ui.add_class(node, "no-motion");
        ui.set_style(node, "-fx-background-color: #0f1011;");
        Splash { node }
    }

    /// Gives the window a frame to come up, then builds Home.
    pub fn intro(&mut self, ui: &mut Ui, build: impl Fn(&mut Ui) + 'static) {
        crate::widgets::later(ui, 60.0, move |ui| build(ui));
    }

    /// Waits (briefly) for the world behind Home, then lifts the veil; `done` removes the splash.
    pub fn reveal(&self, ui: &mut Ui, content: NodeId, center: NodeId, done: impl Fn(&mut Ui) + 'static) {
        lift(ui, self.node, content, center, std::time::Instant::now(), std::rc::Rc::new(done));
    }
}

/// The veil lifts off the place (which builds itself up) and the window's parts arrive.
fn lift(ui: &mut Ui, node: NodeId, content: NodeId, center: NodeId, since: std::time::Instant, done: std::rc::Rc<dyn Fn(&mut Ui)>) {
    let shell = crate::app::app().shell();
    if shell.place.loading() && since.elapsed() < WAIT_FOR_WORLD {
        crate::widgets::later(ui, 30.0, move |ui| lift(ui, node, content, center, since, done.clone()));
        return;
    }
    ui.set_mouse_transparent(node, true);
    let mut all = vec![fade(ui, node, 0.0, 240.0, 0.0)];
    ui.set_opacity(content, 1.0);
    ui.set_opacity(center, 1.0);
    let mut moved = Vec::new();
    shell.place.rebuild(ui);
    enter(ui, shell.top_bar.node, (0.0, -70.0), 480.0, &mut all, &mut moved);
    enter(ui, shell.nav_rail.node, (0.0, 110.0), 560.0, &mut all, &mut moved);
    let pieces = hero_pieces(ui);
    if pieces.is_empty() {
        enter(ui, content, (0.0, 34.0), 480.0, &mut all, &mut moved);
    }
    pop_icons(ui, &pieces, 820.0, &mut all);
    for (i, piece) in pieces.into_iter().enumerate() {
        enter(ui, piece, (-90.0, 0.0), 620.0 + i as f64 * 90.0, &mut all, &mut moved);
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
