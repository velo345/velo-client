//! `ui/CustomizeView` ("Customize", part of Velo+): backgrounds, colours and fonts for the title screen, pause menu,
//! loading screen, server list and the glass menus, with a live preview. The files are in `customize_file`.
//!
//! The Java class also holds code for tabs its page no longer offers (theme, R-Shift menu, launcher background) and for
//! dragging the title parts; nothing reaches it, so it is not here.

use super::customize_file::{self as store, flag, float, num};
use super::velo_color_picker::{self, to_hsb};
use super::settings;
use crate::app::App;
use crate::{res, widgets};
use serde_json::{json, Map, Value};
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::path::Path;
use std::rc::Rc;
use velo_core::env::EnvRef;
use velo_ui::prelude::*;
use velo_ui::text::layout_cached;

/// The scaled GUI size of a 1080p window at GUI scale 4 - what most players see.
const GW: f64 = 480.0;
const GH: f64 = 270.0;
const FONTS: [&str; 8] = ["Archivo", "Sora", "Inter", "Poppins", "Space Grotesk", "Mono", "Audiowide", "Minecraft"];
const TABS: [(&str, &str); 5] =
    [("title", "Title screen"), ("pause", "Pause menu"), ("loading", "Loading screen"), ("lists", "Server list"), ("glass", "Menus")];
const GLASS_SWATCHES: [u32; 10] = [
    0xFFFF_FFFF, 0xFFE5_373E, 0xFFFF_8A3D, 0xFFFF_C93D, 0xFF4C_D07D, 0xFF3D_D6D0, 0xFF4C_9AFF, 0xFF7C_6BFF, 0xFFC2_66FF, 0xFFFF_5FA8,
];
const GLASS_NAMES: [&str; 10] = ["White", "Red", "Orange", "Yellow", "Green", "Teal", "Blue", "Indigo", "Purple", "Pink"];
const SWATCHES: [&str; 10] = ["#FFFFFF", "#E0262E", "#FF8A3D", "#FFC93D", "#4CD07D", "#3DD6D0", "#4C9AFF", "#7C6BFF", "#C266FF", "#FF5FA8"];

macro_rules! font_file {
    ($file:literal) => {
        include_bytes!(concat!("../../../../launcher/src/main/resources/net/veloclient/launcher/fonts/", $file)) as &[u8]
    };
}
const PANORAMA: &[u8] = include_bytes!("../../../../launcher/src/main/resources/net/veloclient/launcher/images/customize/title_pano.jpg");

thread_local! {
    static TAB: RefCell<String> = RefCell::new("title".into());
}

/// Dev tour: opens the page on `which` tab.
pub fn tour_tab(which: &str) {
    TAB.with(|t| *t.borrow_mut() = which.to_string());
}

fn tab() -> String {
    TAB.with(|t| t.borrow().clone())
}

/// The fonts the preview uses that the stylesheet doesn't bring.
fn register_fonts() {
    thread_local! {
        static DONE: Cell<bool> = const { Cell::new(false) };
    }
    if DONE.with(|d| d.replace(true)) {
        return;
    }
    for (bytes, name) in [
        (font_file!("Sora-Bold.ttf"), "Sora Bold"),
        (font_file!("Inter-SemiBold.ttf"), "Inter SemiBold"),
        (font_file!("Poppins-Regular.ttf"), "Poppins Regular"),
        (font_file!("SpaceGrotesk-Bold.ttf"), "Space Grotesk Bold"),
        (font_file!("JetBrainsMono-Medium.ttf"), "JetBrains Mono Medium"),
    ] {
        velo_ui::text::register_font(bytes, name, false, name);
    }
}

/// The bundled font for a name, at `size` px.
fn font_named(name: &str, size: f64) -> FontSpec {
    let family = match name {
        "Archivo" => "Archivo SemiExpanded ExtraBold",
        "Sora" => "Sora Bold",
        "Poppins" => "Poppins Regular",
        "Space Grotesk" => "Space Grotesk Bold",
        "Mono" => "JetBrains Mono Medium",
        "Audiowide" => "Audiowide Regular",
        "Minecraft" => "Monocraft Bold",
        _ => "Inter SemiBold",
    };
    FontSpec::new(family, size)
}

fn measure(s: &str, font: &FontSpec) -> f64 {
    layout_cached(font, s, 0.0, 0.0, false).width
}

fn clamp(v: f64, min: f64, max: f64) -> f64 {
    v.min(max).max(min)
}

// ---------------------------------------------------------------- colours

fn web(hex: &str) -> Rgba {
    Rgba::web(hex)
}

fn white(a: f64) -> Rgba {
    Rgba::rgba(255, 255, 255, a)
}

fn black(a: f64) -> Rgba {
    Rgba::rgba(0, 0, 0, a)
}

/// `color.deriveColor(0, 1, 1, factor)`
fn fade(c: Rgba, factor: f64) -> Rgba {
    c.with_alpha((c.a * factor).clamp(0.0, 1.0))
}

fn chosen_color(o: &Map<String, Value>, key: &str, fallback: Rgba) -> Rgba {
    let s = store::text(o, key, "");
    if s.is_empty() {
        return fallback;
    }
    parse_color(&s).unwrap_or(fallback)
}

/// `Color.web` for what the file may hold; `None` where Java would throw.
fn parse_color(s: &str) -> Option<Rgba> {
    let s = s.trim();
    let hex = s.strip_prefix('#').or_else(|| s.strip_prefix("0x")).unwrap_or(s);
    if [3, 4, 6, 8].contains(&hex.len()) && hex.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Some(web(&format!("#{hex}")));
    }
    Rgba::named(&s.to_lowercase())
}

fn hex(c: Rgba) -> String {
    let [r, g, b, _] = c.bytes();
    format!("#{r:02X}{g:02X}{b:02X}")
}

fn light_accent(c: Rgba, brightness: f64, saturation: f64) -> bool {
    let (_, s, b) = to_hsb(c);
    b > brightness && s < saturation
}

// ---------------------------------------------------------------- shapes

fn shape_rect(ui: &mut Ui, x: f64, y: f64, w: f64, h: f64, arc: f64) -> NodeId {
    ui.shape(Geometry::Rect { x, y, width: w, height: h, arc_width: arc, arc_height: arc })
}

fn rect(ui: &mut Ui, x: f64, y: f64, w: f64, h: f64, fill: impl Into<Paint>) -> NodeId {
    let r = shape_rect(ui, x, y, w, h, 0.0);
    ui.set_shape_fill(r, Some(fill.into()));
    r
}

#[allow(clippy::too_many_arguments)]
fn round(ui: &mut Ui, x: f64, y: f64, w: f64, h: f64, arc: f64, fill: Rgba, stroke: Option<Rgba>) -> NodeId {
    let r = shape_rect(ui, x, y, w, h, arc);
    ui.set_shape_fill(r, Some(fill.into()));
    if let Some(stroke) = stroke {
        ui.set_stroke(r, Some(stroke.into()));
        ui.set_stroke_width(r, 0.8);
    }
    r
}

fn circle(ui: &mut Ui, cx: f64, cy: f64, radius: f64, fill: Rgba) -> NodeId {
    let c = ui.shape(Geometry::Circle { cx, cy, radius });
    ui.set_shape_fill(c, Some(fill.into()));
    c
}

fn text(ui: &mut Ui, s: &str, font: FontSpec, color: Rgba, x: f64, y: f64) -> NodeId {
    let t = ui.text(s);
    ui.set_font(t, font);
    ui.set_shape_fill(t, Some(color.into()));
    ui.set_layout_x(t, x);
    ui.set_layout_y(t, y);
    t
}

/// Top-to-bottom (`across` false) or left-to-right gradient over the shape.
fn gradient(across: bool, stops: &[(f64, Rgba)]) -> Paint {
    Paint::Linear {
        from: (0.0, 0.0),
        to: if across { (1.0, 0.0) } else { (0.0, 1.0) },
        proportional: true,
        reflect: false,
        repeat: false,
        stops: stops.iter().map(|&(offset, color)| Stop { offset, color }).collect(),
    }
}

// ---------------------------------------------------------------- page

