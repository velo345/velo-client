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
