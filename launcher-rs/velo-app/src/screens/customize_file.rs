//! The two files behind `ui/CustomizeView`: `config/screens.json` (title, pause, loading and server list looks) and the
//! game's `config/glass.json`, with the pictures in `backgrounds/`. The game reads all three, so they are written the way
//! the Java launcher writes them.

use serde_json::{json, Map, Value};
use std::cell::RefCell;
use std::path::{Path, PathBuf};
use velo_core::env::Env;
use velo_system::{flags, log};

const TYPES: [&str; 5] = ["png", "jpg", "jpeg", "gif", "bmp"];

thread_local! {
    static STATE: RefCell<Option<Map<String, Value>>> = const { RefCell::new(None) };
    static GLASS: RefCell<Option<Map<String, Value>>> = const { RefCell::new(None) };
}

/// Dev tours: `-Dvelo.screenLook=<file>` edits that file (pictures next to it), like the game's flag.
fn tour_file() -> Option<PathBuf> {
    flags::get("velo.screenLook").map(PathBuf::from)
}

fn file(env: &Env) -> PathBuf {
    tour_file().unwrap_or_else(|| env.config().join("screens.json"))
}

fn picture_dir(env: &Env) -> PathBuf {
    match tour_file() {
        Some(f) => std::path::absolute(&f).ok().and_then(|f| f.parent().map(Path::to_path_buf)).unwrap_or_default(),
        None => env.root.join("backgrounds"),
    }
}

pub fn picture(env: &Env, slot: &str) -> Option<PathBuf> {
    TYPES.iter().map(|t| picture_dir(env).join(format!("{slot}.{t}"))).find(|p| p.is_file())
}

/// Copies a picture in as `backgrounds/<slot>.<ext>` (the original can move or go away).
pub fn set_picture(env: &Env, slot: &str, source: &Path) -> Result<(), String> {
    let name = source.file_name().map(|n| n.to_string_lossy().to_lowercase()).unwrap_or_default();
    let kind = name.rsplit_once('.').map(|(_, e)| e.to_string()).unwrap_or_default();
    if !TYPES.contains(&kind.as_str()) {
        return Err("Pick a PNG, JPG or GIF".into());
    }
    let io = |e: std::io::Error| e.to_string();
    if std::fs::metadata(source).map_err(io)?.len() > 40 * 1024 * 1024 {
        return Err("That file is over 40 MB".into());
    }
    let dir = picture_dir(env);
    std::fs::create_dir_all(&dir).map_err(io)?;
    for t in TYPES {
        let old = dir.join(format!("{slot}.{t}"));
        if old.exists() {
            std::fs::remove_file(old).map_err(io)?;
        }
    }
    let kind = if kind == "jpeg" { "jpg" } else { kind.as_str() };
    std::fs::copy(source, dir.join(format!("{slot}.{kind}"))).map_err(io)?;
    Ok(())
}

fn read_object(path: &Path) -> Map<String, Value> {
    std::fs::read_to_string(path)
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|v| match v {
            Value::Object(o) => Some(o),
            _ => None,
        })
        .unwrap_or_default()
}

/// Written to a temporary file and moved over (the game never reads half a file).
fn write_atomic(path: &Path, tmp_name: &str, text: &str) -> std::io::Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let tmp = path.with_file_name(tmp_name);
    std::fs::write(&tmp, text)?;
    std::fs::rename(&tmp, path)
}

// ---------------------------------------------------------------- screens.json

fn cleaned(mut state: Map<String, Value>) -> Map<String, Value> {
    state.insert("version".into(), json!(1));
    // options the new menus don't have any more (layout, button styles, R-Shift animations): gone from the file
    let drop = |state: &mut Map<String, Value>, name: &str, keys: &[&str]| {
        section_of(state, name).retain(|k, _| !keys.contains(&k.as_str()));
    };
    drop(&mut state, "title", &["align", "moved", "scale", "buttons", "hoverColor", "shadow", "glow", "brand", "jump", "footer", "store", "scrim"]);
    drop(&mut state, "pause", &["align", "panel", "cards"]);
    state.retain(|k, _| k != "menu"); // the R-Shift animation options (the new menus have their own motion)
    state
}

fn section_of<'a>(state: &'a mut Map<String, Value>, name: &str) -> &'a mut Map<String, Value> {
    if !state.get(name).is_some_and(Value::is_object) {
        state.insert(name.to_string(), Value::Object(Map::new()));
    }
    state.get_mut(name).and_then(Value::as_object_mut).expect("inserted above")
}

