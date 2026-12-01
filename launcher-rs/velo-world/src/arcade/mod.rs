//! Mirrors `Arcade`: the Home arcade. Press WASD or an arrow key on Home and the card turns into a little
//! side-scroller with your skin (plus Snake and Blockfall in the Esc menu). Stand still for a few seconds and the Home
//! GUI fades back while your player turns to face you. Everything saves to arcade.json; the loop, the audio and the
//! world's memory are only alive while you play.
//!
//! The arcade is independent of any window: the host forwards keys and the mouse (in the arcade's own coordinates),
//! calls `tick` every display frame and `draw`s it where the card (or the whole window, in fullscreen) is. This file
//! is the shell (loop, transitions, effects, saving, input); `ui` draws the menus Java builds from controls.

mod ui;

use crate::blockfall::BlockfallGame;
use crate::coop::Social;
use crate::game::MiniGame;
use crate::gson::{self, Object};
use crate::items;
use crate::java::{self, roundf};
use crate::shared::{self, Key, MouseButton, MouseEvent, MouseKind, Request, Shared, TransitionMid};
use crate::skin_rig::SkinRig;
use crate::snake::SnakeGame;
use crate::world_game::{WorldGame, SLOTS};
use std::path::PathBuf;
use std::rc::Rc;
use std::sync::Arc;
use velo_canvas::{Canvas, Color, CycleMethod, GraphicsContext, RadialGradient, Stop};

const IDLE_SECONDS: f64 = 6.0;

/// What the launcher does for the arcade (`Arcade.Host`), as events to pick up after each call.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HostEvent {
    PlayingChanged(bool),
    FullscreenChanged(bool),
    OpenSettings,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KeyKind {
    Pressed,
    Released,
    Typed,
}

pub struct Options {
    /// The theme's accent (`accentStart`) and background.
    pub accent: Color,
    pub background: Color,
    /// Text on a solid accent fill (`onAccent`).
    pub on_accent: Color,
    /// `VeloPaths.root()`: arcade.json lives here.
    pub root: PathBuf,
    /// Screenshot tours never touch the player's save, open audio or join a party.
    pub tour: bool,
    pub social: Arc<dyn Social>,
}

pub const WORLD: usize = 0;
pub const SNAKE: usize = 1;
pub const BLOCKS: usize = 2;

pub struct Arcade {
    pub sh: Shared,
    pub world: WorldGame,
    pub snake: SnakeGame,
    pub blocks: BlockfallGame,
    /// `WORLD`, `SNAKE` or `BLOCKS`.
    pub game: usize,
    root: PathBuf,
    tour: bool,
    canvas: Canvas,
    width: f64,
    height: f64,
    timer_running: bool,
    last_nanos: i64,
    pub time: f64,
    shown: bool,
    fullscreen: bool,
    loaded: bool,
    disposed: bool,
    idle_for: f64,
    settle: f64,
    frozen: bool,
    frozen_transition: f64,
    to_nothing: bool,
    events: Vec<HostEvent>,
    ui: ui::Ui,
    /// The last frame ended the way Java's exception ends it.
    threw: bool,
}

/// Calls a method on whichever game is current.
macro_rules! current {
    ($self:ident, $g:ident => $body:expr) => {
        match $self.game {
            SNAKE => {
                let $g = &mut $self.snake;
                $body
            }
            BLOCKS => {
                let $g = &mut $self.blocks;
                $body
            }
            _ => {
                let $g = &mut $self.world;
                $body
            }
        }
    };
}

fn game_title(game: usize) -> &'static str {
    match game {
        SNAKE => "SNAKE",
        BLOCKS => "BLOCKFALL",
        _ => "VELO WORLD",
    }
}

impl Arcade {
    pub fn new(options: Options) -> Arcade {
        let mut sh = Shared::new(options.accent, options.background);
        sh.audio.set_tour(options.tour);
        let mut world = WorldGame::new(options.social);
        world.core.tour = options.tour;
        let snake = SnakeGame::new();
        let blocks = BlockfallGame::new(&mut sh);
        let ui = ui::Ui::new(options.accent, options.on_accent);
        Arcade {
            sh,
            world,
            snake,
            blocks,
            game: WORLD,
            root: options.root,
            tour: options.tour,
            canvas: Canvas::new(0.0, 0.0),
            width: 0.0,
            height: 0.0,
            timer_running: false,
            last_nanos: 0,
            time: 0.0,
            shown: false,
            fullscreen: false,
            loaded: false,
            disposed: false,
            idle_for: 0.0,
            settle: 0.0,
            frozen: false,
            frozen_transition: -1.0,
            to_nothing: false,
            events: Vec::new(),
            ui,
            threw: false,
        }
    }

    // ------------------------------------------------------------------ public API

    /// The sound card is opened by the host (`audio_out::attach(arcade.audio())`).
    pub fn audio(&self) -> &crate::audio::ChipAudio {
        &self.sh.audio
    }

    pub fn set_skin(&mut self, png: Option<&[u8]>, slim: bool) {
        self.sh.rig = Some(Rc::new(SkinRig::from(png, slim)));
        if self.shown && !self.timer_running {
            self.draw_canvas();
        }
    }

