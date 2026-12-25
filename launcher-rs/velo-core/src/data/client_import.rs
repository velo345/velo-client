//! `data/ClientImport`: "Import from another client" - finds the Minecraft setups other launchers left on this
//! computer and copies what's useful into a Velo profile: keybinds and video settings, the server list, Fabric mods
//! (looked up on Modrinth by checksum and fetched in the build for the profile's version), mod configs, resource and
//! shader packs, and optionally worlds. Nothing at the source is changed.

use super::norisk;
use crate::env::{Env, EnvRef};
use crate::files::{self, strip};
use crate::gson::{self, Tree};
use crate::{download, instance, log, modinfo, modrinth, options, services};
use anyhow::Result;
use regex::Regex;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

/// One place to import from. `mc_version` and `loader` ("fabric", "forge", "neoforge", "quilt") are best guesses.
#[derive(Clone, Debug, PartialEq)]
pub struct Source {
    pub client: String,
    pub name: String,
    pub game_dir: Option<PathBuf>,
    pub mods_dir: Option<PathBuf>,
    pub mc_version: Option<String>,
    pub loader: Option<String>,
    pub resource_packs_dir: Option<PathBuf>,
    pub shader_packs_dir: Option<PathBuf>,
}

/// What to bring over.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Options {
    pub settings: bool,
    pub servers: bool,
    pub mods: bool,
    pub configs: bool,
    pub resource_packs: bool,
    pub shader_packs: bool,
    pub worlds: bool,
}

/// The clients we know where to look for - the first ones are shown even when not found.
pub const CLIENTS: [&str; 14] = [
    "Minecraft Launcher", "Lunar Client", "OneClient", "Dawn Client", "NoRisk Client", "Modrinth App", "Prism / MultiMC", "CurseForge",
    "LabyMod", "ATLauncher", "GDLauncher", "FTB App", "Technic", "Other launchers",
];

fn regex(cell: &'static OnceLock<Regex>, pattern: &str) -> &'static Regex {
    cell.get_or_init(|| Regex::new(pattern).expect("a fixed pattern"))
}

fn path_text(path: &Option<PathBuf>) -> String {
    path.as_ref().map_or("null".into(), |p| p.display().to_string())
}

/// Counts per folder, worked out once (see the end of `detect`).
fn counts() -> &'static Mutex<HashMap<String, usize>> {
    static COUNTS: OnceLock<Mutex<HashMap<String, usize>>> = OnceLock::new();
    COUNTS.get_or_init(Default::default)
}

fn cached_count(key: String, count: impl FnOnce() -> usize) -> usize {
    if let Some(known) = counts().lock().unwrap_or_else(|e| e.into_inner()).get(&key) {
        return *known;
    }
    let n = std::panic::catch_unwind(std::panic::AssertUnwindSafe(count)).unwrap_or(0);
    counts().lock().unwrap_or_else(|e| e.into_inner()).insert(key, n);
    n
}

fn has_entries(dir: &Path) -> bool {
    dir.is_dir() && std::fs::read_dir(dir).is_ok_and(|mut d| d.next().is_some())
}

/// Zips plus unpacked pack folders (a folder with `marker` inside).
fn pack_count(dir: Option<&Path>, marker: &str) -> usize {
    let Some(dir) = dir.filter(|d| d.is_dir()) else {
        return 0;
    };
    let Ok(read) = std::fs::read_dir(dir) else {
        return 0;
    };
    read.flatten().map(|e| e.path()).filter(|p| files::name(p).to_lowercase().ends_with(".zip") || p.is_dir() && p.join(marker).exists()).count()
}

impl Source {
    pub fn has_options(&self) -> bool {
        self.game_dir.as_ref().is_some_and(|g| g.join("options.txt").is_file())
    }

    pub fn has_servers(&self) -> bool {
        self.game_dir.as_ref().is_some_and(|g| g.join("servers.dat").is_file())
    }

    pub fn mod_count(&self, env: &Env) -> usize {
        cached_count(format!("mods:{}", path_text(&self.mods_dir)), || match &self.mods_dir {
            Some(m) if files::name(m).starts_with(norisk::MARKER) => norisk::count(env, m),
            m => mod_jars(env, m.as_deref()).len(),
        })
    }

    pub fn resource_pack_count(&self) -> usize {
        cached_count(format!("packs:{}", path_text(&self.resource_packs_dir)), || pack_count(self.resource_packs_dir.as_deref(), "pack.mcmeta"))
    }

    pub fn shader_pack_count(&self) -> usize {
        cached_count(format!("shaders:{}", path_text(&self.shader_packs_dir)), || pack_count(self.shader_packs_dir.as_deref(), "shaders"))
    }

    pub fn world_count(&self) -> usize {
        cached_count(format!("worlds:{}", path_text(&self.game_dir)), || {
            let Some(saves) = self.saves_dir().filter(|s| s.is_dir()) else {
                return 0;
            };
            files::list(&saves).iter().filter(|p| p.join("level.dat").is_file()).count()
        })
    }

    pub fn has_config(&self) -> bool {
        self.config_dir().is_some_and(|c| c.is_dir())
    }

    /// The worlds folder: the game directory's, or for a Lunar profile the shared .minecraft's.
    pub fn saves_dir(&self) -> Option<PathBuf> {
        self.shared("saves")
    }

    pub fn config_dir(&self) -> Option<PathBuf> {
        self.shared("config")
    }

    /// Lunar profiles keep their own options.txt and server list, but worlds and mod configs stay in the shared
    /// .minecraft next to .lunarclient.
    fn shared(&self, name: &str) -> Option<PathBuf> {
        let game = self.game_dir.as_ref()?;
        let own = game.join(name);
        if has_entries(&own) {
            return Some(own);
        }
        let mut p = Some(game.as_path());
        while let Some(dir) = p {
            if dir.file_name().is_some_and(|n| n == ".lunarclient") {
                if let Some(parent) = dir.parent() {
                    let common = parent.join(".minecraft").join(name);
                    if has_entries(&common) {
                        return Some(common);
                    }
                }
            }
            p = dir.parent();
        }
        Some(own)
    }

    /// Anything worth importing at all.
    pub fn useful(&self, env: &Env) -> bool {
        self.has_options() || self.has_servers() || self.mod_count(env) > 0 || self.resource_pack_count() > 0 || self.shader_pack_count() > 0
    }
}

// ---- Finding sources ----

fn documents_dirs(home: &Path) -> Vec<PathBuf> {
    let mut out = vec![home.join("Documents")];
    if let Ok(text) = std::fs::read_to_string(home.join(".config/user-dirs.dirs")) {
        for line in text.lines().filter(|l| l.starts_with("XDG_DOCUMENTS_DIR=")) {
            let value = line[line.find('=').unwrap_or(0) + 1..].replace('"', "").replace("$HOME", &home.to_string_lossy());
            out.push(PathBuf::from(value));
        }
    }
    if let Some(profile) = std::env::var_os("USERPROFILE") {
        out.push(PathBuf::from(profile).join("Documents"));
    }
    out
}

fn distinct(paths: impl IntoIterator<Item = Option<PathBuf>>) -> Vec<PathBuf> {
    let mut out: Vec<PathBuf> = Vec::new();
    for p in paths.into_iter().flatten() {
        if !out.contains(&p) {
            out.push(p);
        }
    }
    out
}

fn some(paths: impl IntoIterator<Item = PathBuf>) -> Vec<PathBuf> {
    distinct(paths.into_iter().map(Some))
}

fn env_path(name: &str, fallback: PathBuf) -> PathBuf {
    match std::env::var(name) {
        Ok(v) if !strip(&v).is_empty() => PathBuf::from(v),
        _ => fallback,
    }
}

/// `Files.walk(dir, depth)` filtered to the folders exactly `depth` below, sorted.
fn subdirs(dir: &Path, depth: usize) -> Vec<PathBuf> {
    if !dir.is_dir() {
        return Vec::new();
    }
    let Ok(all) = files::walk(dir, depth) else {
        return Vec::new();
    };
    let mut out: Vec<PathBuf> = all
        .into_iter()
        .filter(|p| p != dir && p.is_dir())
        .filter(|p| p.strip_prefix(dir).is_ok_and(|r| r.components().count() == depth))
        .collect();
    files::sort(&mut out);
    out
}

