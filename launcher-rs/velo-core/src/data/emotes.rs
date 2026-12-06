//! `data/EmoteCatalog`: emotes from the server's catalog, your wheel (`cosmetics-emotes.json`, shared with the game)
//! and the animations, downloaded and parsed in the background and kept for the session.

use crate::data::{velo_paths, wings};
use crate::env::{Env, EnvRef};
use crate::files::read_object;
use crate::gson::{self, Tree};
use anyhow::{Context, Result};
use serde_json::Value;
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::mpsc::{channel, Sender};
use std::sync::{Arc, Mutex, OnceLock};

pub const ITEM_PREFIX: &str = "emote_";
pub const SLOTS: usize = 8;
pub const FLOATS_PER_FRAME: usize = 36;
/// Elbows and knees per frame (`bends` in the file): right arm, left arm, right leg, left leg, each `[bx, bz, ux, uy, uz]`.
pub const BEND_FLOATS: usize = 20;
/// The folds of the four limbs `[bx, bz]` (right arm, left arm, right leg, left leg) of one pose.
pub type Folds = [[f32; 2]; 4];

#[derive(Clone, Debug, PartialEq)]
pub struct EmoteType {
    pub id: String,
    pub name: String,
    pub description: String,
    pub price: i32,
    pub in_store: bool,
    pub accent: String,
    pub anim_sha: Option<String>,
}

impl EmoteType {
    pub fn item_id(&self) -> String {
        format!("{ITEM_PREFIX}{}", self.id)
    }
}

/// An effect `t` seconds into the emote, reduced to what the previews draw.
#[derive(Clone, Debug, PartialEq)]
pub struct Event {
    pub t: f64,
    pub sound: Option<String>,
    pub particle: String,
    pub at: String,
    pub count: i32,
    pub spread: f64,
    pub up: f64,
    pub color: Option<String>,
    pub text: Option<String>,
}

/// Six parts per frame (pivot x/y/z in model pixels, rotation x/y/z in radians).
#[derive(Clone, Debug, PartialEq)]
pub struct Animation {
    pub id: String,
    pub fps: f64,
    pub looping: bool,
    pub frame_count: i32,
    pub frames: Vec<f32>,
    /// `BEND_FLOATS` per frame, or empty when the emote has no elbows and knees.
    pub bends: Vec<f32>,
    pub events: Vec<Event>,
}

/// `Math.IEEEremainder`.
fn ieee_remainder(x: f64, y: f64) -> f64 {
    (-(x / y).round_ties_even()).mul_add(y, x)
}

impl Animation {
    pub fn duration(&self) -> f64 {
        (self.frame_count - 1).max(1) as f64 / self.fps
    }

    /// The pose at a (fractional) frame into `out`.
    pub fn pose(&self, frame: f64, out: &mut [f32; FLOATS_PER_FRAME]) {
        let a = (frame as i32).min(self.frame_count - 1).max(0) as usize;
        let b = (a + 1).min((self.frame_count - 1).max(0) as usize);
        let f = (frame - a as f64) as f32;
        for (i, value) in out.iter_mut().enumerate() {
            let va = self.frames[a * FLOATS_PER_FRAME + i];
            let mut d = self.frames[b * FLOATS_PER_FRAME + i] - va;
            if i % 6 >= 3 {
                d = ieee_remainder(d as f64, std::f64::consts::PI * 2.0) as f32;
            }
            *value = va + d * f;
        }
    }

    /// `Emotes.poseAt` with the bends and `BendyLimbs.prepare`: the pose at a frame into `out`, and - when the emote has
    /// elbows and knees - the four limbs' rotation rows replaced by their upper halves' rotation (pivots stay) and
    /// the folds returned (`bx`, `bz` per right arm, left arm, right leg, left leg).
    pub fn pose_bent(&self, frame: f64, out: &mut [f32; FLOATS_PER_FRAME]) -> Option<Folds> {
        self.pose(frame, out);
        if self.bends.len() != self.frame_count as usize * BEND_FLOATS || self.bends.is_empty() {
            return None;
        }
        let a = (frame as i32).min(self.frame_count - 1).max(0) as usize;
        let b = (a + 1).min((self.frame_count - 1).max(0) as usize);
        let f = (frame - a as f64) as f32;
        let mut bends = [0f32; BEND_FLOATS];
        for (i, value) in bends.iter_mut().enumerate() {
            let va = self.bends[a * BEND_FLOATS + i];
            let d = ieee_remainder((self.bends[b * BEND_FLOATS + i] - va) as f64, std::f64::consts::PI * 2.0) as f32;
            *value = va + d * f;
        }
        let mut folds = [[0f32; 2]; 4];
        for k in 0..4 {
            let row = &bends[k * 5..k * 5 + 5];
            let o = (2 + k) * 6;
            out[o + 3..o + 6].copy_from_slice(&row[2..5]);
            folds[k] = [row[0], row[1]];
        }
        Some(folds)
    }
}

