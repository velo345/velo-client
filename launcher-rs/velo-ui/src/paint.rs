//! Painting with Skia, following NGRegion / NGText / NGShape: background fills, borders, shapes, text, images,
//! canvases, effects, clips, opacity and transforms.

use skia_safe::canvas::SaveLayerRec;
use skia_safe::gradient_shader::{self, GradientShaderColors};
use skia_safe::{
    color_filters, image_filters, BlendMode, Canvas, ClipOp, Color4f, FilterMode, Matrix, MipmapMode, Paint as SkPaint, PathBuilder, Point,
    RRect, Rect, SamplingOptions, TileMode,
};

use crate::color::Rgba;
use crate::node::*;
use crate::scene::{cap, fill_rrect, geometry_path, join};
use crate::style::{BorderStroke, Computed, StrokeType};
use crate::text;
use crate::ui::{Ui, WindowId};
use crate::value::{Paint, Shadow, Size, Stop};

pub(crate) fn color4f(c: Rgba) -> Color4f {
    Color4f::new(c.r as f32, c.g as f32, c.b as f32, c.a as f32)
}

fn gradient(stops: &[Stop]) -> (Vec<Color4f>, Vec<f32>) {
    (stops.iter().map(|s| color4f(s.color)).collect(), stops.iter().map(|s| s.offset.clamp(0.0, 1.0) as f32).collect())
}

/// A Skia paint for a JavaFX paint filling the shape whose box is `bounds`.
pub fn paint_for(paint: &Paint, bounds: Rect) -> SkPaint {
    let mut p = SkPaint::default();
    p.set_anti_alias(true);
    match paint {
        Paint::Color(c) => {
            p.set_color4f(color4f(*c), None);
        }
        Paint::Linear { from, to, proportional, reflect, repeat, stops } => {
            let tile = if *reflect {
                TileMode::Mirror
            } else if *repeat {
                TileMode::Repeat
            } else {
                TileMode::Clamp
            };
            let (colors, offsets) = gradient(stops);
            // proportional gradients live in the unit square and are stretched to the box
            let (a, b, local) = if *proportional {
                let m = Matrix::new_all(bounds.width().max(1e-3), 0.0, bounds.left, 0.0, bounds.height().max(1e-3), bounds.top, 0.0, 0.0, 1.0);
                (Point::new(from.0 as f32, from.1 as f32), Point::new(to.0 as f32, to.1 as f32), Some(m))
            } else {
                (Point::new(from.0 as f32, from.1 as f32), Point::new(to.0 as f32, to.1 as f32), None)
            };
            if let Some(shader) = gradient_shader::linear(
                (a, b),
                GradientShaderColors::ColorsInSpace(&colors, None),
                Some(&offsets[..]),
                tile,
                Some(gradient_shader::Flags::INTERPOLATE_COLORS_IN_PREMUL),
                local.as_ref(),
            ) {
                p.set_shader(shader);
            }
        }
        Paint::Pattern { image, x, y, width, height } => {
            let mut m = Matrix::translate((*x as f32, *y as f32));
            m.pre_scale(((*width / image.width()) as f32, (*height / image.height()) as f32), None);
            let sampling = SamplingOptions::new(FilterMode::Linear, MipmapMode::None);
            if let Some(shader) = image.skia().to_shader((TileMode::Repeat, TileMode::Repeat), sampling, Some(&m)) {
                p.set_shader(shader);
            }
        }
        Paint::Radial { focus_angle, focus_distance, center, radius, proportional_center, proportional_radius, stops } => {
            let (colors, offsets) = gradient(stops);
            let proportional = *proportional_center && *proportional_radius;
            let (c, r, local) = if proportional {
                let m = Matrix::new_all(bounds.width().max(1e-3), 0.0, bounds.left, 0.0, bounds.height().max(1e-3), bounds.top, 0.0, 0.0, 1.0);
                (Point::new(center.0 as f32, center.1 as f32), *radius as f32, Some(m))
            } else {
                let cx = if *proportional_center { bounds.left + center.0 as f32 * bounds.width() } else { center.0 as f32 };
                let cy = if *proportional_center { bounds.top + center.1 as f32 * bounds.height() } else { center.1 as f32 };
                let r = if *proportional_radius { (*radius as f32) * bounds.width().min(bounds.height()) } else { *radius as f32 };
                (Point::new(cx, cy), r, None)
            };
            let angle = focus_angle.to_radians();
            let d = focus_distance.clamp(-0.99, 0.99) as f32 * r;
            let focus = Point::new(c.x + d * angle.cos() as f32, c.y + d * angle.sin() as f32);
            if let Some(shader) = gradient_shader::two_point_conical(
                focus,
                0.0,
                c,
                r.max(1e-4),
                GradientShaderColors::ColorsInSpace(&colors, None),
                Some(&offsets[..]),
                TileMode::Clamp,
                Some(gradient_shader::Flags::INTERPOLATE_COLORS_IN_PREMUL),
                local.as_ref(),
            ) {
                p.set_shader(shader);
            }
        }
    }
    p
}

/// DropShadow / InnerShadow (Decora's gaussian: sigma a third of the radius, spread boosts the alpha).
pub fn shadow_filter(s: &Shadow) -> Option<skia_safe::ImageFilter> {
    let sigma = (s.radius / 3.0) as f32;
    let gain = (1.0 / (1.0 - s.spread.clamp(0.0, 0.996))) as f32;
    let tint = color_filters::blend(Color4f::new(s.color.r as f32, s.color.g as f32, s.color.b as f32, s.color.a as f32).to_color(), BlendMode::SrcIn)?;
    let boost = |a_mul: f32, invert: bool| {
        #[rustfmt::skip]
        let m: [f32; 20] = if invert {
            [0.0, 0.0, 0.0, 0.0, 0.0,  0.0, 0.0, 0.0, 0.0, 0.0,  0.0, 0.0, 0.0, 0.0, 0.0,  0.0, 0.0, 0.0, -1.0, 1.0]
        } else {
            [0.0, 0.0, 0.0, 0.0, 0.0,  0.0, 0.0, 0.0, 0.0, 0.0,  0.0, 0.0, 0.0, 0.0, 0.0,  0.0, 0.0, 0.0, a_mul, 0.0]
        };
        color_filters::matrix_row_major(&m, None)
    };
    if !s.inner {
        let mut f = if sigma > 0.0 { image_filters::blur((sigma, sigma), None, None, None) } else { image_filters::offset((0.0, 0.0), None, None) };
        if s.spread > 0.0 {
            f = image_filters::color_filter(boost(gain, false), f, None);
        }
        let f = image_filters::color_filter(tint, f, None);
        let f = image_filters::offset((s.dx as f32, s.dy as f32), f, None);
        image_filters::merge([f, None], None)
    } else {
        // outside of the shape, offset and blurred, kept inside the shape
        let inverted = image_filters::color_filter(boost(0.0, true), None, skia_safe::image_filters::CropRect::NO_CROP_RECT);
        let moved = image_filters::offset((s.dx as f32, s.dy as f32), inverted, None);
        let mut f = if sigma > 0.0 { image_filters::blur((sigma, sigma), None, moved, None) } else { moved };
        if s.spread > 0.0 {
            f = image_filters::color_filter(boost(gain, false), f, None);
        }
        let f = image_filters::color_filter(tint, f, None);
        image_filters::blend(BlendMode::SrcATop, None, f, None)
    }
}

