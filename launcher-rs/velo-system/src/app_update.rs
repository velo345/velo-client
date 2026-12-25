//! `launch/AppUpdate` for a native launcher: the same behaviour without the jar hop.
//!
//! A release carries `velo-client-launcher-<v>-native-<platform>.zip` (the launcher's files plus a manifest).
//! It is unpacked into `<root>/launcher-native/<v>/` and `current.txt` points at it; on every start the installed
//! launcher replaces itself with that binary. The folder is not Java's `launcher-app/`: a Java launcher still
//! on the machine deletes whatever it finds there. A version that doesn't reach its window within 90 s twice is
//! marked failed.

use crate::platform::Os;
use crate::update_service::{Asset, Install, Progress, Status, Updater};
use crate::flags;
use anyhow::{anyhow, bail, Result};
use serde_json::Value;
use std::io;
use std::path::{Component, Path, PathBuf};
use std::time::{Duration, Instant};

pub const DIR: &str = "launcher-native";
pub const MANIFEST: &str = "velo-launcher-app.json";
const BOOT_TIMEOUT_MS: u128 = 90_000;
/// Passed to the unpacked version (Java's `velo.appHop` and `jpackage.app-path`); not inherited by what it starts.
pub const HOP_ARG: &str = "--app-hop=";
pub const INSTALLED_ARG: &str = "--installed-exe=";

pub fn root(updater: &Updater) -> PathBuf {
    updater.env.app_dir().join(DIR)
}

/// windows-x64, linux-x64, macos-arm64 or macos-x64.
pub fn platform(os: Os) -> &'static str {
    match os {
        Os::Windows => "windows-x64",
        Os::Mac { arm: true } => "macos-arm64",
        Os::Mac { arm: false } => "macos-x64",
        Os::Linux { .. } => "linux-x64",
    }
}

/// Where a launcher keeps what ships beside its executable (`resources/`, `runtime/`): next to the executable, except
/// in a macOS bundle (`<name>.app/Contents/MacOS/<exe>`), where Apple's rules put data in `Contents/Resources` - files
/// in `Contents/MacOS` have to be code, or `codesign --verify --deep --strict` rejects the bundle. The decision is the
/// executable's path shape on macOS only, so a test on Linux asks it with `Os::Mac`.
pub fn data_dir(os: Os, exe: &Path) -> Option<PathBuf> {
    let dir = exe.parent()?;
    match bundle_contents(os, dir) {
        Some(contents) => Some(contents.join("Resources")),
        None => Some(dir.to_path_buf()),
    }
}

/// `<x>.app/Contents` when `macos_dir` is the `Contents/MacOS` folder of a bundle (macOS only).
fn bundle_contents(os: Os, macos_dir: &Path) -> Option<&Path> {
    if !os.is_mac() || macos_dir.file_name()? != "MacOS" {
        return None;
    }
    let contents = macos_dir.parent()?;
    (contents.file_name()? == "Contents" && contents.parent()?.extension()? == "app").then_some(contents)
}

/// macOS: `exe` sits in a whole `.app` (`Contents/MacOS/<exe>` with `Contents/Info.plist`). False on every other system.
pub fn in_app_bundle(os: Os, exe: &Path) -> bool {
    exe.parent().and_then(|dir| bundle_contents(os, dir)).is_some_and(|contents| contents.join("Info.plist").is_file())
}

/// Is `exe` an installed (packaged) launcher? A manifest sits next to it; inside a macOS bundle nothing but code may
/// sit in `Contents/MacOS`, so the bundle's own `Contents/Info.plist` says it. A build from the source tree has neither.
pub fn is_packaged(os: Os, exe: &Path) -> bool {
    let Some(dir) = exe.parent() else {
        return false;
    };
    if os.is_mac() && bundle_contents(os, dir).is_some() {
        return in_app_bundle(os, exe);
    }
    dir.join(MANIFEST).is_file()
}

/// The installed launcher, if this process is one: the arguments a hop passed, else a manifest next to the
/// executable (a build from the source tree has none).
pub fn detect_install(args: &[String]) -> Option<Install> {
    detect_install_for(Os::current(), args)
}

pub fn detect_install_for(os: Os, args: &[String]) -> Option<Install> {
    let arg = |prefix: &str| args.iter().find_map(|a| a.strip_prefix(prefix)).map(str::to_string);
    let hop = arg(HOP_ARG);
    if let Some(exe) = arg(INSTALLED_ARG) {
        return Some(Install { exe: exe.into(), hop });
    }
    let exe = std::env::current_exe().ok()?;
    is_packaged(os, &exe).then_some(Install { exe, hop })
}

