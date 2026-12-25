//! `NativeCrashCheck`: a hard crash leaves only a log; the next start finds it and offers to send it.
//!
//! The JVM wrote `hs_err_pid*.log` itself. A native launcher writes its own with [`install_handler`]; it names
//! only the module the fault happened in, which is what the graphics check looks at. Logs left by the old Java
//! launcher are skipped (see [`is_ours`]).

use crate::update_reports::redact_secrets;
use crate::{flags, log, platform};
use serde_json::{json, Value};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use velo_core::env::Env;

const MAX_AGE_MILLIS: i64 = 14 * 24 * 3600 * 1000;
const MAX_CHARS: usize = 60_000;
/// Native libraries that mean "the graphics stack crashed".
// Java only lists Linux names, so a Windows graphics crash never turned on safe mode there (a Java bug, fixed here on
// purpose): the last three are the Windows driver names (NVIDIA, AMD, Intel).
const GRAPHICS_LIBS: [&str; 18] = [
    "libprism_es2", "libprism_sw", "libglass", "libGL", "libEGL", "libGLX", "libnvidia", "nvidia_dri", "iris_dri", "radeonsi_dri", "swrast_dri",
    "libgallium", "libvulkan", "libgdk-3", "libgtk-3", "nvoglv64", "atio6axx", "igxelp",
];

static PENDING: Mutex<Option<PathBuf>> = Mutex::new(None);

fn logs(env: &Env) -> PathBuf {
    env.app_dir().join("logs")
}

fn seen_file(env: &Env) -> PathBuf {
    logs(env).join("reported-native-crashes.txt")
}

fn safe_flag(env: &Env) -> PathBuf {
    logs(env).join("safe-graphics.txt")
}

fn is_crash_log(name: &str) -> bool {
    name.strip_prefix("hs_err_pid")
        .and_then(|r| r.strip_suffix(".log"))
        .is_some_and(|pid| !pid.is_empty() && pid.bytes().all(|b| b.is_ascii_digit()))
}

/// A crash of this launcher. The JVM's own logs (`JRE version:`) come from the old Java launcher (BUG-224): it is gone
/// since 1.6.3, so its crashes (mostly out of memory at start) are nothing the player can report or we can fix, and its
/// graphics stack (Prism) isn't ours any more either.
fn is_ours(head: &str) -> bool {
    let launcher = ["Velo Client Launcher", "velo-client-launcher"].iter().any(|m| head.contains(m));
    let java = head.contains("JRE version:") || head.contains("net.veloclient.launcher.LauncherApp");
    launcher && !java
}

/// Where Java looks: home, the working folder, the temp folder and the launcher's logs.
pub fn folders(env: &Env) -> Vec<PathBuf> {
    let home = std::env::var_os(if cfg!(windows) { "USERPROFILE" } else { "HOME" }).map(PathBuf::from).unwrap_or_default();
    vec![home, std::env::current_dir().unwrap_or_default(), std::env::temp_dir(), logs(env)]
}

/// Looks for an unreported crash log (startup, before any window; never fails). True: start in safe graphics
/// mode (software rendering, no 3D).
pub fn scan(env: &Env) -> bool {
    scan_in(env, &folders(env))
}

pub fn scan_in(env: &Env, folders: &[PathBuf]) -> bool {
    let seen = std::fs::read_to_string(seen_file(env)).unwrap_or_default();
    let now = platform::now_millis();
    let mut newest: Option<(i64, PathBuf)> = None;
    for folder in folders {
        for entry in std::fs::read_dir(folder).into_iter().flatten().flatten() {
            if !is_crash_log(&entry.file_name().to_string_lossy()) {
                continue;
            }
            let file = std::path::absolute(entry.path()).unwrap_or_else(|_| entry.path());
            let Some(time) = std::fs::metadata(&file)
                .and_then(|m| m.modified())
                .ok()
                .and_then(|m| m.duration_since(std::time::UNIX_EPOCH).ok())
                .map(|d| d.as_millis() as i64)
            else {
                continue;
            };
            if now - time > MAX_AGE_MILLIS
                || seen.lines().any(|l| l == file.display().to_string())
                || newest.as_ref().is_some_and(|(t, _)| time <= *t)
            {
                continue;
            }
            // only ours: the game writes its own into the profile folder, other programs aren't our business
            let bytes = std::fs::read(&file).unwrap_or_default();
            let head = String::from_utf8_lossy(&bytes[..bytes.len().min(200_000)]);
            if is_ours(&head) {
                newest = Some((time, file));
            }
        }
    }
    let newest = newest.map(|(_, f)| f);
    *PENDING.lock().unwrap_or_else(|e| e.into_inner()) = newest.clone();
    if let Some(file) = newest {
        log::info(format!("Found a native crash log from a previous run: {}", file.display()));
        let text = String::from_utf8_lossy(&std::fs::read(&file).unwrap_or_default()).into_owned();
        // only the frame it died in: a full log lists every loaded library, so any graphics driver would match
        let frame: String = text.lines().filter(|l| l.contains("Problematic frame")).collect::<Vec<_>>().join("\n");
        if let Some(lib) = GRAPHICS_LIBS.iter().find(|lib| frame.contains(**lib)) {
            // it died in the graphics stack: safe mode until the next launcher version
            let _ = std::fs::create_dir_all(logs(env));
            let _ = std::fs::write(safe_flag(env), format!("{} {lib}", env.app_version));
            log::info(format!("The crash was in {lib} - starting in safe graphics mode (software rendering, no 3D)"));
        }
    }
    safe_graphics(env)
}

