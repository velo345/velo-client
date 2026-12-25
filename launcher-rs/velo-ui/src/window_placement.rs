//! Port of `ui/WindowPlacement`: where the launcher window opens, remembered in `config/launcher-window.json`.

use std::path::Path;

use serde_json::{json, Value};

use crate::geom::Bounds;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Saved {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
    pub maximized: bool,
}

/// Where and how big to open.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Placement {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
    pub min_width: f64,
    pub min_height: f64,
}

pub fn read(config: &Path) -> Option<Saved> {
    let v: Value = serde_json::from_str(&std::fs::read_to_string(config.join("launcher-window.json")).ok()?).ok()?;
    let n = |k: &str| v.get(k).and_then(Value::as_f64).unwrap_or(0.0);
    Some(Saved { x: n("x"), y: n("y"), width: n("width"), height: n("height"), maximized: v.get("maximized").and_then(Value::as_bool).unwrap_or(false) })
}

/// Call when the launcher closes (`windowed` = the bounds when not maximized).
pub fn save(config: &Path, windowed: Bounds, maximized: bool) {
    let v = json!({"x": windowed.x, "y": windowed.y, "width": windowed.w, "height": windowed.h, "maximized": maximized});
    // next start just centers again if this fails
    let _ = std::fs::write(config.join("launcher-window.json"), v.to_string());
}

/// The screen with the largest overlap, else the first.
fn screen_for(screens: &[Bounds], x: f64, y: f64, w: f64, h: f64) -> Bounds {
    let overlap = |b: &Bounds| ((x + w).min(b.max_x()) - x.max(b.x)).max(0.0) * ((y + h).min(b.max_y()) - y.max(b.y)).max(0.0);
    screens
        .iter()
        .copied()
        .filter(|b| overlap(b) > 0.0)
        .max_by(|a, b| overlap(a).total_cmp(&overlap(b)))
        .or_else(|| screens.first().copied())
        .unwrap_or(Bounds::new(0.0, 0.0, 1920.0, 1080.0))
}

/// Covers (almost) a whole monitor - window managers treat such a window as maximized.
fn fills_screen(screens: &[Bounds], s: &Saved) -> bool {
    screens.iter().any(|b| s.width >= b.w * 0.96 && s.height >= b.h * 0.94)
}

fn mostly_visible(screens: &[Bounds], s: &Saved) -> bool {
    if s.width < 300.0 || s.height < 200.0 {
        return false;
    }
    let visible: f64 = screens
        .iter()
        .map(|b| {
            let w = (s.x + s.width).min(b.max_x()) - s.x.max(b.x);
            let h = (s.y + s.height).min(b.max_y()) - s.y.max(b.y);
            if w > 0.0 && h > 0.0 {
                w * h
            } else {
                0.0
            }
        })
        .sum();
    visible >= 0.6 * s.width * s.height
}

/// `restore(stage, defaultWidth, defaultHeight, chrome)` followed by `fitMinimumToScreen`. `screens` are the usable
/// areas, the primary (or the one under the pointer) first.
pub fn restore(config: &Path, screens: &[Bounds], default_w: f64, default_h: f64, min_w: f64, min_h: f64) -> Placement {
    let (x, y, width, height);
    match read(config).filter(|s| mostly_visible(screens, s) && !fills_screen(screens, s)) {
        Some(mut s) => {
            let b = screen_for(screens, s.x, s.y, s.width, s.height);
            let (mut w, mut h) = (s.width.min(b.w), s.height.min(b.h));
            // the layout grew once: a window remembered smaller than the new comfortable size gets a little bigger
            let grown = config.join("launcher-window-grown-v2");
            if !grown.exists() {
                let want_w = w.max(default_w.min(b.w - 40.0)).min(b.w);
                let want_h = h.max(default_h.min(b.h - 30.0)).min(b.h);
                s.x -= (want_w - w) / 2.0;
                s.y -= (want_h - h) / 2.0;
                w = want_w;
                h = want_h;
                let _ = std::fs::write(&grown, "1");
            }
            width = w;
            height = h;
            x = s.x.min(b.max_x() - width).max(b.x);
            y = s.y.min(b.max_y() - height).max(b.y);
        }
        None => {
            let b = screens.first().copied().unwrap_or(Bounds::new(0.0, 0.0, 1920.0, 1080.0));
            // large but clearly a window: ~80% of the monitor, never smaller than the default size
            width = default_w.max(b.w * 0.8).min(b.w - 80.0);
            height = default_h.max(b.h * 0.82).min(b.h - 60.0);
            x = b.x + (b.w - width) / 2.0;
            y = b.y + (b.h - height) / 2.0;
        }
    }
    // never bigger than the monitor's usable area
    let b = screen_for(screens, x, y, width.max(1.0), height.max(1.0));
    Placement { x, y, width: width.min(b.w), height: height.min(b.h), min_width: min_w.min(b.w), min_height: min_h.min(b.h) }
}
