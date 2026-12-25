//! How Home hosts the arcade: `LauncherApp.arcadeKey`, `startHomeArcade`, `arcadePlayingChanged` and
//! `arcadeFullscreen` on velo-ui. The app copies `HomeArcade`; this program runs it without a window and writes
//! home-card.png, home-world.png and home-rest.png.
//!
//! `cargo run -p velo-world --example home_host -- <dir>`

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use std::sync::Arc;
use velo_ui::prelude::*;
use velo_world::arcade::{Arcade, HostEvent, KeyKind, Options};
use velo_world::coop::NoSocial;
use velo_world::shared::{Key, MouseButton as ArcadeButton, MouseEvent, MouseKind};

fn key_of(code: KeyCode) -> Key {
    match code {
        KeyCode::A => Key::A,
        KeyCode::B => Key::B,
        KeyCode::C => Key::C,
        KeyCode::D => Key::D,
        KeyCode::E => Key::E,
        KeyCode::F => Key::F,
        KeyCode::I => Key::I,
        KeyCode::Q => Key::Q,
        KeyCode::S => Key::S,
        KeyCode::W => Key::W,
        KeyCode::X => Key::X,
        KeyCode::Up => Key::Up,
        KeyCode::Down => Key::Down,
        KeyCode::Left => Key::Left,
        KeyCode::Right => Key::Right,
        KeyCode::Space => Key::Space,
        KeyCode::Enter => Key::Enter,
        KeyCode::Escape => Key::Escape,
        KeyCode::Tab => Key::Tab,
        KeyCode::F11 => Key::F11,
        KeyCode::Digit0 => Key::Digit(0),
        KeyCode::Digit1 => Key::Digit(1),
        KeyCode::Digit2 => Key::Digit(2),
        KeyCode::Digit3 => Key::Digit(3),
        KeyCode::Digit4 => Key::Digit(4),
        KeyCode::Digit5 => Key::Digit(5),
        KeyCode::Digit6 => Key::Digit(6),
        KeyCode::Digit7 => Key::Digit(7),
        KeyCode::Digit8 => Key::Digit(8),
        KeyCode::Digit9 => Key::Digit(9),
        _ => Key::Other,
    }
}

/// The arcade's place on Home. One per launcher: it outlives page rebuilds.
pub struct HomeArcade {
    pub arcade: RefCell<Arcade>,
    /// A `Pane` holding the canvas: this is the node that moves between the card and the window.
    pub node: NodeId,
    canvas: NodeId,
    timer: Cell<Option<TimerId>>,
    /// The Home card (`homeHero`) the arcade sits in when not fullscreen, below its fade layer.
    hero: NodeId,
    fade: NodeId,
    /// The card's text (`homeHeroText`).
    text: NodeId,
    /// `layers`: the window's stack; `root`: the launcher UI inside it, which steps back in fullscreen.
    layers: NodeId,
    root: NodeId,
}

impl HomeArcade {
    pub fn new(ui: &mut Ui, options: Options, hero: NodeId, fade: NodeId, text: NodeId, layers: NodeId, root: NodeId) -> Rc<HomeArcade> {
        let canvas = ui.canvas(1.0, 1.0);
        let node = ui.pane(&[canvas]);
        ui.set_min_size(node, 0.0, 0.0);
        ui.set_pref_size(node, 0.0, 0.0);
        let mut arcade = Arcade::new(options);
        // the sound card is opened only while playing
        velo_world::audio_out::attach(arcade.audio());
        // arcade.set_skin(Some(&png), slim) here and whenever the account's skin changes
        arcade.set_skin(None, false);
        let me = Rc::new(HomeArcade { arcade: RefCell::new(arcade), node, canvas, timer: Cell::new(None), hero, fade, text, layers, root });

        let host = me.clone();
        ui.set_painter(canvas, move |target, _, _| {
            // not while a game call is running (it never paints re-entrantly, but a borrow must not panic)
            if let Ok(mut a) = host.arcade.try_borrow_mut() {
                a.draw(target);
            }
        });
        let host = me.clone();
        let timer = ui.animation_timer(move |ui, now| {
            if !host.arcade.borrow().needs_frames() {
                return;
            }
            host.arcade.borrow_mut().tick(now as i64);
            host.after(ui);
        });
        me.timer.set(Some(timer));

        for prop in [Prop::Width, Prop::Height] {
            let host = me.clone();
            ui.listen(node, prop, move |ui, n| {
                let (w, h) = (ui.width(n), ui.height(n));
                ui.set_shape_size(host.canvas, w, h);
                host.arcade.borrow_mut().resize(w, h);
                ui.repaint(host.canvas);
            });
        }

        // pointer, in the arcade's own coordinates
        for (ty, kind) in [
            (EventType::MousePressed, MouseKind::Pressed),
            (EventType::MouseReleased, MouseKind::Released),
            (EventType::MouseMoved, MouseKind::Moved),
            (EventType::MouseDragged, MouseKind::Dragged),
            (EventType::MouseExited, MouseKind::Exited),
        ] {
            let host = me.clone();
            ui.add_event_handler(node, ty, move |ui, e| {
                let button = match e.button {
                    velo_ui::event::MouseButton::Primary => ArcadeButton::Primary,
                    velo_ui::event::MouseButton::Secondary => ArcadeButton::Secondary,
                    _ => ArcadeButton::None,
                };
                host.arcade.borrow_mut().mouse(MouseEvent { kind, x: e.x, y: e.y, button });
                host.after(ui);
            });
        }
        let host = me.clone();
        ui.add_event_handler(node, EventType::Scroll, move |ui, e| {
            host.arcade.borrow_mut().scroll(e.x, e.y, e.delta_y);
            host.after(ui);
            e.consume();
        });
        me
    }

