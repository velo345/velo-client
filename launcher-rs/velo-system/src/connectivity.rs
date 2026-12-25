//! `Connectivity`: online or offline for the whole launcher.

use crate::log;
use std::error::Error;
use std::io::ErrorKind;
use std::net::{TcpStream, ToSocketAddrs};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

const PROBES: [(&str, u16); 3] = [("api.modrinth.com", 443), ("sessionserver.mojang.com", 443), ("api.velo-client.com", 443)];

type Listener = Arc<dyn Fn() + Send + Sync>;

static LISTENERS: Mutex<Vec<Listener>> = Mutex::new(Vec::new());
static OFFLINE: AtomicBool = AtomicBool::new(false);
static WATCHING: AtomicBool = AtomicBool::new(false);

pub fn offline() -> bool {
    OFFLINE.load(Ordering::SeqCst)
}

/// Called (on any thread) whenever online / offline flips.
pub fn on_change(listener: impl Fn() + Send + Sync + 'static) {
    LISTENERS.lock().unwrap_or_else(|e| e.into_inner()).push(Arc::new(listener));
}

pub fn report_failure(error: &(dyn Error + 'static)) {
    if is_network(error) {
        set(true);
    }
}

pub fn report_success() {
    set(false);
}

/// Blocking, a few seconds at most.
pub fn check_now() -> bool {
    for (host, port) in PROBES {
        let reached = (host, port)
            .to_socket_addrs()
            .ok()
            .and_then(|mut a| a.next())
            .is_some_and(|a| TcpStream::connect_timeout(&a, Duration::from_millis(3000)).is_ok());
        if reached {
            set(false);
            return true;
        }
    }
    set(true);
    false
}

fn chain<'a>(error: &'a (dyn Error + 'static)) -> impl Iterator<Item = &'a (dyn Error + 'static)> {
    std::iter::successors(Some(error), |e| (*e).source()).take(32)
}

pub(crate) fn io_kind_is_network(kind: ErrorKind) -> bool {
    matches!(kind, ErrorKind::ConnectionRefused | ErrorKind::TimedOut | ErrorKind::HostUnreachable | ErrorKind::NetworkUnreachable)
}

/// The ureq error behind `t`: itself, or the one an `io::Error` carries.
pub(crate) fn ureq_of<'a>(t: &'a (dyn Error + 'static)) -> Option<&'a ureq::Error> {
    t.downcast_ref::<ureq::Error>().or_else(|| t.downcast_ref::<std::io::Error>()?.get_ref()?.downcast_ref::<ureq::Error>())
}

/// "No connection / host unreachable / timed out", not a real answer.
pub fn is_network(error: &(dyn Error + 'static)) -> bool {
    for t in chain(error) {
        if let Some(e) = ureq_of(t) {
            match e {
                ureq::Error::HostNotFound | ureq::Error::ConnectionFailed | ureq::Error::Timeout(_) => return true,
                ureq::Error::Io(io) if io_kind_is_network(io.kind()) => return true,
                _ => {}
            }
        }
        if t.downcast_ref::<std::io::Error>().is_some_and(|e| io_kind_is_network(e.kind())) {
            return true;
        }
        let message = t.to_string();
        if message.starts_with("Network error talking to")
            || message.contains("Connection reset")
            || message.contains("Network is unreachable")
            // std's text for an unknown host (Java: UnknownHostException)
            || message.contains("failed to lookup address information")
        {
            return true;
        }
    }
    false
}

/// Only when Microsoft itself refused the saved refresh token does the account have to sign in again.
pub fn account_dead(error: &(dyn Error + 'static)) -> bool {
    chain(error).any(|t| {
        let m = t.to_string();
        m.contains("Refresh token rejected") && ["invalid_grant", "interaction_required", "consent_required"].iter().any(|k| m.contains(k))
    })
}

/// A failure that says nothing about the account: no connection, the service down or rate limiting.
pub fn keep_account(error: &(dyn Error + 'static)) -> bool {
    is_network(error) || chain(error).any(|t| service_unavailable(&t.to_string()))
}

/// Java: `(?s)HTTP (5\d\d|429) from .*` over the whole message.
fn service_unavailable(message: &str) -> bool {
    let Some(rest) = message.strip_prefix("HTTP ") else {
        return false;
    };
    let bytes = rest.as_bytes();
    bytes.len() >= 9
        && (bytes[0] == b'5' && bytes[1].is_ascii_digit() && bytes[2].is_ascii_digit() || &bytes[..3] == b"429")
        && rest[3..].starts_with(" from ")
}

fn set(now_offline: bool) {
    if OFFLINE.swap(now_offline, Ordering::SeqCst) == now_offline {
        return;
    }
    log::info(if now_offline { "Connectivity: offline" } else { "Connectivity: back online" });
    if now_offline {
        start_watcher();
    }
    let listeners = LISTENERS.lock().unwrap_or_else(|e| e.into_inner()).clone();
    for listener in listeners {
        if std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| listener())).is_err() {
            log::info("Connectivity listener: failed");
        }
    }
}

fn start_watcher() {
    if WATCHING.swap(true, Ordering::SeqCst) {
        return;
    }
    std::thread::Builder::new()
        .name("velo-connectivity".into())
        .spawn(|| {
            while offline() {
                std::thread::sleep(Duration::from_secs(15));
                check_now();
            }
            WATCHING.store(false, Ordering::SeqCst);
        })
        .ok();
}
