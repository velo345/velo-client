//! `ui/SignInDialog` and `LauncherApp.beginSignIn`: the "device code" sign-in as a guided 3-step flow - the code is
//! shown big and copied first, and the Microsoft page only opens when the user clicks "Open login page".

use crate::app::{app, App};
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_net::auth::microsoft::{Cancel, MicrosoftAuth};
use velo_ui::prelude::*;

const LOGIN_URL_FALLBACK: &str = "https://www.microsoft.com/link";

/// Everything the flow updates once the real code arrives.
#[derive(Clone)]
struct View {
    win: WindowId,
    code: NodeId,
    copied: NodeId,
    status: NodeId,
    copy: NodeId,
    open: NodeId,
    link: NodeId,
    steps: [NodeId; 3],
    url: Rc<RefCell<String>>,
    code_text: Rc<RefCell<String>>,
    closed: Rc<Cell<bool>>,
}

impl View {
    fn set_step(&self, ui: &mut Ui, active: usize) {
        for (i, step) in self.steps.iter().enumerate() {
            ui.remove_class(*step, "signin-step-active");
            ui.remove_class(*step, "signin-step-done");
            if i < active {
                ui.add_class(*step, "signin-step-done");
            } else if i == active {
                ui.add_class(*step, "signin-step-active");
            }
        }
    }

    fn fill(&self, ui: &mut Ui, user_code: &str, verification_uri: &str) {
        let url = if verification_uri.trim().is_empty() { LOGIN_URL_FALLBACK } else { verification_uri };
        *self.url.borrow_mut() = url.to_string();
        *self.code_text.borrow_mut() = user_code.to_string();
        ui.set_text(self.code, user_code);
        ui.set_text(self.link, url);
        ui.set_disable(self.copy, false);
        ui.set_disable(self.open, false);
        ui.set_clipboard_text(user_code);
        ui.set_text(self.copied, "Copied to your clipboard");
        ui.set_text(self.status, "Next: open the login page, paste the code, then sign in.");
        self.set_step(ui, 1);
        pop(ui, self.code);
    }

    fn close(&self, ui: &mut Ui) {
        if !self.closed.replace(true) {
            ui.close_window(self.win);
        }
    }
}

/// `beginSignIn`.
pub fn begin(app_: &Rc<App>, ui: &mut Ui) {
    let view = build(app_, ui);
    let auth = MicrosoftAuth::velo();
    let cancel: Cancel = auth.cancel_handle();
    let mut handle = ui.handle();
    let (code_tx, code_rx) = std::sync::mpsc::channel::<(String, String)>();
    // the code arrives while the flow still runs: a second hop onto the UI thread
    let v = view.clone();
    let waiting = Rc::new(code_rx);
    let poll_code = waiting.clone();
    let code_view = view.clone();
    let code_timer = ui.timeline(vec![KeyFrame::new(100.0, vec![]).with_action(move |ui| {
        if let Ok((code, uri)) = poll_code.try_recv() {
            if !code_view.closed.get() {
                code_view.fill(ui, &code, &uri);
            }
        }
    })]);
    ui.set_cycle_count(code_timer, INDEFINITE);
    ui.play(code_timer);
    let session_slot = Rc::new(Cell::new(false));
    let finished = session_slot.clone();
    widgets::background(
        ui,
        move || {
            auth.sign_in_with_device_code(|code| {
                let _ = code_tx.send((code.user_code.clone(), code.verification_uri.clone()));
                // wake the UI so the timer picks it up at once
                handle.run_later(|_| {});
            })
        },
        move |ui, result| {
            finished.set(true);
            ui.stop_animation(code_timer);
            if v.closed.get() {
                // cancelled by the user - no "Sign-in failed" pop-up
                return;
            }
            v.close(ui);
            match result {
                Ok(session) => app().on_signed_in(ui, session),
                Err(e) => app().show_placeholder_alert(ui, "Sign-in failed", &e.to_string()),
            }
        },
    );
    let v = view.clone();
    let c = cancel.clone();
    ui.set_on_close_request(view.win, move |_| {
        c.cancel();
        v.closed.set(true);
        true
    });
    if let Some(button) = ui.lookup(ui.window_root(view.win), ".ghost-button") {
        let v = view.clone();
        ui.on_action(button, move |ui, _| {
            cancel.cancel();
            v.close(ui);
        });
    }
}

