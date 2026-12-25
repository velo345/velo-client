//! The Rust side of gate/system/run.py (see gate/system/SystemGate.java).

use serde_json::{json, Map, Value};
use std::collections::{HashMap, VecDeque};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use velo_core::env::Env;
use velo_core::version::GameVersion;
use velo_system::http::{Http, Response};
use velo_system::platform::Os;
use velo_system::server::{Server, ServerError, ServerResult};
use velo_system::update_service::{self, Asset, Install, Release, Transfer, Updater};
use velo_system::*;

fn base64(text: &str) -> Vec<u8> {
    let mut out = Vec::new();
    let (mut bits, mut n) = (0u32, 0);
    for c in text.bytes().filter(|c| *c != b'=') {
        let v = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            _ => 63,
        };
        bits = bits << 6 | v as u32;
        n += 6;
        if n >= 8 {
            n -= 8;
            out.push((bits >> n) as u8);
        }
    }
    out
}

#[derive(Default)]
struct Fake {
    routes: Mutex<HashMap<String, VecDeque<Value>>>,
    requests: Mutex<Vec<String>>,
}

impl Fake {
    fn answer(&self, url: &str, range: Option<&str>) -> io::Result<(u16, Vec<u8>)> {
        self.requests.lock().unwrap().push(match range {
            Some(range) => format!("{url} {range}"),
            None => url.to_string(),
        });
        let mut routes = self.routes.lock().unwrap();
        let queue = routes.get_mut(url).ok_or_else(|| io::Error::other("no route"))?;
        let answer = if queue.len() > 1 { queue.pop_front().unwrap() } else { queue[0].clone() };
        if let Some(fail) = answer["fail"].as_str() {
            return Err(io::Error::other(fail.to_string()));
        }
        let mut status = answer["status"].as_u64().unwrap_or(200) as u16;
        let mut body = match (answer["base64"].as_str(), answer["body"].as_str()) {
            (Some(b), _) => base64(b),
            (None, Some(b)) => b.as_bytes().to_vec(),
            _ => Vec::new(),
        };
        let cut = answer["cut"].as_u64().map(|c| c as usize);
        match range {
            Some(range) if answer.get("honourRange").is_some() && status == 200 => {
                let from: usize = range[6..range.len() - 1].parse().unwrap();
                let to = cut.map_or(body.len(), |c| body.len().min(from + c));
                body = body[from..to].to_vec();
                status = 206;
            }
            _ => {
                if let Some(cut) = cut {
                    body.truncate(cut);
                }
            }
        }
        Ok((status, body))
    }
}

impl Http for Fake {
    fn get(&self, url: &str, headers: &[(&str, String)], _: Duration) -> io::Result<Response> {
        let range = headers.iter().find(|(n, _)| *n == "Range").map(|(_, v)| v.as_str());
        let (status, body) = self.answer(url, range)?;
        Ok(Response { status, headers: Vec::new(), body: Box::new(io::Cursor::new(body)) })
    }
}

/// velo-net's part, answered from the same routes the Java StoreApi asks.
struct FakeServer {
    http: Arc<Fake>,
    base: Option<String>,
}

impl FakeServer {
    fn bytes(&self, path: &str) -> ServerResult<Vec<u8>> {
        let url = format!("{}{path}", self.base.as_deref().unwrap_or(""));
        let (status, body) = self.http.answer(&url, None).map_err(|e| ServerError::new(0, e.to_string()))?;
        if status / 100 != 2 {
            let message = if status == 401 { "Sign in to use Velo Coins".to_string() } else { format!("Request failed (HTTP {status})") };
            return Err(ServerError::new(status, message));
        }
        Ok(body)
    }
    fn json(&self, path: &str) -> ServerResult<Value> {
        serde_json::from_slice(&self.bytes(path)?).map_err(|e| ServerError::new(0, e.to_string()))
    }
}

impl FakeServer {
    /// `TesterApi.send`: the body, or the server's own error text.
    fn tester(&self, path: &str) -> ServerResult<Vec<u8>> {
        let url = format!("{}{path}", self.base.as_deref().unwrap_or(""));
        let (status, body) = self.http.answer(&url, None).map_err(|_| ServerError::new(0, "Couldn't reach the Velo server"))?;
        if status / 100 != 2 {
            let json: Value = serde_json::from_slice(&body).unwrap_or(Value::Null);
            let message = json.get("error").and_then(Value::as_str).map_or_else(|| format!("Server error {status}"), str::to_string);
            return Err(ServerError::new(status, message));
        }
        Ok(body)
    }
}

