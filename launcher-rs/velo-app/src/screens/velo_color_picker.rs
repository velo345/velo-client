//! `ui/VeloColorPicker`: a `ColorPicker` whose popup is Velo's own dark panel - saturation / brightness field, hue
//! bar, hex field, before / after preview and quick colours. The value follows a drag; `on_commit` (Java's `onAction`)
//! fires when a drag ends, a quick colour is clicked or the hex is confirmed.

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::skia;

const SV_W: usize = 216;
const SV_H: usize = 140;
const HUE_H: f64 = 12.0;
const QUICK: [&str; 12] =
    ["#D7262D", "#FF7A3D", "#F7C548", "#22C17A", "#2EC4B6", "#4F7DFF", "#8B5CF6", "#EC4899", "#FFFFFF", "#BDBDBD", "#6B6B6B", "#000000"];

#[derive(Default)]
struct Hsb {
    hue: f64,
    sat: f64,
    bri: f64,
}

struct Picker {
    id: NodeId,
    hsb: RefCell<Hsb>,
    before: Cell<Rgba>,
    commit: RefCell<Vec<Rc<dyn Fn(&mut Ui, Rgba)>>>,
    panel: Cell<Option<Panel>>,
    popup: Cell<Option<PopupId>>,
    sv_image: RefCell<Option<(f64, Image)>>,
}

#[derive(Clone, Copy)]
struct Panel {
    root: NodeId,
    sv: NodeId,
    hue: NodeId,
    preview: NodeId,
    preview_before: NodeId,
    hex: NodeId,
}

/// `Color.getHue / getSaturation / getBrightness`.
pub fn to_hsb(c: Rgba) -> (f64, f64, f64) {
    let [r, g, b, _] = c.bytes();
    let (r, g, b) = (f64::from(r) / 255.0, f64::from(g) / 255.0, f64::from(b) / 255.0);
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let delta = max - min;
    let sat = if max == 0.0 { 0.0 } else { delta / max };
    let mut hue = if delta == 0.0 {
        0.0
    } else if max == r {
        60.0 * ((g - b) / delta)
    } else if max == g {
        60.0 * (2.0 + (b - r) / delta)
    } else {
        60.0 * (4.0 + (r - g) / delta)
    };
    if hue < 0.0 {
        hue += 360.0;
    }
    (hue, sat, max)
}

/// `VeloColorPicker.hexOf`.
pub fn hex_of(c: Rgba) -> String {
    let [r, g, b, _] = c.bytes();
    format!("#{r:02X}{g:02X}{b:02X}")
}

/// `new VeloColorPicker(value)`: the node. `set_on_commit` is its `setOnAction`.
pub fn build(ui: &mut Ui, value: Rgba) -> NodeId {
    let id = ui.color_picker(value);
    let picker = Rc::new(Picker {
        id,
        hsb: RefCell::new(Hsb::default()),
        before: Cell::new(value),
        commit: RefCell::new(Vec::new()),
        panel: Cell::new(None),
        popup: Cell::new(None),
        sv_image: RefCell::new(None),
    });
    ui.set_data(id, picker.clone());
    ui.set_on_show_color_picker(id, move |ui, _| show(ui, &picker));
    id
}

pub fn set_on_commit(ui: &mut Ui, id: NodeId, f: impl Fn(&mut Ui, Rgba) + 'static) {
    if let Some(p) = ui.data::<Rc<Picker>>(id) {
        p.commit.borrow_mut().push(Rc::new(f));
    }
}

fn current(p: &Picker) -> Rgba {
    let h = p.hsb.borrow();
    Rgba::hsb(h.hue, h.sat, h.bri, 1.0)
}

fn fill(c: Rgba) -> String {
    format!("-fx-background-color: {};", hex_of(c))
}

fn show(ui: &mut Ui, p: &Rc<Picker>) {
    let Some(win) = ui.window_of(p.id) else { return };
    let panel = match p.panel.get().filter(|x| ui.exists(x.root)) {
        Some(panel) => panel,
        None => {
            let panel = build_panel(ui, p);
            p.panel.set(Some(panel));
            panel
        }
    };
    let before = ui.color_value(p.id);
    p.before.set(before);
    let (hue, sat, bri) = to_hsb(before);
    *p.hsb.borrow_mut() = Hsb { hue, sat, bri };
    ui.set_style(panel.preview_before, &fill(before));
    refresh(ui, p, false);
    let b = ui.bounds_in_scene(p.id);
    // keep it on screen
    let (w, h) = (ui.pref_width(panel.root, -1.0), ui.pref_height(panel.root, -1.0));
    let (win_w, win_h) = ui.window_size(win);
    let x = b.x.min(win_w - w - 8.0).max(8.0);
    let y = if b.y + b.h + 6.0 + h > win_h { b.y - h - 6.0 } else { b.y + b.h + 6.0 }.max(8.0);
    let popup = ui.show_popup(win, panel.root, x, y, PopupOptions { auto_hide: true, hide_on_escape: true, ..Default::default() });
    p.popup.set(Some(popup));
}

