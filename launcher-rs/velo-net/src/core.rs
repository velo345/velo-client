//! What the Java classes reach through statics: folders, dev switches (`-Dvelo.*`), the UI thread, the current
//! account's files (`data/VeloPaths`) and the Velo server address and session.

use crate::json;
use serde_json::Value;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, RwLock};
use velo_core::env::EnvRef;
use velo_core::instance::Instance;
use velo_core::log;

pub const DEFAULT_SERVER_URL: &str = "https://api.velo-client.com";
/// The official server's old address - a saved `network.json` still naming it follows the move.
const LEGACY_SERVER_URLS: [&str; 2] = ["https://client.asteriasmp.net", "http://client.asteriasmp.net"];

/// The `-Dvelo.*` system properties these classes read.
#[derive(Clone, Debug, Default)]
pub struct Props {
    pub server_url: Option<String>,
    pub launcher_tour: bool,
    pub tour_real_news: bool,
    pub tour_sale: bool,
    pub tour_not_owner: bool,
    pub tour_skin: Option<PathBuf>,
    pub tour_skin_slim: bool,
    pub advent_day: Option<String>,
    pub admin_token: Option<String>,
    pub arcade_relay: Option<String>,
    pub arcade_relay_port: Option<u16>,
}

impl Props {
    /// From the launcher's own command line (`-Dkey=value`).
    pub fn from_args<I: IntoIterator<Item = String>>(args: I) -> Props {
        let mut p = Props::default();
        for arg in args {
            let Some(define) = arg.strip_prefix("-D") else { continue };
            let (key, value) = define.split_once('=').unwrap_or((define, ""));
            let flag = value.eq_ignore_ascii_case("true");
            match key {
                "velo.serverUrl" => p.server_url = Some(value.into()),
                "velo.launcherTour" => p.launcher_tour = true,
                "velo.tourRealNews" => p.tour_real_news = flag,
                "velo.tourSale" => p.tour_sale = flag,
                "velo.tourNotOwner" => p.tour_not_owner = flag,
                "velo.tourSkin" => p.tour_skin = Some(value.into()),
                "velo.tourSkinSlim" => p.tour_skin_slim = flag,
                "velo.adventDay" => p.advent_day = Some(value.into()),
                "velo.adminToken" => p.admin_token = Some(value.into()),
                "velo.arcadeRelay" => p.arcade_relay = Some(value.into()),
                "velo.arcadeRelayPort" => p.arcade_relay_port = value.parse().ok(),
                _ => {}
            }
        }
        p
    }
}

/// A wing pair as the owner tour's sample data needs it (`data/WingsCatalog`).
#[derive(Clone, Debug)]
pub struct TourWing {
    pub item_id: String,
    pub name: String,
    pub price: i64,
    pub accent: String,
}

/// What this crate needs from the rest of the launcher. Everything without a default must be provided.
pub trait Hooks: Send + Sync + 'static {
    /// `Platform.runLater`: run `job` on the UI thread, in the order given.
    fn run_later(&self, job: Box<dyn FnOnce() + Send>);

    /// `InstanceStore.createNew(name, mcVersion, InstanceIcon.builtin(BuiltinIcons.DEFAULT))` followed by
    /// `InstanceStore.skipGuide` is the caller's job: this only creates.
    fn create_instance(&self, name: &str, mc_version: &str) -> std::io::Result<Instance>;

    /// `InstanceStore.skipGuide`.
    fn skip_guide(&self, instance_id: &str);

    /// `InstanceStore.delete` (which releases a waiting Instant Play game first).
    fn delete_instance(&self, instance: &Instance);

    /// `InstantPlay.release`: the profile's files are about to change.
    fn release_instant_play(&self, instance_id: &str);

    /// `VeloPaths.setAccount` for the other data stores (this crate keeps its own copy for its own files).
    fn account_changed(&self, _uuid: Option<&str>) {}

    /// `Connectivity` / log lines are written by this crate; nothing else needed here.
    /// `data/OgBadgeSetting.setEligible`; returns `thanked()`. The default writes `config/og-badge.json` itself.
    fn og_badge_eligible(&self, config_dir: &std::path::Path, eligible: bool) -> bool {
        crate::social::og_badge::set_eligible(config_dir, eligible)
    }

    /// `data/WingsCatalog` collections and wings, only for the screenshot tour's sample owner data.
    fn tour_wings(&self) -> (Vec<Value>, Vec<TourWing>) {
        (Vec::new(), Vec::new())
    }
}

