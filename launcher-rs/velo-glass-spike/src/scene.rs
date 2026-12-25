//! A Home-like arrangement: pixel backdrop, side rail, search pill, three cards and the white Play pill.

use crate::frost;
use skia_safe::gradient_shader::GradientShaderColors;
use skia_safe::{
    canvas::{SaveLayerRec, SrcRectConstraint},
    gradient_shader, image_filters, images, paint, AlphaType, Canvas, ClipOp, Color, ColorType, Data, FilterMode, Font, FontMgr, Image,
    ImageInfo, MipmapMode, Paint, Point, RRect, Rect, SamplingOptions, TileMode,
};

pub const W: i32 = 1280;
pub const H: i32 = 800;
const GEIST: &[u8] = include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/fonts/Geist-Regular.ttf");
const SORA: &[u8] = include_bytes!("../../../launcher/src/main/resources/net/veloclient/launcher/fonts/Sora-Bold.ttf");

#[derive(Clone, Copy, PartialEq)]
pub enum Glass {
    /// One pre-blurred picture every panel looks through (what the Java launcher does).
    Frosted,
    /// A real backdrop blur per panel, per frame.
    Live,
}

pub struct Assets {
    base: Image,
    frost: Image,
    tint: Color,
    body: Font,
    small: Font,
    title: Font,
}

fn image_of(pixels: &[u32], w: i32, h: i32) -> Image {
    let bytes: Vec<u8> = pixels.iter().flat_map(|p| p.to_le_bytes()).collect();
    let info = ImageInfo::new((w, h), ColorType::BGRA8888, AlphaType::Opaque, None);
    images::raster_from_data(&info, Data::new_copy(&bytes), w as usize * 4).expect("image")
}

impl Assets {
    pub fn load(scene: &str) -> Self {
        let raw = std::fs::read(scene).expect("scene file");
        let pixels: Vec<u32> = raw.chunks_exact(4).map(|c| u32::from_be_bytes([c[0], c[1], c[2], c[3]])).collect();
        assert_eq!(pixels.len(), (W * H) as usize);
        let half = frost::halve(&pixels, W as usize, H as usize);
        let tint = frost::average_tint(&half);
        let frosted = frost::frost(&half, W as usize / 2, H as usize / 2, tint, 0.45);
        let mgr = FontMgr::new();
        let font = |data: &[u8], size: f32| {
            let mut font = Font::new(mgr.new_from_data(Data::new_copy(data), None).expect("font"), size);
            font.set_subpixel(true);
            font.set_edging(skia_safe::font::Edging::AntiAlias);
            font
        };
        Assets {
            base: image_of(&pixels, W, H),
            frost: image_of(&frosted, W / 2, H / 2),
            tint: Color::from_rgb(tint[0] as u8, tint[1] as u8, tint[2] as u8),
            body: font(GEIST, 14.0),
            small: font(GEIST, 12.0),
            title: font(SORA, 30.0),
        }
    }
}

fn white(alpha: f32) -> Paint {
    let mut paint = Paint::default();
    paint.set_anti_alias(true);
    paint.set_color(Color::from_argb((alpha * 255.0).round() as u8, 255, 255, 255));
    paint
}