struct Page {
    env: EnvRef,
    canvas: NodeId,
    settings: NodeId,
    save_later: AnimationId,
    pictures: RefCell<HashMap<String, Image>>,
}

type P = Rc<Page>;

/// A control for a settings row: wide ones go on their own line under the label.
#[derive(Clone, Copy)]
enum Control {
    Narrow(NodeId),
    Wide(NodeId),
    /// A box holding a slider, which is stretched.
    Stretch(NodeId, NodeId),
}

/// `LauncherApp.showCustomize`.
pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    app.set_active_page(ui, "customize");
    let page = build(app, ui);
    app.set_content(ui, page);
}

fn build(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    register_fonts();
    let heading = widgets::label(ui, "Customize", &["page-title"]);
    let chip = widgets::label(ui, "VELO+", &["t-overline"]);
    ui.set_style(chip, "-fx-background-color: -velo-accent; -fx-text-fill: -velo-on-accent; -fx-padding: 3 8 3 8; -fx-background-radius: 6;");
    let title_row = ui.hbox(12.0, &[heading, chip]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    let sub = widgets::label(
        ui,
        "Backgrounds, colours and fonts for your title screen, pause menu, loading screen and the glass menus. Saved on this PC - the game shows changes right away, even while it runs.",
        &["t-muted"],
    );
    ui.set_wrap_text(sub, true);

    // preview: a 480 x 270 "screen" scaled to the space it gets
    let canvas = ui.pane(&[]);
    ui.set_pref_size(canvas, GW, GH);
    ui.set_min_size(canvas, GW, GH);
    ui.set_max_size(canvas, GW, GH);
    let clip = ui.rectangle(GW, GH);
    ui.set_clip(canvas, Some(clip));
    let settings = ui.vbox(10.0, &[]);
    let save_later = ui.pause_transition(220.0);
    let env = app.env.clone();
    ui.set_on_finished(save_later, move |_| store::save(&env));
    let page: P = Rc::new(Page { env: app.env.clone(), canvas, settings, save_later, pictures: RefCell::default() });

    let tabs = ui.hbox(0.0, &[]);
    ui.add_class(tabs, "segment-bar");
    ui.set_max_width(tabs, USE_PREF_SIZE);
    // 2026-11-25: only what the new menus really use - backgrounds, colours and fonts (owner: "simple things")
    if !TABS.iter().any(|t| t.0 == tab()) {
        tour_tab("title");
    }
    for (id, name) in TABS {
        let b = widgets::button(ui, name, &["segmented-button"]);
        if id == tab() {
            ui.add_class(b, "segmented-button-active");
        }
        let page = page.clone();
        ui.on_action(b, move |ui, _| {
            tour_tab(id);
            for n in ui.children(tabs) {
                ui.remove_class(n, "segmented-button-active");
            }
            ui.add_class(b, "segmented-button-active");
            refresh(ui, &page);
        });
        ui.add(tabs, b);
    }

    let top = ui.vbox(8.0, &[title_row, sub]);
    if !app.net.store.is_plus_cached() {
        let lock = widgets::label(ui, "Customize is part of Velo+. Try everything here - the game uses your look once you're a member.", &["t-strong"]);
        ui.set_wrap_text(lock, true);
        let get = widgets::button(ui, "Get Velo+", &["primary-button"]);
        ui.on_action(get, |ui, _| crate::app::app().navigate(ui, "plus"));
        let glyph = icons::icon(ui, "lock", 16.0, web("#E4E4E8"));
        let banner = ui.hbox(14.0, &[glyph, lock, get]);
        ui.set_hgrow(lock, Priority::Always);
        ui.set_alignment(banner, Pos::CenterLeft);
        ui.set_style(
            banner,
            "-fx-background-color: -velo-surface; -fx-background-radius: 12; -fx-border-color: -velo-hairline; \
             -fx-border-radius: 12; -fx-padding: 12 16 12 16;",
        );
        ui.add(top, banner);
    }
    ui.add(top, tabs);

    let scaled = ui.group(&[canvas]);
    let holder = ui.stack(&[scaled]);
    ui.set_alignment(holder, Pos::TopLeft);
    ui.set_min_size(holder, 240.0, 135.0);
    ui.set_style(holder, "-fx-background-color: #000; -fx-background-radius: 14;");
    widgets::follow_clip(ui, holder, 24.0);
    let hint = widgets::label(ui, hint_text(&tab()), &["t-muted"]);
    ui.set_style(hint, "-fx-font-size: 12px;");
    ui.set_wrap_text(hint, true);
    let last_width = Cell::new(0.0);
    ui.listen(holder, Prop::Width, move |ui, holder| {
        let width = ui.width(holder);
        if last_width.replace(width) == width {
            return;
        }
        let k = width / GW;
        // `new Scale(k, k, 0, 0)`: the engine scales about the centre, so the centre's shift is taken out again
        ui.set_scale(canvas, k);
        ui.set_translate_x(canvas, (k - 1.0) * GW / 2.0);
        ui.set_translate_y(canvas, (k - 1.0) * GH / 2.0);
        ui.set_pref_height(holder, GH * k);
        ui.set_min_height(holder, GH * k);
        ui.set_max_height(holder, GH * k);
        // the Java binding only watches the width: switching tabs leaves the line as it is
        ui.set_text(hint, hint_text(&tab()));
    });
    let preview_column = ui.vbox(10.0, &[holder, hint]);
    ui.set_hgrow(preview_column, Priority::Always);
    ui.set_min_width(preview_column, 260.0);

    let scroll = ui.scroll_pane(Some(settings));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "edge-to-edge");
    ui.set_pref_width(scroll, 380.0);
    ui.set_min_width(scroll, 320.0);
    ui.set_max_width(scroll, 400.0);
    ui.set_padding(settings, (0.0, 8.0, 24.0, 0.0));

    let editor_body = ui.hbox(24.0, &[preview_column, scroll]);
    let body_holder = ui.stack(&[editor_body]);
    ui.set_vgrow(body_holder, Priority::Always);
    let root = ui.vbox(18.0, &[top, body_holder]);
    ui.add_class(root, "page");
    refresh(ui, &page);
    root
}

fn hint_text(tab: &str) -> &'static str {
    match tab {
        "title" => "The title screen as it looks in the game. Other mods' buttons join the bar in the middle.",
        "pause" => "Press Esc in a world to see it. The game around the menu stays sharp.",
        "loading" => "Shown when the game starts and when resource packs reload.",
        "lists" => "Multiplayer and Singleplayer: the server list and your worlds. Applies the next time you open them.",
        "glass" => "Every glass menu in the game: R-Shift, Locker, Store, the emote wheel and the HUD's glass style. Applies while you play.",
        _ => "",
    }
}

fn dispose_children(ui: &mut Ui, parent: NodeId) {
    let old = ui.children(parent);
    ui.clear_children(parent);
    if !old.is_empty() {
        // not at once: the click being handled may come from one of them
        widgets::later(ui, 0.0, move |ui| {
            for n in &old {
                ui.dispose(*n);
            }
        });
    }
}

fn refresh(ui: &mut Ui, p: &P) {
    dispose_children(ui, p.settings);
    let cards = match tab().as_str() {
        "glass" => glass_settings(ui, p),
        "pause" => pause_settings(ui, p),
        "loading" => loading_settings(ui, p),
        "lists" => lists_settings(ui, p),
        _ => title_settings(ui, p),
    };
    ui.add_all(p.settings, &cards);
    redraw(ui, p);
}

fn redraw(ui: &mut Ui, p: &P) {
    dispose_children(ui, p.canvas);
    match tab().as_str() {
        "glass" => draw_glass(ui, p),
        "pause" => draw_pause(ui, p),
        "loading" => draw_loading(ui, p),
        "lists" => draw_lists(ui, p),
        _ => draw_title(ui, p),
    }
}

fn changed(ui: &mut Ui, p: &P) {
    redraw(ui, p);
    ui.play_from_start(p.save_later);
}

/// Sets a value of `screen` and saves a moment later.
fn put(p: &P, screen: &str, key: &str, value: Value) {
    store::edit(&p.env, screen, |o| {
        o.insert(key.to_string(), value);
    });
}

fn unset(p: &P, screen: &str, key: &str) {
    store::edit(&p.env, screen, |o| o.retain(|k, _| k != key));
}

