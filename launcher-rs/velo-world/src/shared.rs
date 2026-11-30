//! What `Arcade` gives the games: audio, the sky, the player's skin, particles, screen shake and flash, the text
//! helper, and the requests a game makes of the shell (travel, trade window, crafting window).

use crate::audio::ChipAudio;
use crate::backdrop::Backdrop;
use crate::java::SplittableRandom;
use crate::skin_rig::SkinRig;
use std::rc::Rc;
use velo_canvas::{font, Color, Font, GraphicsContext, TextAlignment};

/// The keys the games use (JavaFX `KeyCode` names).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Key {
    A,
    B,
    C,
    D,
    E,
    F,
    I,
    Q,
    S,
    W,
    X,
    Up,
    Down,
    Left,
    Right,
    Space,
    Enter,
    Escape,
    Tab,
    F11,
    /// DIGIT0 .. DIGIT9
    Digit(u8),
    Other,
}

impl Key {
    /// WASD / arrow keys: what wakes the arcade on Home.
    pub fn is_start_key(self) -> bool {
        matches!(self, Key::W | Key::A | Key::S | Key::D | Key::Up | Key::Down | Key::Left | Key::Right)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MouseButton {
    None,
    Primary,
    Secondary,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MouseKind {
    Pressed,
    Released,
    Moved,
    Dragged,
    Exited,
    Other,
}

#[derive(Debug, Clone, Copy)]
pub struct MouseEvent {
    pub kind: MouseKind,
    pub x: f64,
    pub y: f64,
    pub button: MouseButton,
}

pub struct Particle {
    pub x: f64,
    pub y: f64,
    pub vx: f64,
    pub vy: f64,
    pub size: f64,
    pub life: f64,
    pub gravity: f64,
    pub color: Color,
}

/// What a game asks the shell to do (the shell acts on it right after the game's update / input call).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Request {
    OpenTrade,
    OpenCrafting,
}

/// What runs when the pixel wave covers the screen.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransitionMid {
    /// Velo World going through a gate.
    Travel(TravelTo),
    /// Another mini game takes over: 0 world, 1 Snake, 2 Blockfall.
    Switch(usize),
}

/// The pixel wave of `Arcade` (kept here so a game can start it in the middle of its update, as in Java).
#[derive(Debug, Clone)]
pub struct Transition {
    /// -1 = none, 0..1 covering, 1..2 uncovering.
    pub at: f64,
    pub from_nothing: bool,
    pub mid: Option<TransitionMid>,
    pub title: Option<String>,
    pub seed: i64,
}

/// What `mid` did in Java's `travel(title, Runnable mid)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TravelTo {
    Dungeon(usize),
    BackToWorld(usize),
}

pub struct Shared {
    pub audio: ChipAudio,
    pub backdrop: Backdrop,
    pub rig: Option<Rc<SkinRig>>,
    pub particles: Vec<Particle>,
    pub shake: f64,
    pub flash_color: Option<Color>,
    pub flash: f64,
    pub random: SplittableRandom,
    pub playing: bool,
    pub save_delay: f64,
    pub requests: Vec<Request>,
    pub transition: Transition,
}

impl Shared {
    pub fn new(accent: Color, background: Color) -> Shared {
        register_fonts();
        // field initialisers of Arcade run first: audio, then `random`
        let audio = ChipAudio::new();
        let random = SplittableRandom::unseeded();
        Shared {
            audio,
            backdrop: Backdrop::new(accent, background),
            rig: None,
            particles: Vec::new(),
            shake: 0.0,
            flash_color: None,
            flash: 0.0,
            random,
            playing: false,
            save_delay: -1.0,
            requests: Vec::new(),
            transition: Transition { at: -1.0, from_nothing: false, mid: None, title: None, seed: 0 },
        }
    }

    /// `startTransition(title, mid)`
    pub fn start_transition(&mut self, title: Option<String>, mid: Option<TransitionMid>) {
        self.transition.at = 0.0;
        self.transition.mid = mid;
        self.transition.title = title;
        self.transition.seed = self.random.next_long();
    }

    /// `travel(title, mid)`: Velo World going through a gate (the caller has released its keys).
    pub fn travel(&mut self, title: String, to: TravelTo) {
        self.play1("whoosh");
        self.start_transition(Some(title), Some(TransitionMid::Travel(to)));
    }

    pub fn particle(&mut self, x: f64, y: f64, vx: f64, vy: f64, color: Color, size: f64, gravity: f64, life: f64) {
        if self.particles.len() > 400 {
            return;
        }
        self.particles.push(Particle { x, y, vx, vy, size, life, gravity, color });
    }