fn panel(canvas: &Canvas, assets: &Assets, rect: Rect, radius: f32, glass: Glass) {
    let shape = RRect::new_rect_xy(rect, radius, radius);
    canvas.save();
    canvas.clip_rrect(shape, ClipOp::Intersect, true);
    match glass {
        Glass::Frosted => {
            let src = Rect::new(rect.left / 2.0, rect.top / 2.0, rect.right / 2.0, rect.bottom / 2.0);
            canvas.draw_image_rect_with_sampling_options(
                &assets.frost,
                Some((&src, SrcRectConstraint::Fast)),
                rect,
                SamplingOptions::new(FilterMode::Linear, MipmapMode::None),
                &Paint::default(),
            );
        }
        Glass::Live => {
            let blur = image_filters::blur((18.0, 18.0), TileMode::Clamp, None, None).expect("blur");
            canvas.save_layer(&SaveLayerRec::default().bounds(&rect).backdrop(&blur));
            let mut tint = Paint::default();
            tint.set_color(assets.tint.with_a(115));
            canvas.draw_rect(rect, &tint);
            canvas.restore();
        }
    }
    // the light falling on the top edge
    let colors = [Color::from_argb(18, 255, 255, 255), Color::from_argb(0, 255, 255, 255)];
    let mut sheen = Paint::default();
    sheen.set_shader(gradient_shader::linear(
        (Point::new(0.0, rect.top), Point::new(0.0, rect.top + rect.height() * 0.18)),
        GradientShaderColors::Colors(&colors),
        None,
        TileMode::Clamp,
        None,
        None,
    ));
    canvas.draw_rect(rect, &sheen);
    canvas.restore();
    let mut edge = white(0.11);
    edge.set_style(paint::Style::Stroke);
    edge.set_stroke_width(1.0);
    canvas.draw_rrect(RRect::new_rect_xy(rect.with_inset((0.5, 0.5)), radius - 0.5, radius - 0.5), &edge);
}

/// Text centred on both axes by its real metrics, not by guessing an offset.
fn centred(canvas: &Canvas, text: &str, rect: Rect, font: &Font, paint: &Paint) {
    let width = font.measure_str(text, Some(paint)).0;
    let metrics = font.metrics().1;
    let baseline = rect.center_y() + metrics.cap_height.abs() / 2.0;
    canvas.draw_str(text, (rect.center_x() - width / 2.0, baseline.round()), font, paint);
}

pub fn draw(canvas: &Canvas, assets: &Assets, glass: Glass) {
    canvas.draw_image(&assets.base, (0, 0), None);
    panel(canvas, assets, Rect::from_xywh(18.0, 18.0, 84.0, 764.0), 24.0, glass);
    for i in 0..6 {
        let y = 40.0 + i as f32 * 76.0;
        if i == 0 {
            canvas.draw_rrect(RRect::new_rect_xy(Rect::from_xywh(30.0, y, 60.0, 60.0), 16.0, 16.0), &white(0.14));
        }
        canvas.draw_circle((60.0, y + 22.0), 9.0, &white(if i == 0 { 1.0 } else { 0.6 }));
        let label = ["Home", "Profiles", "Mods", "Locker", "Store", "Settings"][i];
        centred(canvas, label, Rect::from_xywh(30.0, y + 36.0, 60.0, 18.0), &assets.small, &white(if i == 0 { 1.0 } else { 0.65 }));
    }
    let search = Rect::from_xywh(124.0, 20.0, 380.0, 38.0);
    panel(canvas, assets, search, 19.0, glass);
    canvas.draw_str("Search mods, servers, settings", (144.0, 44.0), &assets.body, &white(0.55));
    canvas.draw_str("Pick up where you left off", (130.0, 480.0), &assets.title, &white(1.0));
    for i in 0..3 {
        let card = Rect::from_xywh(124.0 + i as f32 * 382.0, 510.0, 364.0, 200.0);
        panel(canvas, assets, card, 22.0, glass);
        canvas.draw_str(["Velo 1.21.11", "Velo 26.2", "Velo 1.8.9"][i], (card.left + 22.0, card.top + 40.0), &assets.body, &white(1.0));
        canvas.draw_str("Fabric - played today", (card.left + 22.0, card.top + 62.0), &assets.small, &white(0.6));
        let play = Rect::from_xywh(card.left + 22.0, card.bottom - 62.0, 120.0, 40.0);
        canvas.draw_rrect(RRect::new_rect_xy(play, 20.0, 20.0), &white(0.96));
        let mut ink = Paint::default();
        ink.set_anti_alias(true);
        ink.set_color(Color::from_rgb(20, 10, 14));
        centred(canvas, "Play", play, &assets.body, &ink);
    }
}

pub fn save_png(image: &Image, context: Option<&mut skia_safe::gpu::DirectContext>, path: &str) {
    let png = image.encode(context, skia_safe::EncodedImageFormat::PNG, None).expect("png");
    std::fs::write(path, png.as_bytes()).expect("write png");
}
