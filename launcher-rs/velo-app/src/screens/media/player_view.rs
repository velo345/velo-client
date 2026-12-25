//! `ui/ClipPlayerView`: the launcher's player for Clips Pro .mp4 clips - play/pause, the time, a timeline whose two end
//! handles trim, and the volume. Space plays/pauses, the arrow keys jump 5 seconds, M mutes.

use super::video_player::VideoPlayer;
use crate::app::app;
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::media::clip_tools;
use velo_ui::image::Image;
use velo_ui::prelude::*;

const ACCENT: &str = "#E0262E";

struct Nodes {
    root: NodeId,
    picture: NodeId,
    message: NodeId,
    play: NodeId,
    time: NodeId,
    timeline: NodeId,
    ruler: NodeId,
    scale: Cell<(f64, f64)>,
    track: NodeId,
    kept: NodeId,
    played: NodeId,
    head: NodeId,
    start_handle: NodeId,
    end_handle: NodeId,
    tip: NodeId,
    mute: NodeId,
    volume: NodeId,
}

struct State {
    n: Nodes,
    player: RefCell<Option<VideoPlayer>>,
    timer: Cell<Option<TimerId>>,
    trim_from: Cell<f64>,
    trim_to: Cell<f64>,
    on_trim_changed: RefCell<Option<Rc<dyn Fn(&mut Ui)>>>,
    released: Cell<bool>,
    shown_playing: Cell<Option<bool>>,
}

#[derive(Clone)]
pub struct ClipPlayerView {
    state: Rc<State>,
}

/// The FFmpeg the launcher uses (Velo's own download, else the PATH), or None.
pub fn ffmpeg() -> Option<PathBuf> {
    app().net.clips.ffmpeg()
}

/// Makes sure FFmpeg is there (downloads it once), off the UI thread; `done` gets it, or the problem.
/// `message` gets "Getting FFmpeg..." only when it really has to be downloaded (the lookup runs FFmpeg once, which
/// used to happen on the UI thread on every clip opened).
fn ensure_ffmpeg(ui: &mut Ui, message: NodeId, done: impl FnOnce(&mut Ui, Result<PathBuf, String>) + 'static) {
    let tools = clip_tools::tools_dir(&app().env);
    let handle = std::sync::Mutex::new(ui.handle());
    widgets::background(
        ui,
        move || {
            if let Some(found) = clip_tools::find_ffmpeg(&tools) {
                return Ok(found);
            }
            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                if ui.exists(message) {
                    ui.set_text(message, "Getting FFmpeg for the player (once)...");
                }
            });
            match clip_tools::download_ffmpeg(&tools) {
                Ok(_) => clip_tools::find_ffmpeg(&tools).ok_or_else(|| "The downloaded FFmpeg doesn't run on this PC".to_string()),
                Err(e) => {
                    velo_core::log::warn(&format!("Couldn't download FFmpeg: {e:#}"));
                    Err(format!("Couldn't download FFmpeg: {e}"))
                }
            }
        },
        done,
    );
}

fn handle(ui: &mut Ui) -> NodeId {
    let r = ui.region();
    ui.set_style(r, "-fx-background-color: #E4E4E8; -fx-background-radius: 3; -fx-border-color: #6a6a78; -fx-border-width: 0 0 0 0;");
    widgets::fixed(ui, r, 10.0, 32.0);
    ui.set_managed(r, false);
    ui.autosize(r);
    ui.set_cursor(r, Cursor::HResize);
    ui.on_mouse_entered(r, move |ui, _| ui.set_style(r, "-fx-background-color: white; -fx-background-radius: 3;"));
    ui.on_mouse_exited(r, move |ui, _| ui.set_style(r, "-fx-background-color: #E4E4E8; -fx-background-radius: 3;"));
    r
}

fn clock(seconds: f64) -> String {
    let s = seconds.max(0.0).floor() as i64;
    format!("{}:{:02}", s / 60, s % 60)
}

