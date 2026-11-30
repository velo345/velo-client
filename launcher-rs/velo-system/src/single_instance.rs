//! `SingleInstance`: a lock file and a loopback port; a second start asks the first to come to the front.
//! The lock is the same kind Java's `FileChannel.tryLock` takes, so a Java and a Rust launcher see each other.

use std::fs::File;
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::Path;
use std::sync::{Arc, Mutex};

type OnActivate = Arc<dyn Fn() + Send + Sync>;
type OnLaunch = Arc<dyn Fn(String) + Send + Sync>;

#[derive(Default)]
struct Handlers {
    activate: Option<OnActivate>,
    launch: Option<OnLaunch>,
}

static HANDLERS: Mutex<Handlers> = Mutex::new(Handlers { activate: None, launch: None });

pub fn on_activate(action: impl Fn() + Send + Sync + 'static) {
    HANDLERS.lock().unwrap_or_else(|e| e.into_inner()).activate = Some(Arc::new(action));
}

pub fn on_launch(action: impl Fn(String) + Send + Sync + 'static) {
    HANDLERS.lock().unwrap_or_else(|e| e.into_inner()).launch = Some(Arc::new(action));
}

/// Held for as long as the launcher runs; dropping it releases the lock.
pub struct Guard {
    _lock: Option<File>,
}

#[cfg(unix)]
fn try_lock(file: &File) -> std::io::Result<bool> {
    use std::os::fd::AsRawFd;
    // a POSIX record lock over the whole file, as Java's (flock() would not see it)
    // SAFETY: flock is plain data; fcntl only reads it
    let result = unsafe {
        let mut lock: libc::flock = std::mem::zeroed();
        lock.l_type = libc::F_WRLCK as libc::c_short;
        lock.l_whence = libc::SEEK_SET as libc::c_short;
        libc::fcntl(file.as_raw_fd(), libc::F_SETLK, &lock)
    };
    if result == 0 {
        return Ok(true);
    }
    let error = std::io::Error::last_os_error();
    match error.raw_os_error() {
        Some(libc::EAGAIN) | Some(libc::EACCES) => Ok(false),
        _ => Err(error),
    }
}

#[cfg(not(unix))]
fn try_lock(file: &File) -> std::io::Result<bool> {
    try_lock_whole_file(file)
}

/// LockFileEx, as Java uses on Windows.
#[cfg_attr(unix, allow(dead_code))]
fn try_lock_whole_file(file: &File) -> std::io::Result<bool> {
    fs4::fs_std::FileExt::try_lock_exclusive(file)
}

/// `root` is the launcher's data folder. Some: this is the only launcher. None: another one is running and has
/// been told `message` ("show", or "launch <profile id or name>\t<flags>").
pub fn acquire(root: &Path, message: &str) -> Option<Guard> {
    let port_file = root.join("launcher.port");
    let attempt = (|| -> std::io::Result<Option<Guard>> {
        for dir in ["", "config", "profiles", "capes", "logs"] {
            std::fs::create_dir_all(root.join(dir))?;
        }
        let lock = std::fs::OpenOptions::new().read(true).write(true).create(true).truncate(false).open(root.join("launcher.lock"))?;
        if !try_lock(&lock)? {
            // it'll still be running; just don't start a second one if it can't be reached
            let _ = (|| -> Option<()> {
                let port: u16 = std::fs::read_to_string(&port_file).ok()?.trim().parse().ok()?;
                TcpStream::connect(("127.0.0.1", port)).ok()?.write_all(format!("{message}\n").as_bytes()).ok()
            })();
            return Ok(None);
        }
        let server = TcpListener::bind(("127.0.0.1", 0))?;
        std::fs::write(&port_file, server.local_addr()?.port().to_string())?;
        std::thread::Builder::new().name("velo-single-instance".into()).spawn(move || listen(server))?;
        Ok(Some(Guard { _lock: Some(lock) }))
    })();
    // locking unsupported here: better to run than to refuse to start
    attempt.unwrap_or(Some(Guard { _lock: None }))
}

fn listen(server: TcpListener) {
    for socket in server.incoming() {
        let Ok(mut socket) = socket else {
            return;
        };
        let mut buffer = [0u8; 512];
        let Ok(read) = socket.read(&mut buffer) else {
            return;
        };
        let line = if read > 0 { String::from_utf8_lossy(&buffer[..read]).trim().to_string() } else { "show".into() };
        let (activate, launch) = {
            let handlers = HANDLERS.lock().unwrap_or_else(|e| e.into_inner());
            (handlers.activate.clone(), handlers.launch.clone())
        };
        match line.strip_prefix("launch ") {
            Some(request) => {
                if let Some(launch) = launch {
                    launch(request.trim().to_string());
                }
            }
            None => {
                if let Some(activate) = activate {
                    activate();
                }
            }
        }
    }
}