    pub fn shown(&self) -> bool {
        self.shown
    }

    pub fn playing(&self) -> bool {
        self.sh.playing
    }

    pub fn fullscreen(&self) -> bool {
        self.fullscreen
    }

    pub fn disposed(&self) -> bool {
        self.disposed
    }

    /// Whether the arcade lets the mouse through to the launcher underneath.
    pub fn mouse_transparent(&self) -> bool {
        !self.sh.playing
    }

    /// The game loop is running (call `tick` every display frame).
    pub fn running(&self) -> bool {
        self.timer_running
    }

    /// Something is still moving: the loop, or a menu animation.
    pub fn needs_frames(&self) -> bool {
        self.timer_running || self.ui.animating()
    }

    pub fn drain_events(&mut self) -> Vec<HostEvent> {
        std::mem::take(&mut self.events)
    }

    /// The node's size (`layoutChildren`).
    pub fn resize(&mut self, width: f64, height: f64) {
        self.width = width;
        self.height = height;
        if self.disposed {
            return;
        }
        let w = f64::max(1.0, width.floor());
        let h = f64::max(1.0, height.floor());
        if self.canvas.width() != w || self.canvas.height() != h {
            self.canvas.resize(w, h);
            if self.shown && !self.timer_running {
                self.draw_canvas();
            }
        }
    }

    /// Starts playing (from the Home GUI): the card's text goes, the world builds itself in pixels.
    pub fn start(&mut self) {
        if self.disposed {
            return;
        }
        if !self.loaded {
            self.load();
        }
        if self.sh.rig.is_none() {
            self.sh.rig = Some(Rc::new(SkinRig::from(None, false)));
        }
        let first = !self.shown;
        self.shown = true;
        self.sh.playing = true;
        self.idle_for = 0.0;
        self.ui.fade_hud(1.0, 260.0);
        self.sh.audio.start();
        let music = current!(self, g => g.music());
        self.sh.audio.music(&music);
        if first {
            self.sh.transition.from_nothing = true;
            self.start_transition(None, None);
            self.sh.play1("whoosh");
        } else {
            self.sh.play("open", 0.6, 1.0);
        }
        self.events.push(HostEvent::PlayingChanged(true));
        self.run();
    }

    /// Back to the Home GUI (still showing the scene, the player facing you).
    pub fn rest(&mut self) {
        if !self.sh.playing {
            return;
        }
        self.sh.playing = false;
        self.close_overlays(false);
        self.world.release_all();
        current!(self, g => g.rest());
        self.settle = 1.8;
        self.ui.fade_hud(0.0, 200.0);
        self.sh.audio.stop();
        if self.fullscreen {
            self.fullscreen = false;
            self.events.push(HostEvent::FullscreenChanged(false));
        }
        self.events.push(HostEvent::PlayingChanged(false));
        self.save();
        // pixels sweep the game away and Home is the plain Ridgeline again
        self.to_nothing = true;
        self.start_transition(None, None);
        self.sh.play1("whoosh");
    }

    fn finish_exit(&mut self) {
        self.sh.transition.at = -1.0;
        self.frozen_transition = -1.0;
        self.to_nothing = false;
        self.shown = false;
        self.sh.particles.clear();
        let (w, h) = (self.canvas.width(), self.canvas.height());
        if let Some(mut g) = self.canvas.graphics() {
            g.clear_rect(0.0, 0.0, w, h);
        }
    }

    /// Leaving Home, the window minimized: stop everything right away.
    pub fn suspend(&mut self) {
        if self.sh.playing {
            self.rest();
        }
        self.stop_loop();
        self.sh.audio.stop();
        if self.to_nothing || !self.sh.playing {
            self.finish_exit();
        }
    }

    /// A game is launching: save, stop and let go of everything (textures, chunks, audio).
    pub fn dispose(&mut self) {
        if self.disposed {
            return;
        }
        if self.loaded {
            self.save();
        }
        self.disposed = true;
        self.sh.playing = false;
        self.stop_loop();
        self.sh.audio.stop();
        self.world.dispose();
        self.snake.dispose();
        self.blocks.dispose();
        items::clear_cache();
        crate::mob_art::clear();
        crate::boss_art::clear();
        self.sh.particles.clear();
        self.sh.rig = None;
        self.canvas.resize(0.0, 0.0);
    }

    /// Key events from the launcher; true when the arcade used it.
    pub fn handle_key(&mut self, code: Key, kind: KeyKind, shortcut_down: bool) -> bool {
        if !self.sh.playing || self.disposed {
            return false;
        }
        let down = kind == KeyKind::Pressed;
        if kind == KeyKind::Typed {
            return true;
        }
        self.input();
        if down && code == Key::Escape {
            if self.ui.trade_open() {
                self.close_trade();
            } else if self.ui.inventory_open() {
                self.toggle_inventory();
            } else {
                self.toggle_menu();
            }
            self.after_call();
            return true;
        }
        if self.ui.menu_open() {
            return true;
        }
        if down && (code == Key::F || code == Key::F11) {
            self.toggle_fullscreen();
            return true;
        }
        if self.game == WORLD && down && matches!(code, Key::E | Key::I | Key::Tab) {
            self.toggle_inventory();
            self.after_call();
            return true;
        }
        if self.sh.transition.at >= 0.0 {
            return true;
        }
        if self.game == WORLD && down && code == Key::Q {
            self.world.core.drop_selected(&mut self.sh, shortcut_down);
            self.after_call();
            return true;
        }
        current!(self, g => g.key(&mut self.sh, code, down));
        self.after_call();
        true
    }