impl Server for FakeServer {
    fn base_url(&self) -> Option<String> {
        self.base.clone()
    }
    fn plus_status(&self) -> ServerResult<Value> {
        self.json("/v1/plus/status")
    }
    fn plus_token(&self) -> ServerResult<Value> {
        self.json("/v1/plus/token")
    }
    fn plus_addons(&self) -> ServerResult<Value> {
        self.json("/v1/plus/addons")
    }
    fn plus_addon_jar(&self, mc: &str) -> ServerResult<Vec<u8>> {
        self.bytes(&format!("/v1/plus/addons/file?mc={mc}"))
    }
    fn tester_builds(&self) -> ServerResult<Vec<Value>> {
        let json = self.tester("/v1/tester/builds")?;
        let json: Value = serde_json::from_slice(&json).unwrap_or(Value::Null);
        Ok(json.get("builds").and_then(Value::as_array).cloned().unwrap_or_default())
    }
    fn tester_download(&self, version: &str, name: &str, _: i64, target: &Path, _: &dyn Fn(f64)) -> ServerResult<()> {
        let body = self.tester(&format!("/v1/tester/file?version={version}&name={name}")).map_err(|e| {
            if e.status == 0 {
                e
            } else {
                ServerError::new(e.status, format!("Download failed ({})", e.status))
            }
        })?;
        let part = target.with_file_name(format!("{}.part", target.file_name().unwrap().to_string_lossy()));
        std::fs::create_dir_all(target.parent().unwrap()).map_err(|e| ServerError::new(0, e.to_string()))?;
        std::fs::write(&part, body).and_then(|_| std::fs::rename(&part, target)).map_err(|e| ServerError::new(0, e.to_string()))
    }
    fn send_report(&self, _: &Value) -> ServerResult<String> {
        Err(ServerError::new(0, "gate: reports are never sent"))
    }
    fn game_ended(&self) {}
}

struct Gate {
    scenario: Value,
    http: Arc<Fake>,
    home: PathBuf,
}

impl Gate {
    fn property(&self, name: &str) -> Option<&str> {
        self.scenario["properties"][name].as_str()
    }

    fn env(&self) -> Arc<Env> {
        let overlay = PathBuf::from(std::env::var("GATE_RESOURCES").unwrap());
        let version = std::fs::read_to_string(overlay.join("version.properties")).unwrap();
        let version = version.lines().find_map(|l| l.strip_prefix("version=")).unwrap().to_string();
        // an app zip is checked against the Java runtime of the install: scenarios that need one name the JDK
        let java_home = self.property("gate.javaHome").map_or_else(|| PathBuf::from("/nonexistent"), PathBuf::from);
        Arc::new(Env::new(version, true, overlay, java_home))
    }

    fn server(&self) -> Arc<FakeServer> {
        Arc::new(FakeServer { http: self.http.clone(), base: self.property("velo.serverUrl").map(str::to_string) })
    }

    fn updater(&self) -> Updater {
        let hop = self.property("velo.appHop").map(str::to_string);
        let install = self.property("jpackage.app-path").map(|p| Install { exe: p.into(), hop });
        let mut u = Updater::new(self.env(), install, self.server());
        u.http = self.http.clone();
        u.pause_scale = 0.0;
        let name = self.property("os.name").unwrap_or("Linux").to_lowercase();
        let arm = self.property("os.arch").unwrap_or("amd64").contains("aarch64");
        u.os = if name.contains("win") {
            Os::Windows
        } else if name.contains("mac") {
            Os::Mac { arm }
        } else {
            Os::Linux { arm }
        };
        u.test_channel.store(self.scenario["testChannel"].as_bool().unwrap_or(false), std::sync::atomic::Ordering::SeqCst);
        u
    }
}

