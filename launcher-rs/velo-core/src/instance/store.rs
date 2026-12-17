//! `instance/InstanceStore`: load, create, duplicate and delete profiles, with the markers a new one gets.

use super::{paths, Icon, Instance};
use crate::env::Env;
use crate::paths::Layout;
use crate::{files, services, store};
use anyhow::{Context, Result};
use serde_json::{json, Map};
use std::path::Path;

fn layout(env: &Env) -> Layout {
    Layout::new(env.root.clone())
}

/// Every readable profile, oldest first.
pub fn load_all(env: &Env) -> Vec<Instance> {
    let _ = paths::ensure_root(env);
    store::load_instances(&layout(env))
}

pub fn create_new(env: &Env, name: &str, mc_version: &str, icon: Icon) -> Result<Instance> {
    let id = files::uuid();
    let instance = Instance {
        id: Some(id.clone()),
        name: Some(name.to_string()),
        mc_version: Some(mc_version.to_string()),
        icon: Some(icon),
        created_at_epoch_millis: files::now_millis(),
        ram_min_mb: None,
        ram_max_mb: None,
        extra_jvm_args: None,
        unknown: Map::new(),
    };
    paths::ensure_directories(env, &id)?;
    save(env, &instance)?;
    mark_guide_pending(env, &id);
    give_own_velo_profile(env, &id, Some(name));
    Ok(instance)
}

/// A new profile gets its own Velo settings profile named after it, so it starts with Velo's defaults.
fn give_own_velo_profile(env: &Env, id: &str, name: Option<&str>) {
    let base = name.map(files::strip).filter(|n| !n.is_empty()).unwrap_or("Profile");
    let mut chosen = base.to_string();
    let mut n = 2;
    while env.root.join("saved-profiles").join(format!("{}.json", files::sanitize(&chosen))).exists() {
        chosen = format!("{base} {n}");
        n += 1;
    }
    let marker = paths::game_dir(env, id).join("velo").join("active-profile.json");
    // otherwise it shares the global settings profile
    if let Ok(text) = crate::gson::compact(&json!({"name": chosen})) {
        let _ = files::write_in(&marker, text);
    }
}

/// A new profile shows Velo's setup guide once (the game deletes the file when it's finished or skipped).
fn mark_guide_pending(env: &Env, id: &str) {
    let marker = paths::game_dir(env, id).join("velo").join("guide-pending");
    // no guide for this profile if it fails - harmless
    let _ = files::write_in(&marker, instant_now());
}

/// `Instant.now().toString()`.
fn instant_now() -> String {
    let now = chrono::Utc::now();
    let micros = now.timestamp_subsec_micros();
    // Java prints as many groups of three digits as are needed
    let fraction = if micros == 0 {
        String::new()
    } else if micros % 1000 == 0 {
        format!(".{:03}", micros / 1000)
    } else {
        format!(".{micros:06}")
    };
    format!("{}{fraction}Z", now.format("%Y-%m-%dT%H:%M:%S"))
}

pub fn skip_guide(env: &Env, id: &str) {
    let _ = files::delete_if_exists(&paths::game_dir(env, id).join("velo").join("guide-pending"));
}

pub fn save(env: &Env, instance: &Instance) -> Result<()> {
    let id = instance.id.as_deref().context("profile without id")?;
    paths::ensure_directories(env, id)?;
    store::save_instance(&layout(env), instance)
        .with_context(|| format!("Failed to save profile {}", instance.name.as_deref().unwrap_or("null")))
}

/// Mods, config, resource and shader packs (and a custom icon) into a new profile - not the worlds.
pub fn duplicate(env: &Env, source: &Instance, new_name: &str) -> Result<Instance> {
    let source_id = source.id.as_deref().context("profile without id")?;
    let new_id = files::uuid();
    paths::ensure_directories(env, &new_id)?;
    for dir in ["mods", "resourcepacks", "shaderpacks", "config"] {
        copy_directory_if_present(&paths::dir(env, source_id).join(dir), &paths::dir(env, &new_id).join(dir))?;
    }
    // what the launcher installed into the mods and what the player took out again: the copy must not bring either back
    let remembered = paths::dir(env, source_id).join(crate::mods::STATE_FILE);
    if remembered.is_file() {
        let _ = files::copy_replace(&remembered, &paths::dir(env, &new_id).join(crate::mods::STATE_FILE));
    }
    let icon = paths::icon_file(env, source_id);
    if icon.exists() {
        // falls back to the built-in icon
        let _ = files::copy_replace(&icon, &paths::icon_file(env, &new_id));
    }
    let duplicate = Instance {
        id: Some(new_id),
        name: Some(new_name.to_string()),
        created_at_epoch_millis: files::now_millis(),
        unknown: Map::new(),
        ..source.clone()
    };
    save(env, &duplicate)?;
    Ok(duplicate)
}

fn copy_directory_if_present(source: &Path, target: &Path) -> Result<()> {
    if !source.is_dir() {
        return Ok(());
    }
    let run = || -> std::io::Result<()> {
        for file in files::walk(source, usize::MAX)?.iter().filter(|f| f.is_file()) {
            let destination = target.join(file.strip_prefix(source).map_err(std::io::Error::other)?);
            if let Some(parent) = destination.parent() {
                std::fs::create_dir_all(parent)?;
            }
            files::copy_replace(file, &destination)?;
        }
        Ok(())
    };
    run().with_context(|| format!("Failed to copy {} while duplicating profile", source.display()))
}

pub fn delete(env: &Env, instance: &Instance) -> Result<()> {
    let id = instance.id.as_deref().context("profile without id")?;
    services::get().release_instant_play(id);
    let dir = paths::dir(env, id);
    // a blank id would be the folder of all profiles
    anyhow::ensure!(dir != paths::root(env), "profile without id");
    if !dir.exists() {
        return Ok(());
    }
    files::delete_tree(&dir, false)
        .with_context(|| format!("Failed to delete profile {}", instance.name.as_deref().unwrap_or("null")))
}
