//! `launch/UpdateService`: updates from the GitHub releases of velo345/velo-client, with Velo's mirror behind.
//!
//! The Java class's statics are one [`Updater`] value here, so tests can replace the network, the processes and
//! the operating system.

use crate::app_update;
use crate::http::{Http, Ureq};
use crate::platform::{self, LocalTime, Os};
use crate::properties::{self, Properties};
use crate::server::Server;
use crate::system::{self, System};
use crate::{log, update_reports};
use anyhow::{anyhow, bail, Context, Result};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::collections::HashSet;
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use velo_core::env::EnvRef;
use velo_core::version;

const RELEASES: &str = "https://api.github.com/repos/velo345/velo-client/releases?per_page=15";
/// Velo's own copy of the releases (tools/release/mirror_release.sh), used when GitHub doesn't answer.
pub const MIRROR: &str = "https://velo-client.com/dl/";
const GITHUB_DOWNLOADS: &str = "https://github.com/velo345/velo-client/releases/download/";
const RELEASE_BY_TAG: &str = "https://api.github.com/repos/velo345/velo-client/releases/tags/v";
const TEST_TAG: &str = "updatetest-";
const ATTEMPTS: u32 = 5;

#[derive(Clone, Debug)]
pub struct Urls {
    pub releases: String,
    pub mirror: String,
    pub github_downloads: String,
    pub release_by_tag: String,
}

impl Default for Urls {
    fn default() -> Self {
        Self { releases: RELEASES.into(), mirror: MIRROR.into(), github_downloads: GITHUB_DOWNLOADS.into(), release_by_tag: RELEASE_BY_TAG.into() }
    }
}

/// One downloadable file of a release.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Asset {
    pub name: String,
    pub url: String,
    pub size: i64,
    pub sha256: Option<String>,
    pub updated_at: i64,
    pub id: i64,
}

/// What the latest release offers compared to this install; `mod_assets` are only the jars that differ.
#[derive(Clone, Debug, Default)]
pub struct Release {
    pub version: String,
    pub notes: String,
    pub page_url: String,
    pub launcher_newer: bool,
    pub installer: Option<Asset>,
    /// Key "26.2" -> jar, in the order Java offers them.
    pub mod_assets: Vec<(String, Asset)>,
    pub app_zip: Option<Asset>,
}

impl Release {
    pub fn anything(&self) -> bool {
        self.launcher_newer && (self.installer.is_some() || self.app_zip.is_some()) || !self.mod_assets.is_empty()
    }
}

/// Where a download stands. `total` is -1 when unknown.
#[derive(Clone, Debug)]
pub struct Transfer {
    pub file: String,
    pub done: i64,
    pub total: i64,
    pub bytes_per_second: f64,
    pub attempt: u32,
}

impl Transfer {
    pub fn fraction(&self) -> f64 {
        if self.total > 0 {
            (self.done as f64 / self.total as f64).min(1.0)
        } else {
            -1.0
        }
    }
}

/// The owner's minimum version (`GET /v1/update-policy`).
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Policy {
    pub minimum: Option<String>,
    pub message: Option<String>,
    /// Which launcher engine the public launcher should run ("java" / "native"): `crate::engine`. None: the server said nothing.
    pub engine: Option<String>,
    /// The same for the Velo Client Tester launcher.
    pub tester_engine: Option<String>,
}

impl Policy {
    pub fn required(&self, app_version: &str) -> bool {
        self.minimum.as_deref().is_some_and(|min| compare(app_version, min).is_lt())
    }
}

pub use velo_core::mods::compare_versions as compare;

/// The installed launcher (the Java build's `jpackage.app-path`).
#[derive(Clone, Debug)]
pub struct Install {
    /// The installed launcher's executable.
    pub exe: PathBuf,
    /// The unpacked version this process was handed over to, if any (`velo.appHop`).
    pub hop: Option<String>,
}

pub type Status<'a> = &'a dyn Fn(&str);
pub type Progress<'a> = &'a dyn Fn(&Transfer);

pub struct Updater {
    pub env: EnvRef,
    pub os: Os,
    /// None: started from the source tree - there's nothing to install over, only mod jars update.
    pub install: Option<Install>,
    pub urls: Urls,
    pub http: Arc<dyn Http>,
    pub system: Arc<dyn System>,
    pub server: Arc<dyn Server>,
    /// Shift + click on "Check for updates": only "updatetest-<version>" pre-releases, installer only.
    pub test_channel: AtomicBool,
    /// The last update was handed to the system's package installer instead of installed here.
    pub handed_to_package_app: AtomicBool,
    /// Scales every retry pause (tests).
    pub pause_scale: f64,
    relaunched: AtomicBool,
    repair_mode: AtomicBool,
    /// The release list Play's jar downloads looked at last, for a few minutes.
    jar_releases: Mutex<Option<(Instant, String)>>,
}

#[derive(Debug)]
struct Busy(u16);

impl std::fmt::Display for Busy {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Velo server answered {}", self.0)
    }
}

impl std::error::Error for Busy {}

pub fn sha256(bytes: &[u8]) -> String {
    Sha256::digest(bytes).iter().map(|b| format!("{b:02x}")).collect()
}

pub fn sha256_of(file: &Path) -> io::Result<String> {
    let mut digest = Sha256::new();
    let mut input = std::fs::File::open(file)?;
    let mut buffer = vec![0u8; 64 * 1024];
    loop {
        let read = input.read(&mut buffer)?;
        if read == 0 {
            break;
        }
        digest.update(&buffer[..read]);
    }
    Ok(digest.finalize().iter().map(|b| format!("{b:02x}")).collect())
}

fn text<'a>(value: &'a Value, key: &str) -> Option<&'a str> {
    value.get(key).and_then(Value::as_str)
}

fn tag(release: &Value) -> String {
    let name = text(release, "tag_name").unwrap_or("");
    let name = name.strip_prefix('v').unwrap_or(name);
    name.strip_prefix(TEST_TAG).unwrap_or(name).to_string()
}

fn asset_of(a: &Value, updated: bool) -> Result<Asset> {
    let sha = text(a, "digest").and_then(|d| d.strip_prefix("sha256:")).map(str::to_string);
    Ok(Asset {
        name: text(a, "name").context("asset without name")?.to_string(),
        url: text(a, "browser_download_url").context("asset without url")?.to_string(),
        size: a.get("size").and_then(Value::as_i64).context("asset without size")?,
        sha256: sha,
        // unknown is treated as old
        updated_at: if updated { text(a, "updated_at").and_then(platform::parse_instant).unwrap_or(0) } else { 0 },
        id: a.get("id").and_then(Value::as_i64).unwrap_or(0),
    })
}

fn size_of(file: &Path) -> Option<i64> {
    std::fs::metadata(file).ok().map(|m| m.len() as i64)
}

/// A file that already is the asset, whole.
fn is_complete(file: &Path, asset: &Asset) -> bool {
    size_of(file) == Some(asset.size) && asset.sha256.as_deref().is_none_or(|want| sha256_of(file).is_ok_and(|have| have.eq_ignore_ascii_case(want)))
}

/// Releases carry two Windows installers; each install is updated by the one that made it.
pub fn windows_installer_fits(name: &str, inno_install: bool) -> bool {
    name.ends_with(".exe") && name.starts_with("Velo-Client-Setup") == inno_install
}