fn describe_release(r: &Release, out: &mut Map<String, Value>) {
    out.insert("version".into(), json!(r.version));
    out.insert("notes".into(), json!(r.notes));
    out.insert("page".into(), json!(r.page_url));
    out.insert("launcherNewer".into(), json!(r.launcher_newer));
    if let Some(i) = &r.installer {
        out.insert("installer".into(), json!(i.name));
    }
    let mods: Vec<String> = r.mod_assets.iter().map(|(k, a)| format!("{k}:{}:{}:{}", a.name, a.id, a.updated_at)).collect();
    out.insert("mods".into(), json!(mods));
    out.insert("anything".into(), json!(r.anything()));
}

fn folder(dir: &Path, out: &mut Map<String, Value>) {
    let mut files = Vec::new();
    for entry in std::fs::read_dir(dir).into_iter().flatten().flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        files.push(if name == "cache.properties" { name } else { format!("{name}:{}", entry.metadata().unwrap().len()) });
    }
    files.sort_by_key(|f| f.split(':').next().unwrap().to_string());
    out.insert("files".into(), json!(files));
}

#[derive(Debug)]
struct Fail {
    message: String,
    cause: Option<Box<dyn std::error::Error + Send + Sync>>,
}

impl std::fmt::Display for Fail {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for Fail {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        self.cause.as_deref().map(|c| c as _)
    }
}

/// The Rust error that stands for the same failure as the Java exception.
fn error(c: &Value) -> Box<dyn std::error::Error + Send + Sync> {
    use io::ErrorKind as K;
    let message = c["message"].as_str().unwrap_or("").to_string();
    let io = |kind, m: &str| -> Box<dyn std::error::Error + Send + Sync> { Box::new(io::Error::new(kind, m.to_string())) };
    let plain = match c["kind"].as_str().unwrap() {
        "oom" => io(K::OutOfMemory, &message),
        // ureq doesn't name the host; the caller's context does
        "dns" => Box::new(Fail { message: message.clone(), cause: Some(Box::new(ureq::Error::HostNotFound)) }),
        "refused" => io(K::ConnectionRefused, &message),
        "noroute" => io(K::HostUnreachable, &message),
        "timeout" => io(K::TimedOut, &message),
        "reset" => io(K::Other, &message),
        "tls" => Box::new(ureq::Error::Tls("handshake")),
        "denied" => {
            let file = c["file"].as_str().unwrap().into();
            Box::new(launch_errors::FileError { file, source: io::Error::new(K::PermissionDenied, "Permission denied") })
        }
        "fs" => {
            let file = c["file"].as_str().unwrap().into();
            Box::new(launch_errors::FileError { file, source: io::Error::other(message.clone()) })
        }
        _ => {
            let cause = c.get("cause").map(error);
            return Box::new(Fail { message, cause });
        }
    };
    match c.get("cause") {
        Some(cause) => Box::new(Fail { message, cause: Some(error(cause)) }),
        None => plain,
    }
}

