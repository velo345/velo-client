//! `launch/PlusAddons`: the invite-only Addons - the server hands the jar to the players the owner picked.
//! (The parking of a jar built for another client version is velo-core's `disable_mismatched_addons`.)

use crate::server::Server;
use crate::update_service::sha256;
use crate::log;
use anyhow::{anyhow, bail, Context, Result};
use serde_json::Value;
use std::path::{Path, PathBuf};
use velo_core::env::Env;
use velo_core::version::GameVersion;

/// What a profile's mods folder has of the Addons.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum State {
    NotInstalled,
    Enabled,
    Disabled,
    /// Parked as `.jar.mismatch`: built for a different Velo Client version than this profile has.
    Mismatch,
}

fn list(dir: &Path) -> std::io::Result<Vec<(String, PathBuf)>> {
    let mut out = Vec::new();
    for entry in std::fs::read_dir(dir)? {
        let entry = entry?;
        out.push((entry.file_name().to_string_lossy().into_owned(), entry.path()));
    }
    out.sort();
    Ok(out)
}

pub(crate) fn is_addons_jar(name: &str) -> bool {
    name.starts_with("velo-addons-") && (name.ends_with(".jar") || name.ends_with(".jar.disabled") || name.ends_with(".jar.mismatch"))
}

fn is_velo_jar(name: &str) -> bool {
    name.starts_with("velo-client-") && name.ends_with(".jar")
}

fn addons(dir: &Path) -> std::io::Result<Vec<(String, PathBuf)>> {
    Ok(list(dir)?.into_iter().filter(|(n, _)| is_addons_jar(n)).collect())
}

pub fn state(mods_dir: &Path) -> State {
    match addons(mods_dir) {
        Ok(installed) if !installed.is_empty() => {
            if installed.iter().any(|(n, _)| n.ends_with(".jar")) {
                State::Enabled
            } else if installed.iter().any(|(n, _)| n.ends_with(".mismatch")) {
                State::Mismatch
            } else {
                State::Disabled
            }
        }
        _ => State::NotInstalled,
    }
}

/// "Add to this profile": installs (or updates) and switches on. The problem, or None. Off the UI thread.
pub fn install_now(env: &Env, server: &dyn Server, mods_dir: &Path, version: &GameVersion) -> Option<String> {
    set_enabled(mods_dir, true);
    let mut problem = sync_inner(env, server, mods_dir, version, true);
    velo_core::mods::disable_mismatched_addons(mods_dir);
    if problem.is_none() && state(mods_dir) == State::NotInstalled {
        problem = Some("The Addons didn't arrive - try again in a minute.".into());
    }
    if let Some(problem) = &problem {
        log::info(format!("Velo+ Addons not added to {}: {problem}", mods_dir.display()));
    }
    problem
}

/// For [`State::Mismatch`]: (needed client version, this profile's client version).
pub fn mismatch(mods_dir: &Path) -> Option<(String, String)> {
    let all = list(mods_dir).ok()?;
    let client = all.iter().filter(|(n, _)| is_velo_jar(n)).find_map(|(_, p)| mod_version(p))?;
    let wanted = all.iter().filter(|(n, _)| n.ends_with(".mismatch")).find_map(|(_, p)| required_client_version(p))?;
    Some((wanted, client))
}

/// Switches an installed Addons jar on or off.
pub fn set_enabled(mods_dir: &Path, enabled: bool) {
    let moved = (|| -> std::io::Result<()> {
        for (name, jar) in addons(mods_dir)? {
            let to = if enabled {
                name.strip_suffix(".disabled").map(str::to_string)
            } else if name.ends_with(".jar") {
                Some(format!("{name}.disabled"))
            } else {
                // off on purpose now: a matching build must not switch it back on
                name.strip_suffix(".mismatch").filter(|n| n.ends_with(".jar")).map(|n| format!("{n}.disabled"))
            };
            if let Some(to) = to {
                std::fs::rename(&jar, jar.with_file_name(to))?;
            }
        }
        Ok(())
    })();
    if let Err(e) = moved {
        log::warn("Couldn't switch the Velo Client Addons", Some(&e));
    }
}

/// Removes the Addons jar(s) from a profile.
pub fn remove(mods_dir: &Path) {
    let removed = (|| -> std::io::Result<()> {
        for (_, jar) in addons(mods_dir)? {
            std::fs::remove_file(jar)?;
        }
        Ok(())
    })();
    if let Err(e) = removed {
        log::warn("Couldn't remove the Velo Client Addons", Some(&e));
    }
}

/// At every launch: keeps added Addons up to date (or switches them off when access ended); never adds them.
pub fn sync(env: &Env, server: &dyn Server, mods_dir: &Path, version: &GameVersion) {
    sync_inner(env, server, mods_dir, version, false);
}

/// `install`: add them even if the profile doesn't have them yet. Returns why it stopped.
fn sync_inner(env: &Env, server: &dyn Server, mods_dir: &Path, version: &GameVersion, install: bool) -> Option<String> {
    let status = server.plus_status().map_err(|e| e.message).and_then(|s| {
        let member = s.get("plus").and_then(Value::as_bool).ok_or("no answer")?;
        // only the players the owner gave the Addons to; nobody else is told they exist
        Ok((member, s.get("addons").and_then(Value::as_bool).unwrap_or(false)))
    });
    let (member, access) = match status {
        Ok(v) => v,
        // offline / signed out: no change
        Err(e) => return Some(format!("Couldn't reach the Velo server ({e}) - check that you're online and signed in.")),
    };
    if member || access {
        // the signed proof the game checks offline
        let proof = (|| -> Result<()> {
            let answer = server.plus_token()?;
            let token = answer.get("token").and_then(Value::as_str).context("no token")?;
            std::fs::create_dir_all(env.config())?;
            std::fs::write(env.config().join("velo-plus.json"), serde_json::json!({ "token": token }).to_string())?;
            Ok(())
        })();
        if let Err(e) = proof {
            log::warn("Couldn't fetch the Velo+ proof", Some(&e));
        }
    }
    match apply(env, server, mods_dir, version, access, install) {
        Ok(problem) => problem,
        Err(e) => {
            log::warn(format!("Couldn't sync the Velo Client Addons in {}", mods_dir.display()), Some(&e));
            Some(format!("Couldn't install the Addons: {e}"))
        }
    }
}

