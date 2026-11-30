//! `launch/WindowsProcessBoost` and `WindowsGpuPreference`. Windows only; never run or compiled on Linux builds
//! of the FFI part.

use std::path::Path;

/// What to do to the game process.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Mode {
    /// A game that starts now: above normal, power throttling off.
    Play,
    /// A hidden, waiting game: below normal, Windows' throttling left as it is.
    Parked,
    /// A waiting game shown with the boost setting off: back to plain normal priority.
    Restore,
}

/// Applies the player's setting to a game that starts or is shown now; returns what was done ("" when nothing).
pub fn for_playing(pid: u32, was_parked: bool, process_boost: bool) -> String {
    if process_boost {
        apply(pid, Mode::Play)
    } else if was_parked {
        apply(pid, Mode::Restore)
    } else {
        String::new()
    }
}

#[cfg(not(windows))]
pub fn apply(_pid: u32, _mode: Mode) -> String {
    String::new()
}

#[cfg(windows)]
pub fn apply(pid: u32, mode: Mode) -> String {
    use std::ffi::c_void;
    type Handle = *mut c_void;
    #[link(name = "kernel32")]
    extern "system" {
        fn OpenProcess(access: u32, inherit: i32, pid: u32) -> Handle;
        fn CloseHandle(handle: Handle) -> i32;
        fn SetPriorityClass(process: Handle, class: u32) -> i32;
        fn GetModuleHandleA(name: *const u8) -> Handle;
        fn GetProcAddress(module: Handle, name: *const u8) -> *const c_void;
    }
    const PROCESS_SET_INFORMATION: u32 = 0x0200;
    const PROCESS_QUERY_LIMITED_INFORMATION: u32 = 0x1000;
    const ABOVE_NORMAL_PRIORITY_CLASS: u32 = 0x8000;
    const BELOW_NORMAL_PRIORITY_CLASS: u32 = 0x4000;
    const NORMAL_PRIORITY_CLASS: u32 = 0x20;
    const PROCESS_POWER_THROTTLING: i32 = 4;
    const EXECUTION_SPEED: u32 = 0x1;
    const IGNORE_TIMER_RESOLUTION: u32 = 0x4;
    #[repr(C)]
    struct Throttling {
        version: u32,
        control_mask: u32,
        state_mask: u32,
    }
    type SetProcessInformation = unsafe extern "system" fn(Handle, i32, *const c_void, u32) -> i32;

    if crate::flags::is_true("velo.noProcessBoost") {
        return String::new();
    }
    // SAFETY: documented kernel32 calls; the handle is closed before returning
    unsafe {
        let process = OpenProcess(PROCESS_SET_INFORMATION | PROCESS_QUERY_LIMITED_INFORMATION, 0, pid);
        if process.is_null() {
            return String::new();
        }
        let mut applied = String::new();
        let class = match mode {
            Mode::Parked => BELOW_NORMAL_PRIORITY_CLASS,
            Mode::Restore => NORMAL_PRIORITY_CLASS,
            Mode::Play => ABOVE_NORMAL_PRIORITY_CLASS,
        };
        if SetPriorityClass(process, class) != 0 {
            applied.push_str(match mode {
                Mode::Parked => "below-normal",
                Mode::Restore => "normal-priority",
                Mode::Play => "priority",
            });
        }
        if mode == Mode::Play {
            let set = GetProcAddress(GetModuleHandleA(b"kernel32.dll\0".as_ptr()), b"SetProcessInformation\0".as_ptr());
            if !set.is_null() {
                let set: SetProcessInformation = std::mem::transmute(set);
                // ControlMask says which switches we take over, StateMask 0 = "do not throttle"
                let mut state = Throttling { version: 1, control_mask: EXECUTION_SPEED | IGNORE_TIMER_RESOLUTION, state_mask: 0 };
                let size = std::mem::size_of::<Throttling>() as u32;
                let join = |applied: &mut String, what: &str| {
                    if !applied.is_empty() {
                        applied.push('+');
                    }
                    applied.push_str(what);
                };
                if set(process, PROCESS_POWER_THROTTLING, (&state as *const Throttling).cast(), size) != 0 {
                    join(&mut applied, "throttling-off");
                } else {
                    // Windows 10 before 1809 knows only the execution-speed bit
                    state.control_mask = EXECUTION_SPEED;
                    if set(process, PROCESS_POWER_THROTTLING, (&state as *const Throttling).cast(), size) != 0 {
                        join(&mut applied, "throttling-off(speed)");
                    }
                }
            }
        }
        CloseHandle(process);
        applied
    }
}

const GPU_KEY: &str = "HKCU\\Software\\Microsoft\\DirectX\\UserGpuPreferences";

/// `javaw.exe` sits next to `java.exe` and is what some setups run: both.
pub fn gpu_paths(java: &str) -> [String; 2] {
    let javaw = match java.len().checked_sub(8).filter(|i| java.is_char_boundary(*i)) {
        Some(i) if java[i..].eq_ignore_ascii_case("java.exe") => format!("{}javaw.exe", &java[..i]),
        _ => java.to_string(),
    };
    [java.to_string(), javaw]
}

/// Windows' own "High performance" GPU preference for this Java binary; a choice already made stays.
pub fn prefer_high_performance(java: &Path) {
    if !cfg!(windows) {
        return;
    }
    let system = crate::system::Real;
    for path in gpu_paths(&java.display().to_string()) {
        let run = |args: &[&str]| -> std::io::Result<i32> {
            let command: Vec<String> = args.iter().map(|a| a.to_string()).collect();
            let mut child = crate::system::System::spawn(&system, &command)?;
            for _ in 0..50 {
                if let Some(code) = child.exit_code() {
                    return Ok(code);
                }
                std::thread::sleep(std::time::Duration::from_millis(100));
            }
            Ok(-1)
        };
        let result = (|| -> std::io::Result<()> {
            if run(&["reg", "query", GPU_KEY, "/v", &path])? == 0 {
                return Ok(());
            }
            if run(&["reg", "add", GPU_KEY, "/v", &path, "/t", "REG_SZ", "/d", "GpuPreference=2;", "/f"])? == 0 {
                crate::log::info(format!("Set Windows GPU preference to High performance for {path}"));
            }
            Ok(())
        })();
        if let Err(e) = result {
            crate::log::warn(format!("Couldn't set the Windows GPU preference for {path}"), Some(&e));
        }
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn gpu_paths_cover_javaw() {
        assert_eq!(super::gpu_paths("C:\\J\\bin\\java.exe"), ["C:\\J\\bin\\java.exe".to_string(), "C:\\J\\bin\\javaw.exe".to_string()]);
        assert_eq!(super::gpu_paths("C:\\J\\bin\\JAVA.EXE")[1], "C:\\J\\bin\\javaw.exe");
        assert_eq!(super::gpu_paths("/usr/bin/java")[1], "/usr/bin/java");
        assert_eq!(super::gpu_paths("é")[1], "é");
    }
}
