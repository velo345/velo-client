//! `data/VeloPaths` and `instance/InstancePaths`.

use crate::os::Os;
use std::path::PathBuf;

fn home() -> PathBuf {
    PathBuf::from(std::env::var_os(Os::current().home_variable()).unwrap_or_default())
}

/// `~/.velo-client` (`%APPDATA%\VeloClient` on Windows); the tester build keeps its own.
pub fn root(dev: bool) -> PathBuf {
    root_for(Os::current(), std::env::var_os("APPDATA").map(PathBuf::from), home(), dev)
}

/// `VeloPaths.resolveRoot` for any system: Windows keeps it in the roaming app data (the profile folder when that
/// is unset), macOS and Linux in a dot folder of the home folder.
pub fn root_for(os: Os, app_data: Option<PathBuf>, home: PathBuf, dev: bool) -> PathBuf {
    if os.is_windows() {
        app_data.unwrap_or(home).join(if dev { "VeloClientDev" } else { "VeloClient" })
    } else {
        home.join(if dev { ".velo-client-dev" } else { ".velo-client" })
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_data_folder_per_system() {
        let home = PathBuf::from("/Users/a");
        let data = Some(PathBuf::from("C:\\Users\\a\\AppData\\Roaming"));
        assert_eq!(root_for(Os::Windows, data.clone(), home.clone(), false), PathBuf::from("C:\\Users\\a\\AppData\\Roaming").join("VeloClient"));
        assert_eq!(root_for(Os::Windows, data, home.clone(), true).file_name().unwrap(), "VeloClientDev");
        // APPDATA missing: the profile folder, as Java does
        assert_eq!(root_for(Os::Windows, None, home.clone(), false), home.join("VeloClient"));
        assert_eq!(root_for(Os::Mac { arm: true }, None, home.clone(), false), home.join(".velo-client"));
        assert_eq!(root_for(Os::Linux { arm: false }, None, home.clone(), true), home.join(".velo-client-dev"));
    }
}