fn run(command: &str, gate: &Gate, out: &mut Map<String, Value>) -> anyhow::Result<()> {
    let s = &gate.scenario;
    let cases = || s["cases"].as_array().cloned().unwrap_or_default();
    let updates = || gate.home.join(".velo-client-dev/updates");
    match command {
        "compare" => {
            let results: Vec<i32> = s["pairs"]
                .as_array()
                .unwrap()
                .iter()
                .map(|p| update_service::compare(p[0].as_str().unwrap(), p[1].as_str().unwrap()) as i32)
                .collect();
            out.insert("results".into(), json!(results));
        }
        "check" | "modupdate" => {
            let u = gate.updater();
            let release = u.check()?;
            describe_release(&release, out);
            if command == "modupdate" {
                let statuses = Mutex::new(Vec::new());
                u.install_mod_updates(&release, &|s| statuses.lock().unwrap().push(s.to_string()), &|_| {})?;
                out.insert("statuses".into(), json!(*statuses.lock().unwrap()));
                let dir = u.game_jars_dir();
                let text = std::fs::read_to_string(dir.join("cache.properties"))?;
                let p = properties::parse(&text);
                out.insert("cacheVersion".into(), json!(p.get("version")));
                out.insert("cacheAssets".into(), json!(p.get("assets")));
                let masked: String = text
                    .split_inclusive('\n')
                    .map(|l| if l.starts_with('#') && l.as_bytes().get(4) == Some(&b' ') { "#DATE\n" } else { l })
                    .collect();
                out.insert("cacheText".into(), json!(masked));
                folder(&dir, out);
                gate.http.requests.lock().unwrap().clear();
            }
        }
        "policy" => {
            let u = gate.updater();
            let policy = u.policy();
            if let Some(m) = &policy.minimum {
                out.insert("minimum".into(), json!(m));
            }
            if let Some(m) = &policy.message {
                out.insert("message".into(), json!(m));
            }
            out.insert("required".into(), json!(policy.required(&u.env.app_version)));
        }
        "download" => {
            let u = gate.updater();
            let a = &s["asset"];
            let asset = Asset {
                name: a["name"].as_str().unwrap().into(),
                url: a["url"].as_str().unwrap().into(),
                size: a["size"].as_i64().unwrap(),
                sha256: a["sha256"].as_str().map(str::to_string),
                updated_at: 0,
                id: 1,
            };
            if let Some(partial) = s["partial"].as_str() {
                // the same name Java's scenario uses for a left-over part
                std::fs::write(gate.home.join("target.bin"), base64(partial))?;
            }
            let done = gate.home.join("done.bin");
            match u.download_asset(&asset, &done, &|_| {}) {
                Ok(()) => {
                    out.insert("sha".into(), json!(update_service::sha256(&std::fs::read(done)?)));
                }
                Err(e) => {
                    out.insert("error".into(), json!(e.to_string()));
                }
            }
        }
        "scripts" => {
            let results: Vec<Value> = cases()
                .iter()
                .map(|c| {
                    let [cmd, ps] = update_service::windows_update_scripts(
                        c["installer"].as_str().unwrap(),
                        c["dir"].as_str(),
                        c["exe"].as_str(),
                        c["elevate"].as_bool().unwrap(),
                        c["pid"].as_u64().unwrap(),
                        c["script"].as_str().unwrap(),
                        "/u/started.txt",
                        "/u/update.log",
                        "/u/installer.log",
                        "/u/installer-exit.txt",
                        c["repair"].as_bool().unwrap(),
                    );
                    json!({"cmd": cmd, "ps": ps, "encoded": update_service::encoded_command(&ps)})
                })
                .collect();
            out.insert("results".into(), json!(results));
        }
        "after" => {
            let u = gate.updater();
            if let Some(message) = u.after_restart() {
                out.insert("message".into(), json!(message.replace(&gate.home.display().to_string(), "HOME")));
            }
            let mut files: Vec<String> = std::fs::read_dir(updates())?
                .flatten()
                .map(|e| e.file_name().to_string_lossy().into_owned())
                .filter(|n| !n.starts_with("update.log"))
                .collect();
            files.sort();
            out.insert("files".into(), json!(files));
        }
        "install" => {
            let u = gate.updater();
            let release = u.check()?;
            let statuses = Mutex::new(Vec::new());
            let status = |s: &str| statuses.lock().unwrap().push(s.to_string());
            let result = match s["repair"].as_bool() {
                Some(launcher_too) => u.repair(launcher_too, &status, &|_| {}),
                None => u.run_installer(&release, &status, &|_| {}),
            };
            match result {
                Ok(v) => {
                    out.insert("result".into(), json!(v));
                }
                Err(e) => {
                    out.insert("error".into(), json!(e.to_string().replace(&gate.home.display().to_string(), "HOME")));
                }
            }
            if s.get("relaunch").is_some() {
                u.relaunch();
            }
            out.insert("statuses".into(), json!(*statuses.lock().unwrap()));
            out.insert("pending".into(), json!(updates().join("pending-update.properties").exists()));
            std::thread::sleep(Duration::from_millis(700));
            gate.http.requests.lock().unwrap().clear();
        }
        "errors" => {
            let results: Vec<Value> = cases()
                .iter()
                .map(|c| {
                    let e = error(c);
                    let x = launch_errors::explain(e.as_ref());
                    json!({"title": x.title, "message": x.message, "ours": x.ours})
                })
                .collect();
            out.insert("results".into(), json!(results));
        }
        "connectivity" => {
            let results: Vec<Value> = cases()
                .iter()
                .map(|c| {
                    let e = error(c);
                    let e = e.as_ref();
                    json!([connectivity::is_network(e), connectivity::account_dead(e), connectivity::keep_account(e)])
                })
                .collect();
            out.insert("results".into(), json!(results));
        }
        "redact" => {
            let results: Vec<String> = cases().iter().map(|c| update_reports::redact_secrets(c.as_str().unwrap())).collect();
            out.insert("results".into(), json!(results));
        }
        "describe" => {
            let results: Vec<String> = cases()
                .iter()
                .map(|c| {
                    update_flow::describe(&Transfer {
                        file: "f".into(),
                        done: c[0].as_i64().unwrap(),
                        total: c[1].as_i64().unwrap(),
                        bytes_per_second: c[2].as_f64().unwrap(),
                        attempt: c[3].as_u64().unwrap() as u32,
                    })
                })
                .collect();
            out.insert("results".into(), json!(results));
        }
        "health" => {
            let env = gate.env();
            let all = velo_core::store::load_instances(&velo_core::paths::Layout::new(&env.root));
            let targets: Vec<Option<&velo_core::instance::Instance>> = std::iter::once(None).chain(all.iter().map(Some)).collect();
            let results: Vec<Vec<String>> = targets
                .into_iter()
                .map(|instance| {
                    let findings = system_health::check(&env, instance);
                    let mut lines: Vec<String> = findings
                        .iter()
                        .map(|f| format!("{} | {} | {}", format!("{:?}", f.level).to_uppercase(), f.title, f.detail))
                        .collect();
                    lines.push(format!("warnings {}", system_health::warnings(&env, &findings).len()));
                    lines
                })
                .collect();
            out.insert("results".into(), json!(results));
        }
        "addons" => {
            let env = gate.env();
            let server = gate.server();
            let mods = PathBuf::from(s["mods"].as_str().unwrap());
            let version = GameVersion::by_id(s["mc"].as_str().unwrap())?;
            match s["action"].as_str().unwrap() {
                "install" => {
                    if let Some(p) = plus_addons::install_now(&env, server.as_ref(), &mods, &version) {
                        out.insert("problem".into(), json!(p));
                    }
                }
                "sync" => plus_addons::sync(&env, server.as_ref(), &mods, &version),
                "disable" => plus_addons::set_enabled(&mods, false),
                _ => {}
            }
            let state = match plus_addons::state(&mods) {
                plus_addons::State::NotInstalled => "NOT_INSTALLED",
                plus_addons::State::Enabled => "ENABLED",
                plus_addons::State::Disabled => "DISABLED",
                plus_addons::State::Mismatch => "MISMATCH",
            };
            out.insert("state".into(), json!(state));
            if let Some((a, b)) = plus_addons::mismatch(&mods) {
                out.insert("mismatch".into(), json!([a, b]));
            }
            folder(&mods, out);
            if let Ok(proof) = std::fs::read_to_string(env.config().join("velo-plus.json")) {
                out.insert("proof".into(), json!(proof));
            }
            gate.http.requests.lock().unwrap().clear();
        }
        "jars" => {
            let env = gate.env();
            game_jars::refresh_profiles(&env);
            let mut dirs: Vec<PathBuf> = std::fs::read_dir(env.instances())?.flatten().map(|e| e.path()).collect();
            dirs.sort();
            for dir in dirs {
                let mut one = Map::new();
                folder(&dir.join("mods"), &mut one);
                out.insert(dir.file_name().unwrap().to_string_lossy().into_owned(), Value::Object(one));
            }
            out.insert("bundledAt".into(), json!(game_jars::bundled_at(&env)));
        }
        "firststart" => {
            let env = gate.env();
            let server = gate.server();
            for key in ["first", "second"] {
                out.insert(key.into(), json!(startup::ensure_default_profile(&env, server.as_ref(), |_, _| {})));
            }
            gate.http.requests.lock().unwrap().clear();
        }
        "fingerprint" => {
            let env = gate.env();
            let all = velo_core::store::load_instances(&velo_core::paths::Layout::new(&env.root));
            let instant = instant_play::InstantPlay::new(env, Box::new(|_, _| anyhow::bail!("gate")));
            out.insert("fingerprint".into(), json!(instant.fingerprint_of(&all[0])));
            out.insert("supported".into(), json!(instant_play::supported(&all[0])));
        }
        "appinstall" => {
            let u = gate.updater();
            let statuses = Mutex::new(Vec::new());
            let zip = gate.home.join(s["zip"].as_str().unwrap());
            let version = s["version"].as_str().unwrap();
            match app_update::install_zip(&u, &zip, version, &|m| statuses.lock().unwrap().push(m.to_string())) {
                Ok(()) => {
                    out.insert("result".into(), json!(true));
                }
                Err(e) => {
                    out.insert("error".into(), json!(e.to_string().replace(&gate.home.display().to_string(), "HOME")));
                }
            }
            out.insert("statuses".into(), json!(*statuses.lock().unwrap()));
            out.insert("zipLeft".into(), json!(zip.exists()));
            out.insert("staged".into(), json!(app_update::is_staged(&u, version)));
        }
        "apphop" => {
            let u = gate.updater();
            let hop = app_update::next_hop(&u, &[]);
            out.insert("hopped".into(), json!(hop.is_some()));
            // Java runs a stand-in main in the same JVM and sets velo.appHop; here the start is only decided, not made
            if let Some((version, _)) = &hop {
                std::fs::write(gate.home.join("hop-ran.txt"), "ran")?;
                out.insert("hopProperty".into(), json!(version));
            }
            if let Some(set) = gate.property("velo.appHop") {
                out.insert("hopProperty".into(), json!(set));   // already set by the caller, as in Java
            }
            out.insert("ran".into(), json!(hop.is_some()));
        }
        "prepare" => {
            let u = gate.updater();
            let release = u.check()?;
            match u.prepare_launcher(&release, &|_| {}) {
                Ok(ready) => {
                    out.insert("ready".into(), json!(ready));
                }
                Err(e) => {
                    out.insert("error".into(), json!(e.to_string().replace(&gate.home.display().to_string(), "HOME")));
                }
            }
            out.insert("staged".into(), json!(app_update::is_staged(&u, &release.version)));
            std::thread::sleep(Duration::from_millis(600));
        }
        "testerupdate" => {
            let u = gate.updater();
            let statuses = Mutex::new(Vec::new());
            let result = tester_update::check(&u, &|m| statuses.lock().unwrap().push(m.to_string()), &|_| {});
            if let Some(newest) = result.newest.as_ref().and_then(|n| n.get("version")).and_then(Value::as_str) {
                out.insert("newest".into(), json!(newest));
            }
            out.insert("newer".into(), json!(result.newer));
            out.insert("ready".into(), json!(result.ready));
            if let Some(problem) = result.problem {
                out.insert("problem".into(), json!(problem));
            }
            if let Some(v) = tester_update::ready_version() {
                out.insert("readyVersion".into(), json!(v));
            }
            out.insert("statuses".into(), json!(*statuses.lock().unwrap()));
        }
        "ip" => instant_play_steps(gate, out)?,
        "crashscan" => crash_scan(gate, out)?,
        "launcherlog" => launcher_log(gate, out)?,
        "single" => {
            let env = gate.env();
            let message = s["message"].as_str().unwrap();
            let guard = single_instance::acquire(&env.root, message);
            if s["role"] == "hold" {
                let (tx, rx) = std::sync::mpsc::channel::<String>();
                let t = Mutex::new(tx.clone());
                single_instance::on_activate(move || {
                    let _ = t.lock().unwrap().send("show".into());
                });
                let t = Mutex::new(tx);
                single_instance::on_launch(move |id| {
                    let _ = t.lock().unwrap().send(format!("launch {id}"));
                });
                println!("held {}", guard.is_some());
                std::io::stdout().flush()?;
                out.insert("received".into(), json!(rx.recv_timeout(Duration::from_secs(20))?));
            }
            out.insert("got".into(), json!(guard.is_some()));
        }
        _ => anyhow::bail!("unknown command {command}"),
    }
    Ok(())
}

