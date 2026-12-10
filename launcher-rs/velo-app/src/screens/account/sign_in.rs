//! `ui/SignInDialog` and `LauncherApp.beginSignIn`. The browser sign-in first: one "Sign in with Microsoft" button,
//! Microsoft's page opens in the browser and the launcher finishes by itself when the browser comes back to it.
//! "Trouble? Use a code instead" is the old "device code" flow as a guided 3-step dialog - the code is shown big and copied first, and the Microsoft page only opens when
//! the user clicks "Open login page" (for browsers that can't reach this PC's localhost).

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

/// The browser sign-in dialog. Two states: one big "Sign in with Microsoft" button, then a calm "finish in your
/// browser" wait. No code anywhere unless the player picks "Use a code instead".
#[derive(Clone)]
struct BrowserView {
    app: Rc<App>,
    win: WindowId,
    heading: NodeId,
    sub: NodeId,
    ready: NodeId,
    waiting: NodeId,
    status: NodeId,
    again: NodeId,
    url: Rc<RefCell<String>>,
    /// The running flow's cancel handle; a new attempt cancels the old one.
    cancel: Rc<RefCell<Option<Cancel>>>,
    /// Which attempt is current: answers from an older one are dropped.
    run: Rc<Cell<u32>>,
    closed: Rc<Cell<bool>>,
}

impl BrowserView {
    fn close(&self, ui: &mut Ui) {
        if let Some(c) = self.cancel.borrow_mut().take() {
            c.cancel();
        }
        if !self.closed.replace(true) {
            ui.close_window(self.win);
        }
    }

    fn show_ready(&self, ui: &mut Ui, sub: &str) {
        ui.set_text(self.heading, "Sign in with Microsoft");
        ui.set_text(self.sub, sub);
        ui.set_shown(self.ready, true);
        ui.set_shown(self.waiting, false);
        ui.set_shown(self.again, false);
    }

    fn show_waiting(&self, ui: &mut Ui) {
        ui.set_text(self.heading, "Finish signing in in your browser");
        ui.set_text(self.sub, "Pick your Microsoft account there - Velo continues by itself.");
        ui.set_text(self.status, "Opening your browser...");
        ui.set_shown(self.ready, false);
        ui.set_shown(self.waiting, true);
        ui.set_shown(self.again, true);
    }

    fn opened(&self, ui: &mut Ui, url: &str, browser_opened: bool) {
        *self.url.borrow_mut() = url.to_string();
        if browser_opened {
            ui.set_text(self.status, "Waiting for Microsoft...");
        } else {
            self.could_not_open(ui);
        }
    }

    /// No browser came up: the address goes to the clipboard instead.
    fn could_not_open(&self, ui: &mut Ui) {
        let url = self.url.borrow().clone();
        ui.set_clipboard_text(&url);
        ui.set_text(self.status, "Couldn't open your browser - the link is copied, paste it into your browser.");
    }
}

/// `beginSignIn` for a sign-in the player asked for (a "Sign in" button): the browser opens at once.
pub fn begin(app_: &Rc<App>, ui: &mut Ui) {
    let view = build_browser(app_, ui, "Use the Microsoft account that owns Minecraft.");
    start(&view, ui, false);
}

/// A sign-in the launcher needs (Play without an account, an expired sign-in): the dialog asks first, with one
/// big button.
pub fn ask(app_: &Rc<App>, ui: &mut Ui, why: &str) {
    build_browser(app_, ui, why);
}

