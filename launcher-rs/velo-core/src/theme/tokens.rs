//! `theme/ThemeTokens`: a theme as the CSS lookup colours (`-velo-*`) the stylesheet uses.

use super::{fixed, luminance, LauncherTheme};

pub fn style(theme: &LauncherTheme) -> String {
    let bg = opaque(theme.background);
    let surface = opaque(theme.surface);
    let accent = opaque(theme.accent_start);
    let text = opaque(theme.text);
    let accent_text = mix(accent, 0xFFFFFF, if luminance(accent) > 0.45 { 0.0 } else { 0.25 });
    [
        token("-velo-background", &rgba(bg, 1.0)),
        token("-velo-surface", &rgba(surface, 1.0)),
        token("-velo-surface-2", &rgba(lift(surface, 8), 1.0)),
        token("-velo-surface-3", &rgba(lift(surface, 16), 1.0)),
        token("-velo-glass", &rgba(bg, 0.86)),
        token("-velo-accent-start", &rgba(accent, 1.0)),
        token("-velo-accent-end", &rgba(opaque(theme.accent_end), 1.0)),
        token("-velo-accent", &rgba(accent, 1.0)),
        token("-velo-accent-hover", &rgba(mix(accent, 0xFFFFFF, 0.12), 1.0)),
        token("-velo-accent-pressed", &rgba(mix(accent, 0x000000, 0.14), 1.0)),
        token("-velo-accent-soft", &rgba(accent, 0.12)),
        token("-velo-accent-line", &rgba(accent, 0.38)),
        token("-velo-accent-glow", &rgba(accent, 0.35)),
        token("-velo-accent-text", &rgba(accent_text, 1.0)),
        token("-velo-on-accent", &rgba(opaque(theme.on_accent()), 1.0)),
        token("-velo-text", &rgba(text, 1.0)),
        token("-velo-text-2", &rgba(text, 0.68)),
        token("-velo-text-3", &rgba(text, 0.5)),
        token("-velo-hover", &rgba(lift(surface, 12), 1.0)),
        token("-velo-hairline", "rgba(255,255,255,0.07)"),
        token("-velo-hairline-2", "rgba(255,255,255,0.12)"),
        "-fx-background-color: -velo-background;".to_string(),
    ]
    .join(" ")
}

/// The glass launcher: surfaces become see-through tints of the backdrop's colour.
pub fn glass(r: i32, g: i32, b: i32, darkness: f64) -> String {
    let tint = (r << 16) | (g << 8) | b;
    let a = (darkness + 0.12).min(0.9).max(0.3);
    [
        token("-velo-surface", &rgba(tint, a)),
        token("-velo-surface-2", "rgba(255,255,255,0.07)"),
        token("-velo-surface-3", "rgba(255,255,255,0.11)"),
        token("-velo-hover", "rgba(255,255,255,0.12)"),
        token("-velo-glass", &rgba(lift(tint, 6), 0.92)),
        token("-velo-glass-tint", &rgba(tint, a)),
        token("-velo-hairline", "rgba(255,255,255,0.10)"),
        token("-velo-hairline-2", "rgba(255,255,255,0.16)"),
    ]
    .join(" ")
}

fn token(name: &str, value: &str) -> String {
    format!("{name}: {value};")
}

fn opaque(argb: i32) -> i32 {
    argb & 0xFFFFFF
}

fn lift(rgb: i32, amount: i32) -> i32 {
    let r = (((rgb >> 16) & 0xFF) + amount).min(255);
    let g = (((rgb >> 8) & 0xFF) + amount).min(255);
    let b = ((rgb & 0xFF) + amount + 2).min(255);
    (r << 16) | (g << 8) | b
}

fn mix(rgb: i32, other: i32, t: f64) -> i32 {
    let part = |shift: i32| (((rgb >> shift) & 0xFF) as f64 * (1.0 - t) + ((other >> shift) & 0xFF) as f64 * t + 0.5).floor() as i32;
    (part(16) << 16) | (part(8) << 8) | part(0)
}

fn rgba(rgb: i32, alpha: f64) -> String {
    format!("rgba({},{},{},{})", (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, fixed(alpha, 3))
}