    // ------------------------------------------------------------------ screenshot tour

    /// -Dvelo.launcherTourExtra=arcade: puts the arcade into a state worth a screenshot (no input needed).
    /// `Arcade.tour`. True when the Java call would have thrown out of it (a ConcurrentModificationException in the
    /// boss scenes' `tourAdvance`): the rest of the call does not happen.
    pub fn tour(&mut self, what: &str) -> bool {
        match what {
            "transition" => {
                self.start();
                self.frozen_transition = 0.62;
            }
            "world" => {
                self.start();
                self.skip_transition();
                self.world.tour_setup(&mut self.sh, "world");
                self.world.key(&mut self.sh, Key::D, true);
            }
            "cave" | "ash" | "frost" | "dungeon" | "foundry" | "spire" | "village" | "outpost" | "riddle0" | "riddle1" | "riddle2" => {
                self.start();
                self.skip_transition();
                self.game = WORLD;
                self.world.tour_setup(&mut self.sh, what);
            }
            "boss" | "boss1" | "boss2" => {
                self.start();
                self.skip_transition();
                self.game = WORLD;
                self.world.tour_setup(&mut self.sh, what);
                let seconds = match what {
                    "boss" => 2.9,
                    "boss1" => 3.4,
                    _ => 3.0,
                };
                if self.world.tour_advance(&mut self.sh, seconds).is_err() {
                    return true;
                }
            }
            "trade" => {
                self.start();
                self.skip_transition();
                self.game = WORLD;
                self.world.tour_setup(&mut self.sh, "cave");
                self.world.core.give(&mut self.sh, items::IRON, 9);
                self.world.core.give(&mut self.sh, items::COAL, 6);
                self.world.core.shop = self.world.trades();
                self.world.core.shop_title = "MAP TRADER".into();
                self.world.core.shop_quote = "\"Maps to the old places, friend. They don't come cheap.\"".into();
                self.open_trade();
            }
            "inventory" => {
                self.start();
                self.sh.transition.at = -1.0;
                self.world.tour_setup(&mut self.sh, "world");
                self.toggle_inventory();
            }
            "menu" => {
                self.start();
                self.sh.transition.at = -1.0;
                self.toggle_menu();
            }
            "snake" => {
                self.start();
                self.sh.transition.at = -1.0;
                self.game = SNAKE;
                self.sh.audio.music("snake");
                self.frozen = true;
                self.snake.tour_setup();
            }
            "blocks" => {
                self.start();
                self.sh.transition.at = -1.0;
                self.game = BLOCKS;
                self.frozen = true;
                self.blocks.tour_setup();
            }
            "switch" => {
                self.start();
                self.sh.transition.at = -1.0;
                self.game = WORLD;
                self.frozen = false;
                self.switch_to(SNAKE);
                self.frozen_transition = 0.97;
            }
            "fullscreen" => {
                self.start();
                self.sh.transition.at = -1.0;
                self.game = WORLD;
                self.world.tour_setup(&mut self.sh, "world");
                self.toggle_fullscreen();
            }
            "rest" => {
                self.world.key(&mut self.sh, Key::D, false);
                self.rest();
            }
            _ => {}
        }
        self.after_call();
        false
    }

    fn skip_transition(&mut self) {
        self.sh.transition.at = -1.0;
        self.sh.transition.from_nothing = false;
    }

    // ------------------------------------------------------------------ loop

    fn run(&mut self) {
        if !self.timer_running && !self.disposed {
            self.timer_running = true;
            self.last_nanos = 0;
        }
    }

    fn stop_loop(&mut self) {
        self.timer_running = false;
    }

    fn start_transition(&mut self, title: Option<String>, mid: Option<TransitionMid>) {
        self.sh.start_transition(title, mid);
        self.run();
    }

    /// One display frame; `now` is a monotonic clock in nanoseconds.
    pub fn tick(&mut self, now: i64) {
        self.ui.advance(now);
        if self.timer_running {
            self.frame(now);
        }
    }

    /// For the gate: a frame that says whether the Java game would have thrown in it.
    pub fn gate_tick(&mut self, now: i64) -> bool {
        self.threw = false;
        self.tick(now);
        std::mem::take(&mut self.threw)
    }

    pub fn gate_load(&mut self, text: &str) -> Result<(), String> {
        let input = gson::parse_object(text)?;
        if input.has("world") {
            let world = input.object("world")?.clone();
            self.world.load(&mut self.sh, &world)?;
        }
        self.snake.load(&mut self.sh, &input)?;
        self.blocks.load(&mut self.sh, &input)?;
        self.after_call();
        Ok(())
    }

