//! Themes on the scene graph: `LauncherApp.themeStyle` / `applyTheme` and `ThemeRadii.apply`. The theme classes
//! themselves are in `velo_core::theme`.

pub use velo_core::theme::{luminance, presets, radii, store, to_css_hex, to_css_rgba, tokens, velo_dark, LauncherTheme, VELO_DARK};

use crate::color::Rgba;
use crate::ui::{Ui, WindowId};

/// Name of the extra stylesheet that scales the corner radii.
const CORNERS: &str = "velo-corners.css";

/// `themeStyle()`: the theme's colours plus the glass tints (`tint` = the backdrop's colour, `darkness` from the
/// launcher settings' glassDarkness).
pub fn theme_style(theme: &LauncherTheme, tint: Rgba, darkness: f64) -> String {
    let byte = |v: f64| (v * 255.0).round() as i32;
    format!("{} {}", tokens::style(theme), tokens::glass(byte(tint.r), byte(tint.g), byte(tint.b), darkness))
}

/// `ThemeRadii.apply(radius)`
pub fn apply_radii(ui: &mut Ui, radius: i32) {
    if radius == radii::STOCK || radius <= 0 {
        ui.remove_stylesheet(CORNERS);
    } else {
        let css = radii::scaled(crate::ui::LAUNCHER_CSS, radius as f64 / radii::STOCK as f64);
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
