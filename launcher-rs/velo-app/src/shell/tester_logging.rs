//! `ui/TesterLogging`: tester launcher only - every click (what was clicked, on which window), key shortcut and
//! window that opens goes to launcher.log, so a tester's report shows exactly what they did before something broke.
//! Typed text is never logged, only which field got focus.

use std::cell::Cell;
use velo_system::log;
use velo_ui::prelude::*;

thread_local! {
    static INSTALLED: Cell<bool> = const { Cell::new(false) };
}

/// `install()`: the main window, and every window made later through [`watch`].
pub fn install(ui: &mut Ui, main: WindowId) {
    if INSTALLED.with(|i| i.replace(true)) {
        return;
    }
    log::info("[tester] detailed action logging on".to_string());
    watch(ui, main);
}

/// `watch(window)`: a window that opened (the Tester window, the sign-in window...).
pub fn watch(ui: &mut Ui, win: WindowId) {
    if !INSTALLED.with(Cell::get) {
        return;
    }
    let title = ui.window_title(win);
    let root = ui.window_root(win);
    let name = describe_window(&title);
    let n = name.clone();
    ui.add_event_filter(root, EventType::MouseClicked, move |ui, e| {
        let button = match e.button {
            MouseButton::Primary => "PRIMARY",
            MouseButton::Secondary => "SECONDARY",
            MouseButton::Middle => "MIDDLE",
            MouseButton::None => "NONE",
        };
        let times = if e.click_count > 1 { format!(" x{}", e.click_count) } else { String::new() };
        log::info(format!("[click] {} ({button}{times}, {n})", describe(ui, e.target)));
    });
    ui.add_event_filter(root, EventType::KeyPressed, move |ui, e| {
        // shortcuts and navigation keys only - never what someone types
        let in_field = ui.prompt_text(e.target).is_some();
        let function = matches!(e.key, KeyCode::F1 | KeyCode::F2 | KeyCode::F3 | KeyCode::F4 | KeyCode::F5 | KeyCode::F6 | KeyCode::F7 | KeyCode::F8 | KeyCode::F9 | KeyCode::F10 | KeyCode::F11 | KeyCode::F12);
        if e.mods.shortcut() || e.mods.alt || function || e.key == KeyCode::Escape || (e.key == KeyCode::Enter && !in_field) {
            log::info(format!(
                "[key] {}{}{:?} on {}",
                if e.mods.shortcut() { "Ctrl+" } else { "" },
                if e.mods.alt { "Alt+" } else { "" },
                e.key,
                describe(ui, e.target)
            ));
        }
    });
    ui.window_listen(win, WindowProp::FocusOwner, move |ui| {
        if let Some(field) = ui.focus_owner(win).filter(|f| ui.prompt_text(*f).is_some()) {
            log::info(format!("[focus] text field {}", describe(ui, field)));
        }
    });
    log::info(format!("[ui] window opened: {name}"));
}

fn describe_window(title: &str) -> String {
    if title.trim().is_empty() {
        "Stage".to_string()
    } else {
        format!("window '{title}'")
    }
}

/// "Button 'Play'" / "Label 'Settings' in .nav-row" - the nearest thing with a text, id or style class.
fn describe(ui: &Ui, target: NodeId) -> String {
    let mut node = Some(target);
    let mut depth = 0;
    while let Some(n) = node.filter(|_| depth < 8) {
        depth += 1;
        let labeled = matches!(ui.type_name(n), "Label" | "Button" | "ToggleButton" | "CheckBox" | "RadioButton" | "Hyperlink" | "MenuButton");
        let text = if labeled {
            Some(ui.get_text(n).trim().to_string()).filter(|t| !t.is_empty())
        } else {
            ui.prompt_text(n).map(|p| format!("field: {p}"))
        };
        if let Some(text) = text {
            let text = if text.chars().count() > 50 { format!("{}...", text.chars().take(50).collect::<String>()) } else { text };
            return format!("{} '{}'", ui.type_name(n), text.replace('\n', " "));
        }
        if let Some(id) = ui.node_id_string(n) {
            return format!("{}#{id}", ui.type_name(n));
        }
        node = ui.parent(n);
    }
    let classes = ui.classes(target);
    format!("{}{}", ui.type_name(target), classes.first().map(|c| format!(".{c}")).unwrap_or_default())
}