    fn frame(&mut self, now: i64) {
        let dt = if self.last_nanos == 0 { 1.0 / 60.0 } else { f64::min(0.05, now.wrapping_sub(self.last_nanos) as f64 / 1e9) };
        self.last_nanos = now;
        self.step(dt);
    }

    /// The body of `frame` for a given time step.
    pub fn step(&mut self, dt: f64) {
        self.time += dt;
        if self.frozen_transition >= 0.0 && self.sh.transition.at >= 0.0 {
            self.sh.transition.at = f64::min(self.sh.transition.at + dt / 0.5, self.frozen_transition);
        } else if self.sh.transition.at >= 0.0 {
            let before = self.sh.transition.at;
            self.sh.transition.at += dt / 0.5;
            if before < 1.0 && self.sh.transition.at >= 1.0 {
                if let Some(mid) = self.sh.transition.mid.take() {
                    self.run_mid(mid);
                }
                self.sh.transition.from_nothing = false;
            }
            if self.sh.transition.at >= 2.0 {
                self.sh.transition.at = -1.0;
                if self.to_nothing {
                    self.finish_exit();
                }
            }
        }
        let menu = self.ui.menu_open();
        let keeps_running = current!(self, g => g.keeps_running());
        if self.sh.playing && self.sh.transition.at < 0.0 && !self.frozen && (!menu || keeps_running) {
            if current!(self, g => g.update(&mut self.sh, dt)).is_err() {
                self.threw = true;
                self.after_call();
                return;
            }
            self.after_call();
            let music = current!(self, g => g.music());
            self.sh.audio.music(&music);
            self.idle_for += dt;
            if self.idle_for > IDLE_SECONDS && current!(self, g => g.restful()) && !self.ui.overlay_open() {
                self.rest();
            }
        } else if !self.sh.playing {
            if current!(self, g => g.update(&mut self.sh, dt)).is_err() {
                self.threw = true;
                self.after_call();
                return;
            }
            self.after_call();
            self.settle -= dt;
        }
        self.sh.particles.retain_mut(|p| {
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.vy += p.gravity * dt;
            p.life -= dt;
            p.life > 0.0
        });
        self.sh.shake = f64::max(0.0, self.sh.shake - dt * 30.0);
        self.sh.flash = f64::max(0.0, self.sh.flash - dt * 2.5);
        if self.sh.save_delay > 0.0 {
            self.sh.save_delay -= dt;
            if self.sh.save_delay <= 0.0 {
                self.save();
            }
        }
        self.draw_canvas();
        if !self.sh.playing && self.sh.transition.at < 0.0 {
            self.stop_loop();
        }
    }

    fn run_mid(&mut self, mid: TransitionMid) {
        match mid {
            TransitionMid::Travel(to) => {
                self.world.core.arrive(to);
                let music = current!(self, g => g.music());
                self.sh.audio.music(&music);
            }
            TransitionMid::Switch(next) => {
                self.game = next;
                self.ui.set_hud_visible(true);
                self.sh.save_soon();
            }
        }
        self.after_call();
    }

    /// What Java does synchronously through callbacks: windows the game asked for, and inventory redraws.
    fn after_call(&mut self) {
        if self.world.core.inventory_dirty {
            self.world.core.inventory_dirty = false;
            self.refresh_inventory();
        }
        for request in std::mem::take(&mut self.sh.requests) {
            match request {
                Request::OpenTrade => self.open_trade(),
                Request::OpenCrafting => {
                    if !self.ui.inventory_open() {
                        self.show_inventory();
                    }
                }
            }
        }
        if self.sh.transition.at >= 0.0 {
            self.run();
        }
    }

    // ------------------------------------------------------------------ drawing

    fn draw_canvas(&mut self) {
        let (w, h) = (self.canvas.width(), self.canvas.height());
        if w < 2.0 || h < 2.0 || self.disposed {
            return;
        }
        let mut canvas = std::mem::replace(&mut self.canvas, Canvas::new(0.0, 0.0));
        if let Some(mut g) = canvas.graphics() {
            self.paint(&mut g, w, h);
        }
        self.canvas = canvas;
        self.after_call();
    }

