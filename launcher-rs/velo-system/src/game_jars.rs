//! The parts of `launch/GameJars` velo-core doesn't have: when the bundled jars were built, the Addons sync
//! around an install, and bringing idle profiles up to this launcher's jar.

use crate::server::Server;
use crate::update_service::{Progress, Updater};
use crate::{log, plus_addons, running};
use anyhow::{bail, Result};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard};
use velo_core::env::{Env, EnvRef};
use velo_core::version::{GameVersion, ORDINAL_1_21_11};

static JARS: Mutex<()> = Mutex::new(());

/// One writer at a time in `updates/gamejars` (Play, the background prefetch, mod updates, Repair): the same
/// `<key>.jar.part` must never be written twice at once. A Play that finds a prefetch running waits for it.
pub(crate) fn lock() -> MutexGuard<'static, ()> {
    JARS.lock().unwrap_or_else(|e| e.into_inner())
}

/// Release launchers carry no game jars: the Velo jar of the version about to be played is downloaded here when this
/// launcher has none for it (mirror first, GitHub after, resumable, size + SHA-256 checked) into `updates/gamejars`.
/// Ok(true): downloaded now. Ok(false): nothing to do, or no release has a jar for this version (old versions only).
pub fn ensure(updater: &Updater, version: &GameVersion, phase: &dyn Fn(&str), progress: Progress) -> Result<bool> {
    let env = &updater.env;
    if !velo_core::mods::needs_download(env, version.id) {
        return Ok(false);
    }
    phase(&format!("Downloading Velo Client for Minecraft {}...", version.id));
    let _jars = lock();
    if !velo_core::mods::needs_download(env, version.id) {
        return Ok(false); // a prefetch got it while this waited
    }
    let Some((release, asset, settled)) = updater.game_jar_asset(version.id)? else {
        if version.ordinal < ORDINAL_1_21_11 {
            log::info(format!("No release has a velo-client jar for Minecraft {} - launching without it", version.id));
            return Ok(false);
        }
        bail!("No Velo Client release has a jar for Minecraft {}", version.id);
    };
    updater.log(&format!("Game jar for {}: {} from release {release} ({} bytes)", version.id, asset.name, asset.size));
    std::fs::create_dir_all(updater.game_jars_dir())?;
    updater.download_asset(&asset, &updater.game_jars_dir().join(format!("{}.jar", version.id)), progress)?;
    updater.record_game_jars(&[(version.id, release.as_str(), &asset)], None, settled)?;
    Ok(true)
}

/// Play's download when the launcher has no jar for the profile's version, then the jar goes into the profile. When the
/// download can't be done (offline, both servers down) the profile keeps the Velo jar it has, or gets an older
/// download; only with no Velo jar anywhere is that an error.
pub fn fetch_for_play(updater: &Updater, server: &dyn Server, mods_dir: &Path, version: &GameVersion, listener: &dyn velo_core::launch::Listener) -> Result<()> {
    let env = &updater.env;
    // (a prefetch that finished meanwhile makes `ensure` a no-op; the jar still goes into the profile below)
    let progress = |t: &crate::update_service::Transfer| {
        if t.total > 0 {
            listener.bytes(t.done.max(0) as u64, t.total as u64);
            listener.progress(t.fraction());
        }
    };
    match ensure(updater, version, &|p| listener.phase(p), &progress) {
        Ok(_) => {}
        Err(e) => {
            if velo_jars(mods_dir).is_ok_and(|jars| !jars.is_empty()) {
                log::warn(format!("Couldn't download the Velo jar for {} - starting with the one the profile has", version.id), Some(&e));
                return Ok(());
            }
            if let Some(stale) = velo_core::mods::stale_jar_path(env, version.id) {
                log::warn(format!("Couldn't download the Velo jar for {} - using an older download", version.id), Some(&e));
                std::fs::create_dir_all(mods_dir)?;
                std::fs::copy(stale, mods_dir.join(format!("velo-client-{}.jar", version.id)))?;
                return Ok(());
            }
            return Err(e.context(format!(
                "Couldn't download Velo Client for Minecraft {} - check your internet connection and press Play again",
                version.id
            )));
        }
    }
    install_into(env, server, mods_dir, version)
}