/// Instant Play with stand-in "games" (sleep processes), the twin of `SystemGate.instantPlay`.
fn instant_play_steps(gate: &Gate, out: &mut Map<String, Value>) -> anyhow::Result<()> {
    let env = gate.env();
    log::install(&env.root.join("logs"), "gate");
    let instant = instant_play::InstantPlay::new(env.clone(), Box::new(|_, _| anyhow::bail!("gate: no real launch")));
    let layout = velo_core::paths::Layout::new(&env.root);
    let account = |name: &str| instant_play::Account {
        session: velo_core::launch::Session { access_token: format!("token-{name}"), uuid: format!("uuid-{name}"), username: format!("Player{name}") },
        too_short_for_game: false,
    };
    let instance = |id: &str| velo_core::store::load_instances(&layout).into_iter().find(|i| i.id.as_deref() == Some(id)).unwrap();
    let log_file = env.root.join("logs/launcher.log");
    let mut stand: Vec<Arc<process::GameProcess>> = Vec::new();
    let mut signal: Option<PathBuf> = None;
    let mut logged = 0usize;
    let mut steps = Vec::new();
    for step in gate.scenario["steps"].as_array().unwrap() {
        let op = step["op"].as_str().unwrap();
        let mut r = Map::new();
        r.insert("op".into(), json!(op));
        let id = step["id"].as_str().unwrap_or("");
        let session = step["session"].as_str().unwrap_or("A");
        match op {
            "park" => {
                let process = process::GameProcess::adopt(std::process::Command::new("sleep").arg("600").spawn()?);
                stand.push(process.clone());
                let run_id = format!("run{}", stand.len());
                signal = Some(instant.park_signal(id, &run_id));
                std::fs::create_dir_all(signal.as_ref().unwrap().parent().unwrap())?;
                instant.gate_park(&instance(id), &account(session), process, &run_id, step["age"].as_i64().unwrap_or(0));
            }
            "tick" => instant.tick(Some(account(session)), velo_system::platform::now_millis())?,
            "adopt" => {
                let result = instant.adopt(&instance(id), &account(session), step["quick"].as_str(), false);
                r.insert("adopted".into(), json!(result.is_some()));
                if let Some(text) = signal.as_ref().and_then(|s| std::fs::read_to_string(s).ok()) {
                    r.insert("signalText".into(), json!(text));
                }
            }
            "release" => instant.release(id),
            "shutdown" => instant.shutdown(),
            "supported" => {
                r.insert("supported".into(), json!(instant.unsupported_reason(&instance(id)).is_none()));
            }
            "try-park" => instant.park(&account(session))?,
            "write" => {
                let file = env.root.join(step["path"].as_str().unwrap());
                std::fs::create_dir_all(file.parent().unwrap())?;
                std::fs::write(&file, step["content"].as_str().unwrap())?;
                let at = std::time::UNIX_EPOCH + Duration::from_millis(step["mtime"].as_u64().unwrap());
                std::fs::File::options().write(true).open(&file)?.set_modified(at)?;
            }
            "rm" => {
                let _ = std::fs::remove_file(env.root.join(step["path"].as_str().unwrap()));
            }
            other => anyhow::bail!("unknown step {other}"),
        }
        r.insert("parked".into(), json!(instant.has_waiting_game()));
        r.insert("alive".into(), json!(stand.last().is_some_and(|p| p.is_alive())));
        r.insert("signal".into(), json!(signal.as_ref().is_some_and(|s| s.exists())));
        let text = std::fs::read_to_string(&log_file).unwrap_or_default();
        let all: Vec<&str> = text.lines().collect();
        let lines: Vec<String> = all[logged.min(all.len())..]
            .iter()
            .filter_map(|l| l.find("[instant-play]").map(|at| l[at..].to_string()))
            .map(|l| {
                let re_pid = l.find("pid ").map(|at| (at, l[at + 4..].find(|c: char| !c.is_ascii_digit()).map_or(l.len(), |e| at + 4 + e)));
                match re_pid {
                    Some((at, end)) => format!("{}pid N{}", &l[..at], &l[end..]),
                    None => l,
                }
            })
            .collect();
        logged = all.len();
        r.insert("log".into(), json!(lines));
        steps.push(Value::Object(r));
    }
    out.insert("steps".into(), Value::Array(steps));
    for p in stand {
        p.destroy_forcibly();
    }
    Ok(())
}