    fn paint(&mut self, g: &mut GraphicsContext, w: f64, h: f64) {
        g.set_image_smoothing(false);
        g.save();
        if self.sh.shake > 0.0 {
            let x = (self.sh.random.next_double() - 0.5) * self.sh.shake;
            let y = (self.sh.random.next_double() - 0.5) * self.sh.shake;
            g.translate(x, y);
        }
        let at = self.sh.transition.at;
        if !self.shown || (at >= 0.0 && at < 1.0 && self.sh.transition.from_nothing) || (at >= 1.0 && self.to_nothing) {
            g.clear_rect(-20.0, -20.0, w + 40.0, h + 40.0);
            if !self.shown {
                g.restore();
                return;
            }
        } else {
            let time = self.time;
            current!(self, game => game.render(&mut self.sh, g, w, h, time));
        }
        for p in &self.sh.particles {
            g.set_global_alpha(f64::min(1.0, p.life / 0.3));
            g.set_fill(p.color);
            g.fill_rect(roundf(p.x), roundf(p.y), p.size, p.size);
        }
        g.set_global_alpha(1.0);
        g.restore();
        if self.sh.flash > 0.0 {
            if let Some(color) = self.sh.flash_color {
                g.set_fill(color.derive_color(0.0, 1.0, 1.0, f64::min(1.0, self.sh.flash)));
                g.fill_rect(0.0, 0.0, w, h);
            }
        }
        // soft vignette so the scene sits in the card
        g.set_fill(RadialGradient::new(
            w / 2.0,
            h / 2.0,
            f64::max(w, h) * 0.75,
            false,
            CycleMethod::NoCycle,
            &[Stop::new(0.6, Color::TRANSPARENT), Stop::new(1.0, Color::rgba(0, 0, 0, 0.35))],
        ));
        g.fill_rect(0.0, 0.0, w, h);
        if self.sh.transition.at >= 0.0 {
            self.draw_transition(g, w, h);
        }
    }

    /// A wave of pixels: squares grow in from one corner, cover the card, the next game's name flashes up in pixels,
    /// then the squares shrink away from the other corner.
    fn draw_transition(&mut self, g: &mut GraphicsContext, w: f64, h: f64) {
        let transition = self.sh.transition.at;
        let cs = f64::max(16.0, roundf(f64::min(w, h) / 22.0));
        let nx = (w / cs).ceil() as i32 + 1;
        let ny = (h / cs).ceil() as i32 + 1;
        let cover = transition < 1.0;
        let p = if cover { transition } else { transition - 1.0 };
        let (bg, accent) = (self.sh.backdrop.background(), self.sh.backdrop.accent());
        let dark = crate::backdrop::mix(bg, Color::BLACK, 0.35);
        let mid = crate::backdrop::mix(bg, accent, 0.25);
        let hot = accent;
        let spark = Color::web("#FF8A8F");
        for i in 0..nx {
            for j in 0..ny {
                let diag = if cover { (i + j) as f64 / (nx + ny) as f64 } else { 1.0 - (i + j) as f64 / (nx + ny) as f64 };
                let jitter = crate::world::hash(self.sh.transition.seed, i as i64 * 7919 + j as i64);
                let delay = diag * 0.55 + jitter * 0.18;
                let local = f64::max(0.0, f64::min(1.0, (p - delay) / 0.27));
                let size = if cover { local } else { 1.0 - local };
                if size <= 0.001 {
                    continue;
                }
                let s = roundf(cs * size);
                let x = i as f64 * cs + (cs - s) / 2.0;
                let y = j as f64 * cs + (cs - s) / 2.0;
                let edge = if cover { local } else { 1.0 - local };
                let c = if edge < 0.55 && edge > 0.05 {
                    if jitter < 0.25 {
                        spark
                    } else {
                        hot
                    }
                } else if jitter < 0.6 {
                    dark
                } else if jitter < 0.9 {
                    mid
                } else {
                    crate::backdrop::mix(dark, hot, 0.35)
                };
                g.set_fill(c);
                g.fill_rect(x.floor(), y.floor(), s.ceil(), s.ceil());
            }
        }
        // the name of what's coming, in big pixel letters while the screen is covered
        let title = self.sh.transition.title.clone().unwrap_or_else(|| game_title(self.game).to_string());
        let near = if self.to_nothing { 0.0 } else { 1.0 - f64::min(1.0, (transition - 1.0).abs() / 0.35) };
        if near > 0.0 {
            let size = f64::max(26.0, f64::min(64.0, h / 7.0));
            let y = h / 2.0 + size * 0.35 + (1.0 - near) * 10.0;
            g.set_global_alpha(near);
            shared::label_c(g, &title, w / 2.0 + 3.0, y + 3.0, size, Color::rgba(0, 0, 0, 0.6), true);
            shared::label_c(g, &title, w / 2.0, y, size, Color::web("#F4EFEE"), true);
            g.set_global_alpha(1.0);
        }
    }

    /// The game canvas (without the menus), for the gate and for hosts that composite it themselves.
    pub fn canvas(&mut self) -> &mut Canvas {
        &mut self.canvas
    }

    /// Draws the whole arcade - the game canvas, HUD buttons, menus, tooltips - with its top left at (0, 0).
    pub fn draw(&mut self, target: &velo_canvas::skia_safe::Canvas) {
        if self.disposed {
            return;
        }
        if let Some(image) = self.canvas.image() {
            target.draw_image(image, (0, 0), None);
        }
        ui::draw(self, target);
    }

    // ------------------------------------------------------------------ games

    /// Velo World's window for the map trader and merchants.
    pub fn open_trade(&mut self) {
        self.world.release_all();
        self.ui.open_trade(&self.world);
    }

    fn close_trade(&mut self) {
        if self.ui.trade_open() {
            self.ui.hide_trade();
            self.sh.play1("close");
        }
    }

