//! `data/NameStyleSetting`: your Velo+ name style in `name-style.json`, watched by a running game.

use crate::data::velo_paths;
use crate::env::Env;
use crate::gson::{self, Tree};
use crate::shared::name_style::NameStyle;
use serde_json::{json, Value};
use std::path::PathBuf;

fn file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "name-style.json")
}

fn read(env: &Env) -> Option<Value> {
    // unreadable (or half-written by the game): the defaults
    std::fs::read_to_string(file(env)).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(Value::is_object)
}

pub fn style(env: &Env) -> NameStyle {
    read(env).and_then(|j| j.text("style")).and_then(|s| NameStyle::decode(&s)).unwrap_or_default()
}

pub fn enabled(env: &Env) -> bool {
    read(env).is_some_and(|j| j.flag("enabled"))
}

pub fn save(env: &Env, style: &NameStyle, enabled: bool) {
    let Ok(text) = gson::compact(&json!({"enabled": enabled, "style": style.encode()})) else {
        return;
    };
    let file = file(env);
    let temp = file.with_file_name("name-style.json.tmp");
    // read-only config folder: nothing to do, the editor still shows it
    let _ = crate::files::write_in(&temp, text).and_then(|_| std::fs::rename(&temp, &file));
}
