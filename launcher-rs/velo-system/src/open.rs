//! Opening a web address or a folder with the system's own program (the Java `explorer` / `open` / `xdg-open`
//! `ProcessBuilder`s and `Desktop.browse`). The command is built for any system so a test can look at all three.

use crate::platform::Os;
use std::io;

fn is_web(target: &str) -> bool {
    target.starts_with("http://") || target.starts_with("https://")
}

/// The command that opens `target`. Windows hands web addresses to the URL handler (as `SignInDialog` and `CoinsView`
/// do) and folders and files to Explorer; macOS and Linux have one program for both.
pub fn command(os: Os, target: &str) -> Vec<String> {
    let parts = |p: &[&str]| p.iter().map(|s| s.to_string()).collect::<Vec<_>>();
    match os {
        Os::Windows if is_web(target) => parts(&["rundll32", "url.dll,FileProtocolHandler", target]),
        _ => parts(&[os.opener(), target]),
    }
}

/// Starts the program and doesn't wait for it.
pub fn open(target: &str) -> io::Result<()> {
    let parts = command(Os::current(), target);
    let mut command = std::process::Command::new(&parts[0]);
    velo_core::console::hide(&mut command);
    command.args(&parts[1..]).stdin(std::process::Stdio::null()).stdout(std::process::Stdio::null()).stderr(std::process::Stdio::null());
    command.spawn().map(|_| ())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn what_each_system_runs() {
        let url = "https://velo-client.com/?a=1&b=2";
        assert_eq!(command(Os::Windows, url), ["rundll32", "url.dll,FileProtocolHandler", url]);
        assert_eq!(command(Os::Windows, "C:\\Users\\a\\AppData\\Roaming\\VeloClient"), ["explorer", "C:\\Users\\a\\AppData\\Roaming\\VeloClient"]);
        assert_eq!(command(Os::Mac { arm: true }, url), ["open", url]);
        assert_eq!(command(Os::Mac { arm: false }, "/Users/a/.velo-client"), ["open", "/Users/a/.velo-client"]);
        assert_eq!(command(Os::Linux { arm: false }, url), ["xdg-open", url]);
    }
}