fn apply(env: &Env, server: &dyn Server, mods_dir: &Path, version: &GameVersion, access: bool, install: bool) -> Result<Option<String>> {
    let installed = addons(mods_dir)?;
    if !access {
        for (name, jar) in &installed {
            if name.ends_with(".jar") {
                std::fs::rename(jar, jar.with_file_name(format!("{name}.disabled")))?;
                log::info(format!("No access - disabled {name}"));
            }
        }
        return Ok(Some("Not available for this account.".into()));
    }
    if installed.is_empty() && !install {
        return Ok(None); // opt-in: only profiles the player added them to
    }
    let published = server.plus_addons()?;
    let entry = published
        .get("addons")
        .and_then(Value::as_array)
        .context("no addons list")?
        .iter()
        .rev()
        .find(|e| e.get("mc").and_then(Value::as_str) == Some(version.id));
    let Some(entry) = entry else {
        return Ok(Some(format!("No Addons are published for Minecraft {} yet.", version.id)));
    };
    let disabled = !installed.is_empty() && installed.iter().all(|(n, _)| n.ends_with(".disabled"));
    let dest = mods_dir.join(format!("velo-addons-{}.jar{}", version.id, if disabled { ".disabled" } else { "" }));
    let sha = entry.get("sha256").and_then(Value::as_str).context("no checksum")?;
    if let [(name, only)] = installed.as_slice() {
        if *only == dest && sha == sha256(&std::fs::read(&dest)?) {
            return Ok(None);
        }
        if name.ends_with(".mismatch") && sha == sha256(&std::fs::read(only)?) {
            return Ok(None); // the server still has the build that didn't fit: leave it parked
        }
    }
    if keep_local_build(&installed, entry) {
        return Ok(None);
    }
    let jar = cached_or_download(env, server, version.id, sha)?;
    for (name, old) in &installed {
        if let Err(e) = std::fs::remove_file(old) {
            log::warn(format!("Couldn't remove old addons jar {name}"), Some(&e));
        }
    }
    std::fs::write(&dest, jar)?;
    log::info(format!("Installed Velo Client Addons for {}", version.id));
    Ok(None)
}

/// A locally built Addons jar that fits this profile's client stays when the server only has Addons for another
/// client version.
fn keep_local_build(installed: &[(String, PathBuf)], entry: &Value) -> bool {
    let [(name, jar)] = installed else {
        return false;
    };
    if !name.ends_with(".jar") {
        return false;
    }
    let client = jar.parent().and_then(client_version);
    let (Some(client), Some(wanted)) = (client, required_client_version(jar)) else {
        return false;
    };
    if wanted != client {
        return false;
    }
    entry.get("version").and_then(Value::as_str).is_none_or(|server| !client.starts_with(&format!("{server}+")) && client != server)
}

fn client_version(mods_dir: &Path) -> Option<String> {
    list(mods_dir).ok()?.iter().find(|(n, _)| is_velo_jar(n)).and_then(|(_, p)| mod_version(p))
}

fn mod_json(jar: &Path) -> Option<Value> {
    let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(jar).ok()?)).ok()?;
    let mut text = String::new();
    std::io::Read::read_to_string(&mut zip.by_name("fabric.mod.json").ok()?, &mut text).ok()?;
    velo_core::modinfo::lenient_json(&text)
}

fn mod_version(jar: &Path) -> Option<String> {
    mod_json(jar)?.get("version")?.as_str().map(str::to_string)
}

/// The exact velo-client version an Addons jar depends on ("0.9.0+26.2"), None when it doesn't pin one.
fn required_client_version(jar: &Path) -> Option<String> {
    let dep = mod_json(jar)?.get("depends")?.get("velo-client")?.clone();
    let value = match dep.as_array() {
        Some(all) => all.first()?.as_str()?.to_string(),
        None => dep.as_str()?.to_string(),
    };
    let value = value.trim_start_matches(|c: char| c == '=' || c.is_ascii_whitespace()).trim().to_string();
    let valid = value.starts_with(|c: char| c.is_ascii_digit()) && value.chars().all(|c| c.is_ascii_alphanumeric() || ".+-".contains(c));
    valid.then_some(value)
}

fn cached_or_download(env: &Env, server: &dyn Server, mc: &str, sha: &str) -> Result<Vec<u8>> {
    // the checksum becomes part of a file name
    if !sha.chars().all(|c| c.is_ascii_hexdigit()) {
        bail!("The server sent a broken checksum");
    }
    let cache = env.root.join("cache").join("addons").join(format!("{mc}-{sha}.jar"));
    if cache.exists() {
        return Ok(std::fs::read(cache)?);
    }
    let jar = server.plus_addon_jar(mc).map_err(|e| anyhow!(e.message))?;
    if sha != sha256(&jar) {
        bail!("The downloaded Addons jar doesn't match its checksum");
    }
    std::fs::create_dir_all(cache.parent().context("no cache folder")?)?;
    std::fs::write(&cache, &jar)?;
    Ok(jar)
}
