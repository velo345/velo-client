//! `javafx.scene.image.Image` / `WritableImage`: decoded pictures (GIF frames included), cheap to clone and Send.

use std::sync::Arc;

use skia_safe::{images, AlphaType, ColorType, Data, ImageInfo};

#[derive(Clone)]
pub struct Image {
    frames: Arc<Vec<(skia_safe::Image, u32)>>,
    width: f64,
    height: f64,
    id: u64,
}

fn next_id() -> u64 {
    static NEXT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(1);
    NEXT.fetch_add(1, std::sync::atomic::Ordering::Relaxed)
}

impl PartialEq for Image {
    fn eq(&self, o: &Image) -> bool {
        self.id == o.id
    }
}

impl std::fmt::Debug for Image {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Image({}x{}, {} frames)", self.width, self.height, self.frames.len())
    }
}

impl Image {
    fn of(frames: Vec<(skia_safe::Image, u32)>) -> Image {
        let (width, height) = frames.first().map(|f| (f.0.width() as f64, f.0.height() as f64)).unwrap_or((0.0, 0.0));
        Image { frames: Arc::new(frames), width, height, id: next_id() }
    }

    pub fn from_skia(image: skia_safe::Image) -> Image {
        Image::of(vec![(image, 0)])
    }

    /// A picture from raw RGBA pixels (4 bytes each, row by row).
    pub fn from_rgba(width: u32, height: u32, rgba: &[u8]) -> Option<Image> {
        if rgba.len() != width as usize * height as usize * 4 {
            return None;
        }
        let info = ImageInfo::new((width as i32, height as i32), ColorType::RGBA8888, AlphaType::Unpremul, None);
        Some(Image::from_skia(images::raster_from_data(&info, Data::new_copy(rgba), width as usize * 4)?))
    }

    /// Decodes PNG, JPEG, GIF (all frames), WEBP or BMP.
    pub fn from_bytes(bytes: &[u8]) -> Option<Image> {
        let data = Data::new_copy(bytes);
        if bytes.starts_with(b"GIF8") {
            if let Some(image) = Image::animated(data.clone()) {
                return Some(image);
            }
        }
        let Some(image) = skia_safe::Image::from_encoded(data) else {
            return Image::from_webp(bytes);
        };
        // decode now, off the UI thread when the caller is
        let image = image.make_raster_image(None, None)?;
        Some(Image::from_skia(image))
    }

    /// WEBP (first frame) without Skia's codec, which this build lacks (Modrinth icons are mostly WEBP).
    fn from_webp(bytes: &[u8]) -> Option<Image> {
        if bytes.len() < 12 || &bytes[0..4] != b"RIFF" || &bytes[8..12] != b"WEBP" {
            return None;
        }
        let mut decoder = image_webp::WebPDecoder::new(std::io::Cursor::new(bytes)).ok()?;
        let (w, h) = decoder.dimensions();
        let alpha = decoder.has_alpha();
        let mut buf = vec![0u8; decoder.output_buffer_size()?];
        decoder.read_image(&mut buf).ok()?;
        let rgba: Vec<u8> = if alpha { buf } else { buf.chunks_exact(3).flat_map(|p| [p[0], p[1], p[2], 255]).collect() };
        let info = ImageInfo::new((w as i32, h as i32), ColorType::RGBA8888, AlphaType::Unpremul, None);
        Some(Image::from_skia(images::raster_from_data(&info, Data::new_copy(&rgba), w as usize * 4)?))
    }

    fn animated(data: Data) -> Option<Image> {
        let mut codec = skia_safe::Codec::from_data(data)?;
        let count = codec.get_frame_count();
        if count <= 1 {
            return None;
        }
        let info = codec.info().with_color_type(ColorType::N32).with_alpha_type(AlphaType::Premul);
        let row = info.min_row_bytes();
        let mut previous: Vec<u8> = vec![0; row * info.height() as usize];
        let mut frames = Vec::with_capacity(count);
        for i in 0..count {
            let frame = codec.get_frame_info(i)?;
            let mut pixels = previous.clone();
            let options = skia_safe::codec::Options {
                zero_initialized: skia_safe::codec::ZeroInitialized::No,
                subset: None,
                frame_index: i,
                prior_frame: (frame.required_frame >= 0 && frame.required_frame as usize == i.wrapping_sub(1)).then(|| i - 1),
                max_decode_memory: None,
            };
            let result = codec.get_pixels_with_options(&info, &mut pixels, row, Some(&options));
            if !matches!(result, skia_safe::codec::Result::Success | skia_safe::codec::Result::IncompleteInput) {
                break;
            }
            let image = images::raster_from_data(&info, Data::new_copy(&pixels), row)?;
            frames.push((image, (frame.duration.max(20)) as u32));
            previous = pixels;
        }
        (!frames.is_empty()).then(|| Image::of(frames))
    }