/// Every folder called `name` up to `depth` levels below `dir`.
fn dirs_named(dir: &Path, name: &str, depth: usize) -> Vec<PathBuf> {
    if !dir.is_dir() {
        return Vec::new();
    }
    let mut out: Vec<PathBuf> = files::walk(dir, depth).unwrap_or_default().into_iter().filter(|p| p.is_dir() && files::name(p) == name).collect();
    files::sort(&mut out);
    out
}

/// Folders under `dir` that look like a game directory.
fn game_dirs_below(dir: &Path, depth: usize) -> Vec<PathBuf> {
    if !dir.is_dir() {
        return Vec::new();
    }
    let mut out: Vec<PathBuf> = files::walk(dir, depth)
        .unwrap_or_default()
        .into_iter()
        .filter(|p| p.is_dir())
        .filter(|p| p.join("options.txt").is_file() || p.join("mods").is_dir() && p.join("config").is_dir())
        .collect();
    files::sort(&mut out);
    out
}

/// Minecraft versions as they show up in jar and folder names: 1.21.11, 1.20, 26.2, 26.1.2 (not 0.x mod versions).
/// This is the pattern `(?<![0-9.])(1\.\d{1,2}(?:\.\d{1,2})?|2\d\.\d{1,2}(?:\.\d{1,2})?)(?![0-9])`, searched by hand
/// because the regex crate has no look-around.
fn mc_versions(text: &str) -> Vec<String> {
    let c: Vec<char> = text.chars().collect();
    let digit = |i: usize| c.get(i).is_some_and(char::is_ascii_digit);
    // how many digits (1-2) start at i, longest first
    let lens = |i: usize| -> Vec<usize> { [2, 1].into_iter().filter(|n| (0..*n).all(|k| digit(i + k))).collect() };
    let mut out = Vec::new();
    let mut i = 0;
    while i < c.len() {
        let lookbehind = i == 0 || !(c[i - 1].is_ascii_digit() || c[i - 1] == '.');
        let head = if !lookbehind {
            None
        } else if c[i] == '1' && c.get(i + 1) == Some(&'.') {
            Some(i + 2)
        } else if c[i] == '2' && digit(i + 1) && c.get(i + 2) == Some(&'.') {
            Some(i + 3)
        } else {
            None
        };
        let mut found = None;
        if let Some(start) = head {
            'search: for l1 in lens(start) {
                let after = start + l1;
                if c.get(after) == Some(&'.') {
                    for l2 in lens(after + 1) {
                        if !digit(after + 1 + l2) {
                            found = Some(after + 1 + l2);
                            break 'search;
                        }
                    }
                }
                if !digit(after) {
                    found = Some(after);
                    break;
                }
            }
        }
        match found {
            Some(end) => {
                out.push(c[i..end].iter().collect());
                i = end;
            }
            None => i += 1,
        }
    }
    out
}

fn version_from_name(name: &str) -> Option<String> {
    mc_versions(name).into_iter().next()
}

fn real(path: &Path) -> PathBuf {
    path.canonicalize().unwrap_or_else(|_| norisk::normalize(&std::path::absolute(path).unwrap_or_else(|_| path.to_path_buf())))
}

/// The mod jars of a folder: its own *.jar plus a "dependencies" subfolder.
pub fn mod_jars(env: &Env, dir: Option<&Path>) -> Vec<PathBuf> {
    if let Some(d) = dir.filter(|d| d.file_name().is_some_and(|n| n.to_string_lossy().starts_with(norisk::MARKER))) {
        return norisk::jars(env, d);
    }
    let Some(dir) = dir.filter(|d| d.is_dir()) else {
        return Vec::new();
    };
    let mut out: Vec<PathBuf> = Vec::new();
    for folder in [dir.to_path_buf(), dir.join("dependencies")] {
        if !folder.is_dir() {
            continue;
        }
        let mut here: Vec<PathBuf> =
            files::list(&folder).into_iter().filter(|p| files::name(p).to_lowercase().ends_with(".jar") && p.is_file()).collect();
        files::sort(&mut here);
        out.extend(here);
    }
    // NoRisk v3 plays from its mod cache, not this folder
    for jar in norisk::jars(env, dir) {
        if !out.contains(&jar) {
            out.push(jar);
        }
    }
    out
}

struct Finder<'a> {
    env: &'a Env,
    sources: Vec<Source>,
}

impl Finder<'_> {
    fn add(&mut self, client: &str, name: &str, game_dir: Option<&Path>, mods_dir: Option<&Path>) {
        self.add_full(client, name, game_dir, mods_dir, None, None, None, None);
    }

    /// LabyMod lives inside .minecraft and shares its options, servers and packs. Version 4 loads Fabric mods from
    /// labymod-neo/fabric/<version>/mods; without any (or with version 3's LabyMod folder) the shared setup is offered.
    fn labymod(&mut self, dot: &Path, where_: &str) {
        let neo = dot.join("labymod-neo");
        if !neo.is_dir() && !dot.join("LabyMod").is_dir() {
            return;
        }
        let mut modded = false;
        for version in subdirs(&neo.join("fabric"), 1) {
            let mods = version.join("mods");
            if mod_jars(self.env, Some(&mods)).is_empty() {
                continue;
            }
            let label = files::name(&version);
            self.add_full("LabyMod", &format!("LabyMod {label}{where_}"), Some(dot), Some(&mods), version_from_name(&label), Some("fabric".into()), None, None);
            modded = true;
        }
        if !modded {
            self.add("LabyMod", &format!("LabyMod{where_}"), Some(dot), None);
        }
    }

    /// A mods folder that holds its jars in per-version subfolders becomes one source per subfolder.
    fn add_versioned(&mut self, client: &str, name: &str, game_dir: Option<&Path>, mods_dir: &Path, version: Option<String>, packs: Option<PathBuf>, shaders: Option<PathBuf>) {
        let versioned: Vec<PathBuf> = subdirs(mods_dir, 1)
            .into_iter()
            .filter(|sub| version_from_name(&files::name(sub)).is_some() && !mod_jars(self.env, Some(sub)).is_empty())
            .collect();
        if versioned.is_empty() || !mod_jars(self.env, Some(mods_dir)).is_empty() {
            self.add_full(client, name, game_dir, Some(mods_dir), version, None, packs.clone(), shaders.clone());
        }
        for sub in versioned {
            let folder = files::name(&sub);
            let lower = folder.to_lowercase();
            let loader = if lower.starts_with("forge") {
                "forge"
            } else if lower.starts_with("neoforge") {
                "neoforge"
            } else {
                "fabric"
            };
            self.add_full(client, &format!("{name}  ·  {folder}"), game_dir, Some(&sub), version_from_name(&folder), Some(loader.into()), packs.clone(), shaders.clone());
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn add_full(
        &mut self,
        client: &str,
        name: &str,
        game_dir: Option<&Path>,
        mods_dir: Option<&Path>,
        version: Option<String>,
        loader: Option<String>,
        mut packs: Option<PathBuf>,
        mut shaders: Option<PathBuf>,
    ) {
        if !game_dir.is_some_and(Path::is_dir) && !mods_dir.is_some_and(Path::is_dir) {
            return;
        }
        let mods = mods_dir.map(real);
        if self.sources.iter().any(|s| s.mods_dir.as_ref().map(|m| real(m)).is_some() && s.mods_dir.as_ref().map(|m| real(m)) == mods && s.client == client) {
            return;
        }
        // packs of their own (Lunar's per profile) when there are any, else the game directory's
        if let Some(game) = game_dir {
            if packs.as_deref().is_none_or(|p| pack_count(Some(p), "pack.mcmeta") == 0) {
                packs = Some(game.join("resourcepacks"));
            }
            if shaders.as_deref().is_none_or(|p| pack_count(Some(p), "shaders") == 0) {
                shaders = Some(game.join("shaderpacks"));
            }
        }
        let guessed = version.or_else(|| version_from_mods(self.env, mods_dir));
        let guessed_loader = loader.or_else(|| loader_from_mods(self.env, mods_dir));
        let source = Source {
            client: client.into(),
            name: name.into(),
            game_dir: game_dir.map(Path::to_path_buf),
            mods_dir: mods_dir.map(Path::to_path_buf),
            mc_version: guessed,
            loader: guessed_loader,
            resource_packs_dir: packs,
            shader_packs_dir: shaders,
        };
        if source.useful(self.env) {
            self.sources.push(source);
        }
    }

    /// One launcher's detection: whatever goes wrong in it only leaves that launcher out.
    fn probe(&mut self, client: &str, probe: impl FnOnce(&mut Self)) {
        let start = Instant::now();
        if std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| probe(self))).is_err() {
            log::warn(format!("Client import: looking for {client} failed - skipped"));
        }
        let ms = start.elapsed().as_millis();
        if ms > 500 {
            log::info(format!("Client import: {client} took {ms} ms"));
        }
    }
}