/// The `[INFO]` / `[WARN]` lines of the log written so far, timestamps stripped, the home folder as HOME.
fn log_lines(file: &Path, home: &Path) -> Vec<String> {
    let text = std::fs::read_to_string(file).unwrap_or_default();
    text.lines()
        .filter_map(|l| l.find("[INFO]").or_else(|| l.find("[WARN]")).map(|at| l[at..].replace(&home.display().to_string(), "HOME")))
        .collect()
}

/// `NativeCrashCheck.scan` / `offer`, the twin of `SystemGate.crashScan`.
fn crash_scan(gate: &Gate, out: &mut Map<String, Value>) -> anyhow::Result<()> {
    let env = gate.env();
    let logs = env.root.join("logs");
    log::install(&logs, "gate");
    let mut shown = 0usize;
    let mut steps = Vec::new();
    for op in gate.scenario["steps"].as_array().unwrap() {
        let op = op.as_str().unwrap();
        let mut r = Map::new();
        r.insert("op".into(), json!(op));
        if op == "scan" {
            native_crash::scan(&env);
        } else {
            native_crash::offer(&env);
        }
        let pending = native_crash::pending_for_gate();
        // Java's Gson leaves a null out of the object
        let mut put = |key: &str, value: Option<String>| {
            if let Some(value) = value {
                r.insert(key.into(), json!(value));
            }
        };
        put("pending", pending.map(|p| p.strip_prefix(&gate.home).unwrap_or(&p).display().to_string()));
        let read = |name: &str| std::fs::read_to_string(logs.join(name)).ok();
        put("seen", read("reported-native-crashes.txt").map(|t| t.replace(&gate.home.display().to_string(), "HOME")));
        put("safe", read("safe-graphics.txt"));
        put("no3d", flags::get("velo.no3d"));
        let lines = log_lines(&logs.join("launcher.log"), &gate.home);
        drop(put);
        r.insert("log".into(), json!(lines[shown.min(lines.len())..].to_vec()));
        shown = lines.len();
        steps.push(Value::Object(r));
    }
    out.insert("steps".into(), Value::Array(steps));
    Ok(())
}