// ---- Catalog ----

pub fn all(env: &Env) -> Vec<EmoteType> {
    wings::server_items(env, "emote")
        .iter()
        .filter_map(|o| {
            let item = o.text("id")?;
            let id = item.strip_prefix(ITEM_PREFIX)?.to_string();
            Some(EmoteType {
                id,
                name: o.str_or("name", &item),
                description: o.str_or("description", ""),
                price: o.int("price").unwrap_or(0),
                in_store: o.flag("inStore"),
                accent: o.str_or("accent", "#8b7cf6"),
                anim_sha: o.get("files").and_then(|f| f.text("anim")),
            })
        })
        .collect()
}

pub fn for_sale(env: &Env) -> Vec<EmoteType> {
    all(env).into_iter().filter(|e| e.in_store).collect()
}

pub fn by_id(env: &Env, id: &str) -> Option<EmoteType> {
    all(env).into_iter().find(|e| e.id == id)
}

pub fn owns(id: &str) -> bool {
    crate::data::store_items::owns(&format!("{ITEM_PREFIX}{id}"))
}

pub fn owned(env: &Env) -> Vec<EmoteType> {
    all(env).into_iter().filter(|e| owns(&e.id)).collect()
}

// ---- Animations ----

type Done = Box<dyn FnOnce(Arc<Animation>) + Send>;

#[derive(Default)]
struct Cache {
    ready: HashMap<String, Arc<Animation>>,
    waiting: HashMap<String, Vec<Done>>,
}

fn cache() -> &'static Mutex<Cache> {
    static CACHE: OnceLock<Mutex<Cache>> = OnceLock::new();
    CACHE.get_or_init(Default::default)
}

/// The single loader thread (`velo-emotes`).
fn loader() -> &'static Mutex<Sender<Box<dyn FnOnce() + Send>>> {
    static LOADER: OnceLock<Mutex<Sender<Box<dyn FnOnce() + Send>>>> = OnceLock::new();
    LOADER.get_or_init(|| {
        let (tx, rx) = channel::<Box<dyn FnOnce() + Send>>();
        let _ = std::thread::Builder::new().name("velo-emotes".into()).spawn(move || rx.into_iter().for_each(|job| job()));
        Mutex::new(tx)
    })
}

/// The parsed animation if it's ready, else None (then `load` it).
pub fn ready(kind: &EmoteType) -> Option<Arc<Animation>> {
    let sha = kind.anim_sha.as_ref()?;
    cache().lock().unwrap_or_else(|e| e.into_inner()).ready.get(sha).cloned()
}

/// Calls `done` (on a background thread) once the animation is downloaded and parsed - at once if it already is.
pub fn load(env: &EnvRef, kind: &EmoteType, done: impl FnOnce(Arc<Animation>) + Send + 'static) {
    let Some(sha) = kind.anim_sha.clone() else {
        return;
    };
    let first = {
        let mut c = cache().lock().unwrap_or_else(|e| e.into_inner());
        if let Some(animation) = c.ready.get(&sha).cloned() {
            drop(c);
            done(animation);
            return;
        }
        let waiting = c.waiting.entry(sha.clone()).or_default();
        waiting.push(Box::new(done));
        waiting.len() == 1
    };
    if !first {
        return;
    }
    let env = env.clone();
    let id = kind.id.clone();
    let job = Box::new(move || {
        // stays unloaded on failure; a later call tries again
        let bytes = wings::open_file(&env, Some(&sha));
        let animation = (bytes.first() == Some(&b'{'))
            .then(|| serde_json::from_slice::<Value>(&bytes).ok().and_then(|j| parse(&id, &j).ok()))
            .flatten()
            .map(Arc::new);
        let waiting = {
            let mut c = cache().lock().unwrap_or_else(|e| e.into_inner());
            if let Some(a) = &animation {
                c.ready.insert(sha.clone(), a.clone());
            }
            c.waiting.remove(&sha)
        };
        if let (Some(a), Some(waiting)) = (animation, waiting) {
            waiting.into_iter().for_each(|done| done(a.clone()));
        }
    });
    let _ = loader().lock().unwrap_or_else(|e| e.into_inner()).send(job);
}

