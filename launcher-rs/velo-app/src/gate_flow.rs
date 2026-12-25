//! Dev only: the typing action of the flows gate (gate/flows), the counterpart of gate/flows/FlowDump.java's `type:`.
//! `type:field#n=text` clicks the n-th visible text input (popups and dialogs first), selects all and types `text`.

use velo_ui::prelude::*;

/// Gate only (`-Dvelo.flows=true`): the tour's offline shortcuts for Modrinth / PhantomMarket lookups are off, so the flows
/// compare the requests Java's tour sends for real (Java has no such shortcut).
pub fn network() -> bool {
    velo_system::flags::get("velo.flows").is_some()
}

pub fn type_into(ui: &mut Ui, win: WindowId, want: &str) {
    let Some((selector, text)) = want.split_once('=') else { return };
    let nth: usize = selector.split_once('#').and_then(|(_, n)| n.parse().ok()).unwrap_or(0);
    let (dump, ids) = ui.dump_bounds_ids(win);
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
    let is_field = |n: &&serde_json::Value| matches!(n["t"].as_str(), Some("TextField" | "TextArea" | "PasswordField")) && shown(n["p"].as_str().unwrap_or(""));
    let mut found: Vec<&serde_json::Value> = nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('o'))).filter(is_field).collect();
    found.extend(nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('0'))).filter(is_field));
    let Some(n) = found.get(nth) else {
        eprintln!("gate script: no text field #{nth}");
        return;
    };
    // Java's `requestFocus()`: the field need not be on screen
    let Some(id) = nodes.iter().position(|m| m["p"] == n["p"]).map(|i| ids[i]) else { return };
    ui.request_focus(id);
    let ctrl = Modifiers { ctrl: true, ..Default::default() };
    ui.key_event(win, KeyCode::A, true, ctrl);
    ui.key_event(win, KeyCode::A, false, ctrl);
    ui.key_event(win, KeyCode::Backspace, true, Modifiers::default());
    ui.key_event(win, KeyCode::Backspace, false, Modifiers::default());
    // one character at a time, as the keyboard does (and as FlowDump.java types)
    for c in text.chars() {
        ui.text_typed(win, &c.to_string());
    }
}

/// Java's `DumpLauncher.press`: the nearest button around the node is fired. False when there is none (the caller clicks).
pub fn press(ui: &mut Ui, win: WindowId, path: &str) -> bool {
    let (dump, ids) = ui.dump_bounds_ids(win);
    let paths: Vec<String> = dump.as_array().map(|a| a.iter().map(|n| n["p"].as_str().unwrap_or("").to_string()).collect()).unwrap_or_default();
    let mut at = path.to_string();
    loop {
        if let Some(i) = paths.iter().position(|p| *p == at) {
            match ui.type_name(ids[i]) {
                "MenuButton" => return false,
                // JavaFX's `fire()`: a check box or toggle switches first, then the action runs (`Ui::fire` only runs the action)
                "ToggleButton" | "CheckBox" => {
                    let on = ui.is_selected(ids[i]);
                    ui.set_selected(ids[i], !on);
                    ui.fire(ids[i]);
                    return true;
                }
                "RadioButton" => {
                    ui.set_selected(ids[i], true);
                    ui.fire(ids[i]);
                    return true;
                }
                "Button" | "Hyperlink" => {
                    ui.fire(ids[i]);
                    return true;
                }
                _ => {}
            }
        }
        match at.rfind('/') {
            Some(cut) => at.truncate(cut),
            None => return false,
        }
    }
}
