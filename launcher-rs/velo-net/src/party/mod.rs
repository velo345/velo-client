//! `party/`: the non-UI parts of parties and the two "relaunch" notes the game leaves behind.

pub mod controller;
pub mod lookup;
pub mod mod_fix;
pub mod mod_sync;
pub mod world;

pub use controller::{PartyAction, PartyController};
pub use mod_fix::ModFixRelaunch;
pub use lookup::ModrinthHttp;
pub use mod_sync::{Applied, ModLookup, PartyModSync};
pub use world::WorldRelaunch;

use std::path::{Component, Path, PathBuf};

/// `toAbsolutePath().normalize()`.
fn normalize(path: &Path) -> PathBuf {
    let absolute = std::path::absolute(path).unwrap_or_else(|_| path.to_path_buf());
    let mut out = PathBuf::new();
    for part in absolute.components() {
        match part {
            Component::CurDir => {}
            Component::ParentDir => {
                out.pop();
            }
            other => out.push(other.as_os_str()),
        }
    }
    out
}

/// `ProcessHandle.of(pid).isAlive`.
fn pid_alive(pid: i64) -> bool {
    let Ok(pid) = u32::try_from(pid) else { return false };
    let pid = sysinfo::Pid::from_u32(pid);
    let mut system = sysinfo::System::new();
    system.refresh_processes(sysinfo::ProcessesToUpdate::Some(&[pid]), true);
    system.process(pid).is_some_and(|p| !matches!(p.status(), sysinfo::ProcessStatus::Zombie | sysinfo::ProcessStatus::Dead))
}