fn effect_filter(effect: &Effect) -> Option<skia_safe::ImageFilter> {
    match effect {
        Effect::Shadow(s) => shadow_filter(s),
        Effect::GaussianBlur { radius } => image_filters::blur(((*radius / 3.0) as f32, (*radius / 3.0) as f32), None, None, None),
        Effect::ColorAdjust { hue, saturation, brightness, contrast } => color_adjust(*hue, *saturation, *brightness, *contrast),
        // done with a matrix in `paint_node`; only its input is a filter
        Effect::Perspective { input, .. } => input.as_deref().and_then(effect_filter),
    }
}

/// JavaFX's `ColorAdjust` (its `ColorAdjust.frag`): contrast around 0.5, then hue, saturation and brightness in HSB.
fn color_adjust(hue: f64, saturation: f64, brightness: f64, contrast: f64) -> Option<skia_safe::ImageFilter> {
    thread_local! {
        static EFFECT: Option<skia_safe::RuntimeEffect> = skia_safe::RuntimeEffect::make_for_color_filter(
            "uniform half hue; uniform half saturation; uniform half brightness; uniform half contrast;
            half3 rgb_to_hsb(half3 v) {
                half cmax = max(max(v.r, v.g), v.b);
                half cmin = min(min(v.r, v.g), v.b);
                half h = 0; half s = 0;
                if (cmax > cmin) {
                    half3 c = (cmax - v) / (cmax - cmin);
                    if (v.r == cmax) { h = c.b - c.g; }
                    else if (v.g == cmax) { h = 2.0 + c.r - c.b; }
                    else { h = 4.0 + c.g - c.r; }
                    h /= 6.0;
                    if (h < 0.0) { h += 1.0; }
                    s = (cmax - cmin) / cmax;
                }
                return half3(h, s, cmax);
            }
            half3 hsb_to_rgb(half3 v) {
                half h = (v.x - floor(v.x)) * 6.0;
                half f = h - floor(h);
                half p = v.z * (1.0 - v.y);
                half q = v.z * (1.0 - (v.y * f));
                half t = v.z * (1.0 - (v.y * (1.0 - f)));
                h = floor(h);
                if (h < 1.0) { return half3(v.z, t, p); }
                else if (h < 2.0) { return half3(q, v.z, p); }
                else if (h < 3.0) { return half3(p, v.z, t); }
                else if (h < 4.0) { return half3(p, q, v.z); }
                else if (h < 5.0) { return half3(t, p, v.z); }
                return half3(v.z, p, q);
            }
            half4 main(half4 premul) {
                half4 src = premul;
                if (src.a > 0.0) { src.rgb /= src.a; }
                half3 rgb = ((src.rgb - 0.5) * contrast) + 0.5;
                half3 hsb = rgb_to_hsb(rgb);
                hsb.x += hue;
                if (hsb.x < 0.0) { hsb.x += 1.0; } else if (hsb.x > 1.0) { hsb.x -= 1.0; }
                if (saturation > 1.0) { hsb.y += (1.0 - hsb.y) * (saturation - 1.0); } else { hsb.y *= saturation; }
                if (brightness > 1.0) { half brt = brightness - 1.0; hsb.y *= 1.0 - brt; hsb.z += (1.0 - hsb.z) * brt; }
                else { hsb.z *= brightness; }
                hsb.yz = clamp(hsb.yz, 0.0, 1.0);
                return half4(src.a * hsb_to_rgb(hsb), src.a);
            }",
            None
        ).ok();
    }
    // the peer's uniforms: hue / 2, saturation + 1, brightness + 1, contrast (positive tripled) + 1
    let c = if contrast > 0.0 { contrast * 3.0 } else { contrast } + 1.0;
    let mut data = Vec::new();
    for v in [(hue / 2.0) as f32, (saturation + 1.0) as f32, (brightness + 1.0) as f32, c as f32] {
        data.extend_from_slice(&v.to_ne_bytes());
    }
    EFFECT.with(|e| {
        let filter = e.as_ref()?.make_color_filter(skia_safe::Data::new_copy(&data), None)?;
        image_filters::color_filter(filter, None, None)
    })
}

/// The matrix that takes a `w` x `h` node into a `PerspectiveTransform`'s quad.
fn perspective_matrix(quad: &[f64; 8], w: f64, h: f64) -> Option<Matrix> {
    use skia_safe::Point;
    let src = [Point::new(0.0, 0.0), Point::new(w as f32, 0.0), Point::new(w as f32, h as f32), Point::new(0.0, h as f32)];
    let dst = [0, 2, 4, 6].map(|i| Point::new(quad[i] as f32, quad[i + 1] as f32));
    Matrix::from_poly_to_poly(&src, &dst)
}

fn region_shape(c: &Computed, svg: &str, w: f64, h: f64, insets: [f64; 4]) -> Option<skia_safe::Path> {
    let path = skia_safe::utils::parse_path::from_svg(svg)?;
    let b = path.compute_tight_bounds();
    let (x, y) = (insets[3] as f32, insets[0] as f32);
    let (aw, ah) = ((w - insets[1] - insets[3]) as f32, (h - insets[0] - insets[2]) as f32);
    let mut m = Matrix::new_identity();
    if c.scale_shape {
        if b.width() <= 0.0 || b.height() <= 0.0 {
            return None;
        }
        m.pre_translate((x, y));
        m.pre_scale((aw / b.width(), ah / b.height()), None);
        m.pre_translate((-b.left, -b.top));
    } else if c.position_shape {
        m.pre_translate((x + (aw - b.width()) / 2.0 - b.left, y + (ah - b.height()) / 2.0 - b.top));
    }
    Some(path.make_transform(&m))
}

fn radius_px(s: Size, w: f64, h: f64, em: f64) -> f32 {
    match s {
        Size::Px(v) => v as f32,
        Size::Em(v) => (v * em) as f32,
        Size::Percent(p) => (p / 100.0 * w.min(h)) as f32,
    }
}