/// The update script (cmd) and the PowerShell command that starts it elevated.
#[allow(clippy::too_many_arguments)]
pub fn windows_update_scripts(
    installer: &str,
    install_dir: Option<&str>,
    app_exe: Option<&str>,
    elevate: bool,
    pid: u64,
    script: &str,
    started: &str,
    log: &str,
    msi_log: &str,
    exit_file: &str,
    repair: bool,
) -> [String; 2] {
    let file_name = installer.rsplit(['/', '\\']).next().unwrap_or(installer);
    let inno = file_name.starts_with("Velo-Client-Setup");
    let mut props = format!(" /norestart /l*v \"{msi_log}\"");
    if inno {
        props = format!(" /SUPPRESSMSGBOXES /NORESTART /CLOSEAPPLICATIONS /LOG=\"{msi_log}\"");
        if let Some(dir) = install_dir {
            props.push_str(&format!(" /DIR=\"{dir}\""));
        }
    } else if repair {
        // the same version over itself: reinstall every file
        props.push_str(" REINSTALL=ALL REINSTALLMODE=amus");
    }
    if let (Some(dir), false) = (install_dir, inno) {
        props.push_str(&format!(" INSTALLDIR=\"{dir}\""));
    }
    let elevated = if elevate { " with admin rights" } else { "" };
    let mut cmd = String::new();
    cmd.push_str("@echo off\r\n");
    cmd.push_str("chcp 65001 >nul\r\n");
    cmd.push_str(&format!("echo running>\"{started}\"\r\n"));
    cmd.push_str(&format!(
        "echo [%date% %time%] script: started{elevated}, waiting for the launcher (pid {pid}) to close>>\"{log}\"\r\n"
    ));
    // wait for this launcher to end (files in use), at most ~60 s; ping because "timeout" needs a console
    cmd.push_str("set n=0\r\n");
    cmd.push_str(":wait\r\n");
    cmd.push_str(&format!("tasklist /FI \"PID eq {pid}\" 2>nul | find \"{pid}\" >nul || goto closed\r\n"));
    cmd.push_str("set /a n+=1\r\n");
    cmd.push_str("if %n% GEQ 60 goto closed\r\n");
    cmd.push_str("ping -n 2 127.0.0.1 >nul\r\n");
    cmd.push_str("goto wait\r\n");
    cmd.push_str(":closed\r\n");
    cmd.push_str("ping -n 2 127.0.0.1 >nul\r\n");
    cmd.push_str(&format!("echo [%date% %time%] script: installing quietly>>\"{log}\"\r\n"));
    cmd.push_str(&format!("\"{installer}{}{props}\r\n", if inno { "\" /VERYSILENT" } else { "\" /quiet" }));
    cmd.push_str("set code=%errorlevel%\r\n");
    cmd.push_str("if \"%code%\"==\"0\" goto done\r\n");
    cmd.push_str("if \"%code%\"==\"3010\" goto done\r\n");
    cmd.push_str(&format!("echo [%date% %time%] script: quiet install exit %code% - showing the installer>>\"{log}\"\r\n"));
    cmd.push_str(&format!("\"{installer}{}{props}\r\n", if inno { "\" /SILENT" } else { "\" /passive" }));
    cmd.push_str("set code=%errorlevel%\r\n");
    cmd.push_str(":done\r\n");
    cmd.push_str(&format!(">>\"{log}\" echo [%date% %time%] script: installer exit code %code%\r\n"));
    // redirect first: "echo 0>file" would read "0>" as a redirect of handle 0
    cmd.push_str(&format!(">\"{exit_file}\" echo %code%\r\n"));
    if let Some(exe) = app_exe {
        // explorer starts it with the signed-in user's normal rights, also from an elevated script
        cmd.push_str(&format!("start \"\" explorer.exe \"{exe}\"\r\n"));
    }
    let ps = format!(
        "try {{ Start-Process -FilePath 'cmd.exe' -ArgumentList '/d /c \"\"{}\"\"' -Verb RunAs -WindowStyle Hidden; exit 0 }} catch {{ exit 1223 }}",
        script.replace('\'', "''")
    );
    [cmd, ps]
}

/// Base64 of the UTF-16LE text, as `powershell -EncodedCommand` wants it.
pub fn encoded_command(script: &str) -> String {
    const ALPHABET: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let bytes: Vec<u8> = script.encode_utf16().flat_map(u16::to_le_bytes).collect();
    let mut out = String::new();
    for chunk in bytes.chunks(3) {
        let n = chunk.iter().enumerate().fold(0u32, |n, (i, b)| n | (*b as u32) << (16 - 8 * i));
        for i in 0..4 {
            out.push(if i <= chunk.len() { ALPHABET[(n >> (18 - 6 * i) & 63) as usize] as char } else { '=' });
        }
    }
    out
}

fn last_line(output: &str) -> &str {
    output.trim().lines().last().unwrap_or("")
}

impl Updater {
    pub fn new(env: EnvRef, install: Option<Install>, server: Arc<dyn Server>) -> Updater {
        Updater {
            env,
            os: Os::current(),
            install,
            urls: Urls::default(),
            http: Arc::new(Ureq),
            system: Arc::new(system::Real),
            server,
            test_channel: AtomicBool::new(false),
            handed_to_package_app: AtomicBool::new(false),
            pause_scale: 1.0,
            relaunched: AtomicBool::new(false),
            repair_mode: AtomicBool::new(false),
            jar_releases: Mutex::new(None),
        }
    }

    pub fn packaged(&self) -> bool {
        self.install.is_some()
    }

    pub fn updates_dir(&self) -> PathBuf {
        self.env.app_dir().join("updates")
    }

    pub fn game_jars_dir(&self) -> PathBuf {
        self.updates_dir().join("gamejars")
    }

    fn pause(&self, millis: u64) {
        std::thread::sleep(Duration::from_millis((millis as f64 * self.pause_scale) as u64));
    }

    pub(crate) fn user_agent(&self) -> (&'static str, String) {
        ("User-Agent", format!("VeloClientLauncher/{}", self.env.app_version))
    }