/// Gate only: the crash log `scan` found and `offer` has not taken yet (Java's `pending` field).
#[doc(hidden)]
pub fn pending_for_gate() -> Option<PathBuf> {
    PENDING.lock().unwrap_or_else(|e| e.into_inner()).clone()
}

/// Safe graphics mode is on for this launcher version. A new version gets a fresh try.
pub fn safe_graphics(env: &Env) -> bool {
    let Ok(flag) = std::fs::read_to_string(safe_flag(env)) else {
        return false;
    };
    if !flag.starts_with(&format!("{} ", env.app_version)) {
        let _ = std::fs::remove_file(safe_flag(env));
        return false;
    }
    flags::set("velo.no3d", "true");
    log::info(format!("Safe graphics mode is on ({})", flag.trim()));
    true
}

/// What the "The launcher crashed last time" report dialog is opened with.
#[derive(Clone, Debug)]
pub struct Report {
    pub title: String,
    pub context: Value,
}

/// After the window is up: the crash found by [`scan`], once.
pub fn offer(env: &Env) -> Option<Report> {
    let file = PENDING.lock().unwrap_or_else(|e| e.into_inner()).take()?;
    let built = (|| -> std::io::Result<Report> {
        std::fs::create_dir_all(logs(env))?;
        let eol = if cfg!(windows) { "\r\n" } else { "\n" };
        std::fs::OpenOptions::new().create(true).append(true).open(seen_file(env))?.write_all(format!("{}{eol}", file.display()).as_bytes())?;
        let text = String::from_utf8_lossy(&std::fs::read(&file)?).into_owned();
        let cut = text.char_indices().nth(MAX_CHARS).map_or(text.len(), |(i, _)| i);
        let mut context = json!({
            "area": "launcher-native-crash",
            "hs_err": redact_secrets(&text[..cut]),
            "file": file.file_name().map(|n| n.to_string_lossy().into_owned()),
        });
        // what the launcher was doing before it died
        if let Ok(previous) = std::fs::read(logs(env).join("launcher.log.1")) {
            let previous = String::from_utf8_lossy(&previous).into_owned();
            let lines: Vec<&str> = previous.lines().collect();
            context["previousLog"] = redact_secrets(&lines[lines.len().saturating_sub(300)..].join("\n")).into();
        }
        Ok(Report { title: "The launcher crashed last time".into(), context })
    })();
    match built {
        Ok(report) => Some(report),
        Err(e) => {
            log::warn("Couldn't offer the native crash report", Some(&e));
            None
        }
    }
}

/// Writes `hs_err_pid<pid>.log` into the logs folder if this process dies of a native fault.
pub fn install_handler(logs: &Path, version: &str) {
    let _ = std::fs::create_dir_all(logs);
    let file = logs.join(format!("hs_err_pid{}.log", std::process::id()));
    let header = format!(
        "# Velo Client Launcher {version} - native crash\n# {} {} ({})\n",
        platform::os_name(),
        platform::os_version(),
        platform::os_arch()
    );
    handler::install(&file, header);
}

#[cfg(all(target_os = "linux", any(target_arch = "x86_64", target_arch = "aarch64")))]
mod handler {
    use std::ffi::CString;
    use std::os::unix::ffi::OsStrExt;
    use std::path::Path;
    use std::sync::OnceLock;

    const SIGNALS: [libc::c_int; 5] = [libc::SIGSEGV, libc::SIGBUS, libc::SIGILL, libc::SIGFPE, libc::SIGABRT];

