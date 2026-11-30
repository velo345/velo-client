//! `ui/LauncherSplash`: covers the window while Home is built at startup, then reveals it.

use velo_core::theme::LauncherTheme;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

const LOGO: f64 = 120.0;

fn ease_in() -> Interpolator {
    Interpolator::Spline(0.55, 0.0, 0.75, 0.2)
}

fn back_out() -> Interpolator {
    Interpolator::Curve(std::rc::Rc::new(|t| {
        let c = 1.7;
        let u = t - 1.0;
        1.0 + (c + 1.0) * u * u * u + c * u * u
    }))
}

pub struct Splash {
    pub node: NodeId,
    glow: NodeId,
    logo: NodeId,
    rings: NodeId,
    word: NodeId,
    version: NodeId,
    idle: Vec<AnimationId>,
}

fn ring(ui: &mut Ui, radius: f64, start: f64, length: f64, color: Rgba, width: f64) -> NodeId {
    let arc = ui.shape(Geometry::Arc { cx: 0.0, cy: 0.0, rx: radius, ry: radius, start, length, kind: ArcType::Open });
    ui.set_shape_fill(arc, None);
    ui.set_stroke(arc, Some(color.into()));
    ui.set_stroke_width(arc, width);
    ui.set_stroke_line_cap(arc, LineCap::Round);
    arc
}

fn fade(ui: &mut Ui, node: NodeId, to: f64, millis: f64, delay: f64) -> AnimationId {
    let f = ui.fade(millis, node, None, Some(to));
    ui.set_delay(f, delay);
    f
}

fn scale(ui: &mut Ui, node: NodeId, to: f64, millis: f64, ip: Interpolator) -> AnimationId {
    let s = ui.scale_transition(millis, node, (None, None), (Some(to), Some(to)));
    ui.set_interpolator(s, ip);
    s
}

impl Splash {
    pub fn new(ui: &mut Ui, theme: &LauncherTheme, logo_image: Option<Image>, version_text: &str) -> Splash {
        let node = ui.stack(&[]);
        ui.add_class(node, "no-motion");
        let accent = crate::widgets::argb(theme.accent_start);
        let accent_end = crate::widgets::argb(theme.accent_end);
        let bg = velo_core::theme::to_css_rgba(theme.background | 0xFF00_0000u32 as i32);
        ui.set_style(node, &format!("-fx-background-color: {bg};"));

        let glow = ui.circle(150.0);
        ui.set_shape_fill(
            glow,
            Some(Paint::Radial {
                focus_angle: 0.0,
                focus_distance: 0.0,
                center: (0.5, 0.5),
                radius: 0.5,
                proportional_center: true,
                proportional_radius: true,
                stops: vec![
                    Stop { offset: 0.0, color: accent.with_alpha(accent.a * 0.42) },
                    Stop { offset: 0.45, color: accent.with_alpha(accent.a * 0.12) },
                    Stop { offset: 1.0, color: Rgba::TRANSPARENT },
                ],
            }),
        );
        ui.set_mouse_transparent(glow, true);

        let bounds = ui.circle(110.0);
        ui.set_shape_fill(bounds, Some(Rgba::TRANSPARENT.into()));
        let a = ring(ui, 92.0, 0.0, 250.0, accent, 2.4);
        let b = ring(ui, 92.0, 200.0, 70.0, accent_end.with_alpha(0.55), 2.4);
        let c = ring(ui, 108.0, 40.0, 110.0, accent.with_alpha(0.35), 1.2);
        let d = ring(ui, 108.0, 220.0, 60.0, accent.with_alpha(0.22), 1.2);
        let rings = ui.group(&[bounds, a, b, c, d]);

        let logo = ui.image_view(logo_image);
        ui.set_fit_width(logo, LOGO);
        ui.set_fit_height(logo, LOGO);
        ui.set_smooth(logo, true);
        ui.set_effect(
            logo,
            Some(Effect::Shadow(Shadow { inner: false, color: accent.with_alpha(0.65), radius: 28.0, spread: 0.12, dx: 0.0, dy: 0.0 })),
        );

        let mark = ui.stack(&[glow, rings, logo]);
        ui.set_min_size(mark, 240.0, 240.0);
        ui.set_max_size(mark, 240.0, 240.0);

        let word = ui.hbox(5.0, &[]);
        for letter in ["V", "E", "L", "O"] {
            let t = ui.text(letter);
            ui.set_font(t, FontSpec::new("Audiowide", 34.0));
            ui.set_shape_fill(t, Some(Rgba::WHITE.into()));
            ui.add(word, t);
        }
        let client = ui.text("CLIENT");
        ui.set_font(client, FontSpec::new("Archivo SemiExpanded", 13.0).weight(700));
        let bright = |v: f64| (v * 1.15).min(1.0);
        let light = Rgba { r: bright(accent.r), g: bright(accent.g), b: bright(accent.b), a: accent.a };
        ui.set_shape_fill(client, Some(light.into()));
        ui.set_margin(client, (17.0, 0.0, 0.0, 8.0));
        ui.add(word, client);
        ui.set_alignment(word, Pos::Center);

        let version = ui.text(version_text);
        ui.set_font(version, FontSpec::new("Geist Mono", 11.0));
        ui.set_shape_fill(version, Some(Rgba::WHITE.with_alpha(0.38).into()));

        let column = ui.vbox(10.0, &[mark, word, version]);
        ui.set_alignment(column, Pos::Center);
        ui.set_mouse_transparent(column, true);
        ui.add(node, column);
        Splash { node, glow, logo, rings, word, version, idle: Vec::new() }
    }

