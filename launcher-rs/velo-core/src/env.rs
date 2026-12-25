//! What the Java launcher gets from its JVM and its jar: version, dev flag, data folders, bundled files.

use crate::paths;
use std::path::PathBuf;
use std::sync::Arc;

#[derive(Debug)]
pub struct Env {
    /// `AppVersion.VERSION` / `DEV`.
    pub app_version: String,
    pub dev: bool,
    /// `VeloPaths.root()`: profiles, settings and account - the same folder for the release and the Tester launcher.
    pub root: PathBuf,
    /// `VeloPaths.sharedRoot()`: downloaded game files, shared with the release launcher even in a dev build.
    pub shared_root: PathBuf,
    /// Folder holding what the Java launcher carries inside its jar (`gamejars/`, `modconfig/`).
    pub resources: PathBuf,
    /// The Java the launcher ships with (the Java launcher's own `java.home`).
    pub java_home: PathBuf,
    pub java_feature: u32,
}

pub type EnvRef = Arc<Env>;

impl Env {
    pub fn new(app_version: String, dev: bool, resources: PathBuf, java_home: PathBuf) -> Env {
        let java_version = java_version(&java_home);
        if let Some(version) = &java_version {
            crate::download::set_java_version(version);
        }
        let java_feature = java_version.as_deref().and_then(feature_of).unwrap_or(0);
        Env {
            app_version,
            dev,
            root: paths::root(false),
            shared_root: paths::root(false),
            resources,
            java_home,
            java_feature,
        }
    }

    /// What belongs to this launcher alone, because the release and the Tester are two apps installed side by side:
    /// its updates, single-instance lock, engine choice and logs. The release keeps them in the data folder itself,
    /// the Tester in its own folder (where installed Testers already look for their updates).
    pub fn app_dir(&self) -> PathBuf {
        if self.dev && self.root == paths::root(false) {
            paths::root(true)
        } else {
            self.root.clone()
        }
    }

    pub fn config(&self) -> PathBuf {
        self.root.join("config")
    }

    pub fn instances(&self) -> PathBuf {
        self.root.join("instances")
    }

    pub fn instance_dir(&self, id: &str) -> PathBuf {
        self.instances().join(id)
    }

    pub fn mods_dir(&self, id: &str) -> PathBuf {
        self.instance_dir(id).join("mods")
    }

    pub fn logs_dir(&self, id: &str) -> PathBuf {
        self.instance_dir(id).join("logs")
    }

    /// `InstancePaths.ensureDirectories`.
    pub fn ensure_instance_dirs(&self, id: &str) -> std::io::Result<()> {
        let dir = self.instance_dir(id);
        for sub in ["mods", "resourcepacks", "shaderpacks", "schematics", "config/worldedit/schematics", "logs"] {
            std::fs::create_dir_all(dir.join(sub))?;
        }
        Ok(())
    }

    pub fn game_data(&self) -> PathBuf {
        self.shared_root.join("gamedata")
    }

    pub fn libraries(&self) -> PathBuf {
        self.game_data().join("libraries")
    }

    pub fn assets_root(&self) -> PathBuf {
        self.game_data().join("assets")
    }

    pub fn client_jar(&self, mc: &str) -> PathBuf {
        self.game_data().join("versions").join(mc).join("client.jar")
    }
}

/// `JAVA_VERSION="25.0.1"` from a JDK's `release` file.
fn java_version(home: &std::path::Path) -> Option<String> {
    let release = std::fs::read_to_string(home.join("release")).ok()?;
    let line = release.lines().find(|l| l.starts_with("JAVA_VERSION="))?;
    Some(line.split('"').nth(1)?.to_string())
}

fn feature_of(version: &str) -> Option<u32> {
    let mut parts = version.split(['.', '-', '+']);
    let first: u32 = parts.next()?.parse().ok()?;
    if first == 1 {
        parts.next()?.parse().ok()
    } else {
        Some(first)
    }
}