/// At every start, in the background (so also right after a launcher update, whose zip has no game jars): the last
/// played profile's Velo jar is fetched when this launcher has none for it, so Play starts at once.
pub fn prefetch_last_played(env: &EnvRef, server: Arc<dyn Server>) {
    if env.dev {
        return;
    }
    let layout = velo_core::paths::Layout::new(&env.root);
    let instances = velo_core::store::load_instances(&layout);
    let last = velo_core::store::load_quick_launch(&layout)
        .into_iter()
        .filter(|q| q.instance_id.is_some())
        .max_by_key(|q| q.last_launched_epoch_millis)
        .and_then(|q| q.instance_id);
    let instance = last.and_then(|id| instances.iter().find(|i| i.id.as_deref() == Some(id.as_str()))).or(instances.first());
    let Some(version) = instance.and_then(|i| i.mc_version.as_deref()).and_then(|mc| GameVersion::by_id(mc).ok()) else {
        return;
    };
    if !velo_core::mods::needs_download(env, version.id) {
        return;
    }
    let updater = Updater::new(env.clone(), None, server);
    match ensure(&updater, &version, &|_| {}, &|_| {}) {
        Ok(true) => log::info(format!("Downloaded the Velo jar for Minecraft {} in the background", version.id)),
        Ok(false) => {}
        Err(e) => log::info(format!("Background download of the Velo jar for {} failed - Play tries again: {e:#}", version.id)),
    }
}

/// When the bundled jars were built into this launcher (0 if unknown).
pub fn bundled_at(env: &Env) -> i64 {
    crate::properties::load(&env.resources.join("gamejars").join("build.properties"))
        .ok()
        .and_then(|p| p.get("builtAt").cloned())
        .and_then(|v| v.trim().parse().ok())
        .unwrap_or(0)
}

/// `GameJars.installInto`: velo-core's jar install with the Addons sync Java does inside it.
pub fn install_into(env: &Env, server: &dyn Server, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    std::fs::create_dir_all(mods_dir)?;
    // before the client jar is replaced: a local Addons build is judged against the jar that is there
    if velo_core::mods::current_jar(env, version.id)?.is_some() {
        plus_addons::sync(env, server, mods_dir, version);
    }
    velo_core::mods::install_client_jar(env, mods_dir, version)
}

/// Whether `install_into` would leave this profile's mods folder exactly as it is: the Velo jar there is the one that
/// would be installed, no older Velo jar sits beside it and there are no Addons (those can be switched on, off or
/// replaced). Play asks this before ending an Instant Play game that waits for the profile.
pub fn is_current(env: &Env, mods_dir: &Path, version: &GameVersion) -> bool {
    let jar_name = format!("velo-client-{}.jar", version.id);
    let Ok(files) = std::fs::read_dir(mods_dir) else {
        return false;
    };
    for file in files {
        let Ok(file) = file else {
            return false;
        };
        let name = file.file_name().to_string_lossy().into_owned();
        if crate::plus_addons::is_addons_jar(&name) || name.starts_with("velo-client-") && name.ends_with(".jar") && name != jar_name {
            return false;
        }
    }
    match velo_core::mods::current_jar(env, version.id) {
        Ok(Some(bundled)) => std::fs::read(mods_dir.join(&jar_name)).is_ok_and(|have| have == bundled),
        Ok(None) => true,
        Err(_) => false,
    }
}

fn velo_jars(mods_dir: &Path) -> std::io::Result<Vec<PathBuf>> {
    let mut out = Vec::new();
    for entry in std::fs::read_dir(mods_dir)? {
        let entry = entry?;
        let name = entry.file_name().to_string_lossy().into_owned();
        if name.starts_with("velo-client-") && name.ends_with(".jar") {
            out.push(entry.path());
        }
    }
    out.sort();
    Ok(out)
}