/// Folders for `Env::new` in a packaged launcher: the bundled files come from the running version's own folder
/// (a hopped version carries newer game jars), the game's Java from the installed one (an app zip has none; its
/// manifest's `javaFeature` must match). None: no installed launcher.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Dirs {
    /// `<running version>/resources`: `gamejars/`, `modconfig/`.
    pub resources: PathBuf,
    /// `<installed launcher>/runtime`.
    pub java_home: PathBuf,
}

pub fn dirs(install: &Install, running_exe: &Path) -> Option<Dirs> {
    dirs_with(Os::current(), install, running_exe, flags::get(crate::engine::INSTALLED_JAVA).as_deref())
}

/// `dirs_for`, but a launcher the Java launcher handed over to says where its own Java is (`-Dvelo.installedJava=<java.home>`):
/// jpackage keeps it in `runtime/` only on Windows (`lib/runtime` on Linux, `Contents/runtime/Contents/Home` on a Mac), so
/// a guess from the executable's folder would find no Java there and the update's `javaFeature` check would refuse every zip.
pub fn dirs_with(os: Os, install: &Install, running_exe: &Path, installed_java: Option<&str>) -> Option<Dirs> {
    let mut dirs = dirs_for(os, install, running_exe)?;
    if let Some(home) = installed_java.filter(|h| !h.is_empty()) {
        dirs.java_home = PathBuf::from(home);
    }
    Some(dirs)
}

pub fn dirs_for(os: Os, install: &Install, running_exe: &Path) -> Option<Dirs> {
    Some(Dirs { resources: data_dir(os, running_exe)?.join("resources"), java_home: data_dir(os, &install.exe)?.join("runtime") })
}

pub fn supported(updater: &Updater) -> bool {
    updater.packaged() && !flags::is_true("velo.noAppUpdate")
}

/// The app zip of `version` for this platform among a release's assets.
pub fn pick(assets: &[Asset], version: &str, os: Os) -> Option<Asset> {
    let name = format!("velo-client-launcher-{version}-native-{}.zip", platform(os));
    assets.iter().find(|a| a.name == name).cloned()
}

/// The launcher executable of an unpacked version, if it is there.
pub fn binary_of(dir: &Path) -> Option<PathBuf> {
    let manifest: Value = serde_json::from_str(&std::fs::read_to_string(dir.join(MANIFEST)).ok()?).ok()?;
    let binary = dir.join(manifest.get("binary")?.as_str()?);
    binary.is_file().then_some(binary)
}

/// Downloads, checks and unpacks `asset` as `version`; the next start runs it.
pub fn install(updater: &Updater, asset: &Asset, version: &str, status: Status, progress: Progress) -> Result<()> {
    let t0 = Instant::now();
    std::fs::create_dir_all(root(updater))?;
    std::fs::create_dir_all(updater.updates_dir())?;
    plain_name(&asset.name)?;
    let zip = updater.updates_dir().join(&asset.name);
    updater.log(&format!(
        "[app] download {} ({} bytes, sha256 {}) -> {}",
        asset.name,
        asset.size,
        asset.sha256.as_deref().unwrap_or("null"),
        zip.display()
    ));
    status(&format!("Downloading Velo Client {version}..."));
    updater.download_asset(asset, &zip, progress)?;
    let on_disk = std::fs::metadata(&zip)?.len();
    updater.log(&format!("[app] downloaded in {} ms, {on_disk} bytes on disk", t0.elapsed().as_millis()));
    install_zip(updater, &zip, version, status)
}

/// A version or file name that stays inside its folder.
pub(crate) fn plain_name(name: &str) -> Result<()> {
    if name.is_empty() || name.contains(['/', '\\']) || name.contains("..") {
        bail!("Not a plain file name: {name}");
    }
    Ok(())
}

/// The update for `version` is unpacked, checked and next in line: a restart is all that's left.
pub fn is_staged(updater: &Updater, version: &str) -> bool {
    let root = root(updater);
    std::fs::read_to_string(root.join("current.txt")).is_ok_and(|c| c.trim() == version)
        && binary_of(&root.join(version)).is_some()
        && !root.join(format!("failed-{version}")).exists()
}

