//! `auth/AuthSession`: every signed-in account in `config/account.json`, one marked active.

use super::session::MinecraftSession;
use crate::core::Core;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::Duration;
use velo_core::data::velo_paths;
use velo_core::{gson, log};

const CONFIG_ID: &str = "account.json";

#[derive(Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct AccountsFile {
    accounts: Vec<MinecraftSession>,
    #[serde(skip_serializing_if = "Option::is_none")]
    active_uuid: Option<String>,
}

pub struct AuthSession {
    core: Arc<Core>,
    /// account.json existed but couldn't be read: the next write keeps the unreadable file instead of losing it.
    unreadable: AtomicBool,
}

fn sibling(path: &Path, name: String) -> PathBuf {
    path.with_file_name(name)
}

impl AuthSession {
    pub fn new(core: Arc<Core>) -> AuthSession {
        AuthSession { core, unreadable: AtomicBool::new(false) }
    }

    fn path(&self) -> PathBuf {
        self.core.env.config().join(CONFIG_ID)
    }

    /// The currently active account, if any are saved.
    pub fn load_cached(&self) -> Option<MinecraftSession> {
        let file = self.load();
        let active = file.active_uuid.as_deref();
        file.accounts.iter().find(|a| Some(a.uuid.as_str()) == active).or_else(|| file.accounts.first()).cloned()
    }

    /// Every saved account, active one first.
    pub fn load_all_accounts(&self) -> Vec<MinecraftSession> {
        let file = self.load();
        let active = file.active_uuid.clone();
        let mut ordered = file.accounts;
        ordered.sort_by_key(|a| Some(&a.uuid) != active.as_ref());
        ordered
    }

    /// Adds or updates an account by uuid and marks it active.
    pub fn save(&self, session: &MinecraftSession) {
        let mut accounts = self.load().accounts;
        accounts.retain(|a| a.uuid != session.uuid);
        accounts.push(session.clone());
        self.write(&AccountsFile { accounts, active_uuid: Some(session.uuid.clone()) });
    }

    /// New tokens for a saved account; the active one stays active.
    pub fn update(&self, session: &MinecraftSession) {
        let mut file = self.load();
        let Some(saved) = file.accounts.iter_mut().find(|a| a.uuid == session.uuid) else { return };
        *saved = session.clone();
        self.write(&file);
    }

    /// Switches the active account to an already saved one, without re-authenticating.
    pub fn switch_to(&self, uuid: &str) -> Option<MinecraftSession> {
        let file = self.load();
        let found = file.accounts.iter().find(|a| a.uuid == uuid).cloned()?;
        self.write(&AccountsFile { accounts: file.accounts, active_uuid: Some(uuid.to_string()) });
        Some(found)
    }

    /// Signs out one account; the first remaining one becomes active and is returned.
    pub fn remove(&self, uuid: &str) -> Option<MinecraftSession> {
        let mut remaining = self.load().accounts;
        remaining.retain(|a| a.uuid != uuid);
        let active_uuid = remaining.first().map(|a| a.uuid.clone());
        let next = remaining.first().cloned();
        self.write(&AccountsFile { accounts: remaining, active_uuid });
        next
    }

    /// Wipes every saved account.
    pub fn clear(&self) {
        self.write(&AccountsFile::default());
    }

    /// A failed read is retried, then the last good copy is used; only if both fail it is "none", and the file is kept.
    fn load(&self) -> AccountsFile {
        let path = self.path();
        if !path.exists() {
            self.unreadable.store(false, Ordering::SeqCst);
            return AccountsFile::default();
        }
        for attempt in 0..3u64 {
            if let Some(file) = read(&path) {
                self.unreadable.store(false, Ordering::SeqCst);
                return file;
            }
            std::thread::sleep(Duration::from_millis(80 * (attempt + 1)));
        }
        if let Some(backup) = read(&sibling(&path, format!("{CONFIG_ID}.bak"))) {
            log::info("account.json couldn't be read - using the last good copy (account.json.bak)");
            self.unreadable.store(false, Ordering::SeqCst);
            return backup;
        }
        log::info("account.json couldn't be read and has no good copy - it is kept aside on the next save");
        self.unreadable.store(true, Ordering::SeqCst);
        AccountsFile::default()
    }

    /// Written to a temporary file and moved over the real one, so being killed mid-write never loses the sign-in.
    fn write(&self, file: &AccountsFile) {
        let result = (|| -> io::Result<()> {
            velo_paths::ensure_directories(&self.core.env)?;
            let path = self.path();
            let tmp = sibling(&path, format!("{CONFIG_ID}.tmp"));
            if path.exists() {
                if self.unreadable.load(Ordering::SeqCst) {
                    let kept = sibling(&path, format!("{CONFIG_ID}.broken-{}", super::session::now_millis()));
                    if !kept.exists() {
                        std::fs::copy(&path, kept)?;
                    }
                    self.unreadable.store(false, Ordering::SeqCst);
                } else if read(&path).is_some() {
                    std::fs::copy(&path, sibling(&path, format!("{CONFIG_ID}.bak")))?;
                }
            }
            let text = gson::to_string(file).map_err(io::Error::other)?;
            write_private(&tmp, text.as_bytes())?;
            move_into_place(&tmp, &path)
        })();
        if let Err(e) = result {
            // Never fatal: the session still works for this run.
            log::warn(format!("Failed to save account session: {e}"));
        }
    }
}

/// The file holds sign-in tokens: nobody else on this computer gets to read it.
fn write_private(path: &Path, bytes: &[u8]) -> io::Result<()> {
    #[cfg(unix)]
    {
        use std::io::Write;
        use std::os::unix::fs::OpenOptionsExt;
        let _ = std::fs::remove_file(path);
        std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(path)?.write_all(bytes)
    }
    #[cfg(not(unix))]
    {
        std::fs::write(path, bytes)
    }
}

/// One read of an accounts file; None when it can't be read or parsed.
fn read(path: &Path) -> Option<AccountsFile> {
    let text = std::fs::read_to_string(path).ok()?;
    let root: Value = serde_json::from_str(&text).ok()?;
    if root.is_null() {
        return None;
    }
    if root.get("accounts").is_some() {
        return crate::json::from_value(&root).ok();
    }
    // Legacy format from before account switching: a bare session.
    let legacy: MinecraftSession = crate::json::from_value(&root).ok()?;
    if legacy.uuid.is_empty() {
        return None;
    }
    let active_uuid = Some(legacy.uuid.clone());
    Some(AccountsFile { accounts: vec![legacy], active_uuid })
}

/// Windows refuses to replace a file another process has open for a moment: retry, then write in place.
fn move_into_place(tmp: &Path, path: &Path) -> io::Result<()> {
    for attempt in 0..5u64 {
        if std::fs::rename(tmp, path).is_ok() {
            return Ok(());
        }
        std::thread::sleep(Duration::from_millis(60 * (attempt + 1)));
    }
    std::fs::write(path, std::fs::read(tmp)?)?;
    let _ = std::fs::remove_file(tmp);
    Ok(())
}