pub(super) fn draw_ruler(ui: &mut Ui, ruler: NodeId, w: f64, duration: f64) {
    if w <= 0.0 || duration <= 0.0 || !duration.is_finite() {
        return;
    }
    ui.resize_relocate(ruler, 0.0, 0.0, w, 28.0);
    let min_step = duration / (w / 85.0).clamp(1.0, 20.0);
    let step = [1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0]
        .into_iter().find(|&s| s >= min_step).unwrap_or_else(|| (min_step / 60.0).ceil() * 60.0);
    let ticks = (duration * 5.0 / step).floor() as usize;
    let mut marks = Vec::new();
    for i in 0..=ticks {
        let seconds = i as f64 * step / 5.0;
        let fraction = seconds / duration;
        let x = w * fraction;
        let major = i % 5 == 0;
        let tick = ui.region();
        ui.set_managed(tick, false);
        ui.set_style(tick, "-fx-background-color: -v-mute;");
        let h = if major { 9.0 } else { 4.0 };
        ui.resize_relocate(tick, x, 27.0 - h, 1.0, h);
        marks.push(tick);
        if major {
            let label = widgets::label(ui, &clock(seconds), &["t-mono"]);
            ui.set_style(label, "-fx-font-size: 11; -fx-text-fill: -v-text;");
            ui.set_managed(label, false);
            ui.resize_relocate(label, (x - 16.0).min(w - 38.0).max(0.0), 0.0, 52.0, 16.0);
            marks.push(label);
        }
    }
    ui.rebuild(ruler, &marks);
}