    pub fn intro(&mut self, ui: &mut Ui, build: impl Fn(&mut Ui) + 'static) {
        let (logo, rings, glow, version, word) = (self.logo, self.rings, self.glow, self.version, self.word);
        ui.set_scale(logo, 0.78);
        ui.set_opacity(logo, 0.0);
        ui.set_scale(rings, 0.6);
        ui.set_opacity(rings, 0.0);
        ui.set_opacity(glow, 0.0);
        ui.set_opacity(version, 0.0);
        let mut all = vec![
            scale(ui, logo, 1.0, 280.0, back_out()),
            fade(ui, logo, 1.0, 180.0, 0.0),
            scale(ui, rings, 1.0, 320.0, ui_motion::EASE_OUT),
            fade(ui, rings, 1.0, 260.0, 0.0),
            fade(ui, glow, 1.0, 300.0, 0.0),
            fade(ui, version, 1.0, 220.0, 120.0),
        ];
        for (i, letter) in ui.children(word).into_iter().enumerate() {
            ui.set_opacity(letter, 0.0);
            ui.set_translate_y(letter, 10.0);
            let delay = 30.0 + i as f64 * 28.0;
            let rise = ui.translate(200.0, letter, (None, None), (None, Some(0.0)));
            ui.set_delay(rise, delay);
            ui.set_interpolator(rise, ui_motion::EASE_OUT);
            all.push(rise);
            all.push(fade(ui, letter, 1.0, 180.0, delay));
        }
        self.start_idle(ui);
        let together = ui.parallel(all);
        let settle = ui.pause_transition(34.0);
        let sequence = ui.sequential(vec![together, settle]);
        ui.set_on_finished(sequence, build);
        ui.play(sequence);
    }

    fn start_idle(&mut self, ui: &mut Ui) {
        let spin = ui.rotate_transition(2600.0, self.rings, None, None, Some(360.0));
        ui.set_cycle_count(spin, INDEFINITE);
        ui.set_interpolator(spin, Interpolator::Linear);
        let breathe = ui.scale_transition(1400.0, self.glow, (Some(0.92), Some(0.92)), (Some(1.08), Some(1.08)));
        ui.set_auto_reverse(breathe, true);
        ui.set_cycle_count(breathe, INDEFINITE);
        ui.set_interpolator(breathe, Interpolator::EaseBoth);
        ui.play(spin);
        ui.play(breathe);
        self.idle = vec![spin, breathe];
    }

    /// The logo bursts away while the window's parts glide in; `done` removes the splash.
    pub fn reveal(&self, ui: &mut Ui, content: NodeId, center: NodeId, done: impl Fn(&mut Ui) + 'static) {
        ui.set_mouse_transparent(self.node, true);
        let word_drop = ui.translate(260.0, self.word, (None, None), (None, Some(14.0)));
        ui.set_interpolator(word_drop, ease_in());
        let mut all = vec![
            scale(ui, self.logo, 1.5, 380.0, ease_in()),
            fade(ui, self.logo, 0.0, 300.0, 80.0),
            scale(ui, self.rings, 2.6, 460.0, ui_motion::EASE_OUT),
            fade(ui, self.rings, 0.0, 380.0, 0.0),
            scale(ui, self.glow, 3.2, 460.0, ui_motion::EASE_OUT),
            fade(ui, self.glow, 0.0, 460.0, 0.0),
            word_drop,
            fade(ui, self.word, 0.0, 200.0, 0.0),
            fade(ui, self.version, 0.0, 160.0, 0.0),
            fade(ui, self.node, 0.0, 300.0, 200.0),
        ];
        let mut moved = Vec::new();
        ui.set_opacity(content, 1.0);
        // the shell is a BorderPane without a top or bottom: its centre column (Java's `blocks`) slides in
        moved.push(center);
        ui.set_opacity(center, 0.0);
        ui.set_translate_y(center, 30.0);
        let glide = ui.translate(560.0, center, (None, None), (Some(0.0), Some(0.0)));
        ui.set_interpolator(glide, back_out());
        ui.set_delay(glide, 180.0);
        all.push(glide);
        all.push(fade(ui, center, 1.0, 380.0, 180.0));
        let together = ui.parallel(all);
        let idle = self.idle.clone();
        ui.set_on_finished(together, move |ui| {
            for a in &idle {
                ui.stop_animation(*a);
            }
            for node in &moved {
                ui.set_translate_x(*node, 0.0);
                ui.set_translate_y(*node, 0.0);
                ui.set_opacity(*node, 1.0);
            }
            ui.set_scale(content, 1.0);
            ui.set_opacity(content, 1.0);
            done(ui);
        });
        ui.play(together);
    }
}

