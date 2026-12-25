//! `theme/ThemeStore` (`config/theme.json`) and `LauncherCustomThemeStore` (`config/custom-themes.json`), both
//! shared with the mod.

use super::{presets, velo_dark, LauncherTheme};
use crate::data::velo_paths;
use crate::env::Env;
use crate::{files, store};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io;

#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
pub(crate) struct Themes {
    #[serde(skip_serializing_if = "Option::is_none")]
    themes: Option<Vec<LauncherTheme>>,
}

pub fn load_custom(env: &Env) -> Vec<LauncherTheme> {
    let _ = velo_paths::ensure_directories(env);
    store::read::<Themes>(&env.config().join("custom-themes.json")).and_then(|d| d.themes).unwrap_or_default()
}

pub fn save_custom(env: &Env, themes: &[LauncherTheme]) -> io::Result<()> {
    velo_paths::ensure_directories(env)?;
    store::write(&env.config().join("custom-themes.json"), &Themes { themes: Some(themes.to_vec()) })
}

pub fn is_built_in(name: &str) -> bool {
    presets().iter().any(|t| t.name == name)
}

/// Duplicates `source`'s values under a new name; None if the name is blank or taken.
pub fn create_custom(env: &Env, name: &str, source: &LauncherTheme) -> io::Result<Option<LauncherTheme>> {
    if files::strip(name).is_empty() || is_built_in(name) {
        return Ok(None);
    }
    let mut customs = load_custom(env);
    if customs.iter().any(|t| t.name == name) {
        return Ok(None);
    }
    let copy = LauncherTheme { name: name.to_string(), unknown: Map::new(), ..source.clone() };
    customs.push(copy.clone());
    save_custom(env, &customs)?;
    Ok(Some(copy))
}

/// Persists an edit to an existing custom theme (matched by name).
pub fn update_custom(env: &Env, theme: &LauncherTheme) -> io::Result<()> {
    let mut customs = load_custom(env);
    if let Some(slot) = customs.iter_mut().find(|t| t.name == theme.name) {
        *slot = theme.clone();
        save_custom(env, &customs)?;
    }
    Ok(())
}

pub fn delete_custom(env: &Env, name: &str) -> io::Result<()> {
    let mut customs = load_custom(env);
    let before = customs.len();
    customs.retain(|t| t.name != name);
    if customs.len() != before {
        save_custom(env, &customs)?;
    }
    Ok(())
}

#[derive(Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub(crate) struct Persisted {
    #[serde(skip_serializing_if = "Option::is_none")]
    theme_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    module_color_overrides: Option<Map<String, Value>>,
}

/// The chosen theme (the default for a missing, broken or unknown one).
pub fn load(env: &Env) -> LauncherTheme {
    let _ = velo_paths::ensure_directories(env);
    let Some(name) = store::read::<Persisted>(&env.config().join("theme.json")).and_then(|p| p.theme_name) else {
        return velo_dark();
    };
    // a custom theme of the same name replaces the preset, as the Java map's putAll does
    load_custom(env).into_iter().rev().chain(presets()).find(|t| t.name == name).unwrap_or_else(velo_dark)
}

pub fn save(env: &Env, theme: &LauncherTheme) -> io::Result<()> {
    velo_paths::ensure_directories(env)?;
    // keep the custom list in step, or edits would be lost on the next switch
    if !is_built_in(&theme.name) {
        update_custom(env, theme)?;
    }
    let persisted = Persisted { theme_name: Some(theme.name.clone()), module_color_overrides: Some(Map::new()) };
    store::write(&env.config().join("theme.json"), &persisted)
}