pub(crate) fn paint_region(canvas: &Canvas, c: &Computed, w: f64, h: f64) {
    if w <= 0.0 || h <= 0.0 {
        return;
    }
    let em = c.font.size;
    let shape = c.shape.as_deref().filter(|s| !s.is_empty());
    for fill in &c.background {
        if fill.paint.is_invisible() {
            continue;
        }
        if let Some(svg) = shape {
            if let Some(path) = region_shape(c, svg, w, h, fill.insets) {
                let b = *path.bounds();
                canvas.draw_path(&path, &paint_for(&fill.paint, b));
            }
            continue;
        }
        let rr = fill_rrect(fill, w, h, em);
        let r = *rr.rect();
        if r.width() <= 0.0 || r.height() <= 0.0 {
            continue;
        }
        canvas.draw_rrect(rr, &paint_for(&fill.paint, r));
    }
    for border in &c.border {
        if let Some(svg) = shape {
            if let Some(path) = region_shape(c, svg, w, h, border.insets) {
                let b = *path.bounds();
                let mut p = paint_for(&border.paints[0], b);
                p.set_style(skia_safe::paint::Style::Stroke);
                p.set_stroke_width(border.widths[0] as f32);
                canvas.draw_path(&path, &p);
            }
            continue;
        }
        paint_border(canvas, border, w, h, em);
    }
}

fn dash(p: &mut SkPaint, border: &BorderStroke) {
    if let Some(d) = &border.dashes {
        let list: Vec<f32> = d.iter().map(|v| *v as f32).collect();
        if let Some(effect) = skia_safe::PathEffect::dash(&list, 0.0) {
            p.set_path_effect(effect);
        }
        if border.round_cap {
            p.set_stroke_cap(skia_safe::paint::Cap::Round);
        }
    }
}

fn paint_border(canvas: &Canvas, border: &BorderStroke, w: f64, h: f64, em: f64) {
    let widths = border.widths;
    let shift = |side: usize| -> f64 {
        match border.stroke_type {
            StrokeType::Outside => -widths[side] / 2.0,
            StrokeType::Inside => widths[side] / 2.0,
            StrokeType::Centered => 0.0,
        }
    };
    let t = (border.insets[0] + shift(0)) as f32;
    let r = (w - border.insets[1] - shift(1)) as f32;
    let b = (h - border.insets[2] - shift(2)) as f32;
    let l = (border.insets[3] + shift(3)) as f32;
    if r < l || b < t {
        return;
    }
    let radii: Vec<f32> = border.radii.iter().map(|s| radius_px(*s, w, h, em)).collect();
    let uniform_paint = border.paints.iter().all(|p| *p == border.paints[0]);
    let uniform_width = widths.iter().all(|v| *v == widths[0]);
    let points: Vec<Point> = radii.iter().map(|v| Point::new(*v, *v)).collect();
    let rect = Rect::new(l, t, r, b);
    if uniform_paint && uniform_width {
        if widths[0] <= 0.0 || border.paints[0].is_invisible() {
            return;
        }
        let mut p = paint_for(&border.paints[0], rect);
        p.set_style(skia_safe::paint::Style::Stroke);
        p.set_stroke_width(widths[0] as f32);
        dash(&mut p, border);
        if radii.iter().all(|v| *v == 0.0) {
            canvas.draw_rect(rect, &p);
        } else {
            canvas.draw_rrect(RRect::new_rect_radii(rect, &[points[0], points[1], points[2], points[3]]), &p);
        }
        return;
    }
    // sides differ: each side is its own path, from the middle of one corner to the middle of the next
    let clamp = |v: f32| v.min(rect.width() / 2.0).min(rect.height() / 2.0).max(0.0);
    let (tl, tr, br, bl) = (clamp(radii[0]), clamp(radii[1]), clamp(radii[2]), clamp(radii[3]));
    let corner = |cx: f32, cy: f32, rad: f32| Rect::new(cx - rad, cy - rad, cx + rad, cy + rad);
    for side in 0..4 {
        if widths[side] <= 0.0 || border.paints[side].is_invisible() {
            continue;
        }
        let mut path = PathBuilder::new();
        match side {
            0 => {
                if tl > 0.0 {
                    path.add_arc(corner(l + tl, t + tl, tl), 225.0, 45.0);
                    path.line_to((r - tr, t));
                } else {
                    path.move_to((l - if widths[3] > 0.0 { widths[3] as f32 / 2.0 } else { 0.0 }, t));
                    path.line_to((r - tr, t));
                }
                if tr > 0.0 {
                    path.arc_to(corner(r - tr, t + tr, tr), 270.0, 45.0, false);
                } else {
                    path.line_to((r + if widths[1] > 0.0 { widths[1] as f32 / 2.0 } else { 0.0 }, t));
                }
            }
            1 => {
                if tr > 0.0 {
                    path.add_arc(corner(r - tr, t + tr, tr), 315.0, 45.0);
                } else {
                    path.move_to((r, t));
                }
                path.line_to((r, b - br));
                if br > 0.0 {
                    path.arc_to(corner(r - br, b - br, br), 0.0, 45.0, false);
                }
            }
            2 => {
                if br > 0.0 {
                    path.add_arc(corner(r - br, b - br, br), 45.0, 45.0);
                    path.line_to((l + bl, b));
                } else {
                    path.move_to((r + if widths[1] > 0.0 { widths[1] as f32 / 2.0 } else { 0.0 }, b));
                    path.line_to((l + bl, b));
                }
                if bl > 0.0 {
                    path.arc_to(corner(l + bl, b - bl, bl), 90.0, 45.0, false);
                } else {
                    path.line_to((l - if widths[3] > 0.0 { widths[3] as f32 / 2.0 } else { 0.0 }, b));
                }
            }
            _ => {
                if bl > 0.0 {
                    path.add_arc(corner(l + bl, b - bl, bl), 135.0, 45.0);
                } else {
                    path.move_to((l, b));
                }
                path.line_to((l, t + tl));
                if tl > 0.0 {
                    path.arc_to(corner(l + tl, t + tl, tl), 180.0, 45.0, false);
                }
            }
        }
        let mut p = paint_for(&border.paints[side], rect);
        p.set_style(skia_safe::paint::Style::Stroke);
        p.set_stroke_width(widths[side] as f32);
        dash(&mut p, border);
        canvas.draw_path(&path.detach(), &p);
    }
}


// ---- pictures kept between frames ----

/// What the painter keeps between frames: a picture of each filtered leaf node (a shadow is a blurred offscreen layer, a
/// millisecond or more each frame, for something that rarely changes) and a GPU copy of each canvas's picture that is
/// updated in place (a new picture every frame used to be a texture made and freed every frame).
#[derive(Default)]
pub(crate) struct PaintCache {
    frame: u64,
    layers: std::collections::HashMap<NodeId, LayerPicture>,
    canvases: std::collections::HashMap<NodeId, CanvasCopy>,
}

struct LayerPicture {
    image: skia_safe::Image,
    /// drawn for a GPU window (a picture kept from a snapshot on the CPU is drawn again)
    gpu: bool,
    version: u32,
    /// the node's computed style when drawn (a restyle caused by an ancestor does not repaint the node itself)
    style: usize,
    key: [f32; 4],
    size: (i32, i32),
    node_size: (f64, f64),
    used: u64,
}