pub fn build(ui: &mut Ui, clip: &Path) -> (ClipPlayerView, NodeId) {
    let picture = ui.image_view(None);
    ui.set_preserve_ratio(picture, true);
    ui.set_smooth(picture, true);
    let message = ui.label("Loading clip...");
    ui.set_style(message, "-fx-text-fill: #9aa0b0;");
    let stage = ui.stack(&[picture, message]);
    ui.set_style(stage, "-fx-background-color: #07070a; -fx-background-radius: 12;");
    ui.set_min_size(stage, 0.0, 0.0);
    ui.set_pref_size(stage, 0.0, 0.0);
    ui.listen(stage, Prop::Width, move |ui, s| {
        let w = ui.width(s);
        ui.set_fit_width(picture, (w - 8.0).max(0.0));
    });
    ui.listen(stage, Prop::Height, move |ui, s| {
        let h = ui.height(s);
        ui.set_fit_height(picture, (h - 8.0).max(0.0));
    });
    ui.set_cursor(stage, Cursor::Hand);
    ui.set_vgrow(stage, Priority::Always);

    let play = ui.button("");
    ui.add_classes(play, &["v-btn", "v-primary"]);
    let glyph = icons::icon(ui, "pause", 14.0, Rgba::WHITE);
    ui.set_graphic(play, Some(glyph));
    ui.set_style(play, "-fx-background-radius: 999; -fx-min-width: 34; -fx-min-height: 34; -fx-padding: 0;");
    let time = widgets::label(ui, "0:00 / 0:00", &["t-mono"]);
    ui.set_min_width(time, USE_PREF_SIZE);

    let (track, kept, played) = (ui.region(), ui.region(), ui.region());
    ui.set_style(track, "-fx-background-color: #2a2a33; -fx-background-radius: 3;");
    ui.set_style(kept, "-fx-background-color: rgba(224,38,46,0.34); -fx-background-radius: 3;");
    ui.set_style(played, &format!("-fx-background-color: {ACCENT}; -fx-background-radius: 3;"));
    let tip = ui.label("");
    ui.set_style(tip, "-fx-background-color: #101014; -fx-text-fill: white; -fx-padding: 2 6; -fx-background-radius: 5; -fx-font-size: 11;");
    ui.set_visible(tip, false);
    ui.set_managed(tip, false);
    for r in [track, kept, played] {
        ui.set_managed(r, false);
        ui.set_mouse_transparent(r, true);
    }
    let head = ui.region();
    ui.set_style(head, "-fx-background-color: white; -fx-background-radius: 2;");
    ui.set_managed(head, false);
    ui.set_mouse_transparent(head, true);
    let start_handle = handle(ui);
    let end_handle = handle(ui);
    let ruler = ui.pane(&[]);
    ui.set_managed(ruler, false);
    ui.set_mouse_transparent(ruler, true);
    let timeline = ui.pane(&[track, kept, played, ruler, start_handle, end_handle, head, tip]);
    ui.set_min_height(timeline, 62.0);
    ui.set_pref_height(timeline, 62.0);
    ui.set_pref_width(timeline, 0.0);
    ui.set_cursor(timeline, Cursor::Hand);
    ui.set_hgrow(timeline, Priority::Always);

    let mute = ui.button("");
    ui.add_classes(mute, &["v-btn", "v-ghost"]);
    let glyph = icons::icon(ui, "volume", 16.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(mute, Some(glyph));
    widgets::tooltip(ui, mute, "Mute (M)");
    let volume = ui.slider(0.0, 1.0, 0.8);
    ui.set_pref_width(volume, 80.0);

    let widgets_spacer = widgets::hspacer(ui);
    let buttons = ui.hbox(12.0, &[play, time, widgets_spacer, mute, volume]);
    ui.set_alignment(buttons, Pos::CenterLeft);
    let controls = ui.vbox(5.0, &[timeline, buttons]);
    ui.add_class(controls, "clip-controls");
    ui.set_padding(controls, (6.0, 18.0, 10.0, 18.0));
    let root = ui.vbox(10.0, &[stage, controls]);
    ui.set_focus_traversable(root, true);

    let state = Rc::new(State {
        n: Nodes { root, picture, message, play, time, timeline, ruler, scale: Cell::new((-1.0, -1.0)), track, kept, played, head, start_handle, end_handle, tip, mute, volume },
        player: RefCell::default(),
        timer: Cell::new(None),
        trim_from: Cell::new(0.0),
        trim_to: Cell::new(-1.0),
        on_trim_changed: RefCell::default(),
        released: Cell::new(false),
        shown_playing: Cell::new(None),
    });
    let view = ClipPlayerView { state: state.clone() };

    let v = view.clone();
    ui.on_mouse_clicked(stage, move |ui, _| v.toggle(ui));
    let v = view.clone();
    ui.on_action(play, move |ui, _| v.toggle(ui));
    let v = view.clone();
    ui.listen(timeline, Prop::Width, move |ui, _| v.layout_timeline(ui));
    for pressed in [true, false] {
        let v = view.clone();
        let seek = move |ui: &mut Ui, e: &Event| {
            if e.target == start_handle || e.target == end_handle {
                return;
            }
            let at = v.at(ui, e.x);
            if let Some(p) = v.state.player.borrow_mut().as_mut() {
                p.seek(at);
            }
        };
        if pressed {
            ui.on_mouse_pressed(timeline, seek);
        } else {
            ui.on_mouse_dragged(timeline, seek);
        }
    }
    let v = view.clone();
    ui.on_mouse_moved(timeline, move |ui, e| {
        let text = clock(v.at(ui, e.x));
        v.show_tip(ui, e.x, &text);
    });
    ui.on_mouse_exited(timeline, move |ui, _| ui.set_visible(tip, false));
    view.drag_handle(ui, start_handle, true);
    view.drag_handle(ui, end_handle, false);
    let v = view.clone();
    ui.on_action(mute, move |ui, _| v.toggle_mute(ui));
    let v = view.clone();
    ui.listen(volume, Prop::Value, move |ui, n| {
        let value = ui.slider_value(n) as f32;
        if let Some(p) = v.state.player.borrow().as_ref() {
            p.set_muted(false);
            p.set_volume(value);
        }
        v.update_mute(ui);
    });
    let v = view.clone();
    ui.on_key_pressed(root, move |ui, e| {
        match e.key {
            KeyCode::Space => v.toggle(ui),
            KeyCode::Left => v.seek_by(-5.0),
            KeyCode::Right => v.seek_by(5.0),
            KeyCode::M => v.toggle_mute(ui),
            _ => return,
        }
        e.consume();
    });
    // Scene notifications also fire while assembling a detached viewer.
    // Only start decoding on first attachment and stop on departure.
    let source = RefCell::new(Some(clip.to_string_lossy().into_owned()));
    let v = view.clone();
    ui.listen(root, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            if let Some(path) = source.take() {
                v.open(ui, path);
            }
        } else if source.borrow().is_none() {
            v.release(ui);
        }
    });
    (view, root)
}

impl ClipPlayerView {
    /// Runs when a trim handle is dropped somewhere new.
    pub fn on_trim_changed(&self, listener: impl Fn(&mut Ui) + 'static) {
        *self.state.on_trim_changed.borrow_mut() = Some(Rc::new(listener));
    }

    fn trim_changed(&self, ui: &mut Ui) {
        let listener = self.state.on_trim_changed.borrow().clone();
        if let Some(listener) = listener {
            listener(ui);
        }
    }

    pub fn trimmed(&self) -> bool {
        let to = self.state.trim_to.get();
        self.state.player.borrow().as_ref().is_some_and(|p| to > 0.0 && (self.state.trim_from.get() > 0.05 || to < p.duration() - 0.05))
    }

    pub fn trim_from(&self) -> f64 {
        self.state.trim_from.get()
    }

