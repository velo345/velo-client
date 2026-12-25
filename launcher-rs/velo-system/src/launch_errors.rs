//! `launch/LaunchErrors`: what really stopped an install or launch, in words for the player.

use std::error::Error;
use std::io::{self, ErrorKind};
use std::path::{Path, PathBuf};

/// `ours`: false = something on the player's side, so the dialog doesn't offer a bug report first.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Explained {
    pub title: String,
    pub message: String,
    pub ours: bool,
}

/// Java's `FileSystemException`: an I/O error that knows its file.
#[derive(Debug)]
pub struct FileError {
    pub file: PathBuf,
    pub source: io::Error,
}

impl std::fmt::Display for FileError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}: {}", self.file.display(), self.source)
    }
}

impl Error for FileError {
    fn source(&self) -> Option<&(dyn Error + 'static)> {
        Some(&self.source)
    }
}

fn explained(title: &str, message: String, ours: bool) -> Explained {
    Explained { title: title.into(), message, ours }
}

fn io_of<'a>(t: &'a (dyn Error + 'static)) -> Option<&'a io::Error> {
    if let Some(e) = t.downcast_ref::<io::Error>() {
        return Some(e);
    }
    match crate::connectivity::ureq_of(t) {
        Some(ureq::Error::Io(e)) => Some(e),
        _ => None,
    }
}

fn is_network(t: &(dyn Error + 'static), msg: &str) -> bool {
    if matches!(
        crate::connectivity::ureq_of(t),
        Some(ureq::Error::HostNotFound | ureq::Error::ConnectionFailed | ureq::Error::Timeout(_) | ureq::Error::Tls(_) | ureq::Error::Rustls(_))
    ) {
        return true;
    }
    if io_of(t).is_some_and(|e| {
        crate::connectivity::io_kind_is_network(e.kind()) || matches!(e.kind(), ErrorKind::ConnectionReset | ErrorKind::ConnectionAborted)
    }) {
        return true;
    }
    [
        "connection reset",
        "timed out",
        "premature eof",
        "received no bytes",
        "goaway",
        "connection closed",
        // the Rust spellings of the same failures
        "peer disconnected",
        "failed to lookup address information",
    ]
    .iter()
    .any(|k| msg.contains(k))
}

pub fn explain(error: &(dyn Error + 'static)) -> Explained {
    let chain: Vec<&(dyn Error + 'static)> = std::iter::successors(Some(error), |e| (*e).source()).take(32).collect();
    for t in &chain {
        let t = *t;
        let msg = t.to_string().to_lowercase();
        let kind = io_of(t).map(io::Error::kind);
        if kind == Some(ErrorKind::OutOfMemory) {
            return explained(
                "Your PC ran out of memory",
                "Windows / Linux couldn't give the launcher more memory. Close the browser and other programs, then press Play again.".into(),
                false,
            );
        }
        if disk_full(&msg) || kind == Some(ErrorKind::StorageFull) {
            return explained(
                "Your disk is full",
                "There's no space left to install Minecraft. Free up a few GB (empty the recycle bin, delete old downloads) and press Play again."
                    .into(),
                false,
            );
        }
        if is_network(t, &msg) {
            return explained(
                "Your internet connection dropped",
                format!(
                    "The download stopped because the connection to {} was lost or too slow. Check your internet (Wi-Fi, VPN, firewall) and press \
                     Play again - finished files are kept, it continues where it stopped.",
                    host(&msg, &chain)
                ),
                false,
            );
        }
        if kind == Some(ErrorKind::PermissionDenied)
            || msg.contains("being used by another process")
            || msg.contains("access is denied")
            || msg.contains("zugriff verweigert")
        {
            return explained(
                "A file is locked",
                format!(
                    "Windows or an antivirus is blocking {}. Close other Minecraft windows, add the VeloClient folder to your antivirus exceptions, \
                     and press Play again.",
                    file_of(&chain)
                ),
                false,
            );
        }
    }
    explained("Couldn't start the game", error.to_string(), true)
}

fn disk_full(msg: &str) -> bool {
    msg.contains("no space left")
        || msg.contains("not enough space")
        || msg.contains("disk full")
        || msg.contains("there is not enough space on the disk")
        || msg.contains("nicht genügend speicherplatz")
}

fn host(message: &str, chain: &[&(dyn Error + 'static)]) -> String {
    static HOST: std::sync::OnceLock<Option<regex::Regex>> = std::sync::OnceLock::new();
    let Some(host) = HOST.get_or_init(|| regex::Regex::new(r"([a-z0-9-]+\.)+(com|net|org|io|gg)").ok()) else {
        return "the download server".into();
    };
    // Rust errors often name the host in the context above the failing one, not in the failure itself
    std::iter::once(message.to_string())
        .chain(chain.iter().map(|e| e.to_string().to_lowercase()))
        .find_map(|m| host.find(&m).map(|f| f.as_str().to_string()))
        .unwrap_or_else(|| "the download server".into())
}

fn file_of(chain: &[&(dyn Error + 'static)]) -> String {
    chain
        .iter()
        .find_map(|e| e.downcast_ref::<FileError>())
        .and_then(|f| f.file.file_name())
        .map_or_else(|| "a game file".into(), |n| n.to_string_lossy().into_owned())
}

/// Refuses to start a download that can't fit.
pub fn require_free_space(dir: &Path, needed: u64) -> anyhow::Result<()> {
    // can't tell (network drive...) - just try
    if let Some(free) = dir.ancestors().find(|p| p.exists()).and_then(|p| fs4::available_space(p).ok()) {
        if free < needed {
            anyhow::bail!("Not enough space left on the disk: {} MB free, about {} MB needed", free / (1024 * 1024), needed / (1024 * 1024));
        }
    }
    Ok(())
}
