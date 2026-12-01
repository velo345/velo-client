//! `NativeMemory`: hands freed malloc memory back to the OS (Linux/glibc).

#[cfg(all(target_os = "linux", target_env = "gnu"))]
pub fn trim() {
    if !crate::flags::is_true("velo.noMallocTrim") {
        // SAFETY: glibc, no arguments to get wrong
        unsafe { libc::malloc_trim(0) };
    }
}

#[cfg(not(all(target_os = "linux", target_env = "gnu")))]
pub fn trim() {}

/// Bytes malloc holds but nothing uses (the counterpart of the JVM's free heap in the quiet-trim check).
#[cfg(all(target_os = "linux", target_env = "gnu"))]
pub fn unused_bytes() -> u64 {
    // SAFETY: returns a plain struct
    unsafe { libc::mallinfo2() }.fordblks as u64
}

#[cfg(not(all(target_os = "linux", target_env = "gnu")))]
pub fn unused_bytes() -> u64 {
    0
}

/// For the perf tour: what malloc holds (`arena` = heap from brk and the arenas, `inuse` = handed out, `free` = held
/// but unused, `mmapped` = big blocks), in MB. Empty off glibc.
#[cfg(all(target_os = "linux", target_env = "gnu"))]
pub fn report() -> String {
    // SAFETY: returns a plain struct
    let m = unsafe { libc::mallinfo2() };
    let mb = |b: usize| b as f64 / 1048576.0;
    format!("malloc arena={:.0} inuse={:.0} free={:.0} mmapped={:.0}", mb(m.arena), mb(m.uordblks), mb(m.fordblks), mb(m.hblkhd))
}

#[cfg(not(all(target_os = "linux", target_env = "gnu")))]
pub fn report() -> String {
    String::new()
}

/// Call first thing in `main`: glibc would otherwise give every thread its own arena (up to 8 per core), and each keeps
/// what it freed. Two arenas are enough for the UI thread, the 3D thread and short helpers.
#[cfg(all(target_os = "linux", target_env = "gnu"))]
pub fn tune() {
    // SAFETY: plain parameters; M_ARENA_MAX = -8
    unsafe {
        libc::mallopt(libc::M_ARENA_MAX, 2);
    }
}

#[cfg(not(all(target_os = "linux", target_env = "gnu")))]
pub fn tune() {}
