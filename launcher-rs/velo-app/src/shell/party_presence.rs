//! Your party's voice, shown wherever its members are: a green outline while someone talks, a badge when muted or
//! deafened - on the name tags over the figures, on heads in the party list, and on the strip of heads in the top bar
//! that stands for the party on every page without the figures.

use crate::app::app;
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use velo_ui::prelude::*;

const TALK: &str = "#3ddc84";
const OFF: &str = "#e5484d";
/// The outline stays this long after the last sound: no flicker between words.
const HOLD: Duration = Duration::from_millis(400);
/// Heads in the strip, you included; the rest is a count.
const HEADS: usize = 6;

#[derive(Clone, Copy, PartialEq, Eq, Default)]
pub enum Voice {
    #[default]
    Quiet,
    Talking,
    Muted,
    Deafened,
    NoMic,
}

#[derive(Clone)]
struct Mate {
    /// uuid without dashes; "me" is you
    key: String,
    uuid: String,
    name: String,
    online: bool,
}

struct Mark {
    key: String,
    ring: NodeId,
    badge: NodeId,
    /// name tags also get the green mic badge while talking; a head's outline says it alone
    tag: bool,
    shown: Option<Voice>,
}

#[derive(Default)]
struct State {
    marks: Vec<Mark>,
    heard: HashMap<String, Instant>,
    strip: Option<NodeId>,
    chips: Vec<(String, NodeId)>,
    more: Option<NodeId>,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
    static TICKING: Cell<bool> = const { Cell::new(false) };
}

/// Who the server says is talking (only asked while this launcher itself is not in the voice chat).
static SPEAKING: Mutex<Option<HashSet<String>>> = Mutex::new(None);
static ASK: AtomicBool = AtomicBool::new(false);

fn key_of(uuid: &str) -> String {
    uuid.replace('-', "").to_lowercase()
}

fn my_key(uuid: &str) -> String {
    let mine = app().net.social.my_uuid().unwrap_or_default();
    if uuid == "me" || (!mine.is_empty() && key_of(&mine) == key_of(uuid)) {
        "me".into()
    } else {
        key_of(uuid)
    }
}

/// dev (screenshot tour, signed out): `-Dvelo.tourParty=Name:uuid,..`, `-Dvelo.tourVoice=Name:talking|muted|deafened,..`
/// and `-Dvelo.tourLeave=<seconds>` (the last one of the party leaves then)
fn tour_party() -> Option<Vec<Mate>> {
    let tour = velo_system::flags::get("velo.tourParty")?;
    thread_local!(static SINCE: Instant = Instant::now());
    let mut mates: Vec<Mate> = tour
        .split(',')
        .filter_map(|part| part.split_once(':'))
        .map(|(name, uuid)| Mate { key: key_of(uuid), uuid: uuid.into(), name: name.into(), online: true })
        .collect();
    if let Some(after) = velo_system::flags::get("velo.tourLeave").and_then(|s| s.parse::<f64>().ok()) {
        if SINCE.with(|s| s.elapsed().as_secs_f64()) > after {
            mates.pop();
        }
    }
    let name = velo_system::flags::get("velo.tourName").unwrap_or_else(|| "You".into());
    mates.insert(0, Mate { key: "me".into(), uuid: String::new(), name, online: true });
    Some(mates)
}

/// You first, then the others; empty without a party.
fn party() -> Vec<Mate> {
    if let Some(tour) = tour_party() {
        return tour;
    }
    let Some(party) = app().net.social.party() else { return Vec::new() };
    let mut mates: Vec<Mate> = party
        .get("members")
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter_map(|m| {
            let uuid = m.get("uuid")?.as_str()?.to_string();
            let name = m.get("name").and_then(Value::as_str).unwrap_or("?").to_string();
            let online = m.get("online").and_then(Value::as_bool).unwrap_or(true);
            Some(Mate { key: my_key(&uuid), uuid, name, online })
        })
        .collect();
    mates.sort_by_key(|m| m.key != "me");
    if mates.len() < 2 {
        mates.clear();
    }
    mates
}