/// Whether a drive root answers a file check within 1.5 s; None when it timed out.
fn answers_quickly(root: &Path) -> Option<bool> {
    let (tx, rx) = std::sync::mpsc::channel();
    let root = root.to_path_buf();
    std::thread::spawn(move || {
        let _ = tx.send(root.is_dir());
    });
    rx.recv_timeout(Duration::from_millis(1500)).ok()
}

/// Every launcher setup on this computer. Each "home" is searched: the real one, and on Linux every Flatpak sandbox
/// under ~/.var/app.
pub fn detect(env: &EnvRef) -> Vec<Source> {
    let home = PathBuf::from(std::env::var_os(if cfg!(windows) { "USERPROFILE" } else { "HOME" }).unwrap_or_default());
    let windows = cfg!(windows);
    let mac = cfg!(target_os = "macos");
    let mut f = Finder { env, sources: Vec::new() };

    // Base folders, each like a home directory: {home, data dir, config dir}.
    let mut bases: Vec<[PathBuf; 3]> = Vec::new();
    if windows {
        let app_data = env_path("APPDATA", home.join("AppData/Roaming"));
        let local = env_path("LOCALAPPDATA", home.join("AppData/Local"));
        bases.push([home.clone(), app_data.clone(), app_data.clone()]);
        bases.push([app_data, local.clone(), local]);
    } else if mac {
        let support = home.join("Library/Application Support");
        bases.push([home.clone(), support.clone(), support.clone()]);
        bases.push([support.clone(), support.clone(), home.join("Library/Preferences")]);
    } else {
        let data = std::env::var_os("XDG_DATA_HOME").map_or_else(|| home.join(".local/share"), PathBuf::from);
        let config = std::env::var_os("XDG_CONFIG_HOME").map_or_else(|| home.join(".config"), PathBuf::from);
        bases.push([home.clone(), data, config]);
        for sandbox in subdirs(&home.join(".var/app"), 1) {
            bases.push([sandbox.clone(), sandbox.join("data"), sandbox.join("config")]);
        }
    }
    let documents = documents_dirs(&home);

    for [b, data, config] in &bases {
        let where_ = if b.to_string_lossy().contains("/.var/app/") { " (Flatpak)" } else { "" };
        // a Flatpak client's sandbox .minecraft is that client's, not the vanilla launcher's
        let base_name = files::name(b).to_lowercase();
        let sandbox_client = if base_name.contains("lunar") {
            "Lunar Client"
        } else if base_name.contains("dawn") || base_name.contains("feather") {
            "Dawn Client"
        } else {
            "Minecraft Launcher"
        };
        f.probe(".minecraft", |f| {
            // the vanilla launcher's .minecraft
            let candidates = distinct([Some(b.join(".minecraft")), Some(b.join("minecraft")), mac.then(|| b.join("minecraft"))]);
            for dot in candidates {
                if !dot.is_dir() || files::name(&dot) == "minecraft" && !mac && !dot.join("launcher_profiles.json").is_file() {
                    continue;
                }
                let prefix = if sandbox_client == "Minecraft Launcher" { String::new() } else { format!("{} ", sandbox_client.split(' ').next().unwrap_or("")) };
                f.add_versioned(sandbox_client, &format!("{prefix}.minecraft{where_}"), Some(&dot), &dot.join("mods"), None, None, None);
                // HMCL / TLauncher "version isolation": versions/<name>/ is a game directory of its own
                for version in subdirs(&dot.join("versions"), 1) {
                    if version.join("mods").is_dir() || version.join("options.txt").is_file() {
                        f.add_versioned("Other launchers", &format!("{} (.minecraft/versions){where_}", files::name(&version)), Some(&version), &version.join("mods"), version_from_name(&files::name(&version)), None, None);
                    }
                }
                f.labymod(&dot, where_);
            }
        });
        let game_for_clients = b.join(".minecraft").is_dir().then(|| b.join(".minecraft"));

        f.probe("Lunar Client", |f| {
            // .lunarclient/profiles/<profile>/mods/fabric-<version>/ (older: profiles/lunar/<version>/mods/...)
            let lunar = b.join(".lunarclient");
            for mods in dirs_named(&lunar.join("profiles"), "mods", 3) {
                let Some(profile) = mods.parent() else {
                    continue;
                };
                let relative = profile.strip_prefix(lunar.join("profiles")).map(|r| r.to_string_lossy().replace('\\', "/")).unwrap_or_default();
                let label = format!("Lunar {}", relative.replace("lunar/", ""));
                let game = game_for_clients.as_deref().unwrap_or(profile);
                f.add_versioned("Lunar Client", &format!("{label}{where_}"), Some(game), &mods, None, Some(profile.join("resourcepacks")), Some(profile.join("shaders")));
            }
            for dir in subdirs(&lunar.join("offline/multiver/mods"), 1) {
                f.add_full("Lunar Client", &format!("Lunar mods {}{where_}", files::name(&dir)), game_for_clients.as_deref(), Some(&dir), version_from_name(&files::name(&dir)), Some("fabric".into()), None, None);
            }
        });
        f.probe("Dawn Client", |f| {
            // Dawn (formerly Feather Client): user-mods/<version>/ in .dawn - or the old .feather folder - plus
            // per-profile mods folders
            let roots = distinct([
                Some(b.join(".dawn")), Some(data.join("dawn")), Some(data.join(".dawn")), Some(data.join("Dawn")), Some(data.join("gg.dawn.Launcher")),
                Some(b.join(".feather")), Some(data.join("feather")), Some(data.join(".feather")),
            ]);
            for dawn in roots {
                for dir in subdirs(&dawn.join("user-mods"), 1) {
                    f.add_full("Dawn Client", &format!("Dawn {}{where_}", files::name(&dir)), game_for_clients.as_deref(), Some(&dir), version_from_name(&files::name(&dir)), Some("fabric".into()), None, None);
                }
                for mods in dirs_named(&dawn.join("profiles"), "mods", 3) {
                    let Some(profile) = mods.parent() else {
                        continue;
                    };
                    let relative = profile.strip_prefix(dawn.join("profiles")).map(|r| r.to_string_lossy().replace('\\', "/")).unwrap_or_default();
                    let game = if profile.join("options.txt").is_file() { Some(profile) } else { game_for_clients.as_deref().or(Some(profile)) };
                    f.add_versioned("Dawn Client", &format!("Dawn {relative}{where_}"), game, &mods, None, Some(profile.join("resourcepacks")), Some(profile.join("shaderpacks")));
                }
            }
        });
        f.probe("NoRisk Client", |f| {
            // profiles with their own game directories (launcher v3 keeps them in noriskclientv3/profiles)
            let roots = distinct([
                Some(b.join(".norisk")), Some(data.join("norisk")), Some(data.join("NoRiskClient")), Some(data.join("noriskclient")),
                Some(data.join("noriskclientv3")), Some(data.join("gg.norisk.app")), Some(b.join(".noriskclient")),
            ]);
            for root in roots {
                // one source per profile from NoRisk's database; by folder only when it can't be read
                let profiles = if root.join("meta").join("app.db").is_file() { norisk::profiles(&root) } else { Vec::new() };
                for profile in &profiles {
                    f.add_full("NoRisk Client", &format!("NoRisk {}{where_}", profile.name.as_deref().unwrap_or("null")), Some(&profile.dir), Some(&norisk::source_mods_dir(profile)), profile.mc_version.clone(), profile.loader.clone(), None, None);
                }
                if profiles.is_empty() {
                    for dir in game_dirs_below(&root, 5) {
                        f.add_full("NoRisk Client", &format!("NoRisk {}{where_}", files::name(&dir)), Some(&dir), Some(&dir.join("mods")), norisk::last_played_version(&dir), None, None, None);
                    }
                }
            }
        });
        f.probe("Modrinth App", |f| {
            for app in some([data.join("ModrinthApp"), data.join("com.modrinth.theseus"), b.join("ModrinthApp")]) {
                for dir in subdirs(&app.join("profiles"), 1) {
                    f.add_full("Modrinth App", &format!("{}{where_}", files::name(&dir)), Some(&dir), Some(&dir.join("mods")), modrinth_meta(&dir, "game_version"), modrinth_meta(&dir, "loader").map(|l| l.to_lowercase()), None, None);
                }
            }
        });
        f.probe("OneClient", |f| {
            // one shared .minecraft and a mods folder per Minecraft version under clusters/<version> <loader>/
            let one = data.join("Polyfrost").join("OneClient");
            if one.join("clusters").is_dir() {
                let shared = one.join(".minecraft");
                for cluster in subdirs(&one.join("clusters"), 1) {
                    if mod_jars(f.env, Some(&cluster.join("mods"))).is_empty() {
                        continue;
                    }
                    let label = files::name(&cluster);
                    let version = label.split(' ').next().unwrap_or("").to_string();
                    let loader = if label.to_lowercase().contains("forge") { "forge" } else { "fabric" };
                    let game = if shared.is_dir() { &shared } else { &cluster };
                    f.add_full("OneClient", &format!("{label}{where_}"), Some(game), Some(&cluster.join("mods")), Some(version), Some(loader.into()), Some(cluster.join("resourcepacks")), Some(cluster.join("shaderpacks")));
                }
            }
        });
        f.probe("Prism / MultiMC", |f| {
            for prism in some([data.join("PrismLauncher"), data.join("PolyMC"), data.join("multimc"), data.join("MultiMC"), b.join("PrismLauncher"), b.join("MultiMC"), b.join(".local/share/multimc")]) {
                for dir in subdirs(&prism.join("instances"), 1) {
                    let game = if dir.join(".minecraft").is_dir() { dir.join(".minecraft") } else { dir.join("minecraft") };
                    let (version, loader) = prism_info(&dir);
                    f.add_full("Prism / MultiMC", &format!("{}{where_}", instance_name(&dir)), Some(&game), Some(&game.join("mods")), version, loader, None, None);
                }
            }
        });
        f.probe("ATLauncher", |f| {
            for at in some([data.join("ATLauncher"), b.join("ATLauncher"), b.join(".atlauncher")]) {
                for dir in subdirs(&at.join("instances"), 1) {
                    f.add("ATLauncher", &format!("{}{where_}", files::name(&dir)), Some(&dir), Some(&dir.join("mods")));
                }
            }
        });
        f.probe("GDLauncher", |f| {
            // Carbon: data/instances/<name>/instance, legacy "next": instances/<name>
            for gd in some([data.join("gdlauncher_carbon"), config.join("gdlauncher_carbon"), data.join("gdlauncher_next"), config.join("gdlauncher_next"), b.join("gdlauncher_next")]) {
                for dir in subdirs(&gd.join("data/instances"), 1) {
                    let game = if dir.join("instance").is_dir() { dir.join("instance") } else { dir.clone() };
                    f.add("GDLauncher", &format!("{}{where_}", files::name(&dir)), Some(&game), Some(&game.join("mods")));
                }
                for dir in subdirs(&gd.join("instances"), 1) {
                    f.add("GDLauncher", &format!("{}{where_}", files::name(&dir)), Some(&dir), Some(&dir.join("mods")));
                }
            }
        });
        f.probe("FTB App", |f| {
            for ftb in some([b.join(".ftba"), data.join(".ftba"), data.join("ftba")]) {
                for dir in subdirs(&ftb.join("instances"), 1) {
                    f.add("FTB App", &format!("{}{where_}", instance_name(&dir)), Some(&dir), Some(&dir.join("mods")));
                }
            }
        });
        f.probe("Technic", |f| {
            for dir in subdirs(&b.join(".technic/modpacks"), 1) {
                f.add("Technic", &format!("{}{where_}", files::name(&dir)), Some(&dir), Some(&dir.join("mods")));
            }
        });
    }

    // CurseForge: <home or Documents>/curseforge/minecraft/Instances/<name> (Documents may be localised)
    let mut curse_roots = vec![home.join("curseforge/minecraft/Instances")];
    curse_roots.extend(documents.iter().map(|d| d.join("curseforge/minecraft/Instances")));
    // CurseForge lets players move its folder, usually to another drive. Windows paths ignore case.
    if windows {
        for letter in 'A'..='Z' {
            let root = PathBuf::from(format!("{letter}:\\"));
            // a disconnected network drive or an empty card reader can block a file check for half a minute
            match answers_quickly(&root) {
                None => {
                    log::info(format!("Client import: skipped drive {} (didn't answer within 1.5 s)", root.display()));
                    continue;
                }
                Some(false) => continue,
                Some(true) => {}
            }
            curse_roots.push(root.join("curseforge/minecraft/Instances"));
            curse_roots.push(root.join("Games/curseforge/minecraft/Instances"));
        }
    }
    f.probe("CurseForge", |f| {
        for cf in some(curse_roots.clone()) {
            for dir in subdirs(&cf, 1) {
                let (version, loader) = curse_info(&dir);
                f.add_full("CurseForge", &files::name(&dir), Some(&dir), Some(&dir.join("mods")), version, loader, None, None);
            }
        }
    });

    // The page shows every source's counts: work them out here, in the background.
    let warm = Instant::now();
    let mut waiting = Vec::new();
    for source in &f.sources {
        let (tx, rx) = std::sync::mpsc::channel();
        let (source, env) = (source.clone(), env.clone());
        std::thread::spawn(move || {
            source.mod_count(&env);
            source.resource_pack_count();
            source.shader_pack_count();
            source.world_count();
            let _ = tx.send(());
        });
        waiting.push(rx);
    }
    for rx in waiting {
        let _ = rx.recv_timeout(Duration::from_secs(10));
    }
    log::info(format!("Client import: found {} sources, counted in {} ms", f.sources.len(), warm.elapsed().as_millis()));
    f.sources
}

