//! `Connectivity`: online or offline for the whole launcher.

use crate::http::{ErrorKind, HttpError};
use std::error::Error;
use std::net::{TcpStream, ToSocketAddrs};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use velo_core::log;

const PROBES: [(&str, u16); 3] = [("api.modrinth.com", 443), ("sessionserver.mojang.com", 443), ("api.velo-client.com", 443)];
const CHECK_EVERY: Duration = Duration::from_secs(15);

type Listener = Arc<dyn Fn() + Send + Sync>;

#[derive(Default)]
pub struct Connectivity {
    offline: AtomicBool,
    watching: AtomicBool,
    listeners: Mutex<Vec<Listener>>,
}

impl Connectivity {
    pub fn new() -> Arc<Connectivity> {
        Arc::new(Connectivity::default())
    }

    pub fn offline(&self) -> bool {
        self.offline.load(Ordering::SeqCst)
    }

    /// Called (on any thread) whenever online / offline flips.
    pub fn on_change(&self, listener: impl Fn() + Send + Sync + 'static) {
        self.listeners.lock().unwrap_or_else(|e| e.into_inner()).push(Arc::new(listener));
    }

    /// Something failed: if it was the network, the launcher is offline until a check gets through again.
    pub fn report_failure(self: &Arc<Self>, error: &(dyn Error + 'static)) {
        if is_network(error) {
            self.set(true);
        }
    }

    pub fn report_success(self: &Arc<Self>) {
        self.set(false);
    }

    /// Checks right now (blocking, a few seconds at most) and returns whether anything answered.
    pub fn check_now(self: &Arc<Self>) -> bool {
        for (host, port) in PROBES {
            let Some(address) = (host, port).to_socket_addrs().ok().and_then(|mut a| {
                let all: Vec<_> = a.by_ref().collect();
                all.iter().find(|a| a.is_ipv4()).or_else(|| all.first()).copied()
            }) else {
                continue;
            };
            if TcpStream::connect_timeout(&address, Duration::from_secs(3)).is_ok() {
                self.set(false);
                return true;
            }
        }
        self.set(true);
        false
    }

    fn set(self: &Arc<Self>, now_offline: bool) {
        if self.offline.swap(now_offline, Ordering::SeqCst) == now_offline {
            return;
        }
        log::info(if now_offline { "Connectivity: offline" } else { "Connectivity: back online" });
        if now_offline {
            self.start_watcher();
        }
        let listeners: Vec<Listener> = self.listeners.lock().unwrap_or_else(|e| e.into_inner()).clone();
        for listener in listeners {
            if std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| listener())).is_err() {
                log::info("Connectivity listener failed");
            }
        }
    }

    fn start_watcher(self: &Arc<Self>) {
        if self.watching.swap(true, Ordering::SeqCst) {
            return;
        }
        let this = Arc::clone(self);
        let _ = std::thread::Builder::new().name("velo-connectivity".into()).spawn(move || {
            while this.offline() {
                std::thread::sleep(CHECK_EVERY);
                this.check_now();
            }
            this.watching.store(false, Ordering::SeqCst);
        });
    }
}

fn chain<'a>(error: &'a (dyn Error + 'static)) -> impl Iterator<Item = &'a (dyn Error + 'static)> {
    let mut next = Some(error);
    std::iter::from_fn(move || {
        let current = next?;
        next = current.source();
        Some(current)
    })
}

/// True for "no connection / host unreachable / timed out", false for real answers (a rejected sign-in...).
pub fn is_network(error: &(dyn Error + 'static)) -> bool {
    chain(error).any(|e| {
        if let Some(http) = e.downcast_ref::<HttpError>() {
            if http.is_network() || http.kind == ErrorKind::Reset {
                return true;
            }
        }
        let message = e.to_string();
        message.starts_with("Network error talking to") || message.contains("Connection reset") || message.contains("Network is unreachable")
    })
}

/// True only when Microsoft itself refused the saved refresh token: then the account really has to sign in again.
pub fn account_dead(error: &(dyn Error + 'static)) -> bool {
    chain(error).any(|e| {
        let m = e.to_string();
        m.contains("Refresh token rejected")
            && (m.contains("invalid_grant") || m.contains("interaction_required") || m.contains("consent_required"))
    })
}

/// A sign-in failure that says nothing about the account: no connection, or the service is down.
pub fn keep_account(error: &(dyn Error + 'static)) -> bool {
    if is_network(error) {
        return true;
    }
    // 5xx: the service is down; 429: rate limited. Neither means the account is bad.
    chain(error).any(|e| {
        let m = e.to_string();
        let Some(rest) = m.strip_prefix("HTTP ") else { return false };
        let Some((code, rest)) = rest.split_once(' ') else { return false };
        rest.starts_with("from ")
            && code.len() == 3
            && code.chars().all(|c| c.is_ascii_digit())
            && (code.starts_with('5') || code == "429")
    })
}
