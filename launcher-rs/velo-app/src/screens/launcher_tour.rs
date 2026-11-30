//! `ui/glass/LauncherTour` and `LauncherApp.startLauncherTour`: the spotlight walk around the launcher. The dark layer
//! with its hole (`Shape.subtract` in Java) is painted on a canvas.

use crate::app::App;
use crate::widgets;
use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::skia;

type Lit = Rc<dyn Fn() -> Option<NodeId>>;

/// One stop: what to light up (None = a card in the middle) and its words.
struct Step {
    title: &'static str,
    text: &'static str,
    target: Option<Lit>,
}

thread_local! {
    static OPEN: Cell<bool> = const { Cell::new(false) };
}

fn marker() -> std::path::PathBuf {
    crate::app::app().env.config().join("launcher-tour-done")
}

pub fn done() -> bool {
    marker().exists()
}

fn mark_done() {
    // it may show once more if this fails
    let file = marker();
    if let Some(dir) = file.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    let _ = std::fs::write(file, velo_net::auth::session::now_millis().to_string());
}

pub fn running() -> bool {
    OPEN.with(Cell::get)
}

struct Hole {
    x: Cell<f64>,
    y: Cell<f64>,
    w: Cell<f64>,
    h: Cell<f64>,
    pulse: Cell<f64>,
}

struct Tour {
    steps: Vec<Step>,
    index: Cell<usize>,
    shown_once: Cell<bool>,
    root: NodeId,
    scrim: NodeId,
    ring: NodeId,
    pulse: NodeId,
    card: NodeId,
    words: NodeId,
    counter: NodeId,
    title: NodeId,
    text: NodeId,
    back: NodeId,
    next: NodeId,
    hole: Rc<Hole>,
    pulsing: Cell<Option<AnimationId>>,
}

fn place_ring(ui: &mut Ui, node: NodeId, x: f64, y: f64, w: f64, h: f64, arc: f64) {
    ui.edit_geometry(node, |g| {
        if let Geometry::Rect { x: rx, y: ry, width, height, arc_width, arc_height } = g {
            *rx = x;
            *ry = y;
            *width = w;
            *height = h;
            *arc_width = arc;
            *arc_height = arc;
        }
    });
}

impl Tour {
    /// The pulse ring grows up to 12 px outside the spotlight while it fades out.
    fn place_pulse(&self, ui: &mut Ui) {
        let h = &self.hole;
        let t = h.pulse.get();
        let grow = 12.0 * t;
        ui.set_visible(self.pulse, h.w.get() > 1.0);
        place_ring(ui, self.pulse, h.x.get() - grow, h.y.get() - grow, h.w.get() + grow * 2.0, h.h.get() + grow * 2.0, 28.0 + grow * 2.0);
        ui.set_opacity(self.pulse, 0.7 * (1.0 - t));
    }

    fn redraw(&self, ui: &mut Ui) {
        if !ui.exists(self.root) {
            return;
        }
        let h = &self.hole;
        ui.repaint(self.scrim);
        place_ring(ui, self.ring, h.x.get(), h.y.get(), h.w.get(), h.h.get(), 28.0);
        ui.set_visible(self.ring, h.w.get() > 1.0);
        self.place_pulse(ui);
    }

    fn end(self: &Rc<Self>, ui: &mut Ui) {
        mark_done();
        let out = ui.fade(220.0, self.root, None, Some(0.0));
        let tour = self.clone();
        ui.set_on_finished(out, move |ui| {
            if let Some(p) = tour.pulsing.take() {
                ui.stop_animation(p);
            }
            if let Some(layers) = ui.parent(tour.root) {
                ui.remove(layers, tour.root);
            }
            ui.dispose(tour.root);
            OPEN.with(|o| o.set(false));
        });
        ui.play(out);
    }

    fn show(self: &Rc<Self>, ui: &mut Ui) {
        // `before`: every stop is shown over Home
        let app = crate::app::app();
        if app.active_page() != "home" {
            crate::screens::home::show(&app, ui);
        }
        let tour = self.clone();
        // wait two frames for the page to lay out
        ui.run_later(move |ui| {
            let tour = tour.clone();
            ui.run_later(move |ui| tour.place(ui));
        });
    }

