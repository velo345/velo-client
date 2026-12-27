//! `ui/NameStyleEditor`: Locker > Name Style (Velo+) - presets, effect, colours, speed, spread, font, icon, letter
//! style and where it shows, with live previews. Every change is written to the file the game watches. Without Velo+
//! you can try it, but it stays off.

use super::{effects, name_preview, view};
use crate::app::app;
use crate::screens::{kit, velo_color_picker};
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::files::java_fixed;
use velo_core::data::name_style_setting;
use velo_core::shared::name_style::{self, Effect, NameStyle};
use velo_ui::prelude::*;
use velo_ui::value::Paint;

thread_local! {
    static STYLE: RefCell<Option<NameStyle>> = const { RefCell::new(None) };
    static ENABLED: Cell<bool> = const { Cell::new(false) };
    static PLUS: Cell<Option<bool>> = const { Cell::new(None) };
    static NOTE: Cell<Option<NodeId>> = const { Cell::new(None) };
    /// The tag over the figure, its badge, the name and the look it was laid out for.
    static HEAD: RefCell<Option<(NodeId, NodeId, String, (i32, i32, bool))>> = const { RefCell::new(None) };
    /// The previews beside the figure, the name in them, and the shape they were laid out for.
    static LINES: RefCell<Option<(NodeId, String, (i32, i32, bool))>> = const { RefCell::new(None) };
    static SELECTED_COLOR: Cell<usize> = const { Cell::new(0) };
}

/// Rereads the file next time (a loadout just changed it).
pub fn forget() {
    STYLE.with(|s| *s.borrow_mut() = None);
}

fn load() {
    let missing = STYLE.with(|s| s.borrow().is_none());
    if missing {
        let env = app().env.clone();
        STYLE.with(|s| *s.borrow_mut() = Some(name_style_setting::style(&env)));
        ENABLED.with(|e| e.set(name_style_setting::enabled(&env)));
    }
}

fn style() -> NameStyle {
    load();
    STYLE.with(|s| s.borrow().clone()).unwrap_or_default()
}

fn plus() -> bool {
    PLUS.with(Cell::get) == Some(true) || app().net.store.is_plus_cached()
}

type Refresh = Rc<dyn Fn(&mut Ui)>;

/// Saves and redraws the panel (the previews follow on their own every frame).
fn commit(ui: &mut Ui, changed: NameStyle, refresh: Option<&Refresh>) {
    let enabled = ENABLED.with(Cell::get);
    name_style_setting::save(&app().env, &changed, enabled && plus());
    STYLE.with(|s| *s.borrow_mut() = Some(changed));
    // the look you're wearing keeps its own name style, like its colours
    view::sync_active_loadout();
    if let Some(refresh) = refresh {
        refresh(ui);
    }
}

fn live() -> name_preview::StyleSource {
    Rc::new(|| Some(style()))
}

fn player_name(name: Option<&str>) -> String {
    name.filter(|n| !n.trim().is_empty()).unwrap_or("Steve").to_string()
}

fn small(ui: &mut Ui, text: &str) -> NodeId {
    let label = ui.label(text);
    ui.set_style(label, "-fx-text-fill: -velo-text-3; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-font-size: 10px;");
    label
}

fn mc_label(ui: &mut Ui, text: &str, color: &str) -> NodeId {
    let label = ui.label(text);
    ui.set_style(label, &format!("-fx-text-fill: {color}; -fx-font-family: 'Geist Mono'; -fx-font-size: 13px;"));
    label
}

fn chat_line(ui: &mut Ui, before: &str, name: Option<&str>, after: Option<&str>) -> NodeId {
    let line = ui.hbox(0.0, &[]);
    ui.set_alignment(line, Pos::CenterLeft);
    if !before.is_empty() {
        let l = mc_label(ui, before, "#FFFFFF");
        ui.add(line, l);
    }
    if let Some(name) = name {
        // 2 px before the letters, and room for the glow after them that takes no place in the line
        let w = name_preview::drawn_width(name, &style(), 15.0) + 8.0;
        let preview = name_preview::create(ui, name, live(), 15.0, w, false);
        ui.set_margin(preview, (0.0, -5.0, 0.0, 0.0));
        ui.add(line, preview);
    }
    if let Some(after) = after.filter(|a| !a.is_empty()) {
        let l = mc_label(ui, after, if before.is_empty() { "#FFFF55" } else { "#FFFFFF" });
        ui.add(line, l);
    }
    line
}

