//! `ui/CapeImportDialog`: "Upload your own cloak" - a PNG, GIF or JPG is either used as the cloak texture it already
//! is, or converted into one with a live 3D preview.

use super::cape_art::{self, Detection, Fit, Options, Picture};
use crate::app::app;
use crate::screens::{error_dialog, velo_color_picker};
use crate::widgets;
use std::cell::Cell;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::data::cape_library::CapePhysicsPresetData;
use velo_core::data::gif_frames;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::skin3d;

const QUALITY_NAMES: [&str; 6] = ["Classic 64 x 32", "HD 128 x 64", "HD 256 x 128", "HD 512 x 256", "Ultra 1024 x 512", "2K 2048 x 1024"];
const QUALITY_SCALES: [usize; 6] = [1, 2, 4, 8, 16, 32];
const PREVIEW_W: f64 = 230.0;
const PREVIEW_H: f64 = 250.0;

/// The texture to import (64 x 32 layout, 2:1 or 1:1 with elytra) - or, animated, the finished GIF.
pub enum Prepared {
    Texture(image::RgbaImage),
    Gif(Vec<u8>),
}

/// `prepare` does the (possibly slow, for GIFs) conversion: run it off the UI thread.
pub struct CapeResult {
    pub name: String,
    pub preset: CapePhysicsPresetData,
    pub prepare: Box<dyn FnOnce() -> Result<Prepared, String> + Send>,
}

pub fn show(ui: &mut Ui, done: impl FnOnce(&mut Ui, CapeResult) + 'static) {
    let plus = app().net.store.is_plus_cached();
    let chooser = FileChooser::new("Upload your own cloak - a cloak texture or any picture")
        .filter("Pictures (PNG, GIF, JPG)", &["*.png", "*.gif", "*.jpg", "*.jpeg"]);
    ui.show_open_dialog(chooser, move |ui, file| {
        if let Some(file) = file {
            picked(ui, &file, plus, done);
        }
    });
}

fn read(file: &Path, gif: bool) -> Option<(Vec<Picture>, Vec<i32>)> {
    let bytes = std::fs::read(file).ok()?;
    if gif {
        // at most 1024 wide in memory; a valid file goes up untouched
        let decoded = gif_frames::decode_scaled(&bytes, 1024).ok()?;
        let delays = decoded.frames.iter().map(|f| f.delay_millis).collect();
        let frames = decoded.frames.iter().map(|f| Picture::of(&f.image)).collect();
        Some((frames, delays))
    } else {
        let picture = image::load_from_memory(&bytes).ok()?;
        Some((vec![Picture::of(&picture.to_rgba8())], vec![100]))
    }
}

/// The file the chooser returned.
pub fn picked(ui: &mut Ui, file: &Path, plus: bool, done: impl FnOnce(&mut Ui, CapeResult) + 'static) {
    let file_name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let gif = file_name.to_lowercase().ends_with(".gif");
    let Some((frames, delays)) = read(file, gif).filter(|(frames, _)| !frames.is_empty()) else {
        error_dialog::show(ui, "Can't read that picture", &format!("\"{file_name}\" isn't a PNG, GIF or JPG we can open."), None, None);
        return;
    };
    // Animated cloaks are Velo+: everyone else gets the first frame.
    let animated = frames.len() > 1 && plus;
    let first = frames[0].clone();
    let detection = cape_art::detect(&first);
    let flow = Flow {
        file: file.to_path_buf(),
        first_frame_only: gif && frames.len() > 1 && !plus,
        frames,
        delays,
        animated,
        first,
        detection,
    };
    run(ui, flow, &file_name, done);
}

struct Flow {
    file: PathBuf,
    frames: Vec<Picture>,
    delays: Vec<i32>,
    animated: bool,
    first_frame_only: bool,
    first: Picture,
    detection: Detection,
}

