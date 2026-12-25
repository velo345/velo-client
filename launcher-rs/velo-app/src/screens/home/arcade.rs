//! The Home arcade's host (`LauncherApp`: `arcadeKey`, `startHomeArcade`, `arcadePlayingChanged`, `arcadeFullscreen`,
//! `disposeHomeArcade`). The game itself is velo-world's `Arcade`: it draws everything (menus included) onto one
//! canvas; this file gives it a node, the clock, keys and the mouse, and moves the launcher around it.

use crate::app::{app, App};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion;
use velo_world::arcade::{Arcade, HostEvent, KeyKind, Options};
use velo_world::shared::{Key, MouseButton as WorldButton, MouseEvent as WorldMouse, MouseKind};

struct Host {
    arcade: Option<Rc<RefCell<Arcade>>>,
    /// The arcade's node (a stack filling its parent) and the canvas inside it.
    holder: Option<NodeId>,
    canvas: Option<NodeId>,
    timer: Option<TimerId>,
    watches_window: bool,
}

thread_local! {
    static HOST: RefCell<Host> = const { RefCell::new(Host { arcade: None, holder: None, canvas: None, timer: None, watches_window: false }) };
    /// `lastUserFocusAt` / `userPickedField`: a text field only counts as "typing" when you picked it (click / Tab).
    static PICKED: Cell<Option<std::time::Instant>> = const { Cell::new(None) };
    static USER_PICKED_FIELD: Cell<bool> = const { Cell::new(false) };
}

fn arcade_rc() -> Option<Rc<RefCell<Arcade>>> {
    HOST.with(|h| h.borrow().arcade.clone())
}

/// `homeArcade.save()` (`Application.stop`).
pub fn save() {
    if let Some(a) = arcade_rc() {
        a.borrow_mut().save();
    }
}

/// `homeArcade != null && homeArcade.playing()`.
pub fn playing() -> bool {
    arcade_rc().is_some_and(|a| a.borrow().playing())
}

fn is_text_input(ui: &Ui, n: NodeId) -> bool {
    matches!(ui.type_name(n), "TextField" | "PasswordField" | "TextArea")
}

/// The focus owner is a text field the user picked (or one with something in it).
pub fn typing(ui: &Ui, win: WindowId) -> bool {
    let Some(focus) = ui.focus_owner(win).filter(|f| is_text_input(ui, *f)) else { return false };
    USER_PICKED_FIELD.with(Cell::get) || !ui.get_text(focus).is_empty()
}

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

/// The window's key filters (`scene.addEventFilter` in `startLauncher`).
pub fn install(app: &Rc<App>, ui: &mut Ui) {
    let win = app.shell().win;
    let root = app.shell().layers;
    ui.add_event_filter(root, EventType::MousePressed, |_, _| PICKED.with(|p| p.set(Some(std::time::Instant::now()))));
    ui.add_event_filter(root, EventType::KeyPressed, |_, e| {
        if e.key == KeyCode::Tab {
            PICKED.with(|p| p.set(Some(std::time::Instant::now())));
        }
    });
    ui.window_listen(win, WindowProp::FocusOwner, move |ui| {
        let picked = ui.focus_owner(win).is_some_and(|f| is_text_input(ui, f))
            && PICKED.with(Cell::get).is_some_and(|at| at.elapsed().as_millis() < 400);
        USER_PICKED_FIELD.with(|p| p.set(picked));
    });
    for kind in [EventType::KeyPressed, EventType::KeyReleased, EventType::KeyTyped] {
        ui.add_event_filter(root, kind, move |ui, e| arcade_key(ui, e, kind));
    }
}

