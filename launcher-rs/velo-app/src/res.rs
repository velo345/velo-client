//! The pictures the Java launcher carries in its jar, and `ui/UiImages` (decoded once per size).

use std::cell::RefCell;
use std::collections::HashMap;
use std::path::Path;
use velo_ui::image::Image;
use velo_ui::skia;

macro_rules! bundled {
    ($($name:literal),* $(,)?) => {
        fn bundled(path: &str) -> Option<&'static [u8]> {
            match path {
                $($name => Some(include_bytes!(concat!("../../../launcher/src/main/resources/net/veloclient/launcher/images/", $name))),)*
                _ => None,
            }
        }
    };
}

bundled!(
    "logo.png", "logo-dev.png", "velo-coin.png", "velo-plus-badge.png", "badge_og.png",
    "badges/velo.png", "badges/plus.png", "badges/og.png", "badges/creator.png",
    "badges/owner.png", "badges/admin.png", "badges/mod.png", "badges/helper.png",
    "badges/luckysmp.png", "badges/mythicempire.png", "badges/tester.png",
    "icons/diamond.png", "icons/sword.png", "icons/shield.png", "icons/star.png", "icons/potion.png",
    "icons/compass.png", "icons/book.png", "icons/flame.png", "icons/anvil.png", "icons/skull.png",
);

thread_local! {
    static CACHE: RefCell<HashMap<String, Image>> = RefCell::new(HashMap::new());
    static BYTES: std::cell::Cell<usize> = const { std::cell::Cell::new(0) };
}

const BUDGET: usize = 24 * 1024 * 1024;

/// JavaFX's `new Image(in, width, height, preserveRatio = true, smooth = true)`.
pub fn scaled(image: &Image, width: f64, height: f64) -> Image {
    let (w, h) = (image.width(), image.height());
    if w <= 0.0 || h <= 0.0 {
        return image.clone();
    }
    let k = (width / w).min(height / h);
    let (tw, th) = ((w * k).round().max(1.0) as i32, (h * k).round().max(1.0) as i32);
    let Some(mut surface) = skia::surfaces::raster_n32_premul((tw, th)) else { return image.clone() };
    let sampling = skia::SamplingOptions::new(skia::FilterMode::Linear, skia::MipmapMode::Linear);
    let source = image.skia().with_default_mipmaps().unwrap_or_else(|| image.skia().clone());
    surface.canvas().draw_image_rect_with_sampling_options(
        &source,
        None,
        skia::Rect::from_wh(tw as f32, th as f32),
        sampling,
        &skia::Paint::default(),
    );
    Image::from_skia(surface.image_snapshot())
}

fn cached(key: String, load: impl FnOnce() -> Option<Image>) -> Option<Image> {
    if let Some(image) = CACHE.with(|c| c.borrow().get(&key).cloned()) {
        return Some(image);
    }
    let image = load()?;
    CACHE.with(|c| {
        let mut c = c.borrow_mut();
        // a budget in bytes as well as in pictures: a few big ones must not hold tens of MB for good
        let bytes = (image.width() * image.height() * 4.0) as usize;
        if c.len() >= 160 || BYTES.with(|b| b.get()) + bytes > BUDGET {
            c.clear();
            BYTES.with(|b| b.set(0));
        }
        BYTES.with(|b| b.set(b.get() + bytes));
        c.insert(key, image.clone());
    });
    Some(image)
}

/// `UiImages.resource(path, width, height)`; `path` is relative to the jar's `images/`.
pub fn resource(path: &str, width: f64, height: f64) -> Option<Image> {
    cached(format!("res:{path}@{width}x{height}"), || Image::from_bytes(bundled(path)?).map(|i| scaled(&i, width, height)))
}

/// The full-size bundled picture.
pub fn full(path: &str) -> Option<Image> {
    cached(format!("full:{path}"), || Image::from_bytes(bundled(path)?))
}

pub fn bytes(path: &str) -> Option<&'static [u8]> {
    bundled(path)
}

/// `UiImages.file(file, width, height)`.
pub fn file(path: &Path, width: f64, height: f64) -> Option<Image> {
    let modified = std::fs::metadata(path).and_then(|m| m.modified()).ok();
    cached(format!("file:{}#{modified:?}@{width}x{height}", path.display()), || {
        Image::from_path(path).map(|i| scaled(&i, width, height))
    })
}

/// [`file`] without waiting: what is in the cache now (the first call asks the art thread for the rest, see [`file_into`]).
pub fn file_cached(path: &Path, width: f64, height: f64) -> Option<Image> {
    let modified = std::fs::metadata(path).and_then(|m| m.modified()).ok();
    CACHE.with(|c| c.borrow().get(&format!("file:{}#{modified:?}@{width}x{height}", path.display())).cloned())
}

/// Shows `path` scaled to `width` x `height` in image view `view`: at once from the cache, else decoded on the art thread.
pub fn file_into(ui: &mut velo_ui::prelude::Ui, view: velo_ui::prelude::NodeId, path: &Path, width: f64, height: f64) {
    if let Some(image) = file_cached(path, width, height) {
        ui.set_image(view, Some(image));
        return;
    }
    let (p, modified) = (path.to_path_buf(), std::fs::metadata(path).and_then(|m| m.modified()).ok());
    crate::widgets::art_task(
        ui,
        {
            let p = p.clone();
            move || Image::from_path(&p).map(|i| scaled(&i, width, height))
        },
        move |ui, image| {
            let Some(image) = image else { return };
            let key = format!("file:{}#{modified:?}@{width}x{height}", p.display());
            cached(key, || Some(image.clone()));
            if ui.exists(view) {
                ui.set_image(view, Some(image));
            }
        },
    );
}

/// `LauncherCaches.trimAll` for the pictures held here.
pub fn trim() {
    BYTES.with(|b| b.set(0));
    CACHE.with(|c| c.borrow_mut().clear());
}
