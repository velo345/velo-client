//! `data/VeloPaths` and `instance/InstancePaths`.

use std::path::PathBuf;

fn home() -> PathBuf {
    let var = if cfg!(windows) { "USERPROFILE" } else { "HOME" };
    PathBuf::from(std::env::var_os(var).unwrap_or_default())
}

/// `~/.velo-client` (`%APPDATA%\VeloClient` on Windows); the tester build keeps its own.
pub fn root(dev: bool) -> PathBuf {
    if cfg!(windows) {
        let base = std::env::var_os("APPDATA").map(PathBuf::from).unwrap_or_else(home);
        base.join(if dev { "VeloClientDev" } else { "VeloClient" })
    } else {
        home().join(if dev { ".velo-client-dev" } else { ".velo-client" })
    }
}

#[derive(Clone, Debug)]
pub struct Layout {
    pub root: PathBuf,
}

impl Layout {
    pub fn new(root: impl Into<PathBuf>) -> Self {
        Self { root: root.into() }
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

    pub fn instance_metadata(&self, id: &str) -> PathBuf {
        self.instance_dir(id).join("instance.json")
    }
}