/// One attempt: listen on localhost, open Microsoft's page, wait, finish.
fn start(view: &BrowserView, ui: &mut Ui, other_account: bool) {
    let auth = if other_account { MicrosoftAuth::velo().other_account() } else { MicrosoftAuth::velo() };
    if let Some(old) = view.cancel.replace(Some(auth.cancel_handle())) {
        old.cancel();
    }
    let run = view.run.get() + 1;
    view.run.set(run);
    view.url.borrow_mut().clear();
    view.show_waiting(ui);
    let handle = ui.handle();
    let (url_tx, url_rx) = std::sync::mpsc::channel::<(String, bool)>();
    // the address arrives while the flow still runs: a second hop onto the UI thread
    let url_view = view.clone();
    let url_timer = ui.timeline(vec![KeyFrame::new(100.0, vec![]).with_action(move |ui| {
        if let Ok((url, browser_opened)) = url_rx.try_recv() {
            if !url_view.closed.get() && url_view.run.get() == run {
                url_view.opened(ui, &url, browser_opened);
            }
        }
    })]);
    ui.set_cycle_count(url_timer, INDEFINITE);
    ui.play(url_timer);
    let v = view.clone();
    widgets::background(
        ui,
        move || {
            auth.sign_in_with_browser(|url| {
                let _ = url_tx.send((url.to_string(), open_in_browser(url)));
                handle.run_later(|_| {});
            })
        },
        move |ui, result| {
            ui.stop_animation(url_timer);
            if v.closed.get() || v.run.get() != run {
                // cancelled, switched to the code, or an older attempt - no "Sign-in failed" pop-up
                return;
            }
            v.cancel.borrow_mut().take();
            match result {
                Ok(session) => {
                    v.close(ui);
                    app().on_signed_in(ui, session);
                    to_front(ui);
                }
                Err(e) if e.no_loopback => {
                    velo_core::log::warn(format!("Browser sign-in unavailable, using a code: {e}"));
                    v.close(ui);
                    begin_device_code(&v.app, ui);
                }
                Err(e) if e.cancelled => {
                    // cancelled in the browser: back to the button
                    v.show_ready(ui, &e.message);
                    to_front(ui);
                    ui.window_request(v.win, WindowRequest::RequestFocus);
                }
                Err(e) => {
                    v.close(ui);
                    to_front(ui);
                    app().show_placeholder_alert(ui, "Sign-in failed", &e.to_string());
                }
            }
        },
    );
}

/// Dev only (screenshot tour): the dialog's button state, or its wait (no network, no browser).
pub fn demo_browser(app_: &Rc<App>, ui: &mut Ui, waiting: bool) -> WindowId {
    let view = build_browser(app_, ui, "Use the Microsoft account that owns Minecraft.");
    if waiting {
        view.show_waiting(ui);
        let v = view.clone();
        widgets::later(ui, 300.0, move |ui| v.opened(ui, "https://login.microsoftonline.com/", true));
    }
    view.win
}

fn build_browser(app_: &Rc<App>, ui: &mut Ui, why: &str) -> BrowserView {
    let heading = widgets::label(ui, "Sign in with Microsoft", &["signin-heading"]);
    ui.set_wrap_text(heading, true);
    let sub = widgets::label(ui, why, &["signin-sub"]);
    ui.set_wrap_text(sub, true);

    let sign_in = widgets::button(ui, "Sign in with Microsoft", &["primary-button", "button-lg"]);
    let glyph = icons::icon(ui, "user", 15.0, Rgba::WHITE);
    ui.set_graphic(sign_in, Some(glyph));
    ui.set_default_button(sign_in, true);
    ui.set_max_width(sign_in, MAX);
    let ready = ui.vbox(0.0, &[sign_in]);
    ui.set_alignment(ready, Pos::Center);

    let spinner = ui.progress_indicator(-1.0);
    ui.set_pref_size(spinner, 16.0, 16.0);
    ui.set_max_size(spinner, 16.0, 16.0);
    let status = widgets::label(ui, "Opening your browser...", &["signin-status"]);
    ui.set_wrap_text(status, true);
    let waiting = ui.hbox(8.0, &[spinner, status]);
    ui.set_alignment(waiting, Pos::Center);
    // as high as the big button, so the window keeps its size between the two states
    ui.set_min_size(waiting, 0.0, 46.0);

    let cancel = widgets::button(ui, "Cancel", &["ghost-button"]);
    ui.set_max_width(cancel, MAX);
    let again = widgets::button(ui, "Open the page again", &["signin-switch"]);
    let use_code = widgets::button(ui, "Trouble? Use a code instead", &["signin-switch"]);
    let links = ui.hbox(6.0, &[again, use_code]);
    ui.set_alignment(links, Pos::Center);

    // the browser keeps its Microsoft account signed in: this one asks for the email again
    let other = widgets::button(ui, "Use a different Microsoft account", &["signin-switch"]);
    let other_row = ui.hbox(0.0, &[other]);
    ui.set_alignment(other_row, Pos::Center);
    ui.set_margin(other_row, (-10.0, 0.0, 0.0, 0.0));

    let boxed = ui.vbox(16.0, &[heading, sub, ready, waiting, cancel, links, other_row]);
    ui.set_margin(sub, (-12.0, 0.0, 0.0, 0.0));
    ui.set_shown(waiting, false);
    ui.set_shown(again, false);
    let win = dialog_window(app_, ui, boxed);
    let view = BrowserView {
        app: app_.clone(),
        win,
        heading,
        sub,
        ready,
        waiting,
        status,
        again,
        url: Rc::default(),
        cancel: Rc::default(),
        run: Rc::default(),
        closed: Rc::default(),
    };

    let v = view.clone();
    ui.on_action(sign_in, move |ui, _| start(&v, ui, false));
    let v = view.clone();
    ui.on_action(other, move |ui, _| start(&v, ui, true));
    let v = view.clone();
    ui.on_action(cancel, move |ui, _| v.close(ui));
    let v = view.clone();
    ui.set_on_close_request(view.win, move |_| {
        if let Some(c) = v.cancel.borrow_mut().take() {
            c.cancel();
        }
        v.closed.set(true);
        true
    });
    let v = view.clone();
    ui.on_action(again, move |ui, _| {
        let url = v.url.borrow().clone();
        if url.is_empty() {
            return;
        }
        let v = v.clone();
        widgets::background(ui, move || open_in_browser(&url), move |ui, ok| {
            if !ok && !v.closed.get() {
                v.could_not_open(ui);
            }
        });
    });
    let v = view.clone();
    ui.on_action(use_code, move |ui, _| {
        v.close(ui);
        begin_device_code(&v.app, ui);
    });
    view
}

