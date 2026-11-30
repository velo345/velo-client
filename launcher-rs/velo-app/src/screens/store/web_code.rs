//! `ui/WebCodeDialog` and `ui/Clipboards`: velo-client.com (or staff.velo-client.com) asked to sign in - the 6-digit
//! code, big, already copied, with a countdown.

use crate::app::app;
use std::cell::RefCell;
use std::time::Instant;
use velo_ui::prelude::*;

/// `Clipboards.copy`: write, read back; true when it is verifiably on the clipboard.
pub fn copy(ui: &mut Ui, text: &str) -> bool {
    for _ in 0..3 {
        ui.set_clipboard_text(text);
        if ui.clipboard_text().as_deref() == Some(text) {
            return true;
        }
    }
    velo_system::log::info("Clipboard: copy failed on every route".to_string());
    false
}

thread_local! {
    static OPEN: RefCell<Option<DialogHandle>> = const { RefCell::new(None) };
}

pub fn show(ui: &mut Ui, code: &str) {
    show_code(
        ui,
        code,
        "Sign in on velo-client.com",
        "Your website sign-in code",
        "Type it on velo-client.com to sign in to the Store. It works once, for 5 minutes.\nDidn't ask for it? Just close this - nobody can use it without seeing it here.",
        "Expired - ask for a new code on the website",
    );
}

/// The staff panel's first sign-in on a new device.
pub fn show_staff(ui: &mut Ui, code: &str) {
    show_code(
        ui,
        code,
        "Velo Staff panel",
        "Staff panel sign-in code",
        "Type it on staff.velo-client.com, then choose a passkey, or a password or pattern with an authenticator app. It works once, for 5 minutes.\nDidn't ask for it? Close this and tell a manager - nobody can use it without seeing it here.",
        "Expired - ask for a new code on staff.velo-client.com",
    );
}

fn show_code(ui: &mut Ui, code: &str, window_title: &str, heading: &str, text: &str, expired: &'static str) {
    if let Some(old) = OPEN.with(|o| o.borrow_mut().take()) {
        old.close(ui);
    }
    // closed to the tray, the window is hidden - bring it back first
    let win = app().shell().win;
    ui.set_iconified(win, false);

    let title = crate::widgets::label(ui, heading, &["error-dialog-title"]);
    let split = code.char_indices().nth(3).map_or(code.len(), |(at, _)| at);
    let pretty = ui.label(&format!("{} {}", &code[..split], &code[split..]));
    ui.set_style(pretty, "-fx-font-family: 'Geist Mono'; -fx-font-size: 44px; -fx-font-weight: bold; -fx-text-fill: -velo-text; -fx-letter-spacing: 6px;");
    let hint = crate::widgets::label(ui, text, &["error-dialog-message"]);
    ui.set_wrap_text(hint, true);
    let left = crate::widgets::label(ui, "", &["error-dialog-message"]);
    let button = crate::widgets::button(ui, "Copy code", &["primary-button"]);
    let again = code.to_string();
    ui.on_action(button, move |ui, _| {
        let ok = copy(ui, &again);
        ui.set_text(button, if ok { "Copied" } else { "Copy failed - type it by hand" });
    });
    let copied = copy(ui, code);
    if !copied {
        ui.set_text(button, "Copy again");
    }

    let until = Instant::now() + std::time::Duration::from_secs(5 * 60);
    let countdown = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| {
        let ms = until.saturating_duration_since(Instant::now()).as_millis() as i64;
        let words = if ms <= 0 {
            expired.to_string()
        } else {
            format!("{}expires in {}:{:02}", if copied { "Copied to your clipboard \u{b7} " } else { "" }, ms / 60_000, ms / 1000 % 60)
        };
        ui.set_text(left, &words);
    })]);
    ui.set_cycle_count(countdown, INDEFINITE);
    ui.play(countdown);

    let root = ui.vbox(12.0, &[title, pretty, left, button, hint]);
    ui.set_alignment(root, Pos::CenterLeft);
    ui.set_padding(root, 6.0);
    ui.set_pref_width(root, 460.0);
    let dialog = Dialog { title: window_title.into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |ui, _| {
        ui.stop_animation(countdown);
        OPEN.with(|o| o.borrow_mut().take());
    });
    ui.show_dialog(win, &handle);
    OPEN.with(|o| *o.borrow_mut() = Some(handle));
}
