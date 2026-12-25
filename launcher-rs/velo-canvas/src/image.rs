//! javafx.scene.image: Image / WritableImage with PixelReader and PixelWriter. Pixels are kept as non-premultiplied
//! `0xAARRGGBB` and premultiplied the JavaFX way when handed to Skia.

use skia_safe::{images, AlphaType, ColorType, Data, ImageInfo};
use std::cell::OnceCell;

pub struct Image {
    width: usize,
    height: usize,
    argb: Vec<u32>,
    cache: OnceCell<Option<skia_safe::Image>>,
}

impl Clone for Image {
    fn clone(&self) -> Self {
        Image::from_argb(self.width, self.height, self.argb.clone())
    }
}

impl std::fmt::Debug for Image {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Image({}x{})", self.width, self.height)
    }
}

impl Image {
    /// `new WritableImage(w, h)`: fully transparent.
    pub fn new(width: usize, height: usize) -> Image {
        Image::from_argb(width, height, vec![0; width * height])
    }

    /// `setPixels(.., getIntArgbInstance(), px, ..)` on a new image.
    pub fn from_argb(width: usize, height: usize, argb: Vec<u32>) -> Image {
        assert_eq!(argb.len(), width * height);
        Image { width, height, argb, cache: OnceCell::new() }
    }

    /// `new Image(stream)`: decodes a PNG (or whatever Skia can read).
    pub fn decode(bytes: &[u8]) -> Option<Image> {
        let source = skia_safe::Image::from_encoded(Data::new_copy(bytes))?;
        let (w, h) = (source.width(), source.height());
        let info = ImageInfo::new((w, h), ColorType::BGRA8888, AlphaType::Unpremul, None);
        let mut out = vec![0u8; w as usize * h as usize * 4];
        if !source.read_pixels(&info, &mut out, w as usize * 4, (0, 0), skia_safe::image::CachingHint::Disallow) {
            return None;
        }
        let argb = out.chunks_exact(4).map(|p| u32::from_le_bytes([p[0], p[1], p[2], p[3]])).collect();
        Some(Image::from_argb(w as usize, h as usize, argb))
    }

    pub fn width(&self) -> f64 {
        self.width as f64
    }

    pub fn height(&self) -> f64 {
        self.height as f64
    }

    pub fn pixel_width(&self) -> usize {
        self.width
    }

    pub fn pixel_height(&self) -> usize {
        self.height
    }

    /// All pixels, row by row.
    pub fn pixels(&self) -> &[u32] {
        &self.argb
    }

    pub fn get_argb(&self, x: usize, y: usize) -> u32 {
        assert!(x < self.width && y < self.height);
        self.argb[y * self.width + x]
    }

    pub fn set_argb(&mut self, x: usize, y: usize, argb: u32) {
        assert!(x < self.width && y < self.height);
        self.argb[y * self.width + x] = argb;
        self.cache.take();
    }

    /// Replaces every pixel.
    pub fn set_pixels(&mut self, argb: &[u32]) {
        self.argb.copy_from_slice(argb);
        self.cache.take();
    }

    pub fn skia(&self) -> Option<&skia_safe::Image> {
        self.cache
            .get_or_init(|| {
                if self.width == 0 || self.height == 0 {
                    return None;
                }
                let mut bytes = Vec::with_capacity(self.argb.len() * 4);
                for &p in &self.argb {
                    let a = p >> 24;
                    let pre = |c: u32| (c * a + 127) / 255;
                    bytes.extend_from_slice(&[pre(p & 0xFF) as u8, pre((p >> 8) & 0xFF) as u8, pre((p >> 16) & 0xFF) as u8, a as u8]);
                }
                let info = ImageInfo::new((self.width as i32, self.height as i32), ColorType::BGRA8888, AlphaType::Premul, None);
                images::raster_from_data(&info, Data::new_copy(&bytes), self.width * 4)
            })
            .as_ref()
    }
}
