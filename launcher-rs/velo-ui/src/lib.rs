//! A small engine that follows JavaFX's styling and layout rules closely enough that the launcher's own stylesheet
//! and screen code carry over one to one. See README.md for how each JavaFX construct maps to it.

/// Like std's, but a closed stderr is no reason to panic (see velo-system).
macro_rules! eprintln {
    ($($arg:tt)*) => {{
        use std::io::Write as _;
        let _ = writeln!(std::io::stderr(), $($arg)*);
    }};
}

pub mod anim;
pub mod aura_fx;
pub mod api;
pub mod app;
pub mod clipboard;
pub mod color;
pub mod christmas_scene;
pub mod combo;
pub mod controls;
pub mod css;
pub mod dialog;
pub mod effects;
pub mod emote_figure;
pub mod event;
pub mod filechooser;
pub mod glass;
pub mod geom;
pub mod headless;
pub mod icons;
pub mod image;
pub mod layout;
pub mod manual_resize;
pub mod node;
pub mod paint;
pub mod particle_background;
pub mod perf;
pub mod pet3d;
pub mod pickers;
pub mod place;
pub mod popup;
pub mod present;
pub mod present3d;
pub mod render_gate;
pub mod ridgeline_view;
pub mod prelude;
pub mod scene;
pub mod scene3d;
pub mod scroll;
pub mod shield3d;
pub mod skin3d;
pub mod style;
pub mod text;
pub mod text_flow;
pub mod textinput;
pub mod theme;
pub mod ui;
pub mod ui_motion;
pub mod ui_sounds;
pub mod value;
pub mod window_chrome;
pub mod window_placement;
pub mod world;
pub mod wings3d;

/// Skia, for `Canvas` painters and `Custom::paint`.
pub use skia_safe as skia;