pub struct Core {
    pub env: EnvRef,
    pub props: Props,
    pub hooks: Arc<dyn Hooks>,
    /// `LauncherSocial`'s server session; every Velo API sends it.
    token: RwLock<Option<String>>,
    account: Mutex<Option<String>>,
}

impl Core {
    pub fn new(env: EnvRef, props: Props, hooks: Arc<dyn Hooks>) -> Arc<Core> {
        // Java's default User-Agent names the runtime it runs on.
        if let Some(version) = java_version(&env.java_home) {
            crate::http::set_java_version(&version);
        }
        Arc::new(Core { env, props, hooks, token: RwLock::new(None), account: Mutex::new(None) })
    }

    pub fn run_later(&self, job: impl FnOnce() + Send + 'static) {
        self.hooks.run_later(Box::new(job));
    }

    pub fn session_token(&self) -> Option<String> {
        self.token.read().unwrap_or_else(|e| e.into_inner()).clone()
    }

    pub(crate) fn set_session_token(&self, token: Option<String>) {
        *self.token.write().unwrap_or_else(|e| e.into_inner()) = token;
    }

    /// `LauncherSocial.baseUrl`; None when the server is turned off in `network.json`.
    pub fn base_url(&self) -> Option<String> {
        if let Some(o) = self.props.server_url.as_deref().filter(|o| !o.trim().is_empty()) {
            return Some(o.trim_end_matches('/').to_string());
        }
        let config = self.env.config().join("network.json");
        let configured = std::fs::read_to_string(config)
            .ok()
            .and_then(|text| serde_json::from_str::<Value>(&text).ok())
            .and_then(|v| v.get("serverUrl").filter(|u| !u.is_null()).and_then(json::as_string));
        if let Some(url) = configured {
            let url = url.trim_matches(|c: char| c <= ' ');
            if url.is_empty() {
                return None;
            }
            let url = url.strip_suffix('/').unwrap_or(url);
            if !LEGACY_SERVER_URLS.contains(&url) {
                return Some(url.to_string());
            }
        }
        Some(DEFAULT_SERVER_URL.to_string())
    }

    /// `VeloPaths.setAccount` (dashless, lower case).
    pub fn set_account(&self, uuid: Option<&str>) {
        let account = uuid.filter(|u| !u.trim().is_empty()).map(|u| u.replace('-', "").to_lowercase());
        *self.account.lock().unwrap_or_else(|e| e.into_inner()) = account.clone();
        self.hooks.account_changed(account.as_deref());
    }

    pub fn account(&self) -> Option<String> {
        self.account.lock().unwrap_or_else(|e| e.into_inner()).clone()
    }

    /// `VeloPaths.accountConfig`, with the one-time hand-over of the old global file.
    pub fn account_config(&self, file_name: &str) -> PathBuf {
        let config = self.env.config();
        let Some(uuid) = self.account() else { return config.join(file_name) };
        let dir = config.join("accounts").join(&uuid);
        let file = dir.join(file_name);
        let legacy = config.join(file_name);
        if !dir.is_dir() {
            let _ = std::fs::create_dir_all(&dir);
        }
        if !file.exists() && legacy.exists() {
            let owner = config.join("accounts").join("legacy-owner.txt");
            let handed = (|| -> std::io::Result<()> {
                if !owner.exists() {
                    std::fs::write(&owner, &uuid)?;
                }
                if std::fs::read_to_string(&owner)?.trim() == uuid {
                    std::fs::copy(&legacy, &file)?;
                }
                Ok(())
            })();
            if let Err(e) = handed {
                log::info(format!("Account file {file_name}: {e}"));
            }
        }
        file
    }

    /// `VeloPaths.ensureDirectories`.
    pub fn ensure_directories(&self) -> std::io::Result<()> {
        for dir in ["", "config", "profiles", "capes", "logs"] {
            std::fs::create_dir_all(self.env.root.join(dir))?;
        }
        Ok(())
    }
}

fn java_version(java_home: &std::path::Path) -> Option<String> {
    let release = std::fs::read_to_string(java_home.join("release")).ok()?;
    let line = release.lines().find(|l| l.starts_with("JAVA_VERSION="))?;
    line.split('"').nth(1).map(str::to_string)
}
