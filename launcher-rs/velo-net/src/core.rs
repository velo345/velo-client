//! What the Java classes reach through statics: folders, dev switches (`-Dvelo.*`), the UI thread, the current
//! account's files (`data/VeloPaths`) and the Velo server address and session.

use std::path::PathBuf;
use std::sync::{Arc, RwLock};
use velo_core::env::EnvRef;
use velo_core::services;

pub use velo_core::services::DEFAULT_SERVER_URL;

/// The `-Dvelo.*` system properties these classes read.
#[derive(Clone, Debug, Default)]
pub struct Props {
    pub launcher_tour: bool,
    pub tour_real_news: bool,
    /// Gate only (`-Dvelo.flowRealStore`, gate/flows): the tour's store answers are switched off, buying, referral and advent ask the server.
    pub flow_real_store: bool,
    pub tour_sale: bool,
    pub tour_not_owner: bool,
    pub tour_skin: Option<PathBuf>,
    pub tour_skin_slim: bool,
    /// Dev: more items the tour's made-up wallet owns (`-Dvelo.tourOwned=wear_crown,wear_backpack`).
    pub tour_owned: Vec<String>,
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
                "velo.launcherTour" => p.launcher_tour = true,
                "velo.tourRealNews" => p.tour_real_news = flag,
                "velo.flowRealStore" => p.flow_real_store = true,
                "velo.tourSale" => p.tour_sale = flag,
                "velo.tourNotOwner" => p.tour_not_owner = flag,
                "velo.tourSkin" => p.tour_skin = Some(value.into()),
                "velo.tourSkinSlim" => p.tour_skin_slim = flag,
                "velo.tourOwned" => p.tour_owned = value.split(',').map(|v| v.trim().to_string()).filter(|v| !v.is_empty()).collect(),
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

/// What this crate needs from the app: Java's `Platform.runLater`.
pub trait Hooks: Send + Sync + 'static {
    /// Run `job` on the UI thread, in the order given.
    fn run_later(&self, job: Box<dyn FnOnce() + Send>);
}

pub struct Core {
    pub env: EnvRef,
    pub props: Props,
    pub hooks: Arc<dyn Hooks>,
    /// `LauncherSocial`'s server session; every Velo API sends it.
    token: RwLock<Option<String>>,
}

impl Core {
    pub fn new(env: EnvRef, props: Props, hooks: Arc<dyn Hooks>) -> Arc<Core> {
        // Java's default User-Agent names the runtime it runs on.
        if let Some(version) = java_version(&env.java_home) {
            crate::http::set_java_version(&version);
        }
        Arc::new(Core { env, props, hooks, token: RwLock::new(None) })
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

    /// `LauncherSocial.baseUrl`, by velo-core's rule so every crate talks to the same server: None when turned off in
    /// `network.json`; the dev override is the `VELO_SERVER_URL` variable (Java: `-Dvelo.serverUrl`).
    pub fn base_url(&self) -> Option<String> {
        services::base_url(&self.env)
    }
}

fn java_version(java_home: &std::path::Path) -> Option<String> {
    let release = std::fs::read_to_string(java_home.join("release")).ok()?;
    let line = release.lines().find(|l| l.starts_with("JAVA_VERSION="))?;
    line.split('"').nth(1).map(str::to_string)
}