struct CanvasCopy {
    surface: skia_safe::Surface,
    serial: u64,
    size: (i32, i32),
    used: u64,
}

fn cache_on() -> bool {
    static ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ON.get_or_init(|| std::env::var_os("VELO_NO_PAINT_CACHE").is_none())
}

/// How far a filter's result reaches past the node's box (None: not a filter that can be kept as a picture).
fn effect_reach(effect: &Effect) -> Option<f32> {
    match effect {
        Effect::Shadow(s) if s.inner => Some(1.0),
        Effect::Shadow(s) => Some((s.radius + s.dx.abs().max(s.dy.abs()) + 4.0) as f32),
        Effect::GaussianBlur { radius } => Some((*radius + 4.0) as f32),
        Effect::ColorAdjust { .. } => Some(1.0),
        Effect::Perspective { .. } => None,
    }
}

impl Ui {
    /// Paints a window's scene and its popups onto `canvas` (already scaled to the window's pixel density).
    pub fn paint_window(&mut self, win: WindowId, canvas: &Canvas) {
        let Some(w) = self.windows.get_mut(win.0) else { return };
        w.needs_paint = false;
        let root = w.root;
        let overlays = w.overlays.clone();
        self.paint_cache.frame += 1;
        self.paint_node(canvas, root);
        for o in overlays {
            self.paint_node(canvas, o);
        }
        let frame = self.paint_cache.frame;
        if frame % 120 == 0 {
            self.paint_cache.layers.retain(|_, l| l.used + 240 > frame);
            self.paint_cache.canvases.retain(|_, c| c.used + 240 > frame);
        }
    }

    /// Drops every picture kept between frames (the GPU context went away or the memory is wanted).
    pub fn forget_paint_cache(&mut self) {
        self.paint_cache.layers.clear();
        self.paint_cache.canvases.clear();
    }

    /// A leaf node whose look is a filter over its own drawing (slider thumb, glow): drawn into a picture once and shown from
    /// it while the node, its size and its place on the pixel grid stay as they were. True if it was drawn.
    fn paint_filtered_leaf(&mut self, canvas: &Canvas, id: NodeId, opacity: f64, blend: Option<BlendMode>, filter: &skia_safe::ImageFilter, effect: &Effect) -> bool {
        if !cache_on() {
            return false;
        }
        let Some(n) = self.get(id) else { return false };
        if !n.children.is_empty() || n.clip.is_some() || !matches!(n.kind, Kind::Region | Kind::Pane | Kind::StackPane | Kind::HBox { .. } | Kind::VBox { .. } | Kind::Labeled(_) | Kind::Shape(_)) {
            return false;
        }
        let Some(reach) = effect_reach(effect) else { return false };
        let (w, h, version, style) = (n.width, n.height, n.paint_version, std::rc::Rc::as_ptr(&n.style) as *const () as usize);
        let m = canvas.local_to_device_as_3x3();
        if !m.is_scale_translate() {
            return false;
        }
        let (sx, sy, tx, ty) = (m.scale_x(), m.scale_y(), m.translate_x(), m.translate_y());
        if ![sx, sy, tx, ty].iter().all(|v| v.is_finite()) || sx == 0.0 || sy == 0.0 {
            return false;
        }
        let reach = reach + 2.0;
        let (ax, bx) = (sx * -reach, sx * (w as f32 + reach));
        let (ay, by) = (sy * -reach, sy * (h as f32 + reach));
        let (ox, oy) = ((tx + ax.min(bx)).floor() as i32, (ty + ay.min(by)).floor() as i32);
        let (right, bottom) = ((tx + ax.max(bx)).ceil() as i32, (ty + ay.max(by)).ceil() as i32);
        let size = (right - ox, bottom - oy);
        if size.0 <= 0 || size.1 <= 0 || size.0 > 1500 || size.1 > 1500 {
            return false;
        }
        let key = [sx, sy, tx - ox as f32, ty - oy as f32];
        let frame = self.paint_cache.frame;
        let gpu = canvas.recording_context().is_some();
        let fresh = self.paint_cache.layers.get(&id).is_some_and(|l| l.gpu == gpu && l.version == version && l.style == style && l.key == key && l.size == size && l.node_size == (w, h));
        if !fresh {
            let info = skia_safe::ImageInfo::new_n32_premul(size, None);
            let Some(mut surface) = canvas.new_surface(&info, Some(&surface_props())) else { return false };
            {
                let c = surface.canvas();
                c.clear(skia_safe::Color::TRANSPARENT);
                c.translate((-ox as f32, -oy as f32));
                c.concat(&m);
                let mut p = SkPaint::default();
                p.set_image_filter(filter.clone());
                c.save_layer(&SaveLayerRec::default().paint(&p));
                self.paint_content(c, id);
                c.restore();
            }
            let image = surface.image_snapshot();
            self.paint_cache.layers.insert(id, LayerPicture { image, gpu, version, style, key, size, node_size: (w, h), used: frame });
        }
        let Some(entry) = self.paint_cache.layers.get_mut(&id) else { return false };
        entry.used = frame;
        let mut p = SkPaint::default();
        p.set_alpha_f(opacity as f32);
        if let Some(b) = blend {
            if b == BlendMode::Plus {
                p.set_blender(velo_canvas::javafx_add());
            } else {
                p.set_blend_mode(b);
            }
        }
        canvas.save();
        canvas.reset_matrix();
        canvas.draw_image_rect_with_sampling_options(&entry.image, None, Rect::from_xywh(ox as f32, oy as f32, size.0 as f32, size.1 as f32), SamplingOptions::new(FilterMode::Nearest, MipmapMode::None), &p);
        canvas.restore();
        true
    }

    /// A canvas's picture as a GPU image kept for the node: the pixels go into the same texture every time (None: draw the picture itself).
    fn canvas_copy(&mut self, canvas: &Canvas, id: NodeId, image: &crate::image::Image) -> Option<skia_safe::Image> {
        if !cache_on() || canvas.recording_context().is_none() {
            return None;
        }
        let pic = image.skia();
        // already on the GPU (a 3D viewer's frame)
        if pic.is_texture_backed() {
            return None;
        }
        let size = (pic.width(), pic.height());
        let frame = self.paint_cache.frame;
        let fresh = !self.paint_cache.canvases.get(&id).is_some_and(|c| c.size == size);
        if fresh {
            let info = skia_safe::ImageInfo::new_n32_premul(size, None);
            let surface = canvas.new_surface(&info, Some(&surface_props()))?;
            self.paint_cache.canvases.insert(id, CanvasCopy { surface, serial: 0, size, used: frame });
        }
        let entry = self.paint_cache.canvases.get_mut(&id)?;
        entry.used = frame;
        if entry.serial != image.serial() {
            let pixels = pic.peek_pixels()?;
            entry.surface.write_pixels_from_pixmap(&pixels, (0, 0));
            entry.serial = image.serial();
        }
        Some(entry.surface.image_snapshot())
    }

