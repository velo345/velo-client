//! `ui/ThemeEditorView` and `showThemeEditor`: your themes on the left, the controls in the middle, a miniature launcher
//! on the right.

use crate::screens::velo_color_picker;
use crate::shell::toasts;
use crate::{data, widgets};
use std::rc::Rc;
use velo_core::theme::{self, store, LauncherTheme};
use velo_ui::prelude::*;

const ACCENTS: [i32; 9] = [0xE0262E, 0xFF7A3D, 0xF7C04A, 0x22C17A, 0x2EC4B6, 0x4F7DFF, 0x8B6CFF, 0xF05AA8, 0xE6E6E6];

fn env() -> velo_core::env::EnvRef {
    crate::app::app().env.clone()
}

fn active() -> LauncherTheme {
    crate::app::app().theme()
}

fn set_active(ui: &mut Ui, t: LauncherTheme) {
    let app = crate::app::app();
    if let Err(e) = store::save(&app.env, &t) {
        velo_system::log::info(format!("Couldn't save the theme: {e}"));
    }
    app.set_theme(ui, t);
}

fn rebuild(ui: &mut Ui) {
    show(&crate::app::app(), ui);
}

/// `showThemeEditor`.
pub fn show(app: &Rc<crate::app::App>, ui: &mut Ui) {
    app.set_current_page(show);
    app.set_active_page(ui, "themes");
    let page = build(ui);
    app.set_content(ui, page);
}

pub fn build(ui: &mut Ui) -> NodeId {
    let list = theme_list(ui);
    let list = panel(ui, list, 250.0);
    let controls = controls(ui);
    let controls = panel(ui, controls, 400.0);
    let darkness = (data::settings(&env()).glass_darkness - 0.15) / 0.7;
    let preview = preview(ui, &active(), darkness);
    let preview = panel(ui, preview, -1.0);
    let body = ui.hbox(16.0, &[list, controls, preview]);
    ui.set_hgrow(preview, Priority::Always);
    ui.add_class(body, "page");
    body
}

/// One column in a glass card.
fn panel(ui: &mut Ui, content: NodeId, width: f64) -> NodeId {
    let card = ui.vbox(0.0, &[content]);
    ui.add_class(card, "glass-panel");
    ui.set_padding(card, 18.0);
    if width > 0.0 {
        ui.set_min_width(card, width);
        ui.set_pref_width(card, width);
        ui.set_max_width(card, width);
    }
    ui.set_vgrow(content, Priority::Always);
    card
}

fn caption(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["popover-section"])
}

fn free_name(base: &str) -> String {
    let env = env();
    let taken: std::collections::HashSet<String> = store::load_custom(&env).into_iter().map(|t| t.name).collect();
    let mut name = base.to_string();
    let mut n = 2;
    while taken.contains(&name) || store::is_built_in(&name) {
        name = format!("{base} {n}");
        n += 1;
    }
    name
}

fn create(ui: &mut Ui, name: &str, from: &LauncherTheme) -> Option<LauncherTheme> {
    match store::create_custom(&env(), name, from) {
        Ok(t) => t,
        Err(e) => {
            velo_system::log::info(format!("Couldn't save the theme: {e}"));
            let content = crate::app::app().content();
            toasts::show(ui, content, "warning", "#FF7A7E", &format!("Couldn't save the theme: {e}"));
            None
        }
    }
}

