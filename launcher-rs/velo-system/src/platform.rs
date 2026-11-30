//! What the Java code reads from `System.getProperty("os.*")` and `PATH`, plus local time (`java.time`).

use std::path::PathBuf;

/// The system the code decides for. Tests set another one, as `-Dos.name=` does for the Java classes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Os {
    Windows,
    Mac { arm: bool },
    Linux { arm: bool },
}

impl Os {
    pub fn current() -> Os {
        let arm = cfg!(any(target_arch = "aarch64", target_arch = "arm"));
        if cfg!(windows) {
            Os::Windows
        } else if cfg!(target_os = "macos") {
            Os::Mac { arm }
        } else {
            Os::Linux { arm }
        }
    }

    pub fn is_windows(self) -> bool {
        self == Os::Windows
    }

    pub fn is_mac(self) -> bool {
        matches!(self, Os::Mac { .. })
    }
}

/// Java's `os.name`.
pub fn os_name() -> String {
    if cfg!(windows) {
        let version = sysinfo::System::os_version().unwrap_or_default();
        // sysinfo reports "11 (26100)"
        format!("Windows {}", version.split_whitespace().next().unwrap_or("")).trim().to_string()
    } else if cfg!(target_os = "macos") {
        "Mac OS X".into()
    } else {
        "Linux".into()
    }
}

/// Java's `os.version` (the kernel release on Linux).
pub fn os_version() -> String {
    sysinfo::System::kernel_version().unwrap_or_default()
}

/// Java's `os.arch`.
pub fn os_arch() -> &'static str {
    if cfg!(target_arch = "x86_64") {
        if cfg!(target_os = "macos") {
            "x86_64"
        } else {
            "amd64"
        }
    } else if cfg!(target_arch = "aarch64") {
        "aarch64"
    } else {
        std::env::consts::ARCH
    }
}

pub fn path_dirs() -> Vec<PathBuf> {
    std::env::var_os("PATH").map(|p| std::env::split_paths(&p).collect()).unwrap_or_default()
}

/// `Files.isExecutable` over every `PATH` entry.
pub fn on_path(binary: &str) -> bool {
    path_dirs().iter().any(|dir| is_executable(&dir.join(binary)))
}

fn is_executable(file: &std::path::Path) -> bool {
    #[cfg(unix)]
    {
        use std::os::unix::ffi::OsStrExt;
        let Ok(path) = std::ffi::CString::new(file.as_os_str().as_bytes()) else {
            return false;
        };
        // SAFETY: a NUL terminated path
        unsafe { libc::access(path.as_ptr(), libc::X_OK) == 0 }
    }
    #[cfg(not(unix))]
    {
        file.is_file()
    }
}

pub fn now_millis() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

#[derive(Clone, Copy, Debug)]
pub struct LocalTime {
    pub year: i32,
    pub month: u32,
    pub day: u32,
    pub hour: u32,
    pub minute: u32,
    pub second: u32,
    pub milli: u32,
    /// 0 = Sunday.
    pub weekday: u32,
}

impl LocalTime {
    pub fn now() -> LocalTime {
        local(now_millis())
    }

    /// `LocalDateTime.now().withNano(0).toString()`: the seconds are left out when they are zero.
    pub fn iso_seconds(&self) -> String {
        let mut out = format!("{:04}-{:02}-{:02}T{:02}:{:02}", self.year, self.month, self.day, self.hour, self.minute);
        if self.second != 0 {
            out.push_str(&format!(":{:02}", self.second));
        }
        out
    }

    /// `HH:mm:ss.SSS`.
    pub fn clock(&self) -> String {
        format!("{:02}:{:02}:{:02}.{:03}", self.hour, self.minute, self.second, self.milli)
    }
}

#[cfg(unix)]
fn local(millis: i64) -> LocalTime {
    let seconds = (millis.div_euclid(1000)) as libc::time_t;
    // SAFETY: tm is plain data, localtime_r fills it
    let tm = unsafe {
        let mut tm: libc::tm = std::mem::zeroed();
        libc::localtime_r(&seconds, &mut tm);
        tm
    };
    LocalTime {
        year: tm.tm_year + 1900,
        month: tm.tm_mon as u32 + 1,
        day: tm.tm_mday as u32,
        hour: tm.tm_hour as u32,
        minute: tm.tm_min as u32,
        second: tm.tm_sec as u32,
        milli: millis.rem_euclid(1000) as u32,
        weekday: tm.tm_wday as u32,
    }
}

