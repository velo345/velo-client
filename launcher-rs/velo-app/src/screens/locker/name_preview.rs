//! `ui/NamePreview` (a name drawn with a `NameStyle`, animated like in game) and `ui/NameTag` (badge and name over a
//! player).

use super::effects;
use crate::app::app;
use crate::widgets;
use std::cell::RefCell;
use std::rc::Rc;
use std::sync::Once;
use std::time::Instant;
use velo_canvas::{skia_safe, Canvas, Color, Font};
use velo_core::data::name_style_setting;
use velo_core::shared::name_style::NameStyle;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::render_gate;

const GLITCH_CHARS: &str = "#$%&@!?*+=<>/\\|~";

macro_rules! font {
    ($file:literal) => {
        concat!("../../../../../launcher/src/main/resources/net/veloclient/launcher/fonts/", $file)
    };
}

/// The family for each `NameStyle.FONTS` entry (the bundled TTFs). Minecraft is drawn in the bundled Monocraft, the
/// pixel font closest to the game's (BUG-266: it came out in the system font); Smooth stays in the system font.
fn family(font: i32) -> &'static str {
    static LOADED: Once = Once::new();
    LOADED.call_once(|| {
        for (family, ttf) in [
            ("velo-ns-1", include_bytes!(font!("Sora-Bold.ttf")).as_slice()),
            ("velo-ns-2", include_bytes!(font!("SpaceGrotesk-Bold.ttf")).as_slice()),
            ("velo-ns-3", include_bytes!(font!("Poppins-Regular.ttf")).as_slice()),
            ("velo-ns-4", include_bytes!(font!("IBMPlexSans-SemiBold.ttf")).as_slice()),
            ("velo-ns-5", include_bytes!(font!("JetBrainsMono-Bold.ttf")).as_slice()),
            ("velo-ns-6", include_bytes!(font!("Audiowide-Regular.ttf")).as_slice()),
            ("velo-ns-7", include_bytes!(font!("Inter-SemiBold.ttf")).as_slice()),
        ] {
            // one face each, whatever weight is asked for
            velo_canvas::font::register(family, false, ttf);
        }
        velo_canvas::font::register("velo-ns-0", false, include_bytes!(font!("Monocraft-Regular.ttf")));
        velo_canvas::font::register("velo-ns-0", true, include_bytes!(font!("Monocraft-Bold.ttf")));
    });
    match font {
        0 => "velo-ns-0",
        1 => "velo-ns-1",
        2 => "velo-ns-2",
        3 => "velo-ns-3",
        4 => "velo-ns-4",
        5 => "velo-ns-5",
        6 => "velo-ns-6",
        7 => "velo-ns-7",
        _ => "System",
    }
}

/// Whether the face itself is bold (else the letters are thickened by drawing them twice).
fn real_bold(font: i32) -> bool {
    !matches!(font, 3 | 4 | 6 | 7)
}

/// `NamePreview.width(name, Font.font(family(font), BOLD, size))`.
pub fn bold_width(text: &str, font: i32, size: f64) -> f64 {
    Font::weighted(family(font), true, size).measure(text)
}

/// How wide the name (with its icon) is drawn in this style.
pub fn drawn_width(name: &str, s: &NameStyle, size: f64) -> f64 {
    let icon = s.icon_text();
    let full = if icon.is_empty() { name.to_string() } else { format!("{icon} {name}") };
    let font = Font::weighted(family(s.font), s.bold, size);
    let thick = if s.bold && !real_bold(s.font) { (size * 0.06).max(0.8) } else { 0.0 };
    full.chars().map(|c| font.measure(&c.to_string()) + thick).sum()
}

pub type StyleSource = Rc<dyn Fn() -> Option<NameStyle>>;

fn color_of(rgb: i32) -> Color {
    Color::web(&format!("#{:06X}", rgb & 0xFF_FFFF))
}