/// `arcadeKey`: forwards keys to a playing arcade; WASD / arrows on Home (outside text fields) start it.
fn arcade_key(ui: &mut Ui, e: &Event, kind: EventType) {
    let app = app();
    let win = app.shell().win;
    let typing = typing(ui, win);
    let key_kind = match kind {
        EventType::KeyPressed => KeyKind::Pressed,
        EventType::KeyReleased => KeyKind::Released,
        _ => KeyKind::Typed,
    };
    if let Some(arcade) = arcade_rc().filter(|a| a.borrow().playing()) {
        if typing {
            return;
        }
        let used = arcade.borrow_mut().handle_key(key_of(e.key), key_kind, e.mods.shortcut());
        if used {
            e.consume();
        }
        pump(ui);
        return;
    }
    let Some(home) = app.home() else { return };
    if kind != EventType::KeyPressed
        || typing
        || app.active_page() != "home"
        || ui.window_of(home.hero).is_none()
        || e.mods.shortcut()
        || e.mods.alt
        || e.mods.ctrl
        || e.mods.meta
        || !key_of(e.key).is_start_key()
    {
        return;
    }
    // not while something sits over the page (update pop-up, dialogs drawn in the window, the splash)
    let shell = app.shell();
    let holder = HOST.with(|h| h.borrow().holder);
    for layer in ui.children(shell.layers) {
        if layer != shell.backdrop.node() && layer != shell.place.node && layer != shell.root && Some(layer) != holder && ui.is_visible(layer) && takes_clicks(ui, win, layer) {
            return;
        }
    }
    start(&app, ui);
    if let Some(arcade) = arcade_rc() {
        arcade.borrow_mut().handle_key(key_of(e.key), KeyKind::Pressed, false);
    }
    e.consume();
    pump(ui);
}

/// `layer.isVisible() && !layer.isMouseTransparent()`: a click in the middle of the layer lands inside it.
fn takes_clicks(ui: &mut Ui, win: WindowId, layer: NodeId) -> bool {
    let b = ui.bounds_in_scene(layer);
    ui.pick(win, b.x + b.width() / 2.0, b.y + b.height() / 2.0).is_some_and(|hit| hit == layer || ui.is_ancestor(layer, hit))
}

fn ensure_node(app: &Rc<App>, ui: &mut Ui) {
    if HOST.with(|h| h.borrow().holder.is_some_and(|n| ui.exists(n))) {
        return;
    }
    let arcade = arcade_rc().expect("the arcade exists before its node");
    let holder = ui.stack(&[]);
    ui.add_class(holder, "arcade");
    ui.set_min_size(holder, 0.0, 0.0);
    ui.set_mouse_transparent(holder, true);
    let canvas = ui.canvas(1.0, 1.0);
    ui.set_managed(canvas, false);
    ui.add(holder, canvas);
    let painted = arcade.clone();
    ui.set_painter(canvas, move |target, _, _| {
        if let Ok(mut a) = painted.try_borrow_mut() {
            a.draw(target);
        }
    });
    // `layoutChildren`: the game's canvas follows the node's size
    let size = {
        let arcade = arcade.clone();
        move |ui: &mut Ui| {
            let (w, h) = (ui.width(holder), ui.height(holder));
            // (a Canvas isn't resizable: `setWidth` / `setHeight`)
            ui.set_shape_size(canvas, w.max(1.0), h.max(1.0));
            arcade.borrow_mut().resize(w, h);
            ui.repaint(canvas);
        }
    };
    let s = size.clone();
    ui.listen(holder, Prop::Width, move |ui, _| s(ui));
    ui.listen(holder, Prop::Height, move |ui, _| size(ui));
    for (ty, kind) in [
        (EventType::MousePressed, MouseKind::Pressed),
        (EventType::MouseReleased, MouseKind::Released),
        (EventType::MouseMoved, MouseKind::Moved),
        (EventType::MouseDragged, MouseKind::Dragged),
        (EventType::MouseExited, MouseKind::Exited),
    ] {
        let arcade = arcade.clone();
        ui.add_event_handler(holder, ty, move |ui, e| {
            let button = match e.button {
                MouseButton::Primary => WorldButton::Primary,
                MouseButton::Secondary => WorldButton::Secondary,
                _ => WorldButton::None,
            };
            arcade.borrow_mut().mouse(WorldMouse { kind, x: e.x, y: e.y, button });
            e.consume();
            pump(ui);
        });
    }
    let scrolled = arcade.clone();
    ui.on_scroll(holder, move |ui, e| {
        scrolled.borrow_mut().scroll(e.x, e.y, e.delta_y);
        e.consume();
        pump(ui);
    });
    let timer = ui.animation_timer(move |ui, now| frame(ui, now as i64));
    HOST.with(|h| {
        let mut h = h.borrow_mut();
        h.holder = Some(holder);
        h.canvas = Some(canvas);
        h.timer = Some(timer);
    });
    let _ = app;
}

fn frame(ui: &mut Ui, now: i64) {
    let Some(arcade) = arcade_rc() else { return };
    arcade.borrow_mut().tick(now);
    pump(ui);
}