pub fn parse(id: &str, json: &Value) -> Result<Animation> {
    let frames = json.array("frames").context("no frames")?;
    let mut data = vec![0f32; frames.len() * FLOATS_PER_FRAME];
    let mut at = 0;
    for frame in frames {
        for part in frame.as_array().context("frame")? {
            for v in part.as_array().context("part")? {
                if at < data.len() {
                    data[at] = gson::as_double(v).context("number")? as f32;
                    at += 1;
                }
            }
        }
    }
    let mut events = Vec::new();
    for e in json.array("events").into_iter().flatten() {
        if e.get("fx").is_none() {
            continue; // a sound, the music or a prop
        }
        // a value or a list whose first entry counts
        let first = |key: &str| {
            let v = e.get(key)?;
            gson::as_text(v.as_array().map_or(Some(v), |a| a.first())?)
        };
        let speed = e.double("speed").unwrap_or(1.0);
        let radius = e.double("radius").unwrap_or(0.0);
        events.push(Event {
            t: e.double("t").context("t")?,
            sound: None,
            particle: first("shape").unwrap_or_else(|| "glow".into()),
            at: e.str_or("at", "chest"),
            count: e.int("count").unwrap_or(4),
            spread: (radius + speed * 0.12).min(1.2),
            up: speed * 0.04,
            color: first("color"),
            text: e.text("text"),
        });
    }
    // elbows and knees: only when there is one row per frame; short rows are padded with zeros
    let bends = match json.array("bends") {
        Some(rows) if rows.len() == frames.len() => {
            let mut out = vec![0f32; rows.len() * BEND_FLOATS];
            for (r, row) in rows.iter().enumerate() {
                for (k, v) in row.as_array().into_iter().flatten().take(BEND_FLOATS).enumerate() {
                    out[r * BEND_FLOATS + k] = gson::as_double(v).unwrap_or(0.0) as f32;
                }
            }
            out
        }
        _ => Vec::new(),
    };
    Ok(Animation {
        id: id.to_string(),
        fps: json.double("fps").context("fps")?,
        looping: json.flag("loop"),
        frame_count: frames.len() as i32,
        frames: data,
        bends,
        events,
    })
}

// ---- The wheel (cosmetics-emotes.json, shared with the game) ----

fn file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "cosmetics-emotes.json")
}

fn slots(o: &Value) -> [Option<String>; SLOTS] {
    let mut out: [Option<String>; SLOTS] = Default::default();
    for (slot, value) in out.iter_mut().zip(o.array("slots").into_iter().flatten()) {
        *slot = gson::as_text(value);
    }
    out
}

/// What a wheel slot holds (None = empty or an emote you don't own).
pub fn slot(env: &Env, index: usize) -> Option<String> {
    slots(&read_object(&file(env))).get(index).cloned().flatten().filter(|id| owns(id))
}

pub fn slot_of(env: &Env, id: &str) -> Option<usize> {
    slots(&read_object(&file(env))).iter().position(|s| s.as_deref() == Some(id))
}

/// Puts an emote on a slot (None clears it); it moves off any other slot.
pub fn set_slot(env: &Env, index: usize, id: Option<&str>) -> Result<()> {
    crate::locker_files::request_show(env, id.map(|_| "emotes"));
    anyhow::ensure!(index < SLOTS, "no such slot");
    let mut o = read_object(&file(env));
    let mut s = slots(&o);
    if let Some(id) = id {
        for i in 0..s.len() {
            if s[i].as_deref() == Some(id) {
                s[i] = s[index].clone();
            }
        }
    }
    s[index] = id.map(str::to_string);
    o["slots"] = s.iter().cloned().map(Value::from).collect::<Vec<_>>().into();
    // the game only auto-fills emotes it hasn't seen yet: anything placed here counts as seen
    let mut known = o.array("known").cloned().unwrap_or_default();
    if let Some(id) = id {
        if !known.iter().any(|k| k.as_str() == Some(id)) {
            known.push(id.into());
        }
    }
    o["known"] = known.into();
    wings::write_config(env, &file(env), &o).context("Couldn't save the emote wheel")
}

/// Puts a newly bought emote on the first free slot (if there is one).
pub fn place_on_wheel(env: &Env, id: &str) -> Result<()> {
    if slot_of(env, id).is_some() {
        return Ok(());
    }
    for i in 0..SLOTS {
        if slot(env, i).is_none() {
            return set_slot(env, i, Some(id));
        }
    }
    Ok(())
}