fn note_text() -> &'static str {
    if !plus() {
        "Name Styles are part of Velo+. Try anything here - it switches on once you're a member."
    } else if ENABLED.with(Cell::get) {
        "On. Every Velo player sees your name like this - changes reach your running game right away."
    } else {
        "Off. Switch it on at the top of the editor."
    }
}

// ---- middle: the live previews ----

/// How the name reads in chat and in the tab list, and whether it is on.
fn previews(ui: &mut Ui, name: &str) -> [NodeId; 3] {
    let lines = [
        chat_line(ui, "<", Some(name), Some("> gg, that was close")),
        chat_line(ui, "<Steve> clean", None, None),
        chat_line(ui, "<Alex> nice name, ", Some(name), Some("")),
        chat_line(ui, "", Some(name), Some(" joined the game")),
    ];
    let chat = ui.vbox(4.0, &lines);
    ui.set_padding(chat, (10.0, 12.0, 10.0, 12.0));
    ui.set_style(chat, "-fx-background-color: rgba(0,0,0,0.45); -fx-background-radius: 8;");
    let chat_title = small(ui, "CHAT");
    let chat_block = ui.vbox(8.0, &[chat_title, chat]);

    let square = ui.region();
    widgets::fixed(ui, square, 16.0, 16.0);
    ui.set_style(square, "-fx-background-color: #6B4A35; -fx-background-radius: 2;");
    let grow = widgets::hspacer(ui);
    let ping = ui.label("\u{2582}\u{2584}\u{2586}\u{2588}");
    ui.set_style(ping, "-fx-text-fill: #3DDC97; -fx-font-size: 11px;");
    let preview = name_preview::create(ui, name, live(), 15.0, 200.0, false);
    let tab = ui.hbox(8.0, &[square, preview, grow, ping]);
    ui.set_alignment(tab, Pos::CenterLeft);
    ui.set_padding(tab, (5.0, 10.0, 5.0, 8.0));
    ui.set_style(tab, "-fx-background-color: rgba(0,0,0,0.38); -fx-background-radius: 6;");
    let tab_title = small(ui, "TAB LIST");
    let tab_block = ui.vbox(8.0, &[tab_title, tab]);

    let note = widgets::label(ui, note_text(), &["t-muted"]);
    ui.set_wrap_text(note, true);
    ui.set_min_height(note, USE_PREF_SIZE);
    ui.set_wrap_text(note, true);
    NOTE.with(|n| n.set(Some(note)));
    [chat_block, tab_block, note]
}

/// What the width of the name depends on.
fn shape() -> (i32, i32, bool) {
    let s = style();
    (s.font, s.icon, s.bold)
}

/// Another font or icon makes the name wider or narrower: the words after it move along.
fn refit_lines(ui: &mut Ui) {
    if let Some((tag, badge, name, before)) = HEAD.with(|h| h.borrow().clone()) {
        if before != shape() && ui.exists(tag) {
            let text = head_name(ui, &name);
            for old in ui.children(tag).into_iter().filter(|c| *c != badge) {
                ui.remove(tag, old);
                ui.dispose(old);
            }
            ui.add(tag, text);
            HEAD.with(|h| *h.borrow_mut() = Some((tag, badge, name, shape())));
        }
    }
    let Some((lines, name, before)) = LINES.with(|l| l.borrow().clone()) else { return };
    let now = shape();
    if before != now && ui.exists(lines) {
        let blocks = previews(ui, &name);
        ui.rebuild(lines, &blocks);
        LINES.with(|l| *l.borrow_mut() = Some((lines, name, now)));
    }
}

/// The previews on their own, for the panel beside the figure.
pub fn lines(ui: &mut Ui, name: Option<&str>) -> NodeId {
    load();
    let name = player_name(name);
    let blocks = previews(ui, &name);
    let lines = ui.vbox(14.0, &blocks);
    LINES.with(|l| *l.borrow_mut() = Some((lines, name, shape())));
    lines
}

