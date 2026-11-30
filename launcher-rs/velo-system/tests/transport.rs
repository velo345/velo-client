//! The real HTTP transport against local servers: redirect + resume, error classification, a stalled download.

use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use velo_core::env::Env;
use velo_system::http::{Http, Ureq};
use velo_system::server::Offline;
use velo_system::update_service::{sha256, Asset, Install, Updater};
use velo_system::{connectivity, launch_errors};

/// Answers each connection with `reply(request)`; keeps it open for `hold` afterwards.
fn serve(hold: Duration, reply: impl Fn(&str) -> Vec<u8> + Send + Sync + 'static) -> (String, Arc<Mutex<Vec<String>>>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let base = format!("http://{}", listener.local_addr().unwrap());
    let seen = Arc::new(Mutex::new(Vec::new()));
    let log = seen.clone();
    let reply = Arc::new(reply);
    std::thread::spawn(move || {
        for socket in listener.incoming() {
            let Ok(mut socket) = socket else { return };
            let (reply, log) = (reply.clone(), log.clone());
            std::thread::spawn(move || {
                let mut buffer = [0u8; 4096];
                let n = socket.read(&mut buffer).unwrap_or(0);
                let request = String::from_utf8_lossy(&buffer[..n]).into_owned();
                log.lock().unwrap().push(request.clone());
                let _ = socket.write_all(&reply(&request));
                let _ = socket.flush();
                std::thread::sleep(hold);
            });
        }
    });
    (base, seen)
}

fn answer(status: &str, headers: &str, body: &[u8], length: usize) -> Vec<u8> {
    let mut out = format!("HTTP/1.1 {status}\r\nContent-Length: {length}\r\nConnection: close\r\n{headers}\r\n").into_bytes();
    out.extend_from_slice(body);
    out
}

fn updater(name: &str) -> Updater {
    let root = std::path::Path::new(env!("CARGO_TARGET_TMPDIR")).join(format!("velo-system-transport-{}-{name}", std::process::id()));
    let _ = std::fs::remove_dir_all(&root);
    std::fs::create_dir_all(&root).unwrap();
    let mut env = Env::new("1.6.1.5".into(), false, root.join("resources"), root.join("nojava"));
    env.root = root.clone();
    let mut u = Updater::new(Arc::new(env), Some(Install { exe: root.join("x"), hop: None }), Arc::new(Offline));
    u.pause_scale = 0.0;
    u
}

#[test]
fn resumes_through_a_redirect() {
    let body: Vec<u8> = (0..300_000u32).map(|i| (i % 251) as u8).collect();
    let file = body.clone();
    let (base, seen) = serve(Duration::ZERO, move |request| {
        if request.starts_with("GET /first ") {
            return answer("302 Found", "Location: /second\r\n", b"", 0);
        }
        let from = request
            .lines()
            .find_map(|l| l.to_ascii_lowercase().strip_prefix("range: bytes=").map(|r| r.trim_end_matches('-').parse::<usize>().unwrap()))
            .unwrap_or(0);
        let rest = &file[from..];
        let status = if from > 0 { "206 Partial Content" } else { "200 OK" };
        answer(status, "", rest, rest.len())
    });
    let u = updater("resume");
    let target = u.env.root.join("done.bin");
    std::fs::write(u.env.root.join("done.bin.part"), &body[..100_000]).unwrap();
    let asset = Asset { name: "f".into(), url: format!("{base}/first"), size: body.len() as i64, sha256: Some(sha256(&body)), updated_at: 0, id: 1 };
    let last = Mutex::new(None);
    u.download_asset(&asset, &target, &|t| *last.lock().unwrap() = Some(t.clone())).unwrap();
    assert_eq!(std::fs::read(&target).unwrap(), body);
    let seen = seen.lock().unwrap();
    assert_eq!(seen.len(), 2, "one redirect, one download: {seen:?}");
    assert!(seen.iter().all(|r| r.to_ascii_lowercase().contains("range: bytes=100000-")), "the range survives the redirect: {seen:?}");
    assert!(seen[1].contains("VeloClientLauncher/1.6.1.5"), "{}", seen[1]);
    assert_eq!(last.lock().unwrap().as_ref().map(|t| (t.done, t.total)), Some((300_000, 300_000)));
}

