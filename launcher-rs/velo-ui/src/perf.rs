//! `VELO_PERF=<file>`: a timeline for measuring start, page switches and idle (gate/perf). One line per event,
//! `<epoch ms> <what>`; every drawn frame is a `frame` line with the paint and the swap time in microseconds.
//! Without the variable nothing is written and `mark` costs one atomic load. (Java's counterpart: `-Dvelo.startupProbe`
//! and `-Dvelo.launcherFps`.)

use std::io::Write;
use std::sync::{Mutex, OnceLock};

static SINK: OnceLock<Option<Mutex<std::fs::File>>> = OnceLock::new();

fn sink() -> Option<&'static Mutex<std::fs::File>> {
    SINK.get_or_init(|| {
        let path = std::env::var_os("VELO_PERF")?;
        std::fs::OpenOptions::new().create(true).append(true).open(path).ok().map(Mutex::new)
    })
    .as_ref()
}

pub fn enabled() -> bool {
    sink().is_some()
}

/// Appends `<epoch ms> <what>`.
/// A `malloc <label> <MB in use>` line (glibc): where the heap grows during start.
pub fn malloc_mark(label: &str) {
    if !enabled() {
        return;
    }
    #[cfg(all(target_os = "linux", target_env = "gnu"))]
    {
        // SAFETY: returns a plain struct
        let m = unsafe { libc::mallinfo2() };
        mark(format!("malloc {label} {:.1}", m.uordblks as f64 / 1048576.0));
    }
    #[cfg(not(all(target_os = "linux", target_env = "gnu")))]
    let _ = label;
}

pub fn mark(what: impl AsRef<str>) {
    let Some(file) = sink() else { return };
    let ms = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0.0, |d| d.as_secs_f64() * 1000.0);
    if let Ok(mut f) = file.lock() {
        let _ = writeln!(f, "{ms:.3} {}", what.as_ref());
    }
}

thread_local! {
    static COUNTS: std::cell::RefCell<std::collections::HashMap<String, u32>> = Default::default();
}

/// Counts one more repaint request from `who` (UI thread); `report_counts` prints the top ones and starts over.
pub fn count(who: String) {
    COUNTS.with(|c| *c.borrow_mut().entry(who).or_default() += 1);
}

pub fn report_counts() {
    COUNTS.with(|c| {
        let mut all: Vec<(String, u32)> = c.borrow_mut().drain().collect();
        all.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
        let top: Vec<String> = all.iter().take(14).map(|(k, n)| format!("{n}x {k}")).collect();
        mark(format!("paint_requests {}", top.join(" | ")));
    });
}

/// `VELO_PROFILE=<file>` (Linux, dev only): a sampling profiler without perf (the kernel here forbids it). Every 4 ms the threads that
/// are running get a SIGPROF; the handler writes their call stack (instruction pointers, via the unwinder) into a ring buffer that a
/// thread drains into `<file>` as `<epoch ms> <thread name> ip ip ip ...` (hex, minus the binary's load address, first line `base`). Resolve with
/// `gate/perf/lag/prof.py` (addr2line on a binary built with line tables). Not async-signal-safe in theory; fine for a measuring run.
#[cfg(target_os = "linux")]
pub mod profiler {
    use std::sync::atomic::{AtomicUsize, Ordering};

    const DEPTH: usize = 64;
    const SLOTS: usize = 4096;
    #[repr(C)]
    struct Sample {
        tid: u32,
        len: u32,
        /// CLOCK_REALTIME ms (the same clock as the perf log)
        ms: f64,
        ips: [usize; DEPTH],
    }
    static mut RING: [Sample; SLOTS] = unsafe { std::mem::zeroed() };
    static HEAD: AtomicUsize = AtomicUsize::new(0);

    extern "C" {
        fn _Unwind_Backtrace(trace: extern "C" fn(*mut std::ffi::c_void, *mut std::ffi::c_void) -> i32, arg: *mut std::ffi::c_void) -> i32;
        fn _Unwind_GetIP(ctx: *mut std::ffi::c_void) -> usize;
    }