fn theme_list(ui: &mut Ui) -> NodeId {
    let title = widgets::label(ui, "Themes", &["page-title"]);
    let list = ui.vbox(2.0, &[title]);
    ui.set_margin(title, (0.0, 0.0, 12.0, 0.0));
    ui.set_min_width(list, 220.0);
    ui.set_pref_width(list, 230.0);
    let c = caption(ui, "BUILT-IN");
    ui.add(list, c);
    for t in theme::presets() {
        let row = theme_row(ui, t, false);
        ui.add(list, row);
    }
    let c = caption(ui, "YOURS");
    ui.add(list, c);
    let customs = store::load_custom(&env());
    if customs.is_empty() {
        let none = widgets::label(ui, "None yet - change anything to make one.", &["t-muted"]);
        ui.set_wrap_text(none, true);
        ui.set_padding(none, (2.0, 10.0, 6.0, 10.0));
        ui.add(list, none);
    }
    for t in customs {
        let row = theme_row(ui, t, true);
        ui.add(list, row);
    }
    let new = ui.button("New theme");
    let plus = icons::icon_width(ui, "plus", 14.0, Rgba::web("#A9A9B3"), 2.2);
    ui.set_graphic(new, Some(plus));
    ui.add_class(new, "dashed-tile");
    ui.set_max_width(new, MAX);
    ui.on_action(new, |ui, _| {
        if let Some(t) = create(ui, &free_name("My theme"), &active()) {
            set_active(ui, t);
        }
        rebuild(ui);
    });
    ui.set_margin(new, (8.0, 0.0, 0.0, 0.0));
    let grow = widgets::vspacer(ui);
    let import = ui.button("Import theme code");
    let glyph = icons::icon(ui, "download", 14.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(import, Some(glyph));
    ui.set_max_width(import, MAX);
    ui.on_action(import, move |ui, _| import_code(ui, import));
    ui.add_all(list, &[new, grow, import]);
    list
}

fn dot(ui: &mut Ui, argb: i32, size: f64) -> NodeId {
    let dot = ui.stack(&[]);
    ui.set_min_size(dot, size, size);
    ui.set_max_size(dot, size, size);
    ui.set_style(
        dot,
        &format!(
            "-fx-background-color: {}; -fx-background-radius: 99; -fx-border-color: rgba(255,255,255,0.18); -fx-border-radius: 99;",
            theme::to_css_rgba(argb | 0xFF00_0000u32 as i32)
        ),
    );
    dot
}

fn theme_row(ui: &mut Ui, t: LauncherTheme, custom: bool) -> NodeId {
    let on = t.name == active().name;
    let bg = dot(ui, t.background, 18.0);
    let accent = dot(ui, t.accent_start, 18.0);
    ui.set_translate_x(accent, -6.0);
    let palette = ui.hbox(0.0, &[bg, accent]);
    let name = widgets::label(ui, &t.name, &["t-strong"]);
    ui.set_style(name, &format!("-fx-font-family: '{}';", if on { "Geist SemiBold" } else { "Geist Medium" }));
    let spacer = widgets::hspacer(ui);
    let row = ui.hbox(8.0, &[palette, name, spacer]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "popover-row");
    if on {
        ui.add_class(row, "popover-row-active");
    }
    if custom {
        let delete = ui.button("");
        let trash = icons::icon(ui, "trash", 14.0, Rgba::web("#A9A9B3"));
        ui.set_graphic(delete, Some(trash));
        ui.add_classes(delete, &["icon-button", "icon-button-flat"]);
        ui.set_min_size(delete, 28.0, 28.0);
        ui.set_pref_size(delete, 28.0, 28.0);
        widgets::tooltip(ui, delete, "Delete theme");
        let removed = t.name.clone();
        ui.on_action(delete, move |ui, e| {
            e.consume();
            if let Err(err) = store::delete_custom(&env(), &removed) {
                velo_system::log::info(format!("Couldn't delete the theme: {err}"));
            }
            if on {
                set_active(ui, theme::velo_dark());
            }
            rebuild(ui);
        });
        ui.add(row, delete);
    }
    ui.on_mouse_clicked(row, move |ui, _| {
        set_active(ui, t.clone());
        rebuild(ui);
    });
    row
}

type Edit = Rc<dyn Fn(&mut LauncherTheme)>;

/// Applies an edit to the active theme, copying a built-in theme into an editable one first.
fn apply(ui: &mut Ui, edit: &Edit) {
    let mut current = active();
    if store::is_built_in(&current.name) {
        let name = free_name(&format!("{} (mine)", current.name));
        if let Some(t) = create(ui, &name, &current) {
            current = t;
        }
    }
    edit(&mut current);
    if let Err(e) = store::update_custom(&env(), &current) {
        velo_system::log::info(format!("Couldn't save the theme: {e}"));
    }
    set_active(ui, current);
}

fn labeled(ui: &mut Ui, label: &str, control: NodeId, value: Option<&str>) -> NodeId {
    let name = widgets::label(ui, label, &["popover-section"]);
    ui.set_padding(name, 0.0);
    let head = ui.hbox(0.0, &[name]);
    if let Some(value) = value {
        let spacer = widgets::hspacer(ui);
        let shown = widgets::label(ui, value, &["t-mono"]);
        ui.add_all(head, &[spacer, shown]);
    }
    ui.vbox(10.0, &[head, control])
}

fn darker(rgb: i32) -> i32 {
    let ch = |s: i32| (f64::from((rgb >> s) & 0xFF) * 0.86) as i32;
    (ch(16) << 16) | (ch(8) << 8) | ch(0)
}

fn with_alpha(rgb: i32) -> i32 {
    0xFF00_0000u32 as i32 | rgb
}

fn accent_edit(argb: i32) -> Edit {
    Rc::new(move |t| {
        t.accent_start = argb;
        t.accent_end = with_alpha(darker(argb & 0xFF_FFFF));
    })
}

fn swatch(ui: &mut Ui, rgb: i32, selected: bool, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let swatch = ui.stack(&[]);
    ui.set_min_size(swatch, 32.0, 32.0);
    ui.set_max_size(swatch, 32.0, 32.0);
    ui.set_style(
        swatch,
        &format!(
            "-fx-background-color: #{:06X}; -fx-background-radius: 99; -fx-cursor: hand; -fx-border-radius: 99;{}",
            rgb,
            if selected { " -fx-border-color: -velo-text; -fx-border-width: 2; -fx-border-insets: -4;" } else { " -fx-border-color: rgba(255,255,255,0.18);" }
        ),
    );
    ui.add_class(swatch, "motion-card");
    ui.on_mouse_clicked(swatch, move |ui, _| on_click(ui));
    swatch
}

fn picker(ui: &mut Ui, argb: i32, change: impl Fn(i32) -> Edit + 'static) -> NodeId {
    let node = velo_color_picker::build(ui, widgets::argb(with_alpha(argb)));
    ui.add_classes(node, &["button", "swatch-picker"]);
    ui.set_style(node, "-fx-color-label-visible: false;");
    // (the engine's picker has neither `-fx-color-label-visible` nor `-fx-width` on its swatch)
    ui.set_min_size(node, 0.0, 0.0);
    ui.set_max_size(node, USE_PREF_SIZE, USE_PREF_SIZE);
    if let Some(text) = ui.lookup(node, ".color-picker-label") {
        ui.set_text(text, "");
    }
    if let Some(rect) = ui.lookup(node, ".picker-color-rect") {
        ui.set_shape_size(rect, 40.0, 24.0);
    }
    widgets::tooltip(ui, node, "Any colour");
    velo_color_picker::set_on_commit(ui, node, move |ui, color| {
        let [r, g, b, _] = color.bytes();
        let value = with_alpha((i32::from(r) << 16) | (i32::from(g) << 8) | i32::from(b));
        apply(ui, &change(value));
        rebuild(ui);
    });
    node
}

fn controls(ui: &mut Ui) -> NodeId {
    let t = active();
    let built_in = store::is_built_in(&t.name);
    let boxed = ui.vbox(22.0, &[]);
    ui.set_pref_width(boxed, 380.0);
    ui.set_min_width(boxed, 340.0);
    ui.set_max_width(boxed, 400.0);
    let name_row = if built_in {
        let name = widgets::label(ui, &t.name, &["t-title-sm"]);
        let hint = widgets::label(ui, "Built-in. Change anything to get your own copy.", &["t-muted"]);
        ui.vbox(4.0, &[name, hint])
    } else {
        let name = ui.text_field(&t.name);
        let rename: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
            let wanted = ui.get_text(name).trim().to_string();
            let current = active();
            let env = env();
            if wanted.is_empty() || wanted == current.name || store::is_built_in(&wanted) || store::load_custom(&env).iter().any(|c| c.name == wanted) {
                ui.set_text(name, &current.name);
                return;
            }
            if let Err(e) = store::delete_custom(&env, &current.name) {
                velo_system::log::info(format!("Couldn't rename the theme: {e}"));
            }
            if let Some(t) = create(ui, &wanted, &current) {
                set_active(ui, t);
            }
            rebuild(ui);
        });
        let r = rename.clone();
        ui.on_action(name, move |ui, _| r(ui));
        ui.listen(name, Prop::Focused, move |ui, n| {
            if !ui.is_focused(n) && ui.window_of(n).is_some() {
                rename(ui);
            }
        });
        labeled(ui, "NAME", name, None)
    };
    ui.add(boxed, name_row);
    let accents = ui.flow(10.0, 10.0, &[]);
    for accent in ACCENTS {
        let s = swatch(ui, accent, (t.accent_start & 0xFF_FFFF) == accent, move |ui| {
            apply(ui, &accent_edit(with_alpha(accent)));
            rebuild(ui);
        });
        ui.add(accents, s);
    }
    let any = picker(ui, t.accent_start, accent_edit);
    ui.add(accents, any);
    let row = labeled(ui, "ACCENT", accents, Some(&theme::to_css_hex(t.accent_start)));
    ui.add(boxed, row);

    // the glass launcher tints the picture behind it, so the theme's background / panel colours show nowhere
    let text_picker = picker(ui, t.text, |c| Rc::new(move |t: &mut LauncherTheme| t.text = c));
    let body = widgets::label(ui, "Text colour", &["t-body"]);
    let hex = widgets::label(ui, &theme::to_css_hex(t.text), &["t-mono"]);
    let words = ui.vbox(1.0, &[body, hex]);
    let field = ui.hbox(10.0, &[text_picker, words]);
    ui.set_alignment(field, Pos::CenterLeft);
    let row = labeled(ui, "TEXT", field, None);
    ui.add(boxed, row);

    let start = (data::settings(&env()).glass_darkness - 0.15) / 0.7;
    let darkness = ui.slider(0.0, 1.0, start);
    let value = widgets::label(ui, &format!("{} %", (ui.slider_value(darkness) * 100.0).round()), &["t-mono"]);
    ui.listen(darkness, Prop::Value, move |ui, s| {
        let v = (ui.slider_value(s) * 100.0).round();
        ui.set_text(value, &format!("{v} %"));
    });
    let commit_darkness = move |ui: &mut Ui| {
        let v = 0.15 + ui.slider_value(darkness) * 0.7;
        data::update_settings(&env(), |s| s.glass_darkness = v);
        let app = crate::app::app();
        app.shell().backdrop.set_glass_alpha(ui, v);
        app.apply_theme(ui);
        rebuild(ui);
    };
    ui.on_mouse_released(darkness, move |ui, _| commit_darkness(ui));
    ui.set_hgrow(darkness, Priority::Always);
    let darkness_row = ui.hbox(12.0, &[darkness, value]);
    ui.set_alignment(darkness_row, Pos::CenterLeft);
    let row = labeled(ui, "GLASS", darkness_row, None);
    ui.add(boxed, row);
    let hint = widgets::label(ui, "How dark the panels are over the picture behind them. The picture itself is chosen in Settings > Appearance.", &["t-muted"]);
    ui.set_wrap_text(hint, true);
    ui.add(boxed, hint);

    let corners = ui.hbox(2.0, &[]);
    ui.add_class(corners, "segment-bar");
    ui.set_max_width(corners, USE_PREF_SIZE);
    for (label, radius) in [("Sharp", 4), ("Soft", 10), ("Round", 16)] {
        let b = ui.button(label);
        ui.set_classes(b, &["button", "segmented-button"]);
        if (t.corner_radius - radius).abs() <= 2 {
            ui.add_class(b, "segmented-button-active");
        }
        ui.on_action(b, move |ui, _| {
            let edit: Edit = Rc::new(move |t| t.corner_radius = radius);
            apply(ui, &edit);
            rebuild(ui);
        });
        ui.add(corners, b);
    }
    let row = labeled(ui, "CORNERS", corners, Some(&format!("{} px", t.corner_radius)));
    ui.add(boxed, row);

    let speed = ui.slider(0.0, 2.0, f64::from(t.animation_speed));
    let speed_value = widgets::label(ui, &format!("{}x", velo_core::files::java_fixed(f64::from(t.animation_speed), 1)), &["t-mono"]);
    ui.listen(speed, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s);
        ui.set_text(speed_value, &format!("{}x", velo_core::files::java_fixed(v, 1)));
    });
    ui.on_mouse_released(speed, move |ui, _| {
        let v = ui.slider_value(speed) as f32;
        let edit: Edit = Rc::new(move |t| t.animation_speed = v);
        apply(ui, &edit);
        rebuild(ui);
    });
    ui.set_hgrow(speed, Priority::Always);
    let speed_row = ui.hbox(12.0, &[speed, speed_value]);
    ui.set_alignment(speed_row, Pos::CenterLeft);
    let row = labeled(ui, "ANIMATION SPEED", speed_row, None);
    ui.add(boxed, row);

    let share = ui.button("Copy theme code");
    let glyph = icons::icon(ui, "share", 15.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(share, Some(glyph));
    ui.on_action(share, move |ui, _| {
        ui.set_clipboard_text(&code(&active()));
        toasts::show(ui, share, "share", "#5AA9FF", "Theme code copied - send it to a friend");
    });
    ui.add(boxed, share);
    let scroll = ui.scroll_pane(Some(boxed));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_min_width(scroll, 360.0);
    ui.set_pref_width(scroll, 400.0);
    ui.set_max_width(scroll, 420.0);
    scroll
}

