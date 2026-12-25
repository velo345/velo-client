//! Perf builds only (`--features alloc-prof`): a sampling allocation profiler. Every allocation of 64 KB or more, and
//! one in about every 128 KB of smaller ones, is remembered with its call stack until it is freed; the perf tour's `mem`
//! points write the live bytes by call site next to the perf log (`<VELO_PERF>.alloc-<label>.txt`). Small allocations
//! count 128 KB each (the sampling weight), so read the numbers as estimates at that grain. Only the UI thread's
//! allocations are recorded, and only Rust's: what C / C++ libraries (Skia, the GL driver, fontconfig) malloc is not seen
//! (compare with the `malloc` lines of the perf log).

use std::alloc::{GlobalAlloc, Layout, System};
use std::backtrace::Backtrace;
use std::cell::Cell;
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Mutex;

const BIG: usize = 64 * 1024;
const EVERY: usize = 128 * 1024;

pub struct Prof;

static ON: AtomicBool = AtomicBool::new(false);
static SAMPLED: AtomicUsize = AtomicUsize::new(0);
static LIVE: Mutex<Option<HashMap<usize, (usize, Backtrace, &'static str)>>> = Mutex::new(None);

thread_local! {
    static INSIDE: Cell<bool> = const { Cell::new(false) };
    static UNTIL: Cell<usize> = const { Cell::new(EVERY) };
    /// Only the UI thread records: a stack capture takes the unwinder's lock and then the loader's, so a second thread
    /// capturing while it holds the loader's lock (inside `dlopen`) would deadlock with it (seen once in a lag tour).
    static RECORDS: Cell<bool> = const { Cell::new(false) };
}

/// Starts recording (after `main` began: the thread-locals and the backtrace machinery are usable then).
pub fn start() {
    if std::env::var_os("VELO_PERF").is_some() {
        RECORDS.with(|r| r.set(true));
        ON.store(true, Ordering::SeqCst);
    }
}

fn record(ptr: *mut u8, size: usize) {
    if !RECORDS.try_with(|r| r.get()).unwrap_or(false) {
        return;
    }
    let weight = if size >= BIG {
        size
    } else {
        let left = UNTIL.with(|u| {
            let left = u.get().saturating_sub(size);
            u.set(if left == 0 { EVERY } else { left });
            left
        });
        if left != 0 {
            return;
        }
        EVERY
    };
    // the capture allocates: those allocations are not recorded
    INSIDE.with(|i| i.set(true));
    let trace = Backtrace::force_capture();
    let thread = "main";
    if let Ok(mut live) = LIVE.lock() {
        live.get_or_insert_with(HashMap::new).insert(ptr as usize, (weight, trace, thread));
        SAMPLED.store(live.as_ref().map_or(0, |l| l.len()), Ordering::Relaxed);
    }
    INSIDE.with(|i| i.set(false));
}

fn forget(ptr: *mut u8) {
    if SAMPLED.load(Ordering::Relaxed) == 0 {
        return;
    }
    let inside = INSIDE.try_with(|i| i.replace(true)).unwrap_or(true);
    if inside {
        return;
    }
    if let Ok(mut live) = LIVE.lock() {
        if let Some(l) = live.as_mut() {
            l.remove(&(ptr as usize));
            SAMPLED.store(l.len(), Ordering::Relaxed);
        }
    }
    let _ = INSIDE.try_with(|i| i.set(false));
}

unsafe impl GlobalAlloc for Prof {
    unsafe fn alloc(&self, layout: Layout) -> *mut u8 {
        // SAFETY: forwarded as is
        let p = unsafe { System.alloc(layout) };
        if !p.is_null() && ON.load(Ordering::Relaxed) && !INSIDE.try_with(|i| i.get()).unwrap_or(true) {
            record(p, layout.size());
        }
        p
    }
    unsafe fn alloc_zeroed(&self, layout: Layout) -> *mut u8 {
        // SAFETY: forwarded as is
        let p = unsafe { System.alloc_zeroed(layout) };
        if !p.is_null() && ON.load(Ordering::Relaxed) && !INSIDE.try_with(|i| i.get()).unwrap_or(true) {
            record(p, layout.size());
        }
        p
    }
    unsafe fn dealloc(&self, ptr: *mut u8, layout: Layout) {
        forget(ptr);
        // SAFETY: forwarded as is
        unsafe { System.dealloc(ptr, layout) }
    }
    unsafe fn realloc(&self, ptr: *mut u8, layout: Layout, new_size: usize) -> *mut u8 {
        forget(ptr);
        // SAFETY: forwarded as is
        let p = unsafe { System.realloc(ptr, layout, new_size) };
        if !p.is_null() && ON.load(Ordering::Relaxed) && !INSIDE.try_with(|i| i.get()).unwrap_or(true) {
            record(p, new_size);
        }
        p
    }
}

/// The frames that say who allocated: the first ones outside the allocator, the standard library and containers.
fn site(trace: &Backtrace) -> String {
    let text = trace.to_string();
    let mut frames: Vec<String> = Vec::new();
    let mut lines = text.lines().peekable();
    while let Some(line) = lines.next() {
        let line = line.trim();
        let Some((_, name)) = line.split_once(": ") else { continue };
        if !line.chars().next().is_some_and(|c| c.is_ascii_digit()) {
            continue;
        }
        let at = lines.peek().map(|l| l.trim()).filter(|l| l.starts_with("at ")).map(|l| l.trim_start_matches("at ").rsplit('/').next().unwrap_or("").to_string());
        let skip = ["alloc_prof", "alloc::", "core::", "std::", "__rust", "hashbrown", "<alloc", "<core", "<std", "<hashbrown", "rust_begin", "backtrace"];
        if skip.iter().any(|s| name.contains(s)) {
            continue;
        }
        let name = name.rsplitn(2, "::h").last().unwrap_or(name);
        frames.push(match at {
            Some(at) if !at.is_empty() => format!("{name} ({at})"),
            _ => name.to_string(),
        });
        if frames.len() == 5 {
            break;
        }
    }
    frames.join(" < ")
}

/// Writes the live sampled bytes by call site.
pub fn dump(label: &str) {
    let Some(base) = std::env::var_os("VELO_PERF") else { return };
    INSIDE.with(|i| i.set(true));
    let mut by: HashMap<String, (usize, usize)> = HashMap::new();
    let mut total = 0;
    if let Ok(live) = LIVE.lock() {
        for (weight, trace, thread) in live.as_ref().map(|l| l.values().collect::<Vec<_>>()).unwrap_or_default() {
            let e = by.entry(format!("[{thread}] {}", site(trace))).or_default();
            e.0 += weight;
            e.1 += 1;
            total += weight;
        }
    }
    let mut rows: Vec<(String, (usize, usize))> = by.into_iter().collect();
    rows.sort_by_key(|r| std::cmp::Reverse(r.1 .0));
    let mut out = format!("live sampled {:.1} MB\n", total as f64 / 1048576.0);
    for (site, (bytes, n)) in rows.iter().take(80) {
        out += &format!("{:8.2} MB {n:5}x  {site}\n", *bytes as f64 / 1048576.0);
    }
    let mut path = base;
    path.push(format!(".alloc-{label}.txt"));
    let _ = std::fs::write(path, out);
    INSIDE.with(|i| i.set(false));
}