    struct Walk {
        at: *mut Sample,
    }

    extern "C" fn step(ctx: *mut std::ffi::c_void, arg: *mut std::ffi::c_void) -> i32 {
        unsafe {
            let w = &mut *(arg as *mut Walk);
            let s = &mut *w.at;
            if s.len as usize >= DEPTH {
                return 5;
            }
            s.ips[s.len as usize] = _Unwind_GetIP(ctx);
            s.len += 1;
        }
        0
    }

    extern "C" fn on_signal(_: i32) {
        let n = HEAD.fetch_add(1, Ordering::Relaxed);
        unsafe {
            let at = std::ptr::addr_of_mut!(RING[n % SLOTS]);
            (*at).tid = libc::syscall(libc::SYS_gettid) as u32;
            (*at).len = 0;
            let mut ts: libc::timespec = std::mem::zeroed();
            libc::clock_gettime(libc::CLOCK_REALTIME, &mut ts);
            (*at).ms = ts.tv_sec as f64 * 1000.0 + ts.tv_nsec as f64 / 1e6;
            let mut w = Walk { at };
            _Unwind_Backtrace(step, &mut w as *mut Walk as *mut std::ffi::c_void);
        }
    }

    fn thread_name(tid: u32) -> String {
        std::fs::read_to_string(format!("/proc/self/task/{tid}/comm")).unwrap_or_default().trim().to_string()
    }

    pub fn start() {
        let Some(path) = std::env::var_os("VELO_PROFILE") else { return };
        let Ok(mut out) = std::fs::File::create(path) else { return };
        use std::io::Write;
        let exe = std::env::current_exe().ok().map(|p| p.to_string_lossy().to_string()).unwrap_or_default();
        let maps = std::fs::read_to_string("/proc/self/maps").unwrap_or_default();
        let base = maps.lines().find(|l| l.ends_with(&exe)).and_then(|l| usize::from_str_radix(l.split('-').next()?, 16).ok()).unwrap_or(0);
        let _ = writeln!(out, "base {base:x}");
        unsafe {
            let mut action: libc::sigaction = std::mem::zeroed();
            action.sa_sigaction = on_signal as usize;
            action.sa_flags = libc::SA_RESTART;
            libc::sigaction(libc::SIGPROF, &action, std::ptr::null_mut());
        }
        let _ = std::thread::Builder::new().name("velo-profiler".into()).spawn(move || {
            let me = unsafe { libc::syscall(libc::SYS_gettid) } as u32;
            let pid = std::process::id() as i32;
            let mut read = 0usize;
            loop {
                std::thread::sleep(std::time::Duration::from_millis(4));
                if let Ok(dir) = std::fs::read_dir("/proc/self/task") {
                    for t in dir.flatten() {
                        let Some(tid) = t.file_name().to_str().and_then(|n| n.parse::<u32>().ok()) else { continue };
                        if tid == me {
                            continue;
                        }
                        let stat = std::fs::read_to_string(t.path().join("stat")).unwrap_or_default();
                        let state = stat.rfind(')').and_then(|i| stat[i + 2..].chars().next());
                        if state == Some('R') {
                            unsafe { libc::syscall(libc::SYS_tgkill, pid, tid as i32, libc::SIGPROF) };
                        }
                    }
                }
                std::thread::sleep(std::time::Duration::from_millis(1));
                let head = HEAD.load(Ordering::Relaxed);
                if head - read > SLOTS {
                    read = head - SLOTS;
                }
                while read < head {
                    let s = unsafe { &*std::ptr::addr_of!(RING[read % SLOTS]) };
                    let ips: Vec<String> = s.ips[..(s.len as usize).min(DEPTH)].iter().map(|ip| format!("{:x}", ip.wrapping_sub(base))).collect();
                    let _ = writeln!(out, "{:.1} {} {}", s.ms, thread_name(s.tid).replace(' ', "_"), ips.join(" "));
                    read += 1;
                }
                let _ = out.flush();
            }
        });
    }
}