    /// `arcadeKey`, as a key event filter on the scene root. `typing`: a text field you picked (or with text in it)
    /// has the focus. `home`: the Home page is shown and nothing (dialog, pop-up, splash) sits over it.
    pub fn install_keys(self: &Rc<Self>, ui: &mut Ui, scene_root: NodeId, typing: impl Fn(&Ui) -> bool + 'static, home: impl Fn(&Ui) -> bool + 'static) {
        let (typing, home) = (Rc::new(typing), Rc::new(home));
        for (ty, kind) in [(EventType::KeyPressed, KeyKind::Pressed), (EventType::KeyReleased, KeyKind::Released), (EventType::KeyTyped, KeyKind::Typed)] {
            let (host, typing, home) = (self.clone(), typing.clone(), home.clone());
            ui.add_event_filter(scene_root, ty, move |ui, e| {
                let key = key_of(e.key);
                if host.arcade.borrow().playing() {
                    if typing(ui) {
                        return;
                    }
                    let used = host.arcade.borrow_mut().handle_key(key, kind, e.mods.shortcut());
                    if used {
                        e.consume();
                    }
                    host.after(ui);
                    return;
                }
                if kind != KeyKind::Pressed || typing(ui) || !home(ui) || e.mods.shortcut() || e.mods.alt || e.mods.ctrl || e.mods.meta || !key.is_start_key() {
                    return;
                }
                host.start(ui);
                host.arcade.borrow_mut().handle_key(key, kind, false);
                host.after(ui);
                e.consume();
            });
        }
    }

    /// `startHomeArcade`: only the game, it takes the whole window.
    pub fn start(&self, ui: &mut Ui) {
        if ui.parent(self.node).is_none() {
            self.place_in_card(ui);
        }
        {
            let mut a = self.arcade.borrow_mut();
            a.start();
            a.enter_fullscreen();
        }
        self.after(ui);
    }

    /// Leaving Home, or the window minimized.
    pub fn suspend(&self, ui: &mut Ui) {
        self.arcade.borrow_mut().suspend();
        self.after(ui);
    }

    /// The launcher closes (`Application.stop`).
    pub fn save(&self) {
        self.arcade.borrow_mut().save();
    }

    fn place_in_card(&self, ui: &mut Ui) {
        match ui.index_of(self.hero, self.fade) {
            Some(at) => ui.insert(self.hero, at, self.node),
            None => ui.add(self.hero, self.node),
        }
    }

    /// What happens after every call into the arcade: its events, its frames, a repaint.
    fn after(&self, ui: &mut Ui) {
        let events = self.arcade.borrow_mut().drain_events();
        for event in events {
            match event {
                HostEvent::PlayingChanged(playing) => self.playing_changed(ui, playing),
                HostEvent::FullscreenChanged(full) => self.fullscreen_changed(ui, full),
                HostEvent::OpenSettings => { /* showSettings() */ }
            }
        }
        // idle: no timer, so nothing is drawn
        let (needs, transparent) = {
            let a = self.arcade.borrow();
            (a.needs_frames(), a.mouse_transparent())
        };
        if let Some(t) = self.timer.get() {
            if needs {
                ui.start_timer(t);
            } else {
                ui.stop_timer(t);
            }
        }
        ui.set_mouse_transparent(self.node, transparent);
        ui.repaint(self.canvas);
    }

    /// The card's text slides away while you play and comes back when you stop.
    fn playing_changed(&self, ui: &mut Ui, playing: bool) {
        // also: homeScenery.setSuspended(playing)
        let ms = |a: f64, b: f64| if playing { a } else { b };
        let slide = if playing {
            ui.translate(ms(280.0, 460.0), self.text, (None, None), (Some(-46.0), None))
        } else {
            ui.translate(ms(280.0, 460.0), self.text, (Some(-30.0), None), (Some(0.0), None))
        };
        let to = ms(0.0, 1.0);
        let text = ui.fade(ms(220.0, 420.0), self.text, None, Some(to));
        let shade = ui.fade(ms(260.0, 520.0), self.fade, None, Some(to));
        if playing {
            ui.set_interpolator(slide, Interpolator::EaseIn);
        } else {
            ui.set_interpolator(slide, Interpolator::Spline(0.2, 0.8, 0.25, 1.0));
            ui.set_delay(slide, 380.0);
            ui.set_delay(text, 380.0);
            ui.set_delay(shade, 300.0);
        }
        ui.set_mouse_transparent(self.text, playing);
        let both = ui.parallel(vec![slide, text, shade]);
        ui.play(both);
    }