#[test]
fn real_network_failures_are_read_as_network_failures() {
    // a port nobody listens on
    let port = TcpListener::bind("127.0.0.1:0").unwrap().local_addr().unwrap().port();
    let refused = Ureq.get(&format!("http://127.0.0.1:{port}/x"), &[], Duration::from_secs(5)).err().expect("refused");
    // a name that can't exist
    let unknown = Ureq.get("http://velo-gate.invalid/x", &[], Duration::from_secs(15)).err().expect("unknown host");
    // a server that never answers
    let (silent, _) = serve(Duration::from_secs(5), |_| Vec::new());
    let timeout = Ureq.get(&silent, &[], Duration::from_millis(300)).err().expect("timeout");
    // the same through velo-core's downloader
    let u = updater("core");
    let core = velo_core::download::ensure(&u.env, &format!("http://127.0.0.1:{port}/x"), &u.env.root.join("x"), None, -1, &|_| {}).unwrap_err();
    let errors: [(&str, &(dyn std::error::Error + 'static)); 4] =
        [("refused", &refused), ("unknown host", &unknown), ("timeout", &timeout), ("velo-core download", core.as_ref())];
    for (name, error) in errors {
        assert!(connectivity::is_network(error), "{name}: {error:?}");
        assert_eq!(launch_errors::explain(error).title, "Your internet connection dropped", "{name}: {error:?}");
    }
}

#[test]
#[ignore = "takes 30 s: cargo test -p velo-system --test transport -- --ignored stalled"]
fn stalled_download_is_dropped_after_30_seconds() {
    let (base, _) = serve(Duration::from_secs(90), |_| answer("200 OK", "", &[7; 1000], 5000));
    let started = Instant::now();
    let mut response = Ureq.get(&base, &[], Duration::from_secs(30)).unwrap();
    let mut out = Vec::new();
    let error = response.body.read_to_end(&mut out).unwrap_err();
    assert_eq!(out.len(), 1000);
    assert_eq!(error.kind(), std::io::ErrorKind::TimedOut, "{error:?}");
    assert!((29..45).contains(&started.elapsed().as_secs()), "{:?}", started.elapsed());
    assert!(connectivity::is_network(&error));
}

/// Read-only GETs against the real release list, its mirror and the update policy.
#[test]
#[ignore = "talks to GitHub and velo-client.com"]
fn live_reads_the_real_release_list() {
    struct Base;
    impl velo_system::server::Server for Base {
        fn base_url(&self) -> Option<String> {
            Some("https://api.velo-client.com".into())
        }
        fn plus_status(&self) -> velo_system::server::ServerResult<serde_json::Value> {
            Offline.plus_status()
        }
        fn plus_token(&self) -> velo_system::server::ServerResult<serde_json::Value> {
            Offline.plus_token()
        }
        fn plus_addons(&self) -> velo_system::server::ServerResult<serde_json::Value> {
            Offline.plus_addons()
        }
        fn plus_addon_jar(&self, mc: &str) -> velo_system::server::ServerResult<Vec<u8>> {
            Offline.plus_addon_jar(mc)
        }
        fn tester_builds(&self) -> velo_system::server::ServerResult<Vec<serde_json::Value>> {
            Offline.tester_builds()
        }
        fn tester_download(&self, a: &str, b: &str, c: i64, d: &std::path::Path, e: &dyn Fn(f64)) -> velo_system::server::ServerResult<()> {
            Offline.tester_download(a, b, c, d, e)
        }
        fn send_report(&self, _: &serde_json::Value) -> velo_system::server::ServerResult<String> {
            panic!("this test never sends anything")
        }
        fn game_ended(&self) {}
    }
    let mut u = updater("live");
    u.server = Arc::new(Base);
    let release = u.check().expect("the release list");
    println!("GitHub: latest {} - mods {} - installer {:?}", release.version, release.mod_assets.len(), release.installer.as_ref().map(|a| &a.name));
    assert!(release.mod_assets.iter().all(|(_, a)| a.sha256.is_some() && a.size > 0 && a.updated_at > 0));
    let mut mirror_only = updater("live-mirror");
    mirror_only.urls.releases = "https://velo-client.com/dl/does-not-exist".into();
    let mirrored = mirror_only.check().expect("the mirror's list");
    println!("mirror: latest {} - installer {:?}", mirrored.version, mirrored.installer.as_ref().map(|a| &a.url));
    assert_eq!(mirrored.version, release.version);
    println!("policy: {:?}", u.policy());
}