impl Flow {
    /// The texture or GIF to import, made from the frames (called off the UI thread).
    fn prepare(&self, as_is: bool, chosen: &Options) -> Result<Prepared, String> {
        if !self.animated {
            let png = cape_art::still_png(&self.first, &self.detection, chosen, as_is)?;
            return Ok(Prepared::Texture(image::load_from_memory(&png).map_err(|e| e.to_string())?.to_rgba8()));
        }
        let original = std::fs::read(&self.file).map_err(|e| e.to_string())?;
        Ok(Prepared::Gif(cape_art::animated_gif(&original, &self.frames, &self.delays, &self.detection, chosen, as_is)?))
    }

    fn note(&self) -> String {
        if self.animated {
            return format!(
                " Animated: {} frames - every Velo player sees it move. Animated cloaks go up to 1024 x 512 (still ones up to 2K).",
                self.frames.len()
            );
        }
        if self.first_frame_only {
            return " Animated cloaks are part of Velo+, so the first frame is used.".into();
        }
        String::new()
    }
}

#[derive(Clone, Copy)]
struct Nodes {
    badge: NodeId,
    title: NodeId,
    detail: NodeId,
    switch_mode: NodeId,
    preview: NodeId,
    flat: NodeId,
    converter: NodeId,
}

struct State {
    flow: std::sync::Arc<Flow>,
    convert: Cell<bool>,
    options: Cell<Options>,
    /// The preview debounce: only the latest request renders.
    wanted: Cell<u64>,
    nodes: Cell<Option<Nodes>>,
}

impl State {
    fn update(self: &Rc<Self>, ui: &mut Ui, change: impl FnOnce(Options) -> Options) {
        self.options.set(change(self.options.get()));
        let ticket = self.wanted.get() + 1;
        self.wanted.set(ticket);
        let state = self.clone();
        widgets::later(ui, 120.0, move |ui| {
            if state.wanted.get() == ticket {
                state.render_preview(ui);
            }
        });
    }

    fn refresh(&self, ui: &mut Ui) {
        let Some(n) = self.nodes.get() else { return };
        let d = &self.flow.detection;
        let note = self.flow.note();
        if !self.convert.get() {
            ui.set_text(n.badge, "\u{2713} Cloak texture");
            ui.set_style(n.badge, "-fx-background-color: #3DDC9733; -fx-text-fill: #3DDC97; -fx-background-radius: 8; -fx-padding: 2 8;");
            ui.set_text(n.title, if d.is_cape() { d.title.as_str() } else { "Used as a cloak texture" });
            let detail = if d.is_cape() { d.detail.as_str() } else { "Used exactly as it is, as a cloak texture." };
            ui.set_text(n.detail, &format!("{detail}{note}"));
            ui.set_text(n.switch_mode, if d.is_cape() { "Not right? Treat it as a picture and convert it instead" } else { "Back to converting it" });
        } else {
            ui.set_text(n.badge, "Picture");
            ui.set_style(n.badge, "-fx-background-color: #5ac8ff33; -fx-text-fill: #5ac8ff; -fx-background-radius: 8; -fx-padding: 2 8;");
            ui.set_text(n.title, "We'll turn it into a cloak");
            let detail = if d.is_cape() { "Converting it like an ordinary picture." } else { d.detail.as_str() };
            ui.set_text(n.detail, &format!("{detail} The elytra gets your art too.{note}"));
            ui.set_text(n.switch_mode, if d.is_cape() { "Use it as a cloak texture after all" } else { "It already is a cloak texture? Use it as it is" });
        }
        ui.set_shown(n.converter, self.convert.get());
        self.render_preview(ui);
    }

    fn render_preview(&self, ui: &mut Ui) {
        let Some(n) = self.nodes.get() else { return };
        // the preview never needs more than 512 px: keeps the sliders smooth at 2K
        let options = self.options.get();
        let texture = if self.convert.get() {
            cape_art::convert(&self.flow.first, &options.with_scale(options.scale.min(8)))
        } else {
            cape_art::normalize_within(&self.flow.first, &self.flow.detection, cape_art::MAX_ANIMATED_WIDTH)
        };
        let frame = gif_frames::Frame { image: texture.to_image(), delay_millis: 0 };
        let picture = skin3d::cape_thumbnail(&frame, PREVIEW_W, PREVIEW_H);
        let view = ui.image_view(picture);
        ui.set_children(n.preview, &[view]);
        let unit = (texture.width / cape_art::LAYOUT_WIDTH).max(1);
        let (w, h) = ((10 * unit).min(texture.width.saturating_sub(unit)), (16 * unit).min(texture.height.saturating_sub(unit)));
        let mut outside = Vec::with_capacity(w * h);
        for y in 0..h {
            for x in 0..w {
                outside.push(texture.at(unit + x, unit + y));
            }
        }
        ui.set_image(n.flat, Image::from_argb(w, h, &outside));
    }
}

