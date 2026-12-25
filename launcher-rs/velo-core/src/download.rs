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
    if sha1.is_none() {
        let _ = std::fs::remove_file(&temp); // an earlier launch's half may be of another version
    }
    let mut resume = Resume::default();
    let mut failures = 0;
    loop {
        let had = part_length(&temp);
        let attempt = download_once(url, &temp, sha1.is_some(), &mut resume, on_bytes).and_then(|_| {
            if let Some(expected) = sha1 {
                if !sha1_of(&temp)?.eq_ignore_ascii_case(expected) {
                    let _ = std::fs::remove_file(&temp);
                    bail!("Checksum mismatch downloading {url} (expected {expected})");
                }
            }
            std::fs::rename(&temp, dest)?;
            Ok(())
        });
        let Err(e) = attempt else {
            if let Some(expected) = sha1 {
                mark_verified(env, dest, expected);
            }
            return Ok(());
        };
        // a slow line gets there piece by piece: only tries that brought nothing count
        failures = if part_length(&temp) > had { 0 } else { failures + 1 };
        if failures >= if resume.refused { 2 } else { 4 } {
            let _ = std::fs::remove_file(&temp);
            return Err(e);
        }
        if failures > 0 && !resume.refused {
            std::thread::sleep(Duration::from_millis(300 << failures));
        }
    }
}

fn part_length(temp: &Path) -> u64 {
    std::fs::metadata(temp).map_or(0, |m| m.len())
}

/// What the tries of one file learn about its server.
#[derive(Default)]
struct Resume {
    /// The server's name for this exact file: without a checksum, only the same one may be continued.
    etag: Option<String>,
    /// It starts over instead of continuing: the next try gets the time to finish in one go.
    whole_only: bool,
    /// It answered, with an error: trying again rarely helps.
    refused: bool,
}

static TRANSFERRED: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// Bytes that really came over the network since the start (`on_bytes` also counts files that were there already).
pub fn transferred() -> u64 {
    TRANSFERRED.load(Ordering::Relaxed)
}

/// One try, continuing the `.part` file when there is one. BUG-260: a file that took longer than the two minutes began
/// again from zero each time, and the launch failed with "timeout: global".
fn download_once(url: &str, temp: &Path, checked: bool, resume: &mut Resume, on_bytes: &(dyn Fn(u64) + Sync)) -> Result<()> {
    let had = part_length(temp);
    let continuing = had > 0 && !resume.whole_only && (checked || resume.etag.is_some());
    let mut request = downloads().get(url);
    if continuing {
        request = request.header("Range", format!("bytes={had}-"));
        if let Some(etag) = &resume.etag {
            request = request.header("If-Range", etag);
        }
    }
    let response = if resume.whole_only {
        request.config().timeout_global(Some(Duration::from_secs(3600))).build().call()
    } else {
        request.call()
    };
    let response = response.with_context(|| format!("downloading {url}"))?;
    let status = response.status().as_u16();
    resume.refused = status >= 400 && status != 416 && status != 429 && status < 500;
    if status == 416 {
        // the half is longer than the file: not ours
        let _ = std::fs::remove_file(temp);
    }
    if status >= 400 {
        bail!("HTTP {status} downloading {url}");
    }
    let header = |name: &str| response.headers().get(name).and_then(|v| v.to_str().ok()).map(str::to_string);
    let from = header("content-range").and_then(|r| r.strip_prefix("bytes ")?.split('-').next()?.parse::<u64>().ok());
    let append = continuing && status == 206 && from == Some(had);
    if status == 206 && !append {
        let _ = std::fs::remove_file(temp);
        bail!("The server sent another part than asked for of {url}");
    }
    resume.whole_only = continuing && !append;
    resume.etag = header("etag").filter(|e| !e.starts_with("W/"));
    let mut input = response.into_body().into_reader();
    let mut out = if append { std::fs::OpenOptions::new().append(true).open(temp)? } else { std::fs::File::create(temp)? };
    let mut buffer = vec![0u8; 16 * 1024];
    loop {
        let read = input.read(&mut buffer).with_context(|| format!("downloading {url}"))?;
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

    /// A server that sends at most `chunk` bytes of the file, then hangs up. Returns its address and the ranges asked for.
    fn dropping_server(file: Vec<u8>, chunk: usize, ranges: bool) -> (String, std::sync::Arc<Mutex<Vec<String>>>) {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/file.jar", listener.local_addr().unwrap());
        let asked = std::sync::Arc::new(Mutex::new(Vec::new()));
        let log = asked.clone();
        std::thread::spawn(move || {
            for stream in listener.incoming() {
                let mut stream = stream.unwrap();
                let mut seen = [0u8; 4096];
                let n = stream.read(&mut seen).unwrap_or(0);
                let request = String::from_utf8_lossy(&seen[..n]).to_lowercase();
                let range = request.lines().find_map(|l| l.strip_prefix("range: bytes=")).map(str::to_string);
                let from: usize = range.as_deref().filter(|_| ranges).map_or(0, |r| r.trim_end_matches('-').parse().unwrap());
                log.lock().unwrap().push(range.unwrap_or_default());
                let head = if from > 0 {
                    format!("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {from}-{}/{}\r\n", file.len() - 1, file.len())
                } else {
                    "HTTP/1.1 200 OK\r\n".into()
                };
                let _ = stream.write_all(format!("{head}ETag: \"a\"\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", file.len() - from).as_bytes());
                let _ = stream.write_all(&file[from..file.len().min(from + chunk)]);
            }
        });
        (url, asked)
    }

    fn test_env(name: &str) -> Env {
        let root = std::env::temp_dir().join(format!("velo-download-{}-{name}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        Env {
            app_version: "1".into(),
            dev: true,
            root: root.join("dev"),
            shared_root: root.join("shared"),
            resources: root.join("resources"),
            java_home: PathBuf::from("/nonexistent"),
            java_feature: 25,
        }
    }

    /// BUG-260: a connection that breaks again and again still gets the file, without starting over.
    #[test]
    fn a_breaking_connection_continues_where_it_was() {
        let file: Vec<u8> = (0..200_000u32).map(|i| (i * 7 % 251) as u8).collect();
        let sha1: String = Sha1::digest(&file).iter().map(|b| format!("{b:02x}")).collect();
        for (name, sha1) in [("sha1", Some(sha1.as_str())), ("etag", None)] {
            let (url, asked) = dropping_server(file.clone(), 30_000, true);
            let env = test_env(name);
            let dest = env.root.join("file.jar");
            let counted = std::sync::atomic::AtomicU64::new(0);
            ensure(&env, &url, &dest, sha1, 0, &|n| {
                counted.fetch_add(n, Ordering::Relaxed);
            })
            .unwrap();
            assert_eq!(std::fs::read(&dest).unwrap(), file);
            assert_eq!(counted.into_inner(), 200_000, "nothing is fetched twice");
            assert_eq!(asked.lock().unwrap().len(), 7);
            assert!(!env.root.join("file.jar.part").exists());
        }
    }

    #[test]
    fn a_server_that_never_finishes_ends_in_an_error() {
        let (url, _) = dropping_server(vec![1; 5000], 0, false);
        let env = test_env("never");
        assert!(ensure(&env, &url, &env.root.join("x"), None, 0, &|_| {}).is_err());
    }
}
