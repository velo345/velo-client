//! `ui/glass/GameWindow`: brings a running game's window to the front (Home's Running card) - best effort per OS:
//! AppActivate on Windows, System Events on macOS, xdotool or wmctrl on Linux/X11. False when nothing could do it (the
//! caller then shows the game's log page instead). Blocking: call it off the UI thread.

use std::process::{Command, Stdio};
use std::time::{Duration, Instant};
use velo_system::process::GameProcess;

pub fn focus(process: &GameProcess) -> bool {
    if !process.is_alive() {
        return false;
    }
    let pid = process.pid();
    let attempt = || -> std::io::Result<bool> {
        if cfg!(target_os = "windows") {
            let script = format!("$s = New-Object -ComObject WScript.Shell; if ($s.AppActivate({pid})) {{ 'ok' }}");
            return Ok(run("powershell", &["-NoProfile", "-NonInteractive", "-Command", &script])?.contains("ok"));
        }
        if cfg!(target_os = "macos") {
            let script = format!("tell application \"System Events\" to set frontmost of (first process whose unix id is {pid}) to true");
            run("osascript", &["-e", &script])?;
            return Ok(true);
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

/// `run(command...)`: output of the program, killed after 5 seconds.
fn run(program: &str, args: &[&str]) -> std::io::Result<String> {
    let mut child = Command::new(program).args(args).stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped()).spawn()?;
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