    /// Fullscreen: the arcade leaves the card and covers the whole window.
    fn fullscreen_changed(&self, ui: &mut Ui, fullscreen: bool) {
        if let Some(parent) = ui.parent(self.node) {
            ui.remove(parent, self.node);
        }
        // the whole launcher UI steps back while the game has the window, and comes back with it
        let gui = ui.fade(if fullscreen { 260.0 } else { 380.0 }, self.root, None, Some(if fullscreen { 0.0 } else { 1.0 }));
        let s = if fullscreen { 0.965 } else { 1.0 };
        let scale = ui.scale_transition(if fullscreen { 300.0 } else { 420.0 }, self.root, (None, None), (Some(s), Some(s)));
        ui.set_interpolator(scale, if fullscreen { Interpolator::EaseIn } else { Interpolator::Spline(0.2, 0.8, 0.25, 1.0) });
        ui.set_mouse_transparent(self.root, fullscreen);
        let both = ui.parallel(vec![gui, scale]);
        ui.play(both);
        if fullscreen {
            ui.add(self.layers, self.node);
        } else {
            self.place_in_card(ui);
        }
        ui.set_opacity(self.node, 0.4);
        ui.set_scale(self.node, 0.97);
        let fade_in = ui.fade(220.0, self.node, None, Some(1.0));
        let grow = ui.scale_transition(300.0, self.node, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(grow, velo_ui::ui_motion::back_out_soft());
        let both = ui.parallel(vec![fade_in, grow]);
        ui.play(both);
    }
}

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let dir = std::path::PathBuf::from(std::env::args().nth(1).expect("output folder"));
    std::fs::create_dir_all(&dir).unwrap();

    let mut ui = Ui::new();
    // a stand-in Home: a card with its text and fade, inside the window's layers
    let title = ui.label("Home card");
    ui.set_style(title, "-fx-text-fill: white; -fx-font-size: 28px;");
    let text = ui.vbox(8.0, &[title]);
    ui.set_padding(text, 24.0);
    let fade = ui.region();
    ui.set_mouse_transparent(fade, true);
    let hero = ui.stack(&[fade, text]);
    ui.set_min_size(hero, 0.0, 360.0);
    ui.set_style(hero, "-fx-background-color: #2a1416; -fx-background-radius: 16;");
    let root = ui.vbox(0.0, &[hero]);
    ui.set_padding(root, 24.0);
    let layers = ui.stack(&[root]);
    ui.set_style(layers, "-fx-background-color: #0C0A0A;");
    let win = ui.offscreen(layers, 1100.0, 680.0);

    let options = Options {
        accent: velo_canvas::Color::web("#D7262D"),
        background: velo_canvas::Color::web("#0C0A0A"),
        on_accent: velo_canvas::Color::web("#FFFFFF"),
        // the app: VeloPaths.root()
        root: dir.clone(),
        // the app: false (true keeps this program from saving, opening audio or joining a party)
        tour: true,
        social: Arc::new(NoSocial), // the app: net.world_social()
    };
    let home = HomeArcade::new(&mut ui, options, hero, fade, text, layers, root);
    home.install_keys(&mut ui, layers, |_| false, |_| true);

    let frames = |ui: &mut Ui, n: usize| {
        for _ in 0..n {
            ui.pulse(Some(16.0));
            // animation timers get the real clock (as AnimationTimer does), so the game needs real time to move
            std::thread::sleep(std::time::Duration::from_millis(16));
        }
    };
    let shot = |ui: &mut Ui, name: &str| ui.save_png(win, &dir.join(name)).unwrap();

    frames(&mut ui, 10);
    shot(&mut ui, "home-card.png");
    // D on Home starts the game; holding it walks
    ui.key_event(win, KeyCode::D, true, Modifiers::default());
    frames(&mut ui, 150);
    ui.key_event(win, KeyCode::D, false, Modifiers::default());
    frames(&mut ui, 10);
    assert!(home.arcade.borrow().playing() && home.arcade.borrow().fullscreen(), "a start key plays, in the whole window");
    assert_eq!(ui.parent(home.node), Some(layers));
    shot(&mut ui, "home-world.png");
    home.suspend(&mut ui);
    frames(&mut ui, 60);
    assert!(!home.arcade.borrow().playing() && !home.arcade.borrow().needs_frames());
    assert_eq!(ui.parent(home.node), Some(hero), "back in the card");
    shot(&mut ui, "home-rest.png");
    println!("home host: card -> fullscreen game -> card, pictures in {}", dir.display());
}