fn mix(rgb: i32, other: i32, t: f64) -> i32 {
    let ch = |s: i32| (f64::from((rgb >> s) & 0xFF) * (1.0 - t) + f64::from((other >> s) & 0xFF) * t).round() as i32;
    (ch(16) << 16) | (ch(8) << 8) | ch(0)
}

fn hex(rgb: i32) -> String {
    format!("#{:06X}", rgb & 0xFF_FFFF)
}

/// The launcher as the glass design draws it: rail, hero, tiles and Play bar as see-through panels over a picture.
fn preview(ui: &mut Ui, t: &LauncherTheme, darkness: f64) -> NodeId {
    let radius = (t.corner_radius + 6).max(6);
    let accent_rgb = t.accent_start & 0xFF_FFFF;
    let css = |argb: i32| theme::to_css_rgba(with_alpha(argb));
    let alpha_rgb = |a: u32, rgb: i32| theme::to_css_rgba((rgb as u32 | (a << 24)) as i32);
    let accent = css(t.accent_start);
    let text = css(t.text);
    let muted = alpha_rgb(0x99, t.text & 0xFF_FFFF);
    let on_accent = if t.on_accent() == -1 { "white" } else { "#111111" };
    // the picture: the accent's colour sinking into black
    let deep = mix(accent_rgb, 0, 0.80);
    let mid = mix(accent_rgb, 0, 0.90);
    let alpha = 0.18 + darkness * 0.5;
    let glass = format!("rgba({},{},{},{:.2})", (mid >> 16) & 0xFF, (mid >> 8) & 0xFF, mid & 0xFF, (alpha + 0.2).min(0.9));
    let edge = "rgba(255,255,255,0.16)";
    let panel_style = format!("-fx-background-color: {glass}; -fx-background-radius: {radius}; -fx-border-color: {edge}; -fx-border-radius: {radius};");

    let rail = ui.vbox(10.0, &[]);
    ui.set_alignment(rail, Pos::TopCenter);
    ui.set_padding(rail, (12.0, 0.0, 12.0, 0.0));
    ui.set_min_width(rail, 46.0);
    ui.set_max_width(rail, 46.0);
    ui.set_style(rail, &panel_style);
    for (i, name) in ["home", "layers", "hanger", "store", "friends"].into_iter().enumerate() {
        let color = if i == 0 { Rgba::web(&hex(t.text)) } else { Rgba::web("#9A9AA6") };
        let glyph = icons::icon_width(ui, name, 15.0, color, 2.0);
        let icon = ui.stack(&[glyph]);
        ui.set_min_size(icon, 32.0, 32.0);
        ui.set_max_size(icon, 32.0, 32.0);
        if i == 0 {
            ui.set_style(icon, &format!("-fx-background-color: {}; -fx-background-radius: 10;", alpha_rgb(0x38, accent_rgb)));
        }
        ui.add(rail, icon);
    }
    let hero = ui.stack(&[]);
    ui.set_min_height(hero, 130.0);
    ui.set_style(hero, &panel_style);
    let over = ui.label("CONTINUE PLAYING");
    ui.set_style(over, &format!("-fx-text-fill: {accent}; -fx-font-size: 9px; -fx-font-weight: bold;"));
    let name = ui.label("AsteriaSMP");
    ui.set_style(name, &format!("-fx-text-fill: {text}; -fx-font-family: 'Archivo SemiExpanded'; -fx-font-weight: bold; -fx-font-size: 22px;"));
    let hero_text = ui.vbox(4.0, &[over, name]);
    ui.set_alignment(hero_text, Pos::BottomLeft);
    ui.set_padding(hero_text, 14.0);
    ui.add(hero, hero_text);
    let tiles = ui.hbox(10.0, &[]);
    for i in 0..3 {
        let tile = ui.region();
        ui.set_min_height(tile, 60.0);
        ui.set_hgrow(tile, Priority::Always);
        let border = if i == 2 { accent.as_str() } else { edge };
        ui.set_style(tile, &format!("-fx-background-color: {glass}; -fx-background-radius: {radius}; -fx-border-radius: {radius}; -fx-border-color: {border};"));
        ui.add(tiles, tile);
    }
    let chip = ui.label("Velo+");
    ui.set_style(
        chip,
        &format!("-fx-background-color: {}; -fx-text-fill: {accent}; -fx-background-radius: 99; -fx-padding: 4 10 4 10; -fx-font-size: 11px; -fx-font-weight: bold;", alpha_rgb(0x2E, accent_rgb)),
    );
    let chip2 = ui.label("Fabric 26.2");
    ui.set_style(chip2, &format!("-fx-background-color: rgba(255,255,255,0.10); -fx-text-fill: {muted}; -fx-background-radius: 99; -fx-padding: 4 10 4 10; -fx-font-size: 11px;"));
    let play = ui.label("PLAY");
    ui.set_style(
        play,
        &format!("-fx-background-color: {accent}; -fx-text-fill: {on_accent}; -fx-background-radius: 99; -fx-padding: 9 30 9 30; -fx-font-family: 'Archivo SemiExpanded'; -fx-font-weight: bold; -fx-font-size: 12px;"),
    );
    let profile = ui.label("AsteriaSMP");
    ui.set_style(profile, &format!("-fx-text-fill: {text}; -fx-font-size: 12px; -fx-font-weight: bold;"));
    let spacer = widgets::hspacer(ui);
    let bar = ui.hbox(10.0, &[profile, spacer, play]);
    ui.set_alignment(bar, Pos::CenterLeft);
    ui.set_padding(bar, (8.0, 10.0, 8.0, 16.0));
    ui.set_style(bar, &format!("-fx-background-color: {glass}; -fx-background-radius: 99; -fx-border-color: {edge}; -fx-border-radius: 99;"));
    let chips = ui.hbox(8.0, &[chip, chip2]);
    let main = ui.vbox(12.0, &[hero, tiles, chips]);
    ui.set_vgrow(main, Priority::Always);
    let right = ui.vbox(12.0, &[main, bar]);
    ui.set_hgrow(right, Priority::Always);
    let mock = ui.hbox(12.0, &[rail, right]);
    ui.set_padding(mock, 14.0);
    ui.set_style(
        mock,
        &format!(
            "-fx-background-color: linear-gradient(to bottom right, {} 0%, {} 55%, #07060a 100%); -fx-background-radius: 16; -fx-border-color: rgba(255,255,255,0.10); -fx-border-radius: 16;",
            hex(deep),
            hex(mid)
        ),
    );
    ui.set_min_height(mock, 400.0);
    ui.set_max_height(mock, 470.0);
    let title = widgets::label(ui, "LIVE PREVIEW", &["popover-section"]);
    ui.set_padding(title, 0.0);
    let push = widgets::hspacer(ui);
    let close = crate::screens::parts::close_button(ui);
    let head = ui.hbox(8.0, &[title, push, close]);
    ui.set_alignment(head, Pos::CenterLeft);
    let column = ui.vbox(12.0, &[head, mock]);
    ui.set_min_width(column, 320.0);
    column
}