// ---------------------------------------------------------------- the glass menus (the game's glass.json)

fn glass_settings(ui: &mut Ui, p: &P) -> Vec<NodeId> {
    let colour = settings::card(ui, "Accent");
    let swatches = ui.flow(8.0, 8.0, &[]);
    let current = store::glass_num(&p.env, "accent", -1) | 0xFF00_0000_u32 as i32;
    for (i, argb) in GLASS_SWATCHES.iter().enumerate() {
        let argb = *argb as i32;
        let dot = ui.circle(13.0);
        ui.set_shape_fill(dot, Some(widgets::argb(argb).into()));
        ring(ui, dot, argb == current);
        let hit = ui.stack(&[dot]);
        ui.set_cursor(hit, Cursor::Hand);
        widgets::tooltip(ui, hit, GLASS_NAMES[i]);
        let page = p.clone();
        ui.on_mouse_clicked(hit, move |ui, _| {
            store::glass_set(&page.env, "accent", argb);
            store::save_glass(&page.env);
            refresh(ui, &page);
        });
        ui.add(swatches, hit);
    }
    ui.add(colour, swatches);

    let look = settings::card(ui, "Glass");
    let c = glass_slider(ui, p, "glass", 55, "Clear", "Dark");
    row(ui, look, "Darkness", Some("How much of the game shows through"), None, &[c]);
    let c = glass_slider(ui, p, "blur", 70, "Sharp", "Soft");
    row(ui, look, "Blur", Some("Behind every glass panel"), None, &[c]);
    let c = glass_slider(ui, p, "corners", 60, "Square", "Round");
    row(ui, look, "Corners", None, None, &[c]);
    let reset = widgets::button(ui, "Back to default", &["ghost-button"]);
    let page = p.clone();
    ui.on_action(reset, move |ui, _| {
        store::glass_reset(&page.env);
        refresh(ui, &page);
    });
    row(ui, look, "Reset", None, None, &[Control::Narrow(reset)]);
    vec![colour, look]
}

fn ring(ui: &mut Ui, dot: NodeId, on: bool) {
    ui.set_stroke(dot, Some(if on { Rgba::WHITE } else { white(0.18) }.into()));
    ui.set_stroke_width(dot, if on { 2.5 } else { 1.0 });
}

fn muted(ui: &mut Ui, s: &str, size: u32) -> NodeId {
    let l = widgets::label(ui, s, &["t-muted"]);
    ui.set_style(l, &format!("-fx-font-size: {size}px;"));
    l
}

fn glass_slider(ui: &mut Ui, p: &P, key: &'static str, fallback: i32, low: &str, high: &str) -> Control {
    let slider = ui.slider(0.0, 100.0, f64::from(store::glass_num(&p.env, key, fallback)));
    ui.set_pref_width(slider, 120.0);
    let page = p.clone();
    ui.listen(slider, Prop::Value, move |ui, s| {
        store::glass_set(&page.env, key, ui.slider_value(s).round() as i32);
        redraw(ui, &page);
        // keys and clicks on the track change the value without a drag
        if !ui.is_value_changing(s) {
            store::save_glass(&page.env);
        }
    });
    let env = p.env.clone();
    ui.on_mouse_released(slider, move |_, _| store::save_glass(&env));
    let lo = muted(ui, low, 11);
    let hi = muted(ui, high, 11);
    let boxed = ui.hbox(6.0, &[lo, slider, hi]);
    ui.set_alignment(boxed, Pos::CenterLeft);
    Control::Stretch(boxed, slider)
}

/// The preview: the R-Shift glass drawer over the title panorama, in the chosen look.
fn draw_glass(ui: &mut Ui, p: &P) {
    background(ui, p, None, 0, "velo");
    let accent = widgets::argb(store::glass_num(&p.env, "accent", -1) | 0xFF00_0000_u32 as i32);
    let dark = f64::from(store::glass_num(&p.env, "glass", 55)) / 100.0;
    let blur = f64::from(store::glass_num(&p.env, "blur", 70)) / 100.0;
    let corner = 4.0 + f64::from(store::glass_num(&p.env, "corners", 60)) / 100.0 * 18.0;
    let (x, y, w, h) = (40.0, 34.0, GW - 80.0, GH - 68.0);
    // the blurred game behind the panel (Java blurs a snapshot of the backdrop: the same picture again)
    let behind = cover(ui, panorama(p), 0.0, 0.0, GW, GH);
    ui.set_effect(behind, Some(Effect::GaussianBlur { radius: 2.0 + blur * 30.0 }));
    // (a clip is in the node's own coordinates, and the picture sits at 0, 0)
    let shape = shape_rect(ui, x, y, w, h, corner * 2.0);
    ui.set_clip(behind, Some(shape));
    ui.add(p.canvas, behind);
    let tint = round(ui, x, y, w, h, corner * 2.0, Rgba::rgba(12, 12, 16, 0.25 + dark * 0.65), Some(white(0.14)));
    ui.add(p.canvas, tint);
    // a sidebar of categories, the active one in the accent
    for (i, cat) in ["All", "HUD", "PvP", "Visual", "Performance", "Cosmetics"].iter().enumerate() {
        let on = i == 1;
        let i = i as f64;
        let fill = if on { accent } else { Rgba::TRANSPARENT };
        let pill = round(ui, x + 10.0, y + 14.0 + i * 26.0, 92.0, 20.0, (corner * 1.4).min(20.0), fill, None);
        let light = light_accent(accent, 0.75, 0.3);
        let color = if on {
            if light {
                web("#111")
            } else {
                Rgba::WHITE
            }
        } else {
            white(0.7)
        };
        // `Font.font("Inter", SEMI_BOLD, 10)`: no family of that name is loaded, so Java draws the system's font
        let label = text(ui, cat, FontSpec::new("System", 10.0), color, x + 22.0, y + 28.0 + i * 26.0);
        ui.add_all(p.canvas, &[pill, label]);
    }
    // module cards
    for r in 0..3 {
        for c in 0..3 {
            let cx = x + 116.0 + f64::from(c) * ((w - 128.0) / 3.0);
            let cy = y + 14.0 + f64::from(r) * 58.0;
            let cw = (w - 128.0) / 3.0 - 8.0;
            let enabled = (r + c) % 2 == 0;
            let nodes = [
                round(ui, cx, cy, cw, 50.0, corner * 1.4, white(0.06 + (1.0 - dark) * 0.04), Some(white(0.1))),
                round(ui, cx + 8.0, cy + 8.0, 18.0, 18.0, corner.min(18.0), white(0.12), None),
                round(ui, cx + 8.0, cy + 32.0, cw * 0.55, 6.0, 6.0, white(0.35), None),
                round(ui, cx + cw - 30.0, cy + 9.0, 22.0, 12.0, 12.0, if enabled { accent } else { white(0.18) }, None),
            ];
            ui.add_all(p.canvas, &nodes);
        }
    }
}

// ---------------------------------------------------------------- settings

fn title_settings(ui: &mut Ui, p: &P) -> Vec<NodeId> {
    const S: &str = "title";
    let bg = settings::card(ui, "Background");
    let c = segmented(ui, p, S, "background", &[("velo", "Velo scene"), ("image", "Your picture"), ("vanilla", "Minecraft")], "velo");
    row(ui, bg, "Background", None, None, &[c]);
    if store::text(&store::section(&p.env, S), "background", "velo") == "image" {
        let c = picture_buttons(ui, p, "title");
        row(
            ui,
            bg,
            "Picture or GIF",
            Some("PNG, JPG or animated GIF"),
            Some("Covers the whole screen - cropped evenly, never stretched. GIFs play in the game too."),
            &[c],
        );
        let c = slider(ui, p, S, "blur", 0, 100, 0, "%");
        row(ui, bg, "Blur", None, None, &[c]);
    }
    let c = slider(ui, p, S, "dim", 0, 100, 0, "%");
    row(ui, bg, "Darken", None, None, &[c]);

    let colours = settings::card(ui, "Colours");
    let c = swatches(ui, p, S, "accent", "#E0262E");
    row(ui, colours, "Accent", Some("Play button, highlights, hover edges"), None, &[c]);
    let c = swatches(ui, p, S, "color", "#FFFFFF");
    row(ui, colours, "Text", Some("Button words and the logo"), None, &[c]);

    let font = settings::card(ui, "Font");
    let c = font_chips(ui, p, S, "font", "Archivo");
    row(ui, font, "Button font", None, None, &[c]);
    vec![bg, colours, font, reset_card(ui, p, S)]
}