fn labelled(ui: &mut Ui, text: &str, node: NodeId) -> NodeId {
    let label = ui.label(text);
    ui.set_style(label, "-fx-font-size: 11px; -fx-text-fill: #8A8A96;");
    ui.vbox(4.0, &[label, node])
}

fn grid(ui: &mut Ui, rows: &[(&str, NodeId)]) -> NodeId {
    let grid = ui.grid();
    ui.set_hgap(grid, 10.0);
    ui.set_vgap(grid, 8.0);
    for (row, (text, node)) in rows.iter().enumerate() {
        let label = ui.label(text);
        ui.grid_add(grid, label, 0, row, 1, 1);
        ui.grid_add(grid, *node, 1, row, 1, 1);
    }
    grid
}

fn slider(ui: &mut Ui, min: f64, max: f64, value: f64) -> NodeId {
    let slider = ui.slider(min, max, value);
    ui.set_pref_width(slider, 200.0);
    slider
}

fn on_slide(ui: &mut Ui, node: NodeId, state: &Rc<State>, set: fn(&mut Options, f64)) {
    let state = state.clone();
    ui.listen(node, Prop::Value, move |ui, n| {
        let v = ui.slider_value(n);
        state.update(ui, |mut o| {
            set(&mut o, v);
            o
        });
    });
}

fn on_check(ui: &mut Ui, node: NodeId, state: &Rc<State>, set: fn(&mut Options, bool)) {
    let state = state.clone();
    ui.on_action(node, move |ui, _| {
        let on = ui.is_selected(node);
        state.update(ui, |mut o| {
            set(&mut o, on);
            o
        });
    });
}