    fn api_headers(&self) -> [(&'static str, String); 2] {
        [("Accept", "application/vnd.github+json".into()), self.user_agent()]
    }

    /// GitHub's list of recent releases (two tries).
    fn github_releases(&self) -> Result<String> {
        let mut failure = None;
        let mut status = None;
        for attempt in 1..=2 {
            let answer = self.http.get(&self.urls.releases, &self.api_headers(), Duration::from_secs(15)).and_then(|response| {
                let code = response.status;
                let remaining = response.header("x-ratelimit-remaining").unwrap_or("?").to_string();
                if code == 200 {
                    response.text().map(Ok)
                } else {
                    Ok(Err((code, remaining)))
                }
            });
            match answer {
                Ok(Ok(body)) => return Ok(body),
                Ok(Err((code, remaining))) => {
                    status = Some(code);
                    self.log(&format!("Update check: GitHub answered {code} (rate limit left {remaining})"));
                }
                Err(e) => {
                    self.log(&format!("Update check attempt {attempt} failed: {e}"));
                    failure = Some(e);
                }
            }
            if attempt == 1 {
                self.pause(2000);
            }
        }
        Err(match failure {
            Some(e) => e.into(),
            None => anyhow!("GitHub answered {}", status.map_or_else(|| "nothing".into(), |s| s.to_string())),
        })
    }

    /// The Velo server's copy of the release list (same JSON shape, downloads on velo-client.com).
    fn mirror_releases(&self) -> Result<String> {
        let url = format!("{}releases.json", self.urls.mirror);
        let response = self.http.get(&url, &[self.user_agent()], Duration::from_secs(15))?;
        if response.status != 200 {
            bail!("Neither GitHub nor the Velo server answered (Velo server: {})", response.status);
        }
        Ok(response.text()?)
    }

    /// The Velo server's copy of a GitHub release download, or None for any other URL.
    pub fn mirror_url(&self, url: &str) -> Option<String> {
        url.strip_prefix(&self.urls.github_downloads).map(|rest| format!("{}{rest}", self.urls.mirror))
    }

    /// The latest release and what's new for this install.
    pub fn check(&self) -> Result<Release> {
        let body = match self.github_releases() {
            Ok(body) => body,
            Err(e) => {
                self.log(&format!("GitHub unreachable for the update check ({e}) - asking the Velo server"));
                self.mirror_releases()?
            }
        };
        self.release_from(&body)
    }

    /// The decisions of [`Updater::check`] for a release list that is already here.
    pub fn release_from(&self, body: &str) -> Result<Release> {
        let test_channel = self.test_channel.load(Ordering::SeqCst);
        // releases are published as pre-releases: take the highest version among the recent non-draft ones
        let list: Value = serde_json::from_str(body)?;
        let mut best: Option<&Value> = None;
        for candidate in list.as_array().context("not a release list")? {
            if candidate.get("draft").and_then(Value::as_bool).context("release without draft flag")? {
                continue;
            }
            let test_release = text(candidate, "tag_name").context("release without tag")?.starts_with(TEST_TAG);
            if test_release != test_channel {
                continue;
            }
            if best.is_none_or(|b| compare(&tag(candidate), &tag(b)).is_gt()) {
                best = Some(candidate);
            }
        }
        let json = best.ok_or_else(|| anyhow!("No releases published yet"))?;
        let version = tag(json);
        let notes = text(json, "body").unwrap_or("").to_string();
        let page_url = text(json, "html_url").context("release without page")?.to_string();
        let assets = json
            .get("assets")
            .and_then(Value::as_array)
            .context("release without assets")?
            .iter()
            .map(|a| asset_of(a, true))
            .collect::<Result<Vec<_>>>()?;

        let launcher_newer = compare(&version, &self.env.app_version).is_gt();
        if !self.packaged() {
            // nothing to install over - only the mod jars
            let mod_assets = self.mod_jars(&assets, &version);
            return Ok(Release { version, notes, page_url, mod_assets, ..Default::default() });
        }
        let installer = assets.iter().rev().find(|a| self.installer_fits(&a.name)).cloned();
        let mod_assets = if test_channel { Vec::new() } else { self.mod_jars(&assets, &version) };
        if test_channel {
            let name = installer.as_ref().map_or("no installer for this OS", |i| i.name.as_str());
            self.log(&format!("Test channel: {version} ({name})"));
        }
        // the installer-free update when this release has it for this platform
        let app_zip = if app_update::supported(self) { app_update::pick(&assets, &version, self.os) } else { None };
        Ok(Release { version, notes, page_url, launcher_newer, installer, mod_assets, app_zip })
    }

    /// Whether this release file is the installer for this system.
    fn installer_fits(&self, name: &str) -> bool {
        match self.os {
            Os::Windows => windows_installer_fits(name, self.inno_install()),
            // one disk image per CPU
            Os::Mac { arm } => name.ends_with(&format!("-macos-{}.dmg", if arm { "arm64" } else { "x64" })),
            // a .deb only where dpkg installs it; other distributions update through their package manager
            Os::Linux { .. } => (self.system.on_path("dpkg") || self.system.on_path("apt")) && name.ends_with(".deb"),
        }
    }

    /// The mod jars of `version` that differ from what this launcher would install today.
    fn mod_jars(&self, assets: &[Asset], version: &str) -> Vec<(String, Asset)> {
        // a newer release always counts; the same version only when its jars were uploaded after this launcher
        // bundled its own (a hotfix) - and never twice for one upload
        let mut mods: Vec<(String, Asset)> = Vec::new();
        let order = compare(version, &self.env.app_version);
        if order.is_ge() {
            let bundled_at = crate::game_jars::bundled_at(&self.env);
            let downloaded: HashSet<String> = self.downloaded_asset_ids().into_iter().collect();
            for game in version::ALL {
                // the Addons aren't released on GitHub: they're for Velo+ members, from the server
                let name = format!("velo-client-{version}+{}.jar", game.id);
                let key = game.id.to_string();
                // no jar here for this version at all (release launchers carry none): Play downloads it when it's played
                if velo_core::mods::current_jar_path(&self.env, &key).is_none() && velo_core::mods::stale_jar_path(&self.env, &key).is_none() {
                    continue;
                }
                for asset in assets {
                    if asset.name != name || downloaded.contains(&format!("{}:{}", asset.id, asset.updated_at)) {
                        continue;
                    }
                    let hotfix = asset.updated_at > bundled_at + 15 * 60_000;
                    if (order.is_gt() || hotfix) && !self.already_have(&key, asset) {
                        match mods.iter_mut().find(|(k, _)| *k == key) {
                            Some(entry) => entry.1 = asset.clone(),
                            None => mods.push((key.clone(), asset.clone())),
                        }
                    }
                }
            }
        }
        mods
    }

    /// Release assets already downloaded ("id:updatedAt").
    fn downloaded_asset_ids(&self) -> Vec<String> {
        let props = properties::load(&self.game_jars_dir().join("cache.properties")).unwrap_or_default();
        let mut ids = Vec::new();
        for id in props.get("assets").map(String::as_str).unwrap_or("").split(',') {
            let id = id.trim();
            if !id.is_empty() && !ids.iter().any(|i| i == id) {
                ids.push(id.to_string());
            }
        }
        ids
    }

    /// updates/test-channel.txt exists: the test channel without Shift.
    pub fn test_channel_file(&self) -> bool {
        self.updates_dir().join("test-channel.txt").exists()
    }

    /// True if the jar that would be installed for `key` already matches `asset`.
    fn already_have(&self, key: &str, asset: &Asset) -> bool {
        match velo_core::mods::current_jar(&self.env, key) {
            Ok(Some(current)) => match &asset.sha256 {
                Some(want) => want.eq_ignore_ascii_case(&sha256(&current)),
                None => current.len() as i64 == asset.size,
            },
            _ => false,
        }
    }

    /// Downloads the changed mod jars into the updates cache; they're used from the next launch on.
    pub fn install_mod_updates(&self, release: &Release, status: Status, progress: Progress) -> Result<()> {
        let keys: Vec<&str> = release.mod_assets.iter().map(|(k, _)| k.as_str()).collect();
        self.log(&format!("Mod update to {}: [{}]", release.version, keys.join(", ")));
        let dir = self.game_jars_dir();
        std::fs::create_dir_all(&dir)?;
        let _jars = crate::game_jars::lock();
        for (done, (key, asset)) in release.mod_assets.iter().enumerate() {
            status(&format!("Downloading {} ({}/{})", asset.name, done + 1, release.mod_assets.len()));
            let tmp = dir.join(format!("{key}.jar.part"));
            self.download(asset, &tmp, progress)?;
            std::fs::rename(&tmp, dir.join(format!("{key}.jar")))?;
        }
        let jars: Vec<(&str, &str, &Asset)> = release.mod_assets.iter().map(|(k, a)| (k.as_str(), release.version.as_str(), a)).collect();
        // `version` too: what launchers without per-jar versions read
        self.record_game_jars(&jars, Some(&release.version), true)
    }

    /// Notes downloaded jars in cache.properties: `jar.<key>` (its release), `jar.<key>.launcher` (with `settled`: this
    /// launcher took it as its current one) and the asset ids; `all_version` replaces the shared `version` older launchers read. Jars
    /// without an entry of their own (written by older launchers) keep the shared version they had. Call holding
    /// [`crate::game_jars::lock`].
    pub(crate) fn record_game_jars(&self, jars: &[(&str, &str, &Asset)], all_version: Option<&str>, settled: bool) -> Result<()> {
        let dir = self.game_jars_dir();
        let file = dir.join("cache.properties");
        let mut props = properties::load(&file).unwrap_or_default();
        let shared = props.get("version").cloned().unwrap_or_else(|| "0".into());
        for entry in std::fs::read_dir(&dir).into_iter().flatten().flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            if let Some(key) = name.strip_suffix(".jar") {
                props.entry(format!("jar.{key}")).or_insert_with(|| shared.clone());
            }
        }
        let mut ids = self.downloaded_asset_ids();
        for (key, version, asset) in jars {
            props.insert(format!("jar.{key}"), version.to_string());
            if settled {
                props.insert(format!("jar.{key}.launcher"), self.env.app_version.clone());
            }
            let id = format!("{}:{}", asset.id, asset.updated_at);
            if !ids.contains(&id) {
                ids.push(id);
            }
        }
        if let Some(version) = all_version {
            props.insert("version".into(), version.to_string());
        }
        props.insert("assets".into(), ids.join(","));
        properties::store(&file, &props, "Velo Client mod jars downloaded by the launcher updater")?;
        Ok(())
    }