/// Everyone's voice right now, by key.
fn voices(heard: &mut HashMap<String, Instant>) -> HashMap<String, Voice> {
    let mut out = HashMap::new();
    let mut raw: HashSet<String> = HashSet::new();
    if let Some(tour) = velo_system::flags::get("velo.tourVoice") {
        for (name, what) in tour.split(',').filter_map(|p| p.split_once(':')) {
            let Some(mate) = party().into_iter().find(|m| m.name == name) else { continue };
            match what {
                "talking" => drop(raw.insert(mate.key)),
                "muted" => drop(out.insert(mate.key, Voice::Muted)),
                "deafened" => drop(out.insert(mate.key, Voice::Deafened)),
                _ => {}
            }
        }
    } else {
        let mut connected = false;
        if let Some(party) = app().net.social.party() {
            for m in party.get("members").and_then(Value::as_array).into_iter().flatten() {
                let Some(uuid) = m.get("uuid").and_then(Value::as_str) else { continue };
                let Some(state) = m.get("voiceState") else { continue };
                let flag = |name: &str| state.get(name).and_then(Value::as_bool).unwrap_or(false);
                if !flag("connected") {
                    continue;
                }
                connected = true;
                let key = my_key(uuid);
                if flag("speaking") {
                    raw.insert(key.clone());
                }
                if flag("deafened") {
                    out.insert(key, Voice::Deafened);
                } else if flag("muted") {
                    out.insert(key, Voice::Muted);
                } else if flag("noMic") {
                    out.insert(key, Voice::NoMic);
                }
            }
        }
        let engine = crate::voice::engine().filter(|e| e.connected());
        ASK.store(connected && engine.is_none(), Ordering::Relaxed);
        match engine {
            // in the voice chat from here: what arrives is who talks, and your own switches apply at once
            Some(e) => {
                raw.extend(e.speakers().iter().map(|u| my_key(u)));
                if e.talking() {
                    raw.insert("me".into());
                }
                let c = e.config();
                match (c.deafened, c.muted) {
                    (true, _) => drop(out.insert("me".into(), Voice::Deafened)),
                    (false, true) => drop(out.insert("me".into(), Voice::Muted)),
                    _ => drop(out.remove("me")),
                }
            }
            None if connected => {
                let speaking = SPEAKING.lock().unwrap_or_else(|e| e.into_inner());
                raw.extend(speaking.iter().flatten().map(|u| my_key(u)));
            }
            None => {}
        }
    }
    let now = Instant::now();
    heard.extend(raw.into_iter().map(|key| (key, now)));
    heard.retain(|_, at| now.duration_since(*at) < HOLD);
    for key in heard.keys() {
        // muted and deafened win over talking
        out.entry(key.clone()).or_insert(Voice::Talking);
    }
    out
}

fn poll_speaking() {
    let social = app().net.social.clone();
    let spawned = std::thread::Builder::new().name("party-speaking".into()).spawn(move || loop {
        let now: Option<HashSet<String>> = ASK.load(Ordering::Relaxed).then(|| {
            let answer = social.voice_party();
            let list = answer.as_ref().and_then(|v| v.get("speaking")).and_then(Value::as_array);
            list.into_iter().flatten().filter_map(Value::as_str).map(key_of).collect()
        });
        let wait = if now.is_some() { 450 } else { 1000 };
        *SPEAKING.lock().unwrap_or_else(|e| e.into_inner()) = now;
        std::thread::sleep(Duration::from_millis(wait));
    });
    if let Err(e) = spawned {
        eprintln!("party speaking poll: {e}");
    }
}

fn start(ui: &mut Ui) {
    if !TICKING.replace(true) {
        poll_speaking();
        widgets::later(ui, 50.0, tick);
    }
}