fn build_converter(ui: &mut Ui, state: &Rc<State>, converter: NodeId) {
    let options = state.options.get();
    let group = ui.toggle_group();
    let fits = ui.hbox(6.0, &[]);
    let names = [(Fit::Fill, "Fill", "Crop to fill the cloak"), (Fit::Fit, "Fit", "Whole picture, background around it"), (Fit::Stretch, "Stretch", "Squeeze it in")];
    for (fit, name, tip) in names {
        let b = ui.toggle_button(name);
        widgets::tooltip(ui, b, tip);
        ui.add_class(b, "button-sm");
        ui.set_toggle_group(b, group);
        ui.set_selected(b, options.fit == fit);
        let state = state.clone();
        ui.on_action(b, move |ui, _| {
            ui.set_selected(b, true);
            state.update(ui, |o| Options { fit, ..o });
        });
        ui.add(fits, b);
    }
    let zoom = slider(ui, 1.0, 4.0, options.zoom);
    on_slide(ui, zoom, state, |o, v| o.zoom = v);
    let pan_x = slider(ui, -1.0, 1.0, 0.0);
    on_slide(ui, pan_x, state, |o, v| o.pan_x = v);
    let pan_y = slider(ui, -1.0, 1.0, 0.0);
    on_slide(ui, pan_y, state, |o, v| o.pan_y = v);

    let auto = cape_art::auto_background(&state.flow.first);
    let auto_bg = ui.check_box("Auto");
    ui.set_selected(auto_bg, true);
    let color = velo_color_picker::build(ui, Rgba::rgb((auto >> 16) as u8, (auto >> 8) as u8, auto as u8));
    ui.add_class(color, "button-sm");
    ui.set_disable(color, true);
    let apply_bg: Rc<dyn Fn(&mut Ui)> = {
        let state = state.clone();
        Rc::new(move |ui: &mut Ui| {
            let argb = if ui.is_selected(auto_bg) {
                0
            } else {
                let [r, g, b, _] = ui.color_value(color).bytes();
                0xFF00_0000 | u32::from(r) << 16 | u32::from(g) << 8 | u32::from(b)
            };
            state.update(ui, |o| Options { background: argb, ..o });
        })
    };
    {
        let apply = apply_bg.clone();
        ui.on_action(auto_bg, move |ui, _| {
            let auto = ui.is_selected(auto_bg);
            ui.set_disable(color, auto);
            apply(ui);
        });
    }
    velo_color_picker::set_on_commit(ui, color, move |ui, _| apply_bg(ui));
    let bg_row = ui.hbox(8.0, &[auto_bg, color]);
    ui.set_alignment(bg_row, Pos::CenterLeft);

    let quality = ui.combo_box(&QUALITY_NAMES);
    let index = QUALITY_SCALES.iter().position(|s| *s == options.scale).unwrap_or(0);
    ui.select_index(quality, Some(index));
    {
        let state = state.clone();
        ui.on_action(quality, move |ui, _| {
            let picked = ui.combo_value(quality);
            let at = picked.and_then(|v| QUALITY_NAMES.iter().position(|n| *n == &*v)).unwrap_or(0);
            state.update(ui, |o| o.with_scale(QUALITY_SCALES[at]));
        });
    }

    let pixel = ui.check_box("Pixel art (sharp, blocky edges)");
    ui.set_selected(pixel, options.pixel_art);
    on_check(ui, pixel, state, |o, v| o.pixel_art = v);
    let elytra = ui.check_box("Paint my elytra too");
    ui.set_selected(elytra, true);
    on_check(ui, elytra, state, |o, v| o.elytra = v);
    let inside = ui.check_box("Art on the inside as well");
    on_check(ui, inside, state, |o, v| o.art_inside = v);

    let g = grid(ui, &[("Placement", fits), ("Zoom", zoom), ("Left / right", pan_x), ("Up / down", pan_y), ("Background", bg_row), ("Quality", quality)]);
    ui.set_children(converter, &[g, pixel, elytra, inside]);
}

fn strip_extension(name: &str) -> &str {
    match name.rfind('.') {
        Some(dot) if dot > 0 => &name[..dot],
        _ => name,
    }
}

