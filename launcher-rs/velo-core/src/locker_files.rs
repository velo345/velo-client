//! The Locker files the launcher shares with a running game (`config/accounts/<uuid>/cosmetics-*.json`,
//! `name-style.json`, `loadout-active.txt`, `pets.json`). The game's twin is `AtomicFiles` + `SharedFileState`.
//!
//! - [`write`]: in one rename (a temp named with this process's id), so the game never reads half a file - it took an
//!   empty one as "nothing equipped".
//! - [`read_object`]: a file the game is writing in place (game versions before this one) is read again for a moment
//!   instead of being taken as `{}` - the next equip then wrote `{}` plus its one change, wiping the game's per-item
//!   settings.
//! - [`changed`]: the Locker watch asks whether someone else changed a file, by content. It used to drop every change
//!   that arrived while the launcher window had focus (taken for its own) - click back into the launcher within a
//!   second of equipping in game and the change was lost.

use std::collections::HashMap;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

/// A file whose mtime is this recent is always read again (coarse clocks); older ones only when mtime/size moved.
const RECENT_MILLIS: i64 = 3_000;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
struct Known {
    modified: i64,
    size: u64,
    hash: u64,
    exists: bool,
}

#[derive(Default)]
struct State {
    known: HashMap<PathBuf, Known>,
    /// Files that stayed broken through the retries (path -> modified, size): read as `{}` at once until they change.
    broken: HashMap<PathBuf, (i64, u64)>,
}

fn state() -> std::sync::MutexGuard<'static, State> {
    static STATE: OnceLock<Mutex<State>> = OnceLock::new();
    STATE.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner())
}

fn hash(bytes: &[u8]) -> u64 {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    bytes.hash(&mut h);
    h.finish()
}

