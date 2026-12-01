//! `ui/glass/GameWindow`: brings a running game's window to the front (Home's Running card) - best effort per OS:
//! AppActivate on Windows, System Events on macOS, xdotool or wmctrl on Linux/X11. False when nothing could do it (the
//! caller then shows the game's log page instead). Blocking: call it off the UI thread.

use std::process::{Command, Stdio};
use std::time::{Duration, Instant};
use velo_system::platform::Os;
use velo_system::process::GameProcess;

pub fn focus(process: &GameProcess) -> bool {
    if !process.is_alive() {
        return false;
    }
    let pid = process.pid();
    let attempt = || -> std::io::Result<bool> {
        let os = Os::current();
        if !os.is_linux() {
            // Windows: AppActivate. macOS: System Events. One command each, whose output says nothing on macOS.
            let command = first_command(os, pid);
            let output = run(&command[0], &command[1..].iter().map(String::as_str).collect::<Vec<_>>())?;
            return Ok(os.is_mac() || output.contains("ok"));
        }
        let found = run("xdotool", &["search", "--pid", &pid.to_string()])?;
        if let Some(id) = found.split_whitespace().last() {
            run("xdotool", &["windowactivate", id])?;
            return Ok(true);
        }
        for line in run("wmctrl", &["-lp"])?.lines() {
            let cols: Vec<&str> = line.split_whitespace().collect();
            if cols.len() > 2 && cols[2] == pid.to_string() {
                run("wmctrl", &["-ia", cols[0]])?;
                return Ok(true);
            }
        }
        Ok(false)
    };
    match attempt() {
        Ok(done) => done,
        Err(e) => {
            velo_system::log::info(format!("Couldn't bring the game window to the front: {e}"));
            false
        }
    }
}

/// The command that brings the process's window forward: PowerShell's `AppActivate` on Windows, System Events on
/// macOS, the first `xdotool` step on Linux (which goes on with `windowactivate`, or `wmctrl`, in `focus`).
pub fn first_command(os: Os, pid: u32) -> Vec<String> {
    let parts = |p: &[&str]| p.iter().map(|s| s.to_string()).collect::<Vec<_>>();
    match os {
        Os::Windows => {
            let script = format!("$s = New-Object -ComObject WScript.Shell; if ($s.AppActivate({pid})) {{ 'ok' }}");
            parts(&["powershell", "-NoProfile", "-NonInteractive", "-Command", &script])
        }
        Os::Mac { .. } => {
            let script = format!("tell application \"System Events\" to set frontmost of (first process whose unix id is {pid}) to true");
            parts(&["osascript", "-e", &script])
        }
        Os::Linux { .. } => parts(&["xdotool", "search", "--pid", &pid.to_string()]),
    }
}

/// `run(command...)`: output of the program, killed after 5 seconds.
fn run(program: &str, args: &[&str]) -> std::io::Result<String> {
    let mut command = Command::new(program);
    velo_core::console::hide(&mut command);
    let mut child = command.args(args).stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped()).spawn()?;
    let until = Instant::now() + Duration::from_secs(5);
    while child.try_wait()?.is_none() {
        if Instant::now() > until {
            let _ = child.kill();
            break;
        }
        std::thread::sleep(Duration::from_millis(20));
    }
    let out = child.wait_with_output()?;
    let mut text = String::from_utf8_lossy(&out.stdout).into_owned();
    text.push_str(&String::from_utf8_lossy(&out.stderr));
    Ok(text)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_first_command_per_system() {
        assert_eq!(first_command(Os::Windows, 4242)[..4], ["powershell", "-NoProfile", "-NonInteractive", "-Command"]);
        assert!(first_command(Os::Windows, 4242)[4].contains("AppActivate(4242)"));
        let mac = first_command(Os::Mac { arm: true }, 77);
        assert_eq!(mac[..2], ["osascript", "-e"]);
        assert_eq!(mac[2], "tell application \"System Events\" to set frontmost of (first process whose unix id is 77) to true");
        assert_eq!(first_command(Os::Linux { arm: false }, 5), ["xdotool", "search", "--pid", "5"]);
    }
}
