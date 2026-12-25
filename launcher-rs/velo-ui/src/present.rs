//! The software presenter: a window without OpenGL (remote desktop, VM without a GPU driver, `VELO_SOFTWARE=1`).
//! JavaFX falls back to its software pipeline there; here Skia draws on the CPU (the same raster surface the offscreen
//! snapshots use, so every effect that works there - blur, glass, runtime shaders - works here) and `softbuffer` puts
//! the pixels on the screen: X11 / Wayland shared memory, Windows GDI, macOS CoreGraphics. The window is opaque (the
//! platform surface has no alpha), like a GL window whose pixel format has none.
//!
//! Idle costs nothing: the loop only asks for a frame when something changed (as on GL), and a frame that came out
//! equal to the one on screen is not sent at all; otherwise only the rows and columns that differ are.

use std::num::NonZeroU32;
use std::sync::Arc;

use skia_safe::{surfaces, AlphaType, ColorType, ImageInfo};
use winit::event_loop::ActiveEventLoop;
use winit::event_loop::OwnedDisplayHandle;
use winit::window::Window;

static FORCED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// Safe graphics mode (the last run died in the graphics driver, BUG-258): no OpenGL for this run. Before the
/// first window.
pub fn force() {
    FORCED.store(true, std::sync::atomic::Ordering::Relaxed);
}

/// `VELO_SOFTWARE=1` or `-Dvelo.software=true` (as the Java launcher's own switches), or [`force`]: no OpenGL at all.
pub fn forced() -> bool {
    FORCED.load(std::sync::atomic::Ordering::Relaxed)
        || std::env::var_os("VELO_SOFTWARE").is_some_and(|v| v == "1" || v == "true")
        || std::env::args().any(|a| a == "-Dvelo.software=true" || a == "-Dvelo.software")
}

/// The display connection every software window shares.
pub struct RasterContext(softbuffer::Context<OwnedDisplayHandle>);

impl RasterContext {
    pub fn new(event_loop: &ActiveEventLoop) -> Result<RasterContext, String> {
        softbuffer::Context::new(event_loop.owned_display_handle()).map(RasterContext).map_err(|e| e.to_string())
    }
}

/// One window's CPU surface and the platform surface it is shown on.
pub struct RasterPresenter {
    // the platform surface goes first: it draws into the window
    surface: softbuffer::Surface<OwnedDisplayHandle, Arc<Window>>,
    skia: Option<skia_safe::Surface>,
    /// What the platform surface shows now (tightly packed BGRA), to find what a new frame changed.
    shown: Vec<u8>,
    /// The next frame goes out whole: the first one, after a resize, after the window was uncovered.
    whole: bool,
}

impl RasterPresenter {
    pub fn new(context: &RasterContext, window: Arc<Window>) -> Result<RasterPresenter, String> {
        let surface = softbuffer::Surface::new(&context.0, window).map_err(|e| e.to_string())?;
        Ok(RasterPresenter { surface, skia: None, shown: Vec::new(), whole: true })
    }

    /// The window's picture must be sent in full next time (the system may have thrown its contents away).
    pub fn invalidate(&mut self) {
        self.whole = true;
    }

    /// Whether the CPU surface already has this size (a frame drawn at another size is not worth sending).
    pub fn has_size(&self, width: u32, height: u32) -> bool {
        self.skia.as_ref().is_some_and(|s| s.width() == width as i32 && s.height() == height as i32)
    }

    /// The Skia surface to draw the next frame on, `width` x `height` device pixels (made again when the size changed).
    pub fn target(&mut self, width: u32, height: u32) -> Option<&mut skia_safe::Surface> {
        let (w, h) = (NonZeroU32::new(width)?, NonZeroU32::new(height)?);
        if self.skia.as_ref().map_or(true, |s| s.width() != width as i32 || s.height() != height as i32) {
            self.surface.resize(w, h).ok()?;
            // BGRA, premultiplied: what the platform surfaces take as 0xAARRGGBB
            let info = ImageInfo::new((width as i32, height as i32), ColorType::BGRA8888, AlphaType::Premul, None);
            let surface = surfaces::raster(&info, None, Some(&crate::paint::surface_props()))?;
            self.skia = Some(surface);
            self.shown.clear();
            self.whole = true;
        }
        self.skia.as_mut()
    }