    fn place(self: &Rc<Self>, ui: &mut Ui) {
        if !ui.exists(self.root) {
            return;
        }
        ui.layout();
        let index = self.index.get();
        let step = &self.steps[index];
        let target = step.target.as_ref().and_then(|t| t()).filter(|t| ui.exists(*t) && ui.window_of(*t).is_some() && ui.is_visible(*t));
        let (w, h) = (ui.width(self.root), ui.height(self.root));
        let (tx, ty, tw, th) = match target {
            Some(t) => {
                let b = ui.bounds_in_scene(t);
                let p = ui.scene_to_local(self.root, b.x, b.y);
                (p.x - 8.0, p.y - 8.0, b.w + 16.0, b.h + 16.0)
            }
            None => (w / 2.0, h / 2.0, 0.0, 0.0),
        };
        let glide = Interpolator::Spline(0.2, 0.8, 0.25, 1.0);
        let moves: Vec<KeyValue> = [(0, tx), (1, ty), (2, tw), (3, th)]
            .into_iter()
            .map(|(which, to)| {
                let (a, b, c) = (self.hole.clone(), self.hole.clone(), self.clone());
                let pick = move |h: &Hole| -> f64 {
                    match which {
                        0 => h.x.get(),
                        1 => h.y.get(),
                        2 => h.w.get(),
                        _ => h.h.get(),
                    }
                };
                let set = move |ui: &mut Ui, v: f64| {
                    match which {
                        0 => a.x.set(v),
                        1 => a.y.set(v),
                        2 => a.w.set(v),
                        _ => a.h.set(v),
                    }
                    c.redraw(ui);
                };
                KeyValue::eased(Target::Double(Rc::new(set), Rc::new(move |_| pick(&b))), to, glide.clone())
            })
            .collect();
        let slide = ui.timeline(vec![KeyFrame::new(320.0, moves)]);
        ui.play(slide);
        let first = !self.shown_once.replace(true);
        let tour = self.clone();
        let fill = move |ui: &mut Ui| {
            let step = &tour.steps[index];
            ui.set_text(tour.counter, &format!("{} / {}", index + 1, tour.steps.len()));
            ui.set_text(tour.title, step.title);
            ui.set_text(tour.text, step.text);
            ui.set_visible(tour.back, index > 0);
            ui.set_text(tour.next, if index == tour.steps.len() - 1 { "Let's go" } else { "Next" });
        };
        // where the card goes for this step (measured with the new words)
        let card = self.card;
        let place_card = move |ui: &mut Ui| -> (f64, f64, f64, f64) {
            ui.apply_css(card);
            let cw = 330.0;
            let ch = ui.pref_height(card, cw);
            let (cx, cy) = if tw <= 0.0 {
                ((w - cw) / 2.0, (h - ch) / 2.0)
            } else if tx + tw + 16.0 + cw < w - 12.0 {
                (tx + tw + 16.0, ty + th / 2.0 - ch / 2.0) // right of it
            } else if tx - 16.0 - cw > 12.0 {
                (tx - 16.0 - cw, ty + th / 2.0 - ch / 2.0) // left of it
            } else if ty - 16.0 - ch > 12.0 {
                (tx + tw / 2.0 - cw / 2.0, ty - 16.0 - ch) // above
            } else {
                (tx + tw / 2.0 - cw / 2.0, ty + th + 16.0) // below
            };
            (cx.min(w - cw - 12.0).max(12.0), cy.min(h - ch - 12.0).max(12.0), cw, ch)
        };
        if first {
            fill(ui);
            let (x, y, cw, ch) = place_card(ui);
            ui.resize_relocate(card, x, y, cw, ch);
            ui.set_opacity(card, 0.0);
            ui.set_translate_y(card, 8.0);
            let fade = ui.fade(220.0, card, None, Some(1.0));
            ui.set_delay(fade, 120.0);
            ui.play(fade);
            let rise = ui.translate(320.0, card, (None, None), (None, Some(0.0)));
            ui.set_delay(rise, 120.0);
            ui.set_interpolator(rise, glide);
            ui.play(rise);
        } else {
            // the old words fade out, the card glides to the new spot, the new words fade in
            let out = ui.fade(110.0, self.words, None, Some(0.0));
            let words = self.words;
            ui.set_on_finished(out, move |ui| {
                fill(ui);
                let (x, y, cw, ch) = place_card(ui);
                let height = Target::Double(Rc::new(move |ui: &mut Ui, v| ui.resize(card, cw, v)), Rc::new(move |ui: &Ui| ui.height(card)));
                let move_card = ui.timeline(vec![KeyFrame::new(
                    340.0,
                    vec![
                        KeyValue::eased(Target::LayoutX(card), x, glide.clone()),
                        KeyValue::eased(Target::LayoutY(card), y, glide.clone()),
                        KeyValue::eased(height, ch, glide.clone()),
                    ],
                )]);
                ui.play(move_card);
                let fade = ui.fade(200.0, words, None, Some(1.0));
                ui.set_delay(fade, 140.0);
                ui.play(fade);
            });
            ui.play(out);
        }
        velo_ui::glass::glass::apply_now(ui, card);
        ui.request_focus(self.next);
    }