fn millis(t: SystemTime) -> i64 {
    t.duration_since(UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

fn stat(file: &Path) -> io::Result<(i64, u64)> {
    let m = std::fs::metadata(file)?;
    Ok((m.modified().map(millis).unwrap_or(0), m.len()))
}

// ---- writing ----

/// Replaces `target` in one rename; creates the folder. Remembers the content as this launcher's own write.
pub fn write(target: &Path, bytes: impl AsRef<[u8]>) -> io::Result<()> {
    let bytes = bytes.as_ref();
    let dir = target.parent().filter(|p| !p.as_os_str().is_empty()).unwrap_or(Path::new("."));
    std::fs::create_dir_all(dir)?;
    let name = target.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_nanos());
    let temp = dir.join(format!(".{name}.{}.{nanos}.tmp", std::process::id()));
    let result = (|| {
        std::fs::write(&temp, bytes)?;
        let mut attempt = 0u64;
        loop {
            match std::fs::rename(&temp, target) {
                Ok(()) => return Ok(()),
                // Windows: the game has the file open this very moment - retry, then write in place rather than lose it
                Err(e) if attempt < 8 && (e.kind() == io::ErrorKind::PermissionDenied || cfg!(windows)) => {
                    std::thread::sleep(Duration::from_millis(10 + attempt * 10));
                    attempt += 1;
                }
                Err(e) if e.kind() == io::ErrorKind::PermissionDenied => return std::fs::write(target, bytes),
                Err(e) => return Err(e),
            }
        }
    })();
    let _ = std::fs::remove_file(&temp);
    result?;
    note_written(target, bytes);
    Ok(())
}

fn note_written(file: &Path, bytes: &[u8]) {
    let (modified, size) = stat(file).unwrap_or((0, bytes.len() as u64));
    state().known.insert(file.to_path_buf(), Known { modified, size, hash: hash(bytes), exists: true });
}

// ---- equipped means visible ----

/// Something of `slot` (cape, wings, aura, killfx, pets, emotes; None = nothing) was equipped here: the game switches
/// that module (and its "Show Mine") on - now if it runs, else at its next start - so "equipped" always means
/// "visible". The launcher can't flip the game's modules itself; `locker-show.json` holds {slot: millis}, the game
/// remembers what it already applied (its `LockerVisibility`).
pub fn request_show(env: &crate::env::Env, slot: Option<&str>) {
    let Some(slot) = slot else {
        return;
    };
    static LOCK: Mutex<()> = Mutex::new(());
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let file = crate::data::velo_paths::account_config(env, "locker-show.json");
    let mut o = read_object(&file);
    o[slot] = serde_json::Value::from(millis(SystemTime::now()));
    // read-only config: the equip itself still goes through
    let _ = write(&file, o.to_string());
}

// ---- reading ----

/// A whole JSON object (not cut off mid-write, not just truncated); any other kind of file is whole by definition.
fn complete(file: &Path, bytes: &[u8]) -> bool {
    if file.extension().is_none_or(|e| e != "json") {
        return true;
    }
    serde_json::from_slice::<serde_json::Value>(bytes).is_ok_and(|v| v.is_object())
}

/// The file's JSON object; `{}` when it's missing or stays broken. Waits up to ~200 ms for a half-written one.
pub fn read_object(file: &Path) -> serde_json::Value {
    let empty = || serde_json::Value::Object(Default::default());
    let mut last = None;
    for attempt in 0..6u64 {
        let Ok(now) = stat(file) else {
            return empty();
        };
        if state().broken.get(file) == Some(&now) {
            return empty();
        }
        last = Some(now);
        if let Ok(bytes) = std::fs::read(file) {
            if let Ok(value) = serde_json::from_slice::<serde_json::Value>(&bytes) {
                if value.is_object() {
                    state().broken.remove(file);
                    return value;
                }
            }
        }
        std::thread::sleep(Duration::from_millis(10 + attempt * 10));
    }
    if let Some(now) = last {
        state().broken.insert(file.to_path_buf(), now);
    }
    empty()
}

// ---- who changed it ----

fn read_known(file: &Path) -> Option<Known> {
    match std::fs::read(file) {
        Ok(bytes) => {
            if !complete(file, &bytes) {
                return None;
            }
            let modified = stat(file).map(|s| s.0).unwrap_or(0);
            Some(Known { modified, size: bytes.len() as u64, hash: hash(&bytes), exists: true })
        }
        Err(e) if e.kind() == io::ErrorKind::NotFound => Some(Known { modified: 0, size: 0, hash: 0, exists: false }),
        Err(_) => None,
    }
}

/// Takes the file as it is now as seen (first look, or another account's files now).
pub fn baseline(file: &Path) {
    if let Some(now) = read_known(file) {
        state().known.insert(file.to_path_buf(), now);
    }
}

/// True when the file's content differs from what the launcher last read here or wrote itself. False while it's
/// half-written (it stays unrecorded, so the next call looks again).
pub fn changed(file: &Path) -> bool {
    let before = state().known.get(file).copied();
    if let Some(before) = before {
        let (modified, size, exists) = match stat(file) {
            Ok((m, s)) => (m, s, true),
            Err(e) if e.kind() == io::ErrorKind::NotFound => (0, 0, false),
            Err(_) => return false,
        };
        let recent = exists && (millis(SystemTime::now()) - modified).abs() < RECENT_MILLIS;
        if !recent && exists == before.exists && modified == before.modified && size == before.size {
            return false;
        }
    }
    let Some(now) = read_known(file) else {
        return false;
    };
    state().known.insert(file.to_path_buf(), now);
    match before {
        None => now.exists,
        Some(before) => before.hash != now.hash || before.exists != now.exists,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir() -> PathBuf {
        let dir = std::env::temp_dir().join(format!("velo-locker-files-{}", crate::files::uuid()));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn own_writes_are_not_changes_but_the_games_are() {
        let dir = temp_dir();
        let file = dir.join("cosmetics-wings.json");
        write(&file, r#"{"wingsId":"phoenix"}"#).unwrap();
        baseline(&file);
        assert!(!changed(&file));
        write(&file, r#"{"wingsId":"angel"}"#).unwrap();
        assert!(!changed(&file), "the launcher's own write");
        // the game rewrites it: same size, same mtime
        let mtime = std::fs::metadata(&file).unwrap().modified().unwrap();
        std::fs::write(&file, r#"{"wingsId":"demon"}"#).unwrap();
        std::fs::File::options().write(true).open(&file).unwrap().set_modified(mtime).unwrap();
        assert!(changed(&file), "a rewrite with the same size in the same clock tick");
        assert!(!changed(&file), "reported once");
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn half_written_files_wait() {
        let dir = temp_dir();
        let file = dir.join("cosmetics-aura.json");
        write(&file, r#"{"auraId":"orbit"}"#).unwrap();
        baseline(&file);
        std::fs::write(&file, "").unwrap();
        assert!(!changed(&file), "truncated by an in-place writer");
        std::fs::write(&file, r#"{"auraId":"emb"#).unwrap();
        assert!(!changed(&file), "cut off");
        std::fs::write(&file, r#"{"auraId":"ember"}"#).unwrap();
        assert!(changed(&file));
        std::fs::remove_file(&file).unwrap();
        assert!(changed(&file), "deleted");
        assert!(!changed(&file));
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn text_files_may_be_empty() {
        let dir = temp_dir();
        let file = dir.join("loadout-active.txt");
        write(&file, "Look 1").unwrap();
        baseline(&file);
        std::fs::write(&file, "").unwrap();
        assert!(changed(&file), "no active loadout is a state of its own");
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn writes_leave_no_temp_files_and_reads_survive_broken_files() {
        let dir = temp_dir();
        let file = dir.join("cosmetics-killfx.json");
        write(&file, r#"{"effectId":"shatter"}"#).unwrap();
        write(&file, r#"{"effectId":"glitch"}"#).unwrap();
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);
        assert_eq!(read_object(&file)["effectId"], "glitch");
        std::fs::write(&file, "{\"effectId\":").unwrap();
        assert!(read_object(&file).as_object().unwrap().is_empty());
        let started = std::time::Instant::now();
        assert!(read_object(&file).as_object().unwrap().is_empty());
        assert!(started.elapsed() < Duration::from_millis(50), "a file known to be broken isn't waited for again");
        assert!(read_object(&dir.join("missing.json")).as_object().unwrap().is_empty());
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
