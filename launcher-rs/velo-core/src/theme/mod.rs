//! The Java package `theme`: `LauncherTheme`, `LauncherThemePresets`, `ThemeStore`, `LauncherCustomThemeStore`,
//! `ThemeTokens`, `ThemeRadii`.

pub mod radii;
pub mod store;
pub mod tokens;

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

/// Mirrors the mod's `Theme` field for field (same `theme.json` shape). Colours are packed ARGB.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct LauncherTheme {
    pub name: String,
    pub background: i32,
    pub surface: i32,
    pub accent_start: i32,
    pub accent_end: i32,
    pub text: i32,
    pub corner_radius: i32,
    pub blur_intensity: f32,
    pub animation_speed: f32,
    pub panel_opacity: f32,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

pub(crate) use crate::files::java_fixed as fixed;

/// A packed ARGB int as a CSS `rgba()` string.
pub fn to_css_rgba(argb: i32) -> String {
    let argb = argb as u32;
    format!(
        "rgba({},{},{},{})",
        (argb >> 16) & 0xFF,
        (argb >> 8) & 0xFF,
        argb & 0xFF,
        fixed(((argb >> 24) & 0xFF) as f64 / 255.0, 3)
    )
}

pub fn to_css_hex(argb: i32) -> String {
    format!("#{:06X}", argb & 0xFFFFFF)
}

/// WCAG relative luminance of an RGB colour (alpha ignored).
pub fn luminance(rgb: i32) -> f64 {
    let channel = |value: i32| {
        let c = (value & 0xFF) as f64 / 255.0;
        if c <= 0.03928 {
            c / 12.92
        } else {
            ((c + 0.055) / 1.055).powf(2.4)
        }
    };
    0.2126 * channel(rgb >> 16) + 0.7152 * channel(rgb >> 8) + 0.0722 * channel(rgb)
}

impl LauncherTheme {
    /// Text on a solid accent fill: white while that still reads (3:1), otherwise near-black.
    pub fn on_accent(&self) -> i32 {
        if 1.05 / (luminance(self.accent_start) + 0.05) >= 3.0 {
            0xFFFFFFFFu32 as i32
        } else {
            0xFF15171Cu32 as i32
        }
    }
}

pub const VELO_DARK: &str = "Velo Dark";

fn preset(name: &str, colors: [u32; 5], blur: f32, speed: f32) -> LauncherTheme {
    LauncherTheme {
        name: name.into(),
        background: colors[0] as i32,
        surface: colors[1] as i32,
        accent_start: colors[2] as i32,
        accent_end: colors[3] as i32,
        text: colors[4] as i32,
        corner_radius: 10,
        blur_intensity: blur,
        animation_speed: speed,
        panel_opacity: 0.92,
        unknown: Map::new(),
    }
}

/// `LauncherThemePresets.all()`, in order; the first is the default.
pub fn presets() -> Vec<LauncherTheme> {
    vec![
        preset(VELO_DARK, [0xFF0C0A0A, 0xFF141011, 0xFFD7262D, 0xFFC21F26, 0xFFF4EFEE], 0.6, 1.0),
        preset("Midnight", [0xFF090D18, 0xFF111726, 0xFF4F7DFF, 0xFF3B5BDB, 0xFFEEF1FF], 0.5, 1.0),
        preset("Nord", [0xFF2A303B, 0xFF333A47, 0xFF88C0D0, 0xFF81A1C1, 0xFFECEFF4], 0.4, 1.0),
        preset("Monochrome", [0xFF0D0D0D, 0xFF171717, 0xFFE6E6E6, 0xFFBDBDBD, 0xFFF5F5F5], 0.3, 0.8),
        preset("Emerald", [0xFF07110D, 0xFF0F1B16, 0xFF22C17A, 0xFF16A066, 0xFFE8FFF4], 0.5, 1.0),
        preset("Sunset", [0xFF130C0A, 0xFF1D1411, 0xFFFF7A3D, 0xFFE85D2A, 0xFFFFF3EC], 0.5, 1.0),
    ]
}

pub fn velo_dark() -> LauncherTheme {
    presets().swap_remove(0)
}