/// Windows: a file the virus scanner just opened can't be replaced for a moment - tried for ~6 s.
fn retry<T>(mut step: impl FnMut() -> io::Result<T>) -> io::Result<T> {
    let mut attempt = 0;
    loop {
        match step() {
            Ok(v) => return Ok(v),
            Err(e) if attempt >= 24 => return Err(e),
            Err(_) => std::thread::sleep(Duration::from_millis(250)),
        }
        attempt += 1;
    }
}

fn delete_tree(dir: &Path) -> io::Result<()> {
    match std::fs::remove_dir_all(dir) {
        Err(e) if e.kind() != io::ErrorKind::NotFound => Err(e),
        _ => Ok(()),
    }
}

fn delete_file(file: &Path) -> io::Result<()> {
    match std::fs::remove_file(file) {
        Err(e) if e.kind() != io::ErrorKind::NotFound => Err(e),
        _ => Ok(()),
    }
}

/// A relative path with nothing that could land outside the target.
fn safe_entry(name: &str) -> bool {
    !name.contains('\\')
        && !name.contains(':')
        && !name.contains("..")
        && Path::new(name).components().all(|c| matches!(c, Component::Normal(_)))
}

/// Unpacks an app zip that is on disk and points current.txt at it; the zip is deleted afterwards. Straight into
/// `<version>/`, no folder rename at the end (that failed on Windows while a scanner held a file).
pub fn install_zip(updater: &Updater, zip: &Path, version: &str, status: Status) -> Result<()> {
    let t0 = Instant::now();
    plain_name(version)?;
    std::fs::create_dir_all(root(updater))?;
    status("Unpacking the update...");
    let target = root(updater).join(version);
    let size = std::fs::metadata(zip).map_or(-1, |m| m.len() as i64);
    updater.log(&format!("[app] unpack {} ({size} bytes) -> {}", zip.display(), target.display()));
    if target.exists() {
        match retry(|| delete_tree(&target)) {
            Ok(()) => updater.log(&format!("[app] removed an older copy of {version}")),
            Err(e) => updater.log(&format!("[app] couldn't remove the older copy ({e}) - overwriting its files instead")),
        }
    }
    std::fs::create_dir_all(&target)?;
    let mut files = 0;
    let mut bytes = 0u64;
    let unpacked = (|| -> Result<()> {
        let mut archive = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(zip)?))?;
        for i in 0..archive.len() {
            let mut entry = archive.by_index(i)?;
            let name = entry.name().to_string();
            if entry.is_dir() {
                continue;
            }
            if !safe_entry(&name) {
                updater.log(&format!("[app] skipped zip entry {name}"));
                continue;
            }
            let out = target.join(&name);
            if let Some(parent) = out.parent() {
                std::fs::create_dir_all(parent)?;
            }
            let mut part_name = out.file_name().unwrap_or_default().to_os_string();
            part_name.push(".part");
            let part = out.with_file_name(part_name);
            bytes += io::copy(&mut entry, &mut std::fs::File::create(&part)?)?;
            #[cfg(unix)]
            if let Some(mode) = entry.unix_mode() {
                use std::os::unix::fs::PermissionsExt;
                std::fs::set_permissions(&part, std::fs::Permissions::from_mode(mode & 0o777 | 0o600))?;
            }
            if let Err(e) = retry(|| std::fs::rename(&part, &out)) {
                updater.log(&format!("[app] couldn't place {}: {e}", out.display()));
                return Err(e.into());
            }
            files += 1;
        }
        Ok(())
    })();
    if let Err(e) = unpacked {
        updater.log(&format!("[app] unpack failed after {files} files: {}", describe(&e)));
        return Err(e);
    }
    updater.log(&format!("[app] unpacked {files} files, {bytes} bytes in {} ms", t0.elapsed().as_millis()));
    if let Err(e) = check(updater, &target, version) {
        updater.log(&format!("[app] check failed: {e} - this update needs the installer"));
        let _ = delete_tree(&target); // harmless if it stays: current.txt doesn't point at it
        return Err(e);
    }
    updater.log(&format!("[app] check passed (java {}, platform {})", updater.env.java_feature, platform(updater.os)));
    retry(|| delete_file(&root(updater).join(format!("failed-{version}"))))?;
    retry(|| delete_file(&root(updater).join(format!("booting-{version}"))))?;
    write_current(updater, version)?;
    updater.log(&format!(
        "[app] current.txt -> {version} - the next launcher start runs it ({} ms total)",
        t0.elapsed().as_millis()
    ));
    if let Err(e) = delete_file(zip) {
        updater.log(&format!("[app] zip stays for now ({e})"));
    }
    Ok(())
}