// ---- theme codes ----

const B64: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

fn base64_url(data: &[u8]) -> String {
    let mut out = String::new();
    for chunk in data.chunks(3) {
        let n = chunk.iter().enumerate().fold(0u32, |a, (i, b)| a | u32::from(*b) << (16 - 8 * i));
        for k in 0..chunk.len() + 1 {
            out.push(B64[((n >> (18 - 6 * k)) & 63) as usize] as char);
        }
    }
    out
}

/// A compact, pasteable code: "VELO1:" + base64 of the theme's fields (Java's number formats).
pub fn code(t: &LauncherTheme) -> String {
    let hex = |v: i32| format!("{:x}", v as u32);
    let raw = [
        t.name.replace(';', ","),
        hex(t.background),
        hex(t.surface),
        hex(t.accent_start),
        hex(t.accent_end),
        hex(t.text),
        t.corner_radius.to_string(),
        format!("{:?}", t.blur_intensity),
        format!("{:?}", t.animation_speed),
        format!("{:?}", t.panel_opacity),
    ]
    .join(";");
    format!("VELO1:{}", base64_url(raw.as_bytes()))
}

pub fn decode(code: &str) -> Option<LauncherTheme> {
    let text = code.trim().strip_prefix("VELO1:")?;
    // the URL alphabet back to the standard one the decoder reads
    let standard = text.replace('-', "+").replace('_', "/");
    let bytes = widgets::decode_base64(&standard)?;
    let text = String::from_utf8_lossy(&bytes).into_owned();
    let p: Vec<&str> = text.split(';').collect();
    if p.len() < 10 {
        return None;
    }
    let hex = |s: &str| u64::from_str_radix(s, 16).ok().map(|v| v as u32 as i32);
    Some(LauncherTheme {
        name: p[0].to_string(),
        background: hex(p[1])?,
        surface: hex(p[2])?,
        accent_start: hex(p[3])?,
        accent_end: hex(p[4])?,
        text: hex(p[5])?,
        corner_radius: p[6].parse().ok()?,
        blur_intensity: p[7].parse().ok()?,
        animation_speed: p[8].parse().ok()?,
        panel_opacity: p[9].parse().ok()?,
        unknown: Default::default(),
    })
}