    fn switch_to(&mut self, next: usize) {
        if next == self.game || self.sh.transition.at >= 0.0 {
            self.close_overlays(true);
            return;
        }
        self.close_overlays(true);
        self.world.release_all();
        self.sh.play1("whoosh");
        let music = match next {
            SNAKE => self.snake.music(),
            BLOCKS => self.blocks.music(),
            _ => self.world.music(),
        };
        self.sh.audio.music(&music);
        self.start_transition(Some(game_title(next).to_string()), Some(TransitionMid::Switch(next)));
    }

    fn input(&mut self) {
        self.idle_for = 0.0;
    }

    // ------------------------------------------------------------------ mouse

    fn canvas_mouse(&mut self, e: MouseEvent) {
        if !self.sh.playing || self.ui.overlay_open() || self.sh.transition.at >= 0.0 {
            return;
        }
        if e.kind == MouseKind::Pressed || e.kind == MouseKind::Dragged {
            self.input();
        }
        if e.kind == MouseKind::Exited {
            self.world.release_all();
            return;
        }
        current!(self, g => g.mouse(&mut self.sh, e));
        self.after_call();
    }

    /// Pointer events over the arcade, in its own coordinates. `Exited` when the pointer leaves it.
    pub fn mouse(&mut self, e: MouseEvent) {
        if self.disposed {
            return;
        }
        if matches!(e.kind, MouseKind::Moved | MouseKind::Dragged) {
            self.ui.move_cursor(e.x, e.y);
        }
        if !self.sh.playing {
            return;
        }
        match ui::route(self, e) {
            ui::Route::Canvas => self.canvas_mouse(e),
            // the pointer moved from the game onto a control
            ui::Route::LeftCanvas => self.canvas_mouse(MouseEvent { kind: MouseKind::Exited, button: MouseButton::None, ..e }),
            ui::Route::Handled => {}
        }
        // a control that closed under the pointer (Resume, Leave): JavaFX tells the game the pointer entered it
        if e.kind == MouseKind::Released && ui::entered_canvas(self, e.x, e.y) {
            self.canvas_mouse(MouseEvent { kind: MouseKind::Other, ..e });
        }
        self.after_call();
    }

    /// Mouse wheel at (x, y); `delta_y` as in JavaFX (positive = up, 40 per notch).
    pub fn scroll(&mut self, x: f64, y: f64, delta_y: f64) {
        if self.disposed || !self.sh.playing {
            return;
        }
        if self.ui.overlay_open() {
            self.ui.scroll(self.width, self.height, x, y, delta_y);
            return;
        }
        self.input();
        current!(self, g => g.scroll(&mut self.sh, delta_y));
        self.after_call();
    }

    // ------------------------------------------------------------------ HUD, menu, inventory

    /// Takes the whole window (no-op when it already does).
    pub fn enter_fullscreen(&mut self) {
        if !self.fullscreen {
            self.toggle_fullscreen();
        }
    }

    pub fn toggle_fullscreen(&mut self) {
        self.fullscreen = !self.fullscreen;
        self.sh.play1(if self.fullscreen { "open" } else { "close" });
        self.events.push(HostEvent::FullscreenChanged(self.fullscreen));
        if self.ui.menu_open() {
            self.build_menu();
        }
    }

    fn close_overlays(&mut self, sound: bool) {
        if self.ui.menu_open() {
            self.ui.hide_menu();
            if sound {
                self.sh.play1("close");
            }
        }
        if self.ui.inventory_open() {
            self.return_cursor();
            self.ui.hide_inventory();
        }
    }

    pub fn toggle_menu(&mut self) {
        self.ui.create_menu_layer();
        if self.ui.menu_open() {
            self.ui.hide_menu();
            self.sh.play1("close");
            return;
        }
        if self.ui.inventory_open() {
            self.return_cursor();
            self.ui.hide_inventory();
        }
        self.world.release_all();
        self.build_menu();
        self.ui.show_menu();
        self.sh.play1("open");
    }

    fn build_menu(&mut self) {
        let content = ui::MenuContent {
            fullscreen: self.fullscreen,
            world: self.game == WORLD,
            game: self.game,
            confirm_reset: false,
            friendly_fire: if self.game == WORLD && self.world.in_party() {
                Some((self.world.friendly_fire, self.world.can_set_friendly_fire()))
            } else {
                None
            },
        };
        self.ui.build_menu(content);
    }

    /// A fresh round of Snake / Blockfall (keeps the best score).
    fn replace(&mut self, which: usize) {
        let mut keep = Object::new();
        if which == SNAKE {
            self.snake.save(&mut keep);
            self.snake = SnakeGame::new();
            let _ = self.snake.load(&mut self.sh, &keep);
            self.game = SNAKE;
        } else {
            self.blocks.save(&mut keep);
            self.blocks = BlockfallGame::new(&mut self.sh);
            let _ = self.blocks.load(&mut self.sh, &keep);
            self.game = BLOCKS;
        }
    }