    /// The release list for Play's jar downloads: the Velo server's releases.json first (no GitHub rate limit), GitHub
    /// when that fails; kept for 10 minutes.
    fn jar_release_list(&self) -> Result<String> {
        let mut cached = self.jar_releases.lock().unwrap_or_else(|e| e.into_inner());
        if let Some((at, body)) = cached.as_ref() {
            if at.elapsed() < Duration::from_secs(600) {
                return Ok(body.clone());
            }
        }
        let body = match self.mirror_releases() {
            Ok(body) => body,
            Err(e) => {
                self.log(&format!("Velo server release list unavailable for a game jar ({e}) - asking GitHub"));
                self.github_releases()?
            }
        };
        *cached = Some((Instant::now(), body.clone()));
        Ok(body)
    }

    /// The Velo jar for Minecraft `key` to download: from the newest release at least as new as this launcher, else
    /// (a launcher newer than every release) the newest there is. With its release version and whether that is settled:
    /// false when an older jar was taken without GitHub confirming there is no newer one (then the next Play asks again).
    /// None: no release has one.
    pub fn game_jar_asset(&self, key: &str) -> Result<Option<(String, Asset, bool)>> {
        let (newer, older) = self.pick_game_jar(&self.jar_release_list()?, key)?;
        if let Some((version, asset)) = newer {
            return Ok(Some((version, asset, true)));
        }
        // the mirror is copied only after CI: on release day its list can lack this launcher's own release - GitHub has it
        match self.github_releases().and_then(|body| self.pick_game_jar(&body, key)) {
            Ok((Some((version, asset)), _)) => Ok(Some((version, asset, true))),
            Ok((None, github_older)) => {
                let best = match (older, github_older) {
                    (Some(a), Some(b)) => Some(if compare(&b.0, &a.0).is_gt() { b } else { a }),
                    (a, b) => a.or(b),
                };
                Ok(best.map(|(version, asset)| (version, asset, true)))
            }
            Err(e) => {
                self.log(&format!("GitHub release list unavailable for a game jar ({e}) - taking the newest the Velo server lists"));
                Ok(older.map(|(version, asset)| (version, asset, false)))
            }
        }
    }

    /// The newest jar for `key` in a release list at least as new as this launcher, and the newest older one.
    #[allow(clippy::type_complexity)]
    fn pick_game_jar(&self, body: &str, key: &str) -> Result<(Option<(String, Asset)>, Option<(String, Asset)>)> {
        let list: Value = serde_json::from_str(body)?;
        let (mut newer, mut older): (Option<(String, Asset)>, Option<(String, Asset)>) = (None, None);
        for release in list.as_array().context("not a release list")? {
            if release.get("draft").and_then(Value::as_bool).unwrap_or(false) || text(release, "tag_name").unwrap_or("").starts_with(TEST_TAG) {
                continue;
            }
            let version = tag(release);
            let wanted = format!("velo-client-{version}+{key}.jar");
            for a in release.get("assets").and_then(Value::as_array).into_iter().flatten() {
                let name = text(a, "name").unwrap_or("");
                // 1.8.9 is its own build with its own version: velo-client-1.2.0+mc1.8.9.jar
                let fits = name == wanted || key == "1.8.9" && name.starts_with("velo-client-") && name.ends_with("+mc1.8.9.jar");
                if !fits {
                    continue;
                }
                let asset = asset_of(a, true)?;
                let slot = if compare(&version, &self.env.app_version).is_ge() { &mut newer } else { &mut older };
                if slot.as_ref().is_none_or(|(v, _)| compare(&version, v).is_gt()) {
                    *slot = Some((version.clone(), asset));
                }
            }
        }
        Ok((newer, older))
    }

    /// Background launcher update: the installer-free one is unpacked and made next in line; only when that
    /// can't work is the installer downloaded. True when the update is ready.
    pub fn prepare_launcher(&self, release: &Release, progress: Progress) -> Result<bool> {
        self.log(&format!("==== background launcher update {} -> {} ({})", self.env.app_version, release.version, self.os_line()));
        if app_update::is_staged(self, &release.version) {
            self.log(&format!("[prepare] {} is already unpacked and next in line", release.version));
            return Ok(true);
        }
        match release.app_zip.as_ref().filter(|_| app_update::supported(self)) {
            Some(zip) => {
                match app_update::install(self, zip, &release.version, &|s| self.log(&format!("[prepare] {s}")), progress) {
                    Ok(()) => {
                        self.log(&format!("[prepare] ready - a restart starts {}", release.version));
                        return Ok(true);
                    }
                    Err(e) => {
                        self.log(&format!("[prepare] installer-free update failed: {}", app_update::describe(&e)));
                        update_reports::send(self, "Installer-free update failed (background)", &release.version, Some(&e));
                    }
                }
            }
            None => self.log(&format!(
                "[prepare] installer-free update not usable here (packaged {}, app zip {})",
                self.packaged(),
                release.app_zip.as_ref().map_or("missing", |a| a.name.as_str())
            )),
        }
        self.log("[prepare] falling back to the installer");
        self.prepare_installer(release, progress)
    }

    pub(crate) fn os_line(&self) -> String {
        format!(
            "{} {} {}, native, app {}, hop {}",
            platform::os_name(),
            platform::os_version(),
            platform::os_arch(),
            self.install.as_ref().map_or_else(|| "null".into(), |i| i.exe.display().to_string()),
            self.install.as_ref().and_then(|i| i.hop.as_deref()).unwrap_or("null")
        )
    }

