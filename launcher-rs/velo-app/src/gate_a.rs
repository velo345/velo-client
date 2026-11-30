//! Dev only: the gate steps of the instance / dialog / settings screens (the Java tour's step names).

use crate::app::App;
use crate::data;
use std::rc::Rc;
use velo_ui::prelude::*;

fn first_profile(app: &Rc<App>) -> Option<velo_core::instance::Instance> {
    data::instances(&app.env).into_iter().next()
}

/// Opens what the Java tour step `name` opens. False when the step is not one of these.
pub fn step(app: &Rc<App>, ui: &mut Ui, name: &str) -> bool {
    match name {
        "02-profile" => {
            let Some(instance) = first_profile(app) else { return false };
            crate::screens::instance::show(app, ui, &instance);
        }
        "06-servers" => app.navigate(ui, "servers"),
        "10b-dialog-server" => {
            crate::screens::servers::edit_dialog(ui, "Add Server", "", "", 25565, None, |_, _| {});
        }
        "10-dialog-profile" => {
            crate::screens::instance_edit::show(ui, "New profile", "", None, None, |_, _| {});
        }
        "09-switch" => app.navigate(ui, "client-import"),
        "08-themes" => app.navigate(ui, "themes"),
        "10c-dialog-confirm" => {
            // the Java tour shows the dialog over the page of the step before
            app.navigate(ui, "client-import");
            let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
            dialog.header_text = Some("Delete \"AsteriaSMP\"?".into());
            dialog.content_text = Some("Its mods, worlds and settings are removed from this PC. This can't be undone.".into());
            ui.show_alert(app.shell().win, dialog, |_, _| {});
        }
        _ => return false,
    }
    true
}

/// `-Dvelo.gateScript=<file>`: the steps the Java tour doesn't have (gate/app/DumpLauncher.java `drive`): per line
/// "name action;action" with text:Label[#n], class:name[#n], wait:ms and close.
pub fn script(app: &Rc<App>, ui: &mut Ui, out: &std::path::Path) {
    let Some(file) = velo_system::flags::get("velo.gateScript") else { return };
    let Ok(text) = std::fs::read_to_string(file) else { return };
    let win = app.shell().win;
    // the Java driver starts on Home
    app.navigate(ui, "home");
    pulse(ui, 6000);
    for line in text.lines().filter(|l| !l.trim().is_empty() && !l.starts_with('#')) {
        let Some((name, actions)) = line.split_once(' ') else { continue };
        for action in actions.split(';') {
            if let Some(ms) = action.strip_prefix("wait:") {
                pulse(ui, ms.parse().unwrap_or(0));
                continue;
            }
            act(ui, win, action);
            pulse(ui, 900);
        }
        pulse(ui, 2600);
        if let Err(e) = ui.save_png(win, &out.join(format!("{name}.png"))) {
            eprintln!("{name}: {e}");
        }
        let bounds = ui.dump_bounds(win);
        let _ = std::fs::write(out.join(format!("{name}.json")), bounds.to_string());
    }
}

fn pulse(ui: &mut Ui, ms: u32) {
    for _ in 0..ms / 16 {
        ui.pulse(Some(16.0));
        std::thread::sleep(std::time::Duration::from_millis(2));
    }
}

fn act(ui: &mut Ui, win: WindowId, action: &str) {
    if action == "close" {
        ui.key_event(win, KeyCode::Escape, true, Modifiers::default());
        ui.key_event(win, KeyCode::Escape, false, Modifiers::default());
        return;
    }
    let Some((kind, want)) = action.split_once(':') else { return };
    let (want, nth) = match want.rsplit_once('#') {
        Some((w, n)) => (w, n.parse().unwrap_or(0)),
        None => (want, 0usize),
    };
    let dump = ui.dump_bounds(win);
    let nodes = dump.as_array().cloned().unwrap_or_default();
    let visible: std::collections::HashMap<String, bool> =
        nodes.iter().map(|n| (n["p"].as_str().unwrap_or("").to_string(), n["v"].as_bool().unwrap_or(false))).collect();
    let shown = |p: &str| {
        let mut at = String::new();
        p.split('/').all(|part| {
            if !at.is_empty() {
                at.push('/');
            }
            at.push_str(part);
            visible.get(&at).copied().unwrap_or(true)
        })
    };
    let hit = |n: &&serde_json::Value| {
        let matches = if kind == "class" {
            n["c"].as_array().is_some_and(|c| c.iter().any(|c| c.as_str() == Some(want)))
        } else {
            n["text"].as_str() == Some(want)
        };
        matches && shown(n["p"].as_str().unwrap_or(""))
    };
    // popups and dialogs first (the topmost last), then the window
    let mut found: Vec<&serde_json::Value> = nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('o'))).filter(hit).collect();
    found.extend(nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('0'))).filter(hit));
    let Some(n) = found.get(nth) else {
        eprintln!("gate script: nothing matches {action}");
        return;
    };
    let at = |k: &str, size: &str| n[k].as_f64().unwrap_or(0.0) + n[size].as_f64().unwrap_or(0.0) / 2.0;
    let (x, y) = (at("x", "w"), at("y", "h"));
    ui.pointer_moved(win, Some((x, y)));
    ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
    ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
}