/// Dev only (screenshot tour): the dialog with a sample code, no network.
pub fn demo(app_: &Rc<App>, ui: &mut Ui) -> WindowId {
    let view = build(app_, ui);
    if let Some(button) = ui.lookup(ui.window_root(view.win), ".ghost-button") {
        let v = view.clone();
        ui.on_action(button, move |ui, _| v.close(ui));
    }
    let v = view.clone();
    widgets::later(ui, 500.0, move |ui| v.fill(ui, "H7KQ-2XRM", LOGIN_URL_FALLBACK));
    view.win
}

fn build(app_: &Rc<App>, ui: &mut Ui) -> View {
    let heading = widgets::label(ui, "Sign in with Microsoft", &["signin-heading"]);
    let sub = widgets::label(ui, "Use the Microsoft account that owns Minecraft.", &["signin-sub"]);
    let step_row = ui.hbox(6.0, &[]);
    ui.set_alignment(step_row, Pos::Center);
    let steps = ["1  Copy code", "2  Open login page", "3  Sign in"].map(|name| widgets::label(ui, name, &["signin-step"]));
    ui.add_all(step_row, &steps);

    let code_caption = widgets::label(ui, "YOUR SIGN-IN CODE", &["signin-caption"]);
    let code = widgets::label(ui, "\u{b7} \u{b7} \u{b7} \u{b7} \u{b7} \u{b7} \u{b7} \u{b7}", &["signin-code"]);
    let copy = widgets::button(ui, "Copy", &["signin-copy"]);
    ui.set_disable(copy, true);
    let code_row = ui.hbox(12.0, &[code, copy]);
    ui.set_alignment(code_row, Pos::Center);
    let copied = widgets::label(ui, "", &["signin-copied"]);
    let code_card = ui.vbox(8.0, &[code_caption, code_row, copied]);
    ui.set_alignment(code_card, Pos::Center);
    ui.add_class(code_card, "signin-code-card");

    let note = widgets::label(ui, "This code comes from this window. It is not a code from your email, phone or authenticator app.", &["signin-note"]);
    ui.set_wrap_text(note, true);
    let open = widgets::button(ui, "Open login page", &["primary-button"]);
    ui.set_default_button(open, true);
    ui.set_disable(open, true);
    ui.set_max_width(open, MAX);
    let cancel = widgets::button(ui, "Cancel", &["ghost-button"]);
    ui.set_hgrow(open, Priority::Always);
    let actions = ui.hbox(10.0, &[cancel, open]);
    ui.set_alignment(actions, Pos::Center);

    // browser didn't open? the address to paste into any browser yourself (or open on your phone)
    let link_caption = widgets::label(ui, "Browser didn't open? Paste this link into any browser - also works on your phone:", &["signin-note"]);
    ui.set_wrap_text(link_caption, true);
    let link = ui.text_field(LOGIN_URL_FALLBACK);
    ui.set_editable(link, false);
    ui.set_focus_traversable(link, false);
    ui.on_mouse_clicked(link, move |ui, _| ui.select_all(link));
    ui.set_hgrow(link, Priority::Always);
    let copy_link = widgets::button(ui, "Copy link", &["signin-copy"]);
    let link_row = ui.hbox(8.0, &[link, copy_link]);
    ui.set_alignment(link_row, Pos::CenterLeft);
    let link_box = ui.vbox(6.0, &[link_caption, link_row]);

    let spinner = ui.progress_indicator(-1.0);
    ui.set_pref_size(spinner, 16.0, 16.0);
    ui.set_max_size(spinner, 16.0, 16.0);
    let status = widgets::label(ui, "Requesting a sign-in code...", &["signin-status"]);
    ui.set_wrap_text(status, true);
    let status_row = ui.hbox(8.0, &[spinner, status]);
    ui.set_alignment(status_row, Pos::CenterLeft);

    let boxed = ui.vbox(16.0, &[heading, sub, step_row, code_card, note, actions, link_box, status_row]);
    ui.set_alignment(boxed, Pos::TopCenter);
    ui.set_padding(boxed, 28.0);
    ui.add_class(boxed, "signin-dialog");
    ui.set_pref_width(boxed, 440.0);
    ui.set_margin(sub, (-12.0, 0.0, 0.0, 0.0));
    // same theme colours as the main window
    let theme = ui.style(app_.shell().layers);
    ui.set_style(boxed, &theme);

    let owner = app_.shell().win;
    let (ow, oh) = ui.window_size(owner);
    let origin = ui.window_position(owner);
    // the window is as high as the card (a Stage sizes to its scene)
    ui.add_class(boxed, "root");
    ui.apply_css(boxed);
    let height = ui.pref_height(boxed, 440.0).max(200.0);
    let (x, y) = (origin.x + (ow - 440.0) / 2.0, origin.y + (oh - height) / 2.0);
    let spec = WindowSpec {
        title: "Sign in with Microsoft".into(),
        width: 440.0,
        height,
        undecorated: true,
        transparent: true,
        resizable: false,
        placement: Some(std::sync::Arc::new(move |_| velo_ui::window_placement::Placement {
            x,
            y,
            width: 440.0,
            height,
            min_width: 0.0,
            min_height: 0.0,
        })),
        ..Default::default()
    };
    let win = ui.create_window(spec, boxed);
    let view = View {
        win,
        code,
        copied,
        status,
        copy,
        open,
        link,
        steps,
        url: Rc::new(RefCell::new(LOGIN_URL_FALLBACK.to_string())),
        code_text: Rc::default(),
        closed: Rc::default(),
    };
    view.set_step(ui, 0);

    let v = view.clone();
    ui.on_action(copy, move |ui, _| {
        let text = v.code_text.borrow().clone();
        ui.set_clipboard_text(&text);
        ui.set_text(v.copied, "Copied again");
        pop(ui, v.copied);
    });
    let v = view.clone();
    ui.on_action(open, move |ui, _| {
        let url = v.url.borrow().clone();
        let status = v.status;
        let link = v.link;
        widgets::background(
            ui,
            move || open_in_browser(&url),
            move |ui, ok| {
                if !ok && ui.exists(status) {
                    ui.set_text(status, "Couldn't open a browser - copy the link below and open it yourself.");
                    ui.request_focus(link);
                    ui.select_all(link);
                }
            },
        );
        v.set_step(ui, 2);
        ui.set_text(v.status, "Paste the code on the Microsoft page and sign in - this window finishes by itself.");
    });
    let v = view.clone();
    ui.on_action(copy_link, move |ui, _| {
        let text = ui.get_text(v.link);
        ui.set_clipboard_text(&text);
        ui.set_text(v.copied, "Link copied - paste it in your browser, then copy the code again");
        ui.set_text(v.copy, "Copy code");
        pop(ui, v.copied);
    });
    // the entrance
    ui.set_opacity(boxed, 0.0);
    ui.set_scale(boxed, 0.96);
    let fade = ui.fade(180.0, boxed, None, Some(1.0));
    let grow = ui.scale_transition(220.0, boxed, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(grow, Interpolator::Spline(0.2, 0.9, 0.3, 1.0));
    let both = ui.parallel(vec![fade, grow]);
    ui.play(both);
    view
}

/// A quick scale "pop" to draw the eye to something that just changed.
fn pop(ui: &mut Ui, node: NodeId) {
    let up = ui.scale_transition(120.0, node, (Some(1.0), Some(1.0)), (Some(1.06), Some(1.06)));
    ui.set_auto_reverse(up, true);
    ui.set_cycle_count(up, 2);
    ui.play(up);
}

fn open_in_browser(url: &str) -> bool {
    let mut command = if cfg!(target_os = "windows") {
        let mut c = std::process::Command::new("rundll32");
        c.arg("url.dll,FileProtocolHandler");
        c
    } else if cfg!(target_os = "macos") {
        std::process::Command::new("open")
    } else {
        std::process::Command::new("xdg-open")
    };
    command.arg(url).spawn().is_ok()
}