#[cfg(windows)]
fn local(millis: i64) -> LocalTime {
    #[repr(C)]
    #[derive(Default)]
    struct SystemTime {
        year: u16,
        month: u16,
        weekday: u16,
        day: u16,
        hour: u16,
        minute: u16,
        second: u16,
        milli: u16,
    }
    #[link(name = "kernel32")]
    extern "system" {
        fn GetLocalTime(time: *mut SystemTime);
    }
    let mut t = SystemTime::default();
    // SAFETY: fills the struct. (Only "now" is ever asked for.)
    unsafe { GetLocalTime(&mut t) };
    let _ = millis;
    LocalTime {
        year: t.year as i32,
        month: t.month as u32,
        day: t.day as u32,
        hour: t.hour as u32,
        minute: t.minute as u32,
        second: t.second as u32,
        milli: t.milli as u32,
        weekday: t.weekday as u32,
    }
}

/// `Instant.parse(text).toEpochMilli()` for the ISO timestamps GitHub writes; None where Java would throw.
pub fn parse_instant(text: &str) -> Option<i64> {
    let (date, rest) = text.split_once(['T', 't'])?;
    let mut d = date.splitn(3, '-');
    let (y, m, day): (i64, i64, i64) = (d.next()?.parse().ok()?, d.next()?.parse().ok()?, d.next()?.parse().ok()?);
    let zone_at = rest.find(['Z', 'z', '+', '-'])?;
    let (time, zone) = rest.split_at(zone_at);
    let (time, fraction) = time.split_once('.').unwrap_or((time, ""));
    let mut t = time.splitn(3, ':');
    let (h, min, s): (i64, i64, i64) = (t.next()?.parse().ok()?, t.next()?.parse().ok()?, t.next()?.parse().ok()?);
    if !(1..=12).contains(&m) || !(1..=31).contains(&day) || h > 23 || min > 59 || s > 59 {
        return None;
    }
    if !fraction.chars().all(|c| c.is_ascii_digit()) {
        return None;
    }
    let milli: i64 = format!("{fraction:0<3}")[..3].parse().ok()?;
    let offset = match zone {
        "Z" | "z" => 0,
        _ => {
            let sign = if zone.starts_with('-') { -1 } else { 1 };
            let (oh, om) = zone[1..].split_once(':')?;
            sign * (oh.parse::<i64>().ok()? * 3600 + om.parse::<i64>().ok()? * 60)
        }
    };
    let year = if m <= 2 { y - 1 } else { y };
    let era = year.div_euclid(400);
    let yoe = year - era * 400;
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + day - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    let days = era * 146_097 + doe - 719_468;
    Some((days * 86_400 + h * 3600 + min * 60 + s - offset) * 1000 + milli)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn instants() {
        assert_eq!(parse_instant("2026-11-29T12:00:00Z"), Some(1_795_953_600_000));
        assert_eq!(parse_instant("1970-01-01T00:00:00.5Z"), Some(500));
        assert_eq!(parse_instant("1970-01-01T01:00:00+01:00"), Some(0));
        assert_eq!(parse_instant("2024-02-29T23:59:59.123456Z"), Some(1_709_251_199_123));
        assert_eq!(parse_instant("yesterday"), None);
        assert_eq!(parse_instant("2026-13-01T00:00:00Z"), None);
    }

    #[test]
    fn log_time() {
        let t = LocalTime { year: 2026, month: 11, day: 30, hour: 9, minute: 5, second: 0, milli: 7, weekday: 1 };
        assert_eq!(t.iso_seconds(), "2026-11-30T09:05"); // Java's LocalDateTime.toString leaves zero seconds out
        assert_eq!(t.clock(), "09:05:00.007");
        assert_eq!(LocalTime { second: 4, ..t }.iso_seconds(), "2026-11-30T09:05:04");
    }
}
