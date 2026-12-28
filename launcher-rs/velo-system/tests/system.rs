//! Linux behaviour of the things that start, stop and replace processes, with real processes and real zips.
//! (No Java counterpart can run these; the decisions inside them are checked by gate/system/run.py.)

use serde_json::{json, Value};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_system::game::LaunchResult;
use velo_system::instant_play::{Account, InstantPlay};
use velo_system::process::GameProcess;
use velo_system::server::{Offline, Server, ServerError, ServerResult};
use velo_system::update_service::{Install, Updater};
use velo_system::{app_update, native_crash, running, tester_update};

static SERIAL: std::sync::Mutex<()> = std::sync::Mutex::new(());

fn temp(name: &str) -> PathBuf {
    // on disk, never /tmp
    let dir = Path::new(env!("CARGO_TARGET_TMPDIR")).join(format!("velo-system-test-{}-{name}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    dir
}

fn env(root: &Path, dev: bool) -> Arc<Env> {
    let mut env = Env::new("1.6.1.5".into(), dev, root.join("resources"), root.join("nojava"));
    env.root = root.to_path_buf();
    env.shared_root = root.to_path_buf();
    Arc::new(env)
}

fn updater(env: &Arc<Env>, server: Arc<dyn Server>) -> Updater {
    let exe = env.root.join("velo-launcher");
    std::fs::write(&exe, "").unwrap();
    Updater::new(env.clone(), Some(Install { exe, hop: None }), server)
}

fn zip(files: &[(&str, &[u8])]) -> Vec<u8> {
    let mut out = std::io::Cursor::new(Vec::new());
    let mut w = zip::ZipWriter::new(&mut out);
    for (name, body) in files {
        w.start_file::<_, ()>(*name, zip::write::SimpleFileOptions::default().unix_permissions(0o644)).unwrap();
        w.write_all(body).unwrap();
    }
    w.finish().unwrap();
    out.into_inner()
}

fn native_zip(env: &Env, version: &str) -> Vec<u8> {
    let manifest = json!({"kind": "native", "version": version, "platform": "linux-x64", "javaFeature": env.java_feature, "files": ["data.bin"], "binary": "velo-launcher"});
    zip(&[("velo-launcher-app.json", manifest.to_string().as_bytes()), ("velo-launcher", b"#!/bin/sh\n"), ("data.bin", b"1234")])
}

#[test]
fn unpacks_an_update_hops_into_it_and_falls_back_after_two_failed_starts() {
    let root = temp("hop");
    let env = env(&root, false);
    let u = updater(&env, Arc::new(Offline));
    let file = root.join("update.zip");
    std::fs::write(&file, native_zip(&env, "1.6.2")).unwrap();
    app_update::install_zip(&u, &file, "1.6.2", &|_| {}).unwrap();
    assert!(!file.exists(), "the zip is deleted afterwards");
    assert!(app_update::is_staged(&u, "1.6.2") && !app_update::is_staged(&u, "1.6.3"));
    let (version, binary) = app_update::next_hop(&u, &[]).expect("a newer unpacked version runs");
    assert_eq!(version, "1.6.2");
    assert!(binary.ends_with("launcher-native/1.6.2/velo-launcher"));
    assert_eq!(std::fs::read_to_string(root.join("launcher-native/booting-1.6.2")).unwrap(), "1");
    // it never showed a window: one more try, then it is marked failed
    let old = std::time::SystemTime::now() - Duration::from_secs(120);
    let set_old = || std::fs::File::options().write(true).open(root.join("launcher-native/booting-1.6.2")).unwrap().set_modified(old).unwrap();
    set_old();
    assert!(app_update::next_hop(&u, &[]).is_some());
    assert_eq!(std::fs::read_to_string(root.join("launcher-native/booting-1.6.2")).unwrap(), "2");
    set_old();
    assert!(app_update::next_hop(&u, &[]).is_none());
    assert!(root.join("launcher-native/failed-1.6.2").exists() && !app_update::is_staged(&u, "1.6.2"));
    // a fresh install of the same version clears the failure
    std::fs::write(&file, native_zip(&env, "1.6.2")).unwrap();
    app_update::install_zip(&u, &file, "1.6.2", &|_| {}).unwrap();
    assert!(app_update::is_staged(&u, "1.6.2"));
    // an installed version that is as new removes the unpacked ones
    let newer = Updater::new(Arc::new({
        let mut e = Env::new("1.6.2".into(), false, root.join("resources"), root.join("nojava"));
        e.root = root.clone();
        e
    }), u.install.clone(), Arc::new(Offline));
    assert!(app_update::next_hop(&newer, &[]).is_none());
    assert!(!root.join("launcher-native/1.6.2").exists());
}

#[test]
fn a_hopped_version_uses_its_own_resources_and_the_installed_java() {
    let args: Vec<String> = ["--app-hop=1.6.2", "--installed-exe=/opt/velo/bin/launcher", "--launch", "x"].map(String::from).to_vec();
    let install = app_update::detect_install(&args).expect("a hopped process is an install");
    assert_eq!(install.hop.as_deref(), Some("1.6.2"));
    let dirs = app_update::dirs(&install, Path::new("/home/p/.velo-client/launcher-native/1.6.2/velo-launcher")).unwrap();
    assert_eq!(dirs.resources, Path::new("/home/p/.velo-client/launcher-native/1.6.2/resources"));
    assert_eq!(dirs.java_home, Path::new("/opt/velo/bin/runtime"));
}

#[test]
fn refuses_a_bad_update() {
    let root = temp("bad");
    let env = env(&root, false);
    let u = updater(&env, Arc::new(Offline));
    let file = root.join("update.zip");
    let cases: Vec<(Vec<u8>, &str)> = vec![
        (zip(&[("velo-launcher", b"x")]), "no manifest"),
        (zip(&[("velo-launcher-app.json", br#"{"kind":"native","platform":"windows-x64","javaFeature":0,"files":[]}"#), ("velo-launcher", b"x")]), "is for"),
        (zip(&[("velo-launcher-app.json", br#"{"kind":"native","platform":"linux-x64","javaFeature":99,"files":[]}"#), ("velo-launcher", b"x")]), "needs Java 99"),
        (zip(&[("velo-launcher-app.json", br#"{"kind":"native","platform":"linux-x64","javaFeature":0,"files":["missing"]}"#), ("velo-launcher", b"x")]), "missing missing"),
        (zip(&[("velo-launcher-app.json", br#"{"platform":"linux-x64","javaFeature":0,"files":[]}"#), ("velo-launcher", b"x")]), "isn't a native"),
    ];
    for (bytes, expected) in cases {
        std::fs::write(&file, bytes).unwrap();
        let error = app_update::install_zip(&u, &file, "1.6.2", &|_| {}).unwrap_err().to_string();
        assert!(error.to_lowercase().contains(&expected.to_lowercase()), "{error} / {expected}");
        assert!(!root.join("launcher-native/1.6.2").exists(), "a failed update leaves nothing");
        assert!(!root.join("launcher-native/current.txt").exists());
    }
    // entries that would land outside the folder are skipped
    std::fs::write(&file, zip(&[("../evil", b"x"), ("sub/../../evil2", b"x"), ("velo-launcher-app.json", native_zip_manifest().as_bytes()), ("velo-launcher", b"x")])).unwrap();
    let _ = app_update::install_zip(&u, &file, "1.6.2", &|_| {});
    assert!(!root.join("evil").exists() && !root.join("launcher-native/evil").exists() && !root.join("evil2").exists());
    // a version that is no plain name
    assert!(app_update::install_zip(&u, &file, "../x", &|_| {}).is_err());
}

fn native_zip_manifest() -> String {
    json!({"kind": "native", "platform": "linux-x64", "javaFeature": 0, "files": [], "binary": "velo-launcher"}).to_string()
}

struct Builds {
    bytes: Vec<u8>,
    list: Vec<Value>,
}

impl Server for Builds {
    fn base_url(&self) -> Option<String> {
        None
    }
    fn plus_status(&self) -> ServerResult<Value> {
        Err(ServerError::new(401, "no"))
    }
    fn plus_token(&self) -> ServerResult<Value> {
        Err(ServerError::new(401, "no"))
    }
    fn plus_addons(&self) -> ServerResult<Value> {
        Err(ServerError::new(401, "no"))
    }
    fn plus_addon_jar(&self, _: &str) -> ServerResult<Vec<u8>> {
        Err(ServerError::new(401, "no"))
    }
    fn tester_builds(&self) -> ServerResult<Vec<Value>> {
        Ok(self.list.clone())
    }
    fn tester_download(&self, _: &str, _: &str, _: i64, target: &Path, progress: &dyn Fn(f64)) -> ServerResult<()> {
        std::fs::write(target, &self.bytes).map_err(|e| ServerError::new(0, e.to_string()))?;
        progress(1.0);
        Ok(())
    }
    fn send_report(&self, _: &Value) -> ServerResult<String> {
        Err(ServerError::new(0, "no"))
    }
    fn game_ended(&self) {}
}

#[test]
fn tester_build_is_downloaded_and_unpacked() {
    let root = temp("tester");
    let env = env(&root, true);
    let name = format!("velo-client-tester-1.6.1.9{}", app_update::zip_suffix(velo_system::platform::Os::current()));
    let server = Arc::new(Builds {
        bytes: native_zip(&env, "1.6.1.9"),
        list: vec![json!({"version": "1.6.1.9", "notes": "n", "files": [{"name": "other.exe", "size": 1}, {"name": name, "size": 10}]}), json!({"version": "1.6.1.1", "files": []})],
    });
    let u = updater(&env, server);
    let result = tester_update::check(&u, &|_| {}, &|_| {});
    assert!(result.newer && result.ready && result.problem.is_none(), "{result:?}");
    assert_eq!(tester_update::ready_version().as_deref(), Some("1.6.1.9"));
    assert!(app_update::is_staged(&u, "1.6.1.9"));
    // not a tester build
    let release = Updater::new(env_with(&root, false), u.install.clone(), Arc::new(Offline));
    assert_eq!(tester_update::check(&release, &|_| {}, &|_| {}).problem.as_deref(), Some("Not a tester build"));
    // the server says this account isn't a tester
    let nobody = Updater::new(env_with(&root, true), u.install.clone(), Arc::new(Offline));
    assert_eq!(tester_update::check(&nobody, &|_| {}, &|_| {}).problem.as_deref(), Some("Sign in to the Velo Network first"));
}

fn env_with(root: &Path, dev: bool) -> Arc<Env> {
    env(root, dev)
}

fn instance(env: &Env, id: &str, mc: &str) -> Instance {
    let instance = Instance { id: Some(id.into()), name: Some(format!("Profile {id}")), mc_version: Some(mc.into()), created_at_epoch_millis: 1, ..Default::default() };
    let layout = velo_core::paths::Layout::new(&env.root);
    velo_core::store::save_instance(&layout, &instance).unwrap();
    std::fs::create_dir_all(env.mods_dir(id)).unwrap();
    instance
}

fn sleeper() -> LaunchResult {
    let child = std::process::Command::new("sleep").arg("600").stdin(std::process::Stdio::piped()).spawn().unwrap();
    LaunchResult { process: GameProcess::adopt(child), log_file: PathBuf::from("x.log"), run_id: format!("run{}", std::process::id() % 1000 + rand_bit()), engine: false, engine_failed: false }
}

fn rand_bit() -> u32 {
    static N: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
    N.fetch_add(1, std::sync::atomic::Ordering::SeqCst)
}

fn account(token: &str) -> Account {
    Account {
        session: velo_core::launch::Session { access_token: token.into(), uuid: "u-1".into(), username: "Tester".into() },
        too_short_for_game: false,
    }
}

fn wait_until(what: &str, done: impl Fn() -> bool) {
    let until = Instant::now() + Duration::from_secs(10);
    while !done() {
        assert!(Instant::now() < until, "timed out: {what}");
        std::thread::sleep(Duration::from_millis(20));
    }
}

#[test]
fn instant_play_parks_shows_and_discards() {
    let _serial = SERIAL.lock().unwrap_or_else(|e| e.into_inner());
    let root = temp("instant");
    let env = env(&root, false);
    let layout = velo_core::paths::Layout::new(&env.root);
    let one = instance(&env, "p1", "26.2");
    std::fs::create_dir_all(env.logs_dir("p1")).unwrap(); // the game makes this folder
    let _two = instance(&env, "p2", "26.3");
    let mut settings = velo_core::store::load_settings(&layout);
    settings.instant_play = true;
    velo_core::store::save_settings(&layout, &settings).unwrap();
    let mut quick = Vec::new();
    velo_core::server::record_launch(&mut quick, "p1", None, 5000);
    velo_core::store::save_quick_launch(&layout, &quick).unwrap();

    let spawned = Arc::new(std::sync::Mutex::new(Vec::<Arc<GameProcess>>::new()));
    let seen = spawned.clone();
    let make = |seen: Arc<std::sync::Mutex<Vec<Arc<GameProcess>>>>| {
        let instant = InstantPlay::new(env.clone(), Box::new(move |_, _| {
            let result = sleeper();
            seen.lock().unwrap().push(result.process.clone());
            Ok(result)
        }));
        let mut inner = Arc::try_unwrap(instant).ok().unwrap();
        inner.memory = Box::new(|| Some((16000, 12000)));
        Arc::new(inner)
    };
    let instant = make(seen);
    let me = account("tok");
    // parks at the first look
    instant.tick(Some(me.clone()), 1_000_000).unwrap();
    assert!(instant.has_waiting_game());
    let game = spawned.lock().unwrap()[0].clone();
    assert!(game.is_alive());
    // the same Play shows it: the signal file appears and the same process is handed over
    instant.play_starting();
    let taken = instant.adopt(&one, &me, None, false).expect("fits");
    instant.play_started();
    assert_eq!(taken.process.pid(), game.pid());
    assert!(instant.park_signal("p1", &taken.run_id).exists());
    assert!(game.is_alive() && !instant.has_waiting_game());
    game.destroy_forcibly();
    game.wait();

    // a Play with a server address, another account or an AI launch discards the waiting game
    for (quick_play, token, ai) in [(Some("luckysmp.net"), "tok", false), (None, "other", false), (None, "tok", true)] {
        let instant = make(spawned.clone());
        instant.park(&me).unwrap();
        assert!(instant.has_waiting_game());
        let waiting = spawned.lock().unwrap().last().unwrap().clone();
        assert!(instant.adopt(&one, &account(token), quick_play, ai).is_none());
        wait_until("the waiting game is closed", || !waiting.is_alive());
        assert!(!instant.has_waiting_game());
    }

    // (a Play keeps the upkeep quiet for 20 s; a fresh upkeep stands for "later")
    let instant = make(spawned.clone());
    // release(): this profile's game goes, a new one comes by itself
    instant.park(&me).unwrap();
    let waiting = spawned.lock().unwrap().last().unwrap().clone();
    instant.release("p2"); // another profile: nothing happens
    assert!(waiting.is_alive());
    instant.release("p1");
    wait_until("released", || !waiting.is_alive());

    // changed mods are noticed after two quiet checks
    instant.park(&me).unwrap();
    let waiting = spawned.lock().unwrap().last().unwrap().clone();
    std::fs::write(env.mods_dir("p1").join("new.jar"), "x").unwrap();
    let busy_gone = 900_000_000_000;
    instant.tick(Some(me.clone()), busy_gone).unwrap();
    assert!(waiting.is_alive(), "one check is not a change yet");
    instant.tick(Some(me.clone()), busy_gone + 10_000).unwrap();
    wait_until("restarted with the new setup", || !waiting.is_alive());
    assert!(instant.has_waiting_game());

    // switching the setting off ends it
    settings.instant_play = false;
    velo_core::store::save_settings(&layout, &settings).unwrap();
    let last = spawned.lock().unwrap().last().unwrap().clone();
    instant.tick(Some(me.clone()), busy_gone + 20_000).unwrap();
    wait_until("shut down", || !last.is_alive());
    assert!(!instant.has_waiting_game());
    // a token about to expire, low memory: nothing parks
    settings.instant_play = true;
    velo_core::store::save_settings(&layout, &settings).unwrap();
    assert_eq!(instant.blocker(&Account { too_short_for_game: true, ..me.clone() }).as_deref(), Some("the account's token is about to expire"));
}

#[test]
fn running_games_stop_politely_then_hard() {
    let _serial = SERIAL.lock().unwrap_or_else(|e| e.into_inner());
    let root = temp("running");
    let env = env(&root, false);
    let one = instance(&env, "g1", "26.2");
    let game = sleeper();
    let entry = running::register(env.clone(), Arc::new(Offline), one.clone(), game.process.clone(), game.log_file.clone(), Some("a.b:1".into()));
    assert_eq!(running::count_running("g1"), 1);
    assert_eq!(running::count_running("other"), 0);
    // the stop button asks the game to close and ends it only after the grace time
    entry.stop_within(Duration::from_millis(300));
    assert!(entry.was_stopped());
    let request = root.join("instances/g1/velo/close-request");
    assert_eq!(std::fs::read_to_string(&request).unwrap(), game.process.pid().to_string());
    assert!(game.process.is_alive());
    wait_until("ended after the grace time", || !game.process.is_alive());
    assert_eq!(game.process.exit_code(), Some(128 + 15));
    wait_until("removed from the list", || running::count_running("g1") == 0);
    // kill takes the process tree
    let tree = std::process::Command::new("sh").args(["-c", "sleep 600 & wait"]).stdin(std::process::Stdio::piped()).spawn().unwrap();
    let process = GameProcess::adopt(tree);
    let entry = running::register(env.clone(), Arc::new(Offline), one, process.clone(), PathBuf::from("y.log"), None);
    wait_until("the child exists", || velo_system::process::descendants(process.pid()).len() == 1);
    let child = velo_system::process::descendants(process.pid())[0];
    entry.kill();
    wait_until("both ended", || !process.is_alive());
    wait_until("the child ended", || !Path::new(&format!("/proc/{child}")).exists() || std::fs::read_to_string(format!("/proc/{child}/stat")).is_ok_and(|s| s.contains(") Z")));
    // stop(), after the process is gone, is harmless
    entry.stop();
}

#[test]
fn a_hard_crash_is_found_once_and_a_graphics_crash_turns_safe_mode_on() {
    let root = temp("crash");
    let env = env(&root, false);
    let folder = root.join("home");
    std::fs::create_dir_all(&folder).unwrap();
    std::fs::write(folder.join("hs_err_pid123.log"), "# Velo Client Launcher\n# Problematic frame: /usr/lib/libGLX_nvidia.so.0\n").unwrap();
    std::fs::write(folder.join("hs_err_pid124.log"), "# someone else's program with libGL\n").unwrap();
    std::fs::write(folder.join("hs_err_pidx.log"), "Velo Client Launcher").unwrap();
    // the old Java launcher's JVM log, newer than ours (BUG-224): never offered, and its library list (igxelp) is no
    // graphics crash
    let java = folder.join("hs_err_pid125.log");
    std::fs::write(&java, "# There is insufficient memory for the Java Runtime Environment to continue.\n# JRE version:  (25.0.5.1+2)\nCommand Line: -Djpackage.app-path=C:\\Velo Client\\Velo Client Launcher.exe net.veloclient.launcher.LauncherApp\nC:\\Windows\\System32\\igxelpicd64.dll\n").unwrap();
    let later = std::time::SystemTime::now() + std::time::Duration::from_secs(5);
    std::fs::File::options().write(true).open(&java).unwrap().set_modified(later).unwrap();
    assert!(native_crash::scan_in(&env, &[folder.clone()]));
    assert!(std::fs::read_to_string(root.join("logs/safe-graphics.txt")).unwrap().starts_with("1.6.1.5 libGL"));
    let report = native_crash::offer(&env).expect("an unreported crash");
    assert_eq!(report.title, "The launcher crashed last time");
    assert_eq!(report.context["file"], "hs_err_pid123.log");
    assert!(native_crash::offer(&env).is_none(), "each crash is offered once");
    // the next start: reported before, but the safe mode stays for this version
    assert!(native_crash::scan_in(&env, &[folder.clone()]));
    assert!(native_crash::offer(&env).is_none());
    // a new launcher version gets a fresh try
    let newer = {
        let mut e = Env::new("1.6.2".into(), false, root.join("resources"), root.join("nojava"));
        e.root = root.clone();
        e
    };
    assert!(!native_crash::scan_in(&newer, &[folder]));
    assert!(!root.join("logs/safe-graphics.txt").exists());
}

// the Linux handler (signal text, prctl); the Windows one has its own format, see PLATFORMS.md
#[cfg(target_os = "linux")]
#[test]
fn a_native_crash_writes_its_own_log() {
    // the handler is process-wide: run a child of this test binary that crashes on purpose
    if std::env::var("VELO_CRASH_CHILD").is_ok() {
        let logs = PathBuf::from(std::env::var("VELO_CRASH_LOGS").unwrap());
        native_crash::install_handler(&logs, "1.6.1.5");
        // not dumpable: the system must not see this deliberate crash (no core dump, no crash notification)
        // SAFETY: plain prctl, then the deliberate crash
        unsafe {
            assert_eq!(libc::prctl(libc::PR_SET_DUMPABLE, 0), 0);
            std::ptr::write_volatile(8 as *mut u8, 1)
        };
        return;
    }
    let logs = temp("handler");
    let exe = std::env::current_exe().unwrap();
    let status = std::process::Command::new(exe)
        .args(["a_native_crash_writes_its_own_log", "--exact", "--nocapture", "--test-threads=1"])
        .env("VELO_CRASH_CHILD", "1")
        .env("VELO_CRASH_LOGS", &logs)
        .output()
        .unwrap();
    assert!(!status.status.success());
    let file = std::fs::read_dir(&logs).unwrap().flatten().find(|e| e.file_name().to_string_lossy().starts_with("hs_err_pid")).expect("a crash log");
    let text = std::fs::read_to_string(file.path()).unwrap();
    assert!(text.contains("Velo Client Launcher 1.6.1.5") && text.contains("signal 11") && text.contains("Problematic frame:"), "{text}");
    // and the next start recognises it as one of ours
    let root = temp("handler-root");
    let env = env(&root, false);
    native_crash::scan_in(&env, &[logs]);
    assert!(native_crash::offer(&env).is_some());
}

#[test]
fn core_releases_the_waiting_game_through_the_services() {
    let _serial = SERIAL.lock().unwrap_or_else(|e| e.into_inner());
    let root = temp("services");
    let env = env(&root, false);
    let layout = velo_core::paths::Layout::new(&env.root);
    instance(&env, "s1", "26.2");
    let mut settings = velo_core::store::load_settings(&layout);
    settings.instant_play = true;
    velo_core::store::save_settings(&layout, &settings).unwrap();
    velo_core::store::record_quick_launch(&layout, "s1", None).unwrap();
    let spawned = Arc::new(std::sync::Mutex::new(None::<Arc<GameProcess>>));
    let seen = spawned.clone();
    let instant = InstantPlay::new(env.clone(), Box::new(move |_, _| {
        let result = sleeper();
        *seen.lock().unwrap() = Some(result.process.clone());
        Ok(result)
    }));
    let mut inner = Arc::try_unwrap(instant).ok().unwrap();
    inner.memory = Box::new(|| Some((16000, 12000)));
    let instant = Arc::new(inner);
    instant.make_global();
    instant.park(&account("t")).unwrap();
    let game = spawned.lock().unwrap().clone().unwrap();
    // as velo-net's NetServices does it
    struct Releases;
    impl velo_core::services::Services for Releases {
        fn release_instant_play(&self, instance_id: &str) {
            velo_system::instant_play::release(instance_id);
        }
    }
    velo_core::services::set(Arc::new(Releases));
    velo_core::services::get().release_instant_play("s1");
    wait_until("released through velo-core", || !game.is_alive());
    assert!(!instant.has_waiting_game());
}

#[test]
fn the_game_window_watcher_sees_a_marker_split_between_two_looks() {
    let root = temp("window");
    let log = root.join("game.log");
    std::fs::write(&log, "starting\nSound engi").unwrap();
    let mut result = sleeper();
    result.log_file = log.clone();
    let writer = std::thread::spawn(move || {
        std::thread::sleep(Duration::from_millis(600));
        std::fs::OpenOptions::new().append(true).open(log).unwrap().write_all(b"ne started\n").unwrap();
    });
    assert!(velo_system::game::wait_for_game_window(&result));
    writer.join().unwrap();
    result.process.destroy_forcibly();
    result.process.wait();
    assert!(!velo_system::game::wait_for_game_window(&result), "a game that ended minimizes nothing");
}

#[test]
fn first_start_creates_one_default_profile() {
    let root = temp("first");
    let env = env(&root, false);
    // the bundled jar the profile gets; Fabric API comes from the libraries cache or the network
    std::fs::create_dir_all(env.resources.join("gamejars")).unwrap();
    std::fs::write(env.resources.join("gamejars/26.2.jar"), "jar").unwrap();
    let api = env.libraries().join("net/fabricmc/fabric-api/fabric-api/0.161.0+26.2/fabric-api-0.161.0+26.2.jar");
    std::fs::create_dir_all(api.parent().unwrap()).unwrap();
    std::fs::write(api, "api").unwrap();
    assert!(velo_system::startup::ensure_default_profile(&env, &Offline, |_, _| {}));
    let all = velo_core::instance::store::load_all(&env);
    assert_eq!(all.len(), 1);
    assert_eq!((all[0].name.as_deref(), all[0].mc_version.as_deref()), (Some("Velo Client"), Some("26.2")));
    assert!(env.mods_dir(all[0].id.as_deref().unwrap()).join("velo-client-26.2.jar").is_file());
    let marker = std::fs::read_to_string(env.config().join("default-profile-created")).unwrap();
    assert!(velo_system::platform::parse_instant(&marker).is_some_and(|t| (velo_system::platform::now_millis() - t).abs() < 60_000), "{marker}");
    assert!(!velo_system::startup::ensure_default_profile(&env, &Offline, |_, _| {}));
}