/// Ten round swatches plus "Custom..." (a colour picker) - the chosen one ringed.
fn swatches(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, fallback: &'static str) -> Control {
    let current = store::text(&store::section(&p.env, screen), key, "");
    let flow = ui.flow(7.0, 7.0, &[]);
    for value in SWATCHES {
        let dot = ui.circle(11.0);
        ui.set_shape_fill(dot, Some(web(value).into()));
        let on = value.eq_ignore_ascii_case(if current.is_empty() { fallback } else { &current });
        ring(ui, dot, on);
        let hit = ui.stack(&[dot]);
        ui.set_cursor(hit, Cursor::Hand);
        let page = p.clone();
        ui.on_mouse_clicked(hit, move |ui, _| {
            if value.eq_ignore_ascii_case(fallback) {
                unset(&page, screen, key);
            } else {
                put(&page, screen, key, json!(value));
            }
            ui.play_from_start(page.save_later);
            refresh(ui, &page);
        });
        ui.add(flow, hit);
    }
    let start = if current.is_empty() { fallback.to_string() } else { current };
    let picker = picker(ui, p, screen, key, parse_color(&start).unwrap_or_else(|| web(fallback)), None);
    ui.set_pref_width(picker, 96.0);
    ui.add(flow, picker);
    Control::Wide(flow)
}

/// A Velo colour picker that writes its value as it changes.
fn picker(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, value: Rgba, reset: Option<NodeId>) -> NodeId {
    let picker = velo_color_picker::build(ui, value);
    ui.add_class(picker, "button");
    // a JavaFX picker never grows past its preferred height
    ui.set_max_height(picker, USE_PREF_SIZE);
    // `ColorPicker.STYLE_CLASS_BUTTON`: no arrow (the engine's picker doesn't know that style)
    if let Some(arrow) = ui.lookup(picker, ".arrow-button") {
        ui.set_visible(arrow, false);
        ui.set_managed(arrow, false);
    }
    let page = p.clone();
    let last = Cell::new(value.bytes());
    ui.listen(picker, Prop::Value, move |ui, n| {
        let color = ui.color_value(n);
        if last.replace(color.bytes()) == color.bytes() {
            return;
        }
        put(&page, screen, key, json!(hex(color)));
        if let Some(reset) = reset {
            ui.set_visible(reset, true);
            ui.set_managed(reset, true);
        }
        changed(ui, &page);
    });
    picker
}

/// The fonts as chips, each written in itself. "Velo" = the menus' own font.
fn font_chips(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, fallback: &str) -> Control {
    let flow = ui.flow(6.0, 6.0, &[]);
    let current = store::text(&store::section(&p.env, screen), key, fallback);
    for f in FONTS {
        let b = widgets::button(ui, if f == "Archivo" { "Velo" } else { f }, &["segmented-button"]);
        ui.set_font(b, font_named(if f == "Archivo" { "Inter" } else { f }, 12.5));
        ui.set_style(b, "-fx-padding: 6 11 6 11; -fx-background-radius: 9; -fx-border-color: -velo-hairline; -fx-border-radius: 9;");
        if f == current {
            ui.add_class(b, "segmented-button-active");
        }
        let page = p.clone();
        ui.on_action(b, move |ui, _| {
            put(&page, screen, key, json!(f));
            ui.play_from_start(page.save_later);
            refresh(ui, &page);
        });
        ui.add(flow, b);
    }
    Control::Wide(flow)
}

fn pause_settings(ui: &mut Ui, p: &P) -> Vec<NodeId> {
    const S: &str = "pause";
    let look = settings::card(ui, "Over the game");
    let c = slider(ui, p, S, "dim", 0, 200, 100, "%");
    row(ui, look, "Darken", Some("100 % is Velo's default"), None, &[c]);
    let c = swatches(ui, p, S, "tint", "#08080B");
    row(ui, look, "Tint", Some("The colour the game fades to"), None, &[c]);
    // "blur" in the game: -1 = Velo's default, 0..10 your own strength - here 0 on the slider means "default"
    let stored = num(&store::section(&p.env, S), "blur", -1);
    let words = |n: i32| if n <= 0 { "Default".to_string() } else { n.to_string() };
    let blur = ui.slider(0.0, 10.0, f64::from(stored.max(0)));
    ui.set_slider_ticks(blur, 1.0, 3, true);
    ui.set_pref_width(blur, 130.0);
    let value = widgets::label(ui, &words(stored), &[]);
    ui.set_min_width(value, 54.0);
    let page = p.clone();
    ui.listen(blur, Prop::Value, move |ui, s| {
        let n = ui.slider_value(s).round() as i32;
        if n <= 0 {
            unset(&page, S, "blur");
        } else {
            put(&page, S, "blur", json!(n));
        }
        ui.set_text(value, &words(n));
        changed(ui, &page);
    });
    let boxed = ui.hbox(8.0, &[blur, value]);
    row(ui, look, "Blur strength", Some("Behind the glass panels"), None, &[Control::Stretch(boxed, blur)]);

    let colours = settings::card(ui, "Colours");
    let c = swatches(ui, p, S, "accent", "#E0262E");
    row(ui, colours, "Accent", Some("Back to Game and highlights"), None, &[c]);
    let c = swatches(ui, p, S, "color", "#E4E4E8");
    row(ui, colours, "Text", None, None, &[c]);
    vec![look, colours, reset_card(ui, p, S)]
}

fn loading_settings(ui: &mut Ui, p: &P) -> Vec<NodeId> {
    const S: &str = "loading";
    let bg = settings::card(ui, "Background");
    let c = segmented(ui, p, S, "background", &[("velo", "Velo"), ("image", "Your picture"), ("color", "Colour")], "velo");
    row(ui, bg, "Background", None, None, &[c]);
    let mode = store::text(&store::section(&p.env, S), "background", "velo");
    if mode == "image" {
        let c = picture_buttons(ui, p, "loading");
        row(ui, bg, "Picture", Some("PNG or JPG (a GIF shows its first frame)"), None, &[c]);
        let c = slider(ui, p, S, "blur", 0, 100, 40, "%");
        row(ui, bg, "Blur", None, None, &[c]);
    } else if mode == "color" {
        let c = color_picker(ui, p, S, "color", "#0B0B10");
        row(ui, bg, "Colour", None, None, &[c]);
    }
    let c = slider(ui, p, S, "dim", 0, 100, 25, "%");
    row(ui, bg, "Darken", None, None, &[c]);

    let middle = settings::card(ui, "Logo and words");
    let c = toggle(ui, p, S, "logo", true);
    row(ui, middle, "Logo", None, None, &[c]);
    let c = slider_float(ui, p, S, "logoSize", 50, 200, 100);
    row(ui, middle, "Logo size", None, None, &[c]);
    let caption = ui.text_field(&store::text(&store::section(&p.env, S), "caption", ""));
    ui.set_prompt_text(caption, "Your own words (optional)");
    ui.set_pref_width(caption, 200.0);
    let page = p.clone();
    ui.listen(caption, Prop::Text, move |ui, n| {
        // Java counts UTF-16 units; the cut never splits a character here
        let mut units = 0;
        let cut: String = ui.get_text(n).chars().take_while(|c| {
            units += c.len_utf16();
            units <= 80
        }).collect();
        put(&page, S, "caption", json!(cut));
        changed(ui, &page);
    });
    row(ui, middle, "Line under the logo", None, None, &[Control::Wide(caption)]);
    let c = font_box(ui, p, S, "captionFont");
    row(ui, middle, "Font", None, None, &[c]);
    let c = slider_float(ui, p, S, "captionSize", 50, 300, 100);
    row(ui, middle, "Size", None, None, &[c]);
    let c = color_picker(ui, p, S, "captionColor", "#FFFFFF");
    row(ui, middle, "Colour", None, None, &[c]);

    let bar = settings::card(ui, "Progress bar");
    let c = segmented(ui, p, S, "bar", &[("line", "Line"), ("thick", "Thick"), ("hidden", "Hidden")], "line");
    row(ui, bar, "Style", None, None, &[c]);
    let c = color_picker(ui, p, S, "barColor", "#FFFFFF");
    row(ui, bar, "Colour", None, None, &[c]);
    vec![bg, middle, bar, reset_card(ui, p, S)]
}