/// A mod in a source, as the import page lists it.
#[derive(Clone, Debug, PartialEq)]
pub struct ModInfo {
    pub jar: PathBuf,
    pub name: String,
    pub title: Option<String>,
    pub icon_url: Option<String>,
}

/// The source's mods with the names their fabric.mod.json gives (quick, local).
pub fn list_mods(env: &Env, source: &Source) -> Vec<ModInfo> {
    mod_jars(env, source.mods_dir.as_deref())
        .into_iter()
        .map(|jar| {
            let name = fabric_json(&jar).and_then(|j| j.text("name"));
            let name = name.unwrap_or_else(|| files::name(&jar).trim_end_matches(".jar").to_string());
            ModInfo { jar, name, title: None, icon_url: None }
        })
        .collect()
}

/// Modrinth's project (title + icon) for as many of these mods as it knows: by checksum first, then by mod id as the
/// project slug. Network - never on the UI thread.
pub fn identify(jars: &[PathBuf]) -> HashMap<PathBuf, modrinth::Project> {
    let mut out = HashMap::new();
    let mut run = || -> Result<()> {
        let mut sha1: HashMap<&PathBuf, String> = HashMap::new();
        for jar in jars {
            // unreadable: skipped
            if let Ok(h) = download::sha1_of(jar) {
                sha1.insert(jar, h);
            }
        }
        let hashes: Vec<String> = sha1.values().cloned().collect();
        let owner = modrinth::versions_by_sha1(&hashes)?;
        let mut project_of: HashMap<&PathBuf, String> = HashMap::new();
        let mut slugs: Vec<String> = Vec::new();
        let add = |slugs: &mut Vec<String>, more: Vec<String>| {
            for s in more {
                if !slugs.contains(&s) {
                    slugs.push(s);
                }
            }
        };
        for jar in jars {
            match sha1.get(jar).and_then(|h| owner.get(h)) {
                Some(v) => {
                    project_of.insert(jar, v.project_id.clone());
                }
                None => add(&mut slugs, slug_candidates(jar, fabric_mod_id(jar).as_deref())),
            }
        }
        let mut wanted: Vec<String> = Vec::new();
        add(&mut wanted, project_of.values().cloned().collect());
        add(&mut wanted, slugs);
        let mut by_key: HashMap<String, modrinth::Project> = HashMap::new();
        for chunk in wanted.chunks(200) {
            for project in modrinth::projects(chunk)? {
                if !project.slug.is_empty() {
                    by_key.insert(project.slug.clone(), project.clone());
                }
                by_key.insert(project.id.clone(), project);
            }
        }
        for jar in jars {
            let mut project = project_of.get(jar).and_then(|id| by_key.get(id));
            if project.is_none() {
                project = slug_candidates(jar, fabric_mod_id(jar).as_deref()).iter().find_map(|s| by_key.get(s));
            }
            if let Some(p) = project {
                out.insert(jar.clone(), p.clone());
            }
        }
        log::info(format!("Client import: Modrinth knows {} of {} mods", out.len(), jars.len()));
        Ok(())
    };
    if let Err(e) = run() {
        log::info(format!("Client import: Modrinth lookup for the mod list failed ({e})"));
    }
    out
}