    /// The installer in the updates folder, downloaded unless it is already there and verified.
    fn fetch_installer(&self, installer: &Asset, status: Option<(Status, &str)>, progress: Progress) -> Result<(PathBuf, bool)> {
        std::fs::create_dir_all(self.updates_dir())?;
        let file = self.updates_dir().join(&installer.name);
        if is_complete(&file, installer) {
            return Ok((file, false));
        }
        if let Some((status, message)) = status {
            status(message);
        }
        let tmp = self.updates_dir().join(format!("{}.part", installer.name));
        self.download(installer, &tmp, progress)?;
        std::fs::rename(&tmp, &file)?;
        Ok((file, true))
    }

    pub fn prepare_installer(&self, release: &Release, progress: Progress) -> Result<bool> {
        if self.env.dev {
            return Ok(false); // the release's installer would replace the normal launcher
        }
        let Some(installer) = &release.installer else {
            return Ok(false);
        };
        if !is_complete(&self.updates_dir().join(&installer.name), installer) {
            self.log(&format!("Background download of launcher {} ({})", release.version, installer.name));
        }
        self.fetch_installer(installer, None, progress)?;
        Ok(true)
    }

    /// Installs the new launcher (installer-free first, else this system's installer). True: the launcher should
    /// now close. False: no installer here (open the release page) or it was handed to the package app.
    pub fn run_installer(&self, release: &Release, status: Status, progress: Progress) -> Result<bool> {
        if self.env.dev {
            // releases are the other app: its installer would overwrite the normal launcher (see tester_update)
            self.log("Tester build: release installers are never run");
            return Ok(false);
        }
        self.log(&format!("==== update requested {} -> {} ({})", self.env.app_version, release.version, self.os_line()));
        if release.launcher_newer && app_update::is_staged(self, &release.version) {
            self.log(&format!("[restart] {} was prepared in the background - restarting into it", release.version));
            status("Updated - Velo Client starts again");
            self.mark_pending(&release.version);
            self.relaunch();
            return Ok(true);
        }
        let zip = release.app_zip.as_ref().filter(|_| app_update::supported(self));
        if let Some(zip) = zip.filter(|_| release.launcher_newer) {
            self.log(&format!("Launcher update {} -> {} without installer ({})", self.env.app_version, release.version, zip.name));
            match app_update::install(self, zip, &release.version, status, progress) {
                Ok(()) => {
                    status("Updated - Velo Client starts again");
                    self.mark_pending(&release.version);
                    self.relaunch();
                    return Ok(true);
                }
                Err(e) => {
                    self.log(&format!("Installer-free update didn't work - using the installer: {}", app_update::describe(&e)));
                    update_reports::send(self, "Installer-free update failed", &release.version, Some(&e));
                }
            }
        } else if release.launcher_newer {
            self.log(&format!(
                "Installer-free update not usable (packaged {}, app zip {})",
                self.packaged(),
                if release.app_zip.is_none() { "missing" } else { "present" }
            ));
        }
        let Some(installer) = &release.installer else {
            return Ok(false);
        };
        self.log(&format!(
            "Launcher update {} -> {} ({}, {} bytes)",
            self.env.app_version, release.version, installer.name, installer.size
        ));
        let (file, downloaded) = self.fetch_installer(installer, Some((status, "Downloading the new launcher")), progress)?;
        if !downloaded {
            self.log("Installer already downloaded and verified");
        }
        self.mark_pending(&release.version);
        let path = file.display().to_string();
        if self.os.is_windows() {
            if self.passive_failed_file().exists() {
                // the quiet install didn't arrive last time: this time the installer's own wizard
                self.log("Last quiet install failed - starting the installer's wizard instead");
                let _ = std::fs::remove_file(self.passive_failed_file());
                status("Opening the installer - follow its steps");
                self.system.spawn(&[path])?;
                return Ok(true);
            }
            status("Updating in the background - Velo restarts by itself");
            self.start_windows_install(&file)?;
            return Ok(true);
        }
        status(if self.os.is_mac() { "Opening the update..." } else { "Installing - confirm the password prompt" });
        if self.os.is_mac() {
            self.system.spawn(&["open".into(), path])?;
            return Ok(true);
        }
        // a graphical sudo prompt installs the .deb; without pkexec hand it to the package app
        let apt = self.system.on_path("apt");
        if self.system.on_path("pkexec") && (apt || self.system.on_path("dpkg")) {
            let mut command: Vec<String> = if apt {
                ["pkexec", "apt", "install", "-y", "--reinstall"].map(String::from).to_vec()
            } else {
                ["pkexec", "dpkg", "-i"].map(String::from).to_vec()
            };
            command.push(path.clone());
            let (code, output) = self.system.run(&command)?;
            self.log(&format!("Package install exited with {code}: {}", last_line(&output)));
            if code == 0 {
                return Ok(true);
            }
            // 126 = the password window was closed. Anything else isn't the player's doing: hand the package to
            // the system's own installer
            if code == 126 {
                self.clear_pending();
                bail!("The password prompt was closed - click Restart to update to try again");
            }
            if self.open_with_package_app(&file) {
                self.clear_pending();
                status("Opened the update in your package installer - install it there, then start Velo again");
                return Ok(false);
            }
            self.clear_pending();
            bail!("The update couldn't be installed. Install it by hand: {path}");
        }
        if self.open_with_package_app(&file) {
            status("Opened the update in your package installer - install it there, then start Velo again");
            return Ok(false);
        }
        bail!("No package installer found. Install the update by hand: {path}")
    }

    fn open_with_package_app(&self, file: &Path) -> bool {
        for program in ["gdebi-gtk", "mintinstall", "xdg-open"] {
            if !self.system.on_path(program) {
                continue;
            }
            match self.system.spawn(&[program.into(), file.display().to_string()]) {
                Ok(_) => {
                    self.log(&format!("Opened the update with {program}"));
                    self.handed_to_package_app.store(true, Ordering::SeqCst);
                    return true;
                }
                Err(e) => self.log(&format!("Couldn't open the update with {program}: {e}")),
            }
        }
        false
    }

    /// Windows, silent update: a script that waits for this launcher to end, installs quietly and starts it again.
    fn start_windows_install(&self, installer: &Path) -> Result<()> {
        let app_exe = self.install.as_ref().map(|i| i.exe.clone());
        let install_dir = app_exe.as_deref().and_then(Path::parent);
        let elevate = install_dir.is_some_and(|d| !writable(d));
        let updates = self.updates_dir();
        let msi_log = updates.join("installer.log");
        let script = updates.join("run-update.cmd");
        let started = updates.join("update-started.txt");
        let exit_file = updates.join("installer-exit.txt");
        let text = |p: &Path| p.display().to_string();
        let [cmd, ps] = windows_update_scripts(
            &text(installer),
            install_dir.map(text).as_deref(),
            app_exe.as_deref().map(text).as_deref(),
            elevate,
            std::process::id() as u64,
            &text(&script),
            &text(&started),
            &text(&self.log_file()),
            &text(&msi_log),
            &text(&exit_file),
            self.repair_mode.load(Ordering::SeqCst),
        );
        std::fs::write(&script, cmd)?;
        let _ = std::fs::remove_file(&exit_file);
        let _ = std::fs::remove_file(&started);
        self.log(&format!(
            "Starting {} (install dir {}, admin rights {})",
            script.display(),
            install_dir.map_or_else(|| "null".into(), text),
            if elevate { "asked" } else { "not needed" }
        ));
        let command: Vec<String> = if elevate {
            let mut c: Vec<String> =
                ["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand"].map(String::from).to_vec();
            c.push(encoded_command(&ps));
            c
        } else {
            vec!["cmd.exe".into(), "/d".into(), "/c".into(), text(&script)]
        };
        let mut starter = match self.system.spawn(&command) {
            Ok(starter) => starter,
            Err(e) => {
                self.log(&format!("Couldn't start the update script ({e}) - opening the installer"));
                self.system.spawn(&[text(installer)])?;
                return Ok(());
            }
        };
        // close only once the script runs: the player has up to 2 minutes to answer the permission prompt
        let until = Instant::now() + Duration::from_millis(((if elevate { 120_000 } else { 20_000 }) as f64 * self.pause_scale) as u64);
        while Instant::now() < until && !started.exists() {
            if elevate && starter.exit_code().is_some_and(|c| c != 0) {
                break; // the permission prompt was declined
            }
            std::thread::sleep(Duration::from_millis(250.min((250.0 * self.pause_scale) as u64).max(1)));
        }
        if !started.exists() {
            self.log("The update script didn't start (permission prompt declined?) - opening the installer");
            self.system.spawn(&[text(installer)])?;
            return Ok(());
        }
        self.log("Update script is running");
        Ok(())
    }

