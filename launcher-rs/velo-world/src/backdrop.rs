//! Mirrors `Backdrop`: the dusk sky behind every mini-game - the Home Ridgeline redrawn on the canvas with real
//! parallax: stars, the square moon, blocky clouds and three ridge layers that slide at different speeds.

use crate::java::{floor_mod, SplittableRandom};
use crate::world;
use velo_canvas::{Color, CycleMethod, GraphicsContext, LinearGradient, RadialGradient, Stop};

pub struct Backdrop {
    accent: Color,
    background: Color,
    base_accent: Color,
    sky: Option<LinearGradient>,
    sky_h: f64,
    stars: Vec<[f64; 4]>,
    stars_w: f64,
    ridge: [Color; 3],
    mist: Color,
    /// Forest silhouettes on the nearest ridge (overworld only).
    pub trees: f64,
}

pub fn mix(a: Color, b: Color, t: f64) -> Color {
    Color::new(
        a.get_red() + (b.get_red() - a.get_red()) * t,
        a.get_green() + (b.get_green() - a.get_green()) * t,
        a.get_blue() + (b.get_blue() - a.get_blue()) * t,
        1.0,
    )
}

impl Backdrop {
    pub fn new(accent: Color, background: Color) -> Backdrop {
        let mut b = Backdrop {
            accent,
            background,
            base_accent: accent,
            sky: None,
            sky_h: 0.0,
            stars: Vec::new(),
            stars_w: 0.0,
            ridge: [Color::BLACK; 3],
            mist: Color::BLACK,
            trees: 1.0,
        };
        b.colors();
        b
    }

    fn colors(&mut self) {
        self.ridge[0] = mix(self.background, self.accent, 0.36);
        self.ridge[1] = mix(self.background, self.accent, 0.21);
        self.ridge[2] = mix(self.background, self.accent, 0.11);
        self.mist = mix(self.background, self.accent, 0.4).derive_color(0.0, 1.0, 1.0, 0.22);
    }

    /// The tinted accent the sky is drawn with right now.
    pub fn current_accent(&self) -> Color {
        self.accent
    }

    pub fn accent(&self) -> Color {
        self.base_accent
    }

    pub fn background(&self) -> Color {
        self.background
    }

    /// Shifts the sky's colour (biomes); small changes are ignored so the gradients aren't rebuilt every frame.
    pub fn tint(&mut self, c: Color) {
        if (c.get_red() - self.accent.get_red()).abs() + (c.get_green() - self.accent.get_green()).abs() + (c.get_blue() - self.accent.get_blue()).abs() < 0.012 {
            return;
        }
        self.accent = c;
        self.colors();
        self.sky = None;
    }