    /// True while something on screen changes without any event (animated images, spinners, the caret).
    pub fn next_repaint_in(&self, win: WindowId) -> Option<std::time::Duration> {
        let mut next = self.frame_deadline.get(&win.0).copied();
        if let Some(focus) = self.focus_owner(win) {
            if matches!(self.n(focus).kind, Kind::TextInput(_)) {
                let since = self.caret_epoch.get().map_or(0, |t| t.elapsed().as_millis() as u64);
                let wait = std::time::Duration::from_millis(500 - since % 500);
                next = Some(next.map_or(wait, |n| n.min(wait)));
            }
        }
        next
    }

    /// Paints one node and its subtree (also used for snapshots).
    pub fn paint_node(&mut self, canvas: &Canvas, id: NodeId) {
        let Some(n) = self.get(id) else { return };
        if !n.visible || n.style.visibility_hidden {
            return;
        }
        let opacity = n.style.opacity.unwrap_or(n.opacity).clamp(0.0, 1.0);
        if opacity <= 0.0 {
            return;
        }
        // nothing to see: a box without size or children whose only claim to a picture is a filter (the scroll bars' arrow buttons)
        if (n.width <= 0.0 || n.height <= 0.0) && n.children.is_empty() && matches!(n.kind, Kind::Region | Kind::Pane | Kind::StackPane) && n.style.effect.is_some() {
            return;
        }
        let matrix = self.transform_of(id);
        let effect = n.style.effect.clone();
        let blend = n.blend;
        let clip = n.clip;
        let count = canvas.save_count();
        canvas.save();
        canvas.concat(&matrix);
        // skip what cannot be seen (effects and unclipped overflow keep regions with children)
        if effect.is_none() && n.children.is_empty() && !matches!(n.kind, Kind::Group) {
            let b = self.local_bounds(n);
            if skia_safe::QuickReject::quick_reject(canvas, &Rect::from_xywh(b.x as f32 - 4.0, b.y as f32 - 4.0, b.w as f32 + 8.0, b.h as f32 + 8.0)) {
                canvas.restore_to_count(count);
                return;
            }
        }
        if let Some(Effect::Perspective { quad, .. }) = &effect {
            let b = self.local_bounds(n);
            if let Some(m) = perspective_matrix(quad, b.w, b.h) {
                canvas.concat(&m);
            }
        }
        let filter = effect.as_ref().and_then(effect_filter);
        let filter_on = filter.is_some();
        if let (Some(f), Some(e)) = (&filter, &effect) {
            if self.paint_filtered_leaf(canvas, id, opacity, blend, f, e) {
                canvas.restore_to_count(count);
                return;
            }
        }
        if opacity < 1.0 || filter.is_some() || blend.is_some() {
            let mut p = SkPaint::default();
            p.set_alpha_f(opacity as f32);
            if let Some(f) = filter {
                p.set_image_filter(f);
            }
            if let Some(b) = blend {
                // `BlendMode.ADD` is not Skia's Plus
                if b == BlendMode::Plus {
                    p.set_blender(velo_canvas::javafx_add());
                } else {
                    p.set_blend_mode(b);
                }
            }
            canvas.save_layer(&SaveLayerRec::default().paint(&p));
            if crate::perf::enabled() {
                let mut chain = String::from(if filter_on { "layer+filter " } else { "layer " });
                let mut at = Some(id);
                for _ in 0..(if filter_on { 7 } else { 2 }) {
                    let Some(n) = at else { break };
                    chain += &format!("{}/", self.classes(n).join("."));
                    at = self.parent(n);
                }
                crate::perf::count(chain);
            }
        }
        if let Some(c) = clip {
            self.apply_clip(canvas, c);
        }
        self.paint_content(canvas, id);
        let mut kids = self.n(id).children.clone();
        self.sort_paint_order(&mut kids);
        for k in kids {
            self.paint_node(canvas, k);
        }
        canvas.restore_to_count(count);
    }

    fn apply_clip(&mut self, canvas: &Canvas, clip: NodeId) {
        let Some(c) = self.get(clip) else { return };
        let matrix = self.transform_of(clip);
        match &c.kind {
            Kind::Shape(g) => {
                if let Some(path) = geometry_path(g) {
                    canvas.clip_path(&path.make_transform(&matrix), ClipOp::Intersect, true);
                }
            }
            _ => {
                // a Region used as a clip: its first background's shape
                let rr = match c.style.background.first() {
                    Some(f) => fill_rrect(f, c.width, c.height, c.style.font.size),
                    None => RRect::new_rect(Rect::from_wh(c.width as f32, c.height as f32)),
                };
                let mut b = PathBuilder::new();
                b.add_rrect(rr, None, None);
                canvas.clip_path(&b.detach().make_transform(&matrix), ClipOp::Intersect, true);
            }
        }
    }

