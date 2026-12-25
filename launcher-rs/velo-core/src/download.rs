//! `launch/Downloader` and `VerifiedFileIndex`, plus the HTTP calls the launch needs.

use crate::env::Env;
use anyhow::{anyhow, bail, Context, Result};
use sha1::{Digest, Sha1};
use std::collections::HashMap;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, UNIX_EPOCH};

/// At most this many downloads in flight: thousands of assets at once got connections reset.
const CONCURRENT: usize = 24;

/// What Java's HttpClient sends when the code sets no User-Agent of its own.
static USER_AGENT: OnceLock<String> = OnceLock::new();

pub fn set_java_version(version: &str) {
    let _ = USER_AGENT.set(format!("Java-http-client/{version}"));
}

/// Debug builds only (gate/flows, gate/net): `GATE_CA=<pem>` makes the fake internet's certificate authority the only
/// one trusted. A release build has no such code.
#[cfg(debug_assertions)]
pub fn gate_tls() -> Option<ureq::tls::TlsConfig> {
    static CA: OnceLock<Option<Vec<u8>>> = OnceLock::new();
    let pem = CA.get_or_init(|| std::env::var_os("GATE_CA").and_then(|p| std::fs::read(p).ok())).as_ref()?;
    let ca = ureq::tls::Certificate::from_pem(pem).ok()?;
    Some(ureq::tls::TlsConfig::builder().root_certs(ureq::tls::RootCerts::new_with_certs(&[ca])).build())
}

/// Requests go out with the headers Java's client sends: its User-Agent, no Accept, no Accept-Encoding.
pub fn agent(timeout: Duration) -> ureq::Agent {
    agent_keeping(timeout, 3)
}

/// One agent for every file download: thousands of small assets come from the same few hosts, and a fresh agent each
/// time meant a new TCP and TLS handshake per file.
fn downloads() -> &'static ureq::Agent {
    static AGENT: OnceLock<ureq::Agent> = OnceLock::new();
    AGENT.get_or_init(|| agent_keeping(Duration::from_secs(120), 16))
}

fn agent_keeping(timeout: Duration, idle_per_host: usize) -> ureq::Agent {
    let config = ureq::Agent::config_builder()
        .user_agent(USER_AGENT.get_or_init(|| "Java-http-client/25".into()).as_str())
        .accept("")
        .accept_encoding("")
        .timeout_connect(Some(Duration::from_secs(15)))
        .timeout_global(Some(timeout))
        .http_status_as_error(false)
        .max_idle_connections(64)
        .max_idle_connections_per_host(idle_per_host);
    #[cfg(debug_assertions)]
    let config = match gate_tls() {
        Some(tls) => config.tls_config(tls),
        None => config,
    };
    config.build().into()
}

pub fn get_text(url: &str, timeout: Duration) -> Result<String> {
    let mut response = agent(timeout).get(url).call().with_context(|| format!("fetching {url}"))?;
    let status = response.status().as_u16();
    if status >= 400 {
        bail!("HTTP {status} fetching {url}");
    }
    Ok(response.body_mut().with_config().limit(64 * 1024 * 1024).read_to_string()?)
}

pub fn get_json(url: &str) -> Result<serde_json::Value> {
    Ok(serde_json::from_str(&get_text(url, Duration::from_secs(20))?)?)
}

pub fn sha1_of(file: &Path) -> std::io::Result<String> {
    let mut digest = Sha1::new();
    let mut input = std::fs::File::open(file)?;
    let mut buffer = vec![0u8; 64 * 1024];
    loop {
        let read = input.read(&mut buffer)?;
        if read == 0 {
            break;
        }
        digest.update(&buffer[..read]);
    }
    Ok(digest.finalize().iter().map(|b| format!("{b:02x}")).collect())
}

/// Files already verified, with the size and time they had then, so they aren't hashed again each launch.
#[derive(Default)]
struct Index {
    entries: HashMap<String, String>,
    file: PathBuf,
    dirty: bool,
}

fn index(env: &Env) -> &'static Mutex<Index> {
    static INDEX: OnceLock<Mutex<Index>> = OnceLock::new();
    INDEX.get_or_init(|| {
        let file = env.root.join("cache").join("verified-files.tsv");
        let entries = std::fs::read_to_string(&file)
            .unwrap_or_default()
            .lines()
            .filter_map(|l| l.split_once('\t'))
            .filter(|(k, _)| !k.is_empty())
            .map(|(k, v)| (k.to_string(), v.to_string()))
            .collect();
        Mutex::new(Index { entries, file, dirty: false })
    })
}

fn stamp(meta: &std::fs::Metadata, sha1: &str) -> String {
    let millis = meta.modified().ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map_or(0, |d| d.as_millis());
    format!("{}|{millis}|{}", meta.len(), sha1.to_lowercase())
}

fn mark_verified(env: &Env, path: &Path, sha1: &str) {
    if let Ok(meta) = std::fs::metadata(path) {
        let mut index = index(env).lock().unwrap_or_else(|e| e.into_inner());
        index.entries.insert(path.display().to_string(), stamp(&meta, sha1));
        index.dirty = true;
    }
}