/// `LauncherLog`, the twin of `SystemGate.launcherLog`.
fn launcher_log(gate: &Gate, out: &mut Map<String, Value>) -> anyhow::Result<()> {
    let env = gate.env();
    let logs = env.root.join("logs");
    for op in gate.scenario["steps"].as_array().unwrap() {
        match op.as_str().unwrap() {
            "install" => log::install(&logs, "gate"),
            "info" => log::info("an info line"),
            "warn" => log::warn("a warning", None),
            "print" => {}
            other => anyhow::bail!("unknown step {other}"),
        }
    }
    for name in ["launcher.log", "launcher.log.1"] {
        let lines: Vec<String> = std::fs::read_to_string(logs.join(name))
            .map(|t| {
                t.lines()
                    .map(|l| match l.find("] ") {
                        Some(at) if l.starts_with('[') && l[1..at].chars().all(|c| c.is_ascii_digit() || c == ':' || c == '.') => l[at + 2..].to_string(),
                        _ => l.to_string(),
                    })
                    .map(|l| if l.starts_with("==== Velo Client Launcher") { "BANNER".to_string() } else { l })
                    .collect()
            })
            .unwrap_or_default();
        out.insert(name.into(), json!(lines));
    }
    Ok(())
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let mut text = String::new();
    std::fs::File::open(&args[2]).unwrap().read_to_string(&mut text).unwrap();
    let scenario: Value = serde_json::from_str(&text).unwrap();
    let http = Arc::new(Fake::default());
    if let Some(routes) = scenario["routes"].as_object() {
        for (url, answers) in routes {
            http.routes.lock().unwrap().insert(url.clone(), answers.as_array().unwrap().iter().cloned().collect());
        }
    }
    let home = PathBuf::from(std::env::var("HOME").unwrap());
    // never the real home
    assert!(home.to_string_lossy().contains("velo-rs-gate"), "run only through gate/system/run.py");
    if let Some(props) = scenario["properties"].as_object() {
        for (k, v) in props {
            flags::set(k, v.as_str().unwrap_or(""));
        }
    }
    let gate = Gate { scenario, http, home };
    let mut out = Map::new();
    if let Err(e) = run(&args[1], &gate, &mut out) {
        out.insert("error".into(), json!(e.to_string()));
    }
    let requests = gate.http.requests.lock().unwrap().clone();
    if !requests.is_empty() {
        out.insert("requests".into(), json!(requests));
    }
    println!("@@{}", Value::Object(out));
    std::process::exit(0);
}