    pub fn trim_to(&self) -> f64 {
        let to = self.state.trim_to.get();
        if to > 0.0 {
            to
        } else {
            self.state.player.borrow().as_ref().map_or(0.0, VideoPlayer::duration)
        }
    }

    pub fn reset_trim(&self, ui: &mut Ui) {
        let Some(duration) = self.state.player.borrow().as_ref().map(VideoPlayer::duration) else { return };
        self.state.trim_from.set(0.0);
        self.state.trim_to.set(duration);
        if let Some(p) = self.state.player.borrow_mut().as_mut() {
            p.set_range(0.0, duration);
        }
        self.layout_timeline(ui);
        self.trim_changed(ui);
    }

    pub fn request_focus(&self, ui: &mut Ui) {
        ui.request_focus(self.state.n.root);
    }

    fn open(&self, ui: &mut Ui, source: String) {
        let message = self.state.n.message;
        // the gate never fetches anything
        if app().tour {
            return;
        }
        let view = self.clone();
        ensure_ffmpeg(ui, message, move |ui, found| {
            let ffmpeg = match found {
                Ok(f) => f,
                Err(problem) => {
                    if ui.exists(message) {
                        ui.set_text(message, &problem);
                    }
                    return;
                }
            };
            let (probe, path) = (ffmpeg.clone(), source.clone());
            widgets::background(
                ui,
                move || clip_tools::probe(&probe, &path).map_err(|e| e.to_string()),
                move |ui, info| {
                    if view.state.released.get() {
                        return;
                    }
                    match info {
                        Ok(info) => {
                            let mut player = VideoPlayer::new(ffmpeg, source, info, 1600);
                            view.state.trim_to.set(player.duration());
                            player.set_volume(ui.slider_value(view.state.n.volume) as f32);
                            player.play();
                            *view.state.player.borrow_mut() = Some(player);
                            view.start_timer(ui);
                        }
                        Err(e) => ui.set_text(view.state.n.message, &format!("Couldn't open this clip: {e}")),
                    }
                },
            );
        });
    }

    fn start_timer(&self, ui: &mut Ui) {
        let view = self.clone();
        let timer = ui.animation_timer(move |ui, _| view.tick(ui));
        self.state.timer.set(Some(timer));
        ui.start_timer(timer);
    }

    fn tick(&self, ui: &mut Ui) {
        let s = &self.state;
        let (frame, error, position, duration, playing) = {
            let mut guard = s.player.borrow_mut();
            let Some(p) = guard.as_mut() else { return };
            let frame = p.frame();
            // the BGRA bytes go in as they are (Java's one `setPixels`): two full-frame copies and a per-pixel loop per
            // frame used to eat the UI thread at 60 fps
            let picture = frame.as_ref().and_then(|f| Image::from_bgra_premul_bytes(p.width(), p.height(), &f.data));
            if let Some(f) = frame {
                p.recycle(f);
            }
            (picture, p.error(), p.position(), p.duration(), p.playing())
        };
        if let Some(picture) = frame {
            ui.set_visible(s.n.message, false);
            ui.set_image(s.n.picture, Some(picture));
        }
        if let Some(error) = error {
            ui.set_visible(s.n.message, true);
            ui.set_text(s.n.message, &error);
        }
        ui.set_text(s.n.time, &format!("{} / {}", clock(position), clock(duration)));
        if s.shown_playing.get() != Some(playing) {
            s.shown_playing.set(Some(playing));
            let glyph = icons::icon(ui, if playing { "pause" } else { "play" }, 14.0, Rgba::WHITE);
            ui.set_graphic(s.n.play, Some(glyph));
        }
        self.layout_timeline(ui);
    }

    fn layout_timeline(&self, ui: &mut Ui) {
        let n = &self.state.n;
        let w = ui.width(n.timeline);
        let cy = 43.0;
        let (duration, position) = self.state.player.borrow().as_ref().map_or((0.0, 0.0), |p| (p.duration(), p.position()));
        ui.resize_relocate(n.track, 0.0, cy - 12.0, w, 24.0);
        if duration <= 0.0 {
            ui.resize_relocate(n.kept, 0.0, cy - 12.0, w, 24.0);
            ui.resize_relocate(n.played, 0.0, cy - 12.0, 0.0, 24.0);
            ui.relocate(n.start_handle, -5.0, cy - 16.0);
            ui.relocate(n.end_handle, w - 5.0, cy - 16.0);
            return;
        }
        if w > 0.0 && duration.is_finite() && n.scale.get() != (w, duration) {
            n.scale.set((w, duration));
            draw_ruler(ui, n.ruler, w, duration);
        }
        let from = w * self.trim_from() / duration;
        let to = w * self.trim_to() / duration;
        let at = w * (position / duration).min(1.0);
        ui.resize_relocate(n.kept, from, cy - 12.0, (to - from).max(2.0), 24.0);
        ui.resize_relocate(n.played, from, cy - 12.0, (at.min(to) - from).max(0.0), 24.0);
        ui.resize_relocate(n.head, at - 1.0, 17.0, 2.0, 44.0);
        ui.relocate(n.start_handle, from - 5.0, cy - 16.0);
        ui.relocate(n.end_handle, to - 5.0, cy - 16.0);
    }