fn import_code(ui: &mut Ui, anchor: NodeId) {
    let words = ui.label("");
    let field = ui.text_field("");
    ui.set_hgrow(field, Priority::Always);
    let row = ui.hbox(10.0, &[words, field]);
    ui.set_alignment(row, Pos::CenterLeft);
    let dialog = Dialog {
        alert_type: AlertType::Confirmation,
        title: "Import theme".into(),
        header_text: Some("Paste a theme code (starts with VELO1:)".into()),
        content: Some(row),
        buttons: vec![ButtonType::ok(), ButtonType::cancel()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |ui, result| {
        if !result.is_some_and(|b| b == ButtonType::ok()) {
            return;
        }
        let Some(decoded) = decode(&ui.get_text(field)) else {
            toasts::show(ui, anchor, "warning", "#FF7A7E", "That isn't a theme code");
            return;
        };
        if let Some(t) = create(ui, &free_name(&decoded.name), &decoded) {
            set_active(ui, t);
        }
        rebuild(ui);
    });
    ui.show_dialog(crate::app::app().shell().win, &handle);
    ui.request_focus(field);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn theme_code_round_trips() {
        let t = theme::velo_dark();
        let code = code(&t);
        assert!(code.starts_with("VELO1:"));
        let back = decode(&code).expect("decodes");
        assert_eq!((back.name, back.accent_start, back.corner_radius), (t.name, t.accent_start, t.corner_radius));
    }
}
