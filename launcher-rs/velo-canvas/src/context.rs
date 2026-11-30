//! javafx.scene.canvas.GraphicsContext on a Skia canvas: the same state (paints, alpha, blend mode, smoothing, line
//! settings, font), the same save/restore and the same defaults.

use crate::color::Color;
use crate::font::Font;
use crate::image::Image;
use crate::paint::Paint;
use skia_safe::canvas::SrcRectConstraint;
use skia_safe::{paint, FilterMode, MipmapMode, PathBuilder, RRect, Rect, SamplingOptions};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BlendMode {
    SrcOver,
    SrcAtop,
    Add,
    Multiply,
    Screen,
    Overlay,
    Darken,
    Lighten,
    ColorDodge,
    ColorBurn,
    HardLight,
    SoftLight,
    Difference,
    Exclusion,
    Red,
    Green,
    Blue,
}

impl BlendMode {
    fn apply(self, paint: &mut skia_safe::Paint) {
        if self == BlendMode::Add {
            paint.set_blender(javafx_add());
        } else {
            paint.set_blend_mode(self.skia());
        }
    }

    fn skia(self) -> skia_safe::BlendMode {
        use skia_safe::BlendMode as B;
        match self {
            BlendMode::SrcOver | BlendMode::Red | BlendMode::Green | BlendMode::Blue => B::SrcOver,
            BlendMode::SrcAtop => B::SrcATop,
            BlendMode::Add => B::Plus,
            BlendMode::Multiply => B::Multiply,
            BlendMode::Screen => B::Screen,
            BlendMode::Overlay => B::Overlay,
            BlendMode::Darken => B::Darken,
            BlendMode::Lighten => B::Lighten,
            BlendMode::ColorDodge => B::ColorDodge,
            BlendMode::ColorBurn => B::ColorBurn,
            BlendMode::HardLight => B::HardLight,
            BlendMode::SoftLight => B::SoftLight,
            BlendMode::Difference => B::Difference,
            BlendMode::Exclusion => B::Exclusion,
        }
    }
}

/// JavaFX's `BlendMode.ADD` (its `Blend_ADD` shader): colours add, less what both layers would cover, so alpha ends
/// up as with normal blending. Not Skia's `Plus`.
pub fn javafx_add() -> skia_safe::Blender {
    thread_local! {
        static ADD: skia_safe::Blender = {
            let sksl = "half4 main(half4 src, half4 dst) {
                half4 mixed = max(dst * src.a + src * dst.a - src.a * dst.a, 0.0);
                return min(dst + src - mixed, 1.0);
            }";
            let effect = skia_safe::RuntimeEffect::make_for_blender(sksl, None).expect("the ADD blender compiles");
            effect.make_blender(skia_safe::Data::new_empty(), None).expect("the ADD blender")
        };
    }
    ADD.with(Clone::clone)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TextAlignment {
    Left,
    Center,
    Right,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ArcType {
    Open,
    Chord,
    Round,
}

#[derive(Debug, Clone)]
struct State {
    fill: Paint,
    stroke: Paint,
    line_width: f64,
    cap: paint::Cap,
    join: paint::Join,
    miter: f64,
    alpha: f64,
    blend: BlendMode,
    smoothing: bool,
    font: Font,
    align: TextAlignment,
}

impl Default for State {
    fn default() -> Self {
        State {
            fill: Paint::Color(Color::BLACK),
            stroke: Paint::Color(Color::BLACK),
            line_width: 1.0,
            cap: paint::Cap::Square,
            join: paint::Join::Miter,
            miter: 10.0,
            alpha: 1.0,
            blend: BlendMode::SrcOver,
            smoothing: true,
            font: Font::default(),
            align: TextAlignment::Left,
        }
    }
}

/// The attributes a canvas keeps between frames.
#[derive(Debug, Clone, Default)]
pub struct GState {
    current: State,
    stack: Vec<State>,
}

pub struct GraphicsContext<'c> {
    sk: &'c skia_safe::Canvas,
    state: &'c mut GState,
}

fn rect(x: f64, y: f64, w: f64, h: f64) -> Rect {
    Rect::new(x as f32, y as f32, (x + w) as f32, (y + h) as f32)
}