fn build_panel(ui: &mut Ui, p: &Rc<Picker>) -> Panel {
    let sv = ui.canvas(SV_W as f64, SV_H as f64);
    ui.set_cursor(sv, Cursor::Crosshair);
    let hue = ui.canvas(SV_W as f64, HUE_H);
    ui.set_cursor(hue, Cursor::Hand);
    let preview_before = ui.region();
    ui.set_pref_size(preview_before, 26.0, 26.0);
    let preview = ui.region();
    ui.set_pref_size(preview, 26.0, 26.0);
    let previews = ui.hbox(0.0, &[preview_before, preview]);
    ui.set_style(previews, "-fx-background-radius: 7; -fx-border-radius: 7; -fx-border-color: rgba(255,255,255,0.16);");
    let hex = ui.text_field("");
    ui.set_pref_column_count(hex, 7);
    ui.set_style(
        hex,
        "-fx-background-color: #0C0A0A; -fx-text-fill: #F4EFEE; -fx-background-radius: 7; -fx-border-radius: 7; -fx-border-color: rgba(255,255,255,0.14); -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 12px; -fx-padding: 5 8;",
    );
    let hash = ui.label("HEX");
    ui.set_style(hash, "-fx-text-fill: rgba(244,239,238,0.55); -fx-font-size: 11px; -fx-font-weight: bold;");
    let row = ui.hbox(8.0, &[previews, hash, hex]);
    ui.set_alignment(row, Pos::CenterLeft);
    let quick = ui.flow(6.0, 6.0, &[]);
    ui.set_pref_wrap_length(quick, SV_W as f64);
    for color in QUICK {
        let swatch = ui.region();
        ui.set_pref_size(swatch, 13.0, 13.0);
        ui.set_cursor(swatch, Cursor::Hand);
        let style = format!("{} -fx-background-radius: 99; -fx-border-radius: 99; -fx-border-color: rgba(255,255,255,0.18);", fill(Rgba::web(color)));
        ui.set_style(swatch, &style);
        let p2 = p.clone();
        ui.on_mouse_clicked(swatch, move |ui, _| {
            set_hsb(ui, &p2, Rgba::web(color));
            commit(ui, &p2);
        });
        ui.add(quick, swatch);
    }
    let root = ui.vbox(10.0, &[sv, hue, row, quick]);
    ui.set_padding(root, 12.0);
    ui.add_class(root, "root");
    let theme = ui.style(ui.window_root(ui.window_of(p.id).unwrap_or_else(|| crate::app::app().shell().win)));
    ui.set_style(
        root,
        &format!("{theme} -fx-background-color: #141011; -fx-background-radius: 12; -fx-border-radius: 12; -fx-border-color: rgba(255,255,255,0.12); -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.55), 24, 0.2, 0, 8);"),
    );
    let panel = Panel { root, sv, hue, preview, preview_before, hex };

    for (canvas, is_sv) in [(sv, true), (hue, false)] {
        let p2 = p.clone();
        let pick = Rc::new(move |ui: &mut Ui, e: &Event| {
            {
                let mut h = p2.hsb.borrow_mut();
                let x = (e.x / SV_W as f64).clamp(0.0, 1.0);
                if is_sv {
                    h.sat = x;
                    h.bri = 1.0 - (e.y / SV_H as f64).clamp(0.0, 1.0);
                } else {
                    h.hue = x * 360.0;
                }
            }
            refresh(ui, &p2, true);
        });
        let a = pick.clone();
        ui.on_mouse_pressed(canvas, move |ui, e| a(ui, e));
        ui.on_mouse_dragged(canvas, move |ui, e| pick(ui, e));
        let p3 = p.clone();
        ui.on_mouse_released(canvas, move |ui, _| commit(ui, &p3));
    }
    let p2 = p.clone();
    ui.on_mouse_clicked(preview_before, move |ui, _| {
        set_hsb(ui, &p2, p2.before.get());
        commit(ui, &p2);
    });
    let p2 = p.clone();
    ui.on_action(hex, move |ui, _| apply_hex(ui, &p2));
    let p2 = p.clone();
    ui.listen(hex, Prop::Focused, move |ui, h| {
        if !ui.is_focused(h) {
            apply_hex(ui, &p2);
        }
    });
    panel
}

fn set_hsb(ui: &mut Ui, p: &Rc<Picker>, c: Rgba) {
    let (hue, sat, bri) = to_hsb(c);
    *p.hsb.borrow_mut() = Hsb { hue, sat, bri };
    refresh(ui, p, true);
}