/// The name as it floats over your head, in the style being edited.
pub fn head_tag(ui: &mut Ui, name: Option<&str>) -> NodeId {
    load();
    let name = player_name(name);
    let text = head_name(ui, &name);
    let badge = widgets::badges_image(ui, &widgets::worn_badges(plus()), 18.0);
    let tag = ui.hbox(7.0, &[badge, text]);
    ui.set_alignment(tag, Pos::Center);
    ui.set_padding(tag, (4.0, 12.0, 4.0, 8.0));
    ui.add_class(tag, "name-tag");
    ui.set_max_size(tag, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_mouse_transparent(tag, true);
    HEAD.with(|h| *h.borrow_mut() = Some((tag, badge, name, shape())));
    tag
}

fn head_name(ui: &mut Ui, name: &str) -> NodeId {
    let w = (name_preview::drawn_width(name, &style(), 19.0) + 6.0).min(320.0);
    name_preview::create(ui, name, live(), 19.0, w, false)
}

pub fn stage(ui: &mut Ui, name: Option<&str>) -> NodeId {
    load();
    let name = player_name(name);
    let head = small(ui, "LIVE PREVIEW");
    let tag = name_preview::create(ui, &name, live(), 34.0, 300.0, false);
    let tag_box = ui.stack(&[tag]);
    ui.set_padding(tag_box, (6.0, 14.0, 6.0, 14.0));
    ui.set_max_width(tag_box, USE_PREF_SIZE);
    ui.set_style(tag_box, "-fx-background-color: rgba(0,0,0,0.42); -fx-background-radius: 8;");
    let above = small(ui, "ABOVE YOUR HEAD");
    let tag_block = ui.vbox(8.0, &[tag_box, above]);
    ui.set_alignment(tag_block, Pos::Center);

    let [chat_block, tab_block, note] = previews(ui, &name);

    let column = ui.vbox(26.0, &[head, tag_block, chat_block, tab_block, note]);
    ui.set_padding(column, (28.0, 26.0, 28.0, 26.0));
    ui.set_max_width(column, 380.0);
    let stage = ui.stack(&[column]);
    ui.set_child_alignment(column, Pos::TopCenter);
    ui.set_min_width(stage, 320.0);
    ui.set_style(
        stage,
        "-fx-background-color: rgba(255,255,255,0.035); -fx-border-color: transparent -velo-hairline transparent -velo-hairline; -fx-border-width: 0 1 0 1;",
    );
    stage
}

fn update_note(ui: &mut Ui) {
    if let Some(note) = NOTE.with(Cell::get).filter(|n| ui.exists(*n)) {
        ui.set_text(note, note_text());
    }
}

// ---- right: the editor ----

pub fn panel(ui: &mut Ui, name: Option<&str>) -> NodeId {
    load();
    let name = player_name(name);
    let body = ui.vbox(18.0, &[]);
    let redraw: Rc<RefCell<Option<Refresh>>> = Rc::default();
    let slot = redraw.clone();
    let draw: Refresh = Rc::new(move |ui: &mut Ui| {
        if !ui.exists(body) {
            return;
        }
        let Some(again) = slot.borrow().clone() else { return };
        let nodes = sections(ui, &name, &again);
        ui.rebuild(body, &nodes);
        refit_lines(ui);
        update_note(ui);
    });
    *redraw.borrow_mut() = Some(draw.clone());
    draw(ui);
    if PLUS.with(Cell::get).is_none() {
        let store = app().net.store.clone();
        let again = draw.clone();
        widgets::background(
            ui,
            move || store.plus_status().ok().and_then(|v| v.get("plus").and_then(serde_json::Value::as_bool)).unwrap_or(false),
            move |ui, result| {
                PLUS.with(|p| p.set(Some(result)));
                if !result && ENABLED.with(Cell::get) {
                    // not (or no longer) a member: keep the style, but it isn't shown
                    name_style_setting::save(&app().env, &style(), false);
                }
                again(ui);
            },
        );
    }
    let scroll = kit::page_scroll(ui, body);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    let heading = widgets::label(ui, "Name Style", &["t-title-sm"]);
    let tag = ui.label("VELO+");
    ui.set_style(tag, "-fx-background-color: #ff2d3c; -fx-background-radius: 6; -fx-padding: 1 6 1 6; -fx-font-size: 10px; -fx-font-weight: 900; -fx-text-fill: white;");
    let head = ui.hbox(8.0, &[heading, tag]);
    ui.set_alignment(head, Pos::CenterLeft);
    let panel = ui.vbox(14.0, &[head, scroll]);
    ui.set_min_width(panel, 380.0);
    ui.set_pref_width(panel, 540.0);
    ui.set_max_width(panel, 580.0);
    ui.set_padding(panel, (0.0, 0.0, 0.0, 24.0));
    panel
}

fn section(ui: &mut Ui, title: &str, content: NodeId) -> NodeId {
    let head = small(ui, &title.to_uppercase());
    ui.vbox(10.0, &[head, content])
}

fn sections(ui: &mut Ui, name: &str, redraw: &Refresh) -> Vec<NodeId> {
    let current = style();
    let mut out = vec![header_card(ui, redraw)];
    let presets = presets(ui, name, redraw);
    out.push(section(ui, "Presets", presets));
    let blurb = widgets::label(ui, current.effect.blurb(), &["t-muted"]);
    let effects = effects_grid(ui, redraw);
    let effect_box = ui.vbox(10.0, &[effects, blurb]);
    out.push(section(ui, "Effect", effect_box));
    let colours = colors(ui, redraw);
    out.push(section(ui, "Colours", colours));
    let motion = motion(ui, redraw);
    out.push(section(ui, "Motion", motion));
    let fonts = fonts(ui, name, redraw);
    out.push(section(ui, "Font", fonts));
    let icons = icons_grid(ui, redraw);
    out.push(section(ui, "Icon", icons));
    let r = redraw.clone();
    let letters = chips(ui, &["Bold", "Italic", "Underline", "Glow"], &[current.bold, current.italic, current.underline, current.glow], move |ui, i| {
        let mut s = style();
        match i {
            0 => s.bold = !s.bold,
            1 => s.italic = !s.italic,
            2 => s.underline = !s.underline,
            _ => s.glow = !s.glow,
        }
        commit(ui, s, Some(&r));
    });
    out.push(section(ui, "Letters", letters));
    let r = redraw.clone();
    let places = chips(ui, &["Chat", "Tab list", "Above your head"], &[current.chat, current.tab, current.name_tag], move |ui, i| {
        let mut s = style();
        match i {
            0 => s.chat = !s.chat,
            1 => s.tab = !s.tab,
            _ => s.name_tag = !s.name_tag,
        }
        commit(ui, s, Some(&r));
    });
    out.push(section(ui, "Show it in", places));
    let reset = widgets::button(ui, "Reset to default", &["ghost-button"]);
    let r = redraw.clone();
    ui.on_action(reset, move |ui, _| commit(ui, NameStyle::default(), Some(&r)));
    out.push(reset);
    let hint = widgets::label(ui, "What you see of other players' name styles is set in game: Velo Network settings.", &["t-muted"]);
    ui.set_wrap_text(hint, true);
    out.push(hint);
    out
}

fn header_card(ui: &mut Ui, redraw: &Refresh) -> NodeId {
    let current = style();
    let title = widgets::label(ui, "Show my name style", &["t-strong"]);
    let words = if plus() {
        format!("{} \u{b7} {}", current.effect.label(), name_style::FONTS[current.font.max(0) as usize].0)
    } else {
        "Part of Velo+ - subscribe in the Store".into()
    };
    let sub = widgets::label(ui, &words, &["t-muted"]);
    let text = ui.vbox(2.0, &[title, sub]);
    ui.set_hgrow(text, Priority::Always);
    let action = if plus() {
        let enabled = ENABLED.with(Cell::get);
        let toggle = ui.button(if enabled { "On" } else { "Off" });
        ui.add_class(toggle, if enabled { "primary-button" } else { "ghost-button" });
        ui.set_min_width(toggle, 70.0);
        let r = redraw.clone();
        ui.on_action(toggle, move |ui, _| {
            ENABLED.with(|e| e.set(!e.get()));
            commit(ui, style(), Some(&r));
        });
        toggle
    } else {
        let locked = ui.label("Velo+ only");
        ui.set_style(locked, "-fx-text-fill: #ff7a7e; -fx-font-weight: bold;");
        locked
    };
    let card = ui.hbox(12.0, &[text, action]);
    ui.set_alignment(card, Pos::CenterLeft);
    ui.add_class(card, "card");
    ui.set_padding(card, 14.0);
    card
}

fn tile(ui: &mut Ui, preview: NodeId, caption: Option<&str>, selected: bool, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let tile = ui.vbox(4.0, &[preview]);
    if let Some(caption) = caption {
        let c = small(ui, &caption.to_uppercase());
        ui.add(tile, c);
    }
    ui.set_padding(tile, (8.0, 10.0, 8.0, 10.0));
    ui.set_pref_width(tile, 183.0);
    let tone = if selected {
        "-fx-background-color: -velo-accent-soft; -fx-border-color: -velo-accent;"
    } else {
        "-fx-background-color: -velo-surface-2; -fx-border-color: -velo-hairline;"
    };
    ui.set_style(tile, &format!("-fx-background-radius: 10; -fx-border-radius: 10; -fx-cursor: hand; {tone}"));
    ui.on_mouse_clicked(tile, move |ui, _| on_click(ui));
    tile
}

fn presets(ui: &mut Ui, name: &str, redraw: &Refresh) -> NodeId {
    let grid = ui.flow(8.0, 8.0, &[]);
    let current = style();
    for (label, preset) in name_style::presets() {
        let mut look = preset.clone();
        look.chat = current.chat;
        look.tab = current.tab;
        look.name_tag = current.name_tag;
        let p = preset.clone();
        let preview = name_preview::create(ui, name, Rc::new(move || Some(p.clone())), 15.0, 140.0, true);
        let selected = look == current;
        let r = redraw.clone();
        let t = tile(ui, preview, Some(label), selected, move |ui| commit(ui, look.clone(), Some(&r)));
        ui.add(grid, t);
    }
    grid
}

fn effects_grid(ui: &mut Ui, redraw: &Refresh) -> NodeId {
    let grid = ui.flow(8.0, 8.0, &[]);
    let current = style();
    for effect in Effect::ALL {
        let mut look = current.clone();
        look.effect = effect;
        look.icon = 0;
        look.bold = true;
        look.italic = false;
        look.underline = false;
        let preview = name_preview::create(ui, effect.label(), Rc::new(move || Some(look.clone())), 14.0, 140.0, false);
        let r = redraw.clone();
        let t = tile(ui, preview, None, current.effect == effect, move |ui| {
            let mut s = style();
            s.effect = effect;
            commit(ui, s, Some(&r));
        });
        ui.add(grid, t);
    }
    grid
}

const PALETTE: [i32; 18] = [
    0xFF2D3C, 0xFF7A00, 0xFFC93C, 0xFFF06B, 0x7CFF00, 0x3DDC97, 0x00E5FF, 0x2DD4BF, 0x5AA9FF, 0x3B4CFF, 0x7B2FF7, 0xB46CFF, 0xFF4FD8,
    0xFFB7C5, 0xFFFFFF, 0xA9A9B3, 0x55555F, 0x111111,
];

fn fx(rgb: i32) -> Rgba {
    Rgba::rgb((rgb >> 16) as u8, (rgb >> 8) as u8, rgb as u8)
}

fn rgb_of(c: Rgba) -> i32 {
    let [r, g, b, _] = c.bytes();
    i32::from(r) << 16 | i32::from(g) << 8 | i32::from(b)
}

/// Round swatches (click to edit, right-click to remove, + to add), an inline colour square + hue bar, quick colours.
fn colors(ui: &mut Ui, redraw: &Refresh) -> NodeId {
    let current = style();
    let colors = current.colors.clone();
    let selected = SELECTED_COLOR.with(Cell::get).min(colors.len().saturating_sub(1));
    SELECTED_COLOR.with(|s| s.set(selected));
    let row = ui.hbox(10.0, &[]);
    ui.set_alignment(row, Pos::CenterLeft);
    let mut swatches = Vec::new();
    for (i, color) in colors.iter().enumerate() {
        let swatch = ui.circle(15.0);
        ui.set_shape_fill(swatch, Some(Paint::Color(fx(*color))));
        let ring = if i == selected { Rgba::WHITE } else { Rgba::rgba(255, 255, 255, 0.15) };
        ui.set_stroke(swatch, Some(Paint::Color(ring)));
        ui.set_stroke_width(swatch, if i == selected { 3.0 } else { 1.0 });
        ui.set_style(swatch, "-fx-cursor: hand;");
        let r = redraw.clone();
        ui.on_mouse_clicked(swatch, move |ui, e| {
            let mut s = style();
            if e.button == MouseButton::Secondary && s.colors.len() > 1 {
                s.colors.remove(i);
                SELECTED_COLOR.with(|c| c.set(c.get().min(s.colors.len() - 1)));
                commit(ui, s, Some(&r));
            } else {
                SELECTED_COLOR.with(|c| c.set(i));
                r(ui);
            }
        });
        swatches.push(swatch);
        ui.add(row, swatch);
    }
    if colors.len() < name_style::MAX_COLORS {
        let add = widgets::button(ui, "+", &["ghost-button"]);
        ui.set_style(add, "-fx-background-radius: 16; -fx-border-radius: 16; -fx-min-width: 32px; -fx-min-height: 32px; -fx-padding: 0;");
        let r = redraw.clone();
        ui.on_action(add, move |ui, _| {
            let mut s = style();
            let last = s.colors.last().copied().unwrap_or(0xFFFFFF);
            s.colors.push(effects::mix(last, 0xFFFFFF, 0.5));
            SELECTED_COLOR.with(|c| c.set(s.colors.len() - 1));
            commit(ui, s, Some(&r));
        });
        ui.add(row, add);
    }
    let grow = widgets::hspacer(ui);
    let start = colors.get(selected).copied().unwrap_or(0xFFFFFF);
    let hex = ui.text_field(&format!("#{start:06X}"));
    ui.set_pref_column_count(hex, 7);
    ui.set_style(hex, "-fx-font-family: 'Geist Mono';");
    ui.add_all(row, &[grow, hex]);

    // the square: saturation left-right, brightness top-bottom, in the selected colour's hue
    let (h, s, v) = velo_color_picker::to_hsb(fx(start));
    let hsv = Rc::new(Cell::new((h / 360.0, s, v)));
    let square = ui.region();
    ui.set_pref_height(square, 120.0);
    ui.set_min_height(square, 120.0);
    let shade = ui.region();
    ui.set_style(shade, "-fx-background-color: linear-gradient(to bottom, transparent, black); -fx-background-radius: 8;");
    ui.set_mouse_transparent(shade, true);
    let knob = ui.circle(7.0);
    ui.set_shape_fill(knob, Some(Paint::Color(fx(start))));
    ui.set_stroke(knob, Some(Paint::Color(Rgba::WHITE)));
    ui.set_stroke_width(knob, 2.5);
    ui.set_mouse_transparent(knob, true);
    ui.set_managed(knob, false);
    let square_box = ui.pane(&[square, shade, knob]);
    let hue = ui.region();
    ui.set_pref_height(hue, 12.0);
    ui.set_min_height(hue, 12.0);
    ui.set_style(
        hue,
        "-fx-background-radius: 6; -fx-cursor: hand; -fx-background-color: linear-gradient(to right, #ff0000, #ffff00, #00ff00, #00ffff, #0000ff, #ff00ff, #ff0000);",
    );
    let hue_knob = ui.region();
    ui.set_pref_size(hue_knob, 6.0, 18.0);
    ui.set_style(hue_knob, "-fx-background-color: white; -fx-background-radius: 3; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.6), 4, 0, 0, 1);");
    ui.set_mouse_transparent(hue_knob, true);
    ui.set_managed(hue_knob, false);
    let hue_box = ui.pane(&[hue, hue_knob]);
    let place: Rc<dyn Fn(&mut Ui)> = {
        let hsv = hsv.clone();
        Rc::new(move |ui: &mut Ui| {
            let (h, s, v) = hsv.get();
            let pure = velo_color_picker::hex_of(Rgba::hsb(h * 360.0, 1.0, 1.0, 1.0));
            ui.set_style(
                square,
                &format!("-fx-background-radius: 8; -fx-cursor: crosshair; -fx-background-color: linear-gradient(to right, white, {pure});"),
            );
            let w = ui.width(square_box);
            let hh = ui.height(square);
            ui.edit_geometry(knob, |g| {
                if let Geometry::Circle { cx, cy, .. } = g {
                    *cx = s * w;
                    *cy = (1.0 - v) * hh;
                }
            });
            let hw = ui.width(hue_box);
            // only moved, as in Java: an unmanaged region never gets a size there, so the knob stays invisible
            ui.relocate(hue_knob, h * hw - 3.0, -3.0);
        })
    };
    let p = place.clone();
    ui.listen(square_box, Prop::Width, move |ui, b| {
        let w = ui.width(b);
        ui.set_pref_width(square, w);
        ui.set_pref_width(shade, w);
        p(ui);
    });
    ui.listen(square, Prop::Height, move |ui, s| {
        let h = ui.height(s);
        ui.set_pref_height(shade, h);
    });
    ui.listen(hue_box, Prop::Width, move |ui, b| {
        let w = ui.width(b);
        ui.set_pref_width(hue, w);
    });
    let apply: Rc<dyn Fn(&mut Ui)> = {
        let (hsv, place, swatches) = (hsv.clone(), place.clone(), swatches.clone());
        Rc::new(move |ui: &mut Ui| {
            let (h, s, v) = hsv.get();
            let c = Rgba::hsb(h * 360.0, s, v, 1.0);
            ui.set_shape_fill(knob, Some(Paint::Color(c)));
            let selected = SELECTED_COLOR.with(Cell::get);
            if let Some(swatch) = swatches.get(selected) {
                ui.set_shape_fill(*swatch, Some(Paint::Color(c)));
            }
            ui.set_text(hex, &velo_color_picker::hex_of(c));
            place(ui);
            let mut look = style();
            if let Some(slot) = look.colors.get_mut(selected) {
                *slot = rgb_of(c);
            }
            commit(ui, look, None);
        })
    };
    let (a, h2) = (apply.clone(), hsv.clone());
    let on_square = Rc::new(move |ui: &mut Ui, e: &Event| {
        let (h, _, _) = h2.get();
        let s = (e.x / ui.width(square).max(1.0)).clamp(0.0, 1.0);
        let v = (1.0 - e.y / ui.height(square).max(1.0)).clamp(0.0, 1.0);
        h2.set((h, s, v));
        a(ui);
    });
    let f = on_square.clone();
    ui.on_mouse_pressed(square, move |ui, e| f(ui, e));
    ui.on_mouse_dragged(square, move |ui, e| on_square(ui, e));
    let (a, h2) = (apply.clone(), hsv.clone());
    let on_hue = Rc::new(move |ui: &mut Ui, e: &Event| {
        let (_, mut s, mut v) = h2.get();
        let h = (e.x / ui.width(hue).max(1.0)).clamp(0.0, 0.999);
        if s < 0.05 {
            s = 1.0;
        }
        if v < 0.05 {
            v = 1.0;
        }
        h2.set((h, s, v));
        a(ui);
    });
    let f = on_hue.clone();
    ui.on_mouse_pressed(hue, move |ui, e| f(ui, e));
    ui.on_mouse_dragged(hue, move |ui, e| on_hue(ui, e));
    let (a, h2) = (apply.clone(), hsv.clone());
    ui.on_action(hex, move |ui, _| {
        let text = ui.get_text(hex).trim().to_string();
        match Rgba::hex(&text) {
            Some(c) => {
                let (h, s, v) = velo_color_picker::to_hsb(c);
                h2.set((h / 360.0, s, v));
                a(ui);
            }
            None => {
                let look = style();
                let kept = look.colors.get(SELECTED_COLOR.with(Cell::get)).copied().unwrap_or(0xFFFFFF);
                ui.set_text(hex, &format!("#{kept:06X}"));
            }
        }
    });
    let p = place.clone();
    ui.run_later(move |ui| {
        if ui.exists(square_box) {
            p(ui);
        }
    });

    let palette = ui.flow(8.0, 8.0, &[]);
    for color in PALETTE {
        let dot = ui.circle(10.0);
        ui.set_shape_fill(dot, Some(Paint::Color(fx(color))));
        ui.set_stroke(dot, Some(Paint::Color(Rgba::rgba(255, 255, 255, 0.12))));
        ui.set_style(dot, "-fx-cursor: hand;");
        let (a, h2) = (apply.clone(), hsv.clone());
        ui.on_mouse_clicked(dot, move |ui, _| {
            let (h, s, v) = velo_color_picker::to_hsb(fx(color));
            h2.set((h / 360.0, s, v));
            a(ui);
        });
        ui.add(palette, dot);
    }
    let words = if current.effect.uses_colors() {
        "Click a colour to edit it, right-click to remove it.".to_string()
    } else {
        format!("{} makes its own colours - these are used by the other effects.", current.effect.label())
    };
    let hint = widgets::label(ui, &words, &["t-muted"]);
    ui.set_wrap_text(hint, true);
    ui.vbox(12.0, &[row, square_box, hue_box, palette, hint])
}

fn spread_name(spread: i32) -> &'static str {
    match spread {
        5 => "Normal",
        s if s < 5 => "Tight",
        _ => "Wide",
    }
}

