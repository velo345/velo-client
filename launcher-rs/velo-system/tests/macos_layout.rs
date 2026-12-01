//! The macOS bundle layout as the launcher's own decisions see it, asked from Linux with `Os::Mac` (the fake-system seam):
//! where `resources/` and `runtime/` are looked up, what makes an executable "installed", and that an app-zip update only
//! hops into a whole `.app` (so the Dock icon and the plist keys survive the hop). The same decisions are run against a
//! packaged bundle by gate/platforms/macos_bundle.sh.

use serde_json::json;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use velo_core::env::Env;
use velo_system::platform::Os;
use velo_system::server::Offline;
use velo_system::update_service::{Install, Updater};
use velo_system::app_update;

const ARM: Os = Os::Mac { arm: true };
const APP: &str = "Velo Client Launcher.app";

fn temp(name: &str) -> PathBuf {
    let dir = Path::new(env!("CARGO_TARGET_TMPDIR")).join(format!("velo-macos-layout-{}-{name}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    dir
}

fn env(root: &Path) -> Arc<Env> {
    let mut env = Env::new("1.6.1.5".into(), false, root.join("resources"), root.join("nojava"));
    env.root = root.to_path_buf();
    env.shared_root = root.to_path_buf();
    Arc::new(env)
}

/// An updater that believes it runs on a Mac, installed as `<root>/Applications/<APP>`.
fn mac_updater(root: &Path) -> Updater {
    let exe = root.join("Applications").join(APP).join("Contents/MacOS/velo-launcher");
    std::fs::create_dir_all(exe.parent().unwrap()).unwrap();
    std::fs::write(&exe, "").unwrap();
    std::fs::write(exe.parent().unwrap().parent().unwrap().join("Info.plist"), "<plist/>").unwrap();
    let mut u = Updater::new(env(root), Some(Install { exe, hop: None }), Arc::new(Offline));
    u.os = ARM;
    u
}

fn zip(files: &[(&str, &[u8], u32)]) -> Vec<u8> {
    let mut out = std::io::Cursor::new(Vec::new());
    let mut w = zip::ZipWriter::new(&mut out);
    for (name, body, mode) in files {
        w.start_file::<_, ()>(*name, zip::write::SimpleFileOptions::default().unix_permissions(*mode)).unwrap();
        w.write_all(body).unwrap();
    }
    w.finish().unwrap();
    out.into_inner()
}

fn manifest_json(binary: &str, files: &[&str]) -> String {
    let java = env(Path::new("/x")).java_feature;
    json!({"kind": "native", "platform": "macos-arm64", "javaFeature": java, "files": files, "binary": binary}).to_string()
}

#[test]
fn data_lives_in_contents_resources_only_in_a_mac_bundle() {
    let exe = Path::new("/Applications/Velo Client Launcher.app/Contents/MacOS/velo-launcher");
    assert_eq!(app_update::data_dir(ARM, exe).unwrap(), Path::new("/Applications/Velo Client Launcher.app/Contents/Resources"));
    assert_eq!(app_update::data_dir(Os::Mac { arm: false }, exe).unwrap(), Path::new("/Applications/Velo Client Launcher.app/Contents/Resources"));
    // the same path on any other system, and a Mac executable outside a bundle: beside the executable, as before
    for os in [Os::Windows, Os::Linux { arm: false }] {
        assert_eq!(app_update::data_dir(os, exe).unwrap(), Path::new("/Applications/Velo Client Launcher.app/Contents/MacOS"));
    }
    let loose = Path::new("/Users/p/.velo-client/launcher-native/1.7/velo-launcher");
    assert_eq!(app_update::data_dir(ARM, loose).unwrap(), loose.parent().unwrap());
    // a folder that only looks like a bundle (no .app) is no bundle
    let fake = Path::new("/opt/x/Contents/MacOS/velo-launcher");
    assert_eq!(app_update::data_dir(ARM, fake).unwrap(), fake.parent().unwrap());
}

#[test]
fn installed_means_info_plist_in_a_bundle_and_manifest_elsewhere() {
    let root = temp("installed");
    let exe = root.join(APP).join("Contents/MacOS/velo-launcher");
    std::fs::create_dir_all(exe.parent().unwrap()).unwrap();
    std::fs::write(&exe, "").unwrap();
    assert!(!app_update::is_packaged(ARM, &exe), "no Info.plist yet");
    // nothing but code may sit in Contents/MacOS: a manifest there does not make an install (and must not be needed)
    std::fs::write(exe.with_file_name("velo-launcher-app.json"), "{}").unwrap();
    assert!(!app_update::is_packaged(ARM, &exe));
    std::fs::write(root.join(APP).join("Contents/Info.plist"), "<plist/>").unwrap();
    assert!(app_update::is_packaged(ARM, &exe));
    // Linux asks for the manifest beside the executable
    assert!(app_update::is_packaged(Os::Linux { arm: false }, &exe));
    std::fs::remove_file(exe.with_file_name("velo-launcher-app.json")).unwrap();
    assert!(!app_update::is_packaged(Os::Linux { arm: false }, &exe));
}

#[test]
fn a_hopped_mac_version_uses_its_own_resources_and_the_installed_bundles_java() {
    let installed = Install { exe: "/Applications/Velo Client Launcher.app/Contents/MacOS/velo-launcher".into(), hop: Some("1.7.0".into()) };
    let running = Path::new("/Users/p/.velo-client/launcher-native/1.7.0/Velo Client Launcher.app/Contents/MacOS/velo-launcher");
    let dirs = app_update::dirs_for(ARM, &installed, running).unwrap();
    assert_eq!(dirs.resources, Path::new("/Users/p/.velo-client/launcher-native/1.7.0/Velo Client Launcher.app/Contents/Resources/resources"));
    assert_eq!(dirs.java_home, Path::new("/Applications/Velo Client Launcher.app/Contents/Resources/runtime"));
    // the arguments a hop passes
    let args: Vec<String> = vec!["--app-hop=1.7.0".into(), format!("--installed-exe={}", installed.exe.display())];
    let found = app_update::detect_install_for(ARM, &args).unwrap();
    assert_eq!((found.exe, found.hop.as_deref()), (installed.exe.clone(), Some("1.7.0")));
}

#[test]
fn an_app_zip_with_a_bundle_is_accepted_and_the_hop_runs_the_binary_inside_it() {
    let root = temp("hop");
    let u = mac_updater(&root);
    let binary = format!("{APP}/Contents/MacOS/velo-launcher");
    let plist = format!("{APP}/Contents/Info.plist");
    let data = format!("{APP}/Contents/Resources/resources/gamejars/1.21.11.jar");
    let manifest = manifest_json(&binary, &[&binary, &plist, &data]);
    let file = root.join("update.zip");
    std::fs::write(
        &file,
        zip(&[
            ("velo-launcher-app.json", manifest.as_bytes(), 0o644),
            (&binary, b"\xcf\xfa\xed\xfe", 0o644), // the zip lost the execute bit: the unpacker must set it
            (&plist, b"<plist/>", 0o644),
            (&data, b"jar", 0o644),
        ]),
    )
    .unwrap();
    app_update::install_zip(&u, &file, "1.7.0", &|_| {}).unwrap();
    assert!(app_update::is_staged(&u, "1.7.0"));
    let (version, hop_binary) = app_update::next_hop(&u, &[]).expect("hop");
    assert_eq!(version, "1.7.0");
    assert_eq!(hop_binary, root.join("launcher-native/1.7.0").join(&binary));
    // the hop runs inside a whole bundle, and finds its data and the installed bundle's Java
    assert!(app_update::is_packaged(ARM, &hop_binary));
    let dirs = app_update::dirs_for(ARM, u.install.as_ref().unwrap(), &hop_binary).unwrap();
    assert!(dirs.resources.join("gamejars/1.21.11.jar").is_file(), "{}", dirs.resources.display());
    assert_eq!(dirs.java_home, root.join("Applications").join(APP).join("Contents/Resources/runtime"));
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        assert_eq!(std::fs::metadata(&hop_binary).unwrap().permissions().mode() & 0o777, 0o755);
    }
}

#[test]
fn a_flat_app_zip_is_refused_on_a_mac() {
    // the old layout: the binary beside the data, no bundle - a hop into it would leave the Dock icon and plist behind
    let root = temp("flat");
    let u = mac_updater(&root);
    let manifest = manifest_json("velo-launcher", &["resources/x"]);
    let file = root.join("update.zip");
    std::fs::write(&file, zip(&[("velo-launcher-app.json", manifest.as_bytes(), 0o644), ("velo-launcher", b"x", 0o755), ("resources/x", b"x", 0o644)])).unwrap();
    let error = app_update::install_zip(&u, &file, "1.7.0", &|_| {}).unwrap_err().to_string();
    assert!(error.contains("not a macOS app bundle"), "{error}");
    assert!(!root.join("launcher-native/1.7.0").exists() && !root.join("launcher-native/current.txt").exists());
    // a bundle without Info.plist is as bad
    let binary = format!("{APP}/Contents/MacOS/velo-launcher");
    let manifest = manifest_json(&binary, &[&binary]);
    std::fs::write(&file, zip(&[("velo-launcher-app.json", manifest.as_bytes(), 0o644), (&binary, b"x", 0o755)])).unwrap();
    assert!(app_update::install_zip(&u, &file, "1.7.0", &|_| {}).unwrap_err().to_string().contains("not a macOS app bundle"));
}