/// The Minecraft version a mods folder is for: Fabric API's jar name says it exactly; otherwise the version most jar
/// names mention.
fn version_from_mods(env: &Env, mods_dir: Option<&Path>) -> Option<String> {
    static API: OnceLock<Regex> = OnceLock::new();
    let api = regex(&API, r"(?i)^fabric-api-[^+]+\+([0-9][0-9a-z.\-]*)\.jar$");
    let mut votes: Vec<(String, usize)> = Vec::new();
    for jar in mod_jars(env, mods_dir) {
        let file = files::name(&jar);
        if let Some(m) = api.captures(&file) {
            return Some(m[1].to_string());
        }
        let stem = if file.to_lowercase().ends_with(".jar") { &file[..file.len() - 4] } else { &file };
        let mut seen = HashSet::new();
        for v in mc_versions(stem) {
            if seen.insert(v.clone()) {
                match votes.iter_mut().find(|(k, _)| *k == v) {
                    Some((_, n)) => *n += 1,
                    None => votes.push((v, 1)),
                }
            }
        }
    }
    // Stream.max keeps the first of equally voted versions
    votes.into_iter().reduce(|best, v| if v.1 > best.1 { v } else { best }).map(|(v, _)| v)
}

/// "fabric", "forge", "neoforge" or "quilt" - whichever the most jars are made for.
fn loader_from_mods(env: &Env, mods_dir: Option<&Path>) -> Option<String> {
    let (mut fabric, mut forge, mut neo, mut quilt) = (0, 0, 0, 0);
    for jar in mod_jars(env, mods_dir) {
        let Some(zip) = std::fs::File::open(&jar).ok().and_then(|f| zip::ZipArchive::new(std::io::BufReader::new(f)).ok()) else {
            continue;
        };
        let has = |n: &str| zip.index_for_name(n).is_some();
        if has("fabric.mod.json") {
            fabric += 1;
        } else if has("quilt.mod.json") {
            quilt += 1;
        } else if has("META-INF/neoforge.mods.toml") {
            neo += 1;
        } else if has("META-INF/mods.toml") {
            forge += 1;
        }
    }
    let best = fabric.max(forge).max(neo.max(quilt));
    if best == 0 {
        return None;
    }
    Some(if best == fabric { "fabric" } else if best == neo { "neoforge" } else if best == forge { "forge" } else { "quilt" }.into())
}

fn json_file(path: &Path) -> Option<Value> {
    modinfo::lenient_json(&std::fs::read_to_string(path).ok()?)
}

/// (mc version, loader) from a Prism/MultiMC instance's mmc-pack.json.
fn prism_info(dir: &Path) -> (Option<String>, Option<String>) {
    let (mut version, mut loader) = (None, None);
    let pack = dir.join("mmc-pack.json");
    if pack.is_file() {
        if let Some(json) = json_file(&pack) {
            for c in json.array("components").into_iter().flatten() {
                match c.str_or("uid", "").as_str() {
                    "net.minecraft" => version = c.text("version"),
                    "net.fabricmc.fabric-loader" => loader = Some("fabric".to_string()),
                    "org.quiltmc.quilt-loader" => loader = Some("quilt".to_string()),
                    "net.minecraftforge" => loader = Some("forge".to_string()),
                    "net.neoforged" => loader = Some("neoforge".to_string()),
                    _ => {}
                }
            }
        }
    }
    (version, loader)
}

fn instance_name(dir: &Path) -> String {
    for file in ["instance.cfg", "instance.json"] {
        let cfg = dir.join(file);
        let Ok(text) = std::fs::read_to_string(&cfg) else {
            continue;
        };
        if file.ends_with(".json") {
            if let Some(name) = modinfo::lenient_json(&text).and_then(|j| j.text("name")) {
                return name;
            }
        } else if let Some(line) = lines(&text).into_iter().find(|l| l.starts_with("name=")) {
            return strip(&line[5..]).to_string();
        }
    }
    files::name(dir)
}

/// (mc version, loader) from CurseForge's minecraftinstance.json.
fn curse_info(dir: &Path) -> (Option<String>, Option<String>) {
    let Some(json) = json_file(&dir.join("minecraftinstance.json")) else {
        return (None, None);
    };
    let version = json.text("gameVersion");
    let loader = json.get("baseModLoader").filter(|l| l.is_object()).and_then(|l| l.text("name")).map(|n| n.to_lowercase()).and_then(|name| {
        ["neoforge", "forge", "quilt", "fabric"].into_iter().find(|p| name.starts_with(p)).map(str::to_string)
    });
    (version, loader)
}

/// Older Modrinth App profiles have a profile.json; newer ones keep it in a database, so the mods decide.
fn modrinth_meta(profile: &Path, key: &str) -> Option<String> {
    json_file(&profile.join("profile.json"))?.get("metadata")?.text(key)
}

/// Java's `\R` line split (trailing empty lines dropped).
fn lines(text: &str) -> Vec<String> {
    let mut out: Vec<String> = text.replace("\r\n", "\n").split(['\n', '\r', '\u{85}', '\u{2028}', '\u{2029}', '\u{b}', '\u{c}']).map(str::to_string).collect();
    while out.last().is_some_and(String::is_empty) {
        out.pop();
    }
    out
}

/// A library another client unpacked from its mods, not a mod of its own: Lunar's dependencies/ holds the jars nested
/// in mods, named with a hash. Fabric API modules and MixinExtras are never imported either.
pub fn bundled_library(jar: &Path, mod_id: Option<&str>) -> bool {
    static HASHED: OnceLock<Regex> = OnceLock::new();
    static MODULE: OnceLock<Regex> = OnceLock::new();
    let name = files::name(jar).to_lowercase();
    let in_dependencies = jar.parent().and_then(Path::file_name).is_some_and(|n| n == "dependencies");
    if in_dependencies && regex(&HASHED, r"^.*-[0-9a-f]{15,16}\.jar$").is_match(&name) {
        return true;
    }
    let Some(id) = mod_id else {
        return false;
    };
    id == "mixinextras" || regex(&MODULE, r"^fabric-[a-z0-9-]+-(v[0-9]+|base)$").is_match(id) || id == "fabric-api-lookup-api-v1"
}

/// Mods that are part of another client rather than something the player chose - they are left behind on import.
pub fn other_clients_own_mod(mod_id: Option<&str>) -> bool {
    let Some(id) = mod_id else {
        return false;
    };
    let id = id.to_lowercase();
    ["oneconfig", "polyplus", "polydium", "oneclient"].iter().any(|p| id.starts_with(p))
}