fn slider_row(ui: &mut Ui, name: &str, slider: NodeId, value: NodeId) -> NodeId {
    let label = widgets::label(ui, name, &["t-strong"]);
    ui.set_min_width(label, 70.0);
    ui.set_hgrow(slider, Priority::Always);
    ui.set_min_width(value, 64.0);
    let row = ui.hbox(12.0, &[label, slider, value]);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

fn motion(ui: &mut Ui, redraw: &Refresh) -> NodeId {
    let current = style();
    let speed = ui.slider(f64::from(name_style::MIN_SPEED), f64::from(name_style::MAX_SPEED), f64::from(current.speed));
    ui.set_disable(speed, !current.effect.animated());
    let speed_value = widgets::label(ui, &format!("{}x", java_fixed(f64::from(current.speed) / 10.0, 1)), &["t-muted"]);
    ui.listen(speed, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s).round() as i32;
        ui.set_text(speed_value, &format!("{}x", java_fixed(f64::from(v) / 10.0, 1)));
        let mut look = style();
        if v != look.speed {
            look.speed = v;
            commit(ui, look, None);
        }
    });
    let spread = ui.slider(1.0, 9.0, f64::from(current.spread));
    ui.set_disable(spread, !current.effect.uses_spread());
    let spread_value = widgets::label(ui, spread_name(current.spread), &["t-muted"]);
    ui.listen(spread, Prop::Value, move |ui, s| {
        let raw = ui.slider_value(s);
        let v = raw.round() as i32;
        if raw != raw.round() {
            // snapToTicks
            ui.set_slider_value(s, raw.round());
        }
        ui.set_text(spread_value, spread_name(v));
        let mut look = style();
        if v != look.spread {
            look.spread = v;
            commit(ui, look, None);
        }
    });
    let speed_row = slider_row(ui, "Speed", speed, speed_value);
    let spread_row = slider_row(ui, "Spread", spread, spread_value);
    let r = redraw.clone();
    let reverse = chips(ui, &["Reverse direction"], &[current.reverse], move |ui, _| {
        let mut look = style();
        look.reverse = !look.reverse;
        commit(ui, look, Some(&r));
    });
    ui.vbox(10.0, &[speed_row, spread_row, reverse])
}