pub fn save_verified_index(env: &Env) {
    let mut index = index(env).lock().unwrap_or_else(|e| e.into_inner());
    if !index.dirty {
        return;
    }
    let text: String = index.entries.iter().map(|(k, v)| format!("{k}\t{v}\n")).collect();
    let temp = index.file.with_file_name("verified-files.tsv.tmp");
    let _ = std::fs::create_dir_all(index.file.parent().unwrap_or(Path::new(".")));
    if std::fs::write(&temp, text).and_then(|_| std::fs::rename(&temp, &index.file)).is_ok() {
        index.dirty = false;
    }
}

fn matches(env: &Env, file: &Path, sha1: Option<&str>, size: i64) -> bool {
    let Ok(meta) = std::fs::metadata(file) else {
        return false;
    };
    if size >= 0 && meta.len() != size as u64 {
        return false;
    }
    let Some(sha1) = sha1 else {
        return true;
    };
    if index(env).lock().unwrap_or_else(|e| e.into_inner()).entries.get(&file.display().to_string()) == Some(&stamp(&meta, sha1)) {
        return true;
    }
    let ok = sha1_of(file).is_ok_and(|have| have.eq_ignore_ascii_case(sha1));
    if ok {
        mark_verified(env, file, sha1);
    }
    ok
}

/// Leaves a file that already has the expected size and checksum; downloads and verifies it otherwise (two tries).
/// `on_bytes` gets the number of new bytes read or skipped.
pub fn ensure(env: &Env, url: &str, dest: &Path, sha1: Option<&str>, size: i64, on_bytes: &(dyn Fn(u64) + Sync)) -> Result<()> {
    if matches(env, dest, sha1, size) {
        on_bytes(std::fs::metadata(dest)?.len());
        return Ok(());
    }
    let parent = dest.parent().ok_or_else(|| anyhow!("no parent for {}", dest.display()))?;
    std::fs::create_dir_all(parent)?;
    let mut name = dest.file_name().ok_or_else(|| anyhow!("no file name"))?.to_os_string();
    name.push(".part");
    let temp = parent.join(name);
    let mut last = anyhow!("not tried");
    for _ in 0..2 {
        let attempt = download_once(url, &temp, on_bytes).and_then(|_| {
            if let Some(expected) = sha1 {
                if !sha1_of(&temp)?.eq_ignore_ascii_case(expected) {
                    bail!("Checksum mismatch downloading {url} (expected {expected})");
                }
            }
            std::fs::rename(&temp, dest)?;
            Ok(())
        });
        match attempt {
            Ok(()) => {
                if let Some(expected) = sha1 {
                    mark_verified(env, dest, expected);
                }
                return Ok(());
            }
            Err(e) => {
                last = e;
                let _ = std::fs::remove_file(&temp);
            }
        }
    }
    Err(last)
}

static TRANSFERRED: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// Bytes that really came over the network since the start (`on_bytes` also counts files that were there already).
pub fn transferred() -> u64 {
    TRANSFERRED.load(Ordering::Relaxed)
}

fn download_once(url: &str, temp: &Path, on_bytes: &(dyn Fn(u64) + Sync)) -> Result<()> {
    let response = downloads().get(url).call().with_context(|| format!("downloading {url}"))?;
    let status = response.status().as_u16();
    if status >= 400 {
        bail!("HTTP {status} downloading {url}");
    }
    let mut input = response.into_body().into_reader();
    let mut out = std::fs::File::create(temp)?;
    let mut buffer = vec![0u8; 16 * 1024];
    loop {
        let read = input.read(&mut buffer)?;
        if read == 0 {
            return Ok(());
        }
        out.write_all(&buffer[..read])?;
        TRANSFERRED.fetch_add(read as u64, Ordering::Relaxed);
        on_bytes(read as u64);
    }
}

/// Runs `job` for every item on a bounded pool; the first error wins.
pub fn parallel<T: Sync>(items: &[T], job: impl Fn(&T) -> Result<()> + Sync) -> Result<()> {
    let next = AtomicUsize::new(0);
    let failed: Mutex<Option<anyhow::Error>> = Mutex::new(None);
    std::thread::scope(|scope| {
        for _ in 0..CONCURRENT.min(items.len()) {
            scope.spawn(|| loop {
                let Some(item) = items.get(next.fetch_add(1, Ordering::Relaxed)) else {
                    break;
                };
                if let Err(e) = job(item) {
                    failed.lock().unwrap_or_else(|p| p.into_inner()).get_or_insert(e);
                }
            });
        }
    });
    match failed.into_inner().unwrap_or_else(|p| p.into_inner()) {
        Some(e) => Err(e),
        None => Ok(()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn headers_like_java() {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/x", listener.local_addr().unwrap());
        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let mut seen = [0u8; 4096];
            let n = stream.read(&mut seen).unwrap();
            stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok").unwrap();
            String::from_utf8_lossy(&seen[..n]).to_lowercase()
        });
        assert_eq!(get_text(&url, Duration::from_secs(5)).unwrap(), "ok");
        let request = server.join().unwrap();
        assert!(request.contains("user-agent: java-http-client/"), "{request}");
        assert!(!request.contains("accept"), "{request}");
    }
}