    struct Prepared {
        path: CString,
        header: String,
        old: [libc::sigaction; 5],
    }

    static PREPARED: OnceLock<Prepared> = OnceLock::new();

    pub fn install(file: &Path, header: String) {
        let Ok(path) = CString::new(file.as_os_str().as_bytes()) else {
            return;
        };
        // the first call loads libgcc, which must not happen inside the handler
        #[cfg(target_env = "gnu")]
        unsafe {
            let mut frame = [std::ptr::null_mut(); 1];
            libc::backtrace(frame.as_mut_ptr(), 1);
        }
        // SAFETY: sigaction with a zeroed, then filled, struct; the handler uses only async-signal-safe calls
        unsafe {
            let mut old: [libc::sigaction; 5] = std::mem::zeroed();
            for (i, signal) in SIGNALS.iter().enumerate() {
                libc::sigaction(*signal, std::ptr::null(), &mut old[i]);
            }
            if PREPARED.set(Prepared { path, header, old }).is_err() {
                return;
            }
            let handler: extern "C" fn(libc::c_int, *mut libc::siginfo_t, *mut libc::c_void) = crashed;
            let mut action: libc::sigaction = std::mem::zeroed();
            action.sa_sigaction = handler as usize;
            action.sa_flags = libc::SA_SIGINFO | libc::SA_ONSTACK;
            libc::sigemptyset(&mut action.sa_mask);
            for signal in SIGNALS {
                libc::sigaction(signal, &action, std::ptr::null_mut());
            }
        }
    }

    fn put(fd: libc::c_int, bytes: &[u8]) {
        // SAFETY: writes from a live slice
        unsafe { libc::write(fd, bytes.as_ptr().cast(), bytes.len()) };
    }

    fn put_number(fd: libc::c_int, mut value: u64, base: u64) {
        let mut digits = [0u8; 24];
        let mut i = digits.len();
        loop {
            i -= 1;
            digits[i] = b"0123456789abcdef"[(value % base) as usize];
            value /= base;
            if value == 0 || i == 0 {
                break;
            }
        }
        put(fd, &digits[i..]);
    }

    fn hex(text: &[u8]) -> u64 {
        text.iter().map_while(|c| (*c as char).to_digit(16)).fold(0, |n, d| n.wrapping_mul(16) | d as u64)
    }

    /// The line of /proc/self/maps that holds `address`, without allocating.
    fn put_mapping(out: libc::c_int, address: u64) {
        // SAFETY: open/read/close on a constant path into a local buffer
        unsafe {
            let maps = libc::open(c"/proc/self/maps".as_ptr(), libc::O_RDONLY);
            if maps < 0 {
                return;
            }
            // static, not on the stack: std's alternate signal stack is only a few KB
            static BUFFER: std::sync::Mutex<()> = std::sync::Mutex::new(());
            static mut CHUNK: [u8; 4096] = [0; 4096];
            static mut LINE: [u8; 512] = [0; 512];
            let Ok(_one_at_a_time) = BUFFER.try_lock() else {
                libc::close(maps);
                return;
            };
            let chunk = &mut *std::ptr::addr_of_mut!(CHUNK);
            let line = &mut *std::ptr::addr_of_mut!(LINE);
            let mut length = 0;
            'read: loop {
                let read = libc::read(maps, chunk.as_mut_ptr().cast(), chunk.len());
                if read <= 0 {
                    break;
                }
                for &byte in &chunk[..read as usize] {
                    if byte != b'\n' {
                        if length < line.len() {
                            line[length] = byte;
                            length += 1;
                        }
                        continue;
                    }
                    let text = &line[..length];
                    length = 0;
                    let start = hex(text);
                    let end = text.iter().position(|c| *c == b'-').map_or(0, |i| hex(&text[i + 1..]));
                    if address >= start && address < end {
                        put(out, b"# Problematic frame: ");
                        put(out, text);
                        put(out, b"\n");
                        break 'read;
                    }
                }
            }
            libc::close(maps);
        }
    }

    /// Who called: an abort always sits in libc, its address alone says nothing (BUG-260). Last, because the unwinder is
    /// the one thing here that may fail; everything before it is in the file by then.
    #[cfg(target_env = "gnu")]
    fn put_backtrace(out: libc::c_int) {
        static mut FRAMES: [*mut libc::c_void; 64] = [std::ptr::null_mut(); 64];
        put(out, b"# backtrace\n");
        // SAFETY: a static buffer of the given length; backtrace_symbols_fd doesn't allocate
        unsafe {
            let frames = std::ptr::addr_of_mut!(FRAMES).cast();
            let count = libc::backtrace(frames, 64);
            libc::backtrace_symbols_fd(frames, count, out);
        }
    }

    #[cfg(not(target_env = "gnu"))]
    fn put_backtrace(_out: libc::c_int) {}

    extern "C" fn crashed(signal: libc::c_int, info: *mut libc::siginfo_t, context: *mut libc::c_void) {
        let Some(prepared) = PREPARED.get() else {
            return;
        };
        // SAFETY: the kernel hands a valid siginfo and ucontext to an SA_SIGINFO handler
        unsafe {
            let context = context as *const libc::ucontext_t;
            #[cfg(target_arch = "x86_64")]
            let pc = (*context).uc_mcontext.gregs[libc::REG_RIP as usize] as u64;
            #[cfg(target_arch = "aarch64")]
            let pc = (*context).uc_mcontext.pc;
            let out = libc::open(prepared.path.as_ptr(), libc::O_WRONLY | libc::O_CREAT | libc::O_TRUNC, 0o600);
            if out >= 0 {
                put(out, prepared.header.as_bytes());
                put(out, b"# signal ");
                put_number(out, signal as u64, 10);
                put(out, b" at pc 0x");
                put_number(out, pc, 16);
                put(out, b"\n");
                put_mapping(out, pc);
                put_backtrace(out);
                libc::close(out);
            }
            // hand over to whoever was there before (std's stack overflow report, else the default)
            if let Some(i) = SIGNALS.iter().position(|s| *s == signal) {
                libc::sigaction(signal, &prepared.old[i], std::ptr::null_mut());
            }
            // a fault happens again by itself on return; a signal somebody sent doesn't
            if info.is_null() || (*info).si_code <= 0 {
                libc::raise(signal);
            }
        }
    }
}

