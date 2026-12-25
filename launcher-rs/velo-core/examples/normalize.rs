//! Gate tool: reads one launcher file and prints how it would be saved. Compared with gate/Normalize.java.

use velo_core::{gson, instance::Instance, server::QuickLaunch, server::SavedServer, settings::Settings, store::PlayTime};

fn again<T: serde::de::DeserializeOwned + serde::Serialize>(text: &str, fix: impl FnOnce(&mut T)) -> String {
    let mut value: T = gson::from_str(text).expect("unreadable file");
    fix(&mut value);
    gson::to_string(&value).expect("unwritable value")
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let text = std::fs::read_to_string(&args[2]).expect("no such file");
    let out = match args[1].as_str() {
        "instance" => again::<Instance>(&text, |_| {}),
        "settings" => again::<Settings>(&text, |_| {}),
        "quicklaunch" => again::<Vec<QuickLaunch>>(&text, |_| {}),
        "servers" => again::<Vec<SavedServer>>(&text, |v| v.iter_mut().for_each(SavedServer::normalize)),
        "playtime" => again::<PlayTime>(&text, |_| {}),
        other => velo_core::gate_rewrite::rewrite(other, &text).expect("unreadable file or unknown kind"),
    };
    print!("{out}");
}