    /// Installed by Velo-Client-Setup (Inno Setup): its uninstaller sits next to the launcher.
    pub fn inno_install(&self) -> bool {
        self.install.as_ref().is_some_and(|i| i.exe.with_file_name("unins000.exe").exists())
    }

    /// "Repair Velo": drops downloaded mod jars, every idle profile's Velo jar and Fabric's cache, fetches the
    /// current builds again and, with `launcher_too`, reinstalls the launcher. True: the launcher should close.
    pub fn repair(&self, launcher_too: bool, status: Status, progress: Progress) -> Result<bool> {
        self.log(&format!("Repair started (launcher too: {launcher_too}, version {})", self.env.app_version));
        status("Clearing downloaded mod builds...");
        let jars = self.game_jars_dir();
        if jars.is_dir() {
            let _jars = crate::game_jars::lock();
            for entry in std::fs::read_dir(&jars)? {
                std::fs::remove_file(entry?.path())?;
            }
        }
        let mut profiles = 0;
        let mut skipped = 0;
        for instance in velo_core::store::load_instances(&velo_core::paths::Layout::new(&self.env.root)) {
            let Some(id) = instance.id.as_deref() else {
                continue;
            };
            let name = instance.name.as_deref().unwrap_or("null");
            if crate::running::count_running(id) > 0 {
                skipped += 1;
                self.log(&format!("Repair: {name} is running - left alone"));
                continue;
            }
            crate::instant_play::release(id); // a hidden waiting game holds its jars
            status(&format!("Repairing {name}..."));
            for entry in std::fs::read_dir(self.env.mods_dir(id)).into_iter().flatten().flatten() {
                let file = entry.file_name().to_string_lossy().into_owned();
                if file.starts_with("velo-client-") && file.ends_with(".jar") {
                    if let Err(e) = std::fs::remove_file(entry.path()) {
                        self.log(&format!("Repair: couldn't remove {}: {e}", entry.path().display()));
                    }
                }
            }
            let fabric = self.env.instance_dir(id).join(".fabric");
            if fabric.is_dir() {
                if let Err(e) = std::fs::remove_dir_all(&fabric) {
                    self.log(&format!("Repair: couldn't clear {}: {e}", fabric.display()));
                }
            }
            profiles += 1;
        }
        self.log(&format!("Repair: {profiles} profiles reset, {skipped} running ones skipped"));
        status("Fetching the current mod builds...");
        let mut release = None;
        let fetched = self.check().and_then(|found| {
            release = Some(found.clone());
            if !found.mod_assets.is_empty() {
                self.install_mod_updates(&found, status, progress)?;
            }
            Ok(())
        });
        if let Err(e) = fetched {
            self.log(&format!("Repair: release check failed (the mod built into this launcher is used): {e}"));
        }
        // a launcher without bundled jars: the versions the profiles use come back now, the rest when they're played
        let mut used: Vec<String> = Vec::new();
        for instance in velo_core::store::load_instances(&velo_core::paths::Layout::new(&self.env.root)) {
            if let Some(mc) = instance.mc_version.filter(|mc| !used.contains(mc)) {
                used.push(mc);
            }
        }
        for mc in used {
            let Ok(version) = version::GameVersion::by_id(&mc) else { continue };
            if velo_core::mods::needs_download(&self.env, version.id) {
                status(&format!("Downloading Velo Client for Minecraft {mc}..."));
                if let Err(e) = crate::game_jars::ensure(self, &version, &|_| {}, progress) {
                    self.log(&format!("Repair: Velo jar for {mc} not downloaded (Play tries again): {e:#}"));
                }
            }
        }
        // the Tester stops here: what follows installs the release launcher, which is the other app
        if !launcher_too || !self.packaged() || self.env.dev {
            status(&format!(
                "Repaired {profiles} profile{}{}. The next game launch installs Velo fresh.",
                if profiles == 1 { "" } else { "s" },
                if skipped > 0 { format!(" ({skipped} running - close them and repair again)") } else { String::new() }
            ));
            return Ok(false);
        }
        if let Some(release) = release.filter(|r| r.launcher_newer && r.installer.is_some()) {
            // a newer launcher is out anyway: installing that repairs it too
            return self.run_installer(&release, status, progress);
        }
        let Some(installer) = self.installer_for_version(&self.env.app_version)? else {
            status(&format!(
                "Mods repaired. No launcher installer for this system in release {} - get it from velo-client.com.",
                self.env.app_version
            ));
            return Ok(false);
        };
        let file = self.updates_dir().join(&installer.name);
        status("Downloading the launcher again");
        let tmp = self.updates_dir().join(format!("{}.part", installer.name));
        std::fs::create_dir_all(self.updates_dir())?;
        self.download(&installer, &tmp, progress)?;
        std::fs::rename(&tmp, &file)?;
        let path = file.display().to_string();
        if self.os.is_windows() {
            status("Reinstalling - Windows may ask once for permission");
            self.repair_mode.store(true, Ordering::SeqCst);
            let started = self.start_windows_install(&file);
            self.repair_mode.store(false, Ordering::SeqCst);
            started?;
            return Ok(true);
        }
        if self.os.is_mac() {
            self.system.spawn(&["open".into(), path])?;
            return Ok(true);
        }
        if self.system.on_path("pkexec") && self.system.on_path("apt") {
            let mut command: Vec<String> = ["pkexec", "apt", "install", "-y", "--reinstall"].map(String::from).to_vec();
            command.push(path);
            let (code, output) = self.system.run(&command)?;
            self.log(&format!("Repair reinstall exited with {code}: {}", last_line(&output)));
            if code != 0 {
                bail!("The launcher couldn't be reinstalled (was the password prompt cancelled?)");
            }
            self.relaunch();
            return Ok(true);
        }
        self.system.spawn(&["xdg-open".into(), path])?;
        Ok(true)
    }