    /// The finished frame as a PNG (the gate's screenshots).
    pub fn png(&mut self) -> Option<Vec<u8>> {
        let data = self.skia.as_mut()?.image_snapshot().encode(None, skia_safe::EncodedImageFormat::PNG, None)?;
        Some(data.as_bytes().to_vec())
    }

    /// Shows the frame in the Skia surface. `repaint` is false when nothing was drawn since the last call (the system
    /// only asked for the picture again): the same pixels go out in full. Returns whether anything was sent.
    pub fn present(&mut self, repaint: bool) -> bool {
        let Some(skia) = self.skia.as_mut() else { return false };
        let (width, height) = (skia.width() as usize, skia.height() as usize);
        let Some(pixels) = skia.peek_pixels() else { return false };
        let Some(frame) = pixels.bytes() else { return false };
        let stride = pixels.row_bytes();
        let row = width * 4;
        if frame.len() < stride * height {
            return false;
        }
        // which rows differ from what is on screen
        let (first, last) = if self.whole || self.shown.len() != row * height || !repaint {
            (0, height - 1)
        } else {
            let same = |y: usize| frame[y * stride..y * stride + row] == self.shown[y * row..(y + 1) * row];
            let Some(first) = (0..height).find(|&y| !same(y)) else { return false };
            let last = (first..height).rev().find(|&y| !same(y)).unwrap_or(first);
            (first, last)
        };
        // and which columns of them
        let (mut left, mut right) = (0, width - 1);
        if !(self.whole || self.shown.len() != row * height || !repaint) {
            let (mut lo, mut hi) = (width, 0);
            for y in first..=last {
                let a = &frame[y * stride..y * stride + row];
                let b = &self.shown[y * row..(y + 1) * row];
                if a == b {
                    continue;
                }
                let from = a.iter().zip(b).position(|(x, y)| x != y).unwrap_or(0) / 4;
                let to = row - a.iter().zip(b).rev().position(|(x, y)| x != y).unwrap_or(0);
                lo = lo.min(from);
                hi = hi.max((to + 3) / 4);
            }
            (left, right) = (lo.min(width - 1), hi.clamp(1, width) - 1);
            if left > right {
                (left, right) = (0, width - 1);
            }
        }
        let Ok(mut buffer) = self.surface.buffer_mut() else { return false };
        if buffer.len() < width * height {
            return false;
        }
        // a buffer one frame old holds what is shown: only the changed rows need copying; any other age is unknown
        let (copy_from, copy_to) = if buffer.age() == 1 && !self.whole { (first, last) } else { (0, height - 1) };
        for y in copy_from..=copy_to {
            let src = &frame[y * stride..y * stride + row];
            for (d, s) in buffer[y * width..(y + 1) * width].iter_mut().zip(src.chunks_exact(4)) {
                *d = u32::from_le_bytes([s[0], s[1], s[2], s[3]]) | 0xFF00_0000;
            }
        }
        let damage = softbuffer::Rect {
            x: left as u32,
            y: first as u32,
            width: NonZeroU32::new((right - left + 1) as u32).unwrap_or(NonZeroU32::MIN),
            height: NonZeroU32::new((last - first + 1) as u32).unwrap_or(NonZeroU32::MIN),
        };
        let sent = if self.whole { buffer.present() } else { buffer.present_with_damage(&[damage]) };
        if sent.is_err() {
            return false;
        }
        // remember what is on screen now
        if self.shown.len() != row * height {
            self.shown = vec![0; row * height];
        }
        for y in first..=last {
            self.shown[y * row..(y + 1) * row].copy_from_slice(&frame[y * stride..y * stride + row]);
        }
        self.whole = false;
        true
    }
}