impl<'c> GraphicsContext<'c> {
    pub fn new(sk: &'c skia_safe::Canvas, state: &'c mut GState) -> Self {
        GraphicsContext { sk, state }
    }

    /// The Skia canvas underneath (for things JavaFX does with nodes rather than the canvas, like SVG icons).
    pub fn skia(&self) -> &skia_safe::Canvas {
        self.sk
    }

    pub fn save(&mut self) {
        self.sk.save();
        self.state.stack.push(self.state.current.clone());
    }

    pub fn restore(&mut self) {
        if let Some(s) = self.state.stack.pop() {
            self.state.current = s;
            self.sk.restore();
        }
    }

    pub fn translate(&mut self, x: f64, y: f64) {
        self.sk.translate((x as f32, y as f32));
    }

    pub fn rotate(&mut self, degrees: f64) {
        self.sk.rotate(degrees as f32, None);
    }

    pub fn scale(&mut self, x: f64, y: f64) {
        self.sk.scale((x as f32, y as f32));
    }

    /// `transform(mxx, myx, mxy, myy, mxt, myt)`
    pub fn transform(&mut self, mxx: f64, myx: f64, mxy: f64, myy: f64, mxt: f64, myt: f64) {
        let m = skia_safe::Matrix::new_all(mxx as f32, mxy as f32, mxt as f32, myx as f32, myy as f32, myt as f32, 0.0, 0.0, 1.0);
        self.sk.concat(&m);
    }

    pub fn set_fill(&mut self, paint: impl Into<Paint>) {
        self.state.current.fill = paint.into();
    }

    pub fn get_fill(&self) -> &Paint {
        &self.state.current.fill
    }

    pub fn set_stroke(&mut self, paint: impl Into<Paint>) {
        self.state.current.stroke = paint.into();
    }

    pub fn set_line_width(&mut self, width: f64) {
        if width > 0.0 && width.is_finite() {
            self.state.current.line_width = width;
        }
    }

    pub fn get_line_width(&self) -> f64 {
        self.state.current.line_width
    }

    pub fn set_line_cap_round(&mut self) {
        self.state.current.cap = paint::Cap::Round;
        self.state.current.join = paint::Join::Round;
    }

    pub fn set_global_alpha(&mut self, alpha: f64) {
        if !alpha.is_nan() {
            self.state.current.alpha = alpha.clamp(0.0, 1.0);
        }
    }

    pub fn get_global_alpha(&self) -> f64 {
        self.state.current.alpha
    }

    pub fn set_global_blend_mode(&mut self, mode: BlendMode) {
        self.state.current.blend = mode;
    }

    pub fn set_image_smoothing(&mut self, smoothing: bool) {
        self.state.current.smoothing = smoothing;
    }

    pub fn set_font(&mut self, font: Font) {
        self.state.current.font = font;
    }

    pub fn get_font(&self) -> &Font {
        &self.state.current.font
    }

    pub fn set_text_align(&mut self, align: TextAlignment) {
        self.state.current.align = align;
    }

    fn paint_for(&self, source: &Paint, bounds: Rect) -> skia_safe::Paint {
        let s = &self.state.current;
        let mut p = skia_safe::Paint::default();
        p.set_anti_alias(true);
        s.blend.apply(&mut p);
        match source {
            Paint::Color(c) => {
                let mut c4 = c.color4f();
                c4.a *= s.alpha as f32;
                p.set_color4f(c4, None);
            }
            Paint::Linear(g) => {
                p.set_shader(g.shader(bounds));
                p.set_alpha_f(s.alpha as f32);
            }
            Paint::Radial(g) => {
                p.set_shader(g.shader(bounds));
                p.set_alpha_f(s.alpha as f32);
            }
        }
        p
    }

    fn fill_paint(&self, bounds: Rect) -> skia_safe::Paint {
        self.paint_for(&self.state.current.fill, bounds)
    }

    fn stroke_paint(&self, bounds: Rect) -> skia_safe::Paint {
        let s = &self.state.current;
        let mut p = self.paint_for(&s.stroke, bounds);
        p.set_style(paint::Style::Stroke);
        p.set_stroke_width(s.line_width as f32);
        p.set_stroke_cap(s.cap);
        p.set_stroke_join(s.join);
        p.set_stroke_miter(s.miter as f32);
        p
    }