    fn paint_content(&mut self, canvas: &Canvas, id: NodeId) {
        let n = self.n(id);
        let style = n.style.clone();
        let (w, h) = (n.width, n.height);
        self.paint_place_frost(canvas, id);
        let n = self.n(id);
        match &n.kind {
            Kind::Group => {}
            Kind::Shape(g) => {
                let Some(path) = geometry_path(g) else { return };
                let b = *path.bounds();
                if let Some(fill) = &style.fill {
                    canvas.draw_path(&path, &paint_for(fill, b));
                }
                if let Some(stroke) = &style.stroke {
                    let mut p = paint_for(stroke, b);
                    p.set_style(skia_safe::paint::Style::Stroke);
                    p.set_stroke_width(style.stroke_width as f32);
                    p.set_stroke_cap(cap(style.stroke_line_cap));
                    p.set_stroke_join(join(style.stroke_line_join));
                    p.set_stroke_miter(10.0);
                    if let Some(d) = &style.stroke_dashes {
                        let list: Vec<f32> = d.iter().map(|v| *v as f32).collect();
                        if let Some(e) = skia_safe::PathEffect::dash(&list, 0.0) {
                            p.set_path_effect(e);
                        }
                    }
                    if style.stroke_width > 0.0 {
                        canvas.save();
                        // an inside (outside) stroke is a centred one of twice the width, clipped to one side
                        match style.stroke_type {
                            StrokeType::Centered => {}
                            StrokeType::Inside => {
                                p.set_stroke_width(style.stroke_width as f32 * 2.0);
                                canvas.clip_path(&path, ClipOp::Intersect, true);
                            }
                            StrokeType::Outside => {
                                p.set_stroke_width(style.stroke_width as f32 * 2.0);
                                canvas.clip_path(&path, ClipOp::Difference, true);
                            }
                        }
                        canvas.draw_path(&path, &p);
                        canvas.restore();
                    }
                }
            }
            Kind::Text(_) if self.get(id).and_then(|n| self.flow_span(n)).is_some() => {
                let Some(span) = self.get(id).and_then(|n| self.flow_span(n)) else { return };
                let b = Rect::from_xywh(span.bounds.x as f32, span.bounds.y as f32, span.bounds.w as f32, span.bounds.h as f32);
                if let Some(fill) = &style.fill {
                    let p = paint_for(fill, b);
                    for run in &span.runs {
                        let layout = text::layout_cached(&style.font, &run.text, 0.0, 0.0, false);
                        let top = run.baseline - layout.ascent;
                        layout.draw(canvas, run.x, top, run.width, TextAlignment::Left, &p);
                        decorations(canvas, &layout, run.x, top, run.width, TextAlignment::Left, &p, style.underline, style.strikethrough);
                    }
                }
            }
            Kind::Text(_) => {
                let layout = self.text_layout_of(id);
                let b = Rect::from_xywh(0.0, -layout.ascent as f32, layout.width as f32, layout.height as f32);
                if let Some(fill) = &style.fill {
                    let p = paint_for(fill, b);
                    layout.draw(canvas, 0.0, -layout.ascent, layout.width, style.text_alignment, &p);
                    decorations(canvas, &layout, 0.0, -layout.ascent, layout.width, style.text_alignment, &p, style.underline, style.strikethrough);
                }
                if let Some(stroke) = &style.stroke {
                    let mut p = paint_for(stroke, b);
                    p.set_style(skia_safe::paint::Style::Stroke);
                    p.set_stroke_width(style.stroke_width as f32);
                    layout.draw(canvas, 0.0, -layout.ascent, layout.width, style.text_alignment, &p);
                }
            }
            Kind::Image(i) => {
                let data = i.clone();
                let b = self.layout_bounds(id);
                let Some(image) = &data.image else { return };
                let (frame, wait) = image.frame_at(self.clock_ms());
                if let Some(wait) = wait {
                    self.want_frame(id, wait);
                }
                let src = data.viewport.map(|v| Rect::from_xywh(v.x as f32, v.y as f32, v.w as f32, v.h as f32));
                let dst = Rect::from_xywh(0.0, 0.0, b.w as f32, b.h as f32);
                let mut p = SkPaint::default();
                p.set_anti_alias(true);
                let sampling = if data.smooth { SamplingOptions::new(FilterMode::Linear, MipmapMode::None) } else { SamplingOptions::new(FilterMode::Nearest, MipmapMode::None) };
                canvas.draw_image_rect_with_sampling_options(frame, src.as_ref().map(|r| (r, skia_safe::canvas::SrcRectConstraint::Strict)), dst, sampling, &p);
            }
            Kind::Canvas(c) => {
                let (cw, ch, painter, image) = (c.width, c.height, c.painter.clone(), c.image.clone());
                if let Some(image) = image {
                    let dst = Rect::from_wh(cw as f32, ch as f32);
                    let mut copy = self.canvas_copy(canvas, id, &image);
                    if copy.is_none() && image.skia().is_texture_backed() && canvas.recording_context().is_none() {
                        // a GPU 3D frame drawn into a CPU snapshot
                        copy = crate::scene3d::gpu::to_raster(image.skia());
                    }
                    canvas.draw_image_rect_with_sampling_options(copy.as_ref().unwrap_or(image.skia()), None, dst, SamplingOptions::new(FilterMode::Linear, MipmapMode::None), &SkPaint::default());
                }
                if let Some(painter) = painter {
                    canvas.save();
                    canvas.clip_rect(Rect::from_wh(cw as f32, ch as f32), ClipOp::Intersect, false);
                    // a layer of its own, so blend modes inside work against the canvas's own pixels
                    canvas.save_layer(&SaveLayerRec::default());
                    painter(canvas, cw, ch);
                    canvas.restore();
                    canvas.restore();
                }
            }
            Kind::Frost(f) => {
                let f = (**f).clone();
                self.paint_frost(canvas, id, &f);
            }
            Kind::Labeled(_) => {
                paint_region(canvas, &style, w, h);
                self.paint_label(canvas, id);
            }
            Kind::TextInput(_) => {
                paint_region(canvas, &style, w, h);
                self.paint_text_input(canvas, id);
            }
            Kind::Progress(p) => {
                let (progress, circular) = (p.progress, p.circular);
                paint_region(canvas, &style, w, h);
                if circular {
                    if progress >= 0.0 {
                        self.paint_spinner(canvas, id, progress);
                    }
                } else if progress < 0.0 {
                    // the indeterminate bar sweeps across and back (2 s each way)
                    let t = (self.clock_ms() % 4000) as f64 / 2000.0;
                    let t = if t > 1.0 { 2.0 - t } else { t };
                    let bar = self.n(id).children[1];
                    let i = self.snapped_insets(id);
                    let width = self.n(id).width - i.horizontal();
                    let x = i.left - 60.0 + t * (width + 60.0);
                    self.set_layout_x(bar, x);
                    self.want_frame(id, 16);
                }
            }
            Kind::Custom(c) => {
                let c = c.clone();
                paint_region(canvas, &style, w, h);
                c.paint(canvas, w, h);
            }
            _ => {
                paint_region(canvas, &style, w, h);
                // the dots of an indeterminate ProgressIndicator sit on its spinner region
                if let Some(parent) = self.get(id).and_then(|n| n.parent) {
                    if matches!(self.get(parent).map(|n| &n.kind), Some(Kind::Progress(p)) if p.circular && p.progress < 0.0) {
                        self.paint_spinner(canvas, parent, -1.0);
                    }
                }
            }
        }
    }

    pub(crate) fn clock_ms(&self) -> u64 {
        self.fixed_clock.unwrap_or_else(|| self.started.elapsed().as_millis() as u64)
    }

    /// Asks for another frame in `ms` (animated content drawn just now).
    pub(crate) fn want_frame(&mut self, id: NodeId, ms: u64) {
        if let Some(w) = self.window_of(id) {
            let wait = std::time::Duration::from_millis(ms.max(10));
            let d = self.frame_deadline.entry(w.0).or_insert(wait);
            *d = (*d).min(wait);
        }
    }

