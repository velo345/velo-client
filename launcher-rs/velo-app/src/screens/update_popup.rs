//! `ui/UpdatePopup` and `LauncherApp.updateActions` / `showUpdateReady`: the version's news post over the window with
//! the update buttons.

use crate::screens::news::news_ui;
use crate::shell::toasts;
use crate::widgets;
use serde_json::Value;
use std::cell::Cell;
use std::rc::Rc;
use velo_system::update_service::Release;
use velo_ui::prelude::*;

/// A button along the bottom; `primary` is the red one. The action gets the open pop-up.
pub struct Action {
    pub label: &'static str,
    pub primary: bool,
    pub run: Rc<dyn Fn(&mut Ui, &Handle)>,
}

/// The open pop-up: change its status line, lock its buttons while working, close it.
#[derive(Clone)]
pub struct Handle {
    overlay: NodeId,
    status: NodeId,
    buttons: Rc<std::cell::RefCell<Vec<NodeId>>>,
}

impl Handle {
    pub fn status(&self, ui: &mut Ui, text: &str) {
        ui.set_text(self.status, text);
    }

    pub fn busy(&self, ui: &mut Ui, busy: bool) {
        for b in self.buttons.borrow().iter() {
            ui.set_disable(*b, busy);
        }
    }

    pub fn close(&self, ui: &mut Ui) {
        let overlay = self.overlay;
        if !ui.exists(overlay) {
            return;
        }
        let out = ui.fade(160.0, overlay, None, Some(0.0));
        ui.set_on_finished(out, move |ui| {
            if let Some(parent) = ui.parent(overlay) {
                ui.remove(parent, overlay);
            }
            ui.dispose(overlay);
        });
        ui.play(out);
    }
}

thread_local! {
    static OPEN: Cell<bool> = const { Cell::new(false) };
}

/// One update card at a time (`updateCard`).
pub fn is_open() -> bool {
    OPEN.with(Cell::get)
}

fn str_of<'a>(v: Option<&'a Value>, key: &str) -> &'a str {
    v.and_then(|v| v.get(key)).and_then(Value::as_str).unwrap_or("")
}

/// The post's section headings, up to four.
fn highlights(post: Option<&Value>) -> Vec<String> {
    post.and_then(|p| p.get("blocks"))
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter(|b| b.get("type").and_then(Value::as_str) == Some("heading"))
        .filter_map(|b| b.get("text").and_then(Value::as_str))
        .filter(|t| !t.trim().is_empty())
        .take(4)
        .map(str::to_string)
        .collect()
}

/// The news post written for `version` (its "version" field), if the feed has one.
pub fn post_for(feed: Option<&Value>, version: &str) -> Option<Value> {
    feed?.get("posts")?.as_array()?.iter().find(|p| p.get("version").and_then(Value::as_str) == Some(version)).cloned()
}