    /// This system's installer in the release tagged `v<version>`.
    pub fn installer_for_version(&self, version: &str) -> Result<Option<Asset>> {
        let url = format!("{}{version}", self.urls.release_by_tag);
        let mut release: Option<Value> = None;
        let answer = self.http.get(&url, &self.api_headers(), Duration::from_secs(15)).and_then(|response| {
            let code = response.status;
            Ok((code, response.text()?))
        });
        match answer {
            Ok((200, body)) => release = Some(serde_json::from_str(&body)?),
            Ok((code, _)) => self.log(&format!("Repair: GitHub answered {code} for v{version}")),
            Err(e) => self.log(&format!("Repair: GitHub unreachable ({e})")),
        }
        if release.is_none() {
            let list: Value = serde_json::from_str(&self.mirror_releases()?)?;
            let wanted = format!("v{version}");
            release = list.as_array().into_iter().flatten().rfind(|r| text(r, "tag_name") == Some(&wanted)).cloned();
            if release.is_none() {
                self.log(&format!("Repair: release v{version} not found"));
                return Ok(None);
            }
        }
        for a in release.iter().flat_map(|r| r.get("assets").and_then(Value::as_array)).flatten() {
            if text(a, "name").is_some_and(|n| self.installer_fits(n)) {
                return Ok(Some(asset_of(a, false)?));
            }
        }
        Ok(None)
    }

    pub(crate) fn passive_failed_file(&self) -> PathBuf {
        self.updates_dir().join("quiet-install-failed.txt")
    }

    fn pending_file(&self) -> PathBuf {
        self.updates_dir().join("pending-update.properties")
    }

    pub(crate) fn mark_pending(&self, version: &str) {
        let mut props = Properties::new();
        props.insert("from".into(), self.env.app_version.clone());
        props.insert("to".into(), version.into());
        props.insert("startedAt".into(), platform::now_millis().to_string());
        if let Err(e) = properties::store(&self.pending_file(), &props, "Launcher update in progress") {
            self.log(&format!("Couldn't write the pending marker: {e}"));
        }
    }

    fn clear_pending(&self) {
        let _ = std::fs::remove_file(self.pending_file());
    }

    /// Once at launcher start: did an update that was started arrive? A message for the player when it didn't.
    pub fn after_restart(&self) -> Option<String> {
        let pending = self.pending_file();
        if !pending.exists() {
            return None;
        }
        let Ok(props) = properties::load(&pending) else {
            self.clear_pending();
            return None;
        };
        let to = props.get("to").cloned().unwrap_or_default();
        let exit = std::fs::read_to_string(self.updates_dir().join("installer-exit.txt")).ok().map(|s| s.trim().to_string());
        let shown = exit.clone().unwrap_or_else(|| "null".into());
        self.clear_pending();
        if compare(&self.env.app_version, &to).is_ge() {
            self.log(&format!("Update to {to} arrived (installer exit {shown})"));
            for entry in std::fs::read_dir(self.updates_dir()).into_iter().flatten().flatten() {
                let name = entry.file_name().to_string_lossy().into_owned();
                if [".exe", ".deb", ".dmg", ".part"].iter().any(|s| name.ends_with(s)) {
                    let _ = std::fs::remove_file(entry.path());
                }
            }
            return None;
        }
        if self.os.is_windows() {
            let _ = std::fs::write(self.passive_failed_file(), &to); // next try: the normal installer wizard
        }
        let age = platform::now_millis() - props.get("startedAt").and_then(|s| s.parse::<i64>().ok()).unwrap_or(0);
        self.log(&format!(
            "Still on {} after trying to update to {to} (installer exit {shown}, {} s ago)",
            self.env.app_version,
            age / 1000
        ));
        update_reports::send(self, &format!("Update didn't arrive (still {}, installer exit {shown})", self.env.app_version), &to, None);
        let why = match exit.as_deref() {
            None => "the installer didn't finish".to_string(),
            Some("1602") => "the installation was cancelled (or Windows' permission prompt was declined)".into(),
            Some("1618") => "another installation was running at the same time".into(),
            Some("0") => "the installer finished but the old version is still here".into(),
            Some(code) => format!("the installer stopped with code {code}"),
        };
        Some(format!(
            "The update to {to} didn't install - {why}. Try again from the bell (this time with the normal installer); the details are in {}.",
            self.log_file().display()
        ))
    }

    /// Starts the installed launcher again once this one has exited; the caller then quits.
    pub fn relaunch(&self) {
        if self.relaunched.load(Ordering::SeqCst) {
            return; // already queued
        }
        let Some(app) = self.install.as_ref().map(|i| i.exe.clone()).filter(|a| a.exists()) else {
            let path = self.install.as_ref().map_or_else(|| "null".into(), |i| i.exe.display().to_string());
            self.log(&format!("[restart] no installed launcher to restart (jpackage.app-path {path})"));
            log::warn(format!("No installed launcher to restart (jpackage.app-path {path})"), None);
            return;
        };
        self.relaunched.store(true, Ordering::SeqCst);
        // the new launcher gets this one's pid and waits until it is gone before it takes the single-instance lock
        let pid = std::process::id();
        let app = app.display().to_string();
        let mut command: Vec<String> = Vec::new();
        if self.os.is_windows() {
            command.extend(["cmd.exe", "/d", "/c"].map(String::from));
            command.push(format!("ping -n 2 127.0.0.1 >nul & start \"\" \"{app}\" --after-update {pid}"));
        } else {
            if self.system.on_path("setsid") {
                command.push("setsid".into());
            }
            command.extend(["sh", "-c", "sleep 1; exec \"$0\" --after-update \"$1\" >/dev/null 2>&1"].map(String::from));
            command.push(app);
            command.push(pid.to_string());
        }
        self.log(&format!("[restart] {}", command.join(" ")));
        match self.system.spawn(&command) {
            Ok(_) => self.log(&format!("[restart] started the new launcher process - this one (pid {pid}) closes now")),
            Err(e) => {
                self.log(&format!("[restart] couldn't start the launcher again: {e}"));
                log::warn("Couldn't restart the launcher after updating", Some(&e));
            }
        }
    }

    /// Whether [`Updater::relaunch`] has already queued the new process.
    pub fn relaunch_queued(&self) -> bool {
        self.relaunched.load(Ordering::SeqCst)
    }

    /// Resumable download, moved into place once complete; a complete target is left alone.
    pub fn download_asset(&self, asset: &Asset, target: &Path, progress: Progress) -> Result<()> {
        if is_complete(target, asset) {
            return Ok(());
        }
        let mut name = target.file_name().unwrap_or_default().to_os_string();
        name.push(".part");
        let part = target.with_file_name(name);
        self.download(asset, &part, progress)?;
        std::fs::rename(&part, target)?;
        Ok(())
    }