fn apply_hex(ui: &mut Ui, p: &Rc<Picker>) {
    let Some(panel) = p.panel.get() else { return };
    let mut text = ui.get_text(panel.hex).trim().to_string();
    if !text.starts_with('#') {
        text.insert(0, '#');
    }
    let valid = text.len() == 7 && text[1..].bytes().all(|b| b.is_ascii_hexdigit());
    if !valid {
        ui.set_text(panel.hex, &hex_of(current(p)));
        return;
    }
    let color = Rgba::web(&text);
    if color.bytes() != ui.color_value(p.id).bytes() {
        set_hsb(ui, p, color);
        commit(ui, p);
    }
}

/// Redraws the panel; `live`: the value follows (listeners see it, `on_commit` waits for [`commit`]).
fn refresh(ui: &mut Ui, p: &Rc<Picker>, live: bool) {
    let Some(panel) = p.panel.get() else { return };
    let (hue, sat, bri) = {
        let h = p.hsb.borrow();
        (h.hue, h.sat, h.bri)
    };
    let cached = p.sv_image.borrow().as_ref().filter(|c| c.0 == hue).map(|c| c.1.clone());
    let image = cached.or_else(|| {
        let image = sv_image(hue)?;
        *p.sv_image.borrow_mut() = Some((hue, image.clone()));
        Some(image)
    });
    ui.set_painter(panel.sv, move |canvas, _, _| {
        if let Some(image) = &image {
            canvas.draw_image(image.skia(), (0.0, 0.0), None);
        }
        let (x, y) = ((sat * SV_W as f64) as f32, ((1.0 - bri) * SV_H as f64) as f32);
        let mut ring = skia::Paint::default();
        ring.set_anti_alias(true);
        ring.set_style(skia::PaintStyle::Stroke);
        ring.set_stroke_width(2.0);
        ring.set_color(if bri > 0.6 && sat < 0.5 { skia::Color::BLACK } else { skia::Color::WHITE });
        canvas.draw_oval(skia::Rect::from_xywh(x - 6.0, y - 6.0, 12.0, 12.0), &ring);
    });
    ui.set_painter(panel.hue, move |canvas, _, _| {
        let colors: Vec<skia::Color> = (0..7)
            .map(|i| {
                let [r, g, b, _] = Rgba::hsb(f64::from(i) * 60.0, 1.0, 1.0, 1.0).bytes();
                skia::Color::from_rgb(r, g, b)
            })
            .collect();
        let mut bar = skia::Paint::default();
        bar.set_anti_alias(true);
        let shader = skia::gradient_shader::linear(((0.0, 0.0), (SV_W as f32, 0.0)), colors.as_slice(), None, skia::TileMode::Clamp, None, None);
        bar.set_shader(shader);
        let h = HUE_H as f32;
        canvas.draw_round_rect(skia::Rect::from_wh(SV_W as f32, h), h / 2.0, h / 2.0, &bar);
        let hx = (hue / 360.0 * SV_W as f64) as f32;
        let mut mark = skia::Paint::default();
        mark.set_anti_alias(true);
        mark.set_style(skia::PaintStyle::Stroke);
        mark.set_stroke_width(2.0);
        mark.set_color(skia::Color::WHITE);
        let left = (hx - 3.0).clamp(1.0, SV_W as f32 - 7.0);
        canvas.draw_round_rect(skia::Rect::from_xywh(left, 1.0, 6.0, h - 2.0), 2.0, 2.0, &mark);
    });
    ui.repaint(panel.sv);
    ui.repaint(panel.hue);
    let color = current(p);
    ui.set_style(panel.preview, &fill(color));
    if !ui.is_focused(panel.hex) {
        ui.set_text(panel.hex, &hex_of(color));
    }
    if live {
        ui.set_color_value(p.id, color);
    }
}

fn commit(ui: &mut Ui, p: &Rc<Picker>) {
    let color = current(p);
    ui.set_color_value(p.id, color);
    let listeners = p.commit.borrow().clone();
    for f in listeners {
        f(ui, color);
    }
}

/// One bulk picture per hue.
fn sv_image(hue: f64) -> Option<Image> {
    let [pr, pg, pb, _] = Rgba::hsb(hue, 1.0, 1.0, 1.0).bytes();
    let (pr, pg, pb) = (f64::from(pr) / 255.0, f64::from(pg) / 255.0, f64::from(pb) / 255.0);
    let mut argb = vec![0u32; SV_W * SV_H];
    for y in 0..SV_H {
        let v = 1.0 - y as f64 / (SV_H - 1) as f64;
        for x in 0..SV_W {
            let s = x as f64 / (SV_W - 1) as f64;
            let r = (1.0 - s + s * pr) * v;
            let g = (1.0 - s + s * pg) * v;
            let b = (1.0 - s + s * pb) * v;
            argb[y * SV_W + x] = 0xFF00_0000 | ((r * 255.0).round() as u32) << 16 | ((g * 255.0).round() as u32) << 8 | (b * 255.0).round() as u32;
        }
    }
    Image::from_argb(SV_W, SV_H, &argb)
}