    pub fn from_path(path: &std::path::Path) -> Option<Image> {
        Image::from_bytes(&std::fs::read(path).ok()?)
    }

    /// Straight (not premultiplied) 0xAARRGGBB pixels, row by row: what a JavaFX `PixelWriter` gets.
    pub fn from_argb(width: usize, height: usize, pixels: &[u32]) -> Option<Image> {
        let mut bytes = Vec::with_capacity(width * height * 4);
        for p in pixels.iter().take(width * height) {
            bytes.extend_from_slice(&p.to_le_bytes());
        }
        let info = ImageInfo::new((width as i32, height as i32), ColorType::BGRA8888, AlphaType::Unpremul, None);
        Some(Image::from_skia(images::raster_from_data(&info, Data::new_copy(&bytes), width * 4)?))
    }

    /// Premultiplied 0xAARRGGBB pixels (what a software renderer produces).
    pub fn from_argb_premul(width: usize, height: usize, pixels: &[u32]) -> Option<Image> {
        let mut bytes = Vec::with_capacity(width * height * 4);
        for p in pixels.iter().take(width * height) {
            bytes.extend_from_slice(&p.to_le_bytes());
        }
        let info = ImageInfo::new((width as i32, height as i32), ColorType::BGRA8888, AlphaType::Premul, None);
        Some(Image::from_skia(images::raster_from_data(&info, Data::new_copy(&bytes), width * 4)?))
    }

    /// Premultiplied BGRA bytes as they are (a video frame): one copy, no per-pixel work.
    pub fn from_bgra_premul_bytes(width: usize, height: usize, bytes: &[u8]) -> Option<Image> {
        let len = width * height * 4;
        let bytes = bytes.get(..len)?;
        let info = ImageInfo::new((width as i32, height as i32), ColorType::BGRA8888, AlphaType::Premul, None);
        Some(Image::from_skia(images::raster_from_data(&info, Data::new_copy(bytes), width * 4)?))
    }

    /// Which picture this is (a new one per decode / render).
    pub(crate) fn serial(&self) -> u64 {
        self.id
    }

    pub fn width(&self) -> f64 {
        self.width
    }

    pub fn height(&self) -> f64 {
        self.height
    }

    pub fn is_animated(&self) -> bool {
        self.frames.len() > 1
    }

    /// The frame showing `ms` after the animation started, and how long until the next one.
    pub fn frame_at(&self, ms: u64) -> (&skia_safe::Image, Option<u64>) {
        if self.frames.len() == 1 {
            return (&self.frames[0].0, None);
        }
        let total: u64 = self.frames.iter().map(|f| f.1 as u64).sum::<u64>().max(1);
        let mut at = ms % total;
        for (image, duration) in self.frames.iter() {
            if at < *duration as u64 {
                return (image, Some(*duration as u64 - at));
            }
            at -= *duration as u64;
        }
        (&self.frames[0].0, Some(20))
    }

    pub fn skia(&self) -> &skia_safe::Image {
        &self.frames[0].0
    }

    /// Straight ARGB pixels (`PixelReader`).
    pub fn argb_pixels(&self) -> Vec<u32> {
        let image = &self.frames[0].0;
        let (w, h) = (image.width(), image.height());
        let info = ImageInfo::new((w, h), ColorType::BGRA8888, AlphaType::Unpremul, None);
        let mut bytes = vec![0u8; (w * h * 4) as usize];
        if !image.read_pixels(&info, &mut bytes, (w * 4) as usize, (0, 0), skia_safe::image::CachingHint::Allow) {
            return Vec::new();
        }
        bytes.chunks_exact(4).map(|c| u32::from_le_bytes([c[0], c[1], c[2], c[3]])).collect()
    }

    pub fn encode_png(&self) -> Option<Vec<u8>> {
        self.frames[0].0.encode(None, skia_safe::EncodedImageFormat::PNG, None).map(|d| d.as_bytes().to_vec())
    }
}