    /// The panels that float over the 3D place look through it, blurred; their own (translucent) background is painted
    /// on top. Panels inside one of these keep a plain tint: a second look through would undo the first one's.
    fn paint_place_frost(&mut self, canvas: &Canvas, id: NodeId) {
        const FROSTED: &[&str] = &["v-page", "v-float", "v-brand-chip", "v-bar-right", "v-bar-plate", "v-dock", "v-slots", "v-profile-chip", "v-mods-tile", "popover", "name-tag", "toast", "home-card", "srv-row", "frost"];
        let Some((image, place)) = self.frost_source.clone() else { return };
        // Servers has no page panel: only its cards and buttons are frosted
        let classes = &self.n(id).classes;
        if !classes.iter().any(|c| FROSTED.contains(&c.as_str())) || classes.iter().any(|c| c.as_str() == "server-page") || !self.exists(place) {
            return;
        }
        let (w, h) = (self.width(id), self.height(id));
        let (pw, ph) = (self.width(place), self.height(place));
        if w <= 0.0 || h <= 0.0 || pw <= 0.0 || ph <= 0.0 {
            return;
        }
        let (scene, behind) = (self.bounds_in_scene(id), self.bounds_in_scene(place));
        let (kx, ky) = (image.width() as f64 / pw, image.height() as f64 / ph);
        let source = Rect::from_xywh(((scene.x - behind.x) * kx) as f32, ((scene.y - behind.y) * ky) as f32, (scene.w * kx) as f32, (scene.h * ky) as f32);
        let r = self.corner_radius(id) as f32;
        let dst = Rect::from_wh(w as f32, h as f32);
        canvas.save();
        canvas.clip_rrect(RRect::new_rect_xy(dst, r, r), ClipOp::Intersect, true);
        let sampling = SamplingOptions::new(FilterMode::Linear, MipmapMode::None);
        canvas.draw_image_rect_with_sampling_options(&image, Some((&source, skia_safe::canvas::SrcRectConstraint::Fast)), dst, sampling, &SkPaint::default());
        canvas.restore();
    }

    /// The backdrop's frosted picture where this panel is, clipped to the panel's rounded shape.
    fn paint_frost(&mut self, canvas: &Canvas, id: NodeId, frost: &crate::glass::glass::FrostData) {
        let (w, h) = (self.width(id), self.height(id));
        // over the 3D place the panel around it is already frosted
        if self.frost_source.is_some() {
            return;
        }
        let Some(backdrop) = self.backdrop.node.filter(|b| self.exists(*b)) else { return };
        let Some(image) = self.backdrop.frosted.clone() else { return };
        if w <= 0.0 || h <= 0.0 {
            return;
        }
        let scene = self.bounds_in_scene(id);
        let behind = self.bounds_in_scene(backdrop);
        let source = |m: [f64; 4]| {
            // window position -> source picture -> frosted picture
            let [scale, ox, oy, per] = m;
            let x = (scene.x - behind.x - ox) / scale * per;
            let y = (scene.y - behind.y - oy) / scale * per;
            Rect::from_xywh(x as f32, y as f32, (scene.w / scale * per).max(1.0) as f32, (scene.h / scale * per).max(1.0) as f32)
        };
        canvas.save();
        let r = frost.radius as f32;
        let dst = Rect::from_wh(w as f32, h as f32);
        canvas.clip_rrect(RRect::new_rect_xy(dst, r, r), ClipOp::Intersect, true);
        let sampling = SamplingOptions::new(FilterMode::Linear, MipmapMode::None);
        let mut p = SkPaint::default();
        let mapping = self.backdrop.mapping;
        canvas.draw_image_rect_with_sampling_options(image.skia(), Some((&source(mapping), skia_safe::canvas::SrcRectConstraint::Fast)), dst, sampling, &p);
        if let Some((old, alpha, switched)) = &self.backdrop.ghost {
            if frost.born <= *switched {
                p.set_alpha_f(*alpha as f32);
                canvas.draw_image_rect_with_sampling_options(old.image.skia(), Some((&source(old.mapping), skia_safe::canvas::SrcRectConstraint::Fast)), dst, sampling, &p);
            }
        }
        canvas.restore();
    }

    fn paint_label(&mut self, canvas: &Canvas, id: NodeId) {
        let Some(l) = self.data::<crate::controls::LabelLayout>(id) else { return };
        let style = self.n(id).style.clone();
        let Some(fill) = &style.text_fill else { return };
        if l.w <= 0.0 {
            return;
        }
        let bounds = Rect::from_xywh(l.x as f32, l.y as f32, l.layout.width as f32, l.layout.height as f32);
        let p = paint_for(fill, bounds);
        canvas.save();
        if l.clip {
            canvas.clip_rect(Rect::from_xywh(l.x as f32, l.y as f32, l.wrap_w as f32, l.wrap_h as f32), ClipOp::Intersect, true);
        }
        l.layout.draw_smoothed(canvas, l.x, l.y, l.layout.width, style.text_alignment, &p, true);
        let hyper = matches!(&self.n(id).kind, Kind::Labeled(d) if d.kind == LabeledKind::Hyperlink && self.is_hover(id));
        decorations(canvas, &l.layout, l.x, l.y, l.layout.width, style.text_alignment, &p, style.underline || hyper, style.strikethrough);
        canvas.restore();
        let _ = l.h;
    }

    fn paint_text_input(&mut self, canvas: &Canvas, id: NodeId) {
        let g = self.geom(id);
        let Some(Kind::TextInput(t)) = self.get(id).map(|n| &n.kind) else { return };
        let t = (**t).clone();
        let style = self.n(id).style.clone();
        let focused = self.is_focused(id);
        let clip = Rect::from_xywh(g.inner.x as f32 - 1.0, g.inner.y as f32, g.inner.w as f32 + 2.0, g.inner.h as f32);
        canvas.save();
        canvas.clip_rect(clip, ClipOp::Intersect, false);
        // TextFieldSkin and TextAreaSkin give their Text nodes the "text" class, so they are smoothed like labels
        let text_rect = Rect::from_xywh(g.x as f32, g.y as f32, g.layout.width as f32, g.layout.height as f32);
        let fill = style.text_fill.clone().unwrap_or(Paint::Color(Rgba::BLACK));
        if t.text.is_empty() && t.preedit.is_empty() {
            if !t.prompt.is_empty() {
                let prompt_fill = style.prompt_fill.clone().unwrap_or(Paint::Color(Rgba::rgb(128, 128, 128)));
                if !prompt_fill.is_invisible() {
                    let wrap = if t.multiline { g.inner.w } else { 0.0 };
                    let l = crate::text::layout_cached(&style.font, &t.prompt, wrap, 0.0, true);
                    let y = if t.multiline { g.inner.y } else { g.y };
                    l.draw_smoothed(canvas, g.x, y, l.width, TextAlignment::Left, &paint_for(&prompt_fill, text_rect), true);
                }
            }
        } else {
            g.layout.draw_smoothed(canvas, g.x, g.y, g.layout.width, TextAlignment::Left, &paint_for(&fill, text_rect), true);
        }
        // selection: highlight behind, then the selected characters again in the highlight text colour
        let (a, b) = (t.caret.min(t.anchor), t.caret.max(t.anchor));
        if a != b && focused {
            let to_display = |byte: usize| if t.password { t.text[..byte].chars().count() * '\u{25cf}'.len_utf8() } else { byte };
            let (a, b) = (to_display(a), to_display(b));
            let highlight = style.highlight_fill.clone().unwrap_or(Paint::Color(Rgba::rgb(0, 150, 201)));
            let ink = style.highlight_text_fill.clone().unwrap_or(fill.clone());
            for (i, line) in g.layout.lines.iter().enumerate() {
                if b <= line.start || a > line.end {
                    continue;
                }
                let x_at = |byte: usize| line.glyphs.iter().find(|gl| gl.byte >= byte).map_or(line.full_width, |gl| gl.x as f64);
                let x0 = x_at(a.max(line.start));
                let x1 = if b > line.end { line.full_width + 4.0 } else { x_at(b) };
                let top = g.y + g.layout.baseline(i) - g.layout.ascent;
                let r = Rect::new((g.x + x0) as f32, top as f32, (g.x + x1) as f32, (top + g.layout.line_height) as f32);
                canvas.draw_rect(r, &paint_for(&highlight, r));
                canvas.save();
                canvas.clip_rect(r, ClipOp::Intersect, false);
                g.layout.draw_smoothed(canvas, g.x, g.y, g.layout.width, TextAlignment::Left, &paint_for(&ink, text_rect), true);
                canvas.restore();
            }
        }
        if focused && t.editable && a == b {
            let on = (self.caret_epoch.get().map_or(0, |e| e.elapsed().as_millis()) / 500) % 2 == 0;
            if on || self.fixed_clock.is_some() {
                let (cx, cy, ch) = self.caret_rect(id);
                let mut p = paint_for(&fill, text_rect);
                p.set_anti_alias(false);
                let x = cx.floor() as f32;
                canvas.draw_rect(Rect::from_xywh(x, cy as f32, 1.0, ch as f32), &p);
                if !t.preedit.is_empty() {
                    let l = crate::text::layout_cached(&style.font, &t.preedit, 0.0, 0.0, true);
                    l.draw(canvas, cx, cy, l.width, TextAlignment::Left, &p);
                    canvas.draw_rect(Rect::from_xywh(x, (cy + ch - 1.0) as f32, l.width as f32, 1.0), &p);
                }
            }
        }
        canvas.restore();
    }