#[cfg(windows)]
mod handler {
    use std::ffi::c_void;
    use std::os::windows::ffi::OsStringExt;
    use std::path::{Path, PathBuf};
    use std::sync::OnceLock;

    #[repr(C)]
    struct ExceptionRecord {
        code: u32,
        flags: u32,
        record: *const ExceptionRecord,
        address: *const c_void,
    }
    #[repr(C)]
    struct ExceptionPointers {
        record: *const ExceptionRecord,
        context: *const c_void,
    }
    type Filter = unsafe extern "system" fn(*const ExceptionPointers) -> i32;
    #[link(name = "kernel32")]
    extern "system" {
        fn SetUnhandledExceptionFilter(filter: Filter) -> *const c_void;
        fn GetModuleHandleExW(flags: u32, address: *const c_void, module: *mut *const c_void) -> i32;
        fn GetModuleFileNameW(module: *const c_void, name: *mut u16, size: u32) -> u32;
    }
    const FROM_ADDRESS_UNCHANGED_REFCOUNT: u32 = 0x4 | 0x2;

    static PREPARED: OnceLock<(PathBuf, String)> = OnceLock::new();

    pub fn install(file: &Path, header: String) {
        if PREPARED.set((file.to_path_buf(), header)).is_ok() {
            // SAFETY: registers a function with the matching signature
            unsafe { SetUnhandledExceptionFilter(crashed) };
        }
    }

    unsafe extern "system" fn crashed(info: *const ExceptionPointers) -> i32 {
        if let (Some((file, header)), false) = (PREPARED.get(), info.is_null()) {
            let record = (*info).record;
            if !record.is_null() {
                let (code, address) = ((*record).code, (*record).address);
                let mut module = std::ptr::null();
                let mut name = [0u16; 512];
                let mut frame = String::new();
                if GetModuleHandleExW(FROM_ADDRESS_UNCHANGED_REFCOUNT, address, &mut module) != 0 {
                    let length = GetModuleFileNameW(module, name.as_mut_ptr(), name.len() as u32) as usize;
                    frame = std::ffi::OsString::from_wide(&name[..length.min(name.len())]).to_string_lossy().into_owned();
                }
                let _ = std::fs::write(file, format!("{header}# exception 0x{code:08x} at {address:p}\n# Problematic frame: {frame}\n"));
            }
        }
        0 // EXCEPTION_CONTINUE_SEARCH
    }
}

#[cfg(not(any(windows, all(target_os = "linux", any(target_arch = "x86_64", target_arch = "aarch64")))))]
mod handler {
    pub fn install(_: &std::path::Path, _: String) {}
}