pub fn describe(error: &anyhow::Error) -> String {
    let text = format!("{error:?}");
    match text.char_indices().nth(3000) {
        Some((end, _)) => format!("{}...", &text[..end]),
        None => text,
    }
}

/// The unpacked folder must be complete and made for the Java runtime this install bundles.
fn check(updater: &Updater, dir: &Path, version: &str) -> Result<()> {
    let manifest: Value = std::fs::read_to_string(dir.join(MANIFEST))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .ok_or_else(|| anyhow!("The update has no manifest"))?;
    updater.log(&format!("[app] manifest: {manifest}"));
    if manifest.get("kind").and_then(Value::as_str) != Some("native") {
        bail!("The update isn't a native launcher build");
    }
    let java = manifest.get("javaFeature").and_then(Value::as_i64).unwrap_or(-1);
    if java != updater.env.java_feature as i64 {
        bail!("The update needs Java {java}, this install has {}", updater.env.java_feature);
    }
    if manifest.get("platform").and_then(Value::as_str) != Some(platform(updater.os)) {
        bail!(
            "The update is for {}, this is {}",
            manifest.get("platform").map_or_else(|| "null".into(), Value::to_string),
            platform(updater.os)
        );
    }
    for file in manifest.get("files").and_then(Value::as_array).into_iter().flatten().filter_map(Value::as_str) {
        if !safe_entry(file) || !dir.join(file).is_file() {
            bail!("The update is missing {file}");
        }
    }
    let binary = manifest.get("binary").and_then(Value::as_str).unwrap_or("velo-launcher");
    if !safe_entry(binary) || !dir.join(binary).is_file() {
        bail!("The update has no {binary} (version {version})");
    }
    // macOS: the unpacked version must be a whole .app - run outside one the Dock shows a bare executable and the
    // plist keys (Retina, icon, automation text) are gone
    if updater.os.is_mac() && !in_app_bundle(updater.os, &dir.join(binary)) {
        bail!("The update is not a macOS app bundle ({binary}) - this update needs the installer");
    }
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(dir.join(binary), std::fs::Permissions::from_mode(0o755))?;
    }
    Ok(())
}

fn write_current(updater: &Updater, version: &str) -> Result<()> {
    let tmp = root(updater).join("current.txt.tmp");
    let written = retry(|| {
        std::fs::write(&tmp, version)?;
        std::fs::rename(&tmp, root(updater).join("current.txt"))
    });
    if let Err(e) = &written {
        updater.log(&format!("[app] couldn't write current.txt: {e}"));
    }
    Ok(written?)
}

/// The decision of a start: the unpacked version to run instead of this one, with its boot marker written.
pub fn next_hop(updater: &Updater, args: &[String]) -> Option<(String, PathBuf)> {
    if !supported(updater) || updater.install.as_ref().is_some_and(|i| i.hop.is_some()) {
        return None;
    }
    let root = root(updater);
    let version = std::fs::read_to_string(root.join("current.txt")).ok()?.trim().to_string();
    updater.log(&format!(
        "[hop] installed {}, current.txt {version}, args [{}]",
        updater.env.app_version,
        args.join(", ")
    ));
    if crate::update_service::compare(&version, &updater.env.app_version).is_le() {
        updater.log("[hop] installed version is as new - removing unpacked versions");
        clean_up(updater, None);
        return None;
    }
    plain_name(&version).ok()?;
    let dir = root.join(&version);
    let binary = binary_of(&dir);
    let failed = root.join(format!("failed-{version}"));
    let Some(binary) = binary.filter(|_| !failed.exists()) else {
        updater.log(&format!(
            "[hop] not starting {version}: binary {}, failed marker {}",
            binary_of(&dir).is_some(),
            failed.exists()
        ));
        return None;
    };
    // the last start of this version never showed a window: one more try, then fall back for good
    let booting = root.join(format!("booting-{version}"));
    let mut tries = 1;
    if booting.exists() {
        let since = std::fs::metadata(&booting).and_then(|m| m.modified()).ok().and_then(|m| m.elapsed().ok()).map_or(0, |d| d.as_millis());
        let before: u32 = std::fs::read_to_string(&booting).ok().and_then(|t| t.trim().parse().ok()).unwrap_or(1);
        if since > BOOT_TIMEOUT_MS && before >= 2 {
            let _ = std::fs::write(&failed, "didn't start twice");
            updater.log(&format!("App update {version} didn't start twice - using the installed {}", updater.env.app_version));
            return None;
        }
        tries = before + 1;
    }
    std::fs::write(&booting, tries.to_string()).ok()?;
    Some((version, binary))
}