/// Everything after a call into the arcade: its events, the node's mouse transparency, a repaint, the clock.
fn pump(ui: &mut Ui) {
    let Some(arcade) = arcade_rc() else { return };
    let events = arcade.borrow_mut().drain_events();
    let (holder, canvas, timer) = HOST.with(|h| {
        let h = h.borrow();
        (h.holder, h.canvas, h.timer)
    });
    if let (Some(holder), Some(canvas)) = (holder, canvas) {
        if ui.exists(holder) {
            let transparent = arcade.borrow().mouse_transparent();
            ui.set_mouse_transparent(holder, transparent);
            ui.repaint(canvas);
        }
    }
    if let Some(timer) = timer {
        if arcade.borrow().needs_frames() {
            ui.start_timer(timer);
        } else {
            ui.stop_timer(timer);
        }
    }
    for event in events {
        match event {
            HostEvent::PlayingChanged(on) => playing_changed(ui, on),
            HostEvent::FullscreenChanged(on) => fullscreen_changed(ui, on),
            HostEvent::OpenSettings => app().navigate(ui, "settings"),
        }
    }
}

/// `startHomeArcade`.
pub fn start(app: &Rc<App>, ui: &mut Ui) {
    let win = app.shell().win;
    let watching = HOST.with(|h| std::mem::replace(&mut h.borrow_mut().watches_window, true));
    if !watching {
        ui.window_listen(win, WindowProp::Iconified, move |ui| {
            if ui.window_iconified(win) {
                if let Some(a) = arcade_rc() {
                    a.borrow_mut().suspend();
                    pump(ui);
                }
            }
        });
    }
    if arcade_rc().is_none() {
        let theme = app.theme();
        let color = |argb: i32| velo_canvas::Color::rgb((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
        let arcade = Arcade::new(Options {
            accent: color(theme.accent_start),
            background: color(theme.background),
            on_accent: color(theme.on_accent()),
            root: app.env.root.clone(),
            tour: app.tour,
            social: app.net.world_social(),
        });
        if !app.tour {
            velo_world::audio_out::attach(arcade.audio());
        }
        let arcade = Rc::new(RefCell::new(arcade));
        HOST.with(|h| h.borrow_mut().arcade = Some(arcade));
        // `homeSkin`: the account's skin (fetched once and cached by the Home player), or the tour's
        let tour_png = velo_system::flags::get("velo.tourSkin").and_then(|p| std::fs::read(p).ok());
        crate::screens::cosmetic_ui::skin(ui, app.session(), move |_, skin| {
            let skin = skin.map(|s| (s.png_bytes, s.slim)).or_else(|| tour_png.map(|png| (png, velo_system::flags::get("velo.tourSlim").is_some_and(|v| v == "true"))));
            if let Some((png, slim)) = skin {
                if let Some(a) = arcade_rc() {
                    a.borrow_mut().set_skin(Some(&png), slim);
                }
            }
        });
    }
    ensure_node(app, ui);
    let (holder, arcade) = (HOST.with(|h| h.borrow().holder), arcade_rc());
    let (Some(holder), Some(arcade)) = (holder, arcade) else { return };
    if ui.parent(holder).is_none() && !arcade.borrow().fullscreen() {
        attach_to_card(app, ui, holder);
    }
    arcade.borrow_mut().start();
    // only the game: it takes the whole window and the launcher around it steps back (owner 2026-11-25)
    arcade.borrow_mut().enter_fullscreen();
    pump(ui);
}

fn attach_to_card(app: &Rc<App>, ui: &mut Ui, holder: NodeId) {
    let Some(home) = app.home() else { return };
    let at = ui.index_of(home.hero, home.fade).unwrap_or(ui.children(home.hero).len());
    ui.insert(home.hero, at, holder);
}

/// The card's text slides away while you play and comes back when you stop.
fn playing_changed(ui: &mut Ui, playing: bool) {
    // the game gets the whole card: the bar steps aside and the place behind rests
    let shell = app().shell();
    ui.set_shown(shell.nav_rail.node, !playing);
    shell.place.set_paused(playing);
    let Some(home) = app().home() else { return };
    let (text, fade) = (home.layout, home.fade);
    if !ui.exists(text) || !ui.exists(fade) {
        return;
    }
    let slide = ui.translate(if playing { 280.0 } else { 460.0 }, text, (None, None), (Some(if playing { -46.0 } else { 0.0 }), None));
    let text_fade = ui.fade(if playing { 220.0 } else { 420.0 }, text, None, Some(if playing { 0.0 } else { 1.0 }));
    let shade = ui.fade(if playing { 260.0 } else { 520.0 }, fade, None, Some(if playing { 0.0 } else { 1.0 }));
    if playing {
        ui.set_interpolator(slide, Interpolator::EaseIn);
        ui.set_mouse_transparent(text, true);
    } else {
        ui.set_translate_x(text, -30.0);
        ui.set_interpolator(slide, ui_motion::EASE_OUT);
        ui.set_delay(slide, 380.0);
        ui.set_delay(text_fade, 380.0);
        ui.set_delay(shade, 300.0);
        ui.set_mouse_transparent(text, false);
    }
    let all = ui.parallel(vec![slide, text_fade, shade]);
    ui.play(all);
}

/// Fullscreen: the arcade leaves the card and covers the whole window.
fn fullscreen_changed(ui: &mut Ui, fullscreen: bool) {
    let app = app();
    let Some(holder) = HOST.with(|h| h.borrow().holder).filter(|h| ui.exists(*h)) else { return };
    if let Some(parent) = ui.parent(holder) {
        ui.remove(parent, holder);
    }
    // the whole launcher UI steps back while the game has the window, and comes back with it
    let shell = app.shell();
    let gui = ui.fade(if fullscreen { 260.0 } else { 380.0 }, shell.root, None, Some(if fullscreen { 0.0 } else { 1.0 }));
    let to = if fullscreen { 0.965 } else { 1.0 };
    let gui_scale = ui.scale_transition(if fullscreen { 300.0 } else { 420.0 }, shell.root, (None, None), (Some(to), Some(to)));
    ui.set_interpolator(gui_scale, if fullscreen { Interpolator::EaseIn } else { ui_motion::EASE_OUT });
    ui.set_mouse_transparent(shell.root, fullscreen);
    let both = ui.parallel(vec![gui, gui_scale]);
    ui.play(both);
    if fullscreen {
        ui.add(shell.layers, holder);
    } else if app.home().is_some() {
        attach_to_card(&app, ui, holder);
    }
    ui.set_opacity(holder, 0.4);
    ui.set_scale(holder, 0.97);
    let fade_in = ui.fade(220.0, holder, None, Some(1.0));
    let grow = ui.scale_transition(300.0, holder, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(grow, ui_motion::back_out_soft());
    let both = ui.parallel(vec![fade_in, grow]);
    ui.play(both);
}

/// `disposeHomeArcade`: a game launches - save the arcade and drop it entirely (loop, audio line, textures, world).
pub fn dispose(ui: &mut Ui) {
    let Some(arcade) = arcade_rc() else { return };
    let was_playing = arcade.borrow().playing();
    arcade.borrow_mut().dispose();
    let (holder, timer) = HOST.with(|h| {
        let mut h = h.borrow_mut();
        h.arcade = None;
        h.canvas = None;
        (h.holder.take(), h.timer.take())
    });
    if let Some(timer) = timer {
        ui.stop_timer(timer);
        ui.dispose_timer(timer);
    }
    if let Some(holder) = holder.filter(|h| ui.exists(*h)) {
        if let Some(parent) = ui.parent(holder) {
            ui.remove(parent, holder);
        }
        ui.dispose(holder);
    }
    if was_playing {
        playing_changed(ui, false);
    }
    app().want_trim();
    // the launcher UI the fullscreen game had faded away comes back
    let shell = app().shell();
    if ui.opacity(shell.root) < 1.0 {
        ui.set_mouse_transparent(shell.root, false);
        ui.set_opacity(shell.root, 1.0);
        ui.set_scale(shell.root, 1.0);
    }
}

/// `showHome` while the arcade plays on the card: the arcade's node, taken out of the old Home so it survives it.
pub fn card_holder(ui: &mut Ui) -> Option<NodeId> {
    let arcade = arcade_rc().filter(|a| a.borrow().playing() && !a.borrow().fullscreen())?;
    let _ = arcade;
    let holder = HOST.with(|h| h.borrow().holder).filter(|h| ui.exists(*h))?;
    if let Some(parent) = ui.parent(holder) {
        ui.remove(parent, holder);
    }
    Some(holder)
}

/// `setContent` of another page: leaving Home stops the game right away (it is saved and stays for the next visit).
pub fn left_home(ui: &mut Ui) {
    if let Some(a) = arcade_rc() {
        a.borrow_mut().suspend();
        pump(ui);
    }
    // its node must not be freed with the old Home page
    if let Some(holder) = HOST.with(|h| h.borrow().holder).filter(|h| ui.exists(*h)) {
        if let Some(parent) = ui.parent(holder).filter(|p| *p != app().shell().layers) {
            ui.remove(parent, holder);
        }
    }
}
