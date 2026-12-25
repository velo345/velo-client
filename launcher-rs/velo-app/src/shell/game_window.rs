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
            return Ok(if os.is_mac() { !output.contains("error") } else { output.contains("ok") });
        }
        // each tool may be missing: the next way is tried
        let found = run("xdotool", &["search", "--pid", &pid.to_string()]).unwrap_or_default();
        if let Some(id) = found.split_whitespace().last().filter(|id| id.bytes().all(|b| b.is_ascii_digit())) {
            run("xdotool", &["windowactivate", id])?;
            return Ok(true);
        }
        for line in run("wmctrl", &["-lp"]).unwrap_or_default().lines() {
            let cols: Vec<&str> = line.split_whitespace().collect();
            if cols.len() > 2 && cols[2] == pid.to_string() {
                run("wmctrl", &["-ia", cols[0]])?;
                return Ok(true);
            }
        }
        // KDE (Wayland too) without those tools: a one-off KWin script. It reports nothing back, so this stays
        // unconfirmed and the launcher steps aside as well.
        kwin_activate(pid)?;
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

fn kwin_activate(pid: u32) -> std::io::Result<()> {
    let name = format!("velo-show-{pid}");
    let dir = std::env::var_os("XDG_RUNTIME_DIR").map(std::path::PathBuf::from).unwrap_or_else(std::env::temp_dir);
    let file = dir.join(format!("{name}.js"));
    std::fs::write(&file, kwin_script(pid))?;
    let call = |path: &str, method: &str, args: &[&str]| {
        let mut all = vec!["--session", "--print-reply", "--dest=org.kde.KWin", path, method];
        all.extend_from_slice(args);
        run("dbus-send", &all)
    };
    let script = format!("string:{}", file.display());
    let name = format!("string:{name}");
    call("/Scripting", "org.kde.kwin.Scripting.loadScript", &[&script, &name])?;
    call("/Scripting", "org.kde.kwin.Scripting.start", &[])?;
    std::thread::sleep(Duration::from_millis(300));
    call("/Scripting", "org.kde.kwin.Scripting.unloadScript", &[&name])?;
    let _ = std::fs::remove_file(file);
    Ok(())
}

fn kwin_script(pid: u32) -> String {
    format!(
        "var all = workspace.windowList ? workspace.windowList() : workspace.clientList();\n\
         for (var i = 0; i < all.length; i++) {{\n\
         var w = all[i];\n\
         if (w.pid === {pid} && w.normalWindow) {{ w.minimized = false; if ('activeWindow' in workspace) workspace.activeWindow = w; else workspace.activeClient = w; }}\n\
         }}\n"
    )
}

/// The command that brings the process's window forward: PowerShell's `AppActivate` on Windows, System Events on
/// macOS, the first `xdotool` step on Linux (which goes on with `windowactivate`, or `wmctrl`, in `focus`).
pub fn first_command(os: Os, pid: u32) -> Vec<String> {
    let parts = |p: &[&str]| p.iter().map(|s| s.to_string()).collect::<Vec<_>>();
    match os {
        Os::Windows => {
            // a minimized window is restored first: AppActivate alone leaves it in the taskbar
            let script = format!(
                "$h = (Get-Process -Id {pid}).MainWindowHandle; $u = Add-Type -Name W -Namespace V -PassThru -MemberDefinition '[DllImport(\"user32.dll\")] public static extern bool IsIconic(System.IntPtr h); [DllImport(\"user32.dll\")] public static extern bool ShowWindowAsync(System.IntPtr h, int c);'; if ($u::IsIconic($h)) {{ [void]$u::ShowWindowAsync($h, 9) }}; $s = New-Object -ComObject WScript.Shell; if ($s.AppActivate({pid})) {{ 'ok' }}"
            );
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