    fn reset_button(&mut self) {
        let world = self.game == WORLD;
        if !self.ui.confirm_reset() && world {
            self.ui.ask_confirm_reset();
            self.sh.play1("click");
            return;
        }
        if world {
            self.world.new_world(java::nano_time());
            self.after_call();
        } else {
            self.replace(self.game);
        }
        self.toggle_menu();
        self.start_transition(Some(game_title(self.game).to_string()), None);
        self.sh.play1("whoosh");
        self.sh.save_soon();
    }

    pub fn toggle_inventory(&mut self) {
        if self.ui.inventory_open() {
            self.return_cursor();
            self.ui.hide_inventory();
            self.sh.play1("close");
            return;
        }
        self.show_inventory();
        self.sh.play1("open");
    }

    fn show_inventory(&mut self) {
        self.ui.create_inventory_layer();
        self.world.release_all();
        self.refresh_inventory();
        self.ui.show_inventory();
        // (a window opened by right-clicking a bench: its "open" sound came with the click)
        self.after_inventory();
    }

    fn after_inventory(&mut self) {
        if self.world.core.inventory_dirty {
            self.world.core.inventory_dirty = false;
            self.refresh_inventory();
        }
    }

    fn refresh_inventory(&mut self) {
        self.ui.refresh_inventory(&self.world);
    }

    fn click_slot(&mut self, slot: usize, right: bool) {
        if slot >= SLOTS {
            return;
        }
        let id = self.world.ids[slot];
        let count = self.world.counts[slot];
        let (cursor_id, cursor_count) = self.ui.cursor();
        let (mut cid, mut ccount) = (cursor_id, cursor_count);
        if ccount == 0 {
            if count == 0 {
                return;
            }
            let take = if right { (count + 1) / 2 } else { count };
            cid = id;
            ccount = take;
            self.world.core.counts[slot] -= take;
            if self.world.counts[slot] == 0 {
                self.world.core.ids[slot] = 0;
            }
        } else if count == 0 || id == cid {
            let room = items::max_stack(cid) - count;
            let put = room.min(if right { 1 } else { ccount });
            if put <= 0 {
                return;
            }
            self.world.core.ids[slot] = cid;
            self.world.core.counts[slot] = count + put;
            ccount -= put;
        } else if !right {
            self.world.core.ids[slot] = cid;
            self.world.core.counts[slot] = ccount;
            cid = id;
            ccount = count;
        }
        if ccount == 0 {
            cid = 0;
        }
        self.ui.set_cursor(cid, ccount);
        self.sh.play("click", 0.5, 1.3);
        self.refresh_inventory();
    }

    fn return_cursor(&mut self) {
        let (id, count) = self.ui.cursor();
        self.ui.set_cursor(0, 0);
        if count > 0 {
            self.world.core.give(&mut self.sh, id, count);
            self.after_inventory();
        }
    }

    fn inventory_scrim(&mut self) {
        let (id, count) = self.ui.cursor();
        if count > 0 {
            self.world.core.drop_stack(&mut self.sh, id, count);
            self.ui.set_cursor(0, 0);
            self.refresh_inventory();
        } else {
            self.toggle_inventory();
        }
    }

    fn click_recipe(&mut self, index: usize) {
        let Some(recipe) = items::recipes().get(index) else { return };
        if self.world.core.craft(&mut self.sh, recipe) {
            self.world.core.inventory_dirty = false;
            self.refresh_inventory();
        } else {
            self.sh.play1("turn");
        }
    }

    fn click_buy(&mut self, index: usize) {
        let Some(trade) = self.world.shop.get(index).cloned() else { return };
        if self.world.core.buy(&mut self.sh, &trade) {
            self.after_inventory();
            self.ui.fill_trade(&self.world);
        }
    }

    // ------------------------------------------------------------------ saving

    fn file(&self) -> PathBuf {
        self.root.join("arcade.json")
    }

    fn load(&mut self) {
        self.loaded = true;
        if self.tour {
            return;
        }
        let file = self.file();
        if !file.exists() {
            return;
        }
        if let Err(e) = self.try_load(&file) {
            velo_core::log::info(format!("Arcade save unreadable, starting fresh: {e}"));
        }
        self.after_call();
    }

    fn try_load(&mut self, file: &std::path::Path) -> Result<(), String> {
        let text = std::fs::read_to_string(file).map_err(|e| e.to_string())?;
        let input = gson::parse_object(&text)?;
        let a = &self.sh.audio;
        let music = if input.has("musicVolume") {
            input.double("musicVolume")? as f32
        } else if input.has("music") && !input.bool("music")? {
            0.0
        } else {
            0.35
        };
        a.set_music_volume(music);
        let sound = if input.has("soundVolume") {
            input.double("soundVolume")? as f32
        } else if input.has("sounds") && !input.bool("sounds")? {
            0.0
        } else {
            0.5
        };
        a.set_sfx_volume(sound);
        a.set_music_on(music > 0.001);
        a.set_sfx_on(sound > 0.001);
        if input.has("world") {
            let world = input.object("world")?.clone();
            self.world.load(&mut self.sh, &world)?;
        }
        self.snake.load(&mut self.sh, &input)?;
        self.blocks.load(&mut self.sh, &input)?;
        let last = if input.has("game") { input.str("game")?.to_string() } else { "world".into() };
        self.game = match last.as_str() {
            "snake" => SNAKE,
            "blocks" => BLOCKS,
            _ => WORLD,
        };
        Ok(())
    }