    fn step_by(self: &Rc<Self>, ui: &mut Ui, forward: bool) {
        let i = self.index.get();
        if forward {
            if i >= self.steps.len() - 1 {
                self.end(ui);
                return;
            }
            self.index.set(i + 1);
        } else {
            if i == 0 {
                return;
            }
            self.index.set(i - 1);
        }
        self.show(ui);
    }
}

fn steps(app: &Rc<App>) -> Vec<Step> {
    let nav = |id: &'static str| -> Option<Lit> { Some(Rc::new(move || crate::app::app().shell().nav_rail.item_node(id))) };
    let play: Option<Lit> = {
        let app = app.clone();
        Some(Rc::new(move || app.launch_bar().map(|b| b.play_button())))
    };
    let step = |title, text, target| Step { title, text, target };
    vec![
        step("Welcome to Velo", "A quick look around - ten seconds a stop. Skip any time, Settings can show it again.", None),
        step("Play", "Starts your profile. The chips under it pick where you land: the title screen or straight onto a server.", play),
        step("Profiles", "Your Minecraft versions, modpacks and mods. Velo keeps every profile fast and tuned.", nav("library")),
        step("Locker", "Cloaks, wings, auras, emotes and your skin - everything you own, equipped with one click.", nav("locker")),
        step("Store", "Cloaks, wings, auras, pets and emotes. Velo Coins come free from playing, daily rewards and quests.", nav("store")),
        step("Friends & party", "Add friends, chat, and start a party - your party stands next to you on Home and joins your server with you.", nav("friends")),
        step("Clips", "Your clips and screenshots from the game (F8 saves the last moments). Share them with a link.", nav("clips")),
        step("Customize", "Velo+: backgrounds, colours and fonts for your title screen, pause menu and loading screen.", nav("customize")),
        step("Settings", "Theme, memory, Java and everything else - and this tour again, if you ever want it.", nav("settings")),
        step("Two little secrets", "On Home, hold B for emotes and press W, A, S or D for a small game. Have fun!", None),
    ]
}