fn run(ui: &mut Ui, flow: Flow, file_name: &str, done: impl FnOnce(&mut Ui, CapeResult) + 'static) {
    let state = Rc::new(State {
        convert: Cell::new(!flow.detection.is_cape()),
        options: Cell::new(Options::defaults(&flow.detection, &flow.first)),
        wanted: Cell::new(0),
        nodes: Cell::new(None),
        flow: std::sync::Arc::new(flow),
    });

    let name = ui.text_field(strip_extension(file_name));
    ui.set_prompt_text(name, "Cloak name");
    let badge = ui.label("");
    ui.add_class(badge, "button-sm");
    let title = ui.label("");
    ui.set_style(title, "-fx-font-size: 15px; -fx-font-weight: bold;");
    let detail = ui.label("");
    ui.set_wrap_text(detail, true);
    ui.set_max_width(detail, 560.0);
    ui.set_style(detail, "-fx-text-fill: -velo-text-2, #A9A9B3;");
    let switch_mode = ui.hyperlink("");
    {
        let state = state.clone();
        ui.on_action(switch_mode, move |ui, _| {
            state.convert.set(!state.convert.get());
            state.refresh(ui);
        });
    }

    let preview = ui.stack(&[]);
    ui.set_min_size(preview, PREVIEW_W, PREVIEW_H);
    ui.set_pref_size(preview, PREVIEW_W, PREVIEW_H);
    ui.set_style(
        preview,
        "-fx-background-color: radial-gradient(center 50% 60%, radius 70%, #5ac8ff30 0%, transparent 100%), -velo-surface-2; -fx-background-radius: 12;",
    );
    let flat = ui.image_view(None);
    ui.set_smooth(flat, false);
    ui.set_preserve_ratio(flat, true);
    ui.set_fit_height(flat, 96.0);
    let caption = ui.label("Your cloak's outside");
    ui.set_style(caption, "-fx-font-size: 11px; -fx-text-fill: #8A8A96;");
    let flat_row = ui.hbox(10.0, &[flat, caption]);
    ui.set_alignment(flat_row, Pos::CenterLeft);
    let left = ui.vbox(10.0, &[preview, flat_row]);

    let converter = ui.vbox(10.0, &[]);
    build_converter(ui, &state, converter);
    let stiffness = slider(ui, 0.0, 1.0, 0.6);
    let gravity = slider(ui, 0.0, 3.0, 1.0);
    let damping = slider(ui, 0.0, 1.0, 0.9);
    let wind = slider(ui, 0.0, 2.0, 0.5);
    let segments = slider(ui, 2.0, 16.0, 6.0);
    ui.set_block_increment(segments, 1.0);
    // snapToTicks with one major tick per segment and the default three minor ticks
    ui.listen(segments, Prop::Value, |ui, n| {
        let v = ui.slider_value(n);
        let snapped = (v * 4.0).round() / 4.0;
        if snapped != v {
            ui.set_slider_value(n, snapped);
        }
    });
    let physics_grid = grid(ui, &[("Stiffness", stiffness), ("Gravity", gravity), ("Damping", damping), ("Wind", wind), ("Segments", segments)]);
    let physics = ui.titled_pane("Cloth physics", Some(physics_grid));
    ui.set_expanded(physics, false);

    let name_box = labelled(ui, "Name", name);
    let right = ui.vbox(12.0, &[name_box, converter, physics]);
    ui.set_pref_width(right, 330.0);
    let body = ui.hbox(18.0, &[left, right]);
    let head = ui.hbox(10.0, &[badge, title]);
    let content = ui.vbox(12.0, &[head, detail, switch_mode, body]);
    ui.set_padding(content, 18.0);
    ui.set_pref_width(content, 620.0);
    // scrolls once it's taller than the screen allows, so the buttons below always stay reachable
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_style(scroll, "-fx-background-color: transparent; -fx-background: transparent;");
    let screen_h: f64 = if app().tour { 1080.0 } else { ui.screens().first().map_or(1080.0, |s| s.bounds.h) };

    state.nodes.set(Some(Nodes { badge, title, detail, switch_mode, preview, flat, converter }));

    let confirm = ButtonType::new("Add to my cloaks", 'O');
    let dialog = Dialog { title: "Upload your own cloak".into(), content: Some(scroll), buttons: vec![ButtonType::cancel(), confirm.clone()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    state.refresh(ui);
    // as tall as the content when the dialog opens, never taller than the screen
    ui.apply_css(handle.pane);
    let height = ui.pref_height(content, 620.0);
    ui.set_pref_viewport(scroll, USE_COMPUTED_SIZE, height.min(screen_h - 220.0));
    ui.set_max_height(scroll, screen_h - 200.0);
    let done = std::cell::RefCell::new(Some(done));
    handle.set_on_result(move |ui, result| {
        if result.as_ref() != Some(&confirm) {
            return;
        }
        let preset = CapePhysicsPresetData {
            stiffness: ui.slider_value(stiffness) as f32,
            gravity_multiplier: ui.slider_value(gravity) as f32,
            damping: ui.slider_value(damping) as f32,
            wind_responsiveness: ui.slider_value(wind) as f32,
            segments: (ui.slider_value(segments) + 0.5).floor() as i32,
        };
        let as_is = !state.convert.get();
        let chosen = state.options.get();
        let text = ui.get_text(name);
        let name = if text.trim().is_empty() { "Cloak".to_string() } else { text.trim().to_string() };
        let flow = state.flow.clone();
        if let Some(done) = done.borrow_mut().take() {
            done(ui, CapeResult { name, preset, prepare: Box::new(move || flow.prepare(as_is, &chosen)) });
        }
    });
    ui.show_dialog(app().shell().win, &handle);
}