fn lists_settings(ui: &mut Ui, p: &P) -> Vec<NodeId> {
    const S: &str = "lists";
    let bg = settings::card(ui, "Background");
    let c = segmented(ui, p, S, "background", &[("velo", "Velo"), ("game", "Minecraft's"), ("image", "Your picture")], "velo");
    row(ui, bg, "Background", None, None, &[c]);
    if store::text(&store::section(&p.env, S), "background", "velo") == "image" {
        let c = picture_buttons(ui, p, "lists");
        row(ui, bg, "Picture", Some("PNG, JPG or GIF"), None, &[c]);
        let c = slider(ui, p, S, "blur", 0, 100, 0, "%");
        row(ui, bg, "Blur", None, None, &[c]);
    }
    let c = slider(ui, p, S, "dim", 0, 100, 0, "%");
    row(ui, bg, "Darken", None, None, &[c]);

    let cards = settings::card(ui, "Cards");
    let styles = [("glass", "Glass"), ("solid", "Solid"), ("outline", "Outline"), ("minimal", "Minimal")];
    let c = segmented(ui, p, S, "cards", &styles, "glass");
    row(ui, cards, "Style", None, None, &[c]);
    let c = slider(ui, p, S, "clear", 0, 100, 0, "%");
    row(ui, cards, "See-through", None, None, &[c]);
    let c = slider(ui, p, S, "radius", 0, 16, 9, "");
    row(ui, cards, "Corners", None, None, &[c]);
    let c = color_picker(ui, p, S, "accent", "#E5484D");
    row(ui, cards, "Accent", Some("Selection and partner stripe"), None, &[c]);

    let motion = settings::card(ui, "Opening");
    let enter = [("rise", "Rise"), ("slide", "Slide"), ("fade", "Grow"), ("none", "At once")];
    let c = segmented(ui, p, S, "enter", &enter, "rise");
    row(ui, motion, "Cards come in", None, None, &[c]);
    vec![bg, cards, motion, reset_card(ui, p, S)]
}

fn reset_card(ui: &mut Ui, p: &P, screen: &'static str) -> NodeId {
    let reset = widgets::button(ui, "Reset this screen", &["ghost-button"]);
    let page = p.clone();
    ui.on_action(reset, move |ui, _| {
        store::reset(&page.env, screen);
        store::save(&page.env);
        refresh(ui, &page);
    });
    let boxed = ui.hbox(0.0, &[reset]);
    ui.set_alignment(boxed, Pos::CenterRight);
    boxed
}

/// A settings row that never squeezes its words: small controls (a switch, a colour) sit right of the label, wide ones
/// (choices, sliders, a font list) go on their own line under it.
fn row(ui: &mut Ui, card: NodeId, label: &str, hint: Option<&str>, details: Option<&str>, controls: &[Control]) {
    let nodes: Vec<NodeId> = controls.iter().map(|c| match *c {
        Control::Narrow(n) | Control::Wide(n) | Control::Stretch(n, _) => n,
    }).collect();
    if controls.iter().all(|c| matches!(c, Control::Narrow(_))) {
        settings::row(ui, card, label, hint, details, &nodes);
        return;
    }
    let name = widgets::label(ui, label, &["settings-row-label"]);
    let boxed = ui.vbox(6.0, &[name]);
    if let Some(hint) = hint.filter(|h| !h.trim().is_empty()) {
        let h = widgets::label(ui, hint, &["settings-row-hint"]);
        ui.set_wrap_text(h, true);
        ui.add(boxed, h);
    }
    let line = ui.hbox(8.0, &nodes);
    ui.set_alignment(line, Pos::CenterLeft);
    for c in controls {
        if let Control::Stretch(holder, slider) = *c {
            ui.set_pref_width(slider, 220.0);
            ui.set_hgrow(slider, Priority::Always);
            ui.set_hgrow(holder, Priority::Always);
        }
    }
    ui.add(boxed, line);
    ui.add_class(boxed, "settings-row");
    if let Some(details) = details {
        let mut tip = Tooltip::new(details);
        tip.wrap_text = true;
        tip.style = Some("-fx-max-width: 360px;".into());
        ui.install_tooltip(boxed, tip);
    }
    ui.add(card, boxed);
}

// ---------------------------------------------------------------- controls