    pub fn clear_rect(&mut self, x: f64, y: f64, w: f64, h: f64) {
        let mut p = skia_safe::Paint::default();
        p.set_blend_mode(skia_safe::BlendMode::Clear);
        p.set_anti_alias(true);
        self.sk.draw_rect(rect(x, y, w, h), &p);
    }

    pub fn fill_rect(&mut self, x: f64, y: f64, w: f64, h: f64) {
        // JavaFX draws nothing for an empty or inverted rectangle.
        if !(w > 0.0 && h > 0.0) {
            return;
        }
        let r = rect(x, y, w, h);
        self.sk.draw_rect(r, &self.fill_paint(r));
    }

    pub fn stroke_rect(&mut self, x: f64, y: f64, w: f64, h: f64) {
        if w < 0.0 || h < 0.0 {
            return;
        }
        let r = rect(x, y, w, h);
        self.sk.draw_rect(r, &self.stroke_paint(r));
    }

    fn round(x: f64, y: f64, w: f64, h: f64, arc_width: f64, arc_height: f64) -> RRect {
        RRect::new_rect_xy(rect(x, y, w, h), (arc_width.min(w) / 2.0) as f32, (arc_height.min(h) / 2.0) as f32)
    }

    pub fn fill_round_rect(&mut self, x: f64, y: f64, w: f64, h: f64, arc_width: f64, arc_height: f64) {
        if !(w > 0.0 && h > 0.0) {
            return;
        }
        let p = self.fill_paint(rect(x, y, w, h));
        self.sk.draw_rrect(Self::round(x, y, w, h, arc_width, arc_height), &p);
    }

    pub fn stroke_round_rect(&mut self, x: f64, y: f64, w: f64, h: f64, arc_width: f64, arc_height: f64) {
        if w < 0.0 || h < 0.0 {
            return;
        }
        let p = self.stroke_paint(rect(x, y, w, h));
        self.sk.draw_rrect(Self::round(x, y, w, h, arc_width, arc_height), &p);
    }

    pub fn fill_oval(&mut self, x: f64, y: f64, w: f64, h: f64) {
        if !(w > 0.0 && h > 0.0) {
            return;
        }
        let r = rect(x, y, w, h);
        self.sk.draw_oval(r, &self.fill_paint(r));
    }

    pub fn stroke_oval(&mut self, x: f64, y: f64, w: f64, h: f64) {
        if w < 0.0 || h < 0.0 {
            return;
        }
        let r = rect(x, y, w, h);
        self.sk.draw_oval(r, &self.stroke_paint(r));
    }

    /// Angles in degrees, counter-clockwise from three o'clock (JavaFX); Skia turns the other way.
    #[allow(clippy::too_many_arguments)]
    pub fn stroke_arc(&mut self, x: f64, y: f64, w: f64, h: f64, start_angle: f64, arc_extent: f64, closure: ArcType) {
        if w < 0.0 || h < 0.0 {
            return;
        }
        let r = rect(x, y, w, h);
        let p = self.stroke_paint(r);
        let mut path = PathBuilder::new();
        if closure == ArcType::Round {
            path.move_to((r.center_x(), r.center_y()));
            path.arc_to(r, -start_angle as f32, -arc_extent as f32, false);
        } else {
            path.arc_to(r, -start_angle as f32, -arc_extent as f32, true);
        }
        if closure != ArcType::Open {
            path.close();
        }
        self.sk.draw_path(&path.detach(), &p);
    }

    pub fn stroke_line(&mut self, x1: f64, y1: f64, x2: f64, y2: f64) {
        let bounds = Rect::new(x1.min(x2) as f32, y1.min(y2) as f32, x1.max(x2) as f32, y1.max(y2) as f32);
        let p = self.stroke_paint(bounds);
        self.sk.draw_line((x1 as f32, y1 as f32), (x2 as f32, y2 as f32), &p);
    }

    fn polygon(xs: &[f64], ys: &[f64], n: usize) -> skia_safe::Path {
        let mut path = PathBuilder::new();
        for i in 0..n.min(xs.len()).min(ys.len()) {
            let point = (xs[i] as f32, ys[i] as f32);
            if i == 0 {
                path.move_to(point);
            } else {
                path.line_to(point);
            }
        }
        path.close();
        path.detach()
    }

