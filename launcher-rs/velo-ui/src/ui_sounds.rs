//! Port of `ui/UiSounds`: the interface sounds. Clips are decoded off the UI thread when first played; a machine
//! without audio stays quiet. The audio device is let go after 30 s without a sound (no audio threads, buffers and
//! decoded clips while nobody clicks) and opened again when the mouse moves over the window.

use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::mpsc;
use std::sync::OnceLock;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use velo_core::env::Env;

use crate::event::{EventType, MouseButton};
use crate::node::{Cursor, Kind, LabeledKind, NodeId};
use crate::ui::{Ui, WindowId};

const FILES: &[(&str, &[u8])] = &[
    ("back", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/back.wav") as &[u8]),
    ("back_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/back_1.wav") as &[u8]),
    ("back_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/back_2.wav") as &[u8]),
    ("back_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/back_3.wav") as &[u8]),
    ("back_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/back_4.wav") as &[u8]),
    ("click", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/click.wav") as &[u8]),
    ("click_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/click_1.wav") as &[u8]),
    ("click_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/click_2.wav") as &[u8]),
    ("click_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/click_3.wav") as &[u8]),
    ("click_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/click_4.wav") as &[u8]),
    ("confirm", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/confirm.wav") as &[u8]),
    ("confirm_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/confirm_1.wav") as &[u8]),
    ("confirm_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/confirm_2.wav") as &[u8]),
    ("confirm_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/confirm_3.wav") as &[u8]),
    ("confirm_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/confirm_4.wav") as &[u8]),
    ("drag", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drag.wav") as &[u8]),
    ("drag_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drag_1.wav") as &[u8]),
    ("drag_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drag_2.wav") as &[u8]),
    ("drag_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drag_3.wav") as &[u8]),
    ("drag_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drag_4.wav") as &[u8]),
    ("drop", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drop.wav") as &[u8]),
    ("drop_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drop_1.wav") as &[u8]),
    ("drop_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drop_2.wav") as &[u8]),
    ("drop_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drop_3.wav") as &[u8]),
    ("drop_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/drop_4.wav") as &[u8]),
    ("error", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/error.wav") as &[u8]),
    ("hover", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/hover.wav") as &[u8]),
    ("hover_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/hover_1.wav") as &[u8]),
    ("hover_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/hover_2.wav") as &[u8]),
    ("hover_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/hover_3.wav") as &[u8]),
    ("hover_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/hover_4.wav") as &[u8]),
    ("launch", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/launch.wav") as &[u8]),
    ("launcher_start", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/launcher_start.wav") as &[u8]),
    ("menu_close", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/menu_close.wav") as &[u8]),
    ("menu_open", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/menu_open.wav") as &[u8]),
    ("notify", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/notify.wav") as &[u8]),
    ("page", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/page.wav") as &[u8]),
    ("page_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/page_1.wav") as &[u8]),
    ("page_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/page_2.wav") as &[u8]),
    ("page_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/page_3.wav") as &[u8]),
    ("page_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/page_4.wav") as &[u8]),
    ("slider", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/slider.wav") as &[u8]),
    ("slider_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/slider_1.wav") as &[u8]),
    ("slider_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/slider_2.wav") as &[u8]),
    ("slider_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/slider_3.wav") as &[u8]),
    ("slider_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/slider_4.wav") as &[u8]),
    ("tab", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/tab.wav") as &[u8]),
    ("tab_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/tab_1.wav") as &[u8]),
    ("tab_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/tab_2.wav") as &[u8]),
    ("tab_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/tab_3.wav") as &[u8]),
    ("tab_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/tab_4.wav") as &[u8]),
    ("toggle_off", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_off.wav") as &[u8]),
    ("toggle_off_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_off_1.wav") as &[u8]),
    ("toggle_off_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_off_2.wav") as &[u8]),
    ("toggle_off_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_off_3.wav") as &[u8]),
    ("toggle_off_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_off_4.wav") as &[u8]),
    ("toggle_on", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_on.wav") as &[u8]),
    ("toggle_on_1", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_on_1.wav") as &[u8]),
    ("toggle_on_2", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_on_2.wav") as &[u8]),
    ("toggle_on_3", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_on_3.wav") as &[u8]),
    ("toggle_on_4", include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/sounds/toggle_on_4.wav") as &[u8]),
];

/// -9 dB under the files' own level (`MASTER_GAIN`).
const GAIN: f32 = 0.354_813_4;

enum Command {
    Play(&'static str),
    Startup,
    /// The mouse moved: open the device now, so the next sound is not late.
    Warm,
}

static AUDIO: OnceLock<mpsc::Sender<Command>> = OnceLock::new();
/// The device is open (or opening): no `Warm` needed.
static OPEN: AtomicBool = AtomicBool::new(true);
/// Silence after which the device is let go.
const CLOSE_AFTER: Duration = Duration::from_secs(30);
/// A missing device is looked for again at most this often.
const RETRY_AFTER: Duration = Duration::from_secs(30);

thread_local! {
    static ENV: RefCell<Option<Env>> = const { RefCell::new(None) };
    static PREFS: Cell<Option<(Instant, bool)>> = const { Cell::new(None) };
}

/// The main take of `name` and its extra takes (`name_1`..`name_4`).
pub fn takes(name: &str) -> Vec<&'static str> {
    FILES
        .iter()
        .map(|f| f.0)
        .filter(|f| *f == name || f.strip_prefix(name).and_then(|r| r.strip_prefix('_')).is_some_and(|r| r.len() == 1 && r.chars().all(|c| c.is_ascii_digit())))
        .collect()
}

/// Loads the clips in the background (call once at startup).
pub fn preload() {
    if std::env::var_os("VELO_UI_HEADLESS").is_some() || AUDIO.get().is_some() {
        return;
    }
    let (send, receive) = mpsc::channel();
    if AUDIO.set(send).is_ok() {
        let _ = std::thread::Builder::new().name("velo-ui-sounds".into()).spawn(move || audio_thread(receive));
    }
}

type Clip = rodio::source::Buffered<rodio::Decoder<std::io::Cursor<&'static [u8]>>>;

fn audio_thread(receive: mpsc::Receiver<Command>) {
    use rodio::Source;
    let mut device: Option<(rodio::OutputStream, rodio::OutputStreamHandle)> = None;
    let mut failed: Option<Instant> = None;
    let mut open = |device: &mut Option<(rodio::OutputStream, rodio::OutputStreamHandle)>| {
        if device.is_none() && failed.is_none_or(|t| t.elapsed() >= RETRY_AFTER) {
            // no audio device: the launcher just stays quiet
            match rodio::OutputStream::try_default() {
                Ok(d) => {
                    *device = Some(d);
                    failed = None;
                }
                Err(_) => failed = Some(Instant::now()),
            }
        }
        OPEN.store(true, Ordering::Relaxed);
    };
    // open at once: the startup bloom follows right away
    open(&mut device);
    let mut clips: HashMap<&'static str, Clip> = HashMap::new();
    let mut playing: HashMap<&'static str, rodio::Sink> = HashMap::new();
    let mut last: HashMap<String, &'static str> = HashMap::new();
    let mut seed = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(1, |d| d.subsec_nanos() as u64 | 1);
    loop {
        let command = if device.is_some() {
            match receive.recv_timeout(CLOSE_AFTER) {
                Ok(c) => c,
                Err(mpsc::RecvTimeoutError::Timeout) => {
                    playing.retain(|_, sink| !sink.empty());
                    if playing.is_empty() {
                        clips.clear();
                        device = None;
                        OPEN.store(false, Ordering::Relaxed);
                    }
                    continue;
                }
                Err(mpsc::RecvTimeoutError::Disconnected) => return,
            }
        } else {
            match receive.recv() {
                Ok(c) => c,
                Err(_) => return,
            }
        };
        open(&mut device);
        let name = match command {
            Command::Play(name) => name,
            Command::Startup => "launcher_start",
            Command::Warm => continue,
        };
        let Some((_, handle)) = device.as_ref() else { continue };
        // a different take each time, never the same twice in a row
        let mut all = takes(name);
        if let Some(previous) = last.get(name).filter(|_| all.len() > 1) {
            all.retain(|t| t != previous);
        }
        if all.is_empty() {
            continue;
        }
        seed ^= seed << 13;
        seed ^= seed >> 7;
        seed ^= seed << 17;
        let take = all[(seed % all.len() as u64) as usize];
        last.insert(name.to_string(), take);
        if !clips.contains_key(take) {
            let Some(bytes) = FILES.iter().find(|f| f.0 == take).map(|f| f.1) else { continue };
            let Ok(decoder) = rodio::Decoder::new(std::io::Cursor::new(bytes)) else { continue };
            clips.insert(take, decoder.buffered());
        }
        let Some(clip) = clips.get(take) else { continue };
        if let Ok(sink) = rodio::Sink::try_new(handle) {
            sink.set_volume(GAIN);
            sink.append(clip.clone());
            // replacing a sink stops the old take, like Clip.stop()
            playing.insert(take, sink);
        }
    }
}

/// The mouse is over the window: a closed device opens now (off the UI thread), before the next hover or click sound.
pub fn warm() {
    if !OPEN.load(Ordering::Relaxed) && on() {
        if let Some(audio) = AUDIO.get() {
            OPEN.store(true, Ordering::Relaxed);
            let _ = audio.send(Command::Warm);
        }
    }
}

fn on() -> bool {
    if let Some((at, value)) = PREFS.get() {
        if at.elapsed().as_millis() < 1000 {
            return value;
        }
    }
    let value = ENV.with(|e| e.borrow().as_ref().map_or(true, |env| velo_core::data::interface_prefs::get(env).sounds));
    PREFS.set(Some((Instant::now(), value)));
    value
}

/// Forget the cached "Interface sounds" setting (after saving it).
pub fn prefs_changed() {
    PREFS.set(None);
}

pub fn play(name: &'static str) {
    if !on() {
        return;
    }
    if let Some(audio) = AUDIO.get() {
        let _ = audio.send(Command::Play(name));
    }
}

pub fn startup() {
    if let (true, Some(audio)) = (on(), AUDIO.get()) {
        let _ = audio.send(Command::Startup);
    }
}

pub fn launch() {
    play("launch");
}
pub fn tab() {
    play("tab");
}
pub fn confirm() {
    play("confirm");
}
pub fn error() {
    play("error");
}
pub fn notify_soft() {
    play("notify");
}
pub fn menu_open() {
    play("menu_open");
}
pub fn menu_close() {
    play("menu_close");
}
pub fn drop() {
    play("drop");
}

#[derive(Clone, Copy, PartialEq)]
enum Pressable {
    No,
    Button(LabeledKind2),
    Menu,
    Combo,
}

#[derive(Clone, Copy, PartialEq)]
enum LabeledKind2 {
    Check,
    Toggle,
    Other,
}

fn kind_of(ui: &Ui, n: NodeId) -> Pressable {
    match ui.get(n).map(|x| &x.kind) {
        Some(Kind::Labeled(l)) => match l.kind {
            LabeledKind::Label | LabeledKind::Cell => Pressable::No,
            LabeledKind::Check => Pressable::Button(LabeledKind2::Check),
            // RadioButton extends ToggleButton
            LabeledKind::Toggle | LabeledKind::Radio => Pressable::Button(LabeledKind2::Toggle),
            _ => Pressable::Button(LabeledKind2::Other),
        },
        Some(Kind::Menu(_)) => Pressable::Menu,
        Some(Kind::Combo(_)) => Pressable::Combo,
        _ if ui.has_property(n, crate::pickers::COMBO_BASE) => Pressable::Combo,
        _ => Pressable::No,
    }
}

/// `install(scene)`: every button, switch, tile and dropdown in the window sounds. `env` finds the setting.
pub fn install(ui: &mut Ui, win: WindowId, env: Env) {
    ENV.with(|e| *e.borrow_mut() = Some(env));
    let root = ui.window_root(win);
    let last_hover = Rc::new(Cell::new(None::<Instant>));
    let last_click = Rc::new(Cell::new(None::<Instant>));
    ui.add_event_filter(root, EventType::MouseMoved, |_, _| warm());
    ui.add_event_filter(root, EventType::MouseEnteredTarget, move |ui, e| {
        let node = e.target;
        if ui.is_disabled(node) {
            return;
        }
        let kind = kind_of(ui, node);
        let pressable = matches!(kind, Pressable::Button(_) | Pressable::Menu | Pressable::Combo)
            || ui.has_on_mouse_clicked(node) && ui.get(node).is_some_and(|n| n.style.cursor == Some(Cursor::Hand));
        if pressable && last_hover.get().map_or(true, |t| t.elapsed().as_millis() > 70) {
            last_hover.set(Some(Instant::now()));
            play("hover");
        }
    });
    let click = last_click.clone();
    ui.add_event_filter(root, EventType::Action, move |ui, e| {
        if click.get().is_some_and(|t| t.elapsed().as_millis() < 40) {
            return; // one action, one sound
        }
        click.set(Some(Instant::now()));
        let target = e.target;
        let toggle = |ui: &Ui| if ui.is_selected(target) { "toggle_on" } else { "toggle_off" };
        match kind_of(ui, target) {
            Pressable::Button(LabeledKind2::Check | LabeledKind2::Toggle) => play(toggle(ui)),
            Pressable::Button(_) | Pressable::Menu => {
                let has = |c: &str| ui.has_class(target, c);
                if has("sidebar-nav") || has("nav-item") {
                    play("page");
                } else if has("topnav-tab") || has("segmented-button") || has("tw-nav-item") {
                    play("tab");
                } else {
                    play("click");
                }
            }
            _ => {}
        }
    });
    ui.add_event_filter(root, EventType::MousePressed, move |ui, e| {
        if e.button != MouseButton::Primary {
            return;
        }
        let mut at = Some(e.target);
        while let Some(n) = at {
            let kind = kind_of(ui, n);
            if matches!(kind, Pressable::Button(_)) || ui.is_disabled(n) {
                return;
            }
            if matches!(kind, Pressable::Combo | Pressable::Menu) || ui.has_on_mouse_clicked(n) {
                if last_click.get().map_or(true, |t| t.elapsed().as_millis() >= 40) {
                    last_click.set(Some(Instant::now()));
                    play("click");
                }
                return;
            }
            at = ui.parent(n);
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_sound_is_there_and_decodes() {
        for name in ["launcher_start", "hover", "click", "back", "toggle_on", "toggle_off", "slider", "tab", "page", "menu_open", "menu_close", "confirm", "error", "notify", "drag", "drop", "launch"] {
            assert!(takes(name).contains(&name), "{name} missing");
        }
        for (name, bytes) in FILES {
            assert!(rodio::Decoder::new(std::io::Cursor::new(*bytes)).is_ok(), "{name} does not decode");
        }
    }
}