fn segmented(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, options: &[(&'static str, &str)], fallback: &str) -> Control {
    let bar = ui.hbox(0.0, &[]);
    ui.add_class(bar, "segment-bar");
    let current = store::text(&store::section(&p.env, screen), key, fallback);
    for &(value, name) in options {
        let b = widgets::button(ui, name, &["segmented-button"]);
        ui.set_style(b, "-fx-padding: 5 9 5 9; -fx-font-size: 12px;");
        if value == current {
            ui.add_class(b, "segmented-button-active");
        }
        let page = p.clone();
        ui.on_action(b, move |ui, _| {
            put(&page, screen, key, json!(value));
            ui.play_from_start(page.save_later);
            refresh(ui, &page);
        });
        ui.add(bar, b);
    }
    Control::Wide(bar)
}

#[allow(clippy::too_many_arguments)]
fn slider(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, min: i32, max: i32, fallback: i32, unit: &'static str) -> Control {
    let stored = num(&store::section(&p.env, screen), key, fallback);
    let s = ui.slider(f64::from(min), f64::from(max), f64::from(stored));
    ui.set_pref_width(s, 130.0);
    let value = widgets::label(ui, &format!("{stored}{unit}"), &[]);
    ui.set_min_width(value, 44.0);
    let page = p.clone();
    ui.listen(s, Prop::Value, move |ui, s| {
        let n = ui.slider_value(s).round() as i32;
        put(&page, screen, key, json!(n));
        ui.set_text(value, &format!("{n}{unit}"));
        changed(ui, &page);
    });
    let boxed = ui.hbox(8.0, &[s, value]);
    Control::Stretch(boxed, s)
}

/// A slider in percent for a float setting (1.0 = 100 %).
fn slider_float(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, min: i32, max: i32, fallback: i32) -> Control {
    let current = (float(&store::section(&p.env, screen), key, f64::from(fallback) / 100.0) * 100.0).round() as i32;
    let s = ui.slider(f64::from(min), f64::from(max), f64::from(current));
    ui.set_pref_width(s, 130.0);
    let value = widgets::label(ui, &format!("{current}%"), &[]);
    ui.set_min_width(value, 44.0);
    let page = p.clone();
    ui.listen(s, Prop::Value, move |ui, s| {
        let n = (ui.slider_value(s) / 5.0).round() as i32 * 5;
        put(&page, screen, key, json!(f64::from(n) / 100.0));
        ui.set_text(value, &format!("{n}%"));
        changed(ui, &page);
    });
    let boxed = ui.hbox(8.0, &[s, value]);
    Control::Stretch(boxed, s)
}

fn toggle(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, fallback: bool) -> Control {
    let check = ui.check_box("");
    ui.set_selected(check, flag(&store::section(&p.env, screen), key, fallback));
    let page = p.clone();
    ui.listen(check, Prop::Selected, move |ui, n| {
        let on = ui.is_selected(n);
        put(&page, screen, key, json!(on));
        changed(ui, &page);
    });
    Control::Narrow(check)
}

fn color_picker(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str, fallback: &'static str) -> Control {
    let current = store::text(&store::section(&p.env, screen), key, "");
    let reset = widgets::button(ui, "Default", &["ghost-button"]);
    ui.set_visible(reset, !current.is_empty());
    ui.set_managed(reset, !current.is_empty());
    let value = parse_color(&current).unwrap_or_else(|| web(fallback));
    let picker = picker(ui, p, screen, key, value, Some(reset));
    ui.set_pref_width(picker, 120.0);
    let page = p.clone();
    ui.on_action(reset, move |ui, _| {
        unset(&page, screen, key);
        ui.play_from_start(page.save_later);
        refresh(ui, &page);
    });
    Control::Narrow(ui.hbox(6.0, &[picker, reset]))
}

fn font_box(ui: &mut Ui, p: &P, screen: &'static str, key: &'static str) -> Control {
    let combo = ui.combo_box(&FONTS);
    let fallback = if key == "captionFont" { "Inter" } else { "Archivo" };
    ui.set_combo_value(combo, &store::text(&store::section(&p.env, screen), key, fallback));
    ui.set_pref_width(combo, 160.0);
    let page = p.clone();
    ui.on_action(combo, move |ui, _| {
        if let Some(v) = ui.combo_value(combo) {
            put(&page, screen, key, json!(&*v));
            changed(ui, &page);
        }
    });
    Control::Wide(combo)
}

fn picture_buttons(ui: &mut Ui, p: &P, slot: &'static str) -> Control {
    let current = store::picture(&p.env, slot);
    let pick = widgets::button(ui, if current.is_none() { "Choose..." } else { "Change" }, &["primary-button"]);
    let page = p.clone();
    ui.on_action(pick, move |ui, _| {
        let chooser = FileChooser::new("Background picture").filter("Pictures and GIFs", &["*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"]);
        let page = page.clone();
        ui.show_open_dialog(chooser, move |ui, file| {
            let Some(file) = file else { return };
            match store::set_picture(&page.env, slot, &file) {
                Ok(()) => {
                    page.pictures.borrow_mut().remove(slot);
                    refresh(ui, &page);
                }
                Err(e) => crate::shell::toasts::show(ui, pick, "check", "#3DDC97", &e),
            }
        });
    });
    Control::Narrow(pick)
}

// ---------------------------------------------------------------- preview: title

/// The Play Deck (TitleMenu.renderDeck) at 1080p / GUI scale 4 - same sizes and places as in the game.
fn draw_title(ui: &mut Ui, p: &P) {
    let t = store::section(&p.env, "title");
    let mode = store::text(&t, "background", "velo");
    let vanilla = mode == "vanilla";
    let own = if mode == "image" { store::picture(&p.env, "title") } else { None };
    background(ui, p, own.as_deref(), if vanilla { 0 } else { num(&t, "blur", 0) }, &mode);
    let dim = num(&t, "dim", 0);
    if dim > 0 {
        let r = rect(ui, 0.0, 0.0, GW, GH, black((f64::from(dim) * 2.4 / 255.0).min(1.0)));
        ui.add(p.canvas, r);
    }
    shade(ui, p, vanilla);
    let accent = chosen_color(&t, "accent", web("#E0262E"));
    let words = chosen_color(&t, "color", Rgba::WHITE);
    let font_name = store::text(&t, "font", "Archivo");
    let face = if font_name == "Archivo" { "Inter".to_string() } else { font_name };
    let on_accent = if light_accent(accent, 0.85, 0.2) { web("#141416") } else { Rgba::WHITE };
    let ink = Rgba::web_a("#0C0B0F", 0.77);
    let col_w = 269.0;
    let x0 = (GW - col_w) / 2.0;
    let half = (col_w - 5.0) / 2.0;
    let mut y = 35.0;
    let c = p.canvas;
    let add = |ui: &mut Ui, nodes: &[NodeId]| ui.add_all(c, nodes);
    // logo + VELO
    let logo = logo(ui, 44.0, 22.0, (GW - 22.0) / 2.0, y);
    let brand_font = font_named("Archivo", 13.0);
    let brand_x = (GW - measure("VELO", &brand_font)) / 2.0;
    let brand = text(ui, "VELO", brand_font, words, brand_x, y + 22.0 + 6.0 + 10.0);
    add(ui, &[logo, brand]);
    y += 38.0 + 10.0;
    // Continue strip
    let a = round(ui, x0, y, col_w, 26.0, 20.0, ink, Some(white(0.15)));
    let b = round(ui, x0 + 4.0, y + 4.0, 18.0, 18.0, 7.0, fade(accent, 0.3), None);
    add(ui, &[a, b]);
    let cont = text(ui, "CONTINUE", font_named("Mono", 4.8), web("#9A96A0"), x0 + 29.0, y + 10.5);
    let server = text(ui, "LuckySMP", font_named(&face, 7.5), web("#EDE6E6"), x0 + 29.0, y + 19.5);
    let play_w = 46.0;
    let button = round(ui, x0 + col_w - 4.0 - play_w, y + 4.0, play_w, 18.0, 12.0, accent, None);
    add(ui, &[cont, server, button]);
    let play_font = font_named(&face, 7.5);
    let play_x = x0 + col_w - 4.0 - play_w + (play_w - measure("▶  Play", &play_font)) / 2.0;
    let play = text(ui, "▶  Play", play_font, on_accent, play_x, y + 15.5);
    add(ui, &[play]);
    y += 26.0 + 7.0;
    // Singleplayer | Multiplayer
    for i in 0..2 {
        let bx = if i == 0 { x0 } else { x0 + col_w - half };
        let back = round(ui, bx, y, half, 23.0, 18.0, white(0.18), Some(white(0.25)));
        add(ui, &[back]);
        let name = if i == 0 { "Singleplayer" } else { "Multiplayer" };
        let label = text(ui, name, font_named(&face, 8.0), words, bx + 24.0, y + 14.8);
        let icon = round(ui, bx + 9.0, y + 7.5, 9.0, 9.0, 9.0, Rgba::TRANSPARENT, Some(fade(words, 0.9)));
        let chev = text(ui, "›", font_named("Inter", 9.0), fade(words, 0.6), bx + half - 12.0, y + 15.0);
        add(ui, &[icon, label, chev]);
    }
    y += 23.0 + 5.0;
    // the bar
    let bar = round(ui, x0, y, col_w, 20.0, 18.0, white(0.11), Some(white(0.17)));
    add(ui, &[bar]);
    let segments = ["Realms", "Mods", "Rewind", "Store", "Discover"];
    let seg_w = (col_w - 4.0) / segments.len() as f64;
    // `words.deriveColor(0, 1, 0.92, 1)`
    let dimmed = Rgba { r: words.r * 0.92, g: words.g * 0.92, b: words.b * 0.92, a: words.a };
    for (i, name) in segments.iter().enumerate() {
        let font = font_named(&face, 6.8);
        let width = measure(name, &font) + 12.0;
        let sx = x0 + 2.0 + i as f64 * seg_w + (seg_w - width) / 2.0;
        let icon = round(ui, sx, y + 6.0, 7.0, 7.0, 3.0, Rgba::TRANSPARENT, Some(fade(words, 0.75)));
        let seg = text(ui, name, font, dimmed, sx + 12.0, y + 12.8);
        add(ui, &[icon, seg]);
    }
    y += 20.0 + 5.0;
    // Options | Quit
    for i in 0..2 {
        let bx = if i == 0 { x0 } else { x0 + col_w - half };
        let back = round(ui, bx, y, half, 21.0, 18.0, white(0.11), Some(white(0.17)));
        let name = if i == 0 { "Options" } else { "Quit Game" };
        let font = font_named(&face, 7.8);
        let lx = bx + (half - measure(name, &font)) / 2.0 + 6.0;
        let label = text(ui, name, font, words, lx, y + 13.6);
        add(ui, &[back, label]);
    }
    y += 21.0 + 7.0;
    // small icons
    for i in 0..3 {
        let dot = circle(ui, GW / 2.0 - 21.0 + f64::from(i) * 21.0, y + 8.0, 8.0, white(0.11));
        add(ui, &[dot]);
    }
    // account bottom-left, versions bottom-right
    let card = round(ui, 10.0, GH - 24.0 - 16.0, 96.0, 24.0, 16.0, Rgba::web_a("#0C0B0F", 0.72), Some(white(0.15)));
    let skin = round(ui, 15.0, GH - 24.0 - 11.0, 14.0, 14.0, 3.0, web("#7A5A44"), None);
    add(ui, &[card, skin]);
    let you = text(ui, "You", font_named(&face, 6.5), words, 34.0, GH - 24.0 - 16.0 + 10.5);
    let online = text(ui, "3 friends online", font_named("Inter", 5.4), web("#B8F0D2"), 34.0, GH - 24.0 - 16.0 + 18.5);
    let version_words = "MINECRAFT 1.21.11 · VELO 1.6.0";
    let version_font = font_named("Mono", 4.6);
    let vx = GW - 6.0 - measure(version_words, &version_font);
    let versions = text(ui, version_words, version_font, white(0.6), vx, GH - 14.0);
    add(ui, &[you, online, versions]);
}

fn logo(ui: &mut Ui, load: f64, size: f64, x: f64, y: f64) -> NodeId {
    let view = ui.image_view(res::resource("logo.png", load, load));
    ui.set_fit_width(view, size);
    ui.set_fit_height(view, size);
    ui.set_layout_x(view, x);
    ui.set_layout_y(view, y);
    view
}

// ---------------------------------------------------------------- preview: pause

fn draw_pause(ui: &mut Ui, p: &P) {
    let s = store::section(&p.env, "pause");
    // the "game" behind: the panorama, blurred like Minecraft's menu blur
    let blur = num(&s, "blur", -1);
    background(ui, p, None, if blur < 0 { 50 } else { blur.saturating_mul(10) }, "velo");
    let k = f64::from(num(&s, "dim", 100)) / 100.0;
    let tint = chosen_color(&s, "tint", web("#08080B"));
    let strong = (f64::from(0xD0) / 255.0 * k).min(1.0);
    let weak = (f64::from(0x59) / 255.0 * k * k.max(1.0)).min(1.0);
    let split = GW * 0.55;
    let grad = rect(ui, 0.0, 0.0, split, GH, gradient(true, &[(0.0, fade(tint, strong)), (1.0, fade(tint, weak))]));
    let rest = rect(ui, split, 0.0, GW - split, GH, fade(tint, weak));
    ui.add_all(p.canvas, &[grad, rest]);

    let margin = clamp((GW * 0.05).round(), 12.0, 48.0);
    let top = clamp((GH * 0.07).round(), 8.0, 48.0);
    let col_w = clamp((GW * 0.27).round(), 150.0, 200.0);
    let col_x = margin;
    let accent = chosen_color(&s, "accent", web("#E0262E"));
    let words = chosen_color(&s, "color", web("#E4E4E8"));
    let panel_ink = Rgba::web_a("#0C0A0A", 0.77);
    let c = p.canvas;
    let add = |ui: &mut Ui, nodes: &[NodeId]| ui.add_all(c, nodes);
    let logo = logo(ui, 36.0, 18.0, col_x, top);
    let paused = text(ui, "Paused", font_named("Archivo", 17.0), web("#EDE6E6"), col_x + 24.0, top + 15.0);
    add(ui, &[logo, paused]);
    let mut y = top + 24.0;
    let button = round(ui, col_x, y, col_w, 24.0, 14.0, accent, None);
    let back = text(ui, "Back to Game", font_named("Inter", 7.5), Rgba::WHITE, col_x + 25.0, y + 15.0);
    add(ui, &[button, back]);
    y += 32.0;
    let rows = ["Velo menu", "Advancements", "Statistics", "Store", "Options...", "Mods", "Friends", "Report a bug"];
    let h = 8.0 + rows.len() as f64 * 16.0;
    let panel = round(ui, col_x, y, col_w, h, 18.0, panel_ink, Some(white(0.09)));
    add(ui, &[panel]);
    let mut ry = y + 4.0;
    for name in rows {
        let dot = round(ui, col_x + 8.0, ry + 2.0, 12.0, 12.0, 6.0, white(0.06), None);
        let label = text(ui, name, font_named("Inter", 7.5), words, col_x + 26.0, ry + 11.0);
        add(ui, &[dot, label]);
        ry += 16.0;
    }
    let leave_y = GH - top - 20.0;
    let frame = round(ui, col_x, leave_y, col_w, 20.0, 14.0, Rgba::TRANSPARENT, Some(Rgba::web_a("#FF5A5F", 0.35)));
    let font = font_named("Inter", 7.5);
    let lx = col_x + (col_w - measure("Disconnect", &font)) / 2.0;
    let leave = text(ui, "Disconnect", font, web("#FF7A7E"), lx, leave_y + 13.0);
    add(ui, &[frame, leave]);
    let card_w = clamp((GW * 0.26).round(), 160.0, 210.0);
    let card_x = GW - margin - card_w;
    let first = round(ui, card_x, top, card_w, 64.0, 18.0, panel_ink, Some(white(0.09)));
    add(ui, &[first]);
    let server = text(ui, "Hypixel Network", font_named("Inter", 7.5), web("#EDE6E6"), card_x + 10.0, top + 16.0);
    let ping = text(ui, "32 ms · 12:04 · 240 FPS", font_named("Mono", 5.5), web("#8E8384"), card_x + 10.0, top + 28.0);
    add(ui, &[server, ping]);
    let second = round(ui, card_x, top + 72.0, card_w, 90.0, 18.0, panel_ink, Some(white(0.09)));
    add(ui, &[second]);
    for (i, name) in ["Fullbright", "Zoom", "Toggle Sprint", "Keystrokes"].iter().enumerate() {
        let at = i as f64 * 18.0;
        let label = text(ui, name, font_named("Inter", 7.0), web("#B3A8A9"), card_x + 10.0, top + 90.0 + at);
        let on = if i % 2 == 0 { accent } else { web("#3A3A42") };
        let switch = round(ui, card_x + card_w - 26.0, top + 83.0 + at, 16.0, 9.0, 9.0, on, None);
        add(ui, &[label, switch]);
    }
}

// ---------------------------------------------------------------- preview: loading

fn draw_loading(ui: &mut Ui, p: &P) {
    let l = store::section(&p.env, "loading");
    let mode = store::text(&l, "background", "velo");
    let own = store::picture(&p.env, "loading");
    if mode == "color" {
        let r = rect(ui, 0.0, 0.0, GW, GH, chosen_color(&l, "color", web("#0B0B10")));
        ui.add(p.canvas, r);
    } else if let (true, Some(own)) = (mode == "image", own.as_deref()) {
        background(ui, p, Some(own), num(&l, "blur", 40), "image");
    } else {
        background(ui, p, None, 100, "velo");
        let r = rect(ui, 0.0, 0.0, GW, GH, black(0.25));
        ui.add(p.canvas, r);
    }
    let dim = num(&l, "dim", 25);
    let extra = if mode == "velo" { (dim - 25).max(0) } else { dim };
    if extra > 0 {
        let r = rect(ui, 0.0, 0.0, GW, GH, black((f64::from(extra) * 2.4 / 255.0).min(1.0)));
        ui.add(p.canvas, r);
    }
    let show_logo = flag(&l, "logo", true);
    let size = if show_logo { clamp(GH / 5.0, 40.0, 110.0) * float(&l, "logoSize", 1.0) } else { 0.0 };
    let cy = if show_logo { GH / 2.0 - size / 3.0 } else { GH / 2.0 };
    if show_logo {
        let view = logo(ui, 220.0, size, GW / 2.0 - size / 2.0, cy - size / 2.0);
        ui.add(p.canvas, view);
    }
    let bar_w = clamp(GW / 4.0, 120.0, 220.0);
    let mut bar_y = cy + size / 2.0 + 18.0;
    let caption = store::text(&l, "caption", "");
    let caption = caption.trim();
    if !caption.is_empty() {
        let px = 12.0 * float(&l, "captionSize", 1.0);
        let font = font_named(&store::text(&l, "captionFont", "Inter"), px);
        let x = GW / 2.0 - measure(caption, &font) / 2.0;
        let color = chosen_color(&l, "captionColor", Rgba::WHITE);
        let words = text(ui, caption, font, color, x, cy + size / 2.0 + 8.0 + px);
        ui.add(p.canvas, words);
        bar_y = bar_y.max(cy + size / 2.0 + 8.0 + px * 1.4 + 8.0);
    }
    let bar = store::text(&l, "bar", "line");
    if bar != "hidden" {
        let thick = if bar == "thick" { 4.0 } else { 2.0 };
        let c = chosen_color(&l, "barColor", Rgba::WHITE);
        let track = rect(ui, GW / 2.0 - bar_w / 2.0, bar_y, bar_w, thick, fade(c, 0.19));
        let done = rect(ui, GW / 2.0 - bar_w / 2.0, bar_y, bar_w * 0.62, thick, c);
        ui.add_all(p.canvas, &[track, done]);
    }
}

// ---------------------------------------------------------------- preview: server list

fn draw_lists(ui: &mut Ui, p: &P) {
    let l = store::section(&p.env, "lists");
    let mode = store::text(&l, "background", "velo");
    let own = store::picture(&p.env, "lists");
    if let (true, Some(own)) = (mode == "image", own.as_deref()) {
        background(ui, p, Some(own), num(&l, "blur", 0), "image");
    } else {
        // "velo" is the title screen's scene, like in the game
        background(ui, p, None, 0, if mode == "game" { "vanilla" } else { "velo" });
        let r = rect(ui, 0.0, 0.0, GW, GH, black(0.35));
        ui.add(p.canvas, r);
    }
    let dim = num(&l, "dim", 0);
    if dim > 0 {
        let r = rect(ui, 0.0, 0.0, GW, GH, black((f64::from(dim) / 100.0).min(1.0)));
        ui.add(p.canvas, r);
    }
    let accent = chosen_color(&l, "accent", web("#E5484D"));
    let style = store::text(&l, "cards", "glass");
    let clear = f64::from(num(&l, "clear", 0)) / 100.0;
    let arc = f64::from(num(&l, "radius", 9)) * 2.2;
    let head = "Play Multiplayer";
    let title_x = (GW - measure(head, &font_named("Inter", 13.0))) / 2.0;
    let title = text(ui, head, font_named("Inter", 13.0), web("#EDE6E6"), title_x, 30.0);
    ui.add(p.canvas, title);
    let cw = (GW - 60.0).min(470.0);
    let cx = (GW - cw) / 2.0;
    let mut y = 52.0;
    // (name, server text, players, partner); a name alone is a heading
    let rows: [(&str, Option<(&str, &str, bool)>); 6] = [
        ("DISCOVER", None),
        ("LuckySMP", Some(("Lucky Block Survival SMP", "67/5000", true))),
        ("FAVOURITES", None),
        ("My SMP", Some(("A Minecraft Server", "4/20", false))),
        ("ALL SERVERS", None),
        ("Hypixel", Some(("Hypixel Network", "38211/200000", false))),
    ];
    for (name, entry) in rows {
        let Some((motd, players, partner)) = entry else {
            let h = text(ui, name, font_named("Inter", 9.0), web("#B3A8A9"), cx + 4.0, y + 13.0);
            let line = rect(ui, cx + 90.0, y + 9.0, cw - 90.0, 0.8, white(0.1));
            ui.add_all(p.canvas, &[h, line]);
            y += 22.0;
            continue;
        };
        let h = 46.0;
        let a = (1.0 - clear).clamp(0.0, 1.0);
        let card = match style.as_str() {
            "solid" => round(ui, cx, y, cw, h, arc, Rgba::web_a("#16161B", 0.96 * a), None),
            "outline" => round(ui, cx, y, cw, h, arc, Rgba::TRANSPARENT, Some(white(0.28))),
            "minimal" => round(ui, cx, y, cw, h, arc, black(0.25 * a), None),
            _ => round(ui, cx, y, cw, h, arc, Rgba::web_a("#141418", 0.65 * a), Some(white(0.16))),
        };
        ui.add(p.canvas, card);
        if partner {
            let stripe = rect(ui, cx + 1.0, y + 9.0, 2.0, h - 18.0, accent);
            let selected = round(ui, cx, y, cw, h, arc, Rgba::TRANSPARENT, Some(accent));
            ui.add_all(p.canvas, &[stripe, selected]);
        }
        let icon = round(ui, cx + 7.0, y + 7.0, 32.0, 32.0, 8.0, web("#2A2A33"), None);
        ui.add(p.canvas, icon);
        let name = text(ui, name, font_named("Inter", 10.5), web("#EDE6E6"), cx + 48.0, y + 18.0);
        let motd = text(ui, motd, font_named("Inter", 9.0), web("#8E8E96"), cx + 48.0, y + 33.0);
        let px = cx + cw - 24.0 - measure(players, &font_named("Inter", 9.0));
        let players = text(ui, players, font_named("Inter", 9.0), web("#8E8E96"), px, y + 18.0);
        ui.add_all(p.canvas, &[name, motd, players]);
        y += h + 6.0;
    }
}

// ---------------------------------------------------------------- preview helpers

fn panorama(p: &P) -> Option<Image> {
    if let Some(image) = p.pictures.borrow().get("$pano") {
        return Some(image.clone());
    }
    let image = Image::from_bytes(PANORAMA)?;
    p.pictures.borrow_mut().insert("$pano".into(), image.clone());
    Some(image)
}

/// A user's picture, fitted into 960 x 540 as Java loads it (a GIF keeps its frames).
fn own_picture(p: &P, file: &Path) -> Option<Image> {
    let changed = std::fs::metadata(file).and_then(|m| m.modified()).ok();
    let key = format!("{}{changed:?}", file.display());
    if let Some(image) = p.pictures.borrow().get(&key) {
        return Some(image.clone());
    }
    let bytes = std::fs::read(file).ok()?;
    let image = Image::from_bytes(&bytes)?;
    let image = if bytes.starts_with(b"GIF8") { image } else { res::scaled(&image, 960.0, 540.0) };
    p.pictures.borrow_mut().insert(key, image.clone());
    Some(image)
}

/// The background: your picture, or the Velo panorama (`blur` 0..100).
fn background(ui: &mut Ui, p: &P, file: Option<&Path>, blur: i32, mode: &str) {
    if mode == "vanilla" {
        // Minecraft's own panorama isn't shipped with the launcher: a calm stand-in
        let r = rect(ui, 0.0, 0.0, GW, GH, gradient(false, &[(0.0, web("#6F9BD1")), (1.0, web("#3E5A3A"))]));
        ui.add(p.canvas, r);
        return;
    }
    let image = match file {
        Some(file) => own_picture(p, file),
        None => panorama(p),
    };
    let view = cover(ui, image, 0.0, 0.0, GW, GH);
    if blur > 0 {
        ui.set_effect(view, Some(Effect::GaussianBlur { radius: (f64::from(blur) / 100.0 * 24.0).min(63.0) }));
    }
    ui.add(p.canvas, view);
}

fn cover(ui: &mut Ui, image: Option<Image>, x: f64, y: f64, w: f64, h: f64) -> NodeId {
    let (iw, ih) = image.as_ref().map_or((1.0, 1.0), |i| (i.width().max(1.0), i.height().max(1.0)));
    let s = (w / iw).max(h / ih);
    let (vw, vh) = (w / s, h / s);
    let view = ui.image_view(image);
    ui.set_viewport(view, Some(Bounds::new((iw - vw) / 2.0, (ih - vh) / 2.0, vw, vh)));
    ui.set_fit_width(view, w);
    ui.set_fit_height(view, h);
    ui.set_layout_x(view, x);
    ui.set_layout_y(view, y);
    ui.set_smooth(view, true);
    view
}

/// Edge fades and the shade behind the menu (like the game).
fn shade(ui: &mut Ui, p: &P, vanilla: bool) {
    let top = rect(ui, 0.0, 0.0, GW, 48.0, gradient(false, &[(0.0, black(0.33)), (1.0, Rgba::TRANSPARENT)]));
    let bottom = rect(ui, 0.0, GH - 120.0, GW, 120.0, gradient(false, &[(0.0, Rgba::TRANSPARENT), (1.0, black(0.67))]));
    ui.add_all(p.canvas, &[top, bottom]);
    if vanilla {
        return;
    }
    let dark = Rgba::web_a("#0C0909", f64::from(0xD8) / 255.0);
    let none = Rgba::web_a("#0C0909", 0.0);
    let soft = fade(dark, 0.8);
    let middle = rect(ui, 0.0, 0.0, GW, GH, gradient(true, &[(0.16, none), (0.32, soft), (0.68, soft), (0.84, none)]));
    ui.add(p.canvas, middle);
}