    pub fn fill_polygon(&mut self, xs: &[f64], ys: &[f64], n: usize) {
        let path = Self::polygon(xs, ys, n);
        let p = self.fill_paint(*path.bounds());
        self.sk.draw_path(&path, &p);
    }

    pub fn stroke_polygon(&mut self, xs: &[f64], ys: &[f64], n: usize) {
        let path = Self::polygon(xs, ys, n);
        let p = self.stroke_paint(*path.bounds());
        self.sk.draw_path(&path, &p);
    }

    /// `beginPath() .. clip()`: later drawing stays inside the path, until `restore`.
    pub fn clip_path(&mut self, path: &skia_safe::Path) {
        self.sk.clip_path(path, skia_safe::ClipOp::Intersect, true);
    }

    /// Fills / strokes any Skia path with the current paints.
    pub fn fill_path(&mut self, path: &skia_safe::Path) {
        let p = self.fill_paint(*path.bounds());
        self.sk.draw_path(path, &p);
    }

    pub fn stroke_path(&mut self, path: &skia_safe::Path) {
        let p = self.stroke_paint(*path.bounds());
        self.sk.draw_path(path, &p);
    }

    /// `fillText(text, x, y)` with the baseline at y.
    pub fn fill_text(&mut self, text: &str, x: f64, y: f64) {
        if text.is_empty() {
            return;
        }
        let font = self.state.current.font.clone();
        let width = font.measure(text);
        let mut x = match self.state.current.align {
            TextAlignment::Left => x,
            TextAlignment::Center => x - width / 2.0,
            TextAlignment::Right => x - width,
        };
        let bounds = rect(x, y - font.size, width, font.size);
        let p = self.fill_paint(bounds);
        for (face, run) in font.runs(text) {
            self.sk.draw_str(run, (x as f32, y as f32), &face, &p);
            x += face.measure_str(run, None).0 as f64;
        }
    }

    fn image_paint(&self) -> (SamplingOptions, skia_safe::Paint) {
        let s = &self.state.current;
        let filter = if s.smoothing { FilterMode::Linear } else { FilterMode::Nearest };
        let mut p = skia_safe::Paint::default();
        p.set_anti_alias(false);
        s.blend.apply(&mut p);
        p.set_alpha_f(s.alpha as f32);
        (SamplingOptions::new(filter, MipmapMode::None), p)
    }

    pub fn draw_image(&mut self, image: &Image, x: f64, y: f64) {
        self.draw_image_sized(image, x, y, image.width(), image.height());
    }

    pub fn draw_image_sized(&mut self, image: &Image, x: f64, y: f64, w: f64, h: f64) {
        self.draw_image_region(image, 0.0, 0.0, image.width(), image.height(), x, y, w, h);
    }

    /// `drawImage(img, sx, sy, sw, sh, dx, dy, dw, dh)`; a negative destination size mirrors.
    #[allow(clippy::too_many_arguments)]
    pub fn draw_image_region(&mut self, image: &Image, sx: f64, sy: f64, sw: f64, sh: f64, dx: f64, dy: f64, dw: f64, dh: f64) {
        let Some(sk_image) = image.skia() else { return };
        if dw == 0.0 || dh == 0.0 || sw == 0.0 || sh == 0.0 {
            return;
        }
        let (sampling, p) = self.image_paint();
        let src = rect(sx, sy, sw, sh);
        let flip = dw < 0.0 || dh < 0.0;
        if flip {
            self.sk.save();
            self.sk.translate((dx as f32, dy as f32));
            self.sk.scale((if dw < 0.0 { -1.0 } else { 1.0 }, if dh < 0.0 { -1.0 } else { 1.0 }));
            let dst = rect(0.0, 0.0, dw.abs(), dh.abs());
            self.sk.draw_image_rect_with_sampling_options(sk_image, Some((&src, SrcRectConstraint::Strict)), dst, sampling, &p);
            self.sk.restore();
        } else {
            let dst = rect(dx, dy, dw, dh);
            self.sk.draw_image_rect_with_sampling_options(sk_image, Some((&src, SrcRectConstraint::Strict)), dst, sampling, &p);
        }
    }
}