/// `startLauncherTour(at)`: no-op while one runs.
pub fn start(app: &Rc<App>, ui: &mut Ui, at: usize) {
    if running() {
        return;
    }
    OPEN.with(|o| o.set(true));
    let steps = steps(app);
    let hole = Rc::new(Hole { x: Cell::new(0.0), y: Cell::new(0.0), w: Cell::new(0.0), h: Cell::new(0.0), pulse: Cell::new(0.0) });
    let scrim = ui.canvas(1.0, 1.0);
    ui.set_managed(scrim, false);
    {
        let hole = hole.clone();
        ui.set_painter(scrim, move |canvas, w, h| {
            let mut path = skia::PathBuilder::new();
            path.add_rect(skia::Rect::from_wh(w as f32, h as f32), None, None);
            if hole.w.get() > 1.0 && hole.h.get() > 1.0 {
                let r = skia::Rect::from_xywh(hole.x.get() as f32, hole.y.get() as f32, hole.w.get() as f32, hole.h.get() as f32);
                path.add_rrect(skia::RRect::new_rect_xy(r, 14.0, 14.0), None, None);
            }
            let mut path = path.detach();
            path.set_fill_type(skia::PathFillType::EvenOdd);
            let mut paint = skia::Paint::default();
            paint.set_anti_alias(true);
            paint.set_color(skia::Color::from_argb(168, 6, 4, 8));
            canvas.draw_path(&path, &paint);
        });
    }
    let ring = ui.rectangle(0.0, 0.0);
    ui.add_class(ring, "tour-ring");
    ui.set_arc(ring, 28.0, 28.0);
    // a soft "here": a second ring that keeps growing out of the first and fading
    let pulse = ui.rectangle(0.0, 0.0);
    ui.add_class(pulse, "tour-pulse");
    for n in [ring, pulse] {
        ui.set_managed(n, false);
        ui.set_mouse_transparent(n, true);
    }
    let counter = widgets::label(ui, "", &["tour-counter"]);
    let title = widgets::label(ui, "", &["tour-title"]);
    ui.set_wrap_text(title, true);
    let text = widgets::label(ui, "", &["tour-text"]);
    ui.set_wrap_text(text, true);
    let button = |ui: &mut Ui, text: &str, class: &str| {
        let b = ui.button(text);
        ui.set_classes(b, &["button", class]);
        b
    };
    let skip = button(ui, "Skip tour", "tour-skip");
    let back = button(ui, "Back", "tour-back");
    let next = button(ui, "Next", "tour-next");
    let grow = widgets::hspacer(ui);
    let buttons = ui.hbox(8.0, &[skip, grow, back, next]);
    ui.set_alignment(buttons, Pos::CenterLeft);
    let words = ui.vbox(8.0, &[counter, title, text]);
    let card = ui.vbox(8.0, &[words, buttons]);
    ui.add_classes(card, &["glass", "tour-card"]);
    ui.set_padding(card, (18.0, 20.0, 16.0, 20.0));
    ui.set_pref_width(card, 330.0);
    ui.set_max_width(card, 330.0);
    ui.set_managed(card, false);
    let root = ui.pane(&[scrim, pulse, ring, card]);
    ui.add_class(root, "tour-root");
    ui.set_pick_on_bounds(root, true);
    let shell = app.shell();
    // the layers stack sizes it (inside the window frame's border)
    ui.add(shell.layers, root);

    let tour = Rc::new(Tour {
        index: Cell::new(at.min(steps.len() - 1)),
        steps,
        shown_once: Cell::new(false),
        root,
        scrim,
        ring,
        pulse,
        card,
        words,
        counter,
        title,
        text,
        back,
        next,
        hole: hole.clone(),
        pulsing: Cell::new(None),
    });
    let size = {
        let tour = tour.clone();
        Rc::new(move |ui: &mut Ui| {
            if !ui.exists(tour.root) {
                return;
            }
            let (w, h) = (ui.width(tour.root), ui.height(tour.root));
            // a canvas is not resizable: its width and height are set
            ui.set_shape_size(tour.scrim, w.max(1.0), h.max(1.0));
            tour.redraw(ui);
        })
    };
    for property in [Prop::Width, Prop::Height] {
        let s = size.clone();
        ui.listen(root, property, move |ui, _| s(ui));
    }
    ui.layout();
    size(ui);
    let t = {
        let (h, tour_ref) = (hole.clone(), tour.clone());
        let h2 = hole.clone();
        Target::Double(
            Rc::new(move |ui: &mut Ui, v| {
                h.pulse.set(v);
                if ui.exists(tour_ref.root) {
                    tour_ref.place_pulse(ui);
                }
            }),
            Rc::new(move |_| h2.pulse.get()),
        )
    };
    let pulsing = ui.timeline(vec![
        KeyFrame::new(0.0, vec![KeyValue::eased(t.clone(), 0.0, Interpolator::Linear)]),
        KeyFrame::new(1500.0, vec![KeyValue::eased(t, 1.0, Interpolator::Spline(0.25, 0.6, 0.35, 1.0))]),
    ]);
    ui.set_cycle_count(pulsing, INDEFINITE);
    tour.pulsing.set(Some(pulsing));
    if !app.tour {
        ui.play(pulsing);
    }
    for (b, forward) in [(next, true), (back, false)] {
        let tour = tour.clone();
        ui.on_action(b, move |ui, _| tour.step_by(ui, forward));
    }
    {
        let tour = tour.clone();
        ui.on_action(skip, move |ui, _| tour.end(ui));
    }
    ui.set_focus_traversable(root, true);
    ui.add_event_filter(root, EventType::KeyPressed, move |ui, e| match e.key {
        KeyCode::Escape => {
            ui.fire(skip);
            e.consume();
        }
        KeyCode::Right | KeyCode::Enter => {
            ui.fire(next);
            e.consume();
        }
        KeyCode::Left => {
            ui.fire(back);
            e.consume();
        }
        _ => {}
    });
    // clicks on the dark part do nothing: the tour stays until Next / Skip
    ui.on_mouse_clicked(root, |_, e| e.consume());
    ui.set_opacity(root, 0.0);
    let fade = ui.fade(260.0, root, None, Some(1.0));
    ui.play(fade);
    tour.redraw(ui);
    tour.show(ui);
}