/// The code sign-in ("Use a code instead", and when the browser sign-in can't listen on this PC).
pub fn begin_device_code(app_: &Rc<App>, ui: &mut Ui) {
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
                Ok(session) => {
                    app().on_signed_in(ui, session);
                    to_front(ui);
                }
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
    let link_caption = widgets::label(ui, "Browser didn't open, or wrong account? Paste this link into a private window - also works on your phone:", &["signin-note"]);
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
    ui.set_margin(sub, (-12.0, 0.0, 0.0, 0.0));
    let win = dialog_window(app_, ui, boxed);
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
    view
}

/// The dialog's own undecorated window, centred on the launcher, as high as its card (a Stage sizes to its scene).
fn dialog_window(app_: &Rc<App>, ui: &mut Ui, boxed: NodeId) -> WindowId {
    ui.set_alignment(boxed, Pos::TopCenter);
    ui.set_padding(boxed, 28.0);
    ui.add_class(boxed, "signin-dialog");
    ui.set_pref_width(boxed, 440.0);
    // same theme colours as the main window
    let theme = ui.style(app_.shell().layers);
    ui.set_style(boxed, &theme);

    let owner = app_.shell().win;
    let (ow, oh) = ui.window_size(owner);
    let origin = ui.window_position(owner);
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
    // texts that arrive later ("Copied again", a status that wraps, the code) make the card taller: the window
    // follows, else its bottom (the buttons) was cut off
    let shown = Rc::new(Cell::new(height));
    let follow = ui.timeline(vec![KeyFrame::new(150.0, vec![]).with_action(move |ui| {
        if !ui.exists(boxed) {
            return;
        }
        let wanted = ui.pref_height(boxed, 440.0).max(200.0).ceil();
        if (wanted - shown.get()).abs() >= 1.0 {
            shown.set(wanted);
            ui.window_request(win, WindowRequest::SetSize(440.0, wanted));
        }
    })]);
    ui.set_cycle_count(follow, INDEFINITE);
    ui.play(follow);
    ui.listen(boxed, Prop::Scene, move |ui, s| {
        if ui.window_of(s).is_none() {
            ui.stop_animation(follow);
        }
    });
    // the entrance
    ui.set_opacity(boxed, 0.0);
    ui.set_scale(boxed, 0.96);
    let fade = ui.fade(180.0, boxed, None, Some(1.0));
    let grow = ui.scale_transition(220.0, boxed, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(grow, Interpolator::Spline(0.2, 0.9, 0.3, 1.0));
    let both = ui.parallel(vec![fade, grow]);
    ui.play(both);
    win
}

/// The player is in the browser when the sign-in finishes: the launcher comes back in front. (Wayland and Windows
/// may only flash it in the taskbar - they don't let a background app take the focus.)
fn to_front(ui: &mut Ui) {
    let win = app().shell().win;
    ui.window_request(win, WindowRequest::Show);
    ui.window_request(win, WindowRequest::RequestFocus);
}

/// A quick scale "pop" to draw the eye to something that just changed.
fn pop(ui: &mut Ui, node: NodeId) {
    let up = ui.scale_transition(120.0, node, (Some(1.0), Some(1.0)), (Some(1.06), Some(1.06)));
    ui.set_auto_reverse(up, true);
    ui.set_cycle_count(up, 2);
    ui.play(up);
}

fn open_in_browser(url: &str) -> bool {
    velo_system::open::open(url).is_ok()
}