fn tick(ui: &mut Ui) {
    refresh_strip(ui);
    STATE.with(|s| {
        let s = &mut *s.borrow_mut();
        s.marks.retain(|m| ui.exists(m.ring));
        if s.marks.is_empty() {
            return;
        }
        let voices = voices(&mut s.heard);
        for mark in &mut s.marks {
            let voice = voices.get(&mark.key).copied().unwrap_or_default();
            if mark.shown != Some(voice) {
                show(ui, mark, voice);
            }
        }
    });
    widgets::later(ui, 100.0, tick);
}

fn show(ui: &mut Ui, mark: &mut Mark, voice: Voice) {
    let talking = voice == Voice::Talking;
    ui.set_visible(mark.ring, talking);
    let badge = match voice {
        Voice::Talking if mark.tag => Some(("mic", TALK)),
        Voice::Muted => Some(("mic-off", OFF)),
        Voice::Deafened => Some(("headphones-off", OFF)),
        Voice::NoMic => Some(("mic-off", "#6d676b")),
        _ => None,
    };
    match badge {
        Some((icon, color)) => {
            let glyph = icons::icon(ui, icon, if mark.tag { 13.0 } else { 11.0 }, Rgba::WHITE);
            ui.rebuild(mark.badge, &[glyph]);
            let size = if mark.tag { 22.0 } else { 17.0 };
            ui.set_style(mark.badge, &format!("-fx-background-color: {color}; -fx-background-radius: {size};"));
            ui.set_visible(mark.badge, true);
            if mark.shown.is_some() {
                let fade = ui.fade(160.0, mark.badge, Some(0.0), Some(1.0));
                ui.play(fade);
            }
        }
        None => ui.set_visible(mark.badge, false),
    }
    mark.shown = Some(voice);
}

fn mark(ui: &mut Ui, inner: NodeId, uuid: &str, radius: f64, tag: bool) -> NodeId {
    let ring = widgets::region(ui, &[]);
    ui.set_min_size(ring, 0.0, 0.0);
    ui.set_style(ring, &format!("-fx-border-color: {TALK}; -fx-border-width: 2; -fx-border-radius: {radius}; -fx-background-color: transparent;"));
    let glow = velo_ui::value::Shadow { inner: false, color: Rgba::web(TALK), radius: 9.0, spread: 0.3, dx: 0.0, dy: 0.0 };
    ui.set_effect(ring, Some(Effect::Shadow(glow)));
    ui.set_mouse_transparent(ring, true);
    ui.set_visible(ring, false);
    let badge = ui.stack(&[]);
    let size = if tag { 22.0 } else { 17.0 };
    widgets::fixed(ui, badge, size, size);
    ui.set_mouse_transparent(badge, true);
    ui.set_visible(badge, false);
    let holder = ui.stack(&[inner, ring, badge]);
    ui.set_max_size(holder, USE_PREF_SIZE, USE_PREF_SIZE);
    // beside a name, on the corner of a head; neither makes room for it
    ui.set_child_alignment(badge, if tag { Pos::CenterRight } else { Pos::BottomRight });
    ui.set_translate_x(badge, if tag { size + 5.0 } else { 5.0 });
    ui.set_translate_y(badge, if tag { 0.0 } else { 4.0 });
    let key = my_key(uuid);
    STATE.with(|s| s.borrow_mut().marks.push(Mark { key, ring, badge, tag, shown: None }));
    start(ui);
    holder
}

/// The name tag of `uuid` ("me": yours) with their voice on it.
pub fn tag(ui: &mut Ui, tag: NodeId, uuid: &str) -> NodeId {
    mark(ui, tag, uuid, 8.0, true)
}

/// A square head of `uuid` with their voice on it.
pub fn head(ui: &mut Ui, face: NodeId, uuid: &str, size: f64) -> NodeId {
    mark(ui, face, uuid, size / 5.0, false)
}