    pub fn burst(&mut self, x: f64, y: f64, color: Color, n: i32, gravity: f64) {
        for _ in 0..n {
            let angle = self.random.next_double() * std::f64::consts::PI * 2.0;
            let speed = 40.0 + self.random.next_double() * 160.0;
            let size = 2 + self.random.next_int(4);
            let life = 0.4 + self.random.next_double() * 0.5;
            self.particle(x, y, crate::fdlibm::cos(angle) * speed, crate::fdlibm::sin(angle) * speed - if gravity > 0.0 { 80.0 } else { 0.0 }, color, size as f64, gravity, life);
        }
    }

    pub fn shake(&mut self, amount: f64) {
        self.shake = f64::max(self.shake, amount);
    }

    pub fn flash(&mut self, color: Color) {
        self.flash_color = Some(color);
        self.flash = 1.0;
    }

    pub fn save_soon(&mut self) {
        self.save_delay = 0.5;
    }

    /// `audio.play(name, volume, pitch)`
    pub fn play(&self, name: &str, volume: f32, pitch: f64) {
        self.audio.play_with(name, volume, pitch);
    }

    pub fn play1(&self, name: &str) {
        self.audio.play(name);
    }

    pub fn rig(&self) -> Rc<SkinRig> {
        self.rig.clone().unwrap_or_else(default_rig)
    }
}

thread_local! {
    static FALLBACK: std::cell::RefCell<Option<Rc<SkinRig>>> = const { std::cell::RefCell::new(None) };
}

/// The stand-in skin (a dark hoodie), made once.
pub fn default_rig() -> Rc<SkinRig> {
    FALLBACK.with(|f| f.borrow_mut().get_or_insert_with(|| Rc::new(SkinRig::from(None, false))).clone())
}

/// The launcher bundles Monocraft; so do we.
pub fn register_fonts() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        font::register("Monocraft", false, include_bytes!("../assets/Monocraft-Regular.ttf"));
        font::register("Monocraft", true, include_bytes!("../assets/Monocraft-Bold.ttf"));
    });
}

// text in Monocraft with a hard 1px shadow
pub fn text(g: &mut GraphicsContext, text: &str, x: f64, y: f64, size: f64, color: Color, align: TextAlignment, bold: bool) {
    g.set_font(Font::weighted("Monocraft", bold, size));
    g.set_text_align(align);
    g.set_fill(Color::rgba(0, 0, 0, 0.55 * color.get_opacity()));
    g.fill_text(text, x + 1.0, y + 1.0);
    g.set_fill(color);
    g.fill_text(text, x, y);
    g.set_text_align(TextAlignment::Left);
}

/// `label(g, text, x, y, size, color, right)`
pub fn label(g: &mut GraphicsContext, t: &str, x: f64, y: f64, size: f64, color: Color, right: bool) {
    text(g, t, x, y, size, color, if right { TextAlignment::Right } else { TextAlignment::Left }, false);
}

/// `label(g, text, x, y, size, color, center, unused)`
pub fn label_c(g: &mut GraphicsContext, t: &str, x: f64, y: f64, size: f64, color: Color, center: bool) {
    text(g, t, x, y, size, color, if center { TextAlignment::Center } else { TextAlignment::Left }, false);
}

/// `label(g, text, x, y, size, color, right, center, bold)`
pub fn label_rcb(g: &mut GraphicsContext, t: &str, x: f64, y: f64, size: f64, color: Color, right: bool, center: bool, bold: bool) {
    let align = if right {
        TextAlignment::Right
    } else if center {
        TextAlignment::Center
    } else {
        TextAlignment::Left
    };
    text(g, t, x, y, size, color, align, bold);
}

/// The centred title card for start / game over screens.
pub fn banner(g: &mut GraphicsContext, sh: &Shared, time: f64, w: f64, h: f64, title: &str, line: &str, hint: &str) {
    let bw = f64::min(w - 40.0, 420.0);
    let bh = 128.0;
    let x = (w - bw) / 2.0;
    let y = (h - bh) / 2.0;
    g.set_fill(Color::rgba(10, 7, 8, 0.86));
    g.fill_round_rect(x, y, bw, bh, 16.0, 16.0);
    g.set_stroke(crate::backdrop::mix(sh.backdrop.background(), sh.backdrop.accent(), 0.5));
    g.set_line_width(2.0);
    g.stroke_round_rect(x, y, bw, bh, 16.0, 16.0);
    label_c(g, title, w / 2.0, y + 44.0, 28.0, Color::web("#F4EFEE"), true);
    label_c(g, line, w / 2.0, y + 74.0, 13.0, Color::web("#C9B9B6"), true);
    let blink = 0.55 + 0.45 * (time * 4.0).sin();
    label_c(g, hint, w / 2.0, y + 102.0, 12.0, Color::web_a("#FF6B6F", blink), true);
}
