//! `data/VeloPaths`: the account the per-account files belong to, and the shared folders. (The roots themselves are
//! in `paths` / `Env`.)

use crate::env::Env;
use crate::files;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::RwLock;

static ACCOUNT: RwLock<Option<String>> = RwLock::new(None);

/// The Minecraft account (dashless uuid) the per-account files belong to; None = none known yet.
pub fn set_account(uuid: Option<&str>) {
    let value = uuid.filter(|u| !files::strip(u).is_empty()).map(|u| u.replace('-', "").to_lowercase());
    *ACCOUNT.write().unwrap_or_else(|e| e.into_inner()) = value;
}

pub fn account() -> Option<String> {
    ACCOUNT.read().unwrap_or_else(|e| e.into_inner()).clone()
}

/// A config file that belongs to one Minecraft account - what it wears, its name style, its active look. The old
/// global file goes once to the first account that asks for it (`accounts/legacy-owner.txt`), never to a second one.
pub fn account_config(env: &Env, file_name: &str) -> PathBuf {
    let Some(uuid) = account() else {
        return env.config().join(file_name);
    };
    account_config_of(&env.config(), &uuid, file_name)
}

fn account_config_of(config: &Path, uuid: &str, file_name: &str) -> PathBuf {
    let dir = config.join("accounts").join(uuid);
    let file = dir.join(file_name);
    let legacy = config.join(file_name);
    if !dir.is_dir() {
        // the write after this reports a failure
        let _ = std::fs::create_dir_all(&dir);
    }
    if !file.exists() && legacy.exists() {
        let run = || -> io::Result<()> {
            let owner = config.join("accounts").join("legacy-owner.txt");
            if !owner.exists() {
                std::fs::write(&owner, uuid)?;
            }
            if uuid == files::strip(&std::fs::read_to_string(&owner)?) {
                std::fs::copy(&legacy, &file)?;
            }
            Ok(())
        };
        // starts empty for this account then
        let _ = run();
    }
    file
}

pub fn profiles(env: &Env) -> PathBuf {
    env.root.join("profiles")
}

pub fn capes(env: &Env) -> PathBuf {
    env.root.join("capes")
}

pub fn logs(env: &Env) -> PathBuf {
    env.app_dir().join("logs")
}

pub fn manifest_file(env: &Env) -> PathBuf {
    env.root.join("manifest.json")
}

pub fn ensure_directories(env: &Env) -> io::Result<()> {
    for dir in [env.root.clone(), env.config(), profiles(env), capes(env), logs(env)] {
        std::fs::create_dir_all(dir)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn legacy_file_goes_to_the_first_account_only() {
        let dir = std::env::temp_dir().join(format!("velo-paths-{}", files::uuid()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("pets.json"), "{}").unwrap();
        assert!(account_config_of(&dir, "aaa", "pets.json").exists());
        assert!(!account_config_of(&dir, "bbb", "pets.json").exists());
        assert!(!account_config_of(&dir, "bbb", "pets.json").exists());
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
