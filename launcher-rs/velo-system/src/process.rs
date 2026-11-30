//! `java.lang.Process` for a game: one thread owns the child and reaps it; anyone may wait or signal.

use crate::system::exit_code;
use std::process::Child;
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

pub struct GameProcess {
    pid: u32,
    exit: Mutex<Option<i32>>,
    changed: Condvar,
}

impl GameProcess {
    pub fn adopt(mut child: Child) -> Arc<GameProcess> {
        let process = Arc::new(GameProcess { pid: child.id(), exit: Mutex::new(None), changed: Condvar::new() });
        let shared = process.clone();
        // Child::wait would close the game's stdin; Java keeps that pipe open
        let stdin = child.stdin.take();
        std::thread::Builder::new()
            .name("velo-game-wait".into())
            .spawn(move || {
                wait_without_reaping(shared.pid);
                // the pid stays reserved until here, so a signal sent under this lock can't hit another process
                let mut exit = shared.lock();
                *exit = Some(child.wait().map_or(-1, exit_code));
                drop(stdin);
                shared.changed.notify_all();
            })
            .ok();
        process
    }

    fn lock(&self) -> std::sync::MutexGuard<'_, Option<i32>> {
        self.exit.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub fn pid(&self) -> u32 {
        self.pid
    }

    pub fn is_alive(&self) -> bool {
        self.lock().is_none()
    }

    pub fn exit_code(&self) -> Option<i32> {
        *self.lock()
    }

    /// Java's exit value (128 + signal for a signal).
    pub fn wait(&self) -> i32 {
        let mut exit = self.lock();
        loop {
            if let Some(code) = *exit {
                return code;
            }
            exit = self.changed.wait(exit).unwrap_or_else(|e| e.into_inner());
        }
    }

    pub fn wait_timeout(&self, timeout: Duration) -> Option<i32> {
        let until = Instant::now() + timeout;
        let mut exit = self.lock();
        while exit.is_none() {
            let left = until.saturating_duration_since(Instant::now());
            if left.is_zero() {
                break;
            }
            exit = self.changed.wait_timeout(exit, left).unwrap_or_else(|e| e.into_inner()).0;
        }
        *exit
    }

    /// `Process.destroy`: SIGTERM (Windows has only the hard way).
    pub fn destroy(&self) {
        let exit = self.lock();
        if exit.is_none() {
            signal(self.pid, false);
        }
    }

    /// `Process.destroyForcibly`.
    pub fn destroy_forcibly(&self) {
        let exit = self.lock();
        if exit.is_none() {
            signal(self.pid, true);
        }
    }

    /// Ends every process below this one (a hidden start runs the game inside kwin_wayland / xvfb-run).
    pub fn kill_descendants(&self) {
        if self.is_alive() {
            for pid in descendants(self.pid) {
                signal(pid, true);
            }
        }
    }
}

#[cfg(unix)]
fn wait_without_reaping(pid: u32) {
    loop {
        // SAFETY: siginfo_t is plain data that waitid fills
        let result = unsafe {
            let mut info: libc::siginfo_t = std::mem::zeroed();
            libc::waitid(libc::P_PID, pid as libc::id_t, &mut info, libc::WEXITED | libc::WNOWAIT)
        };
        if result == 0 || std::io::Error::last_os_error().kind() != std::io::ErrorKind::Interrupted {
            return;
        }
    }
}

#[cfg(not(unix))]
fn wait_without_reaping(pid: u32) {
    // the process handle in Child keeps the pid reserved here
    let pid = sysinfo::Pid::from_u32(pid);
    let mut system = sysinfo::System::new();
    loop {
        system.refresh_processes(sysinfo::ProcessesToUpdate::Some(&[pid]), true);
        if system.process(pid).is_none() {
            return;
        }
        std::thread::sleep(Duration::from_millis(200));
    }
}

#[cfg(unix)]
pub(crate) fn signal(pid: u32, force: bool) {
    // SAFETY: plain kill(2)
    unsafe { libc::kill(pid as libc::pid_t, if force { libc::SIGKILL } else { libc::SIGTERM }) };
}

#[cfg(not(unix))]
pub(crate) fn signal(pid: u32, _force: bool) {
    let pid = sysinfo::Pid::from_u32(pid);
    let mut system = sysinfo::System::new();
    system.refresh_processes(sysinfo::ProcessesToUpdate::Some(&[pid]), true);
    if let Some(process) = system.process(pid) {
        process.kill();
    }
}

fn parents() -> Vec<(u32, u32)> {
    #[cfg(target_os = "linux")]
    {
        let mut out = Vec::new();
        for entry in std::fs::read_dir("/proc").into_iter().flatten().flatten() {
            let Some(pid) = entry.file_name().to_str().and_then(|n| n.parse::<u32>().ok()) else {
                continue;
            };
            let stat = std::fs::read_to_string(entry.path().join("stat")).unwrap_or_default();
            // "pid (name) state ppid ..." - the name may hold spaces and brackets
            let ppid = stat.rsplit_once(')').and_then(|(_, rest)| rest.split_whitespace().nth(1)).and_then(|p| p.parse().ok());
            if let Some(ppid) = ppid {
                out.push((pid, ppid));
            }
        }
        out
    }
    #[cfg(not(target_os = "linux"))]
    {
        let mut system = sysinfo::System::new();
        system.refresh_processes(sysinfo::ProcessesToUpdate::All, true);
        system.processes().iter().filter_map(|(pid, p)| Some((pid.as_u32(), p.parent()?.as_u32()))).collect()
    }
}

pub fn descendants(root: u32) -> Vec<u32> {
    let all = parents();
    let mut found = vec![root];
    let mut i = 0;
    while i < found.len() {
        let parent = found[i];
        found.extend(all.iter().filter(|(pid, ppid)| *ppid == parent && *pid != parent).map(|(pid, _)| *pid));
        i += 1;
    }
    found.split_off(1)
}