    /// Downloads with resume and retries: the partial file stays between attempts, a connection that delivers
    /// nothing for 30 s is dropped, and the whole file is checked against the release's SHA-256.
    fn download(&self, asset: &Asset, target: &Path, progress: Progress) -> Result<()> {
        let mut last: Option<anyhow::Error> = None;
        let mut restarted_after_bad_hash = false;
        // the Velo server first (about 2x GitHub's speed), GitHub as the fallback; same bytes on both, so a
        // partial file resumes on the other one. A busy/missing answer from ours switches at once
        let on_mirror = asset.url.starts_with(&self.urls.mirror);
        let ours = if on_mirror { Some(asset.url.clone()) } else { self.mirror_url(&asset.url) };
        let github = match asset.url.strip_prefix(&self.urls.mirror) {
            Some(rest) => format!("{}{rest}", self.urls.github_downloads),
            None => asset.url.clone(),
        };
        let mut ours_down = ours.is_none();
        let mut attempt = 1;
        while attempt <= ATTEMPTS {
            let use_ours = !ours_down && attempt <= 2;
            let url = match &ours {
                Some(ours) if use_ours => ours.clone(),
                _ => github.clone(),
            };
            if !use_ours && ours.is_some() && (attempt == 3 || ours_down) {
                self.log(&format!("Velo server download of {} didn't work - switching to GitHub", asset.name));
            }
            let result = match self.download_once(asset, &url, target, progress, attempt) {
                Err(e) => match e.downcast_ref::<Busy>() {
                    Some(busy) => {
                        ours_down = true;
                        self.log(&format!("Velo server answered {} for {} - GitHub instead", busy.0, asset.name));
                        continue; // not a real failed attempt
                    }
                    None => Err(e),
                },
                ok => ok,
            };
            let result = result.and_then(|()| {
                let Some(want) = &asset.sha256 else {
                    return Ok(true);
                };
                let actual = sha256_of(target)?;
                if want.eq_ignore_ascii_case(&actual) {
                    return Ok(true);
                }
                self.log(&format!("Checksum mismatch for {} (expected {want}, got {actual})", asset.name));
                let _ = std::fs::remove_file(target);
                if restarted_after_bad_hash {
                    bail!("Download of {} was corrupted twice - check your connection or antivirus", asset.name);
                }
                restarted_after_bad_hash = true;
                Ok(false)
            });
            match result {
                Ok(true) => {
                    self.log(&format!(
                        "Downloaded {} ({} bytes, attempt {attempt})",
                        asset.name,
                        size_of(target).unwrap_or(0)
                    ));
                    return Ok(());
                }
                Ok(false) => {}
                Err(e) => {
                    self.log(&format!("Attempt {attempt}/{ATTEMPTS} for {} failed: {e:#}", asset.name));
                    last = Some(e);
                    if attempt < ATTEMPTS {
                        self.pause(15_000.min(1000 << (attempt - 1)));
                    }
                }
            }
            attempt += 1;
        }
        let message = format!(
            "Download of {} failed after {ATTEMPTS} attempts: {}",
            asset.name,
            last.as_ref().map_or_else(|| "unknown error".into(), |e| e.to_string())
        );
        Err(match last {
            Some(cause) => cause.context(message),
            None => anyhow!(message),
        })
    }

    fn download_once(&self, asset: &Asset, url: &str, target: &Path, progress: Progress, attempt: u32) -> Result<()> {
        let mut have = size_of(target).unwrap_or(0);
        if asset.size > 0 && have > asset.size {
            std::fs::remove_file(target)?;
            have = 0;
        }
        if asset.size > 0 && have == asset.size {
            return Ok(()); // complete from an earlier attempt - only the checksum is left
        }
        let mut headers = vec![self.user_agent()];
        if have > 0 {
            headers.push(("Range", format!("bytes={have}-")));
        }
        let mut response = self.http.get(url, &headers, Duration::from_secs(30))?;
        let code = response.status;
        let append = code == 206 && have > 0;
        if code != 200 && code != 206 {
            if url.starts_with(&self.urls.mirror) && matches!(code, 404 | 429 | 503) {
                return Err(Busy(code).into());
            }
            bail!("server answered {code}");
        }
        if !append {
            have = 0;
        }
        let total = if asset.size > 0 {
            asset.size
        } else {
            response.header("content-length").and_then(|v| v.parse().ok()).unwrap_or(-1) + if append { have } else { 0 }
        };
        let resume = if append { format!(", resuming at {have}") } else { String::new() };
        self.log(&format!("Attempt {attempt}: {} HTTP {code}{resume}, total {total}", asset.name));
        let mut out = std::fs::OpenOptions::new().create(true).write(true).append(append).truncate(!append).open(target)?;
        let started = Instant::now();
        let start_bytes = have;
        let mut done = have;
        let mut last_report = 0;
        let mut buffer = vec![0u8; 64 * 1024];
        loop {
            let read = match response.body.read(&mut buffer) {
                Ok(0) => break,
                Ok(n) => n,
                Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
                Err(e) if e.kind() == io::ErrorKind::TimedOut => {
                    return Err(anyhow::Error::new(e).context(format!("no data for 30 s (at {done} bytes)")));
                }
                Err(e) => return Err(e.into()),
            };
            out.write_all(&buffer[..read])?;
            done += read as i64;
            if done - last_report > 256 * 1024 || done == total {
                last_report = done;
                let seconds = started.elapsed().as_secs_f64();
                progress(&Transfer {
                    file: asset.name.clone(),
                    done,
                    total,
                    bytes_per_second: if seconds > 0.2 { (done - start_bytes) as f64 / seconds } else { 0.0 },
                    attempt,
                });
            }
        }
        if total > 0 && done < total {
            bail!("connection ended at {done} of {total} bytes");
        }
        Ok(())
    }

    /// update.log in the updates folder (kept across the installer run and restarts).
    pub fn log_file(&self) -> PathBuf {
        self.updates_dir().join("update.log")
    }

    pub fn log(&self, message: &str) {
        write_update_log(&self.updates_dir(), message);
    }

    /// Asks the Velo server whether an update is required; no answer = nothing required.
    pub fn policy(&self) -> Policy {
        let answer = (|| -> Result<Option<Policy>> {
            let base = self.server.base_url().context("the Velo Network is off")?;
            let response = self.http.get(&format!("{base}/v1/update-policy"), &[self.user_agent()], Duration::from_secs(8))?;
            if response.status != 200 {
                return Ok(None);
            }
            let json: Value = serde_json::from_str(&response.text()?)?;
            let field = |k: &str| text(&json, k).map(str::to_string);
            let policy = Policy { minimum: field("minimum"), message: field("message"), engine: field("engine"), tester_engine: field("testerEngine") };
            // the engine switch: cached for the next start, which has to decide before any network
            let ours = if self.env.dev { &policy.tester_engine } else { &policy.engine };
            if let Some(engine) = ours.as_deref().and_then(crate::engine::parse) {
                crate::engine::remember_policy(&self.env.app_dir(), engine);
            }
            Ok(Some(policy))
        })();
        match answer {
            Ok(policy) => policy.unwrap_or_default(),
            Err(e) => {
                log::info(format!("Update policy check failed: {e}"));
                Policy::default()
            }
        }
    }
}

/// `UpdateService.log`: update.log (one rotation at 512 KB) plus the launcher log.
pub(crate) fn write_update_log(updates: &Path, message: &str) {
    static LOCK: Mutex<()> = Mutex::new(());
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    log::info(format!("Updater: {message}"));
    // the launcher log still has it when this fails
    let _ = (|| -> io::Result<()> {
        std::fs::create_dir_all(updates)?;
        let file = updates.join("update.log");
        if std::fs::metadata(&file).is_ok_and(|m| m.len() > 512 * 1024) {
            std::fs::rename(&file, updates.join("update.log.1"))?;
        }
        let eol = if cfg!(windows) { "\r\n" } else { "\n" };
        let line = format!("[{}] {message}{eol}", LocalTime::now().iso_seconds());
        std::fs::OpenOptions::new().create(true).append(true).open(file)?.write_all(line.as_bytes())
    })();
}

/// Whether this user may write into `dir` (a per-user install).
fn writable(dir: &Path) -> bool {
    let probe = dir.join(format!(".velo-write-test{}.tmp", std::process::id()));
    let ok = std::fs::OpenOptions::new().write(true).create_new(true).open(&probe).is_ok();
    if ok {
        let _ = std::fs::remove_file(probe);
    }
    ok
}