    fn drag_handle(&self, ui: &mut Ui, handle: NodeId, start: bool) {
        let view = self.clone();
        ui.on_mouse_pressed(handle, move |_, e| {
            if let Some(p) = view.state.player.borrow_mut().as_mut() {
                p.pause();
            }
            e.consume();
        });
        let view = self.clone();
        ui.on_mouse_dragged(handle, move |ui, e| {
            let Some(duration) = view.state.player.borrow().as_ref().map(VideoPlayer::duration) else { return };
            let x = ui.layout_x(handle) + e.x;
            let t = view.at(ui, x);
            let s = &view.state;
            if start {
                s.trim_from.set(t.min(view.trim_to() - 0.5).max(0.0));
            } else {
                s.trim_to.set(t.max(s.trim_from.get() + 0.5).min(duration));
            }
            let which = if start { "Start " } else { "End " };
            let spot = if start { s.trim_from.get() } else { view.trim_to() };
            let text = format!("{which}{}  \u{b7}  {}", clock(spot), clock(view.trim_to() - s.trim_from.get()));
            view.show_tip(ui, x, &text);
            view.layout_timeline(ui);
            e.consume();
        });
        let view = self.clone();
        ui.on_mouse_released(handle, move |ui, e| {
            let (from, to) = (view.trim_from(), view.trim_to());
            if let Some(p) = view.state.player.borrow_mut().as_mut() {
                p.set_range(from, to);
                p.seek(if start { from } else { from.max(to - 1.0) });
            }
            ui.set_visible(view.state.n.tip, false);
            view.trim_changed(ui);
            e.consume();
        });
    }

    fn show_tip(&self, ui: &mut Ui, x: f64, text: &str) {
        let n = &self.state.n;
        ui.set_text(n.tip, text);
        ui.set_visible(n.tip, true);
        ui.apply_css(n.tip);
        ui.autosize(n.tip);
        let width = ui.width(n.tip);
        let at = (x - width / 2.0).min(ui.width(n.timeline) - width).max(0.0);
        ui.relocate(n.tip, at, -18.0);
    }

    fn at(&self, ui: &Ui, x: f64) -> f64 {
        let w = ui.width(self.state.n.timeline).max(1.0);
        self.state.player.borrow().as_ref().map_or(0.0, |p| (x / w).clamp(0.0, 1.0) * p.duration())
    }

    fn toggle(&self, ui: &mut Ui) {
        if let Some(p) = self.state.player.borrow_mut().as_mut() {
            p.toggle();
        }
        self.request_focus(ui);
    }

    fn seek_by(&self, seconds: f64) {
        if let Some(p) = self.state.player.borrow_mut().as_mut() {
            let to = p.position() + seconds;
            p.seek(to);
        }
    }

    fn toggle_mute(&self, ui: &mut Ui) {
        if let Some(p) = self.state.player.borrow().as_ref() {
            p.set_muted(!p.muted());
        }
        self.update_mute(ui);
    }

    fn update_mute(&self, ui: &mut Ui) {
        let off = self.state.player.borrow().as_ref().is_none_or(|p| p.muted() || p.volume() <= 0.001);
        let glyph = icons::icon(ui, if off { "volume-off" } else { "volume" }, 16.0, Rgba::web("#E4E4E8"));
        ui.set_graphic(self.state.n.mute, Some(glyph));
    }

    /// Stops playback for good (leaving the page).
    pub fn release(&self, ui: &mut Ui) {
        self.state.released.set(true);
        if let Some(timer) = self.state.timer.take() {
            ui.stop_timer(timer);
        }
        let player = self.state.player.borrow_mut().take();
        if let Some(mut p) = player {
            p.release();
        }
    }
}