/// Call first thing in `main`. On Unix this process becomes the newer version and the call doesn't return; on
/// Windows it starts it and returns true: this process must exit. False: run this (installed) version.
pub fn hop(updater: &Updater, args: &[String]) -> bool {
    let Some((version, binary)) = next_hop(updater, args) else {
        return false;
    };
    let Some(install) = &updater.install else {
        return false;
    };
    updater.log(&format!("Starting the installer-free update {version} (installed {})", updater.env.app_version));
    let mut command = std::process::Command::new(&binary);
    command.args(args).arg(format!("{HOP_ARG}{version}")).arg(format!("{INSTALLED_ARG}{}", install.exe.display()));
    #[cfg(unix)]
    {
        use std::os::unix::process::CommandExt;
        let error = command.exec();
        updater.log(&format!("App update hop failed: {error}"));
        false
    }
    #[cfg(not(unix))]
    match command.spawn() {
        Ok(_) => true,
        Err(error) => {
            updater.log(&format!("App update hop failed: {error}"));
            false
        }
    }
}

/// The window of a hopped version is up: this version works.
pub fn started(updater: &Updater) {
    if let Some(hop) = updater.install.as_ref().and_then(|i| i.hop.clone()) {
        updater.log(&format!("[hop] {hop} is up (window shown)"));
        let _ = delete_file(&root(updater).join(format!("booting-{hop}")));
        clean_up(updater, Some(&hop));
    }
}

/// A second start found the launcher already running and ends without a window: the running instance proves its version works,
/// so its boot marker must not count this start as "never showed a window" (clicking the icon twice, 90 s apart, would
/// otherwise mark a good version failed and send the player back to Java).
pub fn already_running(updater: &Updater) {
    if let Some(hop) = updater.install.as_ref().and_then(|i| i.hop.clone()) {
        let _ = delete_file(&root(updater).join(format!("booting-{hop}")));
    }
}

/// Removes unpacked versions other than `keep`.
fn clean_up(updater: &Updater, keep: Option<&str>) {
    for entry in std::fs::read_dir(root(updater)).into_iter().flatten().flatten() {
        if entry.path().is_dir() && keep != entry.file_name().to_str() {
            let _ = delete_tree(&entry.path());
        }
    }
}

/// How tester builds' app zips end.
pub fn zip_suffix(os: Os) -> String {
    format!("-native-{}.zip", platform(os))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_java_install_names_its_own_runtime() {
        let hop = |exe: &str| Install { exe: PathBuf::from(exe), hop: Some("1.7.0".into()) };
        let running = Path::new("/home/p/.velo-client/launcher-native/1.7.0/velo-launcher");
        let linux = Os::Linux { arm: false };
        // without the hint: beside the installed executable (right for a native install and for jpackage on Windows only)
        let guessed = dirs_with(linux, &hop("/opt/velo/bin/Velo Client Launcher"), running, None).unwrap();
        assert_eq!(guessed.java_home, PathBuf::from("/opt/velo/bin/runtime"));
        // jpackage on Linux: <app>/lib/runtime - the Java launcher passes its java.home
        let told = dirs_with(linux, &hop("/opt/velo/bin/Velo Client Launcher"), running, Some("/opt/velo/lib/runtime")).unwrap();
        assert_eq!(told.java_home, PathBuf::from("/opt/velo/lib/runtime"));
        assert_eq!(told.resources, PathBuf::from("/home/p/.velo-client/launcher-native/1.7.0/resources"));
        let mac = Os::Mac { arm: true };
        let app = "/Applications/Velo Client Launcher.app/Contents";
        let running = Path::new("/Users/p/.velo-client/launcher-native/1.7.0/Velo Client Launcher.app/Contents/MacOS/velo-launcher");
        let java = format!("{app}/runtime/Contents/Home");
        let told = dirs_with(mac, &hop(&format!("{app}/MacOS/Velo Client Launcher")), running, Some(&java)).unwrap();
        assert_eq!(told.java_home, PathBuf::from(&java));
        assert!(told.resources.ends_with("Contents/Resources/resources"));
        assert_eq!(dirs_with(mac, &hop(&format!("{app}/MacOS/x")), running, Some("")).unwrap().java_home, PathBuf::from(format!("{app}/Resources/runtime")), "an empty hint is no hint");
    }
}