/// `show(layers, post, overline, versions, fallbackTitle, fallbackText, statusText, actions)`.
#[allow(clippy::too_many_arguments)]
pub fn show(ui: &mut Ui, post: Option<&Value>, overline: &str, versions: &str, fallback_title: &str, fallback_text: &str, status_text: &str, actions: Vec<Action>) -> Handle {
    let layers = crate::app::app().shell().layers;
    let scrim = widgets::region(ui, &["update-scrim"]);
    let accent = post.map(|p| str_of(Some(p), "accent").to_string()).filter(|a| !a.is_empty());
    let cover_id = post.map(|p| str_of(Some(p), "cover").to_string()).filter(|c| !c.is_empty());
    let cover = news_ui::cover(ui, cover_id.as_deref(), accent.as_deref(), None, 0.0);
    let height = if post.is_none() { 120.0 } else { 280.0 };
    ui.set_min_height(cover, height);
    ui.set_pref_height(cover, height);
    ui.set_max_height(cover, height);
    let fade = widgets::region(ui, &["update-cover-fade"]);
    ui.set_mouse_transparent(fade, true);
    let close = ui.button("");
    let glyph = icons::icon_width(ui, "close", 15.0, Rgba::web("#F4EFEE"), 2.2);
    ui.set_graphic(close, Some(glyph));
    ui.add_classes(close, &["icon-button", "update-close"]);
    ui.set_child_alignment(close, Pos::TopRight);
    ui.set_margin(close, 12.0);
    let top = ui.stack(&[cover, fade, close]);
    {
        let clip = ui.rectangle(0.0, 0.0);
        ui.set_arc(clip, 32.0, 32.0);
        ui.set_clip(top, Some(clip));
        let size = move |ui: &mut Ui, t: NodeId| {
            let (w, h) = (ui.width(t), ui.height(t));
            ui.set_shape_size(clip, w, h + 20.0);
        };
        ui.listen(top, Prop::Width, size);
        ui.listen(top, Prop::Height, size);
    }
    let over = widgets::label(ui, overline, &["update-overline"]);
    let from_to = widgets::label(ui, versions, &["update-versions"]);
    let over_row = ui.hbox(12.0, &[over, from_to]);
    ui.set_alignment(over_row, Pos::CenterLeft);
    let title_text = Some(str_of(post, "title")).filter(|t| !t.trim().is_empty()).unwrap_or(fallback_title);
    let title = widgets::label(ui, title_text, &["update-title"]);
    ui.set_wrap_text(title, true);
    let head = ui.vbox(10.0, &[over_row, title]);
    let body = ui.vbox(18.0, &[head]);
    ui.set_padding(body, (6.0, 32.0, 26.0, 32.0));
    let summary = match post {
        Some(p) => str_of(Some(p), "summary").to_string(),
        None => fallback_text.to_string(),
    };
    if !summary.trim().is_empty() {
        let cut = if summary.chars().count() > 260 { format!("{}...", summary.chars().take(257).collect::<String>()) } else { summary };
        let text = widgets::label(ui, &cut, &["update-summary"]);
        ui.set_wrap_text(text, true);
        ui.add(body, text);
    }
    let points = highlights(post);
    if !points.is_empty() {
        let grid = ui.grid();
        ui.set_hgap(grid, 10.0);
        ui.set_vgap(grid, 10.0);
        let half = ColumnConstraints { percent_width: 50.0, ..Default::default() };
        ui.set_column_constraints(grid, vec![half; 2]);
        for (i, point) in points.iter().enumerate() {
            let check = icons::icon_width(ui, "check", 14.0, Rgba::web("#FF6B6F"), 2.4);
            let icon = ui.stack(&[check]);
            ui.add_class(icon, "update-point-icon");
            let text = widgets::label(ui, point, &["update-point-text"]);
            ui.set_wrap_text(text, true);
            let tile = ui.hbox(12.0, &[icon, text]);
            ui.set_alignment(tile, Pos::CenterLeft);
            ui.add_class(tile, "update-point");
            ui.set_max_width(tile, MAX);
            ui.grid_add(grid, tile, i % 2, i / 2, 1, 1);
        }
        ui.add(body, grid);
    }
    let square = widgets::region(ui, &["status-square"]);
    let status = widgets::label(ui, status_text, &["update-status"]);
    ui.set_graphic(status, Some(square));
    ui.set_graphic_text_gap(status, 9.0);
    ui.set_wrap_text(status, true);
    ui.set_hgrow(status, Priority::Always);
    ui.set_max_width(status, MAX);
    let footer = ui.hbox(10.0, &[status]);
    ui.set_alignment(footer, Pos::CenterLeft);
    ui.add_class(footer, "update-footer");
    ui.add(body, footer);
    let card = ui.vbox(0.0, &[top, body]);
    ui.add_class(card, "update-card");
    ui.set_max_size(card, 760.0, USE_PREF_SIZE);
    ui.set_pref_width(card, 760.0);
    let overlay = ui.stack(&[scrim, card]);
    ui.add_class(overlay, "update-overlay");
    ui.set_child_alignment(card, Pos::Center);
    let buttons: Rc<std::cell::RefCell<Vec<NodeId>>> = Rc::default();
    let handle = Handle { overlay, status, buttons: buttons.clone() };
    for action in actions {
        let button = ui.button(action.label);
        ui.add_class(button, if action.primary { "primary-button" } else { "ghost-button" });
        ui.set_min_width(button, USE_PREF_SIZE);
        let h = handle.clone();
        ui.on_action(button, move |ui, _| (action.run)(ui, &h));
        buttons.borrow_mut().push(button);
        ui.add(footer, button);
    }
    buttons.borrow_mut().push(close);
    {
        let h = handle.clone();
        ui.on_action(close, move |ui, _| {
            OPEN.with(|o| o.set(false));
            h.close(ui);
        });
    }
    ui.add(layers, overlay);
    OPEN.with(|o| o.set(true));
    if !crate::app::app().tour {
        ui.set_opacity(overlay, 0.0);
        ui.set_scale(card, 0.96);
        let fade_in = ui.fade(200.0, overlay, None, Some(1.0));
        let grow = ui.scale_transition(320.0, card, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(grow, velo_ui::ui_motion::back_out_soft());
        let both = ui.parallel(vec![fade_in, grow]);
        ui.play(both);
    }
    velo_ui::ui_sounds::tab();
    handle
}

fn closed(ui: &mut Ui, h: &Handle) {
    OPEN.with(|o| o.set(false));
    h.close(ui);
}

/// `updateActions(release, ready)`.
pub fn actions(release: &Release, ready: bool) -> Vec<Action> {
    let app = crate::app::app();
    let mut list = vec![Action { label: "Maybe later", primary: false, run: Rc::new(closed) }];
    let post = post_for(app.news_feed().as_ref(), &release.version);
    if !ready {
        if app.updater.packaged() || !release.launcher_newer || app.tour {
            let release = release.clone();
            list.push(Action {
                label: "Install in background",
                primary: false,
                run: Rc::new(move |ui, h| {
                    closed(ui, h);
                    let app = crate::app::app();
                    app.background_update(ui, release.clone());
                    toasts::show(ui, app.content(), "info", "#3ddc97", &format!("Downloading Velo {} in the background - the bell shows the progress", release.version));
                }),
            });
        }
        let release = release.clone();
        list.push(Action {
            label: "Install now",
            primary: true,
            run: Rc::new(move |ui, h| {
                closed(ui, h);
                crate::screens::update_dialog::show(ui, release.clone(), None);
            }),
        });
        return list;
    }
    if let Some(post) = post {
        list.push(Action {
            label: "Full post",
            primary: false,
            run: Rc::new(move |ui, h| {
                closed(ui, h);
                crate::app::app().show_news_post(ui, &post);
            }),
        });
    }
    let release = release.clone();
    list.push(Action {
        label: "Install & Restart",
        primary: true,
        run: Rc::new(move |ui, h| {
            let updater = crate::app::app().updater.clone();
            updater.log(&format!("[ui] Install & Restart clicked for {}", release.version));
            if !velo_system::running::running().is_empty() {
                h.status(ui, "Close your game first - the launcher restarts to update.");
                return;
            }
            h.busy(ui, true);
            h.status(ui, "Updating - Velo Client closes and starts again by itself.");
            let ui_handle = std::sync::Mutex::new(ui.handle());
            let (release, h) = (release.clone(), h.clone());
            let status = h.status;
            widgets::background(
                ui,
                move || {
                    let say = |text: &str| {
                        let text = text.to_string();
                        ui_handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                            if ui.exists(status) {
                                ui.set_text(status, &text);
                            }
                        });
                    };
                    let started = updater.run_installer(&release, &say, &|_| {}).map_err(|e| e.to_string())?;
                    if started && cfg!(target_os = "linux") {
                        updater.relaunch();
                    }
                    Ok::<bool, String>(started)
                },
                move |ui, result| match result {
                    Ok(true) => {
                        widgets::later(ui, 600.0, |ui| ui.exit());
                    }
                    // handed to the system's package installer (Linux): the status line says what to do
                    Ok(false) => h.busy(ui, false),
                    Err(e) => {
                        velo_system::log::info(format!("Update from the pop-up failed: {e}"));
                        h.status(ui, &format!("That didn't work: {e} - try the bell."));
                        h.busy(ui, false);
                    }
                },
            );
        }),
    });
    list
}

/// `showUpdateReady`: the downloaded update, offered once.
pub fn show_ready(ui: &mut Ui, release: &Release) {
    if is_open() {
        return;
    }
    let app = crate::app::app();
    let feed = app.news_feed();
    let post = post_for(feed.as_ref(), &release.version);
    let list = actions(release, true);
    show(
        ui,
        post.as_ref(),
        "UPDATE READY",
        &format!("{}  \u{2192}  {}", app.env.app_version, release.version),
        &format!("Velo Client {}", release.version),
        &release.notes,
        "Downloaded in the background. Restarting takes a few seconds.",
        list,
    );
}
