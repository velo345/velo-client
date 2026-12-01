//! javafx.scene.canvas.Canvas as an offscreen Skia surface: its content stays until drawn over, and it is transparent
//! where nothing was drawn. The UI engine blits `image()` where the node sits.

use crate::context::{GState, GraphicsContext};
use skia_safe::{surfaces, AlphaType, ColorType, EncodedImageFormat, ImageInfo, Surface};

pub struct Canvas {
    surface: Option<Surface>,
    state: GState,
    width: f64,
    height: f64,
}

impl Canvas {
    pub fn new(width: f64, height: f64) -> Canvas {
        let mut c = Canvas { surface: None, state: GState::default(), width: 0.0, height: 0.0 };
        c.resize(width, height);
        c
    }

    pub fn width(&self) -> f64 {
        self.width
    }

    pub fn height(&self) -> f64 {
        self.height
    }

    /// Changes the size; the content starts empty again (as a resized JavaFX canvas shows after its next draw).
    pub fn resize(&mut self, width: f64, height: f64) {
        if width == self.width && height == self.height {
            return;
        }
        self.width = width;
        self.height = height;
        let (w, h) = (width.ceil() as i32, height.ceil() as i32);
        self.surface = if w > 0 && h > 0 {
            // JavaFX's glyph blending (see velo-ui paint::surface_props): no contrast boost, gamma 1.25
            let props = skia_safe::SurfaceProps::new_with_text_properties(skia_safe::SurfacePropsFlags::empty(), skia_safe::PixelGeometry::Unknown, 0.0, 1.25);
            surfaces::raster(&ImageInfo::new_n32_premul((w, h), None), None, Some(&props)).map(|mut s| {
                s.canvas().clear(skia_safe::Color::TRANSPARENT);
                s
            })
        } else {
            None
        };
    }

    /// `getGraphicsContext2D()`; `None` while the canvas has no size.
    pub fn graphics(&mut self) -> Option<GraphicsContext<'_>> {
        let surface = self.surface.as_mut()?;
        Some(GraphicsContext::new(surface.canvas(), &mut self.state))
    }

    pub fn image(&mut self) -> Option<skia_safe::Image> {
        self.surface.as_mut().map(|s| s.image_snapshot())
    }

    /// The pixels as non-premultiplied `0xAARRGGBB`.
    pub fn read_argb(&mut self) -> Vec<u32> {
        let Some(surface) = self.surface.as_mut() else { return Vec::new() };
        let (w, h) = (surface.width(), surface.height());
        let info = ImageInfo::new((w, h), ColorType::BGRA8888, AlphaType::Unpremul, None);
        let mut bytes = vec![0u8; w as usize * h as usize * 4];
        if !surface.read_pixels(&info, &mut bytes, w as usize * 4, (0, 0)) {
            return Vec::new();
        }
        bytes.chunks_exact(4).map(|p| u32::from_le_bytes([p[0], p[1], p[2], p[3]])).collect()
    }

    pub fn encode_png(&mut self) -> Option<Vec<u8>> {
        let image = self.image()?;
        image.encode(None, EncodedImageFormat::PNG, None).map(|d| d.as_bytes().to_vec())
    }
}
