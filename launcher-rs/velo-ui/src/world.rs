//! The places behind Home: still pictures rendered in the game itself (`assets/places`, 1600 x 900), one per place and time of day.

use crate::image::Image;
use skia_safe::{surfaces, Canvas, CubicResampler, Paint, Rect, SamplingOptions};
use std::cell::RefCell;
use std::collections::HashMap;

pub const W: f64 = 1600.0;
pub const H: f64 = 900.0;
/// The share of the free space left / above when the picture covers a box (`object-position`).
pub const HOME_FOCUS: (f64, f64) = (0.5, 0.5);
pub const THUMB_FOCUS: (f64, f64) = (0.7, 0.5);

pub struct World {
    pub id: &'static str,
    pub name: &'static str,
    file: &'static [u8],
}

macro_rules! place {
    ($id:literal, $name:literal) => {
        World { id: $id, name: $name, file: include_bytes!(concat!("../assets/places/", $id, ".jpg")) }
    };
}

pub static ALL: [World; 6] = [
    place!("meadow", "Meadow"),
    place!("meadow-dusk", "Meadow at dusk"),
    place!("cherry", "Cherry grove"),
    place!("lake-dusk", "Mountain lake"),
    place!("snow", "Snowy village"),
    place!("snow-dusk", "Snowy village at dusk"),
];

/// The place called `id`; the first one for a name nobody knows.
pub fn by_id(id: &str) -> &'static World {
    ALL.iter().find(|w| w.id == id).unwrap_or(&ALL[0])
}

thread_local! {
    /// The picture shown last, decoded (about 6 MB); the thumbnails are small.
    static DECODED: RefCell<Option<(&'static str, Image)>> = const { RefCell::new(None) };
    static THUMBS: RefCell<HashMap<(&'static str, i32, i32), Image>> = RefCell::default();
}

/// The whole picture.
pub fn picture(world: &World) -> Option<Image> {
    DECODED.with(|d| {
        let mut d = d.borrow_mut();
        if let Some((_, image)) = d.as_ref().filter(|(id, _)| *id == world.id) {
            return Some(image.clone());
        }
        let image = Image::from_bytes(world.file)?;
        *d = Some((world.id, image.clone()));
        Some(image)
    })
}

/// Lets the decoded picture go (Home is not on screen).
pub fn forget_picture() {
    DECODED.with(|d| *d.borrow_mut() = None);
}

/// Draws a picture over the whole box, cropped to it.
pub fn paint_cover(canvas: &Canvas, frame: &skia_safe::Image, width: f64, height: f64, focus: (f64, f64)) {
    let (w, h) = (f64::from(frame.width()), f64::from(frame.height()));
    let scale = (width / w).max(height / h);
    let (x, y) = ((width - w * scale) * focus.0, (height - h * scale) * focus.1);
    canvas.save();
    canvas.clip_rect(Rect::from_wh(width as f32, height as f32), None, false);
    let to = Rect::from_xywh(x as f32, y as f32, (w * scale) as f32, (h * scale) as f32);
    let sampling = SamplingOptions::from(CubicResampler::mitchell());
    canvas.draw_image_rect_with_sampling_options(frame, None, to, sampling, &Paint::default());
    canvas.restore();
}

/// A small still of a place, cropped to `width` x `height` (made once per size).
pub fn thumbnail(world: &World, width: i32, height: i32, focus: (f64, f64)) -> Option<Image> {
    if let Some(image) = THUMBS.with(|t| t.borrow().get(&(world.id, width, height)).cloned()) {
        return Some(image);
    }
    let full = Image::from_bytes(world.file)?;
    // halved until it is close: a photo shrunk in one step turns into noise
    let mut frame = full.skia().clone();
    while frame.width() / 2 > width * 2 && frame.height() / 2 > height * 2 {
        let (w, h) = (frame.width() / 2, frame.height() / 2);
        let mut half = surfaces::raster_n32_premul((w, h))?;
        paint_cover(half.canvas(), &frame, f64::from(w), f64::from(h), (0.5, 0.5));
        frame = half.image_snapshot();
    }
    let mut out = surfaces::raster_n32_premul((width, height))?;
    paint_cover(out.canvas(), &frame, f64::from(width), f64::from(height), focus);
    let image = Image::from_skia(out.image_snapshot());
    THUMBS.with(|t| t.borrow_mut().insert((world.id, width, height), image.clone()));
    Some(image)
}
