//! Dev only: the dialogs the Java tour never opens, with made-up content (the gate script action `dlg:<name>`);
//! gate/app/ExtraDialogs.java opens the same ones in the Java launcher.

use serde_json::json;
use std::path::PathBuf;
use std::rc::Rc;
use velo_core::data::server_profiles::{Check, Hit, Profile, Rule};
use velo_core::instance::Instance;
use velo_doctor::diagnosis::{Action, Diagnosis, Fix, Issue, Severity};
use velo_system::system_health::{Finding, Level};
use velo_ui::prelude::*;

pub fn open(ui: &mut Ui, name: &str) {
    let demo = Instance { id: Some("tour-demo".into()), name: Some("AsteriaSMP".into()), mc_version: Some("26.2".into()), ..Default::default() };
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    match name {
        "doctor" => {
            let fix = Fix::new(
                "Update Sodium",
                Some("Replaces it with the build made for 26.2"),
                vec![Action::Remove { file: PathBuf::from("/tmp/mods/sodium-0.5.jar"), name: "Sodium".into() }],
            );
            let crash = Issue {
                id: "sodium-old".into(),
                severity: Severity::Crash,
                title: "Sodium is too old for this version".into(),
                detail: "Sodium 0.5 can't run on Minecraft 26.2 and stops the game while it loads.".into(),
                fixes: vec![fix],
                tried: Vec::new(),
            };
            let tip = Issue {
                id: "ram".into(),
                severity: Severity::Tip,
                title: "The game could use more memory".into(),
                detail: "It has 2 GB and 6 GB are free.".into(),
                fixes: Vec::new(),
                tried: Vec::new(),
            };
            let diagnosis = Diagnosis { issues: vec![crash, tip], crash_signature: Some("sig-1".into()), crash_summary: Some("Sodium crash".into()), needs_report: false };
            crate::screens::doctor_panel::confirm_launch(ui, &demo, diagnosis, |_, _| {});
        }
        "error" => crate::screens::error_dialog::show(
            ui,
            "Couldn't start the game",
            "Minecraft stopped right after starting. The log below may say why.",
            Some("java.lang.IllegalStateException: demo\n\tat net.minecraft.client.Main.main(Main.java:210)\n\tat net.fabricmc.loader.impl.game.minecraft.MinecraftGameProvider.launch(Unknown Source)".into()),
            Some(PathBuf::from(std::env::var("HOME").unwrap_or_default())),
        ),
        "syscheck-launch" => crate::screens::system_check::confirm_launch(
            ui,
            vec![
                Finding { level: Level::Warn, title: "Low free memory".into(), detail: "Only 1.4 GB of 16 GB is free, the game wants 4 GB.".into() },
                Finding { level: Level::Warn, title: "No swap file".into(), detail: "Without one, a full memory freezes the PC instead of slowing it down.".into() },
            ],
            |_, _| {},
        ),
        "syscheck-all" => crate::screens::system_check::show_all(
            ui,
            vec![
                Finding { level: Level::Ok, title: "Memory".into(), detail: "9.2 GB free of 16 GB.".into() },
                Finding { level: Level::Info, title: "Other clients".into(), detail: "Lunar Client is running.".into() },
                Finding { level: Level::Warn, title: "Disk space".into(), detail: "Only 2 GB are left on this drive.".into() },
            ],
        ),
        "repair" => crate::screens::update_dialog::repair(ui),
        "join" => crate::screens::profile_code::show_join(ui, Rc::new(|_, _| {})),
        "report" => crate::screens::social::report_dialog::show(ui, "069a79f444e94726a5befca90e38aaf5", "Notch", "friend chat"),
        "reportq" => crate::screens::report_questions::show(
            ui,
            json!({
                "id": "r-1", "title": "Crash when opening the Locker", "unread": true,
                "thread": [
                    {"from": "you", "text": "The game crashes when I open the Locker.", "at": now - 7_200_000},
                    {"from": "team", "text": "Thanks! Which Minecraft version and which mods were you using?", "at": now - 3_600_000}
                ]
            }),
        ),
        "rules" => {
            let rule = |value: &str, label: &str| Rule { match_kind: "id".into(), value: value.into(), label: label.into() };
            let profile = Profile {
                id: "demo".into(),
                name: "Hypixel".into(),
                addresses: vec!["mc.hypixel.net".into()],
                recommend: vec![rule("sodium", "Sodium")],
                forbid: vec![rule("xray", "X-Ray")],
                note: None,
            };
            let check = Check {
                profile,
                forbidden: vec![Hit { file: PathBuf::from("/tmp/mods/xray.jar"), mod_name: "X-Ray Ultimate".into(), rule: "X-Ray".into() }],
                missing: vec![rule("sodium", "Sodium")],
            };
            crate::screens::crash_report::server_rules(ui, check, |_, _| {});
        }
        other => eprintln!("gate script: no dialog {other}"),
    }
}