fn draw(surface: &mut Canvas, w: f64, h: f64, scale: f64, name: &str, style: Option<NameStyle>, size: f64, start: Instant) {
    surface.resize(w * scale, h * scale);
    let Some(mut g) = surface.graphics() else { return };
    g.save();
    g.scale(scale, scale);
    g.clear_rect(0.0, 0.0, w, h);
    let Some(s) = style else {
        g.restore();
        return;
    };
    let icon = s.icon_text();
    let letters: Vec<char> = if icon.is_empty() { name.chars().collect() } else { format!("{icon} {name}").chars().collect() };
    let font = Font::weighted(family(s.font), s.bold, size);
    g.set_font(font.clone());
    // most bundled fonts have no italic or bold face: then slant / thicken the letters ourselves
    let fake_italic = s.italic;
    let fake_bold = s.bold && !real_bold(s.font);
    let seconds = start.elapsed().as_secs_f64();
    let thick = (size * 0.06).max(0.8);
    let total = font.measure(&letters.iter().collect::<String>());
    let fit = if total > w - 4.0 { (w - 4.0) / total } else { 1.0 };
    g.save();
    g.scale(fit, fit);
    let mut x = 2.0;
    let baseline = size * 1.15;
    let glitch: Vec<char> = GLITCH_CHARS.chars().collect();
    for (i, c) in letters.iter().enumerate() {
        let rgb = effects::color(&s, i, letters.len(), seconds);
        let glyph = if effects::scrambled(&s, i, seconds) {
            glitch[((seconds * 40.0) as usize + i * 7) % glitch.len()].to_string()
        } else {
            c.to_string()
        };
        let (dy, sigma, shadow) = if s.glow {
            let halo = effects::glow(rgb);
            (0.0, size * 0.16, skia_safe::Color::from_argb(230, (halo >> 16) as u8, (halo >> 8) as u8, halo as u8))
        } else {
            (size * 0.08, 0.1, skia_safe::Color::from_argb(140, 0, 0, 0))
        };
        let dx = if s.glow { 0.0 } else { size * 0.08 };
        let mut layer = skia_safe::Paint::default();
        layer.set_image_filter(skia_safe::image_filters::drop_shadow(
            (dx as f32, dy as f32),
            (sigma as f32, sigma as f32),
            shadow,
            None,
            None,
            None,
        ));
        g.skia().save_layer(&skia_safe::canvas::SaveLayerRec::default().paint(&layer));
        g.set_fill(color_of(rgb));
        if fake_italic {
            g.save();
            // shear around the baseline so the letter leans right without moving
            g.transform(1.0, 0.0, -0.21, 1.0, baseline * 0.21, 0.0);
        }
        g.fill_text(&glyph, x, baseline);
        if fake_italic {
            g.restore();
        }
        g.skia().restore();
        if fake_bold {
            if fake_italic {
                g.save();
                g.transform(1.0, 0.0, -0.21, 1.0, baseline * 0.21, 0.0);
            }
            g.fill_text(&glyph, x + thick, baseline);
            if fake_italic {
                g.restore();
            }
        }
        let advance = font.measure(&c.to_string()) + if fake_bold { thick } else { 0.0 };
        if s.underline {
            g.fill_rect(x, baseline + size * 0.12, advance, (size * 0.08).max(1.0));
        }
        x += advance;
    }
    g.restore();
    g.restore();
}

/// `new NamePreview(name, style, size, width)`; `hover_only`: still until the mouse is over it (or the tile around it).
pub fn create(ui: &mut Ui, name: &str, style: StyleSource, size: f64, w: f64, hover_only: bool) -> NodeId {
    let h = (size * 1.6).ceil();
    let node = ui.canvas(w, h);
    let name = name.to_string();
    let start = Instant::now();
    let surface = Rc::new(RefCell::new(Canvas::new(w, h)));
    let paint: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        let scale = ui.window_of(node).map_or(1.0, |win| ui.window_scale(win));
        let look = style();
        let mut canvas = surface.borrow_mut();
        draw(&mut canvas, w, h, scale, &name, look, size, start);
        let image = canvas.image().map(Image::from_skia);
        ui.set_canvas_image(node, image);
    });
    paint(ui);
    let last = std::cell::Cell::new(0u64);
    let timer = ui.animation_timer(move |ui, now| {
        // 30 pictures a second, and only for the ones in view: each letter is its own blurred layer on the CPU
        if now.saturating_sub(last.get()) < 30_000_000 || !render_gate::visible(ui, node) {
            return;
        }
        last.set(now);
        if hover_only {
            let hovered = ui.is_hover(node) || ui.parent(node).is_some_and(|p| ui.is_hover(p));
            if !hovered {
                return;
            }
        }
        paint(ui);
    });
    ui.set_timer_gated(timer);
    ui.set_timer_pace(timer, Rc::new(std::cell::Cell::new(33.0)));
    ui.listen(node, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            ui.start_timer(timer);
        } else {
            ui.stop_timer(timer);
        }
    });
    node
}

/// `NameTag.create(name, plus)`: your real badge and your name in your Velo+ Name Style; plain white otherwise.
pub fn name_tag(ui: &mut Ui, name: &str, plus: bool) -> NodeId {
    let badges = widgets::worn_badges(plus);
    let env = app().env.clone();
    let styled = plus && name_style_setting::enabled(&env);
    let image = widgets::badges_image(ui, &badges, 18.0);
    let text = if styled {
        let style = name_style_setting::style(&env);
        let w = (drawn_width(name, &style, 19.0) + 6.0).min(320.0);
        create(ui, name, Rc::new(move || Some(style.clone())), 19.0, w, false)
    } else {
        widgets::label(ui, name, &["name-tag-plain"])
    };
    let tag = ui.hbox(7.0, &[image, text]);
    ui.set_alignment(tag, Pos::Center);
    ui.set_padding(tag, (4.0, 12.0, 4.0, 8.0));
    ui.add_class(tag, "name-tag");
    ui.set_max_size(tag, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_mouse_transparent(tag, true);
    tag
}

#[cfg(test)]
mod tests {
    /// BUG-266: the Minecraft name style is drawn in the bundled Monocraft (monospaced), not the system font.
    #[test]
    fn minecraft_style_uses_the_pixel_font() {
        let narrow = super::bold_width("iiii", 0, 19.0);
        let wide = super::bold_width("WWWW", 0, 19.0);
        assert!(narrow > 0.0 && (narrow - wide).abs() < 0.01, "{narrow} vs {wide}");
        // the other bundled fonts are proportional
        assert!(super::bold_width("WWWW", 1, 19.0) > super::bold_width("iiii", 1, 19.0) + 1.0);
    }
}