/// Brings every profile that already has a Velo jar up to this launcher's one. Running profiles are left alone.
/// Call on a background thread.
pub fn refresh_profiles(env: &Env) {
    let mut jars: Vec<(&str, Option<Vec<u8>>)> = Vec::new();
    for instance in velo_core::store::load_instances(&velo_core::paths::Layout::new(&env.root)) {
        let name = instance.name.clone().unwrap_or_else(|| "null".into());
        let updated = (|| -> Result<bool> {
            let (Some(id), Some(mc)) = (instance.id.as_deref(), instance.mc_version.as_deref()) else {
                return Ok(false);
            };
            let version = GameVersion::by_id(mc)?;
            let mods_dir = env.mods_dir(id);
            if !mods_dir.is_dir() || running::count_running(id) > 0 {
                return Ok(false);
            }
            let installed = velo_jars(&mods_dir)?;
            if installed.is_empty() {
                return Ok(false); // no Velo in it (yet): Play decides
            }
            let index = match jars.iter().position(|(v, _)| *v == version.id) {
                Some(i) => i,
                None => {
                    jars.push((version.id, velo_core::mods::current_jar(env, version.id)?));
                    jars.len() - 1
                }
            };
            let Some(current) = &jars[index].1 else {
                return Ok(false);
            };
            let dest = mods_dir.join(format!("velo-client-{}.jar", version.id));
            if installed == [dest.clone()] && std::fs::read(&dest)? == *current {
                return Ok(false);
            }
            // the new one first, complete, then the old ones go
            let partial = mods_dir.join(format!("velo-client-{}.jar.part", version.id));
            std::fs::write(&partial, current)?;
            std::fs::rename(&partial, &dest)?;
            for old in installed.iter().filter(|p| **p != dest) {
                match std::fs::remove_file(old) {
                    Err(e) if e.kind() != std::io::ErrorKind::NotFound => return Err(e.into()),
                    _ => {}
                }
            }
            velo_core::mods::disable_mismatched_addons(&mods_dir);
            Ok(true)
        })();
        match updated {
            Ok(true) => log::info(format!("Updated the Velo jar of profile {name}")),
            Ok(false) => {}
            Err(e) => log::warn(format!("Couldn't update the Velo jar of profile {name} - Play will"), Some(&e)),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The Velo server's releases.json and its files, with byte ranges; every request is noted.
    struct Mirror {
        files: Vec<(String, Vec<u8>)>,
        asked: Mutex<Vec<String>>,
    }

    impl crate::http::Http for Mirror {
        fn get(&self, url: &str, headers: &[(&str, String)], _: std::time::Duration) -> std::io::Result<crate::http::Response> {
            let range = headers.iter().find(|(n, _)| *n == "Range").map(|(_, v)| v.clone());
            self.asked.lock().unwrap().push(format!("{url} {}", range.clone().unwrap_or_default()));
            let Some((_, bytes)) = self.files.iter().find(|(u, _)| u == url) else {
                return Ok(crate::http::Response { status: 404, headers: vec![], body: Box::new(std::io::empty()) });
            };
            let from = range.and_then(|r| r.strip_prefix("bytes=")?.strip_suffix('-')?.parse::<usize>().ok()).unwrap_or(0);
            let body = bytes[from..].to_vec();
            let headers = vec![("content-length".to_string(), body.len().to_string())];
            Ok(crate::http::Response { status: if from > 0 { 206 } else { 200 }, headers, body: Box::new(std::io::Cursor::new(body)) })
        }
    }

    const MIRROR: &str = "https://mirror.test/dl/";

    fn asset(name: &str, release: &str, bytes: &[u8]) -> serde_json::Value {
        serde_json::json!({"name": name, "browser_download_url": format!("{MIRROR}v{release}/{name}"), "size": bytes.len(),
            "digest": format!("sha256:{}", crate::update_service::sha256(bytes)), "updated_at": "2026-12-01T10:00:00Z", "id": bytes.len()})
    }

    fn updater(root: &Path, app_version: &str) -> (Updater, Arc<Mirror>) {
        let (old, new, legacy) = (b"old 26.2 jar".to_vec(), b"the new 26.2 jar from 1.7.0".to_vec(), b"legacy".to_vec());
        let releases = serde_json::json!([
            {"tag_name": "v1.6.2", "draft": false, "assets": [asset("velo-client-1.6.2+26.2.jar", "1.6.2", &old), asset("velo-client-1.2.0+mc1.8.9.jar", "1.6.2", &legacy)]},
            {"tag_name": "v1.7.0", "draft": false, "assets": [asset("velo-client-1.7.0+26.2.jar", "1.7.0", &new), asset("velo-client-1.7.0+26.2-sources.jar", "1.7.0", b"src")]},
            {"tag_name": "v1.8.0", "draft": true, "assets": [asset("velo-client-1.8.0+26.2.jar", "1.8.0", b"draft")]},
            {"tag_name": "updatetest-1.9.0", "draft": false, "assets": [asset("velo-client-1.9.0+26.2.jar", "1.9.0", b"test")]}
        ]);
        let mirror = Arc::new(Mirror {
            files: vec![
                (format!("{MIRROR}releases.json"), releases.to_string().into_bytes()),
                ("https://api.github.test/releases".into(), releases.to_string().into_bytes()),
                (format!("{MIRROR}v1.6.2/velo-client-1.6.2+26.2.jar"), old),
                (format!("{MIRROR}v1.7.0/velo-client-1.7.0+26.2.jar"), new),
                (format!("{MIRROR}v1.6.2/velo-client-1.2.0+mc1.8.9.jar"), legacy),
            ],
            asked: Mutex::new(Vec::new()),
        });
        let mut env = Env::new(app_version.into(), false, root.join("res"), root.join("no-java"));
        env.root = root.join("data");
        let mut updater = Updater::new(Arc::new(env), None, Arc::new(crate::server::Offline));
        updater.http = mirror.clone();
        updater.urls.mirror = MIRROR.into();
        updater.urls.github_downloads = "https://github.test/releases/download/".into();
        updater.urls.releases = "https://api.github.test/releases".into();
        updater.pause_scale = 0.0;
        (updater, mirror)
    }

    #[test]
    fn play_downloads_only_the_jar_it_needs() {
        let root = std::env::temp_dir().join(format!("velo-jar-fetch-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        let (u, mirror) = updater(&root, "1.7.0");
        let v26 = GameVersion::by_id("26.2").unwrap();
        // the right asset: newest release >= the launcher, no draft, no test tag, no sources jar; 1.8.9 by its own name
        assert_eq!(u.game_jar_asset("26.2").unwrap().map(|(v, a, _)| (v, a.name)), Some(("1.7.0".into(), "velo-client-1.7.0+26.2.jar".into())));
        assert_eq!(u.game_jar_asset("1.8.9").unwrap().map(|(_, a, _)| a.name), Some("velo-client-1.2.0+mc1.8.9.jar".into()));
        assert_eq!(u.game_jar_asset("1.21.11").unwrap(), None);
        // an older launcher's cache: one shared version for every jar; a stale 1.21.11 jar must stay stale
        let dir = u.game_jars_dir();
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("1.21.11.jar"), b"1.6.2 build").unwrap();
        std::fs::write(dir.join("cache.properties"), "version=1.6.2\nassets=1:2\n").unwrap();
        assert!(velo_core::mods::needs_download(&u.env, "26.2") && velo_core::mods::needs_download(&u.env, "1.21.11"));
        // an interrupted download resumes with a byte range
        std::fs::write(dir.join("26.2.jar.part"), b"the new").unwrap();
        assert!(ensure(&u, &v26, &|_| {}, &|_| {}).unwrap());
        assert_eq!(std::fs::read(dir.join("26.2.jar")).unwrap(), b"the new 26.2 jar from 1.7.0");
        assert!(mirror.asked.lock().unwrap().iter().any(|a| a.ends_with("velo-client-1.7.0+26.2.jar bytes=7-")), "{:?}", mirror.asked.lock().unwrap());
        assert!(!velo_core::mods::needs_download(&u.env, "26.2"));
        assert!(velo_core::mods::needs_download(&u.env, "1.21.11"), "the stale jar didn't become current");
        assert!(!ensure(&u, &v26, &|_| {}, &|_| {}).unwrap(), "second time: nothing to do");
        let props = crate::properties::load(&dir.join("cache.properties")).unwrap();
        assert_eq!(props.get("jar.26.2").map(String::as_str), Some("1.7.0"));
        assert_eq!(props.get("jar.1.21.11").map(String::as_str), Some("1.6.2"));
        assert_eq!(props.get("version").map(String::as_str), Some("1.6.2"), "the shared version is left for older launchers");
        assert!(props.get("assets").is_some_and(|a| a.starts_with("1:2,")));
        // Play puts it into the profile
        let mods = root.join("mods");
        fetch_for_play(&u, &crate::server::Offline, &mods, &v26, &velo_core::launch::Silent).unwrap();
        assert_eq!(std::fs::read(mods.join("velo-client-26.2.jar")).unwrap(), b"the new 26.2 jar from 1.7.0");
        // a launcher newer than every release takes the newest jar there is, and keeps it
        let (hotfix, _) = updater(&root, "1.7.0.1");
        assert!(velo_core::mods::needs_download(&hotfix.env, "26.2"));
        assert!(ensure(&hotfix, &v26, &|_| {}, &|_| {}).unwrap());
        assert!(!velo_core::mods::needs_download(&hotfix.env, "26.2"));
        // offline with no jar anywhere: a clear error, not a game without Velo
        let (mut offline, _) = updater(&root.join("fresh"), "1.7.0");
        offline.http = Arc::new(Mirror { files: vec![], asked: Mutex::new(Vec::new()) });
        let fresh_mods = root.join("fresh-mods");
        let err = fetch_for_play(&offline, &crate::server::Offline, &fresh_mods, &v26, &velo_core::launch::Silent).unwrap_err();
        assert!(format!("{err:#}").contains("Couldn't download Velo Client for Minecraft 26.2"), "{err:#}");
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn only_a_changed_jar_is_not_current() {
        let root = std::env::temp_dir().join(format!("velo-jar-test-{}", std::process::id()));
        let (resources, mods) = (root.join("res"), root.join("mods"));
        std::fs::create_dir_all(resources.join("gamejars")).unwrap();
        std::fs::create_dir_all(&mods).unwrap();
        let mut env = Env::new("1.0.0".into(), true, resources.clone(), root.join("no-java"));
        env.root = root.join("data");
        let version = GameVersion::by_id("1.21.11").unwrap();
        assert!(is_current(&env, &mods, &version), "nothing bundled: nothing to replace");
        std::fs::write(resources.join("gamejars/1.21.11.jar"), b"new").unwrap();
        assert!(!is_current(&env, &mods, &version), "missing");
        std::fs::write(mods.join("velo-client-1.21.11.jar"), b"old").unwrap();
        assert!(!is_current(&env, &mods, &version), "other build");
        std::fs::write(mods.join("velo-client-1.21.11.jar"), b"new").unwrap();
        assert!(is_current(&env, &mods, &version), "same build");
        std::fs::write(mods.join("velo-client-1.21.10.jar"), b"new").unwrap();
        assert!(!is_current(&env, &mods, &version), "older Velo jar beside it");
        std::fs::remove_file(mods.join("velo-client-1.21.10.jar")).unwrap();
        std::fs::write(mods.join("velo-addons-1.21.11.jar.disabled"), b"a").unwrap();
        assert!(!is_current(&env, &mods, &version), "Addons present");
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn a_mirror_without_the_new_release_does_not_pin_the_old_jar() {
        let root = std::env::temp_dir().join(format!("velo-jar-lag-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        let (mut u, _) = updater(&root, "1.7.0");
        let (old, new) = (b"old 26.2 jar".to_vec(), b"the new 26.2 jar from 1.7.0".to_vec());
        let mirror_list = serde_json::json!([{"tag_name": "v1.6.2", "draft": false, "assets": [asset("velo-client-1.6.2+26.2.jar", "1.6.2", &old)]}]);
        let github_list = serde_json::json!([
            {"tag_name": "v1.6.2", "draft": false, "assets": [asset("velo-client-1.6.2+26.2.jar", "1.6.2", &old)]},
            {"tag_name": "v1.7.0", "draft": false, "assets": [asset("velo-client-1.7.0+26.2.jar", "1.7.0", &new)]}
        ]);
        let mut files = vec![
            (format!("{MIRROR}releases.json"), mirror_list.to_string().into_bytes()),
            (format!("{MIRROR}v1.6.2/velo-client-1.6.2+26.2.jar"), old.clone()),
            (format!("{MIRROR}v1.7.0/velo-client-1.7.0+26.2.jar"), new.clone()),
        ];
        files.push(("https://api.github.test/releases".into(), github_list.to_string().into_bytes()));
        u.http = Arc::new(Mirror { files: files.clone(), asked: Mutex::new(Vec::new()) });
        let v26 = GameVersion::by_id("26.2").unwrap();
        assert_eq!(u.game_jar_asset("26.2").unwrap().map(|(v, _, settled)| (v, settled)), Some(("1.7.0".into(), true)));
        // GitHub unreachable too: the old jar is used, but not settled - the next Play asks again
        let (mut lagging, _) = updater(&root.join("b"), "1.7.0");
        files.pop();
        lagging.http = Arc::new(Mirror { files, asked: Mutex::new(Vec::new()) });
        assert!(ensure(&lagging, &v26, &|_| {}, &|_| {}).unwrap());
        assert_eq!(std::fs::read(lagging.game_jars_dir().join("26.2.jar")).unwrap(), old);
        assert!(velo_core::mods::needs_download(&lagging.env, "26.2"), "an unconfirmed older jar stays open for the next Play");
        std::fs::remove_dir_all(root).unwrap();
    }
}