fn fabric_json(jar: &Path) -> Option<Value> {
    let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(jar).ok()?)).ok()?;
    let mut text = String::new();
    zip.by_name("fabric.mod.json").ok()?.read_to_string(&mut text).ok()?;
    modinfo::lenient_json(&text).filter(Value::is_object)
}

fn fabric_mod_id(jar: &Path) -> Option<String> {
    fabric_json(jar)?.text("id")
}

/// Mod ids a jar declares (Fabric, Quilt, Forge/NeoForge mods.toml), each a likely Modrinth slug.
fn slug_candidates(jar: &Path, fabric_id: Option<&str>) -> Vec<String> {
    static MOD_ID: OnceLock<Regex> = OnceLock::new();
    let mut out: Vec<String> = fabric_id.map(str::to_string).into_iter().collect();
    let mut read = || -> Option<()> {
        let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(jar).ok()?)).ok()?;
        for toml in ["META-INF/neoforge.mods.toml", "META-INF/mods.toml"] {
            if let Ok(mut entry) = zip.by_name(toml) {
                let mut bytes = Vec::new();
                entry.read_to_end(&mut bytes).ok()?;
                let text = String::from_utf8_lossy(&bytes);
                for m in regex(&MOD_ID, r#"(?m)^[ \t\x0B\f\r]*modId[ \t\x0B\f\r]*=[ \t\x0B\f\r]*"([^"]+)""#).captures_iter(&text) {
                    let id = m[1].to_string();
                    if id != "minecraft" && id != "forge" && id != "neoforge" && !out.contains(&id) {
                        out.push(id);
                    }
                }
            }
        }
        let mut text = String::new();
        zip.by_name("quilt.mod.json").ok()?.read_to_string(&mut text).ok()?;
        let id = modinfo::lenient_json(&text)?.get("quilt_loader")?.text("id")?;
        if !out.contains(&id) {
            out.push(id);
        }
        Some(())
    };
    // no more candidates
    let _ = read();
    // underscored ids are usually dashed slugs
    for id in out.clone() {
        if id.contains('_') && !out.contains(&id.replace('_', "-")) {
            out.push(id.replace('_', "-"));
        }
    }
    out.truncate(4);
    out
}

/// A jar's declared Minecraft range, checked loosely: "*", the exact version, or a prefix like "~26.2" / ">=26.2".
fn runs_on(jar: &Path, mc_version: &str) -> bool {
    static SPLIT: OnceLock<Regex> = OnceLock::new();
    static LEAD: OnceLock<Regex> = OnceLock::new();
    let Some(json) = fabric_json(jar) else {
        return true;
    };
    let Some(requirement) = json.get("depends").and_then(|d| d.get("minecraft")) else {
        return true;
    };
    let range: String = gson::compact(requirement).unwrap_or_default().chars().filter(|c| !"[]\"".contains(*c)).collect();
    if range.contains('*') {
        return true;
    }
    let mut parts: Vec<&str> = regex(&SPLIT, r"[,\t\n\x0B\f\r ]+").split(&range).collect();
    while parts.last().is_some_and(|p| p.is_empty()) {
        parts.pop();
    }
    parts.into_iter().any(|part| {
        let v = regex(&LEAD, r"^[~^>=<]+").replace(part, "").replace(".x", "");
        !v.is_empty() && (mc_version == v || mc_version.starts_with(&format!("{v}.")) || v.starts_with(mc_version) && part.starts_with('~'))
    })
}

/// Whether the jar is known to be built for `mc_version`: Modrinth lists that version for this exact file, or its
/// fabric.mod.json names it (a jar without any Minecraft requirement doesn't count).
fn made_for(jar: &Path, mc_version: &str, lookup: &Lookup) -> bool {
    let owner = lookup.sha1.get(jar).and_then(|h| lookup.owner.get(h));
    if let Some(versions) = owner.and_then(|o| o.game_versions.as_ref()) {
        return versions.iter().any(|v| v == mc_version);
    }
    fabric_json(jar).is_some_and(|j| j.get("depends").is_some_and(|d| d.get("minecraft").is_some())) && runs_on(jar, mc_version)
}

// ---- Importing ----

/// Copies the chosen parts of `source` into the profile `instance_id` (on Minecraft `mc_version`). Returns a summary.
pub fn import_into(
    env: &EnvRef,
    source: &Source,
    options: &Options,
    instance_id: &str,
    mc_version: &str,
    progress: &(dyn Fn(String) + Sync),
    fraction: &(dyn Fn(f64) + Sync),
) -> String {
    let game = instance::paths::game_dir(env, instance_id);
    let mut done: Vec<String> = Vec::new();
    // parts that run, each a slice of the bar
    let parts = (options.settings && source.has_options()) as i32
        + (options.servers && source.has_servers()) as i32
        + if options.mods && source.mod_count(env) > 0 { 3 } else { 0 }
        + (options.configs && source.has_config()) as i32
        + (options.resource_packs && source.resource_pack_count() > 0) as i32
        + (options.shader_packs && source.shader_pack_count() > 0) as i32
        + if options.worlds && source.world_count() > 0 { 3 } else { 0 };
    let base = Mutex::new(0.0f64);
    let get = || *base.lock().unwrap_or_else(|e| e.into_inner());
    let add = |n: f64| *base.lock().unwrap_or_else(|e| e.into_inner()) += n;
    let total = parts.max(1) as f64;
    let part = |weight: f64, f: f64| fraction(((get() + weight * f.clamp(0.0, 1.0)) / total).min(1.0));
    let mut run = || -> Result<()> {
        std::fs::create_dir_all(&game)?;
        let game_dir = source.game_dir.clone().unwrap_or_default();
        if options.settings && source.has_options() {
            progress("Keybinds & settings...".into());
            merge_options(&game_dir.join("options.txt"), &game.join("options.txt"))?;
            done.push("keybinds & settings".into());
            add(1.0);
            fraction(get() / total);
        }
        if options.servers && source.has_servers() {
            let target = game.join("servers.dat");
            if target.exists() {
                files::copy_replace(&target, &game.join("servers.dat.before-import"))?;
            }
            files::copy_replace(&game_dir.join("servers.dat"), &target)?;
            done.push("server list".into());
            add(1.0);
            fraction(get() / total);
        }
        if options.mods && source.mod_count(env) > 0 {
            services::get().release_instant_play(instance_id);
            let (imported, skipped) = import_mods(
                env,
                source.mods_dir.as_deref(),
                &instance::paths::mods_dir(env, instance_id),
                mc_version,
                progress,
                &|f| part(3.0, f),
            )?;
            add(3.0);
            done.push(format!(
                "{imported} mods{}",
                if skipped > 0 { format!(" ({skipped} skipped - no Fabric build for {mc_version})") } else { String::new() }
            ));
        }
        if options.configs && source.has_config() {
            progress("Mod configs...".into());
            copy_tree(&source.config_dir().unwrap_or_default(), &game.join("config"), false, &|f| part(1.0, f))?;
            done.push("mod configs".into());
            add(1.0);
        }
        if options.resource_packs && source.resource_pack_count() > 0 {
            progress("Resource packs...".into());
            copy_tree(source.resource_packs_dir.as_deref().unwrap_or(Path::new("")), &instance::paths::resource_packs_dir(env, instance_id), false, &|f| part(1.0, f))?;
            done.push(format!("{} resource packs", source.resource_pack_count()));
            add(1.0);
        }
        if options.shader_packs && source.shader_pack_count() > 0 {
            progress("Shader packs...".into());
            copy_tree(source.shader_packs_dir.as_deref().unwrap_or(Path::new("")), &instance::paths::shader_packs_dir(env, instance_id), false, &|f| part(1.0, f))?;
            done.push(format!("{} shader packs", source.shader_pack_count()));
            add(1.0);
        }
        if options.worlds && source.world_count() > 0 {
            progress("Worlds (this can take a while)...".into());
            copy_tree(&source.saves_dir().unwrap_or_default(), &instance::paths::saves_dir(env, instance_id), false, &|f| {
                part(3.0, f);
                progress(format!("Worlds  ·  {}%", (f * 100.0 + 0.5).floor() as i64));
            })?;
            done.push(format!("{} worlds", source.world_count()));
            add(3.0);
        }
        Ok(())
    };
    if let Err(e) = run() {
        log::warn(format!("Import from {} failed part-way: {e}", source.name));
        done.push(format!("stopped: {e}"));
    }
    fraction(1.0);
    if done.is_empty() {
        "Nothing to import".into()
    } else {
        format!("Imported {}.", done.join(", "))
    }
}