    fn paint_spinner(&mut self, canvas: &Canvas, id: NodeId, progress: f64) {
        let n = self.n(id);
        let color = self
            .lookup_css(id, "-fx-progress-color")
            .and_then(|v| crate::value::color(&v, &|k| self.lookup_css(id, k)))
            .unwrap_or(Rgba::rgb(0, 150, 201));
        let i = self.snapped_insets(id);
        let side = (n.width - i.horizontal()).min(n.height - i.vertical()) as f32;
        // centred in whatever the control was given
        let (cx, cy) = ((i.left + (n.width - i.horizontal()) / 2.0) as f32, (i.top + (n.height - i.vertical()) / 2.0) as f32);
        let mut p = SkPaint::default();
        p.set_anti_alias(true);
        if progress < 0.0 {
            // `IndeterminateSpinner`: Modena's twelve circles (radius 3.5 on a ring of 22.5 in a 51.96 x 52.5 box),
            // scaled to fit, turning once backwards every 3.9 s while the opacities move on every 100 ms
            const CENTRES: [(f32, f32); 12] = [
                (45.44, 15.24), (37.21, 7.01), (25.95, 4.0), (14.70, 7.01), (6.47, 15.24), (3.46, 26.5),
                (6.47, 37.75), (14.71, 45.98), (25.96, 49.0), (37.21, 45.98), (45.44, 37.75), (48.46, 26.5),
            ];
            const BOX: (f32, f32) = (51.965, 52.5);
            let (w, h) = ((n.width - i.horizontal()) as f32, (n.height - i.vertical()) as f32);
            let scale = (w / BOX.0).min(h / BOX.1);
            let (pw, ph) = (BOX.0 * scale, BOX.1 * scale);
            let (px, py) = (i.left as f32 + (w - pw) / 2.0, i.top as f32 + (h - ph) / 2.0);
            let t = self.clock_ms() % 3900;
            let angle = if t < 1 { 0.0 } else { 360.0 * (3900.0 - t as f32) / 3899.0 };
            let step = (t / 100) as usize;
            canvas.save();
            canvas.translate((px + pw / 2.0, py + ph / 2.0));
            canvas.rotate(angle, None);
            canvas.translate((-pw / 2.0, -ph / 2.0));
            for (k, c) in CENTRES.iter().enumerate() {
                let opacity = (1.0 - 0.8 / 11.0 * ((k + step) % 12) as f64).max(0.1);
                p.set_color4f(color4f(color.with_alpha(color.a * opacity)), None);
                canvas.draw_circle((c.0 * scale, c.1 * scale), 3.5 * scale, &p);
            }
            canvas.restore();
            self.want_frame(id, 16);
        } else {
            let r = Rect::new(cx - side / 2.0 + 1.0, cy - side / 2.0 + 1.0, cx + side / 2.0 - 1.0, cy + side / 2.0 - 1.0);
            p.set_color4f(color4f(color.with_alpha(0.25)), None);
            canvas.draw_oval(r, &p);
            p.set_color4f(color4f(color), None);
            canvas.draw_arc(r, -90.0, (progress.clamp(0.0, 1.0) * 360.0) as f32, true, &p);
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn decorations(canvas: &Canvas, layout: &crate::text::Layout, x: f64, y: f64, box_w: f64, align: TextAlignment, paint: &SkPaint, underline: bool, strike: bool) {
    if !underline && !strike {
        return;
    }
    for (i, line) in layout.lines.iter().enumerate() {
        let offset = match align {
            TextAlignment::Center => (box_w - line.width) / 2.0,
            TextAlignment::Right => box_w - line.width,
            _ => 0.0,
        };
        let base = y + layout.baseline(i);
        let mut draw = |(pos, thick): (f64, f64)| {
            let r = Rect::from_xywh((x + offset) as f32, (base + pos) as f32, line.width as f32, thick.max(1.0) as f32);
            canvas.draw_rect(r, paint);
        };
        if underline {
            draw(layout.underline());
        }
        if strike {
            draw(layout.strikethrough());
        }
    }
}

const TEXT_CONTRAST: f32 = 0.0;
// measured against JavaFX snapshots (gate/ui corpus 'text', white on dark): 1.25 gives the same mean text brightness at 1.0 and 1.25 scale
const TEXT_GAMMA: f32 = 1.25;

/// The surface properties text needs: LCD stripes (horizontal RGB, like JavaFX) and JavaFX's glyph blending.
pub fn surface_props() -> skia_safe::SurfaceProps {
    // JavaFX (FreeType, Prism) blends glyph coverage linearly with the colour: no contrast boost, no gamma. Skia's
    // defaults (contrast 0.5, gamma by luminance) make text look heavier, so both are switched off.
    skia_safe::SurfaceProps::new_with_text_properties(skia_safe::SurfacePropsFlags::empty(), skia_safe::PixelGeometry::RGBH, TEXT_CONTRAST, TEXT_GAMMA)
}