fn with_state<R>(env: &Env, f: impl FnOnce(&mut Map<String, Value>) -> R) -> R {
    STATE.with(|s| {
        let mut s = s.borrow_mut();
        let state = s.get_or_insert_with(|| cleaned(read_object(&file(env))));
        f(state)
    })
}

/// Reads the file (once) and returns a copy of one screen's settings.
pub fn section(env: &Env, name: &str) -> Map<String, Value> {
    with_state(env, |s| section_of(s, name).clone())
}

/// Changes one screen's settings (in memory; [`save`] writes them).
pub fn edit(env: &Env, name: &str, change: impl FnOnce(&mut Map<String, Value>)) {
    with_state(env, |s| change(section_of(s, name)));
}

pub fn reset(env: &Env, name: &str) {
    with_state(env, |s| {
        s.insert(name.to_string(), Value::Object(Map::new()));
    });
}

pub fn save(env: &Env) {
    let text = with_state(env, |s| serde_json::to_string_pretty(s).unwrap_or_else(|_| "{}".into()));
    if let Err(e) = write_atomic(&file(env), "screens.json.tmp", &text) {
        log::warn("Couldn't save the Customize settings", Some(&e));
    }
}

/// Brings an existing screens.json up to the current format at launcher start (VELO-202). Does nothing without a file.
pub fn migrate_at_start(env: &Env) {
    if tour_file().is_some() || !file(env).exists() {
        return;
    }
    let Ok(before) = std::fs::read_to_string(file(env)) else { return };
    let after = with_state(env, |s| Value::Object(s.clone()));
    match serde_json::from_str::<Value>(&before) {
        Ok(before) if before != after => {
            save(env);
            log::info("Customize settings brought up to the current format");
        }
        Ok(_) => {}
        Err(e) => log::warn("Couldn't migrate the Customize settings", Some(&e)),
    }
}

// ---------------------------------------------------------------- glass.json (the glass menus' look in the game)

fn glass_file(env: &Env) -> PathBuf {
    env.config().join("glass.json")
}

fn with_glass<R>(env: &Env, f: impl FnOnce(&mut Map<String, Value>) -> R) -> R {
    GLASS.with(|g| {
        let mut g = g.borrow_mut();
        f(g.get_or_insert_with(|| read_object(&glass_file(env))))
    })
}

pub fn glass_num(env: &Env, key: &str, fallback: i32) -> i32 {
    with_glass(env, |g| num(g, key, fallback))
}

pub fn glass_set(env: &Env, key: &str, value: i32) {
    with_glass(env, |g| {
        g.insert(key.to_string(), json!(value));
    });
}

pub fn glass_reset(env: &Env) {
    GLASS.with(|g| *g.borrow_mut() = Some(Map::new()));
    save_glass(env);
}

pub fn save_glass(env: &Env) {
    let text = with_glass(env, |g| serde_json::to_string(g).unwrap_or_else(|_| "{}".into()));
    if let Err(e) = write_atomic(&glass_file(env), "glass.json.tmp", &text) {
        log::warn("Couldn't save the in-game look", Some(&e));
    }
}

// ---------------------------------------------------------------- values, read as leniently as Gson reads them

fn number(v: &Value) -> Option<f64> {
    match v {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    }
}

pub fn text(o: &Map<String, Value>, key: &str, fallback: &str) -> String {
    match o.get(key) {
        Some(Value::String(s)) => s.clone(),
        Some(v @ (Value::Number(_) | Value::Bool(_))) => v.to_string(),
        _ => fallback.to_string(),
    }
}

pub fn num(o: &Map<String, Value>, key: &str, fallback: i32) -> i32 {
    // Gson's getAsInt: a Java int, cut off like a cast
    o.get(key).and_then(number).map_or(fallback, |n| n as i64 as i32)
}

pub fn float(o: &Map<String, Value>, key: &str, fallback: f64) -> f64 {
    o.get(key).and_then(number).unwrap_or(fallback)
}

pub fn flag(o: &Map<String, Value>, key: &str, fallback: bool) -> bool {
    match o.get(key) {
        Some(Value::Bool(b)) => *b,
        Some(Value::String(s)) => s.eq_ignore_ascii_case("true"),
        Some(Value::Number(_)) => false,
        _ => fallback,
    }
}