fn fonts(ui: &mut Ui, name: &str, redraw: &Refresh) -> NodeId {
    let grid = ui.flow(8.0, 8.0, &[]);
    let current = style();
    for (i, (label, _)) in name_style::FONTS.iter().enumerate() {
        let font = i as i32;
        let preview = name_preview::create(
            ui,
            name,
            Rc::new(move || {
                let mut s = style();
                s.font = font;
                s.icon = 0;
                Some(s)
            }),
            15.0,
            140.0,
            true,
        );
        let r = redraw.clone();
        let t = tile(ui, preview, Some(label), current.font == font, move |ui| {
            let mut s = style();
            s.font = font;
            commit(ui, s, Some(&r));
        });
        ui.add(grid, t);
    }
    grid
}

fn icons_grid(ui: &mut Ui, redraw: &Refresh) -> NodeId {
    let grid = ui.flow(6.0, 6.0, &[]);
    let current = style();
    let first = current.colors.first().copied().unwrap_or(0xFFFFFF);
    let color = format!("#{:06x}", first & 0xFF_FFFF);
    for (i, glyph) in name_style::ICONS.iter().enumerate() {
        let b = widgets::button(ui, if i == 0 { "\u{2013}" } else { glyph }, &["ghost-button"]);
        ui.set_min_size(b, 38.0, 38.0);
        let fill = if i == 0 { "-velo-text-3".to_string() } else { color.clone() };
        let ring = if current.icon == i as i32 { " -fx-border-color: -velo-accent; -fx-border-radius: 8; -fx-background-color: -velo-accent-soft;" } else { "" };
        ui.set_style(b, &format!("-fx-font-size: 16px; -fx-text-fill: {fill};{ring}"));
        let r = redraw.clone();
        ui.on_action(b, move |ui, _| {
            let mut s = style();
            s.icon = i as i32;
            commit(ui, s, Some(&r));
        });
        ui.add(grid, b);
    }
    grid
}

fn chips(ui: &mut Ui, labels: &[&str], on: &[bool], toggle: impl Fn(&mut Ui, usize) + 'static) -> NodeId {
    let row = ui.flow(8.0, 8.0, &[]);
    let toggle = Rc::new(toggle);
    for (i, label) in labels.iter().enumerate() {
        let selected = on.get(i).copied().unwrap_or(false);
        let chip = ui.button(&format!("{}{label}", if selected { "\u{25cf} " } else { "\u{25cb} " }));
        ui.set_classes(chip, &["button", "segmented-button"]);
        if selected {
            ui.add_class(chip, "segmented-button-active");
        }
        ui.set_style(chip, "-fx-padding: 7 14 7 12;");
        let t = toggle.clone();
        ui.on_action(chip, move |ui, _| t(ui, i));
        ui.add(row, chip);
    }
    row
}