/// The strip of heads for the top bar.
pub fn strip(ui: &mut Ui) -> NodeId {
    let node = ui.hbox(9.0, &[]);
    ui.set_alignment(node, Pos::Center);
    ui.set_padding(node, (6.0, 12.0, 6.0, 9.0));
    ui.set_style(node, "-fx-background-color: rgba(20,17,19,0.82); -fx-background-radius: 12;");
    ui.set_min_width(node, USE_PREF_SIZE);
    ui.set_max_size(node, USE_PREF_SIZE, 40.0);
    ui.set_shown(node, false);
    STATE.with(|s| s.borrow_mut().strip = Some(node));
    start(ui);
    node
}

fn chip(ui: &mut Ui, mate: &Mate) -> NodeId {
    let face = widgets::head(ui, &mate.uuid, &mate.name, 28.0);
    ui.set_opacity(face, if mate.online { 1.0 } else { 0.45 });
    let holder = head(ui, face, if mate.key == "me" { "me" } else { &mate.uuid }, 28.0);
    let who = if mate.key == "me" { format!("{} (you)", mate.name) } else { mate.name.clone() };
    widgets::tooltip(ui, holder, &if mate.online { who } else { format!("{who} (offline)") });
    holder
}

/// Members come and go one head at a time; the strip itself only shows where the figures aren't.
fn refresh_strip(ui: &mut Ui) {
    let Some(strip) = STATE.with(|s| s.borrow().strip).filter(|n| ui.exists(*n)) else { return };
    let mates = party();
    let shown = &mates[..mates.len().min(HEADS)];
    let (gone, new): (Vec<NodeId>, Vec<Mate>) = STATE.with(|s| {
        let s = s.borrow();
        (
            s.chips.iter().filter(|(k, _)| !shown.iter().any(|m| &m.key == k)).map(|(_, n)| *n).collect(),
            shown.iter().filter(|m| !s.chips.iter().any(|(k, _)| *k == m.key)).cloned().collect(),
        )
    });
    for node in &gone {
        let node = *node;
        STATE.with(|s| s.borrow_mut().chips.retain(|(_, n)| *n != node));
        let fade = ui.fade(320.0, node, None, Some(0.0));
        let drop = ui.translate(320.0, node, (None, None), (None, Some(-14.0)));
        ui.set_interpolator(drop, Interpolator::EaseIn);
        let out = ui.parallel(vec![fade, drop]);
        ui.set_on_finished(out, move |ui| ui.dispose(node));
        ui.play(out);
    }
    for (i, mate) in new.iter().enumerate() {
        let node = chip(ui, mate);
        ui.add(strip, node);
        STATE.with(|s| s.borrow_mut().chips.push((mate.key.clone(), node)));
        ui.set_opacity(node, 0.0);
        ui.set_translate_y(node, -14.0);
        let fade = ui.fade(280.0, node, None, Some(1.0));
        let drop = ui.translate(380.0, node, (None, None), (None, Some(0.0)));
        ui.set_interpolator(drop, Interpolator::Spline(0.2, 0.9, 0.2, 1.0));
        let enter = ui.parallel(vec![fade, drop]);
        ui.set_delay(enter, 70.0 * i as f64);
        ui.play(enter);
    }
    let rest = mates.len() - shown.len();
    let more = STATE.with(|s| s.borrow().more).filter(|n| ui.exists(*n));
    if rest > 0 && (more.is_none() || !new.is_empty()) {
        if let Some(old) = more {
            ui.dispose(old);
        }
        let count = widgets::label(ui, &format!("+{rest}"), &["t-muted"]);
        ui.add(strip, count);
        STATE.with(|s| s.borrow_mut().more = Some(count));
    } else if let Some(old) = more.filter(|_| rest == 0) {
        ui.dispose(old);
    }
    let visible = app().active_page() != "home" && !ui.children(strip).is_empty();
    ui.set_shown(strip, visible);
}
