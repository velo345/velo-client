//! Themes on the scene graph: `LauncherApp.themeStyle` / `applyTheme` and `ThemeRadii.apply`. The theme classes
//! themselves are in `velo_core::theme`.

pub use velo_core::theme::{luminance, presets, radii, store, to_css_hex, to_css_rgba, tokens, velo_dark, LauncherTheme, VELO_DARK};

use crate::color::Rgba;
use crate::ui::{Ui, WindowId};

/// Name of the extra stylesheet that scales the corner radii.
const CORNERS: &str = "velo-corners.css";

/// `themeStyle()`: the theme's colours for the older classes (`-velo-*`) and the tokens of the 2026 look (`-v-*`).
/// Velo Dark is the design itself; every other theme (also the player's own) gives its background, surface, accent
/// and text to the same roles. `darkness` is the Glass slider (0.15 clear ..= 0.85 dark): see `surfaces`.
pub fn theme_style(theme: &LauncherTheme, _tint: Rgba, darkness: f64) -> String {
    let t = Palette::of(theme);
    let c = |v: i32| format!("#{:06X}", v & 0xFFFFFF);
    let mut out = tokens::style(theme);
    for (name, value) in [
        ("-v-ground", t.ground),
        ("-v-side", t.side),
        ("-v-s1", t.s1),
        ("-v-s2", t.s2),
        ("-v-s3", t.s3),
        ("-v-line", t.line),
        ("-v-line2", t.line2),
        ("-v-text", t.text),
        ("-v-mute", t.mute),
        ("-v-dim", t.dim),
        ("-v-red", t.red),
        ("-v-red-hover", t.red_hover),
        ("-v-red-press", t.red_press),
        ("-v-red-ink", t.red_ink),
        ("-v-on-red", t.on_red),
        // the older classes read the same surfaces and accent
        ("-velo-background", t.ground),
        ("-velo-surface", t.s1),
        ("-velo-surface-2", t.s2),
        ("-velo-surface-3", t.s3),
        ("-velo-hover", t.s3),
        ("-velo-glass", t.s2),
        ("-velo-glass-tint", t.s1),
        ("-velo-accent", t.red),
        ("-velo-accent-start", t.red),
        ("-velo-accent-hover", t.red_hover),
        ("-velo-accent-pressed", t.red_press),
        ("-velo-accent-text", t.red_ink),
        ("-velo-hairline", t.line),
        ("-velo-hairline-2", t.line2),
    ] {
        out.push_str(&format!(" {name}: {};", c(value)));
    }
    out.push_str(&surfaces(&t, darkness));
    out
}

/// The panel materials in the theme's colours. Glass (bars, headers) runs from see-through to nearly opaque with the
/// Glass slider; the solid sheets under content follow it moderately.
fn surfaces(t: &Palette, darkness: f64) -> String {
    let v = ((darkness - 0.15) / 0.7).clamp(0.0, 1.0);
    let (glass, solid) = (0.10 + 0.84 * v, 0.76 + 0.23 * v.sqrt());
    let c = |rgb: i32, a: f64| format!("rgba({},{},{},{a:.3})", (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
    format!(
        " -v-glass: {}; -v-glass-hi: {}; -v-solid: {}; -v-solid-hi: {}; -v-side: {};",
        c(t.ground, glass),
        c(t.s3, (glass + 0.2).min(0.96)),
        c(t.s1, solid),
        c(t.s3, (solid + 0.03).min(1.0)),
        // a side column lets a little of the world through, without any blur
        c(t.ground, 0.62 + 0.32 * v),
    )
}

/// The roles of the 2026 look as packed RGB, for code that paints by hand.
#[derive(Clone, Copy, Debug)]
pub struct Palette {
    pub ground: i32,
    pub side: i32,
    pub s1: i32,
    pub s2: i32,
    pub s3: i32,
    pub line: i32,
    pub line2: i32,
    pub text: i32,
    pub mute: i32,
    pub dim: i32,
    pub red: i32,
    pub red_hover: i32,
    pub red_press: i32,
    pub red_ink: i32,
    pub on_red: i32,
}

impl Palette {
    pub fn of(theme: &LauncherTheme) -> Palette {
        let stock = velo_dark();
        let rgb = |v: i32| v & 0xFFFFFF;
        if [(theme.background, stock.background), (theme.surface, stock.surface), (theme.accent_start, stock.accent_start), (theme.text, stock.text)].iter().all(|(a, b)| rgb(*a) == rgb(*b)) {
            return Palette {
                ground: 0x121013,
                side: 0x0c0b0d,
                s1: 0x1a181b,
                s2: 0x232024,
                s3: 0x2e2a30,
                line: 0x2a272c,
                line2: 0x3b363d,
                text: 0xf5f1f0,
                mute: 0xa59ea3,
                dim: 0x77707a,
                red: 0xee243e,
                red_hover: 0xff3a52,
                red_press: 0xc60f2a,
                red_ink: 0xff6a78,
                on_red: 0xffffff,
            };
        }
        let mix = |a: i32, b: i32, t: f64| {
            let part = |s: i32| (((a >> s) & 0xFF) as f64 * (1.0 - t) + ((b >> s) & 0xFF) as f64 * t).round() as i32;
            (part(16) << 16) | (part(8) << 8) | part(0)
        };
        let (bg, surface, accent, text) = (rgb(theme.background), rgb(theme.surface), rgb(theme.accent_start), rgb(theme.text));
        Palette {
            ground: bg,
            side: mix(bg, 0x000000, 0.3),
            s1: surface,
            s2: mix(surface, text, 0.05),
            s3: mix(surface, text, 0.1),
            line: mix(surface, text, 0.08),
            line2: mix(surface, text, 0.16),
            text,
            mute: mix(text, bg, 0.36),
            dim: mix(text, bg, 0.55),
            red: accent,
            red_hover: mix(accent, 0xFFFFFF, 0.12),
            red_press: mix(accent, 0x000000, 0.16),
            red_ink: if luminance(accent) > 0.45 { accent } else { mix(accent, 0xFFFFFF, 0.3) },
            on_red: rgb(theme.on_accent()),
        }
    }
}

/// `ThemeRadii.apply(radius)`
pub fn apply_radii(ui: &mut Ui, radius: i32) {
    if radius == radii::STOCK || radius <= 0 {
        ui.remove_stylesheet(CORNERS);
    } else {
        let both = format!("{}\n{}\n{}", crate::ui::LAUNCHER_CSS, crate::ui::REDESIGN_CSS, crate::ui::DESIGN_CSS);
        let css = radii::scaled(&both, radius as f64 / radii::STOCK as f64);
        ui.add_stylesheet(CORNERS, &css);
    }
}

/// Sets the theme on a window the way `applyTheme` does: the page root transparent over the backdrop, and the same
/// colours on the top layer (popups and dialogs read them from the window's root).
pub fn apply(ui: &mut Ui, win: WindowId, page_root: crate::node::NodeId, theme: &LauncherTheme, tint: Rgba, darkness: f64) {
    let style = theme_style(theme, tint, darkness);
    let layers = ui.window_root(win);
    ui.set_style(page_root, &format!("{style} -fx-background-color: transparent;"));
    if layers != page_root {
        ui.set_style(layers, &style);
    }
    apply_radii(ui, theme.corner_radius);
}