    /// The save as it goes to arcade.json.
    pub fn save_object(&mut self) -> Object {
        let mut out = Object::new();
        out.add("game", current!(self, g => g.id()));
        out.add("music", self.sh.audio.music_on());
        out.add("sounds", self.sh.audio.sfx_on());
        out.add("musicVolume", self.sh.audio.music_volume());
        out.add("soundVolume", self.sh.audio.sfx_volume());
        let mut w = Object::new();
        self.world.save(&mut w);
        out.add("world", w);
        self.snake.save(&mut out);
        self.blocks.save(&mut out);
        out
    }

    pub fn save(&mut self) {
        if !self.loaded || self.disposed || self.tour {
            return;
        }
        self.sh.save_delay = -1.0;
        let out = self.save_object().to_string();
        let file = self.file();
        let written = (|| -> std::io::Result<()> {
            std::fs::create_dir_all(&self.root)?;
            let tmp = file.with_file_name("arcade.json.tmp");
            std::fs::write(&tmp, out)?;
            std::fs::rename(&tmp, &file)
        })();
        if let Err(e) = written {
            velo_core::log::info(format!("Arcade save failed: {e}"));
        }
    }

    /// For tests and the gate: loads arcade.json now (normally part of the first `start`).
    pub fn load_now(&mut self) {
        if !self.loaded {
            self.load();
        }
    }

    /// For the gate: `start` without opening audio output or the opening wave.
    pub fn gate_play(&mut self) {
        self.shown = true;
        self.sh.playing = true;
        self.loaded = true;
        self.sh.audio.force_running();
        self.run();
    }

    pub fn gate_switch(&mut self, next: usize) {
        self.switch_to(next);
        self.after_call();
    }

    pub fn gate_click_slot(&mut self, slot: usize, right: bool) {
        self.click_slot(slot, right);
        self.after_call();
    }

    pub fn gate_click_recipe(&mut self, index: usize) {
        self.click_recipe(index);
        self.after_call();
    }

    pub fn gate_buy(&mut self, index: usize) {
        self.click_buy(index);
        self.after_call();
    }

    /// The whole state after a tick, in the format of gate/world/GameGate.java.
    pub fn gate_dump(&mut self, out: &mut String) {
        use crate::gate_fmt::{b, d, fnv, list};
        use std::fmt::Write;
        let id = current!(self, g => g.id());
        let sh = &self.sh;
        let _ = writeln!(
            out,
            "A time={} shown={} playing={} full={} game={} idle={} settle={} out={} save={} timer={}",
            d(self.time),
            b(self.shown),
            b(sh.playing),
            b(self.fullscreen),
            id,
            d(self.idle_for),
            d(self.settle),
            b(self.to_nothing),
            d(sh.save_delay),
            b(self.timer_running)
        );
        let x = &sh.transition;
        let _ = writeln!(out, "X at={} nothing={} title={} seed={}", d(x.at), b(x.from_nothing), x.title.as_deref().unwrap_or("-"), x.seed);
        let accent = sh.backdrop.current_accent();
        let _ = writeln!(
            out,
            "S shake={} flash={} rnd={} track={} trees={} tint={},{},{}",
            d(sh.shake),
            d(sh.flash),
            sh.random.state(),
            sh.audio.track(),
            d(sh.backdrop.trees),
            d(accent.get_red()),
            d(accent.get_green()),
            d(accent.get_blue())
        );
        let particles: String = sh
            .particles
            .iter()
            .map(|p| {
                format!(
                    "{} {} {} {} {} {} {} {} {} {} {};",
                    d(p.x),
                    d(p.y),
                    d(p.vx),
                    d(p.vy),
                    d(p.size),
                    d(p.life),
                    d(p.gravity),
                    d(p.color.get_red()),
                    d(p.color.get_green()),
                    d(p.color.get_blue()),
                    d(p.color.get_opacity())
                )
            })
            .collect();
        let _ = writeln!(out, "P {} {:x}", sh.particles.len(), fnv(&particles));
        let voices = sh.audio.drain_voices();
        let _ = writeln!(out, "V {}", list(voices.iter().map(|v| format!("{}:{}:{:08x}", v.0, d(v.1), v.2.to_bits()))));
        self.world.gate_dump(out);
        self.snake.dump(out);
        self.blocks.dump(out);
    }

    pub fn gate_canvas_mouse(&mut self, e: MouseEvent) {
        self.canvas_mouse(e);
    }

    pub fn gate_canvas_scroll(&mut self, delta_y: f64) {
        if self.sh.playing && !self.ui.overlay_open() {
            self.input();
            current!(self, g => g.scroll(&mut self.sh, delta_y));
            self.after_call();
        }
    }

    pub fn gate_after_call(&mut self) {
        self.after_call();
    }
}