/// Every "key:value" line of the source wins; lines only the profile has stay.
fn merge_options(source: &Path, target: &Path) -> Result<()> {
    let mut merged: indexmap::IndexMap<String, String> = indexmap::IndexMap::new();
    if target.exists() {
        read_options(target, &mut merged)?;
        files::copy_replace(target, &target.with_file_name("options.txt.before-import"))?;
    }
    read_options(source, &mut merged)?;
    let text: String = merged.iter().map(|(k, v)| format!("{k}:{v}\n")).collect();
    std::fs::write(target, text)?;
    Ok(())
}

fn read_options(file: &Path, into: &mut indexmap::IndexMap<String, String>) -> Result<()> {
    for line in lines(&std::fs::read_to_string(file)?) {
        // a key must be at least one char (an index of 0 doesn't count)
        if let Some(colon) = line.find(':').filter(|c| *c > 0) {
            into.insert(line[..colon].to_string(), line[colon + 1..].to_string());
        }
    }
    Ok(())
}

enum Fetched {
    Failed,
    Already,
    Got(PathBuf),
}

struct Lookup {
    sha1: HashMap<PathBuf, String>,
    latest: HashMap<String, modrinth::ProjectVersion>,
    owner: HashMap<String, modrinth::ProjectVersion>,
    slug_to_id: HashMap<String, String>,
}

fn bulk_lookup(jars: &[PathBuf], mc_version: &str) -> Lookup {
    let mut sha1 = HashMap::new();
    for jar in jars {
        // unreadable jar: per-mod fallback
        if let Ok(h) = download::sha1_of(jar) {
            sha1.insert(jar.clone(), h);
        }
    }
    let mut lookup = Lookup { sha1, latest: HashMap::new(), owner: HashMap::new(), slug_to_id: HashMap::new() };
    let hashes: Vec<String> = lookup.sha1.values().cloned().collect();
    let mut run = || -> Result<()> {
        lookup.latest = modrinth::latest_for_files(&hashes, "fabric", mc_version)?;
        lookup.owner = modrinth::versions_by_sha1(&hashes)?;
        // jars Modrinth doesn't know by checksum: their mod ids are usually the project slug - ask for all at once
        let mut slugs: Vec<String> = Vec::new();
        for jar in jars {
            if lookup.sha1.get(jar).is_none_or(|h| !lookup.owner.contains_key(h)) {
                for s in slug_candidates(jar, fabric_mod_id(jar).as_deref()) {
                    if !slugs.contains(&s) {
                        slugs.push(s);
                    }
                }
            }
        }
        for project in modrinth::projects(&slugs)? {
            if !project.slug.is_empty() {
                lookup.slug_to_id.insert(project.slug.clone(), project.id.clone());
            }
            lookup.slug_to_id.insert(project.id.clone(), project.id);
        }
        Ok(())
    };
    if let Err(e) = run() {
        log::info(format!("Modrinth bulk lookup failed, looking mods up one by one: {e}"));
    }
    lookup
}

/// The cached Fabric build for `mc_version` of the jar's Modrinth project, or None when there's none.
fn fetch_for_version(env: &Env, jar: &Path, fabric_id: Option<&str>, mc_version: &str, projects: &Mutex<HashSet<String>>, lookup: &Lookup) -> Result<Fetched> {
    let hash = lookup.sha1.get(jar);
    let direct = hash.and_then(|h| lookup.latest.get(h));
    let mut project_id = direct.map(|d| d.project_id.clone()).or_else(|| hash.and_then(|h| lookup.owner.get(h)).map(|o| o.project_id.clone()));
    if project_id.is_none() {
        // not on Modrinth by checksum: most mods' Modrinth slug is their mod id
        for slug in slug_candidates(jar, fabric_id) {
            let mut id = lookup.slug_to_id.get(&slug).cloned();
            if id.is_none() && lookup.slug_to_id.is_empty() {
                id = modrinth::project(&slug).map(|p| p.id);
            }
            if id.is_some() {
                project_id = id;
                break;
            }
        }
    }
    if project_id.is_none() && lookup.owner.is_empty() {
        if let Some(h) = hash {
            project_id = modrinth::version_by_sha1(h).map(|v| v.project_id);
        }
    }
    let Some(project_id) = project_id else {
        return Ok(Fetched::Failed);
    };
    if !projects.lock().unwrap_or_else(|e| e.into_inner()).insert(project_id.clone()) {
        return Ok(Fetched::Already);
    }
    let has_version = |v: &modrinth::ProjectVersion| v.game_versions.as_ref().is_some_and(|g| g.iter().any(|x| x == mc_version));
    let build = match direct.filter(|d| has_version(d)) {
        Some(d) => Some(d.clone()),
        None => modrinth::versions(&project_id, Some(mc_version), "mod", "fabric")?
            .into_iter()
            .filter(has_version)
            .find(|v| v.loaders.as_ref().is_some_and(|l| l.iter().any(|x| x == "fabric"))),
    };
    let Some(build) = build else {
        return Ok(Fetched::Failed);
    };
    let Some(file) = build.primary_file() else {
        return Ok(Fetched::Failed);
    };
    if file.filename.is_empty() || file.filename.contains('/') || !file.filename.ends_with(".jar") {
        return Ok(Fetched::Failed);
    }
    let cached = env.libraries().join("modrinth").join(&project_id).join(&file.filename);
    download::ensure(env, &file.url, &cached, file.sha1(), file.size, &|_| {})?;
    Ok(Fetched::Got(cached))
}

