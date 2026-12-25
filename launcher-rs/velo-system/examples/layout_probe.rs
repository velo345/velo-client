//! packaging check helper: asks the launcher's own layout decisions (`app_update::{is_packaged, dirs_for}`) what a given
//! system would look up for a given executable, so gate/platforms/check_bundle.py tests the real code, not a copy of it.
//! layout_probe <windows|macos-arm64|macos-x64|linux-x64> <running exe> [installed exe]   -> one JSON line
use std::path::PathBuf;
use velo_system::app_update;
use velo_system::platform::Os;
use velo_system::update_service::Install;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let os = match args[0].as_str() {
        "windows" | "windows-x64" => Os::Windows,
        "macos-arm64" => Os::Mac { arm: true },
        "macos-x64" => Os::Mac { arm: false },
        _ => Os::Linux { arm: false },
    };
    let exe = PathBuf::from(&args[1]);
    let installed = args.get(2).map_or_else(|| exe.clone(), PathBuf::from);
    let dirs = app_update::dirs_for(os, &Install { exe: installed, hop: None }, &exe).expect("dirs");
    println!(
        "{}",
        serde_json::json!({
            "packaged": app_update::is_packaged(os, &exe),
            "resources": dirs.resources,
            "java_home": dirs.java_home,
            "platform": app_update::platform(os),
        })
    );
}