    /// `scroll_x` / `scroll_y`: camera position in screen pixels (world scroll).
    pub fn draw(&mut self, g: &mut GraphicsContext, w: f64, h: f64, scroll_x: f64, scroll_y: f64, t: f64) {
        if self.sky.is_none() || self.sky_h != h {
            self.sky_h = h;
            self.sky = Some(LinearGradient::new(
                0.0,
                0.0,
                0.0,
                h,
                false,
                CycleMethod::NoCycle,
                &[
                    Stop::new(0.0, mix(self.background, Color::BLACK, 0.15)),
                    Stop::new(0.36, mix(self.background, self.accent, 0.03)),
                    Stop::new(0.58, mix(self.background, self.accent, 0.26)),
                    Stop::new(0.76, mix(self.background, self.accent, 0.07)),
                    Stop::new(1.0, mix(self.background, Color::BLACK, 0.1)),
                ],
            ));
        }
        let lift = f64::max(-h * 0.3, f64::min(h * 0.5, -scroll_y * 0.04));
        g.set_fill(self.sky.clone().unwrap());
        g.fill_rect(0.0, 0.0, w, h);
        if self.stars.is_empty() || self.stars_w != w {
            self.stars_w = w;
            let mut random = SplittableRandom::new(3);
            self.stars = vec![[0.0; 4]; 60];
            for star in self.stars.iter_mut() {
                star[0] = random.next_double() * w;
                star[1] = random.next_double() * h * 0.5;
                star[2] = if random.next_double() < 0.25 { 2.0 } else { 1.0 };
                star[3] = random.next_double() * 10.0;
            }
        }
        for star in &self.stars {
            let x = floor_mod((star[0] - scroll_x * 0.01) as i64, f64::max(1.0, w) as i64) as f64;
            let a = 0.25 + 0.35 * (0.5 + 0.5 * (t * (0.6 + star[3] * 0.07) + star[3]).sin());
            g.set_fill(Color::web_a("#F4E6E2", a));
            g.fill_rect(x, star[1] + lift * 0.2, star[2], star[2]);
        }
        // moon
        let mx = crate::java::roundf(w * 0.78 - scroll_x * 0.015);
        let my = crate::java::roundf(h * 0.17 + lift * 0.3);
        let size = f64::max(14.0, crate::java::roundf(h * 0.055));
        g.set_fill(RadialGradient::new(
            mx + size / 2.0,
            my + size / 2.0,
            size * 2.6,
            false,
            CycleMethod::NoCycle,
            &[Stop::new(0.0, Color::rgba(255, 225, 215, 0.22)), Stop::new(1.0, Color::TRANSPARENT)],
        ));
        g.fill_rect(mx - size * 2.2, my - size * 2.2, size * 5.4, size * 5.4);
        g.set_fill(Color::web("#EFE2DC"));
        g.fill_rect(mx, my, size, size);
        g.set_fill(Color::web("#D8C8C2"));
        g.fill_rect(mx + size * 0.25, my + size * 0.3, size * 0.2, size * 0.2);
        g.fill_rect(mx + size * 0.6, my + size * 0.6, size * 0.15, size * 0.15);
        // blocky clouds
        g.set_fill(mix(self.background, self.accent, 0.18).derive_color(0.0, 1.0, 1.0, 0.5));
        for c in 0..4 {
            let span = w + 300.0;
            let cx = floor_mod((c as f64 * 337.0 + t * (6.0 + c as f64 * 2.0) - scroll_x * 0.04) as i64, span as i64) as f64 - 150.0;
            let cy = h * (0.12 + c as f64 * 0.07) + lift * 0.35;
            let unit = 10.0;
            g.fill_rect(cx, cy, unit * 8.0, unit);
            g.fill_rect(cx + unit * 2.0, cy - unit, unit * 4.0, unit);
            g.fill_rect(cx + unit * 5.0, cy + unit, unit * 5.0, unit);
        }
        // ridges, far to near
        let layers = [[0.527, 0.114, 4.0, 0.10], [0.618, 0.10, 6.0, 0.22], [0.723, 0.077, 9.0, 0.38]];
        for l in 0..3 {
            let layer = layers[l];
            let step = 12.0;
            let shift = scroll_x * layer[3] + t * (2.0 + l as f64);
            let offset = shift % step;
            g.set_fill(self.ridge[l]);
            let base_y = layer[0] * h + lift * (0.5 + l as f64 * 0.3);
            let mut sx = -offset - step;
            while sx < w + step {
                let world_x = (sx + shift) / (h * 0.32);
                let n = world::fractal(17 + l as i64 * 13, world_x, 3);
                let top = crate::java::roundf((base_y - (n - 0.5) * 2.0 * layer[1] * h) / 12.0) * 12.0;
                g.fill_rect(sx.floor(), top, step + 1.0, h - top);
                if l >= 1 && self.trees > 0.05 {
                    let cell = ((sx + shift) / step).floor() as i64;
                    let hv = world::hash(31 + l as i64, cell);
                    if hv < 0.22 * self.trees {
                        // a blocky pine on the ridge line
                        let th = (if l == 2 { 30.0 } else { 18.0 }) * (0.7 + hv * 2.0);
                        let tw = step * if l == 2 { 1.6 } else { 1.1 };
                        for k in 0..4 {
                            let ww = tw * (1.0 - k as f64 * 0.22);
                            g.fill_rect((sx + step / 2.0 - ww / 2.0).floor(), top - th * (k + 1) as f64 / 4.0, ww.ceil(), (th / 4.0 + 1.0).ceil());
                        }
                    }
                }
                sx += step;
            }
            if l == 1 {
                g.set_fill(LinearGradient::new(
                    0.0,
                    h * 0.57 + lift,
                    0.0,
                    h * 0.82 + lift,
                    false,
                    CycleMethod::NoCycle,
                    &[Stop::new(0.0, Color::TRANSPARENT), Stop::new(0.5, self.mist), Stop::new(1.0, Color::TRANSPARENT)],
                ));
                g.fill_rect(0.0, h * 0.57 + lift, w, h * 0.25);
            }
        }
    }
}