/// Mods: each jar - Fabric, Quilt, Forge or NeoForge - is looked up on Modrinth and the Fabric build for
/// `mc_version` is downloaded. A Fabric jar Modrinth doesn't know is copied when it says it runs on that version.
/// Velo Client, Fabric API and other clients' own jars are left out. Returns (imported, skipped).
fn import_mods(
    env: &EnvRef,
    from: Option<&Path>,
    to: &Path,
    mc_version: &str,
    progress: &(dyn Fn(String) + Sync),
    fraction: &(dyn Fn(f64) + Sync),
) -> Result<(usize, usize)> {
    std::fs::create_dir_all(to)?;
    if let Some(from) = from {
        norisk::fetch_missing(env, from, &|s| progress(s));
    }
    let jars = mod_jars(env, from);
    let projects: Mutex<HashSet<String>> = Mutex::new(HashSet::new());
    let mut present: HashSet<String> = HashSet::new();
    for jar in files::list(to).into_iter().filter(|p| files::name(p).ends_with(".jar")) {
        present.extend(fabric_mod_id(&jar));
    }
    let (mut imported, mut skipped) = (0, 0);
    progress(format!("Looking up {} mods on Modrinth...", jars.len()));
    fraction(0.05);
    let lookup = bulk_lookup(&jars, mc_version);
    fraction(0.15);
    // 1) what each jar needs - local checks only
    let mut fetch: Vec<&PathBuf> = Vec::new();
    let mut ids: HashMap<&PathBuf, Option<String>> = HashMap::new();
    for jar in &jars {
        let name = files::name(jar).to_lowercase();
        if name.starts_with("velo-client") || name.starts_with("velo-addons") || name.starts_with("fabric-api") || name.contains("lunar")
            || name.contains("feather") || name.contains("dawn-") || name.contains("norisk") || name.starts_with("nrc-")
            || options::is_foreign_client(jar)
        {
            continue;
        }
        let mod_id = fabric_mod_id(jar);
        ids.insert(jar, mod_id.clone());
        if mod_id.as_ref().is_some_and(|id| present.contains(id)) {
            continue;
        }
        if bundled_library(jar, mod_id.as_deref()) || other_clients_own_mod(mod_id.as_deref()) {
            skipped += 1;
            continue;
        }
        // Already built for this Minecraft version: take exactly this jar. Swapping it for Modrinth's newest broke
        // working setups.
        if let Some(id) = mod_id.as_ref().filter(|_| made_for(jar, mc_version, &lookup)) {
            if let Some(owner) = lookup.sha1.get(jar).and_then(|h| lookup.owner.get(h)) {
                projects.lock().unwrap_or_else(|e| e.into_inner()).insert(owner.project_id.clone());
            }
            match files::copy_replace(jar, &to.join(files::name(jar))) {
                Ok(()) => {
                    present.insert(id.clone());
                    imported += 1;
                }
                Err(e) => {
                    skipped += 1;
                    log::info(format!("Import: couldn't copy {}: {e}", files::name(jar)));
                }
            }
            continue;
        }
        fetch.push(jar);
    }
    // 2) the Modrinth downloads, six at a time
    let fetched: Mutex<HashMap<&PathBuf, Fetched>> = Mutex::new(HashMap::new());
    let next = AtomicUsize::new(0);
    let finished = AtomicUsize::new(0);
    std::thread::scope(|scope| {
        for _ in 0..6.min(fetch.len()) {
            scope.spawn(|| loop {
                let Some(&jar) = fetch.get(next.fetch_add(1, Ordering::Relaxed)) else {
                    break;
                };
                let result = fetch_for_version(env, jar, ids.get(jar).and_then(|i| i.as_deref()), mc_version, &projects, &lookup).unwrap_or_else(|e| {
                    log::info(format!("Modrinth lookup failed for {}: {e}", files::name(jar)));
                    Fetched::Failed
                });
                fetched.lock().unwrap_or_else(|e| e.into_inner()).insert(jar, result);
                let n = finished.fetch_add(1, Ordering::Relaxed) + 1;
                progress(format!("Mods {n} / {}  ·  {}", fetch.len(), files::name(jar)));
                fraction(0.15 + 0.8 * n as f64 / fetch.len().max(1) as f64);
            });
        }
    });
    // 3) put them in place, in the original order
    let mut fetched = fetched.into_inner().unwrap_or_default();
    for jar in fetch {
        let mod_id = ids.get(jar).cloned().flatten();
        let mut step = || -> std::io::Result<(usize, usize)> {
            match fetched.remove(jar) {
                Some(Fetched::Already) => Ok((0, 0)),
                Some(Fetched::Got(path)) => {
                    let id = fabric_mod_id(&path);
                    if id.as_ref().is_none_or(|id| present.insert(id.clone())) {
                        files::copy_replace(&path, &to.join(files::name(&path)))?;
                        return Ok((1, 0));
                    }
                    Ok((0, 0))
                }
                _ => {
                    if let Some(id) = mod_id.as_ref().filter(|_| runs_on(jar, mc_version)) {
                        files::copy_replace(jar, &to.join(files::name(jar)))?;
                        present.insert(id.clone());
                        Ok((1, 0))
                    } else {
                        log::info(format!("Import: no Fabric build of {} for {mc_version}", files::name(jar)));
                        Ok((0, 1))
                    }
                }
            }
        };
        match step() {
            Ok((i, s)) => {
                imported += i;
                skipped += s;
            }
            Err(e) => {
                skipped += 1;
                log::info(format!("Import: couldn't copy {}: {e}", files::name(jar)));
            }
        }
    }
    download::save_verified_index(env);
    fraction(1.0);
    Ok((imported, skipped))
}

/// Copies a folder; files or folders that can't be read are skipped and logged instead of stopping everything.
/// `fraction`: 0..1 by bytes copied.
fn copy_tree(from: &Path, to: &Path, overwrite: bool, fraction: &dyn Fn(f64)) -> Result<()> {
    if !from.is_dir() {
        return Ok(());
    }
    fn walk(dir: &Path, out: &mut Vec<PathBuf>, total: &mut u64) {
        let Ok(read) = std::fs::read_dir(dir) else {
            log::info(format!("Import: skipped unreadable {} (can't list it)", dir.display()));
            return;
        };
        for entry in read.flatten() {
            let path = entry.path();
            match entry.metadata() {
                Ok(m) if m.is_dir() => walk(&path, out, total),
                Ok(m) if m.is_file() => {
                    *total += m.len();
                    out.push(path);
                }
                Ok(_) => {}
                Err(e) => log::info(format!("Import: skipped unreadable {} ({e})", path.display())),
            }
        }
    }
    let (mut list, mut total) = (Vec::new(), 0u64);
    walk(from, &mut list, &mut total);
    let (mut copied, mut skipped, mut last_report) = (0u64, 0, 0u64);
    for file in list {
        let dest = to.join(file.strip_prefix(from)?);
        let mut size = 0;
        let mut copy = || -> std::io::Result<()> {
            size = std::fs::metadata(&file)?.len();
            if overwrite || !dest.exists() {
                if let Some(parent) = dest.parent() {
                    std::fs::create_dir_all(parent)?;
                }
                files::copy_replace(&file, &dest)?;
            }
            Ok(())
        };
        if let Err(e) = copy() {
            skipped += 1;
            log::info(format!("Import: couldn't copy {} ({e})", file.display()));
        }
        copied += size;
        if copied - last_report > 4 * 1024 * 1024 || copied == total {
            last_report = copied;
            fraction(if total == 0 { 1.0 } else { copied as f64 / total as f64 });
        }
    }
    fraction(1.0);
    if skipped > 0 {
        log::info(format!("Import: {skipped} file(s) from {} couldn't be copied (in use or no permission)", from.display()));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn versions_in_names() {
        assert_eq!(mc_versions("sodium-fabric-0.8.9+mc26.1.1"), ["26.1.1"]);
        assert_eq!(mc_versions("appleskin-fabric-mc1.21.11-3.0.8"), ["1.21.11"]);
        assert_eq!(mc_versions("mod-1.21.123"), ["1.21"]);
        assert_eq!(mc_versions("x-0.1.20.2"), Vec::<String>::new());
        assert_eq!(mc_versions("1.20 and 26.2"), ["1.20", "26.2"]);
        assert_eq!(version_from_name("Lunar 1.8.9"), Some("1.8.9".into()));
    }

    #[test]
    fn labymod_setups() {
        let dir = std::env::temp_dir().join(format!("velo-import-test-{}", std::process::id()));
        let dot = dir.join(".minecraft");
        std::fs::create_dir_all(&dot).unwrap();
        std::fs::write(dot.join("options.txt"), "key_key.jump:key.keyboard.space\n").unwrap();
        std::fs::write(dot.join("servers.dat"), "x").unwrap();
        let mut env = Env::new("1.0.0".into(), true, dir.join("res"), dir.join("nojava"));
        env.root = dir.join("velo");
        let found = |env: &Env| {
            let mut f = Finder { env, sources: Vec::new() };
            f.labymod(&dot, "");
            f.sources
        };
        // plain Minecraft is not LabyMod
        assert!(found(&env).is_empty());
        // without Fabric mods: the shared keybinds and servers
        std::fs::create_dir_all(dot.join("labymod-neo/fabric/1.21.11/mods")).unwrap();
        let sources = found(&env);
        assert_eq!(sources.len(), 1);
        assert!(sources[0].has_options() && sources[0].has_servers() && sources[0].mods_dir.is_none());
        std::fs::write(dot.join("labymod-neo/fabric/1.21.11/mods/a.jar"), "x").unwrap();
        let sources = found(&env);
        assert_eq!(sources.len(), 1);
        assert_eq!(sources[0].name, "LabyMod 1.21.11");
        assert_eq!(sources[0].mc_version.as_deref(), Some("1.21.11"));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn libraries() {
        assert!(bundled_library(Path::new("/m/dependencies/fabric-entity-events-v1-3.0.5+4ebb5c083e-c57b74e2adb457ee.jar"), None));
        assert!(bundled_library(Path::new("/m/a.jar"), Some("fabric-api-base")));
        assert!(bundled_library(Path::new("/m/a.jar"), Some("fabric-resource-loader-v0")));
        assert!(!bundled_library(Path::new("/m/a.jar"), Some("sodium")));
        assert!(other_clients_own_mod(Some("OneConfig-x")));
    }
}
