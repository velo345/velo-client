//! `launch/FolderAccess`: ask for the permission to write a folder, instead of failing.

use crate::log;
use crate::platform::Os;
use std::error::Error;
use std::io::ErrorKind;
use std::path::Path;
use std::time::{Duration, Instant};

/// "Not allowed / in use" rather than a network or disk problem.
pub fn is_permission_problem(error: &(dyn Error + 'static)) -> bool {
    std::iter::successors(Some(error), |e| (*e).source()).take(32).any(|t| {
        if t.downcast_ref::<std::io::Error>()
            .is_some_and(|e| matches!(e.kind(), ErrorKind::PermissionDenied | ErrorKind::ReadOnlyFilesystem | ErrorKind::ResourceBusy))
        {
            return true;
        }
        let message = t.to_string().to_lowercase();
        ["access is denied", "permission denied", "operation not permitted", "being used by another process"].iter().any(|k| message.contains(k))
    })
}

/// The command that shows the system's permission prompt and gives `user` the folder.
pub fn grant_command(os: Os, dir: &str, user: &str) -> Vec<String> {
    let parts = |p: &[&str]| p.iter().map(|s| s.to_string()).collect::<Vec<_>>();
    match os {
        Os::Windows => {
            let ps = format!(
                "try {{ $p = Start-Process -FilePath 'icacls.exe' -ArgumentList '\"{}\" /grant \"{}:(OI)(CI)F\" /T /C /Q' -Verb RunAs -WindowStyle \
                 Hidden -Wait -PassThru; exit $p.ExitCode }} catch {{ exit 1223 }}",
                dir.replace('\'', "''"),
                user.replace('\'', "''")
            );
            let mut out = parts(&["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand"]);
            out.push(crate::update_service::encoded_command(&ps));
            out
        }
        Os::Mac { .. } => {
            let quoted = dir.replace('\'', "'\\\\''");
            let script = format!("do shell script \"chown -R {user} '{quoted}' && chmod -R u+rwX '{quoted}'\" with administrator privileges");
            parts(&["osascript", "-e", &script])
        }
        Os::Linux { .. } => parts(&["pkexec", "sh", "-c", "chown -R \"$1\" \"$2\" && chmod -R u+rwX \"$2\"", "sh", user, dir]),
    }
}

/// The signed-in user's name as Java's `user.name` / `%USERDOMAIN%\%USERNAME%`.
pub fn user_name(os: Os) -> String {
    let var = |n: &str| std::env::var(n).unwrap_or_default();
    if os.is_windows() {
        let user = format!("{}\\{}", var("USERDOMAIN"), var("USERNAME"));
        return user.strip_prefix('\\').map(str::to_string).unwrap_or(user);
    }
    #[cfg(unix)]
    {
        // SAFETY: getpwuid_r writes into the buffer we pass
        unsafe {
            let mut record: libc::passwd = std::mem::zeroed();
            let mut result = std::ptr::null_mut();
            let mut buffer = vec![0 as libc::c_char; 16 * 1024];
            if libc::getpwuid_r(libc::getuid(), &mut record, buffer.as_mut_ptr(), buffer.len(), &mut result) == 0 && !result.is_null() {
                return std::ffi::CStr::from_ptr(record.pw_name).to_string_lossy().into_owned();
            }
        }
    }
    var("USER")
}

/// Gives this user full control of `folder` after the system's permission prompt. Blocks until the prompt was
/// answered (max 2 minutes). True when it worked.
pub fn grant(folder: &Path) -> bool {
    let dir = std::path::absolute(folder).unwrap_or_else(|_| folder.to_path_buf()).display().to_string();
    let os = Os::current();
    let command = grant_command(os, &dir, &user_name(os));
    let outcome = (|| -> std::io::Result<Option<i32>> {
        let mut process = crate::system::System::spawn(&crate::system::Real, &command)?;
        let until = Instant::now() + Duration::from_secs(120);
        while Instant::now() < until {
            if let Some(code) = process.exit_code() {
                return Ok(Some(code));
            }
            std::thread::sleep(Duration::from_millis(200));
        }
        Ok(None)
    })();
    match outcome {
        Ok(Some(code)) => {
            let granted = if code == 0 { "granted".to_string() } else { format!("not granted (exit {code})") };
            log::info(format!("Folder access for {dir}: {granted}"));
            code == 0
        }
        // the prompt was left open
        Ok(None) => false,
        Err(e) => {
            log::info(format!("Folder access for {dir} couldn't be asked for: {e}"));
            false
        }
    }
}
